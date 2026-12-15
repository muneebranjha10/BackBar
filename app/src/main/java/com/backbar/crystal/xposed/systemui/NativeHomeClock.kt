package com.backbar.crystal.xposed.systemui

import android.app.ActivityManager
import android.app.KeyguardManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.data.source.PrefsContract
import com.backbar.crystal.xposed.hook.Guard
import com.backbar.crystal.xposed.hook.HookEnv
import com.backbar.crystal.xposed.hook.HostApplication
import com.backbar.crystal.xposed.hook.call
import com.backbar.crystal.xposed.hook.callStatic
import com.backbar.crystal.xposed.hook.field
import com.backbar.crystal.xposed.hook.hookAllAfter
import com.backbar.crystal.xposed.prefs.ModulePrefs
import java.io.ByteArrayOutputStream
import java.lang.ref.WeakReference
import java.util.concurrent.Executors

/**
 * Only the selected native digital clock's digit views, never the lockscreen
 * root, notifications, widgets, passwords, or a display screenshot.
 * The same-user launcher receives an ephemeral current-minute clock image.
 * No native views are reparented or modified.
 */
internal object NativeHomeClock {
    private const val TAG = "LiquidBarNativeClock"
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private var controller: WeakReference<Any>? = null
    private var panel: WeakReference<Any>? = null
    private var samsungSelected: WeakReference<View>? = null
    private var styleRoot: WeakReference<View>? = null
    private var lastSamsungMinute = -1L
    private const val SAMSUNG_CLOCK = "com.samsung.android.uniform.widget.clock.DigitalVerticalClockView"
    private var selected: WeakReference<Any>? = null
    private var placement: List<Glyph> = emptyList()
    private var screenW = 0
    private var screenH = 0
    private var user = -1
    private var lastMinute = -1L
    private var lastAttempt = -1000L
    private var pending = false
    private var busy = false
    private var generation = 0
    private var digitClass: Class<*>? = null
    private data class Glyph(val view: WeakReference<TextView>,val bounds: Rect)
    private fun enabled() = ModulePrefs.boolean(PrefKeys.ENABLED,false) &&
        ModulePrefs.boolean(PrefKeys.HOME_COVER_GLASS,false)
    private fun activeUser() = ActivityManager::class.java.callStatic("getCurrentUser") as? Int
    private val periodic = object : Runnable {
        override fun run() {
            if (!enabled()) return
            Guard.run(TAG,Unit) { tick() }
            main.postDelayed(this,1000L)
        }
    }
    fun install(): Int {
        digitClass = HookEnv.findClass("com.android.systemui.customization.clocks.view.DigitalClockTextView")
        val type = HookEnv.findClass("com.android.keyguard.ClockEventController")
        var count = type.hookAllAfter("setClock") { chain,_ ->
            controller = chain.args.firstOrNull()?.let { WeakReference(it) }
            selected = null
            placement = emptyList()
            lastMinute = -1L
            generation++
            request()
        }
        count += digitClass.hookAllAfter("onDraw") { _,_ -> request() }
        // Verified fields and method signatures in the user's SystemUI DEX;
        // Samsung's actual clock is loaded from a separate plugin classloader.
        val panelType=HookEnv.findClass("com.android.systemui.shade.NotificationPanelViewController")
        for (name in listOf("onBarStateChanged","updateExpansionAndVisibility","onTrackingStarted")) {
            count += panelType.hookAllAfter(name) { chain,_ ->
                panel=chain.thisObject?.let { WeakReference(it) }
                request()
            }
        }
        // The Samsung plugin is often attached to ClockStyle rather than the
        // panel wrapper. Discover the exact clock through its native host.
        val style=HookEnv.findClass("com.android.systemui.clocks.ClockStyle")
        count += style.hookAllAfter("updateClockView") { chain,_ ->
            (chain.thisObject.field("currentClockView") as? View)?.let { styleRoot=WeakReference(it) }
            request()
        }
        val section=HookEnv.findClass("com.android.systemui.keyguard.ui.view.layout.sections.KeyguardClockStyleSection")
        count += section.hookAllAfter("addViews") { chain,_ ->
            (chain.thisObject.field("clockStyleView").field("currentClockView") as? View)?.let { styleRoot=WeakReference(it) }
            request()
        }
        ModulePrefs.addListener { main.post {
            main.removeCallbacks(periodic)
            if (enabled()) main.post(periodic) else {
                generation++
                placement = emptyList()
                selected = null
                lastMinute = -1L
                samsungSelected=null;lastSamsungMinute=-1L
            }
        } }
        if (enabled()) main.post(periodic)
        Log.i(TAG,"Native digital clock hooks=$count")
        return count
    }
    private fun request() {
        if (!enabled() || pending || Looper.myLooper()!=Looper.getMainLooper()) return
        if (SystemClock.uptimeMillis()-lastAttempt < 350L) return
        pending = true
        main.post {
            pending = false
            Guard.run(TAG,Unit) { tick() }
        }
    }
    private fun collect(v: View,out: MutableList<TextView>) {
        if (digitClass?.isInstance(v)==true && v is TextView) {
            val t=v.text?.toString()?.trim().orEmpty()
            if (t.isNotEmpty() && t.length<=12 && t.all { it.isDigit() || it.isWhitespace() || it in ":：∶•·." })
                out.add(v)
            return
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) collect(v.getChildAt(i),out)
    }
    private fun glyphs(face: Any): List<TextView> {
        val out=ArrayList<TextView>()
        (face.call("getView") as? View)?.let { collect(it,out) }
        (face.call("getLayout").call("getViews") as? Iterable<*>)?.filterIsInstance<View>()?.forEach { collect(it,out) }
        return out.distinct()
    }
    private fun tick() {
        if (!enabled() || busy) return
        val ctx=HostApplication.get() ?: return
        val who=activeUser() ?: return
        if (ctx.call("getUserId")!=who) return
        if (user!=who) {
            user=who; placement=emptyList(); selected=null; lastMinute=-1L; samsungSelected=null;lastSamsungMinute=-1L;generation++
        }
        val km=ctx.getSystemService(KeyguardManager::class.java) ?: return
        if (DozeTracker.isDozing) return
        val now=System.currentTimeMillis()/60000L
        if (SystemClock.uptimeMillis()-lastAttempt<350L) return
        lastAttempt=SystemClock.uptimeMillis()
        if (km.isKeyguardLocked) {
            if (captureSamsungClock(now)) return
            val clock=controller?.get() ?: return
            val candidates=listOfNotNull(clock.call("getLargeClock"),clock.call("getSmallClock"))
            val face=candidates.map { it to glyphs(it).filter { v ->
                v.isAttachedToWindow && v.isShown && v.alpha>.5f && v.width>0 && v.height>0 &&
                v.display?.displayId==0
            } }.filter { it.second.isNotEmpty() }.maxByOrNull { (_,vs) -> vs.sumOf { it.width.toLong()*it.height } } ?: return
            val root=face.second.first().rootView
            if (root.width<=0 || root.height<=0 || root.width>=root.height) return
            screenW=root.width; screenH=root.height
            val origin=IntArray(2); root.getLocationOnScreen(origin)
            val xy=IntArray(2)
            placement=face.second.filter { it.rootView===root }.mapNotNull { v ->
                v.getLocationOnScreen(xy)
                val x=xy[0]-origin[0]; val y=xy[1]-origin[1]
                if (x<0 || y<0 || x+v.width>screenW || y+v.height>screenH) null
                else Glyph(WeakReference(v),Rect(x,y,x+v.width,y+v.height))
            }
            if (selected?.get()!==face.first) { selected=WeakReference(face.first); lastMinute=-1L }
            if (now!=lastMinute) publish(now)
        } else {
            // A native clock-only tick updates its own displayed time. It does
            // not invoke unlock, keyguard visibility, or any security method.
            val face=selected?.get() ?: return
            if (now==lastMinute || placement.isEmpty()) return
            face.call("getEvents").call("onTimeTick")
            busy=true
            val token=generation
            main.postDelayed({
                busy=false
                if (generation==token && enabled() && activeUser()==who)
                    Guard.run(TAG,Unit) { publish(System.currentTimeMillis()/60000L) }
            },400L)
        }
    }
    // Only the exact Samsung clock widget reported by this firmware. Never
    // draw the surrounding FaceWidget container, notification or bouncer UI.
    private fun captureSamsungClock(minute:Long):Boolean {
        val p=panel?.get()
        val wrapper=p.field("mKeyguardStatusBase")
        val roots=listOfNotNull(styleRoot?.get(),
            wrapper.field("mClockContainer") as? View,
            wrapper.field("mFaceWidgetContainer") as? View,
            p.field("mView") as? View).distinct()
        if(roots.isEmpty()) return false
        fun find(v:View):View? {
            if(!v.isShown || v.alpha<.5f || v.width<=0 || v.height<=0) return null
            if(v.javaClass.name==SAMSUNG_CLOCK) return v
            if(v is ViewGroup) for(i in 0 until v.childCount) find(v.getChildAt(i))?.let { return it }
            return null
        }
        val clock=roots.firstNotNullOfOrNull {find(it)} ?: return false
        if(!clock.isAttachedToWindow || clock.display?.displayId!=0) return false
        if(samsungSelected?.get()!==clock) {
            samsungSelected=WeakReference(clock);lastSamsungMinute=-1L
            Log.i(TAG,"Samsung DigitalVerticalClockView discovered")
        }
        if(lastSamsungMinute==minute) return true
        val root=clock.rootView
        if(root.width<=0 || root.height<=0 || root.width>=root.height) return false
        val origin=IntArray(2);val xy=IntArray(2)
        root.getLocationOnScreen(origin);clock.getLocationOnScreen(xy)
        val box=Rect(xy[0]-origin[0],xy[1]-origin[1],
            xy[0]-origin[0]+clock.width,xy[1]-origin[1]+clock.height)
        if(box.left<0 || box.top<0 || box.right>root.width || box.bottom>root.height ||
            box.width()>root.width || box.height()>root.height*.5f) return false
        val ctx=HostApplication.get() ?: return false
        val factor=minOf(1f,850f/maxOf(box.width(),box.height()))
        val bitmap=Bitmap.createBitmap((box.width()*factor).toInt().coerceAtLeast(1),
            (box.height()*factor).toInt().coerceAtLeast(1),Bitmap.Config.ARGB_8888)
        try {
            val c=Canvas(bitmap);c.scale(factor,factor);clock.draw(c)
        } catch(t:Throwable) {
            bitmap.recycle();Log.i(TAG,"Samsung clock draw unavailable: ${t.javaClass.simpleName}");return false
        }
        // Current-minute frame only. The normal fallback supplies live time
        // if the plugin clock is suspended after leaving keyguard.
        val rect=floatArrayOf(box.left.toFloat()/root.width,box.top.toFloat()/root.height,
            box.right.toFloat()/root.width,box.bottom.toFloat()/root.height)
        busy=true
        val token=generation
        val who=user
        worker.execute {
            val png=try { ByteArrayOutputStream().use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG,100,out);out.toByteArray()
            } } catch(_:Throwable) { null } finally { bitmap.recycle() }
            main.post {
                busy=false
                if(png==null || png.size !in 1..450000 || token!=generation || activeUser()!=who ||
                    !enabled() || minute!=System.currentTimeMillis()/60000L) return@post
                worker.execute {
                    val ok=runCatching {
                        ctx.contentResolver.call(PrefsContract.BASE_URI,"publish_native_clock",null,Bundle().apply {
                            putByteArray("png",png);putLong("minute",minute);putFloatArray("rect",rect)
                        })?.getBoolean("ok")==true
                    }.getOrDefault(false)
                    main.post {
                        if(ok && generation==token) { lastSamsungMinute=minute;lastMinute=minute;Log.i(TAG,"Samsung clock frame published") }
                    }
                }
            }
        }
        return true
    }
    private fun publish(minute: Long) {
        if (busy || placement.isEmpty() || screenW<=0 || screenH<=0) return
        val ctx=HostApplication.get() ?: return
        val glyphs=placement.mapNotNull { g -> g.view.get()?.let { it to g.bounds } }
        if (glyphs.size!=placement.size) return
        // Validate current numeric time before exporting. Unsupported clocks
        // fail closed; never publish a stale clock or unrelated text.
        val sorted=glyphs.sortedWith(compareBy<Pair<TextView,Rect>> { it.second.top/32 }.thenBy { it.second.left })
        val actual=sorted.joinToString("") { it.first.text?.toString().orEmpty() }.filter { it.isDigit() }.map { Character.digit(it,10) }.joinToString("")
        val cal=java.util.Calendar.getInstance()
        val hour=cal.get(java.util.Calendar.HOUR_OF_DAY)
        val min=cal.get(java.util.Calendar.MINUTE)
        val twelve=if(hour%12==0)12 else hour%12
        val valid=listOf(hour,twelve).flatMap { hh -> listOf(hh.toString() + min.toString().padStart(2,'0'),hh.toString().padStart(2,'0')+min.toString().padStart(2,'0')) }
        if (actual !in valid) return
        val box=Rect(glyphs.first().second)
        glyphs.forEach { box.union(it.second) }
        if (box.isEmpty || box.width()>screenW || box.height()>screenH) return
        val scale=minOf(1f,850f/maxOf(box.width(),box.height()))
        val bitmap=Bitmap.createBitmap((box.width()*scale).toInt().coerceAtLeast(1),
            (box.height()*scale).toInt().coerceAtLeast(1),Bitmap.Config.ARGB_8888)
        try {
            val canvas=Canvas(bitmap)
            canvas.scale(scale,scale)
            for ((v,b) in glyphs) {
                val save=canvas.save()
                try { canvas.translate((b.left-box.left).toFloat(),(b.top-box.top).toFloat()); v.draw(canvas) }
                finally { canvas.restoreToCount(save) }
            }
        } catch (t: Throwable) { bitmap.recycle(); throw t }
        busy=true
        val token=generation
        val who=user
        val rect=floatArrayOf(box.left.toFloat()/screenW,box.top.toFloat()/screenH,
            box.right.toFloat()/screenW,box.bottom.toFloat()/screenH)
        worker.execute {
            val png=try { ByteArrayOutputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.PNG,100,out);out.toByteArray() } }
                catch (_:Throwable) { null } finally { bitmap.recycle() }
            main.post {
                busy=false
                if (png==null || png.size>450000 || token!=generation || activeUser()!=who ||
                    minute!=System.currentTimeMillis()/60000L || !enabled()) return@post
                worker.execute {
                    val ok=runCatching {
                        ctx.contentResolver.call(PrefsContract.BASE_URI,"publish_native_clock",null,Bundle().apply {
                            putByteArray("png",png);putLong("minute",minute);putFloatArray("rect",rect)
                        })
                    }.getOrNull()?.getBoolean("ok")==true
                    main.post {
                        if(ok && generation==token) { lastMinute=minute;Log.i(TAG,"Native clock frame published") }
                    }
                }
            }
        }
    }
}
