package com.backbar.crystal.domain.usecase

import com.backbar.crystal.domain.repository.StatusRepository

class GetInstallTimeUseCase(private val repository: StatusRepository) {
    operator fun invoke(): Long = repository.installedAt()
}
