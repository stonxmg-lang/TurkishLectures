package com.stonx.turkish

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.LruCache
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@Composable
fun Viewer(e: Entry, onBack: () -> Unit) {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().background(Bg)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onBack) { Text("→ رجوع", color = Muted) }
            Text(
                text = e.title,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontSize = 15.sp
            )
            TextButton(onClick = { Actions.open(ctx, e) }) { Text("خارجي", color = Muted) }
            TextButton(onClick = { Actions.share(ctx, e) }) { Text("مشاركة", color = Red) }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (e.kind) {
                Kind.VIDEO, Kind.AUDIO -> MediaPlayerView(e)
                Kind.IMAGE -> ImageViewer(e)
                Kind.PDF -> PdfViewer(e)
                else -> {}
            }
        }
    }
}

@Composable
fun MediaPlayerView(e: Entry) {
    val ctx = LocalContext.current
    val exo = remember(e.uri) {
        ExoPlayer.Builder(ctx)
            .setAudioAttributes(AudioAttributes.DEFAULT, true)
            .setHandleAudioBecomingNoisy(true)
            .build().apply {
                setMediaItem(MediaItem.fromUri(e.uri))
                prepare()
                playWhenReady = true
            }
    }
    var speed by remember { mutableStateOf(1f) }
    var loop by remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    DisposableEffect(exo) {
        val obs = LifecycleEventObserver { _, ev ->
            if (ev == Lifecycle.Event.ON_PAUSE) exo.pause()
        }
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                Toast.makeText(ctx, "تعذر تشغيل الملف، جرّب زرار خارجي", Toast.LENGTH_LONG).show()
            }
        }
        exo.addListener(listener)
        lifecycle.addObserver(obs)
        onDispose {
            lifecycle.removeObserver(obs)
            exo.removeListener(listener)
            exo.release()
        }
    }
    LaunchedEffect(speed) { exo.setPlaybackSpeed(speed) }
    LaunchedEffect(loop) {
        exo.repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
    }

    val isAudio = e.kind == Kind.AUDIO
    Column(Modifier.fillMaxSize()) {
        if (isAudio) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("🎧", fontSize = 90.sp)
                    Text(
                        e.title, fontSize = 18.sp, textAlign = TextAlign.Center,
                        modifier = Modifier.padding(24.dp)
                    )
                }
            }
        }
        val pvMod = if (isAudio) Modifier.fillMaxWidth().height(170.dp)
        else Modifier.weight(1f).fillMaxWidth()
        AndroidView(
            modifier = pvMod,
            factory = { c ->
                PlayerView(c).apply {
                    player = exo
                    useController = true
                    if (isAudio) {
                        controllerShowTimeoutMs = 0
                        controllerHideOnTouch = false
                    }
                    showController()
                }
            }
        )
        val speeds = listOf(0.75f, 1f, 1.25f, 1.5f)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = {
                val i = speeds.indexOf(speed)
                speed = speeds[(i + 1) % speeds.size]
            }) { Text("السرعة: ${speed}x", color = Red) }
            TextButton(onClick = { loop = !loop }) {
                Text(if (loop) "التكرار: شغال" else "التكرار: واقف", color = if (loop) Red else Muted)
            }
        }
    }
}

private fun loadBitmap(ctx: Context, uri: Uri): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var s = 1
    while (bounds.outWidth / s > 2400 || bounds.outHeight / s > 2400) s *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = s }
    return ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
}

@Composable
fun ImageViewer(e: Entry) {
    val ctx = LocalContext.current
    var bmp by remember(e.uri) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(e.uri) {
        bmp = withContext(Dispatchers.IO) { runCatching { loadBitmap(ctx, e.uri) }.getOrNull() }
    }
    var scale by remember { mutableStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier.fillMaxSize().pointerInput(Unit) {
            detectTransformGestures { _, pan, zoom, _ ->
                scale = (scale * zoom).coerceIn(1f, 5f)
                offset = if (scale == 1f) Offset.Zero else offset + pan
            }
        },
        contentAlignment = Alignment.Center
    ) {
        val b = bmp
        if (b != null) {
            Image(
                bitmap = b.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().graphicsLayer(
                    scaleX = scale, scaleY = scale,
                    translationX = offset.x, translationY = offset.y
                )
            )
        } else {
            CircularProgressIndicator(color = Red)
        }
    }
}

class PdfHolder(private val ctx: Context, private val uri: Uri) {
    private var pfd: ParcelFileDescriptor? = null
    private var renderer: PdfRenderer? = null
    private val mutex = Mutex()
    private val cache = object : LruCache<Int, Bitmap>(48 * 1024 * 1024) {
        override fun sizeOf(key: Int, value: Bitmap): Int = value.byteCount
    }

    suspend fun open(): Int = withContext(Dispatchers.IO) {
        val fd = ctx.contentResolver.openFileDescriptor(uri, "r")
            ?: return@withContext 0
        pfd = fd
        val r = PdfRenderer(fd)
        renderer = r
        r.pageCount
    }

    suspend fun render(index: Int, width: Int): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            mutex.withLock {
                val hit = cache.get(index)
                if (hit != null) return@withLock hit
                val r = renderer ?: return@withLock null
                val page = r.openPage(index)
                try {
                    val h = (width.toFloat() * page.height / page.width).toInt().coerceAtLeast(1)
                    val b = Bitmap.createBitmap(width, h, Bitmap.Config.ARGB_8888)
                    b.eraseColor(android.graphics.Color.WHITE)
                    page.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    cache.put(index, b)
                    b
                } finally {
                    page.close()
                }
            }
        }.getOrNull()
    }

    fun close() {
        runCatching { renderer?.close() }
        runCatching { pfd?.close() }
    }
}

@Composable
fun PdfViewer(e: Entry) {
    val ctx = LocalContext.current
    val holder = remember(e.uri) { PdfHolder(ctx, e.uri) }
    var count by remember(e.uri) { mutableStateOf(-1) }
    DisposableEffect(holder) { onDispose { holder.close() } }
    LaunchedEffect(holder) { count = runCatching { holder.open() }.getOrDefault(0) }
    val w = (ctx.resources.displayMetrics.widthPixels * 1.25f).toInt()

    when {
        count < 0 -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = Red)
        }
        count == 0 -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("تعذر عرض الملف، جرّب زرار خارجي", color = Muted)
        }
        else -> LazyColumn(
            Modifier.fillMaxSize().background(Color(0xFF2A2D35)),
            contentPadding = PaddingValues(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(count) { i -> PdfPage(holder, i, w) }
        }
    }
}

@Composable
fun PdfPage(holder: PdfHolder, index: Int, width: Int) {
    val bmp by produceState<Bitmap?>(null, holder, index) {
        value = holder.render(index, width)
    }
    val b = bmp
    if (b != null) {
        Image(
            bitmap = b.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.FillWidth,
            modifier = Modifier.fillMaxWidth()
        )
    } else {
        Box(Modifier.fillMaxWidth().height(420.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = Red)
        }
    }
}
