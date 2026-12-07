package com.backbar.crystal.ui.navigation

import androidx.navigation3.runtime.NavKey
import com.backbar.crystal.ui.settings.GlassPage
import kotlinx.serialization.Serializable

@Serializable
data class PageRoute(val page: GlassPage) : NavKey
