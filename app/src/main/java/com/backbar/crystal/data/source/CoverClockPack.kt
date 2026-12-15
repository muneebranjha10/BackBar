package com.backbar.crystal.data.source

import android.content.Context
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.net.Uri
import android.util.AtomicFile
import org.json.JSONObject
import java.io.*
import java.nio.ByteBuffer
import java.util.zip.ZipFile

/** Data-only local clock packs. Never install APKs, load DEX, execute scripts,
 * extract arbitrary paths, or access another user's files. */
internal object CoverClockPack {
    private const val MAX_ARCHIVE=32*1024*1024
    private const val MAX_FONT=2*1024*1024
    private const val MAX_JSON=8192
    private const val MAGIC=0x4c424331
    data class Design(val name:String,val stacked:Boolean,val showDate:Boolean,
        val size:Float,val position:Float,val hue:Float,val font:Typeface?)
    private data class Raw(val json:ByteArray,val font:ByteArray)
    fun file(ctx:Context)=File(ctx.noBackupFilesDir,"cover_clock_pack.bin")
    fun exists(ctx:Context)=file(ctx).isFile
    private fun InputStream.bounded(max:Int):ByteArray {
        val result=ByteArrayOutputStream()
        val buf=ByteArray(8192)
        var total=0
        while(true) {
            val n=read(buf)
            if(n<0) break
            total+=n
            require(total<=max) {"Clock pack exceeds size limit"}
            result.write(buf,0,n)
        }
        return result.toByteArray()
    }
    private fun design(raw:Raw):Design {
        val j=JSONObject(raw.json.toString(Charsets.UTF_8))
        require(j.optInt("version",-1)==1) {"Unsupported clock pack version"}
        val name=j.getString("name").trim()
        require(name.isNotEmpty() && name.length<=80 && name.none { it.isISOControl() })
        val layout=j.optString("layout","horizontal")
        require(layout=="horizontal" || layout=="stacked")
        val size=j.optDouble("size",19.0).toFloat()
        val position=j.optDouble("position",19.0).toFloat()
        val hue=j.optDouble("hue",0.0).toFloat()
        require(size.isFinite() && size in 8f..38f && position.isFinite() &&
            position in 8f..65f && hue.isFinite() && hue in 0f..360f)
        val typeface=if(raw.font.isEmpty()) null else {
            val bytes=ByteBuffer.allocateDirect(raw.font.size).apply {put(raw.font);flip()}
            val font=Font.Builder(bytes).build()
            Typeface.CustomFallbackBuilder(FontFamily.Builder(font).build()).setSystemFallback("sans-serif").build()
        }
        return Design(name,layout=="stacked",j.optBoolean("showDate",true),size,position,hue,typeface)
    }
    /** Copy the selected archive to bounded private temporary storage; read
     * only explicitly named entries, not all of its uncompressed contents. */
    fun import(ctx:Context,uri:Uri):Design {
        val temp=File.createTempFile("clock_import_",".zip",ctx.cacheDir)
        try {
            ctx.contentResolver.openInputStream(uri)?.use { input ->
                temp.outputStream().use { out ->
                    val buf=ByteArray(8192)
                    var total=0L
                    while(true) {
                        val n=input.read(buf)
                        if(n<0)break
                        total+=n
                        require(total<=MAX_ARCHIVE) {"Archive larger than 32 MB"}
                        out.write(buf,0,n)
                    }
                }
            } ?: error("Cannot open clock pack")
            val raw=ZipFile(temp).use { zip ->
                require(zip.size()<=4096) {"Too many archive entries"}
                val prefixes=listOf("","assets/liquidbar-clock/")
                val prefix=prefixes.singleOrNull { zip.getEntry(it+"clock.json")!=null }
                    ?: error("Compatible clock.json manifest not found")
                val entries=zip.entries().asSequence().toList()
                fun get(name:String,max:Int,required:Boolean):ByteArray {
                    val hits=entries.filter { it.name==prefix+name }
                    if(hits.isEmpty() && !required) return ByteArray(0)
                    require(hits.size==1 && !hits[0].isDirectory && hits[0].size in 1L..max.toLong())
                    return zip.getInputStream(hits[0]).use { it.bounded(max) }
                }
                val manifest=get("clock.json",MAX_JSON,true)
                val j=JSONObject(manifest.toString(Charsets.UTF_8))
                val font=j.optString("font","")
                require(font in listOf("","font.ttf","font.otf")) {"Unsupported font entry"}
                Raw(manifest,if(font.isEmpty()) ByteArray(0) else get(font,MAX_FONT,true))
            }
            val checked=design(raw)
            val atomic=AtomicFile(file(ctx))
            val out=atomic.startWrite()
            try {
                val data=DataOutputStream(out)
                data.writeInt(MAGIC);data.writeInt(raw.json.size);data.write(raw.json)
                data.writeInt(raw.font.size);data.write(raw.font);data.flush()
                atomic.finishWrite(out)
            } catch(t:Throwable) {atomic.failWrite(out);throw t}
            return checked
        } finally { temp.delete() }
    }
    fun read(input:InputStream):Design = DataInputStream(input).use { data ->
        require(data.readInt()==MAGIC)
        val j=data.readInt();require(j in 1..MAX_JSON)
        val json=ByteArray(j);data.readFully(json)
        val n=data.readInt();require(n in 0..MAX_FONT)
        val font=ByteArray(n);data.readFully(font)
        require(data.read()==-1)
        design(Raw(json,font))
    }
    fun local(ctx:Context):Design?=runCatching { AtomicFile(file(ctx)).openRead().use { read(it) } }.getOrNull()
    fun remove(ctx:Context) { AtomicFile(file(ctx)).delete() }
}
