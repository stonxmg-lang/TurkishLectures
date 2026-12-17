package com.stonx.turkish

import android.content.Context
import android.net.Uri
import android.webkit.MimeTypeMap
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipInputStream

/**
 * كل المحتوى بيتخزّن جوه التطبيق في مجلد واحد ثابت (contentDir).
 * الصوت والـPDF بيتبعتوا جوه التطبيق (assets/content/L##.zip) وبيتفكّوا أول تشغيل.
 * الفيديوهات بتتنزّل أول مرة من الإنترنت وبتتحط في نفس المجلد.
 */
object Content {
    /** رابط تنزيل الفيديوهات (إصدار عام). الاسم بيتاخد من حقل asset في manifest. */
    const val VIDEO_BASE_URL =
        "https://github.com/stonxmg-lang/turkish-lectures-content/releases/download/v1/"

    private const val PREFS = "content"
    private const val KEY_READY = "base_ready_v1"

    fun contentDir(ctx: Context): File =
        File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "content").apply { mkdirs() }

    fun isBaseReady(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_READY, false)

    private fun markBaseReady(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_READY, true).apply()
    }

    /** يفكّ كل ملفات zip المدمجة من مجلد الـassets لمجلد المحتوى. onProgress(done, total). */
    fun extractBase(ctx: Context, onProgress: (Int, Int) -> Unit = { _, _ -> }) {
        val dir = contentDir(ctx)
        val names = ctx.assets.list("content")?.filter { it.endsWith(".zip") }?.sorted() ?: emptyList()
        names.forEachIndexed { i, name ->
            ctx.assets.open("content/$name").use { ins ->
                ZipInputStream(ins.buffered()).use { zip ->
                    while (true) {
                        val en = zip.nextEntry ?: break
                        if (en.isDirectory) continue
                        val out = File(dir, en.name)
                        out.parentFile?.mkdirs()
                        out.outputStream().use { zip.copyTo(it) }
                    }
                }
            }
            onProgress(i + 1, names.size)
        }
        markBaseReady(ctx)
    }

    private fun kindOf(name: String): Kind {
        val ext = name.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "mp4", "mpg", "mpeg", "mkv", "mov" -> Kind.VIDEO
            "mp3", "m4a", "wav", "aac", "ogg", "opus", "flac", "amr" -> Kind.AUDIO
            "pdf" -> Kind.PDF
            "jpg", "jpeg", "png", "webp" -> Kind.IMAGE
            "doc", "docx" -> Kind.DOC
            "txt", "md", "srt", "vtt" -> Kind.TEXT
            else -> Kind.OTHER
        }
    }

    private fun mimeOf(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "doc" -> "application/msword"
            "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            "mpg", "mpeg" -> "video/mpeg"
            "txt", "md", "srt", "vtt" -> "text/plain"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream" // generic
        }
    }

    private val stemNames = mapOf(
        "video" to "فيديو", "notes" to "ملاحظات", "image" to "صورة", "audio" to "تسجيل صوتي"
    )

    private fun leadingNum(name: String): Int? =
        Regex("^(\\d+)").find(name)?.value?.toIntOrNull()

    private fun pretty(fileName: String): String {
        val dot = fileName.lastIndexOf('.')
        val stem = if (dot > 0) fileName.substring(0, dot) else fileName
        return stemNames[stem] ?: stem.replace(Regex("^\\d+_"), "").replace('_', ' ')
    }

    // ---- نموذج داخلي مبني من الـmanifest ----
    private class RawItem(val path: String, val kind: Kind, val size: Long, val asset: String?)

    private fun readManifest(ctx: Context): List<RawItem> {
        val txt = ctx.assets.open("manifest.json").bufferedReader().use { it.readText() }
        val arr = JSONObject(txt).getJSONArray("items")
        val out = ArrayList<RawItem>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out.add(
                RawItem(
                    o.getString("path"),
                    runCatching { Kind.valueOf(o.getString("kind")) }.getOrDefault(Kind.OTHER),
                    o.optLong("size", 0L),
                    o.optString("asset", "").ifBlank { null }
                )
            )
        }
        return out
    }

    /** قائمة المحاضرات مع عدّ ملفات التحضير والجمل. */
    fun lectures(ctx: Context): List<Lecture> {
        val byLec = sortedMapOf<Int, IntArray>() // num -> [prep, sent]
        val re = Regex("""^Lecture_(\d+)/([^/]+)/""")
        for (it in readManifest(ctx)) {
            val m = re.find(it.path) ?: continue
            val num = m.groupValues[1].toIntOrNull() ?: continue
            val sub = m.groupValues[2]
            val c = byLec.getOrPut(num) { intArrayOf(0, 0) }
            if (sub.startsWith("الملفات_التحضيرية")) c[0]++ else c[1]++
        }
        return byLec.map { (n, c) -> Lecture(n, c[0], c[1]) }
    }

    /** أقسام محاضرة واحدة (التحضير / الجمل) مع كل الإدخالات. */
    fun lecture(ctx: Context, number: Int): List<Section> {
        val dir = contentDir(ctx)
        val prefix = String.format(java.util.Locale.US, "Lecture_%02d/", number)
        val items = readManifest(ctx).filter { it.path.startsWith(prefix) }
        // تجميع حسب المجلد الفرعي المباشر
        data class SecAcc(val order: Int, val title: String, val raws: MutableList<RawItem> = mutableListOf())
        val secs = LinkedHashMap<String, SecAcc>()
        for (it in items) {
            val rest = it.path.removePrefix(prefix)
            val sub = rest.substringBefore('/')
            val acc = secs.getOrPut(sub) {
                when {
                    sub.startsWith("الملفات_التحضيرية") -> SecAcc(0, "التحضير")
                    sub.startsWith("جمل") -> SecAcc(1, "الجمل")
                    else -> SecAcc(2, sub.replace('_', ' '))
                }
            }
            acc.raws.add(it)
        }
        return secs.values.sortedBy { it.order }.map { acc ->
            val sorted = acc.raws.sortedWith(
                compareBy({ leadingNum(it.path.substringAfterLast('/')) ?: 9999 }, { it.path })
            )
            // بادئة للمجلدات الأعمق جوه القسم
            val entries = sorted.map { r ->
                val tail = r.path.removePrefix(prefix).substringAfter('/') // داخل القسم
                val parts = tail.split('/')
                val deep = if (parts.size > 1) parts.dropLast(1).joinToString(" • ") { it.replace('_', ' ') } + " • " else ""
                val file = File(dir, r.path)
                val title = deep + pretty(parts.last())
                Entry(
                    title = title,
                    kind = r.kind,
                    file = file,
                    mime = mimeOf(r.path),
                    size = r.size,
                    asset = r.asset,
                    available = file.exists() && (r.size <= 0 || file.length() == r.size)
                )
            }
            Section(acc.title, entries)
        }
    }

    /** كل الفيديوهات الناقصة (مش متنزّلة) في كل المحاضرات. */
    fun missingVideos(ctx: Context): List<Entry> {
        val dir = contentDir(ctx)
        return readManifest(ctx).filter { it.kind == Kind.VIDEO }.mapNotNull { r ->
            val file = File(dir, r.path)
            val ok = file.exists() && (r.size <= 0 || file.length() == r.size)
            if (ok) null
            else Entry(pretty(r.path.substringAfterLast('/')), Kind.VIDEO, file,
                mimeOf(r.path), r.size, r.asset, false)
        }
    }
}

data class Lecture(val number: Int, val prepCount: Int, val sentencesCount: Int)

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
    val file: File,
    val mime: String,
    val size: Long,
    val asset: String? = null,
    val available: Boolean = true
) {
    val uri: Uri get() = Uri.fromFile(file)
    val downloadUrl: String? get() = asset?.let { Content.VIDEO_BASE_URL + it }
}

val Entry.isDocx: Boolean get() = mime.contains("wordprocessingml")
val Entry.opensInApp: Boolean get() = kind != Kind.OTHER && (kind != Kind.DOC || isDocx)

data class Section(val title: String, val entries: List<Entry>)
