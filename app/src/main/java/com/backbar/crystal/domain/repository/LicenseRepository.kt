package com.backbar.crystal.domain.repository

import com.backbar.crystal.domain.model.License

interface LicenseRepository {
    suspend fun licenses(): List<License>
}
