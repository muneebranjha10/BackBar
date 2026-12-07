package com.backbar.crystal.domain.usecase

import com.backbar.crystal.domain.model.License
import com.backbar.crystal.domain.repository.LicenseRepository

class GetLicensesUseCase(private val repository: LicenseRepository) {
    suspend operator fun invoke(): List<License> = repository.licenses()
}
