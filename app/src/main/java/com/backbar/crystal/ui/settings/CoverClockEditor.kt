package com.backbar.crystal.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.backbar.crystal.domain.model.CoverClockDesign
import com.backbar.crystal.domain.model.GlassLevel
import com.backbar.crystal.domain.model.GlassSettings
import com.backbar.crystal.ui.components.CoverClockRenderer
import com.backbar.crystal.ui.components.GlassContainer
import kotlinx.coroutines.delay

@Composable
internal fun CoverClockEditor(settings:GlassSettings,viewModel:SettingsViewModel) {
    val style=settings.level(GlassLevel.COVER_CLOCK_STYLE)
    var size by remember(settings.level(GlassLevel.COVER_CLOCK_SIZE)) { mutableFloatStateOf(settings.level(GlassLevel.COVER_CLOCK_SIZE)) }
    var position by remember(settings.level(GlassLevel.COVER_CLOCK_POSITION)) { mutableFloatStateOf(settings.level(GlassLevel.COVER_CLOCK_POSITION)) }
    var hue by remember(settings.level(GlassLevel.COVER_CLOCK_COLOR)) { mutableFloatStateOf(settings.level(GlassLevel.COVER_CLOCK_COLOR)) }
    val design=CoverClockDesign.of(style,size,position,hue)
    val renderer=remember { CoverClockRenderer() }
    val context=LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while(true) { now=System.currentTimeMillis();delay(1000L) } }
    GlassContainer(RoundedCornerShape(20.dp),Modifier.fillMaxWidth(),exportForControls=false) {
        Column(Modifier.fillMaxWidth().padding(13.dp),horizontalAlignment=Alignment.CenterHorizontally) {
            Text("Home cover clock",color=Color.White,fontSize=17.sp)
            Text("Design your own live clock or use Samsung's native clock.",color=Color(0xFFA6A8B1),fontSize=12.sp)
            if(design.custom) {
                Canvas(Modifier.padding(vertical=12.dp).width(150.dp).aspectRatio(.46f)
                    .background(Color(0xFF182538),RoundedCornerShape(18.dp))) {
                    renderer.draw(drawContext.canvas.nativeCanvas,context,this.size.width,this.size.height,design,1f,now)
                }
                Text("Live preview",color=Color(0xFFA6A8B1),fontSize=12.sp)
            }
            val styles=listOf("Native","Thin","Bold","Serif","Stacked","Mono")
            for(pair in styles.withIndex().chunked(2)) Row(Modifier.fillMaxWidth()) {
                for((index,label) in pair) TextButton(
                    onClick={viewModel.onLevelChange(GlassLevel.COVER_CLOCK_STYLE,index.toFloat())},
                    modifier=Modifier.weight(1f)) {
                    Text(if(design.style==index) "✓ $label" else label,
                        color=if(design.style==index) Color(0xFF77B7FF) else Color.White)
                }
            }
            if(design.custom) {
                LevelSlider("Size",settings.level(GlassLevel.COVER_CLOCK_SIZE),38f,false,true,
                    {viewModel.onLevelChange(GlassLevel.COVER_CLOCK_SIZE,it)}, {viewModel.onLevelReset(GlassLevel.COVER_CLOCK_SIZE)},
                    onDraft={size=it},min=8f)
                LevelSlider("Vertical position",settings.level(GlassLevel.COVER_CLOCK_POSITION),65f,false,true,
                    {viewModel.onLevelChange(GlassLevel.COVER_CLOCK_POSITION,it)}, {viewModel.onLevelReset(GlassLevel.COVER_CLOCK_POSITION)},
                    onDraft={position=it},min=8f)
                LevelSlider("Color hue (0 = white)",settings.level(GlassLevel.COVER_CLOCK_COLOR),360f,true,true,
                    {viewModel.onLevelChange(GlassLevel.COVER_CLOCK_COLOR,it)}, {viewModel.onLevelReset(GlassLevel.COVER_CLOCK_COLOR)},
                    onDraft={hue=it})
                TextButton(onClick={
                    viewModel.onLevelReset(GlassLevel.COVER_CLOCK_SIZE)
                    viewModel.onLevelReset(GlassLevel.COVER_CLOCK_POSITION)
                    viewModel.onLevelReset(GlassLevel.COVER_CLOCK_COLOR)
                }) { Text("Reset design") }
            }
        }
    }
}
