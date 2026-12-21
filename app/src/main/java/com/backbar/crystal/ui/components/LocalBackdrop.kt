package com.backbar.crystal.ui.components

import androidx.compose.runtime.staticCompositionLocalOf
import io.github.neoruaa.glasmio.glass.render.Backdrop

val LocalBackdrop = staticCompositionLocalOf<Backdrop> { error("No backdrop") }
