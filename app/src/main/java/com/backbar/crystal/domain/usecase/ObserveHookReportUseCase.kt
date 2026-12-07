package com.backbar.crystal.domain.usecase

import com.backbar.crystal.domain.model.HookReport
import com.backbar.crystal.domain.repository.StatusRepository
import kotlinx.coroutines.flow.Flow

class ObserveHookReportUseCase(private val repository: StatusRepository) {
    operator fun invoke(): Flow<HookReport?> = repository.hookReport
}
