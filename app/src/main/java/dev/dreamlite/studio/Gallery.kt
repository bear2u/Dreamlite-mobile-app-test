package dev.dreamlite.studio

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import kotlin.math.max

data class Item(val file: File, val prompt: String, val english: String, val kind: String, val seed: Long, val width: Int, val height: Int, val seconds: Double, val timing: String) {
    val before: File? get() = File(file.path.removeSuffix(".png") + ".before.jpg").takeIf { it.exists() }
}

class Gallery(private val ctx: Context) {
    private val dir = File(ctx.filesDir, "gallery").apply { mkdirs() }

    fun list(): List<Item> = dir.listFiles { f -> f.extension == "json" }.orEmpty().sortedByDescending { it.name }.mapNotNull { j ->
        runCatching {
            val o = JSONObject(j.readText())
            Item(File(dir, j.nameWithoutExtension + ".png"), o.getString("prompt"), o.getString("english"), o.getString("kind"), o.getLong("seed"), o.getInt("w"), o.getInt("h"), o.getDouble("sec"), o.optString("timing"))
        }.getOrNull()?.takeIf { it.file.exists() }
    }

    fun add(b: Bitmap, before: Bitmap?, prompt: String, english: String, kind: String, seed: Long, sec: Double, timing: String): Item {
        val id = System.currentTimeMillis().toString()
        val png = File(dir, "$id.png")
        png.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        before?.let { s -> File(dir, "$id.before.jpg").outputStream().use { s.compress(Bitmap.CompressFormat.JPEG, 90, it) } }
        File(dir, "$id.json").writeText(JSONObject().put("prompt", prompt).put("english", english).put("kind", kind).put("seed", seed).put("w", b.width).put("h", b.height).put("sec", sec).put("timing", timing).toString())
        return Item(png, prompt, english, kind, seed, b.width, b.height, sec, timing)
    }

    fun delete(i: Item) { val base = i.file.path.removeSuffix(".png"); listOf(".json", ".before.jpg", ".png").forEach { File(base + it).delete() } }

    /** 폰의 사진 앱(Pictures/DreamLite)에 저장한다. */
    fun export(i: Item) {
        val v = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "DreamLite_${i.file.name}")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/DreamLite")
        }
        val r = ctx.contentResolver
        val uri = r.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v) ?: error("사진첩에 저장하지 못했습니다")
        r.openOutputStream(uri)!!.use { o -> i.file.inputStream().use { it.copyTo(o) } }
    }

    fun shareIntent(i: Item): Intent = Intent.createChooser(Intent(Intent.ACTION_SEND).setType("image/png")
        .putExtra(Intent.EXTRA_STREAM, FileProvider.getUriForFile(ctx, "dev.dreamlite.studio.files", i.file)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "공유")

    fun load(uri: Uri): Bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { d, info, _ ->
        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val m = max(info.size.width, info.size.height)
        if (m > 2048) d.setTargetSize(maxOf(1, info.size.width * 2048 / m), maxOf(1, info.size.height * 2048 / m))
    }.let { if (it.config == Bitmap.Config.ARGB_8888) it else it.copy(Bitmap.Config.ARGB_8888, false) }

    fun load(f: File, sample: Int = 1): Bitmap? = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
}
