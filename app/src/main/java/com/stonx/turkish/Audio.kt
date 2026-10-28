package com.stonx.turkish

import android.content.ComponentName
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.delay
import java.util.Locale

val Track = Color(0xFF3A3F4A)

/** يربط الواجهة بخدمة التشغيل في الخلفية. يرجع null لحد ما الاتصال يتم. */
@Composable
fun rememberAudio(): AudioUiState? {
    val ctx = LocalContext.current
    var controller by remember { mutableStateOf<MediaController?>(null) }
    DisposableEffect(Unit) {
        val token = SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))
        val future = MediaController.Builder(ctx, token).buildAsync()
        future.addListener(
            { controller = runCatching { future.get() }.getOrNull() },
            ContextCompat.getMainExecutor(ctx)
        )
        onDispose {
            controller = null
            MediaController.releaseFuture(future)
        }
    }
    val c = controller ?: return null
    val state = remember(c) { AudioUiState(c) }
    DisposableEffect(state) {
        val l = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) = state.sync()
        }
        c.addListener(l)
        state.sync()
        onDispose { c.removeListener(l) }
    }
    LaunchedEffect(state) {
        while (true) {
            state.tick()
            delay(200)
        }
    }
    return state
}

class AudioUiState(val player: Player) {
    var hasMedia by mutableStateOf(false)
    var mediaId by mutableStateOf<String?>(null)
    var title by mutableStateOf("")
    var subtitle by mutableStateOf("")
    var isPlaying by mutableStateOf(false)
    var buffering by mutableStateOf(false)
    var duration by mutableLongStateOf(0L)
    var position by mutableLongStateOf(0L)
    var speed by mutableFloatStateOf(1f)
    var repeatOne by mutableStateOf(false)

    fun sync() {
        val item = player.currentMediaItem
        hasMedia = item != null
        mediaId = item?.mediaId
        title = player.mediaMetadata.title?.toString() ?: ""
        subtitle = player.mediaMetadata.artist?.toString() ?: ""
        isPlaying = player.isPlaying
        buffering = player.playbackState == Player.STATE_BUFFERING
        speed = player.playbackParameters.speed
        repeatOne = player.repeatMode == Player.REPEAT_MODE_ONE
        tick()
    }

    fun tick() {
        val d = player.duration
        duration = if (d == C.TIME_UNSET || d < 0) 0L else d
        position = player.currentPosition.coerceAtLeast(0L)
    }

    fun play(ctx: Context, e: Entry, subtitle: String) {
        val id = e.uri.toString()
        if (player.currentMediaItem?.mediaId == id) {
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
            if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
            player.play()
            return
        }
        val item = MediaItem.Builder()
            .setMediaId(id)
            .setUri(e.uri)
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(e.uri).build())
            .setMediaMetadata(
                MediaMetadata.Builder().setTitle(e.title).setArtist(subtitle).build()
            )
            .build()
        AbLoop.clear()
        val saved = Positions.get(ctx, id)
        val start = (saved - 2_000L).coerceAtLeast(0L)
        player.setMediaItem(item, start)
        player.prepare()
        player.play()
        if (saved > 0) {
            Toast.makeText(ctx, "كمّلنا من ${fmt(start)}", Toast.LENGTH_SHORT).show()
        }
    }

    fun toggle() {
        if (player.isPlaying) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
            if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
            player.play()
        }
    }

    fun seekTo(ms: Long) {
        val max = if (duration > 0) duration else Long.MAX_VALUE
        val t = ms.coerceIn(0L, max)
        player.seekTo(t)
        position = t
    }

    fun seekBy(ms: Long) = seekTo(player.currentPosition + ms)

    fun changeSpeed(s: Float) {
        player.setPlaybackSpeed(s)
        speed = s
    }

    fun toggleRepeat() {
        player.repeatMode = if (repeatOne) Player.REPEAT_MODE_OFF else Player.REPEAT_MODE_ONE
        repeatOne = !repeatOne
    }

    fun stop() {
        AbLoop.clear()
        player.stop()
        player.clearMediaItems()
        sync()
    }
}

fun fmt(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, sec)
    else String.format(Locale.US, "%02d:%02d", m, sec)
}

private fun speedText(s: Float): String {
    val t = String.format(Locale.US, "%.2f", s).trimEnd('0').trimEnd('.')
    return "${t}x"
}

/** مشغل الصوت الثابت أسفل الشاشة: صغير وانت بتقرا، ويتفتح للتحكم الكامل. */
@Composable
fun AudioDock(a: AudioUiState, expanded: Boolean, onExpand: (Boolean) -> Unit) {
    BackHandler(enabled = expanded) { onExpand(false) }
    Surface(
        color = Card,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        shadowElevation = 16.dp,
        modifier = Modifier.fillMaxWidth().animateContentSize()
    ) {
        Column {
            if (expanded) FullPanel(a) { onExpand(false) } else MiniBar(a) { onExpand(true) }
        }
    }
}

@Composable
private fun Ltr(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { content() }
}

