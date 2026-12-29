import tabs.samsung321.*
import kotlin.math.abs
fun main(){
    for(hz in listOf(60,90,120)){
        val m=NavigationTabMotion(3f,0f,240f,144f)
        m.press()
        m.moveTo(720f,240f,true)
        repeat(hz/10){m.advance(1f/hz)}
        check(m.centerPx>0 && m.pressProgress>0 && m.panelScale(960f,144f)>1)
        m.release()
        m.moveTo(240f,240f,false)
        repeat(hz*4){m.advance(1f/hz);check(m.centerPx.isFinite() && m.scaleX>0 && m.scaleY>0)}
        check(abs(m.centerPx-240)<.1f && !m.needsFrame && m.pressProgress==0f)
        println("Glasmio reversal and settle passed at $hz Hz")
    }
}
