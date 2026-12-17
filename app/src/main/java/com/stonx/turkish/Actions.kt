package com.stonx.turkish

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider

object Actions {
    private fun shareUri(ctx: Context, e: Entry): Uri =
        FileProvider.getUriForFile(ctx, ctx.packageName + ".files", e.file)

    fun open(ctx: Context, e: Entry) {
        val uri = shareUri(ctx, e)
        val i = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, e.mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            ctx.startActivity(i)
        } catch (ex: ActivityNotFoundException) {
            Toast.makeText(ctx, "مفيش تطبيق يفتح الملف ده", Toast.LENGTH_SHORT).show()
        }
    }

    fun share(ctx: Context, e: Entry) {
        val uri = shareUri(ctx, e)
        val i = Intent(Intent.ACTION_SEND).apply {
            type = e.mime
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri("", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            ctx.startActivity(Intent.createChooser(i, "مشاركة"))
        } catch (ex: Exception) {
            Toast.makeText(ctx, "تعذرت المشاركة", Toast.LENGTH_SHORT).show()
        }
    }
}
