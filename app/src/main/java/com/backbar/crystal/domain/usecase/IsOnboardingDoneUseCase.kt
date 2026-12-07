package com.backbar.crystal.domain.usecase

import com.backbar.crystal.domain.repository.AppStateRepository

class IsOnboardingDoneUseCase(private val repository: AppStateRepository) {
    operator fun invoke(): Boolean = repository.isOnboardingDone()
}
