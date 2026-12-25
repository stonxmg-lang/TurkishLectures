package com.stonx.turkish

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

val Red = androidx.compose.ui.graphics.Color(0xFFE30A17)
val Bg = androidx.compose.ui.graphics.Color(0xFF0F1115)
val Card = androidx.compose.ui.graphics.Color(0xFF1A1D24)
val Muted = androidx.compose.ui.graphics.Color(0xFF9AA0AC)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Red,
                    background = Bg,
                    surface = Card,
                    onBackground = androidx.compose.ui.graphics.Color.White,
                    onSurface = androidx.compose.ui.graphics.Color.White
                )
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    App()
                    UpdateCheck()
                }
            }
        }
    }
}

@Composable
fun App() {
    val ctx = LocalContext.current
    var ready by remember { mutableStateOf(Content.isBaseReady(ctx)) }
    var lectures by remember { mutableStateOf<List<Lecture>?>(null) }
    var selected by remember { mutableStateOf<Lecture?>(null) }
    var viewing by remember { mutableStateOf<Entry?>(null) }

    val audio = rememberAudio()
    var dockExpanded by remember { mutableStateOf(false) }
    val onAudio: (Entry, String) -> Unit = { e, sub ->
        if (audio != null) {
            audio.play(ctx, e, sub)
            dockExpanded = true
        } else {
            Toast.makeText(ctx, "المشغل لسه بيجهز، جرّب تاني", Toast.LENGTH_SHORT).show()
        }
    }
    LaunchedEffect(viewing) {
        if (viewing?.kind == Kind.VIDEO) audio?.player?.pause()
    }
    BackHandler(enabled = selected != null || viewing != null) {
        if (viewing != null) viewing = null else selected = null
    }

    // أول تشغيل: فكّ المحتوى المدمج، وبعدها حمّل قائمة المحاضرات
    LaunchedEffect(ready) {
        if (ready) {
            lectures = withContext(Dispatchers.IO) {
                runCatching { Content.lectures(ctx) }.getOrDefault(emptyList())
            }
        }
    }

    Scaffold(containerColor = Bg) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                val list = lectures
                val sel = selected
                when {
                    !ready -> SetupScreen { ready = true }
                    list == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Red)
                    }
                    sel != null -> Box(Modifier.fillMaxSize()) {
                        LectureScreen(
                            sel,
                            playingId = audio?.mediaId,
                            onView = { e ->
                                if (e.kind == Kind.AUDIO) onAudio(e, "المحاضرة " + String.format(Locale.US, "%02d", sel.number))
                                else viewing = e
                            }
                        ) { selected = null }
                        val v = viewing
                        if (v != null) {
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .background(Bg)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) {}
                            ) {
                                Viewer(v) { viewing = null }
                            }
                        }
                    }
                    else -> LectureList(list, onOpen = { selected = it })
                }
            }
            val a = audio
            if (a != null && a.hasMedia && viewing?.kind != Kind.VIDEO) {
                AudioDock(a, dockExpanded) { dockExpanded = it }
            }
        }
    }
}

@Composable
fun SetupScreen(onReady: () -> Unit) {
    val ctx = LocalContext.current
    var done by remember { mutableStateOf(0) }
    var total by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            runCatching { Content.extractBase(ctx) { d, t -> done = d; total = t } }
        }
        onReady()
    }
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("تعلم التركية", fontSize = 32.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(16.dp))
        Text("بنجهّز المحتوى لأول مرة…", color = Muted, textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        CircularProgressIndicator(color = Red)
        if (total > 0) {
            Spacer(Modifier.height(12.dp))
            Text("$done / $total", color = Muted, fontSize = 13.sp)
        }
    }
}

@Composable
fun LectureList(items: List<Lecture>, onOpen: (Lecture) -> Unit) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("تعلم التركية", fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
        }
        items(items) { l -> LectureCard(l) { onOpen(l) } }
    }
}

