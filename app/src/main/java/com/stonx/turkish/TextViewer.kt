package com.stonx.turkish

import android.content.Context
import android.net.Uri
import android.util.Xml
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.util.zip.ZipInputStream

class Para(val text: AnnotatedString, val heading: Boolean)

object TextLoader {
    fun load(ctx: Context, e: Entry): List<Para> =
        if (e.isDocx) docx(ctx, e.uri) else plain(ctx, e.uri)

    private fun plain(ctx: Context, uri: Uri): List<Para> {
        val txt = ctx.contentResolver.openInputStream(uri)?.use {
            it.bufferedReader(Charsets.UTF_8).readText()
        } ?: return emptyList()
        return txt.removePrefix("﻿").split('\n')
            .map { Para(AnnotatedString(it.trimEnd('\r')), false) }
    }

    private fun docx(ctx: Context, uri: Uri): List<Para> {
        ctx.contentResolver.openInputStream(uri)?.use { ins ->
            val zip = ZipInputStream(ins.buffered())
            while (true) {
                val en = zip.nextEntry ?: break
                if (en.name == "word/document.xml") return parseDocXml(zip)
            }
        }
        return emptyList()
    }

    private fun parseDocXml(input: InputStream): List<Para> {
        val p = Xml.newPullParser()
        p.setInput(input, "UTF-8")
        val out = mutableListOf<Para>()
        var b: AnnotatedString.Builder? = null
        var heading = false
        var inRun = false
        var inRPr = false
        var inText = false
        var bold = false
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            when (ev) {
                XmlPullParser.START_TAG -> when (p.name) {
                    "w:p" -> {
                        b = AnnotatedString.Builder()
                        heading = false
                    }
                    "w:pStyle" -> {
                        val v = p.getAttributeValue(null, "w:val") ?: ""
                        if (v.startsWith("Heading", true) || v.startsWith("Title", true)) heading = true
                    }
                    "w:r" -> {
                        inRun = true
                        bold = false
                    }
                    "w:rPr" -> inRPr = true
                    "w:b" -> if (inRun && inRPr) {
                        val v = p.getAttributeValue(null, "w:val")
                        bold = v == null || (v != "0" && v != "false")
                    }
                    "w:t" -> inText = true
                    "w:tab" -> if (inRun) b?.append("\t")
                    "w:br", "w:cr" -> if (inRun) b?.append("\n")
                }
                XmlPullParser.TEXT -> if (inText) {
                    val t = p.text ?: ""
                    val bb = b
                    if (bb != null) {
                        if (bold) bb.withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(t) }
                        else bb.append(t)
                    }
                }
                XmlPullParser.END_TAG -> when (p.name) {
                    "w:t" -> inText = false
                    "w:rPr" -> inRPr = false
                    "w:r" -> inRun = false
                    "w:p" -> {
                        b?.let { out.add(Para(it.toAnnotatedString(), heading)) }
                        b = null
                    }
                }
            }
            ev = p.next()
        }
        // شيل الأسطر الفاضية المتكررة
        val cleaned = mutableListOf<Para>()
        for (para in out) {
            val empty = para.text.isBlank()
            if (empty && (cleaned.isEmpty() || cleaned.last().text.isBlank())) continue
            cleaned.add(para)
        }
        return cleaned
    }
}

private const val TEXT_PREFS = "reader"
private const val KEY_SIZE = "font_size"

@Composable
fun TextViewer(e: Entry) {
    val ctx = LocalContext.current
    var paras by remember(e.uri) { mutableStateOf<List<Para>?>(null) }
    var size by remember {
        mutableFloatStateOf(
            ctx.getSharedPreferences(TEXT_PREFS, Context.MODE_PRIVATE).getFloat(KEY_SIZE, 18f)
        )
    }
    LaunchedEffect(e.uri) {
        paras = withContext(Dispatchers.IO) {
            runCatching { TextLoader.load(ctx, e) }.getOrDefault(emptyList())
        }
    }
    fun setSize(s: Float) {
        size = s.coerceIn(12f, 36f)
        ctx.getSharedPreferences(TEXT_PREFS, Context.MODE_PRIVATE)
            .edit().putFloat(KEY_SIZE, size).apply()
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("حجم الخط", color = Muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
            SizeBtn("A−") { setSize(size - 2f) }
            Spacer(Modifier.width(8.dp))
            SizeBtn("A+") { setSize(size + 2f) }
        }
        val list = paras
        when {
            list == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Red)
            }
            list.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("تعذر عرض الملف، جرّب زرار خارجي", color = Muted)
            }
            else -> SelectionContainer {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(list) { para ->
                        val fs = if (para.heading) size + 4f else size
                        Text(
                            para.text,
                            fontSize = fs.sp,
                            lineHeight = (fs * 1.55f).sp,
                            fontWeight = if (para.heading) FontWeight.Bold else FontWeight.Normal,
                            color = if (para.heading) Red else Color.White,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SizeBtn(text: String, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(Track)
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 6.dp)
    ) {
        Text(text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}
