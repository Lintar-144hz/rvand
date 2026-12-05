package com.example.ui.components

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.ResourcePreviewContent
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.AshGray
import com.example.ui.theme.BoneWhite
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.CoralString
import com.example.ui.theme.DeepGoldContainer
import com.example.ui.theme.DimSteel
import com.example.ui.theme.EmeraldOk
import com.example.ui.theme.GraphiteElevated
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LavenderSymbol
import com.example.ui.theme.MutedGold
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SlateBorder
import com.example.ui.theme.SteelCyan

enum class CodeLanguage { JAVA, SMALI, XML, JSON, ASM }

@Composable
fun SectionHeader(
    title: String,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = BoneWhite
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = AshGray
                )
            }
        }
        trailing?.invoke()
    }
}

@Composable
fun MetricTile(
    label: String,
    value: String,
    accent: Color = MutedGold,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = CarbonSurface,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, SlateBorder)
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                text = label.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = DimSteel,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun BadgeChip(
    text: String,
    color: Color = MutedGold,
    containerColor: Color = DeepGoldContainer
) {
    Surface(
        color = containerColor,
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(0.8.dp, color.copy(alpha = 0.45f))
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun EmptyWorkspaceCard(
    title: String,
    description: String,
    actionLabel: String,
    icon: ImageVector = Icons.Outlined.Terminal,
    onAction: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = CarbonSurface,
            shape = MaterialTheme.shapes.large,
            border = BorderStroke(1.dp, SlateBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Surface(
                    color = DeepGoldContainer,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.size(56.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = MutedGold,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = BoneWhite
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = AshGray
                )
                Spacer(modifier = Modifier.height(18.dp))
                Button(
                    onClick = onAction,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MutedGold,
                        contentColor = ObsidianBlack
                    ),
                    modifier = Modifier.testTag("empty_state_action_button")
                ) {
                    Text(actionLabel, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
fun CodeViewerPanel(
    code: String,
    language: CodeLanguage,
    scrollToLine: Int? = null,
    modifier: Modifier = Modifier
) {
    val clipboard = LocalClipboardManager.current
    var inFileQuery by remember { mutableStateOf("") }
    var showSearch by remember { mutableStateOf(false) }
    var copiedNotice by remember { mutableStateOf(false) }
    val lines = remember(code) { code.lines() }
    val listState = rememberLazyListState()
    val horizontalScroll = rememberScrollState()

    val matchLines = remember(lines, inFileQuery) {
        if (inFileQuery.length < 2) emptyList()
        else lines.mapIndexedNotNull { idx, line ->
            if (line.contains(inFileQuery, ignoreCase = true)) idx else null
        }
    }

    LaunchedEffect(scrollToLine) {
        if (scrollToLine != null && scrollToLine > 0) {
            val idx = (scrollToLine - 1).coerceIn(0, (lines.size - 1).coerceAtLeast(0))
            listState.animateScrollToItem(idx)
        }
    }

    LaunchedEffect(matchLines) {
        if (matchLines.isNotEmpty()) {
            listState.animateScrollToItem(matchLines.first())
        }
    }

    Column(
        modifier = modifier
            .clip(MaterialTheme.shapes.medium)
            .background(ObsidianBlack)
            .border(1.dp, SlateBorder, MaterialTheme.shapes.medium)
    ) {
        // Mini Code Toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(GraphiteElevated)
                .padding(horizontal = 10.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${lines.size} lines • ${language.name}",
                style = MaterialTheme.typography.labelMedium,
                color = AshGray
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (copiedNotice) {
                    Text("Copied", style = MaterialTheme.typography.labelSmall, color = EmeraldOk)
                    Spacer(modifier = Modifier.width(6.dp))
                }
                IconButton(
                    onClick = { showSearch = !showSearch },
                    modifier = Modifier.testTag("code_search_toggle")
                ) {
                    Icon(Icons.Default.Search, contentDescription = "Find in source", tint = MutedGold)
                }
                IconButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(code))
                        copiedNotice = true
                    },
                    modifier = Modifier.testTag("code_copy_button")
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = "Copy source", tint = MutedGold)
                }
            }
        }

        if (showSearch) {
            OutlinedTextField(
                value = inFileQuery,
                onValueChange = { inFileQuery = it },
                placeholder = { Text("Find inside file (${matchLines.size} hits)") },
                singleLine = true,
                trailingIcon = {
                    if (inFileQuery.isNotEmpty()) {
                        IconButton(onClick = { inFileQuery = "" }) {
                            Icon(Icons.Default.Close, contentDescription = "Clear search")
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(8.dp)
                    .testTag("code_in_file_search_input")
            )
        }

        SelectionContainer {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .horizontalScroll(horizontalScroll)
                    .padding(vertical = 6.dp)
            ) {
                itemsIndexed(lines) { index, line ->
                    val isHit = inFileQuery.length >= 2 && line.contains(inFileQuery, ignoreCase = true)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (isHit) DeepGoldContainer.copy(alpha = 0.7f) else Color.Transparent)
                            .padding(horizontal = 8.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = "%4d".format(index + 1),
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 11.sp,
                            color = DimSteel,
                            modifier = Modifier.width(38.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = highlightLine(line, language),
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}

private val JAVA_KEYWORDS = setOf(
    "package", "import", "public", "private", "protected", "class", "interface", "enum",
    "extends", "implements", "static", "final", "abstract", "native", "synchronized",
    "void", "boolean", "byte", "short", "char", "int", "long", "float", "double",
    "return", "if", "else", "while", "for", "switch", "case", "break", "continue",
    "try", "catch", "throw", "new", "this", "super", "null", "true", "false", "instanceof"
)

private fun highlightLine(line: String, language: CodeLanguage): AnnotatedString {
    return buildAnnotatedString {
        append(line)
        val trimmed = line.trimStart()

        when (language) {
            CodeLanguage.JAVA -> {
                if (trimmed.startsWith("//") || trimmed.startsWith("/*") || trimmed.startsWith("*")) {
                    addStyle(SpanStyle(color = DimSteel), 0, line.length)
                    return@buildAnnotatedString
                }
                addStyle(SpanStyle(color = BoneWhite), 0, line.length)
                Regex("\"([^\"\\\\]|\\\\.)*\"").findAll(line).forEach { m ->
                    addStyle(SpanStyle(color = CoralString), m.range.first, m.range.last + 1)
                }
                Regex("\\b[A-Za-z_][A-Za-z0-9_]*\\b").findAll(line).forEach { m ->
                    val word = m.value
                    when {
                        word in JAVA_KEYWORDS -> addStyle(SpanStyle(color = MutedGold, fontWeight = FontWeight.Medium), m.range.first, m.range.last + 1)
                        word.first().isUpperCase() -> addStyle(SpanStyle(color = SteelCyan), m.range.first, m.range.last + 1)
                    }
                }
                Regex("@[A-Za-z0-9_.]+").findAll(line).forEach { m ->
                    addStyle(SpanStyle(color = LavenderSymbol), m.range.first, m.range.last + 1)
                }
            }
            CodeLanguage.SMALI -> {
                if (trimmed.startsWith("#")) {
                    addStyle(SpanStyle(color = DimSteel), 0, line.length)
                    return@buildAnnotatedString
                }
                addStyle(SpanStyle(color = BoneWhite), 0, line.length)
                Regex("\\.[a-z\\-]+").findAll(line).forEach { m ->
                    addStyle(SpanStyle(color = MutedGold, fontWeight = FontWeight.Medium), m.range.first, m.range.last + 1)
                }
                Regex("\\b[vp]\\d+\\b").findAll(line).forEach { m ->
                    addStyle(SpanStyle(color = LavenderSymbol), m.range.first, m.range.last + 1)
                }
                Regex("L[^;\\s]+;").findAll(line).forEach { m ->
                    addStyle(SpanStyle(color = SteelCyan), m.range.first, m.range.last + 1)
                }
                Regex("\"([^\"\\\\]|\\\\.)*\"").findAll(line).forEach { m ->
                    addStyle(SpanStyle(color = CoralString), m.range.first, m.range.last + 1)
                }
            }
            CodeLanguage.XML -> {
                if (trimmed.startsWith("<!--")) {
                    addStyle(SpanStyle(color = DimSteel), 0, line.length)
                    return@buildAnnotatedString
                }
                addStyle(SpanStyle(color = BoneWhite), 0, line.length)
                Regex("</?[A-Za-z0-9_:\\-.]+").findAll(line).forEach { m ->
                    addStyle(SpanStyle(color = SteelCyan, fontWeight = FontWeight.Medium), m.range.first, m.range.last + 1)
                }
                Regex("[A-Za-z0-9_:]+=").findAll(line).forEach { m ->
                    addStyle(SpanStyle(color = MutedGold), m.range.first, m.range.last)
                }
                Regex("\"[^\"]*\"").findAll(line).forEach { m ->
                    addStyle(SpanStyle(color = CoralString), m.range.first, m.range.last + 1)
                }
            }
            CodeLanguage.JSON -> {
                addStyle(SpanStyle(color = BoneWhite), 0, line.length)
                Regex("\"([^\"\\\\]|\\\\.)*\"\\s*:").findAll(line).forEach { m ->
                    addStyle(SpanStyle(color = SteelCyan), m.range.first, m.range.last)
                }
                Regex(":\\s*\"([^\"\\\\]|\\\\.)*\"").findAll(line).forEach { m ->
                    addStyle(SpanStyle(color = CoralString), m.range.first + 1, m.range.last + 1)
                }
                Regex("\\b(true|false|null)\\b").findAll(line).forEach { m ->
                    addStyle(SpanStyle(color = MutedGold, fontWeight = FontWeight.Medium), m.range.first, m.range.last + 1)
                }
            }
            CodeLanguage.ASM -> {
                addStyle(SpanStyle(color = BoneWhite), 0, line.length)
                Regex("0x[0-9a-fA-F]+").findAll(line).forEach { m ->
                    addStyle(SpanStyle(color = AmberWarn), m.range.first, m.range.last + 1)
                }
                Regex(";.*$").findAll(line).forEach { m ->
                    addStyle(SpanStyle(color = EmeraldOk), m.range.first, m.range.last + 1)
                }
            }
        }
    }
}

@Composable
fun EntryPreviewDialog(
    title: String,
    content: ResourcePreviewContent,
    onDismiss: () -> Unit,
    onOpenInEditor: (() -> Unit)? = null
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CarbonSurface,
        titleContentColor = BoneWhite,
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 180.dp, max = 420.dp)
            ) {
                when (content) {
                    is ResourcePreviewContent.TextOrXml -> {
                        CodeViewerPanel(
                            code = content.content,
                            language = when {
                                title.endsWith(".xml", true) -> CodeLanguage.XML
                                title.endsWith(".json", true) -> CodeLanguage.JSON
                                else -> CodeLanguage.JAVA
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    is ResourcePreviewContent.ImageBytes -> {
                        val bmp = remember(content.bytes) {
                            BitmapFactory.decodeByteArray(content.bytes, 0, content.bytes.size)
                        }
                        if (bmp != null) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = title,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 320.dp)
                                        .clip(MaterialTheme.shapes.medium)
                                        .background(GraphiteElevated)
                                        .padding(12.dp)
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "${bmp.width} × ${bmp.height} px • ${content.bytes.size} bytes",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = AshGray
                                )
                            }
                        } else {
                            Text("Unable to decode image bitmap.", color = AshGray)
                        }
                    }
                    is ResourcePreviewContent.HexDump -> {
                        CodeViewerPanel(
                            code = content.preview,
                            language = CodeLanguage.ASM,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    is ResourcePreviewContent.Error -> {
                        Text(content.message, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        dismissButton = if (content is ResourcePreviewContent.TextOrXml && onOpenInEditor != null) {
            {
                TextButton(
                    onClick = onOpenInEditor,
                    modifier = Modifier.testTag("preview_open_in_editor_button")
                ) {
                    Text("Open in Editor", color = SteelCyan)
                }
            }
        } else null,
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = MutedGold)
            }
        }
    )
}
