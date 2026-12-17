package com.stonx.turkish

import android.content.Context
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** حالة تنزيل الفيديوهات، مشتركة عبر الشاشات. المفتاح = مسار الملف. */
object DownloadState {
    // 0f..1f أثناء التنزيل؛ غياب المفتاح = مش بيتنزّل
    val progress = mutableStateMapOf<String, Float>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun isDownloading(e: Entry): Boolean = progress.containsKey(e.file.path)

    /** يبدأ تنزيل فيديو لو مش شغال. onDone(success) بيتنده بعد الانتهاء. */
    fun enqueue(ctx: Context, e: Entry, onDone: (Boolean) -> Unit = {}) {
        val key = e.file.path
        if (progress.containsKey(key)) return
        progress[key] = 0f
        val app = ctx.applicationContext
        scope.launch {
            val ok = Downloader.download(app, e) { done, total ->
                progress[key] = if (total > 0) (done.toFloat() / total) else 0f
            }
            progress.remove(key)
            onDone(ok)
        }
    }
}