@Composable
fun LectureCard(l: Lecture, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Card,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable { onClick() }
    ) {
        Row(
            Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(48.dp).background(Red, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    String.format(Locale.US, "%02d", l.number),
                    fontWeight = FontWeight.Bold, fontSize = 18.sp
                )
            }
            Spacer(Modifier.width(16.dp))
            Column {
                Text(
                    "المحاضرة " + String.format(Locale.US, "%02d", l.number),
                    fontSize = 18.sp, fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "تحضير: ${l.prepCount} ملف  •  جمل: ${l.sentencesCount} ملف",
                    color = Muted, fontSize = 13.sp
                )
            }
        }
    }
}

@Composable
fun LectureScreen(l: Lecture, playingId: String?, onView: (Entry) -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    var sections by remember(l.number) { mutableStateOf<List<Section>?>(null) }
    var refresh by remember { mutableStateOf(0) }

    LaunchedEffect(l.number, refresh) {
        sections = withContext(Dispatchers.IO) {
            runCatching { Content.lecture(ctx, l.number) }.getOrDefault(emptyList())
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onBack) { Text("→ رجوع", color = Muted) }
            Spacer(Modifier.width(8.dp))
            Text(
                "المحاضرة " + String.format(Locale.US, "%02d", l.number),
                fontSize = 22.sp, fontWeight = FontWeight.Bold
            )
        }
        val secs = sections
        if (secs == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Red)
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                for (s in secs) {
                    item {
                        Text(
                            s.title, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                            color = Red, modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                    items(s.entries) { e ->
                        EntryRow(e, e.uri.toString() == playingId, onView) { refresh++ }
                    }
                }
            }
        }
    }
}

@Composable
fun EntryRow(e: Entry, playing: Boolean, onView: (Entry) -> Unit, onChanged: () -> Unit) {
    val ctx = LocalContext.current
    val isVideo = e.kind == Kind.VIDEO
    val needsDownload = isVideo && !e.available
    val dlProgress = DownloadState.progress[e.file.path]
    val downloading = dlProgress != null

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Card,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable {
                when {
                    downloading -> {}
                    needsDownload -> DownloadState.enqueue(ctx, e) { ok ->
                        if (ok) onChanged()
                        else Toast.makeText(ctx, "فشل التنزيل، جرّب تاني", Toast.LENGTH_SHORT).show()
                    }
                    e.opensInApp -> onView(e)
                    else -> Actions.open(ctx, e)
                }
            }
    ) {
        Row(
            Modifier.padding(start = 8.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(e.kind.icon, fontSize = 26.sp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(e.title, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(2.dp))
                when {
                    downloading -> {
                        val p = dlProgress ?: 0f
                        Text("بيتنزّل… ${(p * 100).toInt()}%", color = Red, fontSize = 12.sp)
                        Spacer(Modifier.height(4.dp))
                        androidx.compose.material3.LinearProgressIndicator(
                            progress = { p.coerceIn(0f, 1f) },
                            color = Red,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    playing -> Text("▶ شغال دلوقتي", color = Red, fontSize = 12.sp)
                    needsDownload -> Text(
                        "فيديو  •  ${sizeText(e.size)}  •  اضغط للتنزيل",
                        color = Muted, fontSize = 12.sp
                    )
                    else -> Text(e.kind.label + "  •  " + sizeText(e.size), color = Muted, fontSize = 12.sp)
                }
            }
            when {
                downloading -> {}
                needsDownload -> Text("⬇", color = Red, fontSize = 22.sp)
                else -> TextButton(onClick = { Actions.share(ctx, e) }) { Text("مشاركة", color = Red) }
            }
        }
    }
}

fun sizeText(b: Long): String =
    if (b >= 1_048_576L) String.format(Locale.US, "%.1f MB", b / 1048576.0)
    else String.format(Locale.US, "%d KB", maxOf(1L, b / 1024))
