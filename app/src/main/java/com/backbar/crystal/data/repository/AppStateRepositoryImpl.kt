package com.backbar.crystal.data.repository

import com.backbar.crystal.data.source.LocalPrefsSource
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.data.source.RootShell
import com.backbar.crystal.domain.repository.AppStateRepository

class AppStateRepositoryImpl(private val local: LocalPrefsSource) : AppStateRepository {

    override fun isOnboardingDone(): Boolean = local.boolean(PrefKeys.ONBOARDING_DONE, false)

    override fun completeOnboarding() {
        local.putBoolean(PrefKeys.ONBOARDING_DONE, true)
    }

    override suspend fun hasRoot(): Boolean = RootShell.run(ROOT_PROBE)
}

private const val ROOT_PROBE = "true"
