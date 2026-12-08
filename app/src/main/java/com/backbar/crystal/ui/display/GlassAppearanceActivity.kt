package com.backbar.crystal.ui.display

import android.os.Bundle
import android.graphics.Color as AndroidColor
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import com.backbar.crystal.GlassLayerApp
import com.backbar.crystal.domain.model.GlassLevel
import com.backbar.crystal.domain.model.GlobalGlassTint
import com.backbar.crystal.data.source.PrefKeys
import com.backbar.crystal.data.source.PrefsStorage
import com.backbar.crystal.ui.components.LocalBackdrop
import com.backbar.crystal.ui.components.PageScaffold
import com.backbar.crystal.ui.components.liquid.LiquidSlider
import com.backbar.crystal.ui.theme.GlassLayerTheme
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.highlight.Highlight
import com.kyant.shapes.Capsule
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class GlassAppearanceActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT))
        val container = (application as GlassLayerApp).container
        val stored = PrefsStorage.of(this).getFloat(PrefKeys.GLOBAL_GLASS_TINT,0f)
        setContent {
            var draft by rememberSaveable { mutableFloatStateOf(GlobalGlassTint.fraction(stored)*100f) }
            fun save() {
                val value = draft.roundToInt().coerceIn(0,100).toFloat()
                lifecycleScope.launch { container.setLevel(GlassLevel.GLOBAL_GLASS_TINT,value) }
            }
            GlassLayerTheme(dark = true) {
                PageScaffold("Liquid Glass", onBack = { finish() }) {
                    item(key = "scene") { AppearancePreview(GlobalGlassTint.fraction(draft)) }
                    item(key = "amount") {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Clear",color=Color(0xFFB4B4BA),fontSize=12.sp)
                                Text("Tinted",color=Color(0xFFB4B4BA),fontSize=12.sp)
                            }
                            Box(Modifier.fillMaxWidth().height(56.dp).padding(horizontal=12.dp)
                                .semantics {
                                    contentDescription = "Liquid Glass tint"
                                    progressBarRangeInfo = ProgressBarRangeInfo(draft,0f..100f)
                                    setProgress { next -> draft=next.coerceIn(0f,100f); save(); true }
                                }, contentAlignment=Alignment.Center) {
                                LiquidSlider(value=draft, onValueChange={ draft=it },
                                    valueRange=0f..100f, backdrop=LocalBackdrop.current,
                                    onValueChangeFinished={ save() })
                            }
                            Text("Clear is more transparent and tinted increases opacity, adding contrast to content and controls.",
                                color=Color(0xFF9A9A9F),fontSize=13.sp,lineHeight=18.sp)
                        }
                    }
                }
            }
        }
    }
}

/** Original illustrative landscape; live lens samples this actual preview layer. */
@Composable
private fun AppearancePreview(amount: Float) {
    val backdrop = rememberLayerBackdrop()
    Box(Modifier.fillMaxWidth().aspectRatio(1.04f).clip(RoundedCornerShape(30.dp))) {
        Canvas(Modifier.fillMaxSize().layerBackdrop(backdrop)) {
            val w=size.width; val h=size.height
            drawRect(Brush.verticalGradient(listOf(Color(0xFF84C5F5),Color(0xFFC9E0E9),Color(0xFF496E38))))
            fun polygon(points: List<Offset>, color: Color) {
                val p=Path().apply { moveTo(points[0].x,points[0].y); points.drop(1).forEach { lineTo(it.x,it.y) };close() }
                drawPath(p,color)
            }
            // Curved modern architectural facade, with alternating reflective glazing.
            polygon(listOf(Offset(w*.22f,h*.45f),Offset(w,h*.04f),Offset(w,h*.64f),Offset(w*.24f,h*.65f)),Color(0xFF203E4B))
            for(i in 0..5) {
                val y=h*(.05f+i*.09f)
                polygon(listOf(Offset(w*.22f,y+h*.38f),Offset(w,y),Offset(w,y+h*.045f),Offset(w*.22f,y+h*.405f)),Color(0xFFE0DED0))
            }
            drawRect(Color(0xFF395425),Offset(0f,h*.65f),Size(w,h*.35f))
            for(i in 0..20) {
                val x=w*((i*37)%101)/100f
                val y=h*(.65f+(i%4)*.025f)
                drawCircle(if(i%2==0) Color(0xFF365E2C) else Color(0xFF5E8240),w*(.055f+(i%3)*.012f),Offset(x,y))
            }
            drawRect(Brush.verticalGradient(listOf(Color.Transparent,Color(0x99000000)),startY=h*.65f,endY=h),Offset(0f,h*.65f),Size(w,h*.35f))
        }
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(16.dp),
            horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.size(46.dp).drawBackdrop(backdrop=backdrop,shape={ Capsule() },
                effects={ lens(10.dp.toPx(),16.dp.toPx(),chromaticAberration=true) },
                highlight={ Highlight.Ambient },
                onDrawSurface={drawRect(Color.Black.copy(alpha=GlobalGlassTint.opacity(.12f,amount)))}),
                contentAlignment=Alignment.Center) { Text("☰",color=Color.White,fontSize=21.sp) }
            Box(Modifier.weight(1f).height(46.dp).drawBackdrop(backdrop=backdrop,shape={ Capsule() },
                effects={ lens(10.dp.toPx(),16.dp.toPx(),chromaticAberration=true) },
                highlight={ Highlight.Ambient },
                onDrawSurface={drawRect(Color.Black.copy(alpha=GlobalGlassTint.opacity(.12f,amount)))}),
                contentAlignment=Alignment.CenterStart) {
                Text("⌕  Search",color=Color.White,modifier=Modifier.padding(horizontal=16.dp),fontSize=16.sp)
            }
        }
    }
}
