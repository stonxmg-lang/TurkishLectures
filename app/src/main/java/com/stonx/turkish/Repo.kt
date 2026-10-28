package com.stonx.turkish

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.documentfile.provider.DocumentFile

data class Lecture(
    val number: Int,
    val prepCount: Int,
    val sentencesCount: Int,
    val uri: Uri
)

enum class Kind(val icon: String, val label: String) {
    VIDEO("🎬", "فيديو"),
    AUDIO("🎧", "صوت"),
    PDF("📄", "PDF"),
    IMAGE("🖼️", "صورة"),
    DOC("📝", "مستند"),
    TEXT("📃", "نص"),
    OTHER("📁", "ملف")
}

data class Entry(
    val title: String,
    val kind: Kind,
    val uri: Uri,
    val mime: String,
    val size: Long
)

/** ملفات Word الحديثة (docx) والملفات النصية بتتفتح جوه التطبيق عشان تقدر تسمع وتقرا مع بعض. */
val Entry.isDocx: Boolean get() = mime.contains("wordprocessingml")
val Entry.opensInApp: Boolean get() = kind != Kind.OTHER && (kind != Kind.DOC || isDocx)

data class Section(val title: String, val entries: List<Entry>)

private class Raw(
    val num: Int?,
    val title: String,
    val kind: Kind,
    val uri: Uri,
    val mime: String,
    val size: Long
)

object Repo {
    private const val PREFS = "prefs"
    private const val KEY_ROOT = "root_uri"

    private val stemNames = mapOf(
        "video" to "فيديو",
        "notes" to "ملاحظات",
        "image" to "صورة",
        "audio" to "تسجيل صوتي"
    )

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

    private fun leadingNum(name: String?): Int? =
        Regex("^(\\d+)").find(name ?: "")?.value?.toIntOrNull()

    private fun kindOf(ext: String): Kind = when (ext) {
        "mp4", "mpg", "mpeg", "mkv", "mov" -> Kind.VIDEO
        "mp3", "m4a", "wav", "aac", "ogg", "opus", "flac", "amr" -> Kind.AUDIO
        "pdf" -> Kind.PDF
        "jpg", "jpeg", "png", "webp" -> Kind.IMAGE
        "doc", "docx" -> Kind.DOC
        "txt", "md", "srt", "vtt" -> Kind.TEXT
        else -> Kind.OTHER
    }

    private fun mimeOf(ext: String): String = when (ext) {
        "doc" -> "application/msword"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "mpg", "mpeg" -> "video/mpeg"
        "txt", "md", "srt", "vtt" -> "text/plain"
        else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
    }

    private fun collect(dir: DocumentFile, prefix: String, out: MutableList<Raw>) {
        val kids = dir.listFiles().sortedWith(
            compareBy<DocumentFile>({ leadingNum(it.name) ?: 9999 }, { it.name ?: "" })
        )
        for (f in kids) {
            if (!f.isFile) continue
            val name = f.name ?: continue
            val dot = name.lastIndexOf('.')
            val stem = if (dot > 0) name.substring(0, dot) else name
            val ext = if (dot > 0) name.substring(dot + 1).lowercase() else ""
            val pretty = stemNames[stem]
                ?: stem.replace(Regex("^\\d+_"), "").replace('_', ' ')
            out.add(
                Raw(leadingNum(name), prefix + pretty, kindOf(ext), f.uri, mimeOf(ext), f.length())
            )
        }
        for (f in kids) {
            if (f.isDirectory) {
                collect(f, prefix + (f.name ?: "").replace('_', ' ') + " • ", out)
            }
        }
    }

    fun loadLecture(ctx: Context, lectureUri: Uri): List<Section> {
        val dir = DocumentFile.fromTreeUri(ctx, lectureUri) ?: return emptyList()
        val result = mutableListOf<Pair<Int, Section>>()
        for (sub in dir.listFiles()) {
            if (!sub.isDirectory) continue
            val n = sub.name ?: continue
            val (order, title) = when {
                n.startsWith("الملفات_التحضيرية") -> 0 to "التحضير"
                n.startsWith("جمل") -> 1 to "الجمل"
                else -> 2 to n.replace('_', ' ')
            }
            val raws = mutableListOf<Raw>()
            collect(sub, "", raws)
            val dup = raws.groupingBy { it.title + "|" + it.kind }.eachCount()
            val entries = raws.map { r ->
                val isDup = (dup[r.title + "|" + r.kind] ?: 0) > 1
                val t = if (isDup && r.num != null) "${r.title} ${r.num}" else r.title
                Entry(t, r.kind, r.uri, r.mime, r.size)
            }
            if (entries.isNotEmpty()) result.add(order to Section(title, entries))
        }
        return result.sortedBy { it.first }.map { it.second }
    }
}