@Composable
private fun MiniBar(a: AudioUiState, onExpand: () -> Unit) {
    val frac = if (a.duration > 0) (a.position.toFloat() / a.duration).coerceIn(0f, 1f) else 0f
    Ltr {
        Box(Modifier.fillMaxWidth().height(3.dp).background(Track)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(frac).background(Red))
        }
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PlayButton(a, 46.dp)
        Spacer(Modifier.width(10.dp))
        Column(
            Modifier
                .weight(1f)
                .clip(RoundedCornerShape(8.dp))
                .clickable { onExpand() }
                .padding(vertical = 2.dp)
        ) {
            Text(
                a.title, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Text(
                "${fmt(a.position)} / ${fmt(a.duration)}  •  ${speedText(a.speed)}" +
                    if (AbLoop.active) "  •  A-B" else "",
                color = Muted, fontSize = 12.sp, maxLines = 1
            )
        }
        Ltr {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Pill("−5") { a.seekBy(-5_000) }
                Spacer(Modifier.width(6.dp))
                Pill("+5") { a.seekBy(5_000) }
            }
        }
        Spacer(Modifier.width(6.dp))
        Pill("▲") { onExpand() }
    }
}

@Composable
private fun FullPanel(a: AudioUiState, onCollapse: () -> Unit) {
    val ctx = LocalContext.current
    var drag by remember { mutableStateOf<Float?>(null) }

    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    a.title, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis
                )
                if (a.subtitle.isNotEmpty()) Text(a.subtitle, color = Muted, fontSize = 12.sp)
            }
            Pill("إيقاف", Muted) { a.stop() }
            Spacer(Modifier.width(6.dp))
            Pill("▼") { onCollapse() }
        }

        Spacer(Modifier.height(6.dp))
        Ltr {
            Column {
                val max = a.duration.coerceAtLeast(1L).toFloat()
                Slider(
                    value = (drag ?: a.position.toFloat()).coerceIn(0f, max),
                    onValueChange = { drag = it },
                    onValueChangeFinished = {
                        drag?.let { a.seekTo(it.toLong()) }
                        drag = null
                    },
                    valueRange = 0f..max,
                    enabled = a.duration > 0,
                    colors = SliderDefaults.colors(
                        thumbColor = Red,
                        activeTrackColor = Red,
                        inactiveTrackColor = Track
                    )
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(fmt(drag?.toLong() ?: a.position), color = Muted, fontSize = 12.sp)
                    Text(fmt(a.duration), color = Muted, fontSize = 12.sp)
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Pill("−10") { a.seekBy(-10_000) }
                    Pill("−5") { a.seekBy(-5_000) }
                    PlayButton(a, 64.dp)
                    Pill("+5") { a.seekBy(5_000) }
                    Pill("+10") { a.seekBy(10_000) }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Text("السرعة", color = Muted, fontSize = 12.sp)
        Spacer(Modifier.height(4.dp))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            for (s in listOf(0.5f, 0.75f, 0.9f, 1f, 1.25f, 1.5f, 2f)) {
                Chip(speedText(s), selected = a.speed == s) { a.changeSpeed(s) }
            }
        }

        Spacer(Modifier.height(12.dp))
        Text("التكرار", color = Muted, fontSize = 12.sp)
        Spacer(Modifier.height(4.dp))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Chip("الملف كله", selected = a.repeatOne) { a.toggleRepeat() }
            Chip(
                if (AbLoop.a >= 0) "A ${fmt(AbLoop.a)}" else "بداية A",
                selected = AbLoop.a >= 0
            ) {
                AbLoop.a = a.position
                if (AbLoop.b <= AbLoop.a) AbLoop.b = -1L
            }
            Chip(
                if (AbLoop.b >= 0) "B ${fmt(AbLoop.b)}" else "نهاية B",
                selected = AbLoop.b >= 0
            ) {
                if (AbLoop.a < 0) {
                    Toast.makeText(ctx, "حدد بداية المقطع A الأول", Toast.LENGTH_SHORT).show()
                } else if (a.position <= AbLoop.a + 500) {
                    Toast.makeText(ctx, "النهاية لازم تكون بعد البداية", Toast.LENGTH_SHORT).show()
                } else {
                    AbLoop.b = a.position
                    a.seekTo(AbLoop.a)
                }
            }
            if (AbLoop.a >= 0 || AbLoop.b >= 0) {
                Chip("مسح المقطع", selected = false) { AbLoop.clear() }
            }
        }
        if (AbLoop.active) {
            Spacer(Modifier.height(6.dp))
            Text(
                "بيكرر المقطع من ${fmt(AbLoop.a)} لحد ${fmt(AbLoop.b)}",
                color = Red, fontSize = 12.sp
            )
        }
    }
}

@Composable
private fun PlayButton(a: AudioUiState, size: Dp) {
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(Red)
            .clickable { a.toggle() },
        contentAlignment = Alignment.Center
    ) {
        if (a.buffering && !a.isPlaying) {
            CircularProgressIndicator(
                color = Color.White, strokeWidth = 2.dp,
                modifier = Modifier.size(size * 0.45f)
            )
        } else {
            PlayPauseIcon(a.isPlaying, Color.White, size * 0.5f)
        }
    }
}

@Composable
fun PlayPauseIcon(playing: Boolean, color: Color, size: Dp) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        if (playing) {
            val bw = w * 0.24f
            drawRect(color, topLeft = Offset(w * 0.18f, h * 0.14f), size = Size(bw, h * 0.72f))
            drawRect(color, topLeft = Offset(w * 0.58f, h * 0.14f), size = Size(bw, h * 0.72f))
        } else {
            val p = Path().apply {
                moveTo(w * 0.26f, h * 0.12f)
                lineTo(w * 0.88f, h * 0.5f)
                lineTo(w * 0.26f, h * 0.88f)
                close()
            }
            drawPath(p, color)
        }
    }
}

@Composable
private fun Pill(text: String, color: Color = Color.White, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(Track)
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = color, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) Red else Track)
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = Color.White, fontSize = 13.sp)
    }
}
