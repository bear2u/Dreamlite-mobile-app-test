package dev.dreamlite.studio

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.Color

class MainActivity : ComponentActivity() {
    private val vm by viewModels<StudioModel>()

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        if (state == null) receive(intent)
        setContent {
            MaterialTheme(colorScheme = Colors) {
                val awake = vm.busy != null || vm.downloading
                LaunchedEffect(awake) { if (awake) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
                Studio(vm)
            }
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); receive(intent) }

    /** 다른 앱에서 사진을 공유하면 바로 편집으로 연다. */
    private fun receive(i: Intent?) {
        if (i?.action != Intent.ACTION_SEND) return
        val text = i.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        @Suppress("DEPRECATION") val uri = i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        if (uri == null) { vm.tab = 0; vm.makePrompt = text } else { vm.tab = 1; vm.editPrompt = text; vm.openPhoto(uri) }
    }
}

val Lime = Color(0xFFC8F560)
private val Colors = darkColorScheme(
    primary = Lime, onPrimary = Color(0xFF12241E), primaryContainer = Color(0xFF2C4A3F), onPrimaryContainer = Color(0xFFE6F9BE),
    secondary = Color(0xFF85D6C3), onSecondary = Color(0xFF0E1513), secondaryContainer = Color(0xFF24443A), onSecondaryContainer = Color(0xFFDDF5EC),
    background = Color(0xFF0E1513), onBackground = Color(0xFFE8F0EC), surface = Color(0xFF0E1513), onSurface = Color(0xFFE8F0EC),
    surfaceVariant = Color(0xFF1D2925), onSurfaceVariant = Color(0xFFAFC0B9), surfaceContainer = Color(0xFF15201C), surfaceContainerHigh = Color(0xFF1D2925), surfaceContainerHighest = Color(0xFF26352F),
    outline = Color(0xFF5E726A), outlineVariant = Color(0xFF33443D), error = Color(0xFFFF9B85), onError = Color(0xFF3A0B00),
)
