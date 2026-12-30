package dev.dreamlite.studio

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.LongBuffer
import java.util.Random
import java.util.concurrent.CancellationException

/** DreamLite2-mobile을 폰 CPU에서 돌린다. 메모리를 아끼려고 단계마다 필요한 모델만 연다. */
class Engine(private val dir: File) {
    private val env = OrtEnvironment.getEnvironment()
    @Volatile private var cancelled = false
    @Volatile private var active: OrtSession.RunOptions? = null

    val threads: Int = bigCores()

    fun cancel() {
        cancelled = true
        synchronized(this) { active?.let { runCatching { it.setTerminate(true) } } }
    }

    class Output(val bitmap: Bitmap, val timing: String)

    /** images가 비면 새 그림, 하나면 편집, 둘 이상이면 합성. */
    fun run(prompt: String, images: List<Bitmap>, width: Int, height: Int, base: Int, seed: Long, progress: (Float, String) -> Unit): Output {
        cancelled = false
        val marks = StringBuilder()
        var last = System.nanoTime()
        fun mark(name: String) {
            val now = System.nanoTime()
            marks.append(name).append(' ').append("%.1f".format((now - last) / 1e9)).append("s · ")
            last = now
        }
        val total = (Sampling.STEPS * 2 + 3).toFloat()
        progress(0f, "문장을 읽는 중")
        val cond = encodeText(prompt, images.isNotEmpty())
        mark("문장")
        val refs = ArrayList<OnnxTensor>()
        val owned = ArrayList<AutoCloseable>()
        try {
            owned += cond
            if (images.isNotEmpty()) {
                progress(1 / total, "사진을 읽는 중")
                images.forEachIndexed { i, b ->
                    val (w, h) = if (i == 0) width to height else Sampling.size(b.width.toDouble() / b.height, base)
                    refs += encodeImage(b, w, h).also { owned += it }
                }
                mark("사진")
            }
            progress(2 / total, "모델을 여는 중")
            val lat = denoise(cond, refs, width, height, seed) { progress((2 + it) / total, "그리는 중 ${it / 2 + 1}/${Sampling.STEPS}") }
            mark("그리기")
            progress((total - 1) / total, "이미지로 바꾸는 중")
            val bmp = decode(lat, width, height)
            mark("변환")
            return Output(bmp, marks.toString().removeSuffix(" · "))
        } finally {
            owned.forEach { runCatching { it.close() } }
        }
    }

    private fun open(name: String): OrtSession = OrtSession.SessionOptions().use { o ->
        o.setIntraOpNumThreads(threads)
        o.setCPUArenaAllocator(false)       // 쓰고 난 메모리를 바로 돌려준다
        o.setMemoryPatternOptimization(false)
        env.createSession(File(dir, "$name.onnx").path, o)
    }

    private fun OrtSession.exec(inputs: Map<String, OnnxTensor>, outputs: Set<String> = outputNames): OrtSession.Result {
        OrtSession.RunOptions().use { ro ->
            synchronized(this@Engine) { active = ro }
            try {
                if (cancelled) throw CancellationException()
                return run(inputs, outputs, ro)
            } catch (e: ai.onnxruntime.OrtException) {
                if (cancelled) throw CancellationException()
                throw e
            } finally {
                synchronized(this@Engine) { active = null }
            }
        }
    }

    private fun OrtSession.Result.t(name: String) = get(name).get() as OnnxTensor

    private fun encodeText(prompt: String, edit: Boolean): OnnxTensor {
        val p = JSONObject(File(dir, "prompt.json").readText()).getJSONObject(if (edit) "edit" else "t2i")
        fun ints(a: JSONArray) = IntArray(a.length()) { a.getInt(it) }
        val pre = ints(p.getJSONArray("pre"))
        val post = ints(p.getJSONArray("post"))
        val body = Tokenizer(File(dir, "vocab.bin")).encode(prompt).let { it.copyOf(minOf(it.size, 300 - pre.size - post.size)) }
        val ids = pre + body + post
        val emb = floats(ids.size * DIM)
        RandomAccessFile(File(dir, "embed.bin"), "r").use { f ->   // 단어표는 필요한 줄만 읽는다
            val row = ByteArray(4 + DIM)
            for (id in ids) {
                f.seek(id.toLong() * row.size); f.readFully(row)
                val s = ByteBuffer.wrap(row).order(ByteOrder.LITTLE_ENDIAN).float
                for (j in 0 until DIM) emb.put(row[4 + j] * s)
            }
        }
        emb.rewind()
        open("text").use { s ->
            OnnxTensor.createTensor(env, emb, longArrayOf(1, ids.size.toLong(), DIM.toLong())).use { e ->
                s.exec(mapOf("emb" to e)).use { r ->
                    val h = r.t("h").floatBuffer
                    val drop = p.getInt("drop")
                    h.position(drop * DIM)
                    val out = floats((ids.size - drop) * DIM).put(h); out.rewind()
                    return OnnxTensor.createTensor(env, out, longArrayOf(1, (ids.size - drop).toLong(), DIM.toLong()))
                }
            }
        }
    }

