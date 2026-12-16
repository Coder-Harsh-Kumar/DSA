package com.spacebachao.app.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.spacebachao.app.ui.theme.LocalPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The privacy policy, read from the copy inside the app (the same text as the public page). */
private fun readPolicy(context: Context): String? =
    runCatching { context.assets.open("policy/PRIVACY.md").bufferedReader().use { it.readText() } }.getOrNull()

/** One block of the policy. */
private sealed interface Block {
    data class Heading(val text: String, val big: Boolean) : Block
    data class Paragraph(val text: String) : Block
    data class Bullet(val text: String) : Block
    data class Row(val left: String, val right: String) : Block
}

/** Small Markdown reader: headings, paragraphs, bullet lists, two-column tables, **bold** and _italic_. */
private fun parse(md: String): List<Block> {
    val out = ArrayList<Block>()
    val para = StringBuilder()
    fun flush() {
        if (para.isNotBlank()) out += Block.Paragraph(para.toString().trim())
        para.clear()
    }
    var tableHeader = true
    for (raw in md.lines()) {
        val line = raw.trimEnd()
        when {
            line.isBlank() -> {
                flush()
                tableHeader = true
            }
            line.startsWith("# ") -> {
                flush()
                out += Block.Heading(line.removePrefix("# ").trim(), big = true)
            }
            line.startsWith("## ") -> {
                flush()
                out += Block.Heading(line.removePrefix("## ").trim(), big = false)
            }
            line.startsWith("- ") || line.startsWith("* ") -> {
                flush()
                out += Block.Bullet(line.substring(2).trim())
            }
            line.startsWith("|") -> {
                flush()
                val cells = line.trim('|').split("|").map { it.trim() }
                if (cells.all { c -> c.isNotEmpty() && c.all { it == '-' || it == ':' } }) continue
                if (tableHeader) {
                    tableHeader = false // the header row ("Access | Why") is left out
                    continue
                }
                out += Block.Row(cells.getOrElse(0) { "" }, cells.getOrElse(1) { "" })
            }
            else -> {
                if (para.isNotEmpty()) para.append(' ')
                para.append(line.trim())
            }
        }
    }
    flush()
    return out
}

/** **bold** and _italic_ → styled text. */
private fun styled(text: String): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < text.length) {
        when {
            text.startsWith("**", i) -> {
                val end = text.indexOf("**", i + 2)
                if (end < 0) {
                    append(text.substring(i))
                    i = text.length
                } else {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(text.substring(i + 2, end)) }
                    i = end + 2
                }
            }
            text[i] == '_' && (i == 0 || text[i - 1] == ' ') -> {
                val end = text.indexOf('_', i + 1)
                if (end < 0) {
                    append(text[i])
                    i++
                } else {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(text.substring(i + 1, end)) }
                    i = end + 1
                }
            }
            else -> {
                append(text[i])
                i++
            }
        }
    }
}

/** Full-screen privacy policy inside the app. */
@Composable
fun PrivacyPolicyDialog(onDismiss: () -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    var blocks by remember { mutableStateOf<List<Block>?>(null) }
    LaunchedEffect(Unit) {
        blocks = withContext(Dispatchers.IO) { readPolicy(context)?.let { parse(it) } ?: emptyList() }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .fillMaxSize()
                .background(p.background)
                .systemBarsPadding()
                .padding(horizontal = 16.dp),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppLogo(34.dp)
                Spacer(Modifier.width(10.dp))
                Text(
                    "Privacy policy",
                    style = MaterialTheme.typography.headlineMedium,
                    color = p.label,
                    modifier = Modifier.weight(1f),
                )
                GlassIconButton(Icons.Filled.Close, "Close", onDismiss)
            }
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 24.dp),
            ) {
                val list = blocks
                when {
                    list == null -> Unit
                    list.isEmpty() -> Text(
                        "The privacy policy couldn't be opened.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = p.secondary,
                    )
                    else -> list.forEach { b ->
                        when (b) {
                            is Block.Heading -> if (!b.big) {
                                Text(
                                    b.text,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = p.label,
                                    modifier = Modifier.padding(top = 18.dp, bottom = 6.dp),
                                )
                            }
                            is Block.Paragraph -> Text(
                                styled(b.text),
                                style = MaterialTheme.typography.bodyMedium,
                                color = p.secondary,
                                modifier = Modifier.padding(vertical = 4.dp),
                            )
                            is Block.Bullet -> Row(Modifier.padding(vertical = 3.dp)) {
                                Text("•", style = MaterialTheme.typography.bodyMedium, color = p.accent)
                                Spacer(Modifier.width(8.dp))
                                Text(styled(b.text), style = MaterialTheme.typography.bodyMedium, color = p.secondary)
                            }
                            is Block.Row -> Column(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(p.card)
                                    .border(1.dp, p.border, RoundedCornerShape(12.dp))
                                    .padding(12.dp),
                            ) {
                                Text(styled(b.left), style = MaterialTheme.typography.titleSmall, color = p.label)
                                Spacer(Modifier.height(4.dp))
                                Text(styled(b.right), style = MaterialTheme.typography.bodySmall, color = p.secondary)
                            }
                        }
                    }
                }
            }
        }
    }
}
