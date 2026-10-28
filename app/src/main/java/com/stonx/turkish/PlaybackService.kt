package com.stonx.turkish

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/** نقطتي التكرار A-B (بالمللي ثانية). ‎-1 يعني غير محددة. */
object AbLoop {
    var a by mutableLongStateOf(-1L)
    var b by mutableLongStateOf(-1L)
    val active: Boolean get() = a >= 0 && b > a
    fun clear() {
        a = -1L
        b = -1L
    }
}

/** حفظ آخر مكان وقفت عنده في كل ملف صوتي. */
object Positions {
    private fun prefs(ctx: Context) =
        ctx.getSharedPreferences("positions", Context.MODE_PRIVATE)

    fun get(ctx: Context, id: String): Long = prefs(ctx).getLong(id, 0L)

    fun save(ctx: Context, id: String, pos: Long, dur: Long) {
        val e = prefs(ctx).edit()
        if (pos < 5_000L || (dur > 0 && pos > dur - 5_000L)) e.remove(id) else e.putLong(id, pos)
        e.apply()
    }
}

/**
 * خدمة تشغيل الصوت في الخلفية: الصوت يفضل شغال وانت بتقرا PDF أو ملف نصي
 * أو حتى لو فتحت الملف في تطبيق خارجي، ومعاه إشعار فيه أزرار التحكم.
 */
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private val handler = Handler(Looper.getMainLooper())
    private var ticks = 0

    private val loop = object : Runnable {
        override fun run() {
            val p = session?.player
            if (p != null && p.isPlaying) {
                if (AbLoop.active && p.currentPosition >= AbLoop.b) p.seekTo(AbLoop.a)
                if (++ticks % 20 == 0) savePos(p)
            }
            handler.postDelayed(this, 100)
        }
    }

    private fun savePos(p: Player) {
        val id = p.currentMediaItem?.mediaId ?: return
        if (id.isEmpty()) return
        Positions.save(this, id, p.currentPosition, p.duration)
    }

    private val callback = object : MediaSession.Callback {
        // الـ URI بيوصل للخدمة عن طريق requestMetadata، فنرجعه للعنصر عشان المشغل يقدر يفتحه
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>
        ): ListenableFuture<MutableList<MediaItem>> {
            val out = mediaItems.map { m ->
                val u = m.requestMetadata.mediaUri ?: m.localConfiguration?.uri
                if (u != null) m.buildUpon().setUri(u).build() else m
            }.toMutableList()
            return Futures.immediateFuture(out)
        }
    }

    override fun onCreate() {
        super.onCreate()
        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                    .build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .build()

        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (!isPlaying) savePos(player)
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) AbLoop.clear()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    player.currentMediaItem?.mediaId?.let {
                        Positions.save(this@PlaybackService, it, 0L, 0L)
                    }
                }
            }
        })

        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        session = MediaSession.Builder(this, player)
            .setCallback(callback)
            .setSessionActivity(open)
            .build()
        handler.post(loop)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0 ||
            p.playbackState == Player.STATE_ENDED
        ) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        session?.run {
            savePos(player)
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}