    private fun encodeImage(src: Bitmap, w: Int, h: Int): OnnxTensor {
        val bmp = fit(src, w, h)
        val fw = w / 8; val fh = h / 8
        val feat = floats(64 * fw * fh)
        open("enc0").use { s ->
            for (t in Sampling.tiles(fh, maxCore(fw), 9)) {
                val rows = (t.padEnd - t.padStart) * 8
                val px = IntArray(w * rows)
                bmp.getPixels(px, 0, w, 0, t.padStart * 8, w, rows)
                val rgb = ByteBuffer.allocateDirect(px.size * 3)
                for (c in px) { rgb.put((c shr 16).toByte()); rgb.put((c shr 8).toByte()); rgb.put(c.toByte()) }
                rgb.rewind()
                OnnxTensor.createTensor(env, rgb, longArrayOf(1, rows.toLong(), w.toLong(), 3), OnnxJavaType.UINT8).use { i ->
                    s.exec(mapOf("rgb" to i)).use { copyRows(it.t("f").floatBuffer, t, feat, 64, fw, fh) }
                }
            }
        }
        open("enc1").use { s ->
            OnnxTensor.createTensor(env, feat, longArrayOf(1, 64, fh.toLong(), fw.toLong())).use { f ->
                s.exec(mapOf("f" to f)).use { r -> return OnnxTensor.createTensor(env, clone(r.t("lat").floatBuffer), longArrayOf(1, 32, fh.toLong(), fw.toLong())) }
            }
        }
    }

    private fun denoise(cond: OnnxTensor, refs: List<OnnxTensor>, w: Int, h: Int, seed: Long, half: (Int) -> Unit): FloatBuffer {
        val lw = w / 8; val lh = h / 8
        val rnd = Random(seed)
        val x = floats(32 * lw * lh)
        for (i in 0 until x.capacity()) x.put(i, rnd.nextGaussian().toFloat())
        val sig = Sampling.sigmas(w, h)
        open("down").use { down -> open("mid").use { mid -> open("up").use { up ->
            for (i in 0 until Sampling.STEPS) {
                half(i * 2)
                val open = ArrayList<AutoCloseable>()
                try {
                    fun <T : AutoCloseable> T.own() = also { open += it }
                    val t = OnnxTensor.createTensor(env, FloatBuffer.wrap(floatArrayOf(sig[i] * 1000)), longArrayOf(1)).own()
                    fun slot(n: Int) = OnnxTensor.createTensor(env, LongBuffer.wrap(longArrayOf(n.toLong())), longArrayOf(1)).own()
                    val lat = OnnxTensor.createTensor(env, x, longArrayOf(1, 32, lh.toLong(), lw.toLong())).own()
                    val main = down.exec(mapOf("lat" to lat, "t" to t, "slot" to slot(0))).own()
                    val seqs = arrayListOf(main)
                    refs.forEachIndexed { n, r -> seqs += down.exec(mapOf("lat" to r, "t" to t, "slot" to slot(n + 1)), setOf("x", "rc", "rs")).own() }
                    fun joined(name: String, dim: Int, batch: Boolean): OnnxTensor {
                        val bufs = seqs.map { it.t(name).floatBuffer }
                        val n = bufs.sumOf { it.remaining() }
                        val all = floats(n); bufs.forEach { all.put(it) }; all.rewind()
                        val tokens = (n / dim).toLong()
                        return OnnxTensor.createTensor(env, all, if (batch) longArrayOf(1, tokens, dim.toLong()) else longArrayOf(tokens, dim.toLong())).own()
                    }
                    val y = mid.exec(mapOf("x" to joined("x", 1152, true), "cond" to cond, "t" to t, "cos" to joined("rc", 32, false), "sin" to joined("rs", 32, false))).own()
                    half(i * 2 + 1)
                    val inputs = HashMap<String, OnnxTensor>()
                    inputs["x"] = y.t("y"); inputs["t"] = t
                    for (k in SKIPS) inputs[k] = main.t(k)
                    val v = up.exec(inputs).own().t("v").floatBuffer
                    val d = sig[i + 1] - sig[i]
                    for (j in 0 until x.capacity()) x.put(j, x.get(j) + d * v.get(j))
                } finally {
                    open.asReversed().forEach { runCatching { it.close() } }
                }
            }
        } } }
        return x
    }

