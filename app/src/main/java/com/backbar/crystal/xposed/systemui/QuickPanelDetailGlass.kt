package com.backbar.crystal.xposed.systemui

import android.app.KeyguardManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.View
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.xposed.compose.ComposeModifiers
import com.backbar.crystal.xposed.compose.ComposeToolkit
import com.backbar.crystal.xposed.glass.ComposeLiquidGlass
import com.backbar.crystal.xposed.glass.GlassRim
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.findMethod
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.intercept
import java.util.WeakHashMap

/** Verified on the supplied Samsung DEX; affects only DetailBG's native background. */
internal object QuickPanelDetailGlass {
    private const val DETAIL = "com.android.systemui.samsung.quicksetting.ui.details.PopupDetailSceneKt"
    private val scope = ThreadLocal<Int>()
    private val main = Handler(Looper.getMainLooper())
    private val owners = WeakHashMap<View, Boolean>()
    private val drawers = WeakHashMap<Any, Any>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var logged = false
    private val liveSince = WeakHashMap<Any,Long>()

    fun install(): Int {
        val detail = HookEnv.findClass(DETAIL)?.findMethod("DetailBG-J5j9r9c") {
            it.parameterCount == 6 && it.parameterTypes[1].name == ComposeToolkit.MODIFIER_CLASS
        } ?: return 0
        val background = HookEnv.findClass("androidx.compose.foundation.BackgroundKt")
            ?.findMethod("background-bw27NRU") {
                it.parameterCount == 3 && it.parameterTypes[0].name == ComposeToolkit.MODIFIER_CLASS &&
                    it.parameterTypes[2].name == ComposeToolkit.SHAPE_CLASS
            } ?: return 0
        val outer = detail.intercept { chain ->
            val old = scope.get() ?: 0
            scope.set(old+1)
            try { chain.proceed() } finally {
                if (old == 0) scope.remove() else scope.set(old)
            }
        } ?: return 0
        val inner = background.intercept { chain ->
            // Always preserve the native background and only paint over it before children.
            val stock = chain.proceed()
            if ((scope.get() ?: 0) == 0 || stock == null || Looper.myLooper()!=Looper.getMainLooper())
                return@intercept stock
            val shape = chain.args.getOrNull(2) ?: return@intercept stock
            val drawer = drawers[shape] ?: ComposeModifiers.proxy("QuickPanelDetailGlass.draw") { draw ->
                render(draw, shape)
            }?.also { drawers[shape] = it } ?: return@intercept stock
            ComposeModifiers.drawBehind(stock,drawer) ?: stock
        }
        if (inner == null) {
            HookEnv.log("QuickPanelDetailGlass: background modifier hook unavailable")
            return 1
        }
        HookEnv.log("QuickPanelDetailGlass: installed scoped DetailBG hooks")
        return 2
    }

    private fun render(draw: Any, shape: Any) {
        val owner = ComposeToolkit.ownerView(draw) ?: return
        owners[owner] = true
        if (!GlassConfig.enabled || !GlassConfig.dialogs || DozeTracker.isDozing ||
            !owner.isAttachedToWindow || !owner.isShown ||
            owner.context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != false) return
        val canvas = ComposeToolkit.nativeCanvas(draw) ?: return
        if (!canvas.isHardwareAccelerated) return
        val outline = ComposeToolkit.outline(shape,draw) ?: return
        val path = ComposeToolkit.outlinePath(outline) ?: return
        val bounds = RectF()
        path.computeBounds(bounds,true)
        val density = owner.resources.displayMetrics.density
        if (bounds.width()<100f*density || bounds.height()<48f*density) return
        val dark = (owner.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES
        val tint = NotificationMaterial.tint(dark,GlassConfig.dialogTint)
        val surface = GlassConfig.surface(PrefKeys.DIALOGS)
        val style = surface.style.copy(overlay=false,crystal=false,edgeScale=.80f,
            refraction=(surface.style.refraction*.90f).coerceIn(0f,1.6f),reflection=(surface.style.reflection*.80f).coerceIn(0f,1.4f),
            rim=(surface.style.rim*.80f).coerceIn(0f,1.4f),shadow=surface.style.shadow*.55f)
        // Keep one consistent smoked base and rim, whether capture is ready or not.
        paint.color = tint
        paint.alpha = (Color.alpha(tint)*.45f).toInt().coerceIn(0,255)
        canvas.drawPath(path,paint)
        val node = draw.field("drawNode")
        val now = android.os.SystemClock.uptimeMillis()
        val since = node?.let { liveSince[it] } ?: now
        val opacity = .68f * ((now-since)/150f).coerceIn(.02f,1f)
        val drawn = ComposeLiquidGlass.isAvailable && runCatching {
            ComposeLiquidGlass.draw(draw,shape,surface.blurRadiusPx.coerceIn(12f*density,32f*density),
                tint,style.copy(rim=0f),alpha=opacity,requireExcluded=true)
        }.getOrDefault(false)
        if (node != null) {
            if (drawn) {
                if (!liveSince.containsKey(node)) liveSince[node]=now
            } else liveSince.remove(node)
        }
        val corner = (ComposeToolkit.outlineCornerRadius(outline) ?: 24f*density)
            .coerceIn(0f,minOf(bounds.width(),bounds.height())/2f)
        GlassRim.draw(canvas,bounds,FloatArray(8){corner},density,1f,
            rim=style.rim,reflection=style.reflection)
        if (drawn && !logged) {
            logged=true
            HookEnv.log("QuickPanelDetailGlass: live excluded backdrop rendered")
        }
    }

    fun refresh() {
        main.post {
            owners.keys.toList().forEach { if(it.isAttachedToWindow) it.invalidate() }
            ComposeLiquidGlass.requestFrame()
        }
    }
}
