package settings.liquid

import android.app.NotificationManager
import android.content.*
import android.content.res.loader.ResourcesLoader
import android.content.res.loader.ResourcesProvider
import android.os.*
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.preference.*
import io.github.neoruaa.glasmio.scaffold.GlasmioScaffold
import io.github.neoruaa.glasmio.ui.*
import java.io.File
import kotlin.math.roundToInt

// The engine runs in the same process. Update its immutable options through
// the same compare-and-set operation as the recovered settings callbacks.
private class Options(app: android.app.Application) {
    val flow = app.javaClass.getField("e").get(app)!!
    val get = flow.javaClass.getMethod("getValue")
    val replace = flow.javaClass.getMethod("h", Any::class.java, Any::class.java)
    val fields = "abcdefghijklmnopqrstuvwxyzABCDEFGH"
    val type = get.invoke(flow)!!.javaClass
    val constructor = type.constructors.single { it.parameterTypes.size == fields.length }
    val members = fields.map { type.getField(it.toString()) }
    fun read() = get.invoke(flow)!!
    fun value(obj: Any, key: Char) = members[fields.indexOf(key)].get(obj)!!
    fun write(key: Char, value: Any) {
        repeat(6) {
            val old = read()
            val args = members.map { it.get(old) }.toTypedArray()
            args[fields.indexOf(key)] = value
            if (replace.invoke(flow,old,constructor.newInstance(*args)) == true) return
        }
        error("Could not update the active panel")
    }
}

class ControlSettings : ComponentActivity() {
    private var active by mutableStateOf(false)
    private var listener by mutableStateOf(false)
    private val options by lazy { Options(application) }
    override fun onCreate(state: Bundle?) {
        val ui = File(codeCacheDir,"settings-ui.apk")
        val loader = ResourcesLoader()
        ParcelFileDescriptor.open(ui,ParcelFileDescriptor.MODE_READ_ONLY).use {
            loader.addProvider(ResourcesProvider.loadFromApk(it))
        }
        resources.addLoaders(loader)
        super.onCreate(state)
        enableEdgeToEdge()
        setContent {
            GlasmioTheme {
                GlasmioScaffold(edgeBlur = true) { insets ->
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                        .padding(insets).padding(horizontal=18.dp,vertical=16.dp),
                        verticalArrangement=Arrangement.spacedBy(20.dp)) {
                        Text("Control Centre",style=IosTypography.largeTitle)
                        PanelOptions()
                    }
                }
            }
        }
    }
    override fun onResume() {
        super.onResume()
        active = Settings.Secure.getString(contentResolver,Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            .orEmpty().split(':').any { ComponentName.unflattenFromString(it)?.className=="io.liquidshade.overlay.ShadeService" }
        listener = getSystemService(NotificationManager::class.java)?.isNotificationListenerAccessGranted(
            ComponentName(packageName,"io.liquidshade.AlertsService")) == true
    }
    private fun launch(intent:Intent) {
        runCatching { startActivity(intent) }.onFailure {
            Toast.makeText(this,"This setting is unavailable on this device.",Toast.LENGTH_SHORT).show()
        }
    }
    private fun engine(mode:String) = launch(Intent().setClassName(packageName,"io.liquidshade.MainActivity").putExtra("screen",mode))

    @Composable private fun Group(label:String, body:@Composable ColumnScope.()->Unit) {
        Column {
            GlasmioPreferenceGroupTitle(label)
            GlasmioGroupedList(content=body)
        }
    }
    @Composable private fun PanelOptions() {
        var snapshot by remember { mutableStateOf(options.read()) }
        LaunchedEffect(Unit) {
            while(true) {
                snapshot = options.read()
                kotlinx.coroutines.delay(450)
            }
        }
        fun write(key:Char,v:Any) {
            options.write(key,v)
            snapshot = options.read()
        }
        @Composable fun toggle(name:String, key:Char, first:Boolean=false) {
            GlasmioSwitchPreference(title={Text(name)}, checked=options.value(snapshot,key) as Boolean,
                onCheckedChange={write(key,it)},rowClickable=true,switchContentDescription=name,showTopSeparator=!first)
        }
        @Composable fun slider(name:String,key:Char) {
            val saved=(options.value(snapshot,key) as Number).toFloat()
            var pending by remember { mutableStateOf<Float?>(null) }
            Column(Modifier.padding(horizontal=18.dp,vertical=10.dp)) {
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                    Text(name,style=IosTypography.body)
                    Text("${(pending?:saved).roundToInt()}%",style=IosTypography.subheadline,color=LocalGlassColors.current.secondaryContent)
                }
                GlasmioSlider(value=pending?:saved,onValueChange={pending=it},modifier=Modifier.fillMaxWidth(),
                    valueRange=0f..100f,onValueChangeFinished={
                        pending?.let { if(key=='A') write(key,it.roundToInt()) else write(key,it) }
                        pending=null
                    })
            }
        }
        Group("Access") {
            GlasmioPreferenceEntry(title={Text("Accessibility")},description=if(active) "Service enabled" else "Enable Liquid Shade to open the panel over apps",
                onClick={launch(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))},showTopSeparator=false)
            toggle("Swipe down on the right",'b')
            GlasmioPreferenceEntry(title={Text("Preview Control Centre")},description="Tap + in the panel to edit its layout",
                onClick={engine("preview")})
        }
        Group("Appearance") {
            slider("Glass strength",'A')
            slider("Control blur",'C')
            slider("Background blur",'D')
            toggle("App background",'e')
            toggle("Battery percentage",'j')
        }
        GlasmioGroupedTableFooter("App background uses one temporary screenshot for blur each time you open the panel. It is never saved.")
        Group("Controls") {
            GlasmioListPreference(title={Text("Control expansion")},selectedValue=options.value(snapshot,'m') as Boolean,
                values=listOf(false,true), valueText={if(it) "Legacy · Island" else "iOS"},onValueSelected={write('m',it)},showTopSeparator=false)
            toggle("Media player page",'n')
            toggle("Connectivity page",'o')
            toggle("Connect tiles automatically",'r')
            toggle("Wake sleeping tiles",'s')
        }
        GlasmioGroupedTableFooter("Waking an inactive tile may briefly open Android Quick Settings behind Control Centre.")
        Group("Connection") {
            GlasmioPreferenceEntry(title={Text("Brightness and rotation")},description=if(Settings.System.canWrite(this@ControlSettings)) "Allowed" else "Allow changes to system settings",showTopSeparator=false,
                onClick={launch(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,android.net.Uri.parse("package:$packageName")))})
            GlasmioPreferenceEntry(title={Text("Do Not Disturb")},description=if(getSystemService(NotificationManager::class.java)?.isNotificationPolicyAccessGranted == true) "Allowed" else "Allow Focus mode controls",
                onClick={launch(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))})
            GlasmioPreferenceEntry(title={Text("Media and timer access")},description=if(listener) "Enabled" else "Allow notification access for playback and timers",
                onClick={launch(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))})
            GlasmioPreferenceEntry(title={Text("Pairing and permissions")},description="Shizuku, wireless pairing and device switches",
                onClick={engine("connect")})
        }
    }
}
