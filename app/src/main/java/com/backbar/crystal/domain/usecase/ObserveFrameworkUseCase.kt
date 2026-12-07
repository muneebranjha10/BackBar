package com.backbar.crystal.domain.usecase

import com.backbar.crystal.domain.model.FrameworkInfo
import com.backbar.crystal.domain.repository.StatusRepository
import kotlinx.coroutines.flow.Flow

class ObserveFrameworkUseCase(private val repository: StatusRepository) {
    operator fun invoke(): Flow<FrameworkInfo?> = repository.framework
}
