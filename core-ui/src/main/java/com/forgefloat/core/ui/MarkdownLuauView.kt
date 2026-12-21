package com.forgefloat.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

private sealed class MdBlock {
    data class Prose(val text: String) : MdBlock()
    data class Code(val lang: String, val code: String, val streamingOpen: Boolean) : MdBlock()
}

private fun parseMarkdownBlocks(raw: String): List<MdBlock> {
    val lines = raw.replace("\r\n", "\n").split("\n")
    val out = mutableListOf<MdBlock>()
    val buf = StringBuilder()
    var inCode = false
    var lang = ""

    fun flushProse() {
        val s = buf.toString().trim('\n')
        if (s.isNotBlank()) out.add(MdBlock.Prose(s))
        buf.clear()
    }

    for (line in lines) {
        val trimmed = line.trimStart()
        if (trimmed.startsWith("```")) {
            if (!inCode) {
                flushProse()
                lang = trimmed.removePrefix("```").trim().ifBlank { "luau" }
                inCode = true
            } else {
                out.add(MdBlock.Code(lang, buf.toString().trimEnd('\n'), streamingOpen = false))
                buf.clear()
                inCode = false
                lang = ""
            }
        } else {
            if (buf.isNotEmpty()) buf.append('\n')
            buf.append(line)
        }
    }
    if (inCode) {
        out.add(MdBlock.Code(lang, buf.toString(), streamingOpen = true))
    } else {
        flushProse()
    }
    return out
}

@Composable
fun MarkdownLuauMessage(
    markdown: String,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val blocks = remember(markdown) { parseMarkdownBlocks(markdown) }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp)) {
        blocks.forEach { block ->
            when (block) {
                is MdBlock.Prose -> {
                    val styled = remember(block.text) { formatInlineMarkdown(block.text) }
                    Text(
                        text = styled,
                        color = ForgeColors.TextPrimary,
                        fontSize = if (compact) 12.sp else 13.sp,
                        lineHeight = if (compact) 17.sp else 19.sp
                    )
                }
                is MdBlock.Code -> LuauCodeCard(
                    lang = block.lang,
                    code = block.code,
                    streamingOpen = block.streamingOpen
                )
            }
        }
    }
}

@Composable
fun LuauCodeCard(lang: String, code: String, streamingOpen: Boolean = false) {
    val (copy, _) = rememberClipboardActions()
    var copied by remember { mutableStateOf(false) }
    val lineCount = remember(code) { code.count { it == '\n' } + 1 }
    val highlighted = remember(code, lang) { highlightCode(code, lang) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1_400)
            copied = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF090D14))
            .border(
                1.dp,
                if (streamingOpen) ForgeColors.AccentCyan.copy(alpha = 0.6f) else ForgeColors.Border,
                RoundedCornerShape(12.dp)
            )
    ) {
        // IDE Header Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(ForgeColors.SurfaceRaised)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.Code, null, tint = ForgeColors.AccentCyan, modifier = Modifier.size(13.dp))
            Spacer(Modifier.width(5.dp))
            Text(
                text = "${lang.uppercase()} · $lineCount ln" + if (streamingOpen) " · streaming" else "",
                color = ForgeColors.TextMuted,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.weight(1f))
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (copied) ForgeColors.LiveGreen.copy(alpha = 0.16f) else ForgeColors.SurfaceAlt)
                    .clickable {
                        copy(code)
                        copied = true
                    }
                    .padding(horizontal = 7.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                    "Copy code",
                    tint = if (copied) ForgeColors.LiveGreen else ForgeColors.TextSecondary,
                    modifier = Modifier.size(11.dp)
                )
                Text(
                    if (copied) "Copied" else "Copy",
                    color = if (copied) ForgeColors.LiveGreen else ForgeColors.TextSecondary,
                    fontSize = 10.sp
                )
            }
        }
        // Horizontally scrollable highlighted code body
        Text(
            text = highlighted,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            lineHeight = 16.sp,
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(10.dp)
        )
    }
}

