package dev.dreamlite.studio

import android.app.ActivityManager
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.CancellationException
import kotlin.random.Random

/** 사진 위에 그린 선. 좌표와 굵기는 사진 너비·높이에 대한 비율이라 화면 크기와 상관없다. */
data class Stroke(val color: Int, val width: Float, val points: List<Pair<Float, Float>>)

data class Result(val item: Item, val bitmap: Bitmap, val before: Bitmap?)

class StudioModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("s", 0)
    val models = Models(app)
    val gallery = Gallery(app)
    private val engine = Engine(models.dir)
    private var job: Job? = null
    @Volatile private var stopDownload = false

    val ramGb = ActivityManager.MemoryInfo().also { app.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }.totalMem / 1e9

    var ready by mutableStateOf(models.ready)
    var server by mutableStateOf(prefs.getString("server", null) ?: BuildConfig.MODEL_SERVER)
    var downloading by mutableStateOf(false)
    var got by mutableStateOf(0L to 0L)

    var tab by mutableStateOf(0)
    var message by mutableStateOf<String?>(null)
    var busy by mutableStateOf<String?>(null)
    var progress by mutableFloatStateOf(0f)
    var startedAt by mutableStateOf(0L)

    var makePrompt by mutableStateOf("")
    var ratio by mutableStateOf(1.0)
    var base by mutableStateOf(prefs.getInt("base", if (ramGb < 7) 512 else 768))
    var fixedSeed by mutableStateOf<Long?>(null)
    var made by mutableStateOf<Result?>(null)

    var editPrompt by mutableStateOf("")
    var photo by mutableStateOf<Bitmap?>(null)
    val strokes = mutableStateListOf<Stroke>()
    val refs = mutableStateListOf<Bitmap>()
    var edited by mutableStateOf<Result?>(null)

    val items = mutableStateListOf<Item>().apply { addAll(gallery.list()) }

    fun pickBase(b: Int) { base = b; prefs.edit().putInt("base", b).apply() }

    fun download() {
        if (downloading) return
        if (server.isBlank()) { message = "모델 파일이 있는 서버 주소를 적어 주세요"; return }
        val url = server.trim().trimEnd('/').let { if (it.startsWith("http")) it else "http://$it" }
        prefs.edit().putString("server", url).apply(); server = url
        downloading = true; stopDownload = false; message = null
        viewModelScope.launch(Dispatchers.IO) {
            try {
                var shown = 0L
                models.download(if (url.substringBefore('?').endsWith(".bin")) url else "$url/download/$PACK",   // 파일 링크(허깅페이스 등)도 그대로 받는다
                     { stopDownload }) { a, b -> if (a - shown > 4_000_000 || a == b) { shown = a; got = a to b } }
                runCatching { KoEn.prepare() }   // 실패해도 처음 번역할 때 다시 받는다
                ready = true
            } catch (_: CancellationException) {
            } catch (e: java.net.ConnectException) { message = "서버에 연결할 수 없습니다. 주소와 네트워크(VPN 포함)를 확인해 주세요"
            } catch (e: java.net.SocketTimeoutException) { message = "서버가 응답하지 않습니다. 주소와 네트워크(VPN 포함)를 확인해 주세요"
            } catch (e: Exception) { message = e.message ?: "내려받지 못했습니다"
            } finally { downloading = false }
        }
    }
    fun cancelDownload() { stopDownload = true }

    fun openPhoto(uri: Uri) = viewModelScope.launch {
        runCatching { withContext(Dispatchers.IO) { gallery.load(uri) } }.onSuccess { usePhoto(it) }.onFailure { message = "사진을 열지 못했습니다" }
    }
    fun addRef(uri: Uri) = viewModelScope.launch {
        runCatching { withContext(Dispatchers.IO) { gallery.load(uri) } }.onSuccess { if (refs.size < MAX_REFS) refs += it }.onFailure { message = "사진을 열지 못했습니다" }
    }
    fun usePhoto(b: Bitmap?) { photo = b; strokes.clear(); edited = null; if (b == null) refs.clear() }

    fun editItem(i: Item) = viewModelScope.launch {
        withContext(Dispatchers.IO) { gallery.load(i.file) }?.let { usePhoto(it); refs.clear(); editPrompt = ""; tab = 1 }
    }

    fun make() = start(makePrompt, null)
    fun edit() = start(editPrompt, photo)

    private fun start(prompt: String, src: Bitmap?) {
        val p = prompt.trim()
        if (busy != null || p.isEmpty()) return
        val editing = src != null
        val inputs = if (src == null) emptyList() else listOf(flatten(src)) + refs
        val r = if (src == null) ratio else src.width.toDouble() / src.height
        val (w, h) = Sampling.size(r, base)
        val seed = fixedSeed ?: Random.nextInt(1, 1_000_000).toLong()
        busy = "준비 중"; progress = 0f; message = null; startedAt = System.currentTimeMillis()
        job = viewModelScope.launch(Dispatchers.Default) {
            try {
                val en = KoEn.known(p) ?: if (KoEn.isKorean(p)) {
                    busy = "영어로 바꾸는 중"
                    try { KoEn.toEnglish(p) } catch (e: Exception) { throw IllegalStateException("번역 모델을 받지 못했습니다. 인터넷에 연결하거나 영어로 적어 주세요") }
                } else p
                val t0 = System.nanoTime()
                val out = engine.run(en, inputs, w, h, base, seed) { f, s -> progress = f; busy = s }
                val sec = (System.nanoTime() - t0) / 1e9
                val kind = when { src == null -> "생성"; inputs.size > 1 -> "합성"; else -> "편집" }
                val before = inputs.firstOrNull()?.let { Engine.fit(it, w, h) }
                val item = gallery.add(out.bitmap, before, p, en, kind, seed, sec, out.timing)
                withContext(Dispatchers.Main) {
                    items.add(0, item)
                    Result(item, out.bitmap, before).let { if (editing) edited = it else made = it }
                }
            } catch (_: CancellationException) {
            } catch (_: OutOfMemoryError) { message = "메모리가 모자랍니다. 크기를 낮춰 주세요"
            } catch (e: Throwable) {
                android.util.Log.e("DreamLite", "run", e)
                message = if (e.message?.contains("alloc", true) == true) "메모리가 모자랍니다. 크기를 낮춰 주세요" else e.message ?: "만들지 못했습니다"
            } finally { busy = null }
        }
    }
    fun cancel() { busy = "멈추는 중"; engine.cancel() }

    /** 그린 선을 사진에 합친다. */
    private fun flatten(b: Bitmap): Bitmap {
        if (strokes.isEmpty()) return b
        val out = b.copy(Bitmap.Config.ARGB_8888, true)
        val c = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        for (s in strokes) {
            paint.color = s.color; paint.strokeWidth = s.width * b.width
            val path = android.graphics.Path()
            s.points.forEachIndexed { i, (x, y) -> if (i == 0) path.moveTo(x * b.width, y * b.height) else path.lineTo(x * b.width, y * b.height) }
            if (s.points.size == 1) path.rLineTo(0.1f, 0f)
            c.drawPath(path, paint)
        }
        return out
    }

    fun continueFrom(r: Result) { usePhoto(r.bitmap); refs.clear(); editPrompt = "" }
    fun export(i: Item) = viewModelScope.launch(Dispatchers.IO) { message = runCatching { gallery.export(i) }.fold({ "사진 앱의 DreamLite 앨범에 저장했습니다" }, { "저장하지 못했습니다" }) }
    fun delete(i: Item) { gallery.delete(i); items.remove(i); if (made?.item == i) made = null; if (edited?.item == i) edited = null }

    companion object { const val PACK = "DreamLite2-android-model-v1.bin"; const val MAX_REFS = 2 }
}
