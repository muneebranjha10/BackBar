package com.backbar.crystal.domain.usecase

import com.backbar.crystal.domain.repository.StatusRepository

class GetInstalledApkUseCase(private val repository: StatusRepository) {
    operator fun invoke(): String = repository.installedApkPath()
}
