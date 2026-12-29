package tabs.samsung324

import android.graphics.Canvas
import android.graphics.RectF
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.*
import androidx.savedstate.*
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.glass.render.Backdrop
import io.github.neoruaa.glasmio.icons.*
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.*

private class Owner : LifecycleOwner, SavedStateRegistryOwner {
    override val lifecycle = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)
    override val savedStateRegistry get() = saved.savedStateRegistry
    init {
        saved.performAttach()
        saved.performRestore(null)
        lifecycle.currentState = Lifecycle.State.RESUMED
    }
}

private data class Item(val label:String, val symbol:SfSymbol)
private fun names(pkg:String):List<Item> = when(pkg) {
    "com.samsung.android.dialer" -> listOf(Item("Keypad",SfSymbol.House),Item("Recents",SfSymbol.Clock),Item("Contacts",SfSymbol.PersonFilled))
    "com.sec.android.app.clockpackage" -> listOf(Item("Alarm",SfSymbol.Star),Item("World clock",SfSymbol.Safari),Item("Stopwatch",SfSymbol.ClockFilled),Item("Timer",SfSymbol.ArrowClockwise))
    "com.sec.android.gallery3d" -> listOf(Item("Pictures",SfSymbol.Heart),Item("Albums",SfSymbol.SquareStack),Item("Collections",SfSymbol.Layers),Item("Menu",SfSymbol.Ellipsis),Item("Search",SfSymbol.Search))
    else -> emptyList()
}
private val symbols=GlasmioIconResolver { key ->
    when(key) {
        "house" -> Icons.Outlined.Dialpad
        "clock" -> Icons.Outlined.History
        "person.fill" -> Icons.Outlined.Contacts
        "star" -> Icons.Outlined.Alarm
        "safari" -> Icons.Outlined.Public
        "clock.fill" -> Icons.Outlined.Timer
        "arrow.clockwise" -> Icons.Outlined.HourglassEmpty
        "heart" -> Icons.Outlined.Photo
        "square.stack" -> Icons.Outlined.PhotoLibrary
        "square.3.layers.3d" -> Icons.Outlined.CollectionsBookmark
        "ellipsis" -> Icons.Outlined.Menu
        "magnifyingglass" -> Icons.Outlined.Search
        else -> null
    }
}
private fun label(v:View?,depth:Int=0):String? {
    if(v==null || depth>4)return null
    if(v is TextView)return v.text?.toString()?.takeIf{it.isNotBlank() && it.length<=18 && it.any(Char::isLetter)}
    if(v is ViewGroup)for(i in 0 until v.childCount)label(v.getChildAt(i),depth+1)?.let{return it}
    return null
}

class Dock(private val host:FrameLayout) : FrameLayout(host.context) {
    private val owner=Owner()
    private val scope=CoroutineScope(AndroidUiDispatcher.Main+SupervisorJob())
    private val composer=Recomposer(scope.coroutineContext)
    private val content=ComposeView(context)
    private val defaults=names(context.packageName)
    private val tap=host.javaClass.getMethod("tab324",Int::class.javaPrimitiveType)
    private val paintScene=host.javaClass.getMethod("scene324",Canvas::class.java,RectF::class.java)
    private var selected by mutableIntStateOf(0)
    private var dark by mutableStateOf(false)
    private var items by mutableStateOf(emptyList<GlasmioTabItem<Int>>())
    private var source: ViewGroup?=null
    private var dead=false
    private var ready=false
    private var pendingUntil=0L
    private var revision by mutableIntStateOf(0)
    private val scene=object:Backdrop {
        override val isCoordinatesDependent=false
        private val rect=RectF()
        override fun DrawScope.drawBackdrop(density:Density, coordinates:LayoutCoordinates?,layerBlock:(GraphicsLayerScope.()->Unit)?){
            @Suppress("UNUSED_VARIABLE") val observed=revision
            if(host.width<=0 || host.height<=0)return
            val c=drawContext.canvas.nativeCanvas
            val save=c.save()
            try {
                c.scale(size.width/host.width,size.height/host.height)
                rect.set(0f,0f,host.width.toFloat(),host.height.toFloat())
                paintScene.invoke(host,c,rect)
            }finally{c.restoreToCount(save)}
        }
    }
    private val scroll=android.view.ViewTreeObserver.OnScrollChangedListener { revision++ }
    private fun choose(index:Int){
        if(dead || index !in items.indices)return
        val before=selected
        selected=index
        pendingUntil=android.os.SystemClock.uptimeMillis()+350
        try {tap.invoke(host,index)}catch(e:Exception){selected=before;Log.e("Liquid324","Tab dispatch failed",e)}
    }
    private val attach=Runnable {
        if(dead || !host.isAttachedToWindow)return@Runnable
        try {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            content.setParentCompositionContext(composer)
            scope.launch {composer.runRecomposeAndApplyChanges()}
            addView(content,LayoutParams(-1,-1))
            content.setContent {
                if(items.isNotEmpty()){
                    GlasmioTheme(isDark=dark) {
                        CompositionLocalProvider(LocalGlasmioIconResolver provides symbols) {
                            GlasmioNavigationBar(
                                items=items,selectedKey=selected,onSelected=::choose,onReselect=::choose,
                                onExpand={},compactProgress=remember{mutableStateOf(0f)},compactSize=58.dp,
                                modifier=Modifier.fillMaxWidth(),backdrop=scene,
                                style=GlasmioNavigationBarStyle.Portrait
                            )
                        }
                    }
                    SideEffect { if(!ready){ready=true;host.postInvalidateOnAnimation()} }
                }
            }
            host.addView(this,LayoutParams(-1,-1))
            host.viewTreeObserver.addOnScrollChangedListener(scroll)
            Log.i("Liquid324","Glasmio attached "+context.packageName)
        }catch(e:Throwable){Log.e("Liquid324","Dock unavailable",e);disposeDock()}
    }
    init { clipChildren=false;host.post(attach) }
    fun updateDock(row:ViewGroup?,count:Int,current:Int,isDark:Boolean) {
        if(dead)return
        dark=isDark
        if(count !in 3..defaults.size){items=emptyList();return}
        if(source!==row || count!=items.size){
            source=row
            items=(0 until count).map { i ->
                val item=defaults[i]
                val title=label(row?.getChildAt(i))?:item.label
                val symbol=when(title.lowercase()){
                    "menu"->SfSymbol.Ellipsis
                    "search"->SfSymbol.Search
                    "stories"->SfSymbol.Layers
                    else->item.symbol
                }
                GlasmioTabItem(i,title,symbol)
            }
        }
        if(current in items.indices && (current==selected || android.os.SystemClock.uptimeMillis()>pendingUntil)){
            if(current!=selected)revision++
            selected=current
        }
    }
    fun liveDock()=ready && !dead && items.isNotEmpty() && parent===host && width>0 && height>0
    fun disposeDock(){
        if(dead)return
        dead=true
        host.removeCallbacks(attach)
        if(host.viewTreeObserver.isAlive)host.viewTreeObserver.removeOnScrollChangedListener(scroll)
        content.disposeComposition()
        owner.lifecycle.currentState=Lifecycle.State.DESTROYED
        composer.cancel()
        scope.cancel()
        if(parent===host)host.post{host.removeView(this)}
        source=null
    }
}
