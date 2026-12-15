package com.backbar.crystal.data.repository

import com.backbar.crystal.data.source.HookReportSource
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.data.source.ReportContract
import com.backbar.crystal.data.source.ReportFileSource
import com.backbar.crystal.data.source.RootShell
import com.backbar.crystal.data.source.XposedServiceSource
import com.backbar.crystal.domain.model.FrameworkInfo
import com.backbar.crystal.domain.model.HookReport
import com.backbar.crystal.domain.model.ReportLog
import com.backbar.crystal.domain.repository.StatusRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

class StatusRepositoryImpl(
    private val service: XposedServiceSource,
    private val reports: HookReportSource,
    private val files: ReportFileSource
) : StatusRepository {

    override val framework: Flow<FrameworkInfo?> = service.service.map { bound ->
        bound ?: return@map null
        try {
            FrameworkInfo(
                name = bound.frameworkName,
                version = bound.frameworkVersion,
                apiVersion = bound.apiVersion,
                scope = bound.scope
            )
        } catch (_: Throwable) {
            null
        }
    }.flowOn(Dispatchers.IO)

    override val hookReport: Flow<HookReport?> = reports.report

    override fun installedAt(): Long = reports.installedAt()

    override fun installedApkPath(): String = reports.installedApkPath()

    override fun requestHookReport() {
        reports.request()
    }

    override suspend fun restartSystemUi(): Boolean = withContext(Dispatchers.IO) {
        service.commit { it.putLong(PrefKeys.RESTART_TOKEN, System.currentTimeMillis()) }
        val scope = runCatching { service.service.value?.scope }.getOrNull().orEmpty()
        RootShell.run(ReportContract.restartCommand(scope))
    }

    override suspend fun systemLogs(): Map<ReportLog, String> = files.systemLogs()

    override suspend fun saveReport(target: String, files: Map<String, String>): Boolean = this.files.write(target, files)
}
