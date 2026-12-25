package com.stonx.turkish

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

private const val LATEST = "https://api.github.com/repos/stonxmg-lang/TurkishLectures/releases/latest"
private const val CHECK_EVERY_MS = 2 * 60 * 1000L

/** إصدار منشور. الـtag شكله "v0.6" ونفس versionName بتاع التطبيق. */
internal data class Release(val version: String, val notes: String, val apkUrl: String, val size: Long, val sha256: String?)

internal fun releaseOf(json: JSONObject): Release? = runCatching {
    val assets = json.getJSONArray("assets")
    val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
        .first { it.getString("name").endsWith(".apk") }
    Release(
        json.getString("tag_name").removePrefix("v"), json.optString("body"), apk.getString("browser_download_url"),
        apk.optLong("size"), apk.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")
    )
}.getOrNull()

/** 0.10 أحدث من 0.9: المقارنة رقم برقم. أي اسم مش أرقام مش بيتحسب. */
internal fun isNewer(version: String, than: String): Boolean {
    val a = version.split('.').map { it.toIntOrNull() ?: return false }
    val b = than.split('.').map { it.toIntOrNull() ?: return false }
    for (i in 0 until maxOf(a.size, b.size)) {
        val d = (a.getOrNull(i) ?: 0) - (b.getOrNull(i) ?: 0)
        if (d != 0) return d > 0
    }
    return false
}

/** الجديد: السطور اللي قبل أول سطر فاضي. */
internal fun whatsNew(notes: String) = notes.lineSequence().takeWhile { it.isNotBlank() }.take(8).joinToString("\n")

private fun fetchLatest(): Release? = runCatching {
    val conn = URL(LATEST).openConnection() as HttpURLConnection
    conn.setRequestProperty("Accept", "application/vnd.github+json")
    conn.connectTimeout = 8000
    conn.readTimeout = 8000
    val text = conn.inputStream.bufferedReader().use { it.readText() }
    releaseOf(JSONObject(text))
}.getOrNull()

private fun updateFile(ctx: Context) = File(ctx.cacheDir, "updates/update.apk")

/** بيسيب [dest] بس لو الملف وصل كامل ومطابق للمنشور. */
private fun download(r: Release, dest: File, onProgress: (Float) -> Unit) {
    val conn = URL(r.apkUrl).openConnection() as HttpURLConnection
    conn.connectTimeout = 20_000
    conn.readTimeout = 30_000
    val sum = MessageDigest.getInstance("SHA-256")
    conn.instanceFollowRedirects = true
    val total = conn.contentLengthLong
    dest.parentFile?.mkdirs()
    val part = File(dest.path + ".part")
    conn.inputStream.use { input ->
        part.outputStream().use { out ->
            val buf = ByteArray(64 * 1024)
            var done = 0L
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                sum.update(buf, 0, n)
                done += n
                if (total > 0) onProgress(done.toFloat() / total)
            }
        }
    }
    val whole = (r.size <= 0 || part.length() == r.size) && (r.sha256 == null || r.sha256 == sum.digest().joinToString("") { "%02x".format(it) })
    if (!whole || !part.renameTo(dest)) { part.delete(); throw IOException("the update did not arrive whole") }
}

/** التثبيت بمثبّت أندرويد نفسه، من غير أي تطبيق تاني. */
private fun installApk(ctx: Context, apk: File) {
    val installer = ctx.packageManager.packageInstaller
    val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
        setAppPackageName(ctx.packageName)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // من غير سؤال لو التطبيق حدّث نفسه قبل كده؛ غير كده أندرويد بيطلب تأكيد واحد
            setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
    }
    val id = installer.createSession(params)
    installer.openSession(id).use { session ->
        session.openWrite("update.apk", 0, apk.length()).use { out ->
            apk.inputStream().use { it.copyTo(out) }
            session.fsync(out)
        }
        val callback = PendingIntent.getBroadcast(
            ctx, id,
            Intent(ctx, InstallResultReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
        session.commit(callback.intentSender)
    }
}

// ---------- notifications ----------

private object UpdateNotice {
    private const val CHANNEL = "updates"
    private const val ID = 7001

    private fun channel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "تحديثات التطبيق", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun openApp(ctx: Context) = PendingIntent.getActivity(
        ctx, 0,
        Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE,
    )

    fun show(ctx: Context, title: String, text: String, progress: Float? = null, ongoing: Boolean = false) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return
        channel(ctx)
        val b = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(ongoing)
            .setOnlyAlertOnce(true)
            .setAutoCancel(!ongoing)
            .setContentIntent(openApp(ctx))
        if (progress != null) b.setProgress(100, (progress * 100).toInt(), progress < 0f)
        if (!ongoing) b.setSmallIcon(android.R.drawable.stat_sys_download_done)
        runCatching { NotificationManagerCompat.from(ctx).notify(ID, b.build()) }
    }

    fun cancel(ctx: Context) = NotificationManagerCompat.from(ctx).cancel(ID)
}

/** نتيجة التثبيت: تأكيد أندرويد لو مطلوب، أو الخطأ. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                confirm?.let { ctx.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            PackageInstaller.STATUS_SUCCESS -> Unit // التطبيق بيتقفل، وUpdatedReceiver بيبلّغ
            else -> {
                val why = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: ""
                UpdateNotice.show(ctx, "التحديث ما كملش", "افتح التطبيق وجرّب تاني. $why")
                Toast.makeText(ctx, "التحديث ما اتثبتش", Toast.LENGTH_LONG).show()
            }
        }
    }
}

/** بيشتغل بعد تثبيت النسخة الجديدة على طول. */
class UpdatedReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        updateFile(ctx).delete() // أكتر من 100 ميجا
        UpdateNotice.show(ctx, "التطبيق اتحدّث", "إنت دلوقتي على ${BuildConfig.VERSION_NAME}. اضغط للفتح")
    }
}

