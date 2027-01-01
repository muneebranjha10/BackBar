package settings.liquid

import android.app.Application
import android.content.Context
import android.content.Intent

/** Call only the original local pairing and Shizuku actions. The two
 * Compose versions do not exchange any AndroidX or Kotlin types. */
internal class Connection(private val app:Application) {
    private fun cls(name:String)=app.classLoader.loadClass(name)
    private fun access(name:String)=cls("io.liquidshade.access."+name)
    private fun Any.field(key:String)=javaClass.getField(key).get(this)!!
    private fun Any.call(name:String)=javaClass.getMethod(name).invoke(this)
    private fun state(value:Any)=cls("w0.b").getMethod("x",Any::class.java).invoke(null,value)!!
    private val manager get()=app.field("u")
    private val wifi get()=manager.field("c")
    private val scope get()=app.field("d")
    private val busy by lazy {state(false)}
    private val result by lazy {state("")}
    private fun action(name:String,vararg args:Any) {
        val ctor=access(name).constructors.single { c-> c.parameterTypes.size==args.size &&
            c.parameterTypes.indices.all { i-> c.parameterTypes[i].let { it.isInstance(args[i]) || (it==Integer.TYPE && args[i] is Int) } } }
        ctor.newInstance(*args).call("a")
    }
    fun shizuku():Int = runCatching {
        if(cls("n8.h").getMethod("f").invoke(null)!=true) 0
        else if(access("s2").getMethod("c").invoke(null)==true) 2 else 1
    }.getOrDefault(0)
    fun requestShizuku() {
        check(shizuku()==1)
        cls("n8.h").getField("b").get(null)!!.call("c")
    }
    fun refresh() { manager.call("d") }
    fun channelOK()=access("j1").getMethod("a",Context::class.java).invoke(null,app)==true
    fun channelSettings()=access("j1").getMethod("b",Context::class.java).invoke(null,app) as Intent
    fun status():String {
        val s=access("j1").getField("a").get(null)!!.call("getValue")!!
        return (s.field("a") as Enum<*>).name
    }
    fun hasPair()=app.getSharedPreferences("local_pair",0).getBoolean("paired",false)
    fun running()=access("SwitchHostService").getField("h").get(null)!!.call("getValue")==true
    fun host(start:Boolean) {
        if(start) access("k0").getMethod("v",app.javaClass).invoke(null,app)
        else app.startService(Intent(app,access("SwitchHostService")).setAction("io.liquidshade.STOP_SWITCH_HOST"))
    }
    fun manual(port:String,code:String?) {
        check(port.toIntOrNull() in 1..65535)
        if(code!=null) {
            require(code.matches(Regex("[0-9]{6}")))
            action("h",state(port),state(code),wifi,state(true),scope,busy,result)
        } else action("i",state(port),wifi,scope,busy,result)
    }
    fun working()=busy.call("getValue")==true
    fun message()=result.call("getValue")?.toString().orEmpty().replace("Liquid Shade","xel Cc")
    fun forget()=action("t4",app,wifi,0)
}
