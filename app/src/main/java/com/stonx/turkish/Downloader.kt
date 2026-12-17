package com.stonx.turkish

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

object Downloader {
    /** نزّل فيديو واحد لمكانه الصحيح. onProgress(bytesDone, bytesTotal). بيرجع true لو نجح. */
    suspend fun download(
        ctx: Context,
        e: Entry,
        onProgress: (Long, Long) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        val url = e.downloadUrl ?: return@withContext false
        val target = e.file
        target.parentFile?.mkdirs()
        val part = File(target.parentFile, target.name + ".part")
        var conn: HttpURLConnection? = null
        try {
            var link = url
            var redirects = 0
            while (true) {
                conn = (URL(link).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 30_000
                    readTimeout = 30_000
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", "TurkishLectures")
                }
                val code = conn!!.responseCode
                if (code in 300..399 && redirects < 5) {
                    link = conn!!.getHeaderField("Location") ?: return@withContext false
                    conn!!.disconnect(); redirects++; continue
                }
                if (code != 200) return@withContext false
                break
            }
            val total = if (e.size > 0) e.size else conn!!.contentLengthLong
            conn!!.inputStream.use { ins ->
                part.outputStream().use { out ->
                    val buf = ByteArray(1 shl 16)
                    var done = 0L
                    while (true) {
                        val n = ins.read(buf); if (n < 0) break
                        out.write(buf, 0, n); done += n
                        onProgress(done, total)
                    }
                }
            }
            if (e.size > 0 && part.length() != e.size) { part.delete(); return@withContext false }
            if (target.exists()) target.delete()
            part.renameTo(target)
        } catch (ex: Exception) {
            part.delete(); return@withContext false
        } finally {
            conn?.disconnect()
        }
        true
    }
}