// ---------- in-app flow ----------

private enum class Stage { Offer, NeedsPermission, Downloading, Installing, Failed }

/**
 * بيسأل GitHub كل ما التطبيق يتفتح (مرة كل دقيقتين بالكتير).
 * لو فيه نسخة أحدث بيعرضها، ومفيش حاجة بتتنزّل من غير "تحديث".
 */
@Composable
fun UpdateCheck() {
    val ctx = LocalContext.current
    val app = ctx.applicationContext
    val scope = rememberCoroutineScope()
    var release by remember { mutableStateOf<Release?>(null) }
    var stage by remember { mutableStateOf<Stage?>(null) }
    var progress by remember { mutableFloatStateOf(0f) }
    var lastCheck by remember { mutableLongStateOf(0L) }
    var skipped by remember { mutableStateOf("") } // النسخة اللي اتقال عليها "بعدين"
    val apk = remember { updateFile(ctx) }

    fun startDownload() {
        val r = release ?: return
        stage = Stage.Downloading
        progress = 0f
        scope.launch {
            UpdateNotice.show(app, "بيتحدّث…", "تنزيل ${r.version}…", progress = 0f, ongoing = true)
            var lastPct = -1
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    download(r, apk) { p ->
                        progress = p
                        val pct = (p * 100).toInt()
                        if (pct != lastPct) {
                            lastPct = pct
                            UpdateNotice.show(app, "بيتحدّث…", "تنزيل ${r.version}… $pct%", p, ongoing = true)
                        }
                    }
                }.isSuccess
            }
            if (!ok) {
                stage = Stage.Failed
                UpdateNotice.show(app, "التحديث ما كملش", "التحديث ما نزلش. اتأكد من النت.")
                return@launch
            }
            stage = Stage.Installing
            UpdateNotice.show(app, "بيتحدّث…", "تثبيت ${r.version}… التطبيق هيتقفل", -1f, ongoing = true)
            val installed = withContext(Dispatchers.IO) { runCatching { installApk(app, apk) }.isSuccess }
            if (!installed) {
                stage = Stage.Failed
                UpdateNotice.show(app, "التحديث ما كملش", "التحديث ما اتثبتش.")
            }
        }
    }

    fun proceed() {
        if (!ctx.packageManager.canRequestPackageInstalls()) stage = Stage.NeedsPermission else startDownload()
    }

    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        proceed() // التحديث بيكمل في الحالتين
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        // راجع من إعداد "تثبيت التطبيقات": كمّل لوحدك
        if (stage == Stage.NeedsPermission && ctx.packageManager.canRequestPackageInstalls()) {
            startDownload()
            return@LifecycleEventEffect
        }
        if (stage != null) return@LifecycleEventEffect
        val now = System.currentTimeMillis()
        if (now - lastCheck < CHECK_EVERY_MS) return@LifecycleEventEffect
        lastCheck = now
        scope.launch {
            val latest = withContext(Dispatchers.IO) { fetchLatest() } ?: return@launch
            if (!isNewer(latest.version, BuildConfig.VERSION_NAME) || latest.version == skipped) return@launch
            release = latest
            stage = Stage.Offer
        }
    }

    val r = release ?: return
    val s = stage ?: return
    val busy = s == Stage.Downloading || s == Stage.Installing

    AlertDialog(
        onDismissRequest = { if (!busy) stage = null },
        title = {
            Text(
                when (s) {
                    Stage.Offer -> "فيه تحديث جديد"
                    Stage.NeedsPermission -> "خطوة واحدة قبل التحديث"
                    Stage.Downloading -> "بينزّل…"
                    Stage.Installing -> "بيتثبّت…"
                    Stage.Failed -> "التحديث ما كملش"
                }
            )
        },
        text = {
            Column {
                when (s) {
                    Stage.Offer -> {
                        Text("إنت على ${BuildConfig.VERSION_NAME}، والجديد ${r.version} (${sizeText(r.size)}).")
                        if (r.notes.isNotBlank()) {
                            Text(whatsNew(r.notes), modifier = Modifier.padding(top = 8.dp))
                        }
                        Text("تحدّث دلوقتي؟", modifier = Modifier.padding(top = 8.dp))
                    }
                    Stage.NeedsPermission -> Text(
                        "أندرويد عايزك تسمح للتطبيق يثبّت تحديثاته. فعّل \"السماح من هذا المصدر\" وارجع، والتحديث هيكمل لوحده."
                    )
                    Stage.Downloading -> {
                        Text("${(progress * 100).toInt()}%")
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                        )
                    }
                    Stage.Installing -> {
                        Text("لو أندرويد طلب تأكيد اضغط \"تحديث\". التطبيق هيتقفل، افتحه تاني وهتلاقي النسخة الجديدة.")
                        LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 12.dp))
                    }
                    Stage.Failed -> Text("حصل خطأ في التحديث. اتأكد من النت وجرّب تاني.")
                }
            }
        },
        confirmButton = {
            when (s) {
                Stage.Offer, Stage.Failed -> TextButton(onClick = {
                    UpdateNotice.cancel(app)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) !=
                        PackageManager.PERMISSION_GRANTED
                    ) {
                        askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        proceed()
                    }
                }) { Text(if (s == Stage.Failed) "جرّب تاني" else "تحديث") }
                Stage.NeedsPermission -> TextButton(onClick = {
                    ctx.startActivity(
                        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                    )
                }) { Text("افتح الإعداد") }
                else -> Unit
            }
        },
        dismissButton = {
            if (!busy) {
                TextButton(onClick = {
                    skipped = r.version
                    stage = null
                }) { Text("بعدين") }
            }
        },
    )
}
