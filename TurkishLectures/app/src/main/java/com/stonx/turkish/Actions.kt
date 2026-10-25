package com.stonx.turkish

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.widget.Toast

object Actions {
    fun open(ctx: Context, e: Entry) {
        val i = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(e.uri, e.mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            ctx.startActivity(i)
        } catch (ex: ActivityNotFoundException) {
            Toast.makeText(ctx, "مفيش تطبيق يفتح الملف ده", Toast.LENGTH_SHORT).show()
        }
    }

    fun share(ctx: Context, e: Entry) {
        val i = Intent(Intent.ACTION_SEND).apply {
            type = e.mime
            putExtra(Intent.EXTRA_STREAM, e.uri)
            clipData = ClipData.newRawUri("", e.uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            ctx.startActivity(Intent.createChooser(i, "مشاركة"))
        } catch (ex: Exception) {
            Toast.makeText(ctx, "تعذرت المشاركة", Toast.LENGTH_SHORT).show()
        }
    }
}