private fun formatInlineMarkdown(raw: String): AnnotatedString = buildAnnotatedString {
    val lines = raw.split('\n')
    lines.forEachIndexed { lineIdx, line ->
        var text = line
        when {
            text.startsWith("### ") -> {
                pushStyle(SpanStyle(color = ForgeColors.AccentCyan, fontWeight = FontWeight.Bold))
                append(text.removePrefix("### "))
                pop()
            }
            text.startsWith("## ") -> {
                pushStyle(SpanStyle(color = ForgeColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.5.sp))
                append(text.removePrefix("## "))
                pop()
            }
            text.startsWith("# ") -> {
                pushStyle(SpanStyle(color = ForgeColors.TextPrimary, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp))
                append(text.removePrefix("# "))
                pop()
            }
            else -> {
                if (text.startsWith("- ") || text.startsWith("* ")) {
                    pushStyle(SpanStyle(color = ForgeColors.AccentCyan, fontWeight = FontWeight.Bold))
                    append("• ")
                    pop()
                    text = text.drop(2)
                }
                appendInlineSpans(text)
            }
        }
        if (lineIdx < lines.lastIndex) append('\n')
    }
}

private fun AnnotatedString.Builder.appendInlineSpans(text: String) {
    val pattern = Regex("(`[^`]+`|\\*\\*[^*]+\\*\\*)")
    var cursor = 0
    for (match in pattern.findAll(text)) {
        if (match.range.first > cursor) append(text.substring(cursor, match.range.first))
        val token = match.value
        if (token.startsWith("`")) {
            pushStyle(
                SpanStyle(
                    color = ForgeColors.SyntaxString,
                    background = ForgeColors.SurfaceAlt,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                )
            )
            append(" ${token.trim('`')} ")
            pop()
        } else {
            pushStyle(SpanStyle(fontWeight = FontWeight.Bold, color = ForgeColors.TextPrimary))
            append(token.removePrefix("**").removeSuffix("**"))
            pop()
        }
        cursor = match.range.last + 1
    }
    if (cursor < text.length) append(text.substring(cursor))
}

private val LUAU_KEYWORDS = Regex(
    "\\b(local|function|end|if|then|else|elseif|for|in|do|while|repeat|until|return|break|continue|and|or|not|nil|true|false|type|export|typeof)\\b"
)
private val LUAU_GLOBALS = Regex(
    "\\b(game|workspace|script|task|Instance|Vector3|Vector2|CFrame|UDim2|UDim|Color3|Enum|math|string|table|pcall|xpcall|warn|print|require)\\b"
)
private val LUAU_STRINGS = Regex("(\"([^\"\\\\]|\\\\.)*\"|'([^'\\\\]|\\\\.)*')")
private val LUAU_NUMBERS = Regex("\\b\\d+(\\.\\d+)?\\b")
private val LUAU_CALLS = Regex("\\b[A-Za-z_][A-Za-z0-9_]*(?=\\s*\\()")

private fun highlightCode(code: String, lang: String): AnnotatedString = buildAnnotatedString {
    append(code)
    val l = lang.lowercase()
    if (l != "lua" && l != "luau" && l != "rbx" && l != "code") return@buildAnnotatedString

    // Layered spans (comments & strings applied last to override inner keywords cleanly)
    LUAU_NUMBERS.findAll(code).forEach {
        addStyle(SpanStyle(color = ForgeColors.SyntaxNumber), it.range.first, it.range.last + 1)
    }
    LUAU_CALLS.findAll(code).forEach {
        addStyle(SpanStyle(color = ForgeColors.SyntaxFunc), it.range.first, it.range.last + 1)
    }
    LUAU_GLOBALS.findAll(code).forEach {
        addStyle(SpanStyle(color = ForgeColors.SyntaxGlobal), it.range.first, it.range.last + 1)
    }
    LUAU_KEYWORDS.findAll(code).forEach {
        addStyle(SpanStyle(color = ForgeColors.SyntaxKeyword, fontWeight = FontWeight.SemiBold), it.range.first, it.range.last + 1)
    }
    LUAU_STRINGS.findAll(code).forEach {
        addStyle(SpanStyle(color = ForgeColors.SyntaxString), it.range.first, it.range.last + 1)
    }
    var idx = 0
    code.split('\n').forEach { line ->
        val cPos = line.indexOf("--")
        if (cPos >= 0) {
            addStyle(SpanStyle(color = ForgeColors.SyntaxComment), idx + cPos, idx + line.length)
        }
        idx += line.length + 1
    }
}
