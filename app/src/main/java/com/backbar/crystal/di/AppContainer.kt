package com.backbar.crystal.di

import android.content.Context
import com.backbar.crystal.data.repository.AppStateRepositoryImpl
import com.backbar.crystal.data.repository.LicenseRepositoryImpl
import com.backbar.crystal.data.repository.SettingsRepositoryImpl
import com.backbar.crystal.data.repository.StatusRepositoryImpl
import com.backbar.crystal.data.source.HookReportSource
import com.backbar.crystal.data.source.LocalPrefsSource
import com.backbar.crystal.data.source.ReportFileSource
import com.backbar.crystal.data.source.XposedServiceSource
import com.backbar.crystal.domain.repository.AppStateRepository
import com.backbar.crystal.domain.repository.LicenseRepository
import com.backbar.crystal.domain.repository.SettingsRepository
import com.backbar.crystal.domain.repository.StatusRepository
import com.backbar.crystal.domain.usecase.CheckRootUseCase
import com.backbar.crystal.domain.usecase.CompleteOnboardingUseCase
import com.backbar.crystal.domain.usecase.GetDefaultSettingsUseCase
import com.backbar.crystal.domain.usecase.GetInstallTimeUseCase
import com.backbar.crystal.domain.usecase.GetInstalledApkUseCase
import com.backbar.crystal.domain.usecase.GetLicensesUseCase
import com.backbar.crystal.domain.usecase.IsOnboardingDoneUseCase
import com.backbar.crystal.domain.usecase.ObserveFrameworkUseCase
import com.backbar.crystal.domain.usecase.ObserveHookReportUseCase
import com.backbar.crystal.domain.usecase.ObserveModuleStatusUseCase
import com.backbar.crystal.domain.usecase.ObserveSettingsUseCase
import com.backbar.crystal.domain.usecase.RequestHookReportUseCase
import com.backbar.crystal.domain.usecase.RestartSystemUiUseCase
import com.backbar.crystal.domain.usecase.SaveReportUseCase
import com.backbar.crystal.domain.usecase.SetBatterySaverActionUseCase
import com.backbar.crystal.domain.usecase.SetLevelUseCase
import com.backbar.crystal.domain.usecase.SetPerformanceModeUseCase
import com.backbar.crystal.domain.usecase.SetStyleUseCase
import com.backbar.crystal.domain.usecase.SetBatterySaverBackgroundUseCase
import com.backbar.crystal.domain.usecase.SetThermalActionUseCase
import com.backbar.crystal.domain.usecase.SetToggleUseCase

class AppContainer(context: Context) {

    private val app = context.applicationContext
    private val settingsRepository: SettingsRepository =
        SettingsRepositoryImpl(LocalPrefsSource(app), XposedServiceSource)
    private val statusRepository: StatusRepository =
        StatusRepositoryImpl(XposedServiceSource, HookReportSource(app), ReportFileSource(app))
    private val licenseRepository: LicenseRepository = LicenseRepositoryImpl(app)
    private val appStateRepository: AppStateRepository = AppStateRepositoryImpl(LocalPrefsSource(app))

    suspend fun applyRecommendedGlass(preset: com.backbar.crystal.domain.model.GlassPreset): Boolean = settingsRepository.applyRecommendedGlass(preset)

    val observeSettings = ObserveSettingsUseCase(settingsRepository)
    val getDefaultSettings = GetDefaultSettingsUseCase(settingsRepository)
    val setToggle = SetToggleUseCase(settingsRepository)
    val setLevel = SetLevelUseCase(settingsRepository)
    val setStyle = SetStyleUseCase(settingsRepository)
    val setPerformanceMode = SetPerformanceModeUseCase(settingsRepository)
    val setBatterySaverAction = SetBatterySaverActionUseCase(settingsRepository)
    val setThermalAction = SetThermalActionUseCase(settingsRepository)
    val setBatterySaverBackground = SetBatterySaverBackgroundUseCase(settingsRepository)
    val observeModuleStatus = ObserveModuleStatusUseCase(statusRepository)
    val observeFramework = ObserveFrameworkUseCase(statusRepository)
    val observeHookReport = ObserveHookReportUseCase(statusRepository)
    val getInstallTime = GetInstallTimeUseCase(statusRepository)
    val requestHookReport = RequestHookReportUseCase(statusRepository)
    val restartSystemUi = RestartSystemUiUseCase(statusRepository)
    val getInstalledApk = GetInstalledApkUseCase(statusRepository)
    val saveReport = SaveReportUseCase(statusRepository)
    val getLicenses = GetLicensesUseCase(licenseRepository)
    val isOnboardingDone = IsOnboardingDoneUseCase(appStateRepository)
    val completeOnboarding = CompleteOnboardingUseCase(appStateRepository)
    val checkRoot = CheckRootUseCase(appStateRepository)
}
