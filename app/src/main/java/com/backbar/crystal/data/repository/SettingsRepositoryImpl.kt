package com.backbar.crystal.data.repository

import com.backbar.crystal.BuildConfig
import com.backbar.crystal.data.mapper.GlassPrefMapper
import com.backbar.crystal.data.mapper.SyncedPrefKeys
import com.backbar.crystal.data.source.LocalPrefsSource
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.data.source.XposedServiceSource
import com.backbar.crystal.domain.model.BatterySaverAction
import com.backbar.crystal.domain.model.GlassLevel
import com.backbar.crystal.domain.model.GlassSettings
import com.backbar.crystal.domain.model.RecommendedGlassPreset
import com.backbar.crystal.domain.model.GlassSurface
import com.backbar.crystal.domain.model.GlassToggle
import com.backbar.crystal.domain.model.PerformanceMode
import com.backbar.crystal.domain.model.StyleParam
import com.backbar.crystal.domain.model.BatterySaverBackground
import com.backbar.crystal.domain.model.ThermalAction
import com.backbar.crystal.domain.repository.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class SettingsRepositoryImpl(
    private val local: LocalPrefsSource,
    private val xposed: XposedServiceSource
) : SettingsRepository {

    // Keep local and LSPosed writes in the order they were requested.
    // The application owns this repository for its entire lifetime.
    private val writes = Dispatchers.IO.limitedParallelism(1)
    private val sync = CoroutineScope(writes)

    init {
        xposed.addBindListener { sync.launch { pushAll() } }
    }

    override val settings: Flow<GlassSettings> = local.changes { it in SyncedPrefKeys.all }
        .map { read() }
        .flowOn(Dispatchers.IO)

    override val defaults: GlassSettings = GlassSettings(
        toggles = GlassToggle.entries.associateWith(GlassPrefMapper::default),
        levels = GlassLevel.entries.associateWith(GlassPrefMapper::default),
        style = StyleParam.entries.associateWith(GlassPrefMapper::default)
    )

    override suspend fun applyRecommendedGlass(): Boolean = withContext(writes) {
        // Save all preset values in one local transaction, then mirror the
        // same values through the existing remote preference channel.
        val changes = RecommendedGlassPreset.values()
        val saved = local.commitBatch {
            changes.forEach { (key,value) ->
                when (value) {
                    is Boolean -> putBoolean(key,value)
                    is Float -> putFloat(key,value)
                }
            }
        }
        if (saved) xposed.edit { editor ->
            changes.forEach { (key,value) ->
                when (value) {
                    is Boolean -> editor.putBoolean(key,value)
                    is Float -> editor.putFloat(key,value)
                }
            }
        }
        saved
    }

    private fun isRetired(toggle: GlassToggle): Boolean =
        toggle == GlassToggle.SHADE_BACKGROUND || toggle == GlassToggle.CRYSTAL_LOCKSCREEN_CARDS ||
            (toggle == GlassToggle.HOME_COVER_GLASS && !BuildConfig.HOME_SLIDE_AVAILABLE)

    override suspend fun setToggle(toggle: GlassToggle, enabled: Boolean) = withContext(writes) {
        val key = GlassPrefMapper.key(toggle)
        val effective = enabled && !isRetired(toggle)
        local.putBoolean(key, effective)
        xposed.edit { it.putBoolean(key, effective) }
    }

    override suspend fun setLevel(level: GlassLevel, value: Float) = putFloat(GlassPrefMapper.key(level), value)

    override suspend fun setStyle(param: StyleParam, value: Float) = putFloat(GlassPrefMapper.key(param), value)

    override suspend fun setStyleOverride(surface: GlassSurface, param: StyleParam, value: Float?) =
        putFloat(GlassPrefMapper.key(surface, param), value ?: PrefKeys.INHERIT)

    override suspend fun setPerformance(mode: PerformanceMode) = putFloat(PrefKeys.PERFORMANCE_MODE, mode.ordinal.toFloat())

    override suspend fun setBatterySaverAction(action: BatterySaverAction) =
        putFloat(PrefKeys.BATTERY_SAVER_ACTION, action.code.toFloat())

    override suspend fun setThermalAction(action: ThermalAction) =
        putFloat(PrefKeys.THERMAL_ACTION, action.ordinal.toFloat())

    override suspend fun setBatterySaverBackground(background: BatterySaverBackground) =
        putFloat(PrefKeys.BATTERY_SAVER_BACKGROUND, background.ordinal.toFloat())

    private suspend fun putFloat(key: String, value: Float) = withContext(writes) {
        if (!value.isFinite()) return@withContext
        local.putFloat(key, value)
        xposed.edit { it.putFloat(key, value) }
    }

    private fun read(): GlassSettings = GlassSettings(
        toggles = GlassToggle.entries.associateWith { !isRetired(it) && local.boolean(GlassPrefMapper.key(it), GlassPrefMapper.default(it)) },
        levels = GlassLevel.entries.associateWith { local.float(GlassPrefMapper.key(it), GlassPrefMapper.default(it)) },
        style = StyleParam.entries.associateWith { local.float(GlassPrefMapper.key(it), GlassPrefMapper.default(it)) },
        overrides = GlassSurface.entries.associateWith { surface ->
            StyleParam.entries
                .associateWith { local.float(GlassPrefMapper.key(surface, it), PrefKeys.INHERIT) }
                .filterValues { it >= 0f }
        }.filterValues { it.isNotEmpty() },
        performance = PerformanceMode.entries.getOrElse(local.float(PrefKeys.PERFORMANCE_MODE, 0f).toInt()) { PerformanceMode.FULL },
        batterySaver = local.float(PrefKeys.BATTERY_SAVER_ACTION, BatterySaverAction.ULTRA.code.toFloat()).toInt()
            .let { code -> BatterySaverAction.entries.firstOrNull { it.code == code } } ?: BatterySaverAction.ULTRA,
        thermal = ThermalAction.entries.getOrElse(
            local.float(PrefKeys.THERMAL_ACTION, ThermalAction.SAVER.ordinal.toFloat()).toInt()
        ) { ThermalAction.SAVER },
        batterySaverBackground = BatterySaverBackground.entries.getOrElse(
            local.float(PrefKeys.BATTERY_SAVER_BACKGROUND, BatterySaverBackground.SEMI_TRANSPARENT.ordinal.toFloat()).toInt()
        ) { BatterySaverBackground.SEMI_TRANSPARENT }
    )

    private fun pushAll() {
        val current = read()
        xposed.edit { editor ->
            current.toggles.forEach { (toggle, enabled) -> editor.putBoolean(GlassPrefMapper.key(toggle), enabled) }
            current.levels.forEach { (level, value) -> editor.putFloat(GlassPrefMapper.key(level), value) }
            current.style.forEach { (param, value) -> editor.putFloat(GlassPrefMapper.key(param), value) }
            editor.putFloat(PrefKeys.PERFORMANCE_MODE, current.performance.ordinal.toFloat())
            editor.putFloat(PrefKeys.BATTERY_SAVER_ACTION, current.batterySaver.code.toFloat())
            editor.putFloat(PrefKeys.THERMAL_ACTION, current.thermal.ordinal.toFloat())
            editor.putFloat(PrefKeys.BATTERY_SAVER_BACKGROUND, current.batterySaverBackground.ordinal.toFloat())
            GlassSurface.entries.forEach { surface ->
                StyleParam.entries.forEach { param ->
                    editor.putFloat(
                        GlassPrefMapper.key(surface, param),
                        current.override(surface, param) ?: PrefKeys.INHERIT
                    )
                }
            }
        }
    }
}
