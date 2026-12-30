@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
package dev.dreamlite.studio

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
fun Studio(vm: StudioModel) {
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(vm.message) { vm.message?.let { snack.showSnackbar(it, duration = SnackbarDuration.Long); vm.message = null } }
    Scaffold(
        snackbarHost = { SnackbarHost(snack) },
        bottomBar = {
            if (vm.ready) NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                listOf("만들기" to Icons.Default.AutoAwesome, "편집" to Icons.Default.Brush, "보관함" to Icons.Default.PhotoLibrary).forEachIndexed { i, (n, ic) ->
                    NavigationBarItem(vm.tab == i, { vm.tab = i }, { Icon(ic, null) }, label = { Text(n) })
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).consumeWindowInsets(pad).imePadding().fillMaxSize()) {
            if (!vm.ready) Setup(vm) else when (vm.tab) { 0 -> Make(vm); 1 -> Edit(vm); else -> Library(vm) }
        }
    }
}

@Composable
private fun Setup(vm: StudioModel) = Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
    Spacer(Modifier.height(24.dp))
    Text("DreamLite 스튜디오", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
    Text("그림을 만들고 고치는 모델을 폰에 내려받습니다. 한 번만 받으면 그림은 인터넷 없이 폰에서 만듭니다.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    Card(colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Line("받을 크기", "1.4GB (와이파이 권장)")
            Line("남은 공간", "%.1fGB".format(vm.models.freeBytes() / 1e9))
            Line("폰 메모리", "%.0fGB".format(vm.ramGb))
        }
    }
    OutlinedTextField(vm.server, { vm.server = it }, Modifier.fillMaxWidth(), enabled = !vm.downloading, singleLine = true, label = { Text("다운로드 사이트 주소") })
    if (vm.downloading) {
        val (a, b) = vm.got
        LinearProgressIndicator({ if (b == 0L) 0f else a.toFloat() / b }, Modifier.fillMaxWidth())
        Text(if (b == 0L) "연결하는 중" else if (a == b) "번역 모델을 받는 중" else "%.2f / %.2fGB · 화면을 켜 두세요".format(a / 1e9, b / 1e9), color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton({ vm.cancelDownload() }, Modifier.fillMaxWidth().height(52.dp)) { Text("멈추기") }
    } else Button({ vm.download() }, Modifier.fillMaxWidth().height(52.dp)) { Text("모델 내려받기") }
    Text("모델: ByteDance DreamLite2-mobile (CC BY-NC 4.0, 비상업용)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable private fun Line(k: String, v: String) = Row(Modifier.fillMaxWidth()) { Text(k, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant); Text(v, fontWeight = FontWeight.Medium) }

@Composable
private fun Page(top: Any? = null, content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    LaunchedEffect(top) { if (top != null) scroll.animateScrollTo(0) }   // 새 결과가 나오면 맨 위로
    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
}

@Composable
private fun Make(vm: StudioModel) = Page(vm.made) {
    val r = vm.made
    if (r != null) ResultView(vm, r) else Box(Modifier.fillMaxWidth().aspectRatio(1.6f).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainer), Alignment.Center) {
        Text("만들고 싶은 장면을 적어 주세요", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Prompt(vm.makePrompt, { vm.makePrompt = it }, "예: 비 오는 밤, 네온 불빛이 비치는 골목의 고양이")
    if (vm.makePrompt.isEmpty()) Examples(KoEn.MAKE.keys.toList()) { vm.makePrompt = it }
    Choice("비율", listOf("1:1" to 1.0, "3:4" to 3 / 4.0, "4:3" to 4 / 3.0, "9:16" to 9 / 16.0, "16:9" to 16 / 9.0), vm.ratio) { vm.ratio = it }
    Quality(vm)
    SeedRow(vm)
    Go(vm, "그림 만들기", vm.makePrompt.isNotBlank()) { vm.make() }
}

@Composable
private fun Edit(vm: StudioModel) = Page(vm.edited) {
    val pick = rememberLauncherForActivityResult(PickVisualMedia()) { u: Uri? -> u?.let { vm.openPhoto(it) } }
    val pickRef = rememberLauncherForActivityResult(PickVisualMedia()) { u: Uri? -> u?.let { vm.addRef(it) } }
    val only = PickVisualMediaRequest(PickVisualMedia.ImageOnly)
    val photo = vm.photo
    val done = vm.edited
    if (photo == null) {
        Column(Modifier.fillMaxWidth().aspectRatio(1.2f).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainer).clickable { pick.launch(only) }, Arrangement.Center, Alignment.CenterHorizontally) {
            Icon(Icons.Default.AddPhotoAlternate, null, Modifier.size(44.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(10.dp)); Text("고칠 사진 고르기", fontWeight = FontWeight.SemiBold)
        }
        Text("사진 위에 선을 그려 “그린 고양이를 진짜 고양이로”처럼 부탁할 수도 있습니다.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        return@Page
    }
    if (done != null) {
        ResultView(vm, done)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton({ vm.continueFrom(done) }, Modifier.weight(1f).height(48.dp)) { Text("이 결과를 더 고치기") }
            OutlinedButton({ vm.edited = null }, Modifier.weight(1f).height(48.dp)) { Text("원본으로 다시") }
        }
        return@Page
    }
    var color by remember { mutableStateOf(DRAW[0]) }
    var draw by remember { mutableStateOf(false) }
    DrawPad(photo, vm.strokes, if (draw && vm.busy == null) color else null)
    Row(verticalAlignment = Alignment.CenterVertically) {
        FilterChip(draw, { draw = !draw }, { Text(if (draw) "그리는 중" else "그리기") }, leadingIcon = { Icon(Icons.Default.Draw, null, Modifier.size(18.dp)) })
        Spacer(Modifier.weight(1f))
        if (vm.strokes.isNotEmpty()) IconButton({ vm.strokes.removeAt(vm.strokes.lastIndex) }) { Icon(Icons.AutoMirrored.Filled.Undo, "선 하나 되돌리기") }
        IconButton({ pick.launch(only) }) { Icon(Icons.Default.SwapHoriz, "사진 바꾸기") }
        IconButton({ vm.usePhoto(null) }) { Icon(Icons.Default.Close, "사진 닫기") }
    }
    if (draw) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        DRAW.forEachIndexed { i, c ->
            Box(Modifier.size(48.dp).clip(CircleShape).clickable { color = c }.semantics { contentDescription = DRAW_NAMES[i]; selected = c == color }, Alignment.Center) {
                Box(Modifier.size(if (c == color) 34.dp else 26.dp).clip(CircleShape).background(Color(c)).border(if (c == color) 3.dp else 1.dp, if (c == color) Color.White else Color(0xFF7E938A), CircleShape))
            }
        }
    }
    Prompt(vm.editPrompt, { vm.editPrompt = it }, if (vm.strokes.isNotEmpty()) "예: 그린 고양이를 진짜 고양이로 바꿔줘" else "예: 재킷을 빨간색으로 바꿔줘")
    if (vm.editPrompt.isEmpty()) Examples((if (vm.strokes.isNotEmpty()) KoEn.SKETCH else KoEn.EDIT).keys.toList()) { vm.editPrompt = it }
    Text("함께 쓸 사진 (선택)", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        vm.refs.forEachIndexed { i, b ->
            Box(Modifier.size(72.dp).clip(RoundedCornerShape(12.dp)).clickable { vm.refs.removeAt(i) }) {
                Image(b.asImageBitmap(), "참고 사진 ${i + 1}, 누르면 뺍니다", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Icon(Icons.Default.Close, null, Modifier.align(Alignment.TopEnd).padding(4.dp).size(20.dp).background(Color(0xAA000000), CircleShape).padding(3.dp), tint = Color.White)
            }
        }
        if (vm.refs.size < StudioModel.MAX_REFS) Box(Modifier.size(72.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant).clickable { pickRef.launch(only) }, Alignment.Center) { Icon(Icons.Default.Add, "참고 사진 추가") }
    }
    Quality(vm)
    SeedRow(vm)
    Go(vm, if (vm.refs.isEmpty()) "사진 고치기" else "사진 합치기", vm.editPrompt.isNotBlank()) { vm.edit() }
}

private val DRAW = listOf(0xFF1E5AFF.toInt(), 0xFFFF3D8B.toInt(), 0xFFFFD500.toInt(), 0xFF111111.toInt())
private val DRAW_NAMES = listOf("파랑", "분홍", "노랑", "검정")

@Composable
private fun DrawPad(photo: Bitmap, strokes: MutableList<Stroke>, color: Int?) {
    val img = remember(photo) { photo.asImageBitmap() }
    var live by remember { mutableStateOf<List<Pair<Float, Float>>>(emptyList()) }
    Box(Modifier.fillMaxWidth().heightIn(max = 460.dp), Alignment.Center) {
        Box(Modifier.aspectRatio(photo.width.toFloat() / photo.height).clip(RoundedCornerShape(16.dp))) {
            Image(img, "고칠 사진", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
            Canvas(Modifier.fillMaxSize().pointerInput(color, photo) {
                if (color == null) return@pointerInput
                awaitEachGesture {
                    val d = awaitFirstDown(); d.consume()
                    fun p(o: Offset) = (o.x / size.width).coerceIn(0f, 1f) to (o.y / size.height).coerceIn(0f, 1f)
                    live = listOf(p(d.position))
                    while (true) {
                        val c = awaitPointerEvent().changes.firstOrNull { it.id == d.id } ?: break
                        if (!c.pressed) break
                        c.consume(); live = live + p(c.position)
                    }
                    strokes += Stroke(color, LINE, live); live = emptyList()
                }
            }) {
                strokes.forEach { line(it.points, it.color, it.width) }
                if (color != null) line(live, color, LINE)
            }
        }
    }
}
private const val LINE = 0.008f
private fun DrawScope.line(pts: List<Pair<Float, Float>>, color: Int, w: Float) {
    if (pts.isEmpty()) return
    val path = Path()
    pts.forEachIndexed { i, (x, y) -> if (i == 0) path.moveTo(x * size.width, y * size.height) else path.lineTo(x * size.width, y * size.height) }
    if (pts.size == 1) path.relativeLineTo(0.1f, 0f)
    drawPath(path, Color(color), style = androidx.compose.ui.graphics.drawscope.Stroke(w * size.width, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

@Composable
private fun Prompt(v: String, set: (String) -> Unit, hint: String) = OutlinedTextField(v, set, Modifier.fillMaxWidth(), minLines = 2, maxLines = 5, placeholder = { Text(hint) },
    trailingIcon = if (v.isEmpty()) null else ({ IconButton({ set("") }) { Icon(Icons.Default.Clear, "지우기") } }), shape = RoundedCornerShape(14.dp))

@Composable
private fun Examples(l: List<String>, pick: (String) -> Unit) = Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { l.forEach { SuggestionChip({ pick(it) }, { Text(it) }) } }

@Composable
private fun <T> Choice(title: String, l: List<Pair<String, T>>, v: T, set: (T) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) { l.forEachIndexed { i, (n, x) -> SegmentedButton(x == v, { set(x) }, SegmentedButtonDefaults.itemShape(i, l.size), icon = {}) { Text(n, maxLines = 1) } } }
}

@Composable
private fun Quality(vm: StudioModel) {
    Choice("크기", listOf("빠르게 512" to 512, "보통 768" to 768, "크게 1024" to 1024), vm.base) { vm.pickBase(it) }
    if (vm.base == 1024 && vm.ramGb < 7) Text("이 폰의 메모리로는 1024가 중간에 꺼질 수 있습니다.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun SeedRow(vm: StudioModel) = Row(verticalAlignment = Alignment.CenterVertically) {
    val s = vm.fixedSeed
    Column(Modifier.weight(1f)) {
        Text(if (s == null) "매번 다르게" else "시드 $s 고정")
        Text(if (s == null) "누를 때마다 새 결과가 나옵니다" else "같은 문장이면 같은 결과가 나옵니다", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Switch(s == null, { vm.fixedSeed = if (it) null else (vm.items.firstOrNull()?.seed ?: 42L) }, Modifier.semantics { contentDescription = "매번 다르게" })
}

@Composable
private fun Go(vm: StudioModel, label: String, enabled: Boolean, run: () -> Unit) {
    val focus = LocalFocusManager.current
    val busy = vm.busy
    if (busy == null) return Button({ focus.clearFocus(); run() }, Modifier.fillMaxWidth().height(54.dp), enabled = enabled) { Text(label, fontWeight = FontWeight.Bold) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(200) } }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LinearProgressIndicator({ vm.progress }, Modifier.fillMaxWidth())
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("$busy · ${(now - vm.startedAt).coerceAtLeast(0) / 1000}초", Modifier.weight(1f))
            TextButton({ vm.cancel() }) { Text("멈추기") }
        }
    }
}

@Composable
private fun ResultView(vm: StudioModel, r: Result) {
    var showBefore by remember(r) { mutableStateOf(false) }
    val now = remember(r) { r.bitmap.asImageBitmap() }
    val old = remember(r) { r.before?.asImageBitmap() }
    Box(Modifier.fillMaxWidth().heightIn(max = 520.dp), Alignment.Center) {
        Box(Modifier.aspectRatio(r.bitmap.width.toFloat() / r.bitmap.height).clip(RoundedCornerShape(16.dp)).pointerInput(r) { if (old != null) detectTapGestures(onPress = { showBefore = true; tryAwaitRelease(); showBefore = false }) }) {
            Image(if (showBefore && old != null) old else now, if (showBefore) "원본" else "결과: ${r.item.prompt}", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
            if (old != null) Text(if (showBefore) "원본" else "누르고 있으면 원본", Modifier.align(Alignment.TopStart).padding(10.dp).background(Color(0xB3000000), RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 5.dp), color = Color.White, style = MaterialTheme.typography.labelMedium)
        }
    }
    Info(r.item) { if (r.item.kind == "생성") vm.makePrompt = it else { vm.editPrompt = it; vm.edited = null } }
    Actions(vm, r.item)
}

@Composable
private fun Info(i: Item, fix: ((String) -> Unit)? = null) = Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    if (i.english != i.prompt) Row(verticalAlignment = Alignment.CenterVertically) {
        Text("영어: ${i.english}", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.secondary)
        if (fix != null) TextButton({ fix(i.english) }) { Text("영어 고치기") }
    }
    Text("${i.kind} · ${i.width}×${i.height} · ${"%.1f".format(i.seconds)}초 · 시드 ${i.seed}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (i.timing.isNotEmpty()) Text(i.timing, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Actions(vm: StudioModel, i: Item, edit: Boolean = i.kind == "생성") {
    val ctx = LocalContext.current
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton({ vm.export(i) }) { Icon(Icons.Default.Download, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("저장") }
        FilledTonalButton({ ctx.startActivity(vm.gallery.shareIntent(i)) }) { Icon(Icons.Default.Share, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("공유") }
        if (edit) FilledTonalButton({ vm.editItem(i) }, enabled = vm.busy == null) { Icon(Icons.Default.Brush, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("편집") }
    }
}

@Composable
private fun Picture(vm: StudioModel, i: Item, sample: Int, modifier: Modifier, scale: ContentScale) {
    val b by produceState<ImageBitmap?>(null, i.file, sample) { value = withContext(Dispatchers.IO) { vm.gallery.load(i.file, sample)?.asImageBitmap() } }
    b?.let { Image(it, "${i.kind}: ${i.prompt}", modifier, contentScale = scale) } ?: Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant))
}

@Composable
private fun Library(vm: StudioModel) {
    var open by remember { mutableStateOf<Item?>(null) }
    var ask by remember { mutableStateOf(false) }
    val i = open
    if (i == null) {
        if (vm.items.isEmpty()) return Box(Modifier.fillMaxSize(), Alignment.Center) { Text("만든 그림이 여기에 모입니다", color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center) }
        return LazyVerticalGrid(GridCells.Adaptive(150.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(vm.items, key = { it.file.name }) { Picture(vm, it, 2, Modifier.aspectRatio(1f).clip(RoundedCornerShape(12.dp)).clickable { open = it }, ContentScale.Crop) }
        }
    }
    BackHandler { open = null }
    Page {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton({ open = null }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "목록으로") }
            Spacer(Modifier.weight(1f))
            IconButton({ ask = true }) { Icon(Icons.Default.Delete, "삭제") }
        }
        Picture(vm, i, 1, Modifier.fillMaxWidth().aspectRatio(i.width.toFloat() / i.height).clip(RoundedCornerShape(16.dp)), ContentScale.FillBounds)
        Text(i.prompt)
        Info(i)
        Actions(vm, i, true)
    }
    if (ask) AlertDialog({ ask = false }, title = { Text("이 그림을 지울까요?") }, text = { Text("보관함에서 지웁니다. 사진 앱에 저장한 것은 남습니다.") },
        confirmButton = { TextButton({ ask = false; open = null; vm.delete(i) }) { Text("지우기") } }, dismissButton = { TextButton({ ask = false }) { Text("취소") } })
}
