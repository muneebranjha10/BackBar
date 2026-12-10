package com.backbar.crystal.domain.model

import com.backbar.crystal.data.mapper.GlassPrefMapper
import com.backbar.crystal.data.source.PrefKeys

/** Conservative public-beta recommendation, not a hardware benchmark. */
object RecommendedGlassPreset {
    fun values(preset: GlassPreset = GlassPreset.CRYSTAL): Map<String, Any> = buildMap {
        for (toggle in listOf(GlassToggle.BACK_GESTURE, GlassToggle.SWITCHES,
            GlassToggle.SWITCH_SINGLE_TAP, GlassToggle.SEARCH_BARS, GlassToggle.LAUNCHER_POPUP,
            GlassToggle.INSTALLER_DIALOGS, GlassToggle.SHADE_BACKGROUND)) {
            put(GlassPrefMapper.key(toggle),true)
        }
        // Never reactivate experimental PIN, retired notification glass,
        // or the legacy bouncer effect through the public beta preset.
        for (toggle in listOf(GlassToggle.CRYSTAL_PIN_SURFACES, GlassToggle.BOUNCER,
            GlassToggle.NOTIFICATIONS, GlassToggle.CRYSTAL_LOCKSCREEN_CARDS)) {
            put(GlassPrefMapper.key(toggle),false)
        }
        put(GlassPrefMapper.key(GlassLevel.GLOBAL_GLASS_TINT),8f)
        put(GlassPrefMapper.key(GlassLevel.BACK_GESTURE_TINT),35f)
        put(GlassPrefMapper.key(GlassLevel.BACKGROUND_BLUR),60f)
        put(GlassPrefMapper.key(GlassLevel.BACKGROUND_DIM),40f)
        put(GlassPrefMapper.key(GlassLevel.INSTALLER_DIALOG_TINT),24f)
        put(GlassPrefMapper.key(StyleParam.BLUR_RADIUS),12f)
        put(GlassPrefMapper.key(StyleParam.REFRACTION),120f)
        put(GlassPrefMapper.key(StyleParam.REFLECTION),125f)
        put(GlassPrefMapper.key(StyleParam.RIM),110f)
        put(GlassPrefMapper.key(StyleParam.SHADOW),80f)
        for (surface in GlassSurface.entries) for (param in StyleParam.entries) {
            put(GlassPrefMapper.key(surface,param),PrefKeys.INHERIT)
        }
        // Material variants share the same safe surface selections. Never enable
        // new experimental surfaces or modify the master/switch colour.
        when (preset) {
            GlassPreset.CRYSTAL -> Unit
            GlassPreset.FROSTED -> {
                put(GlassPrefMapper.key(GlassLevel.GLOBAL_GLASS_TINT),24f)
                put(GlassPrefMapper.key(StyleParam.BLUR_RADIUS),22f)
                put(GlassPrefMapper.key(StyleParam.REFRACTION),85f)
                put(GlassPrefMapper.key(StyleParam.REFLECTION),100f)
                put(GlassPrefMapper.key(StyleParam.RIM),90f)
            }
            GlassPreset.MIDNIGHT -> {
                put(GlassPrefMapper.key(GlassLevel.GLOBAL_GLASS_TINT),40f)
                put(GlassPrefMapper.key(StyleParam.BLUR_RADIUS),16f)
                put(GlassPrefMapper.key(StyleParam.REFRACTION),90f)
                put(GlassPrefMapper.key(StyleParam.REFLECTION),80f)
                put(GlassPrefMapper.key(StyleParam.RIM),85f)
            }
            GlassPreset.PRISM -> {
                put(GlassPrefMapper.key(GlassLevel.GLOBAL_GLASS_TINT),4f)
                put(GlassPrefMapper.key(StyleParam.BLUR_RADIUS),6f)
                put(GlassPrefMapper.key(StyleParam.REFRACTION),150f)
                put(GlassPrefMapper.key(StyleParam.REFLECTION),150f)
                put(GlassPrefMapper.key(StyleParam.RIM),140f)
            }
        }
        put(PrefKeys.PERFORMANCE_MODE,PerformanceMode.BALANCED.ordinal.toFloat())
        put(PrefKeys.BATTERY_SAVER_ACTION,BatterySaverAction.SAVER.code.toFloat())
        put(PrefKeys.THERMAL_ACTION,ThermalAction.SAVER.ordinal.toFloat())
    }
}
