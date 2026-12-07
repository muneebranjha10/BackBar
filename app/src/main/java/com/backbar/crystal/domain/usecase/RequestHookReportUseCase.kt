package com.backbar.crystal.domain.usecase

import com.backbar.crystal.domain.repository.StatusRepository

class RequestHookReportUseCase(private val repository: StatusRepository) {
    operator fun invoke() = repository.requestHookReport()
}
