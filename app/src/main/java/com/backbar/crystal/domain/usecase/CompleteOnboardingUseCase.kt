package com.backbar.crystal.domain.usecase

import com.backbar.crystal.domain.repository.AppStateRepository

class CompleteOnboardingUseCase(private val repository: AppStateRepository) {
    operator fun invoke() = repository.completeOnboarding()
}
