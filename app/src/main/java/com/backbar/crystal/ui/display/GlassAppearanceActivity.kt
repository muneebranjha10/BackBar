package com.backbar.crystal.ui.display

import android.os.Bundle
import android.graphics.Color as AndroidColor
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.ui.text.font.FontWeight
import io.github.neoruaa.glasmio.core.LocalGlasmioTextStyles
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import com.backbar.crystal.R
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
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
import io.github.neoruaa.glasmio.glass.render.backdrops.layerBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberLayerBackdrop
import com.kyant.shapes.Capsule
import com.backbar.crystal.ui.components.glass
import io.github.neoruaa.glasmio.ui.GlasmioSwitch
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
            GlassLayerTheme(dark = true, greenSwitches = true, glassTint = GlobalGlassTint.fraction(draft)) {
                PageScaffold("Liquid Glass", onBack = { finish() }) {
                    item(key = "scene") {
                        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 18.dp)) {
                            AppearancePreview()
                        }
                    }
                    item(key = "amount") {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                            Row(Modifier.fillMaxWidth().height(52.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                AppearanceIcon(R.drawable.ic_glass_clear, "Clear") {
                                    draft=0f; save()
                                }
                                LiquidSlider(
                                    value = draft, onValueChange = { draft = it },
                                    valueRange = 0f..100f, backdrop = LocalBackdrop.current,
                                    modifier = Modifier.weight(1f).padding(horizontal = 7.dp)
                                        .semantics { contentDescription = "Liquid Glass tint" },
                                    onValueChangeFinished = { save() }
                                )
                                AppearanceIcon(R.drawable.ic_glass_tinted, "Tinted") {
                                    draft=100f; save()
                                }
                            }
                            Text("Drag the slider to adjust tint. Try the preview switch above without changing any settings.",
                                color=Color(0xFF8E8E93),style=LocalGlasmioTextStyles.current.subheadline,fontWeight=FontWeight.SemiBold,
                                modifier=Modifier.padding(top=7.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppearanceIcon(icon: Int, label: String, onClick: () -> Unit) {
    Box(Modifier.size(32.dp).clickable(role=Role.Button,onClick=onClick),
        contentAlignment=Alignment.Center) {
        Image(painterResource(icon),contentDescription=label,
            colorFilter=ColorFilter.tint(Color(0xFF8E8E93)),modifier=Modifier.size(22.dp))
    }
}

/** Original illustrative landscape; live lens samples this actual preview layer. */
@Composable
private fun AppearancePreview() {
    var demoOn by rememberSaveable { mutableStateOf(true) }
    val backdrop = rememberLayerBackdrop()
    // Adapted from the Glasmio 0.1.7 demo. The switch is local to this scene.
    val surface = if (demoOn) Modifier.glass(backdrop, Capsule())
        else Modifier.background(Color(0xFF303033), Capsule())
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
        GlasmioSwitch(
            checked = demoOn, onTintColor = Color(0xFF30D158), onCheckedChange = { demoOn = it }, backdrop = backdrop,
            modifier = Modifier.align(Alignment.TopEnd).padding(24.dp)
                .semantics { contentDescription = "Show glass on search controls" }
        )
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(16.dp),
            horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.size(46.dp).then(surface),
                contentAlignment=Alignment.Center) {
                Image(painterResource(R.drawable.ic_glass_preview_menu),null,
                    colorFilter=ColorFilter.tint(Color.White),modifier=Modifier.size(20.dp))
            }
            Box(Modifier.weight(1f).height(46.dp).then(surface),
                contentAlignment=Alignment.CenterStart) {
                Row(Modifier.padding(horizontal=13.dp),verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(7.dp)) {
                    Image(painterResource(R.drawable.ic_glass_preview_search),null,
                        colorFilter=ColorFilter.tint(Color.White.copy(alpha=.85f)),modifier=Modifier.size(17.dp))
                    Text("Search",color=Color.White.copy(alpha=.85f),style=LocalGlasmioTextStyles.current.headline, maxLines=1)
                }
            }
        }
    }
}
