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
    data class FontChoice(val entry:String,val font:Typeface?)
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
        val typeface=if(raw.font.isEmpty()) null else buildFont(raw.font)
        return Design(name,layout=="stacked",j.optBoolean("showDate",true),size,position,hue,typeface)
    }
    private fun buildFont(data:ByteArray):Typeface {
        val bytes=ByteBuffer.allocateDirect(data.size).apply {put(data);flip()}
        val font=Font.Builder(bytes).build()
        return Typeface.CustomFallbackBuilder(FontFamily.Builder(font).build())
            .setSystemFallback("sans-serif").build()
    }
    /** Bounded real previews, not a filename styled in the system font.
     * Additional candidates remain selectable without a preview. */
    fun previews(ctx:Context,uri:Uri,names:List<String>):List<FontChoice> =
        withSelectedFile(ctx,uri) {file ->
            ZipFile(file).use {zip ->
                var budget=12*1024*1024L
                val all=fontEntries(entries(zip)).associateBy {it.name}
                names.mapIndexed {i,name ->
                    val entry=all[name]
                    val font=if(i<16 && entry!=null && entry.size<=budget) {
                        budget-=entry.size
                        runCatching {buildFont(zip.getInputStream(entry).use {it.bounded(MAX_FONT)})}.getOrNull()
                    } else null
                    FontChoice(name,font)
                }
            }
        }
    /** Copy the selected archive to bounded private temporary storage; read
     * only explicitly named entries, not all of its uncompressed contents. */
    private fun <T> withSelectedFile(ctx:Context,uri:Uri,action:(File)->T):T {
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
            return action(temp)
        } finally { temp.delete() }
    }
    private fun isFont(file:File):Boolean = file.inputStream().use {
        val header=ByteArray(4)
        if(it.read(header)!=4) false else
            header.contentEquals(byteArrayOf(0,1,0,0)) ||
                header.contentEquals("OTTO".toByteArray(Charsets.US_ASCII)) ||
                header.contentEquals("true".toByteArray(Charsets.US_ASCII))
    }
    private fun fontName(uri:Uri,ctx:Context):String = runCatching {
        ctx.contentResolver.query(uri,arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),null,null,null)?.use {
            if(it.moveToFirst())it.getString(0) else null
        }
    }.getOrNull() ?: "Custom font"
    private fun plainFont(name:String,bytes:ByteArray):Raw {
        val label=name.substringAfterLast('/').substringBeforeLast('.').filterNot {it.isISOControl()}.trim().take(80).ifBlank {"Custom font"}
        val json=JSONObject().put("version",1).put("name",label).put("layout","horizontal")
            .put("size",28).put("position",19).put("hue",0).put("showDate",true)
            .toString().toByteArray(Charsets.UTF_8)
        return Raw(json,bytes)
    }
    private fun entries(zip:ZipFile):List<java.util.zip.ZipEntry> {
        require(zip.size()<=4096) {"Too many archive entries"}
        return zip.entries().asSequence().toList()
    }
    private fun fontEntries(entries:List<java.util.zip.ZipEntry>):List<java.util.zip.ZipEntry> =
        entries.filter { !it.isDirectory && it.size in 1L..MAX_FONT.toLong() &&
            (it.name.endsWith(".ttf",true) || it.name.endsWith(".otf",true)) &&
            !it.name.startsWith("__MACOSX/") && !it.name.substringAfterLast('/').startsWith("._") }
            .groupBy {it.name}.values.filter {it.size==1}.map {it.single()}.sortedBy {it.name.lowercase()}
    private val manifestNames=listOf("clock.json","assets/liquidbar-clock/clock.json")
    /** Discover candidates without extracting entries or executing APK code. */
    fun choices(ctx:Context,uri:Uri):List<String> = withSelectedFile(ctx,uri) { file ->
        if(isFont(file)) emptyList() else ZipFile(file).use { zip ->
            val all=entries(zip)
            if(all.any {it.name in manifestNames}) emptyList()
            else fontEntries(all).map {it.name}.also {require(it.isNotEmpty()) {"No compatible TTF/OTF fonts or clock.json found"}}
        }
    }
    fun import(ctx:Context,uri:Uri,selected:String?=null):Design {
        val raw=withSelectedFile(ctx,uri) { temp ->
            if(isFont(temp)) plainFont(fontName(uri,ctx),temp.inputStream().use {it.bounded(MAX_FONT)})
            else ZipFile(temp).use { zip ->
                val entries=entries(zip)
                val manifests=entries.filter {it.name in manifestNames}
                if(manifests.isEmpty()) {
                    val fonts=fontEntries(entries)
                    val entry=if(selected==null) fonts.singleOrNull() else fonts.singleOrNull {it.name==selected}
                    require(entry!=null) {"Select a compatible font from the archive"}
                    return@use plainFont(entry.name,zip.getInputStream(entry).use {it.bounded(MAX_FONT)})
                }
                require(manifests.size==1) {"Duplicate clock manifest"}
                val prefix=manifests.single().name.removeSuffix("clock.json")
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
