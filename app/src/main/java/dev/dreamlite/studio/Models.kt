package dev.dreamlite.studio

import android.content.Context
import org.json.JSONObject
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.CancellationException

/** 모델 묶음(DLPK)을 받아 파일로 풀어 놓는다. 끊기면 다음에 이미 끝난 파일은 건너뛴다. */
class Models(ctx: Context) {
    val dir = File(ctx.filesDir, "model-v1")
    private val done = File(dir, "READY")
    val ready get() = done.exists()

    fun freeBytes() = dir.parentFile!!.usableSpace
    fun delete() { dir.deleteRecursively() }

    fun download(url: String, cancelled: () -> Boolean, progress: (Long, Long) -> Unit) {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000; c.readTimeout = 30_000
        try {
            if (c.responseCode != 200) throw IOException("서버가 모델 파일을 찾지 못했습니다 (${c.responseCode})")
            unpack(c.inputStream.buffered(1 shl 20), cancelled, progress)
        } finally { c.disconnect() }
    }

    fun unpack(raw: InputStream, cancelled: () -> Boolean, progress: (Long, Long) -> Unit) {
        dir.mkdirs()
        val s = DataInputStream(raw)
        val magic = ByteArray(4).also { s.readFully(it) }
        if (String(magic) != "DLPK") throw IOException("모델 파일 형식이 아닙니다")
        val head = ByteArray(Integer.reverseBytes(s.readInt())).also { s.readFully(it) }
        val list = JSONObject(String(head)).getJSONArray("files")
        val files = (0 until list.length()).map { list.getJSONObject(it) }
        val total = files.sumOf { it.getLong("size") }
        val missing = files.filter { File(dir, it.getString("name")).length() != it.getLong("size") }.sumOf { it.getLong("size") }
        if (freeBytes() < missing + 300_000_000) throw IOException("저장 공간이 모자랍니다. ${"%.1f".format((missing + 300_000_000) / 1e9)}GB가 필요합니다")
        var seen = 0L
        val buf = ByteArray(1 shl 20)
        for (f in files) {
            val name = f.getString("name")
            require(!name.contains('/') && !name.contains(".."))
            var left = f.getLong("size")
            val target = File(dir, name)
            val have = target.length() == left       // 다 받아서 검사까지 끝난 파일만 이 이름을 갖는다
            val part = File(dir, "$name.part")
            val sha = MessageDigest.getInstance("SHA-256")
            val out = if (have) null else part.outputStream()
            try {
                while (left > 0) {
                    if (cancelled()) throw CancellationException()
                    val n = s.read(buf, 0, minOf(left, buf.size.toLong()).toInt())
                    if (n < 0) throw IOException("연결이 끊겼습니다. 다시 누르면 이어서 받습니다")
                    if (out != null) { out.write(buf, 0, n); sha.update(buf, 0, n) }
                    left -= n; seen += n
                    progress(seen, total)
                }
            } finally { out?.close() }
            if (!have) {
                if (sha.digest().joinToString("") { "%02x".format(it) } != f.getString("sha256")) { part.delete(); throw IOException("받은 파일이 깨졌습니다. 다시 받아 주세요") }
                if (!part.renameTo(target)) throw IOException("파일을 저장하지 못했습니다")
            }
        }
        done.writeText("ok")
    }
}
