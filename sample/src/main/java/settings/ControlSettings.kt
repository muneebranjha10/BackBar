package settings.liquid

import android.app.NotificationManager
import androidx.activity.compose.BackHandler
import androidx.activity.SystemBarStyle
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.*
import androidx.compose.ui.draw.clip
import io.github.neoruaa.glasmio.icons.*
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
        enableEdgeToEdge(statusBarStyle=SystemBarStyle.dark(0),navigationBarStyle=SystemBarStyle.dark(0))
        step=prefs.getInt("step",0).coerceIn(0,grants().lastIndex)
        fromGuide=state?.getBoolean("fromGuide")?:false
        awaiting=state?.getInt("awaiting")?:-1
        page=state?.getString("route")?:when {
            intent.action=="io.liquidshade.SHOW_PAIRING" || intent.getStringExtra("screen")=="connect" -> "pair"
            prefs.getBoolean("seen",false) -> "home"
            else -> "welcome"
        }
        update()
        setContent { GlasmioIconProvider { GlasmioTheme(isDark=true){ Layout() } } }
    }
    private val prefs by lazy { getSharedPreferences("xel.setup",0) }
    private val bridge by lazy { Connection(application) }
    private var page by mutableStateOf("welcome")
    private var step by mutableIntStateOf(0)
    private var revision by mutableIntStateOf(0)
    private var shizuku by mutableIntStateOf(0)
    private var awaiting by mutableIntStateOf(-1)
    private var fromGuide=false
    private val pkg get()=android.net.Uri.parse("package:$packageName")
    private val managerName="moe.shizuku.privileged.api"
    private val receiver get()=ComponentName(packageName,"io.liquidshade.access.RecoveryReceiver")
    private val permission = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()) {
        update()
        if(it.values.any { ok-> !ok }) note("Access was not granted. You can retry or open App info.")
    }
    private fun note(msg:String)=Toast.makeText(this,msg,Toast.LENGTH_SHORT).show()
    private fun attempt(action:()->Unit) {
        runCatching { action() }.onFailure { note("Could not complete this action. Check the service and try again.") }
    }
    private fun update(){
        active=Settings.Secure.getString(contentResolver,Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            .orEmpty().split(':').any { ComponentName.unflattenFromString(it)==ComponentName(packageName,"io.liquidshade.overlay.ShadeService") }
        listener=getSystemService(NotificationManager::class.java)?.isNotificationListenerAccessGranted(ComponentName(packageName,"io.liquidshade.AlertsService"))==true
        val new=bridge.shizuku()
        if(new==2 && shizuku!=2) runCatching { bridge.refresh() }
        shizuku=new
        revision++
    }
    private fun go(target:String) {
        awaiting=-1
        page=target
    }
    private fun home(){
        prefs.edit().putBoolean("seen",true).apply()
        go("home")
    }
    private fun guide(index:Int){
        step=index
        prefs.edit().putInt("step",index).apply()
        go("guide")
    }
    private fun back(){
        when(page) {
            "guide" -> if(step>0) guide(step-1) else go("welcome")
            "pair" -> if(fromGuide) guide(step) else go("home")
            "welcome","home" -> finish()
            else -> go("home")
        }
    }
    override fun onResume(){ super.onResume(); update() }
    override fun onSaveInstanceState(out:Bundle){
        out.putString("route",page)
        out.putBoolean("fromGuide",fromGuide)
        out.putInt("awaiting",awaiting)
        super.onSaveInstanceState(out)
    }
    private fun launch(intent:Intent) { attempt { startActivity(intent) } }
    private fun preview()=launch(Intent().setClassName(packageName,"io.liquidshade.MainActivity").putExtra("screen","preview"))
    private fun pairing(){ fromGuide=page=="guide";go("pair") }
    private fun appInfo()=launch(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,pkg))
    private fun openManager(){
        val intent=packageManager.getLaunchIntentForPackage(managerName)
        if(intent!=null) launch(intent)
        else launch(Intent(Intent.ACTION_VIEW,android.net.Uri.parse("https://shizuku.rikka.app/download/")))
    }
    private class Grant(val label:String,val symbol:String,val detail:String,val action:String,val ok:Boolean,val ask:()->Unit)
    private fun grants():List<Grant> {
        val list=mutableListOf<Grant>()
        fun add(name:String,sym:String,why:String,action:String,ok:Boolean,request:()->Unit){
            list.add(Grant(name,sym,why,action,ok,request))
        }
        fun runtime(name:String,sym:String,why:String,vararg permissions:String){
            val missing=permissions.filter { checkSelfPermission("android.permission."+it)!=android.content.pm.PackageManager.PERMISSION_GRANTED }
            add(name,sym,why,"Allow access",missing.isEmpty()){
                permission.launch(permissions.map { "android.permission."+it }.toTypedArray())
            }
        }
        add("Accessibility","hand.raised.fill","Select xel Cc in Installed apps and enable the service for the right-edge swipe. App background can take a temporary screenshot for blur.","Open Accessibility",active){ launch(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        val installed=packageManager.getLaunchIntentForPackage(managerName)!=null
        add("Shizuku","bolt.fill",when(shizuku){
            0 -> "Start Shizuku on your phone, then return here to authorize xel Cc. Wireless pairing is also available."
            1 -> "Allow xel Cc to use Shizuku for privileged system switches. Approve only if you trust this build."
            else -> "Shizuku is running and xel Cc has permission."
        },if(shizuku==1) "Authorize xel Cc" else if(installed) "Open Shizuku" else "Get Shizuku",shizuku==2){
            if(shizuku==1) bridge.requestShizuku() else openManager()
        }
        if(Build.VERSION.SDK_INT>=33) runtime("Notifications","bell.fill","Show pairing progress and the stop action for background services.","POST_NOTIFICATIONS")
        add("Media and timers","music.note","Notification access lets xel Cc read notifications to find playback sessions and running timers.","Open notification access",listener){launch(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))}
        add("Brightness and rotation","sun.max.fill","Allow system settings changes for the brightness slider and rotation switch.","Open system settings",Settings.System.canWrite(this)){launch(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,pkg))}
        add("Do Not Disturb","moon.fill","Let the Focus switch control interruptions.", "Open Do Not Disturb",getSystemService(NotificationManager::class.java)?.isNotificationPolicyAccessGranted==true){launch(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))}
        runtime("Camera","flashlight.on.fill","Use the flashlight control.","CAMERA")
        runtime("Phone status","simcard.fill","Read SIM and mobile network status for the connectivity controls.","READ_PHONE_STATE")
        if(Build.VERSION.SDK_INT>=33) runtime("Nearby devices","antenna.radiowaves.left.and.right","Find Bluetooth devices and Wi-Fi connections.","BLUETOOTH_CONNECT","BLUETOOTH_SCAN")
        else runtime("Nearby devices","antenna.radiowaves.left.and.right","Find and connect to Bluetooth devices.","BLUETOOTH_CONNECT","BLUETOOTH_SCAN")
        runtime("Wi-Fi scanning","wifi","Android uses location access for Wi-Fi scan results. Choose precise access while using the app for nearby network names.","ACCESS_COARSE_LOCATION","ACCESS_FINE_LOCATION")
        if(Build.VERSION.SDK_INT>=31) add("Alarms and timers","timer","Allow exact alarms for timers started from Control Centre.","Open alarms",getSystemService(android.app.AlarmManager::class.java)?.canScheduleExactAlarms()==true){launch(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,pkg))}
        add("Background activity","battery.100","In App info, choose Battery and Unrestricted to keep the gesture and switches available.","Open App info",getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(packageName)==true){appInfo()}
        return list
    }
    @Composable private fun Symbol(name:String,size:Int=24){
        SfIcon(name,null,tint=Color.White,size=size.dp)
    }
    @Composable private fun Action(label:String,primary:Boolean=false,onTap:()->Unit){
        Box(Modifier.fillMaxWidth().background(if(primary)Color(0xff255ec4) else Color(0x33ffffff),RoundedCornerShape(28.dp)).clip(RoundedCornerShape(28.dp))){
            GlasmioPreferenceEntry(title={Text(label,style=IosTypography.headline,color=Color.White)},showTopSeparator=false,onClick=onTap)
        }
    }
    @Composable private fun Link(label:String,detail:String,iconName:String,first:Boolean=false,ok:Boolean=false,onTap:()->Unit){
        GlasmioPreferenceEntry(title={Text(label)},description=detail,icon={Symbol(iconName,21)},
            trailingContent={SfIcon(if(ok)"checkmark.circle.fill" else "chevron.right",null,
                tint=if(ok)Color(0xff54d68a) else LocalGlassColors.current.secondaryContent,size=18.dp)},
            showTopSeparator=!first,onClick=onTap)
    }
    @Composable private fun Caption(value:String){
        Text(value,style=IosTypography.subheadline,color=Color(0xffc7c7cd))
    }
    @Composable private fun Credit(){
        Group("Created by Xel"){
            Link("RootlessXel","t.me/RootlessXel","paperplane.fill",true){launch(Intent(Intent.ACTION_VIEW,android.net.Uri.parse("https://t.me/RootlessXel")))}
        }
    }
    @Composable private fun Layout(){
        val image=remember { assets.open("stone.webp").use { android.graphics.BitmapFactory.decodeStream(it)!!.asImageBitmap() } }
        revision
        val access=grants()
        BackHandler(enabled=page!="home" && page!="welcome"){back()}
        LaunchedEffect(page,step){
            if(page=="guide" && step==1 || page=="pair" || page=="permissions") {
                while(true) {kotlinx.coroutines.delay(1200); if(bridge.shizuku()!=shizuku)update()}
            }
        }
        LaunchedEffect(page,step,revision,awaiting) {
            if(page=="guide" && awaiting==step && access[step].ok) {
                kotlinx.coroutines.delay(450)
                if(step==access.lastIndex)home() else guide(step+1)
            }
        }
        io.github.neoruaa.glasmio.glass.GlasmioBackdropHost(Modifier.fillMaxSize(), sampledContent = {
            Image(image,null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x22000000),Color(0xaa000000),Color(0xdd000000)))))
        }) { backdrop ->
            GlasmioScaffold(containerColor=Color.Transparent) { insets->
                AnimatedContent(targetState=page to step,label="Xel navigation") { (screen,idx)->
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(insets)
                        .imePadding().padding(horizontal=18.dp,vertical=18.dp),
                        verticalArrangement=Arrangement.spacedBy(16.dp)) {
                        if(screen!="home" && screen!="welcome"){
                            Action("Back"){back()}
                        }
                        when(screen){
                            "welcome" -> {
                                Spacer(Modifier.height(84.dp))
                                Symbol("switch.2",50)
                                Text("xel Cc",style=IosTypography.largeTitle)
                                Caption("Created by Xel")
                                Spacer(Modifier.height(24.dp))
                                Text("Try Control Centre",style=IosTypography.title2)
                                Caption("Open the real panel before granting access. Swipe up to close it.")
                                Action("Preview Control Centre",true){preview()}
                                Action(if(idx==0)"Start setup" else "Resume setup"){guide(idx)}
                                Action("Set up later"){home()}
                                Credit()
                            }
                            "guide" -> {
                                val g=access[idx]
                                Caption("STEP ${idx+1} OF ${access.size}")
                                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                                    access.forEachIndexed {j,a->Box(Modifier.weight(1f).height(4.dp).background(
                                        if(a.ok)Color(0xff57ce8f) else if(j==idx) Color.White else Color(0x55ffffff),RoundedCornerShape(4.dp)))}
                                }
                                Spacer(Modifier.height(38.dp))
                                Symbol(g.symbol,48)
                                Text(g.label,style=IosTypography.largeTitle)
                                Caption(g.detail)
                                Action(if(g.ok)"Continue" else g.action,true){
                                    if(g.ok){ if(idx==access.lastIndex)home() else guide(idx+1) }
                                    else {awaiting=idx;attempt {g.ask()} }
                                }
                                if(idx==1)Action("Advanced pairing"){pairing()}
                                if(!g.ok)Action("Skip for now"){if(idx==access.lastIndex)home() else guide(idx+1)}
                                if(awaiting==idx && !g.ok)Action("App info"){appInfo()}
                            }
                            "permissions" -> {
                                Text("Permissions",style=IosTypography.largeTitle)
                                Caption("${access.count{it.ok}} of ${access.size} enabled")
                                Action("Guided setup",true){guide(access.indexOfFirst{!it.ok}.coerceAtLeast(0))}
                                Group("Device access"){
                                    access.forEachIndexed { i,g->
                                        Link(g.label,if(g.ok)"Enabled" else g.action,g.symbol,i==0,g.ok) {
                                            if(i==1) pairing() else if(g.ok && g.action=="Allow access") appInfo() else attempt {g.ask()}
                                        }
                                    }
                                }
                                Action("App info"){appInfo()}
                            }
                            "pair" -> Pairing()
                            else -> {
                                Text("xel Cc",style=IosTypography.largeTitle)
                                Caption("Control Centre   ·   Created by Xel")
                                Action("Preview Control Centre",true){preview()}
                                Group("Setup"){
                                    Link("Permissions","${access.count{it.ok}} of ${access.size} enabled","hand.raised.fill",true){go("permissions")}
                                    Link("Advanced pairing",if(shizuku==2)"Shizuku connected" else "Shizuku and wireless debugging","bolt.fill"){pairing()}
                                }
                                PanelOptions()
                                Credit()
                            }
                        }
                        Spacer(Modifier.height(26.dp))
                    }
                }
            }
        }
    }
    @Composable private fun Pairing(){
        revision
        var status by remember { mutableStateOf("Idle") }
        var message by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        var saved by remember { mutableStateOf(false) }
        var running by remember { mutableStateOf(false) }
        var manual by remember { mutableStateOf(false) }
        var confirm by remember { mutableStateOf(false) }
        var pairPort by remember { mutableStateOf("") }
        var code by remember { mutableStateOf("") }
        var connectPort by remember { mutableStateOf("") }
        LaunchedEffect(Unit){
            while(true){
                runCatching {
                    status=bridge.status()
                    saved=bridge.hasPair()
                    running=bridge.running()
                    busy=bridge.working()
                    message=bridge.message()
                }.onFailure { message="Unable to read the pairing service." }
                kotlinx.coroutines.delay(750)
            }
        }
        fun start(action:String){
            attempt {
                if(action!="PAIR_CANCEL" && !bridge.channelOK()){
                    launch(bridge.channelSettings())
                    note("Enable pairing notifications, then try again.")
                } else {
                    val request=Intent().setClassName(packageName,"io.liquidshade.access.PairingService").setAction("io.liquidshade."+action)
                    if(action=="PAIR_CANCEL") startService(request) else startForegroundService(request)
                }
            }
        }
        Text("Advanced pairing",style=IosTypography.largeTitle)
        Group("Shizuku"){
            val grant=grants()[1]
            Link(if(grant.ok)"Connected" else grant.action,grant.detail,"bolt.fill",true,grant.ok){
                if(grant.ok) openManager() else attempt {grant.ask()}
            }
            if(shizuku==1) Link("Open Shizuku","Manage authorized apps","arrow.up.right"){openManager()}
        }
        val stateText=when(status){
            "Starting"->"Starting…"
            "Code"->"Reply with the pairing code in the notification."
            "NeedPairPort"->"Enter the pairing port and code in the notification."
            "Pairing"->"Pairing…"
            "Connecting"->"Connecting…"
            "NeedConnectPort"->"Enter the main debugging port in the notification."
            "Done"->"Pairing finished"
            "Failed"->"Could not connect. Check Wi-Fi and try again."
            else -> if(saved)"Pairing saved" else "Use this option without Shizuku."
        }
        Group("Wireless debugging"){
            Link("Open wireless debugging","Select Pair device with pairing code.","wifi",true){
                val intent=Intent("android.settings.WIRELESS_DEBUGGING_SETTINGS").setPackage("com.android.settings")
                runCatching {startActivity(intent)}.onFailure{launch(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))}
            }
            if(status in listOf("Idle","Failed","Done")){
                Link("Pair with a code",stateText,"number"){start("PAIR")}
                if(saved) Link("Reconnect","Use the saved connection","arrow.clockwise"){start("RECONNECT")}
            } else Link("Cancel pairing",stateText,"xmark.circle"){start("PAIR_CANCEL")}
            Link(if(manual)"Hide manual entry" else "Enter ports manually","Pairing and connection ports are different.","keyboard"){manual=!manual;code=""}
        }
        if(manual){
            @Composable fun field(label:String,v:String,secret:Boolean=false,change:(String)->Unit) {
                GlasmioTextField(value=v,onValueChange={change(it.filter{c-> c in '0'..'9'}.take(if(secret)6 else 5))},
                    modifier=Modifier.fillMaxWidth(),placeholder=label,
                    keyboardOptions=KeyboardOptions(keyboardType=if(secret)KeyboardType.NumberPassword else KeyboardType.Number),
                    visualTransformation=if(secret) PasswordVisualTransformation() else VisualTransformation.None)
            }
            Text("Pair this phone",style=IosTypography.title2)
            Caption("Use the temporary port and six-digit code from the pairing popup on this phone.")
            field("Pairing port",pairPort){pairPort=it}
            field("Six-digit code",code,true){code=it}
            Action(if(busy)"Working…" else "Pair",true){
                if(!busy && pairPort.toIntOrNull() in 1..65535 && code.length==6)attempt{bridge.manual(pairPort,code);code=""}
                else if(!busy)note("Enter a valid pairing port and six digits.")
            }
            Caption("After pairing, use the port beside IP address & port on the main wireless debugging screen.")
            field("Connection port",connectPort){connectPort=it}
            Action("Connect"){ if(!busy && connectPort.toIntOrNull() in 1..65535)attempt{bridge.manual(connectPort,null)} else if(!busy)note("Enter a valid port.") }
            if(message.isNotBlank())Caption(message)
        }
        Group("Background service"){
            Link(if(running)"Stop service" else "Start service",if(running)"Running" else "Keep the wireless connection available.","power",true){attempt{bridge.host(!running)}}
            GlasmioSwitchPreference(title={Text("Restore on startup")},checked=packageManager.getComponentEnabledSetting(receiver)==1,
                onCheckedChange={enable->attempt{
                    packageManager.setComponentEnabledSetting(receiver,if(enable)1 else 2,1)
                    revision++
                }},rowClickable=true)
            Link("Background activity","Manage battery use in App info.","battery.100"){appInfo()}
        }
        if(saved||running){
            if(!confirm) Action("Disconnect or forget"){confirm=true}
            else {
                Caption("This disconnects the local service and can remove saved pairing. Revoke Shizuku access separately in Shizuku.")
                Action("Confirm disconnect"){attempt{bridge.forget()};confirm=false}
                Action("Cancel"){confirm=false}
            }
        }
    }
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
        Group("Gesture") {
            toggle("Swipe down on the right",'b',true)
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
    }
}
