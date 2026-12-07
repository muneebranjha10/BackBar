package com.backbar.crystal.domain.usecase

import com.backbar.crystal.domain.repository.AppStateRepository

class CheckRootUseCase(private val repository: AppStateRepository) {
    suspend operator fun invoke(): Boolean = repository.hasRoot()
}