    private fun decode(lat: FloatBuffer, w: Int, h: Int): Bitmap {
        val fw = w / 4; val fh = h / 4
        val feat = open("dec0").use { s ->
            OnnxTensor.createTensor(env, lat, longArrayOf(1, 32, (h / 8).toLong(), (w / 8).toLong())).use { l -> s.exec(mapOf("lat" to l)).use { clone(it.t("f").floatBuffer) } }
        }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        open("dec1").use { s ->
            for (t in Sampling.tiles(fh, maxCore(fw / 2) * 2, 16)) {
                val rows = t.padEnd - t.padStart
                val part = floats(64 * rows * fw)
                for (c in 0 until 64) { val v = feat.duplicate(); v.position((c * fh + t.padStart) * fw); v.limit((c * fh + t.padEnd) * fw); part.put(v) }
                part.rewind()
                OnnxTensor.createTensor(env, part, longArrayOf(1, 64, rows.toLong(), fw.toLong())).use { f ->
                    s.exec(mapOf("f" to f)).use { r ->
                        val b = r.t("rgb").byteBuffer
                        val n = (t.end - t.start) * 4
                        val px = IntArray(w * n)
                        b.position((t.start - t.padStart) * 4 * w * 3)
                        for (i in px.indices) px[i] = (255 shl 24) or ((b.get().toInt() and 255) shl 16) or ((b.get().toInt() and 255) shl 8) or (b.get().toInt() and 255)
                        bmp.setPixels(px, 0, w, 0, t.start * 4, w, n)
                    }
                }
            }
        }
        return bmp
    }

    /** 한 번에 계산할 조각 높이(1/8 칸). 조각이 약 1024x384 픽셀을 넘지 않게 한다. */
    private fun maxCore(width8: Int) = maxOf(16, 128 * 44 / width8)

    private fun copyRows(from: FloatBuffer, t: Tile, to: FloatBuffer, ch: Int, w: Int, h: Int) {
        val rows = t.padEnd - t.padStart
        for (c in 0 until ch) {
            val s = from.duplicate()
            s.position((c * rows + t.start - t.padStart) * w); s.limit((c * rows + t.end - t.padStart) * w)
            val d = to.duplicate(); d.position((c * h + t.start) * w); d.put(s)
        }
    }

    companion object {
        private const val DIM = 1024
        private val SKIPS = listOf("a0", "a1", "a2", "b0", "b1", "b2")

        private fun floats(n: Int): FloatBuffer = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        private fun clone(b: FloatBuffer): FloatBuffer = floats(b.remaining()).also { it.put(b); it.rewind() }

        /** 크게 줄일 때 계단이 생기지 않도록 절반씩 줄인 뒤 맞춘다. */
        fun fit(src: Bitmap, w: Int, h: Int): Bitmap {
            var b = src
            while (b.width >= w * 2 && b.height >= h * 2) b = Bitmap.createScaledBitmap(b, b.width / 2, b.height / 2, true)
            return if (b.width == w && b.height == h) b else Bitmap.createScaledBitmap(b, w, h, true)
        }

        private fun bigCores(): Int {
            val n = Runtime.getRuntime().availableProcessors()
            val f = (0 until n).mapNotNull { runCatching { File("/sys/devices/system/cpu/cpu$it/cpufreq/cpuinfo_max_freq").readText().trim().toInt() }.getOrNull() }
            if (f.size < n || f.max() == f.min()) return (n / 2).coerceIn(2, 6)
            return f.count { it > f.min() * 1.1 }.coerceIn(2, 6)   // 느린 코어를 섞으면 오히려 늦어진다
        }
    }
}
