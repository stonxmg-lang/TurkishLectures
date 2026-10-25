package com.stonx.turkish

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile

data class Lecture(
    val number: Int,
    val prepCount: Int,
    val sentencesCount: Int,
    val uri: Uri
)

object Repo {
    private const val PREFS = "prefs"
    private const val KEY_ROOT = "root_uri"

    fun savedRoot(ctx: Context): Uri? =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_ROOT, null)?.let { Uri.parse(it) }

    fun saveRoot(ctx: Context, uri: Uri) {
        runCatching {
            ctx.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_ROOT, uri.toString()).apply()
    }

    private fun countFiles(dir: DocumentFile): Int {
        var n = 0
        for (f in dir.listFiles()) {
            n += if (f.isDirectory) countFiles(f) else 1
        }
        return n
    }

    fun scan(ctx: Context, root: Uri): List<Lecture> {
        val dir = DocumentFile.fromTreeUri(ctx, root) ?: return emptyList()
        val re = Regex("""Lecture_(\d+)""", RegexOption.IGNORE_CASE)
        val out = mutableListOf<Lecture>()
        for (d in dir.listFiles()) {
            if (!d.isDirectory) continue
            val name = d.name ?: continue
            val num = re.find(name)?.groupValues?.get(1)?.toIntOrNull() ?: continue
            var prep = 0
            var sent = 0
            for (sub in d.listFiles()) {
                if (!sub.isDirectory) continue
                val c = countFiles(sub)
                if ((sub.name ?: "").startsWith("الملفات_التحضيرية")) prep += c else sent += c
            }
            out.add(Lecture(num, prep, sent, d.uri))
        }
        return out.sortedBy { it.number }
    }
}
