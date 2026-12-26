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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.widget.Toast
import android.net.Uri
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.backbar.crystal.data.source.CoverClockPack

@Composable
internal fun CoverClockEditor(settings:GlassSettings,viewModel:SettingsViewModel) {
    val style=settings.level(GlassLevel.COVER_CLOCK_STYLE)
    var size by remember(settings.level(GlassLevel.COVER_CLOCK_SIZE)) { mutableFloatStateOf(settings.level(GlassLevel.COVER_CLOCK_SIZE)) }
    var position by remember(settings.level(GlassLevel.COVER_CLOCK_POSITION)) { mutableFloatStateOf(settings.level(GlassLevel.COVER_CLOCK_POSITION)) }
    var hue by remember(settings.level(GlassLevel.COVER_CLOCK_COLOR)) { mutableFloatStateOf(settings.level(GlassLevel.COVER_CLOCK_COLOR)) }
    val design=CoverClockDesign.of(style,size,position,hue)
    val renderer=remember { CoverClockRenderer() }
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var pack by remember { mutableStateOf<CoverClockPack.Design?>(null) }
    var importing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { pack=withContext(Dispatchers.IO) { CoverClockPack.local(context) } }
    var pendingUri by remember { mutableStateOf<Uri?>(null) }
    var choices by remember { mutableStateOf<List<CoverClockPack.FontChoice>>(emptyList()) }
    fun applyPack(uri:Uri,selected:String?=null) {
        importing=true
        scope.launch {
            try {
                val result=withContext(Dispatchers.IO) { runCatching { CoverClockPack.import(context,uri,selected) } }
                result.onSuccess { imported ->
                    pack=imported
                    viewModel.onLevelChange(GlassLevel.COVER_CLOCK_SIZE,imported.size)
                    viewModel.onLevelChange(GlassLevel.COVER_CLOCK_POSITION,imported.position)
                    viewModel.onLevelChange(GlassLevel.COVER_CLOCK_COLOR,imported.hue)
                    viewModel.onLevelChange(GlassLevel.COVER_CLOCK_STYLE,6f)
                    Toast.makeText(context,"Imported: "+imported.name,Toast.LENGTH_SHORT).show()
                }.onFailure {
                    Toast.makeText(context,"Import failed: "+(it.message ?: "Unreadable font").take(140),Toast.LENGTH_LONG).show()
                }
            } finally { importing=false }
        }
    }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri!=null && !importing) {
            importing=true
            scope.launch {
                var handedOff=false
                try {
                    val result=withContext(Dispatchers.IO) { runCatching { CoverClockPack.choices(context,uri) } }
                    result.onSuccess { found ->
                        if(found.size>1) {
                            choices=withContext(Dispatchers.IO) {
                                runCatching {CoverClockPack.previews(context,uri,found)}.getOrElse {
                                    found.map {CoverClockPack.FontChoice(it,null)}
                                }
                            }
                            pendingUri=uri
                        }
                        else { handedOff=true;applyPack(uri,found.singleOrNull()) }
                    }.onFailure {
                        Toast.makeText(context,"Import failed: "+(it.message ?: "Unsupported file").take(140),Toast.LENGTH_LONG).show()
                    }
                } finally { if(!handedOff && pendingUri==null) importing=false }
            }
        }
    }
    if(pendingUri!=null) AlertDialog(
        onDismissRequest={pendingUri=null;choices=emptyList();importing=false},
        title={Text("Choose clock font")},
        text={Column(Modifier.heightIn(max=340.dp).verticalScroll(rememberScrollState())) {
            choices.forEach { choice ->
                TextButton(modifier=Modifier.fillMaxWidth(),onClick={
                    val uri=pendingUri
                    pendingUri=null;choices=emptyList()
                    if(uri!=null)applyPack(uri,choice.entry)
                }) {
                    Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally) {
                        if(choice.font!=null) Canvas(Modifier.fillMaxWidth().height(54.dp)) {
                            renderer.drawSample(drawContext.canvas.nativeCanvas,this.size.width,this.size.height,1,choice.font)
                        }
                        Text(choice.entry.substringAfterLast('/'))
                        if(choice.font==null) Text("Preview unavailable · tap to import",fontSize=11.sp)
                    }
                }
            }
        }},
        confirmButton={TextButton(onClick={pendingUri=null;choices=emptyList();importing=false}) {Text("Cancel")}}
    )
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while(true) { now=System.currentTimeMillis();delay(1000L) } }
    GlassContainer(RoundedCornerShape(20.dp),Modifier.fillMaxWidth(),exportForControls=false) {
        Column(Modifier.fillMaxWidth().padding(13.dp),horizontalAlignment=Alignment.CenterHorizontally) {
            Text("Home cover clock",color=Color.White,fontSize=17.sp)
            Text("Default: your Samsung lock-screen clock. Custom clocks are optional.",color=Color(0xFFA6A8B1),fontSize=12.sp)
            if(design.custom && (design.style!=6 || pack!=null)) {
                Canvas(Modifier.padding(vertical=12.dp).width(150.dp).aspectRatio(.46f)
                    .background(Color(0xFF111215),RoundedCornerShape(18.dp))) {
                    renderer.draw(drawContext.canvas.nativeCanvas,context,this.size.width,this.size.height,design,1f,now,pack)
                }
                Text("Live preview",color=Color(0xFFA6A8B1),fontSize=12.sp)
            }
            val styles=listOf("Lock-screen default","Thin","Bold","Serif","Stacked","Mono","Imported")
            for(pair in styles.withIndex().chunked(2)) Row(Modifier.fillMaxWidth()) {
                for((index,label) in pair) TextButton(
                    enabled=index!=6 || pack!=null,
                    onClick={viewModel.onLevelChange(GlassLevel.COVER_CLOCK_STYLE,index.toFloat())},
                    modifier=Modifier.weight(1f)) {
                    Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally) {
                        if(index in 1..5 || (index==6 && pack?.font!=null)) {
                            Canvas(Modifier.fillMaxWidth().height(42.dp)) {
                                renderer.drawSample(drawContext.canvas.nativeCanvas,this.size.width,this.size.height,index,if(index==6)pack?.font else null)
                            }
                        }
                        Text(if(design.style==index) "✓ $label" else label,
                            color=if(design.style==index) Color(0xFF77B7FF) else Color.White,fontSize=12.sp)
                    }
                }
            }
            TextButton(enabled=!importing,onClick={picker.launch(arrayOf("*/*"))}) {
                Text(if(importing) "Importing…" else "Import clock ZIP / APK / font")
            }
            Text(pack?.name?.let {"Imported font family: $it"} ?: "Choose a TTF/OTF font, ZIP archive or compatible APK",
                color=Color(0xFFA6A8B1),fontSize=12.sp)
            if(pack!=null) TextButton(enabled=!importing,onClick={
                importing=true
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) { CoverClockPack.remove(context) }
                        pack=null
                        if(design.style==6) viewModel.onLevelChange(GlassLevel.COVER_CLOCK_STYLE,0f)
                    } finally { importing=false }
                }
            }) {Text("Remove imported clock")}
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
