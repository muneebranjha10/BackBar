package com.backbar.crystal.ui.licenses

import com.backbar.crystal.domain.model.License

data class LicensesUiState(
    val licenses: List<License> = emptyList()
)
