package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.CheckCircleOutline
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FindReplace
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.SmaliValidationResult
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.AshGray
import com.example.ui.theme.BoneWhite
import com.example.ui.theme.CoralString
import com.example.ui.theme.CrimsonAlert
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

private val EDITOR_JAVA_KEYWORDS = setOf(
    "package", "import", "public", "private", "protected", "class", "interface", "enum",
    "extends", "implements", "static", "final", "abstract", "native", "synchronized",
    "void", "boolean", "byte", "short", "char", "int", "long", "float", "double",
    "return", "if", "else", "while", "for", "switch", "case", "break", "continue",
    "try", "catch", "throw", "new", "this", "super", "null", "true", "false", "instanceof"
)

@Composable
fun IntegratedCodeEditorPanel(
    fileKey: String,
    initialSavedText: String,
    originalBaselineText: String,
    language: CodeLanguage,
    isEditable: Boolean,
    readOnlyReason: String? = null,
    scrollToLine: Int? = null,
    onValidate: ((String) -> SmaliValidationResult)? = null,
    onSaveToWorkspace: ((String) -> Unit)? = null,
    onDiscardWorkspaceEdit: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val clipboard = LocalClipboardManager.current
    var editorText by remember(fileKey, initialSavedText) { mutableStateOf(initialSavedText) }
    val undoStack = remember(fileKey) { mutableStateListOf<String>() }
    val redoStack = remember(fileKey) { mutableStateListOf<String>() }

    var showFindReplace by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var replaceQuery by remember { mutableStateOf("") }
    var currentMatchCursor by remember { mutableIntStateOf(0) }
    var copiedNotice by remember { mutableStateOf(false) }

    val hasUnsavedChanges = editorText != initialSavedText
    val isModifiedInWorkspace = initialSavedText != originalBaselineText
    val validation = remember(editorText, language, isEditable) {
        if (isEditable) onValidate?.invoke(editorText) else null
    }

    val lines = remember(editorText) { editorText.split('\n') }
    val matchLineIndices = remember(lines, findQuery) {
        if (findQuery.isEmpty()) emptyList()
        else lines.mapIndexedNotNull { idx, line ->
            if (line.contains(findQuery, ignoreCase = true)) idx else null
        }
    }

    val verticalScroll = rememberScrollState()
    val horizontalScroll = rememberScrollState()
    val density = LocalDensity.current
    val lineHeightSp = 19.sp
    val lineHeightPx = remember(density) { with(density) { 19.sp.toPx() } }

    fun pushUndoAndUpdate(newText: String) {
        if (newText == editorText) return
        if (undoStack.size >= 80) undoStack.removeAt(0)
        undoStack.add(editorText)
        redoStack.clear()
        editorText = newText
    }

    LaunchedEffect(scrollToLine, fileKey) {
        if (scrollToLine != null && scrollToLine > 0) {
            val targetPx = ((scrollToLine - 1) * lineHeightPx).toInt().coerceAtLeast(0)
            verticalScroll.animateScrollTo(targetPx)
        }
    }

    val highlightedAnnotated = remember(editorText, language, findQuery) {
        buildHighlightedCode(editorText, language, findQuery)
    }

    val visualTransformation = remember(highlightedAnnotated) {
        VisualTransformation { _ ->
            TransformedText(highlightedAnnotated, OffsetMapping.Identity)
        }
    }

    Column(
        modifier = modifier
            .clip(MaterialTheme.shapes.medium)
            .background(ObsidianBlack)
            .border(1.dp, SlateBorder, MaterialTheme.shapes.medium)
    ) {
        // Editor Toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(GraphiteElevated)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = "${lines.size} ln • ${language.name}",
                    style = MaterialTheme.typography.labelMedium,
                    color = AshGray
                )
                if (!isEditable) {
                    BadgeChip("READ-ONLY", AmberWarn, ObsidianBlack)
                } else {
                    if (hasUnsavedChanges) {
                        BadgeChip("UNSAVED", AmberWarn, DeepGoldContainer)
                    } else if (isModifiedInWorkspace) {
                        BadgeChip("MODIFIED", EmeraldOk, ObsidianBlack)
                    }
                }
                if (copiedNotice) {
                    Text("Copied", style = MaterialTheme.typography.labelSmall, color = EmeraldOk)
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isEditable) {
                    IconButton(
                        onClick = {
                            if (undoStack.isNotEmpty()) {
                                val prev = undoStack.removeAt(undoStack.lastIndex)
                                redoStack.add(editorText)
                                editorText = prev
                            }
                        },
                        enabled = undoStack.isNotEmpty(),
                        modifier = Modifier.testTag("editor_undo_button")
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Undo,
                            contentDescription = "Undo",
                            tint = if (undoStack.isNotEmpty()) MutedGold else DimSteel
                        )
                    }
                    IconButton(
                        onClick = {
                            if (redoStack.isNotEmpty()) {
                                val next = redoStack.removeAt(redoStack.lastIndex)
                                undoStack.add(editorText)
                                editorText = next
                            }
                        },
                        enabled = redoStack.isNotEmpty(),
                        modifier = Modifier.testTag("editor_redo_button")
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Redo,
                            contentDescription = "Redo",
                            tint = if (redoStack.isNotEmpty()) MutedGold else DimSteel
                        )
                    }
                    IconButton(
                        onClick = { onSaveToWorkspace?.invoke(editorText) },
                        enabled = hasUnsavedChanges || (!isModifiedInWorkspace && editorText != originalBaselineText),
                        modifier = Modifier.testTag("editor_save_button")
                    ) {
                        Icon(
                            Icons.Default.Save,
                            contentDescription = "Save to workspace",
                            tint = if (hasUnsavedChanges) EmeraldOk else DimSteel
                        )
                    }
                    if (isModifiedInWorkspace || hasUnsavedChanges) {
                        IconButton(
                            onClick = {
                                undoStack.clear()
                                redoStack.clear()
                                editorText = originalBaselineText
                                onDiscardWorkspaceEdit?.invoke()
                            },
                            modifier = Modifier.testTag("editor_discard_button")
                        ) {
                            Icon(
                                Icons.Default.Restore,
                                contentDescription = "Revert to original",
                                tint = CrimsonAlert
                            )
                        }
                    }
                }

                IconButton(
                    onClick = { showFindReplace = !showFindReplace },
                    modifier = Modifier.testTag("editor_find_replace_toggle")
                ) {
                    Icon(
                        if (isEditable) Icons.Default.FindReplace else Icons.Default.Search,
                        contentDescription = "Find and replace",
                        tint = MutedGold
                    )
                }
                IconButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(editorText))
                        copiedNotice = true
                    },
                    modifier = Modifier.testTag("editor_copy_button")
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = "Copy file", tint = MutedGold)
                }
            }
        }

        // Read-Only Banner for Java IR
        if (!isEditable && !readOnlyReason.isNullOrBlank()) {
            Surface(
                color = DeepGoldContainer.copy(alpha = 0.4f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Lock, contentDescription = null, tint = AmberWarn, modifier = Modifier.size(16.dp))
                    Text(readOnlyReason, style = MaterialTheme.typography.labelSmall, color = BoneWhite)
                }
            }
        }

        // Live Compilation / Syntax Warning Banner
        if (validation != null && (!validation.isValid || validation.warnings.isNotEmpty())) {
            val isErr = validation.errors.isNotEmpty()
            Surface(
                color = if (isErr) CrimsonAlert.copy(alpha = 0.16f) else AmberWarn.copy(alpha = 0.14f),
                border = BorderStroke(0.5.dp, if (isErr) CrimsonAlert else AmberWarn),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("editor_validation_banner")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        if (isErr) Icons.Default.ErrorOutline else Icons.Default.WarningAmber,
                        contentDescription = null,
                        tint = if (isErr) CrimsonAlert else AmberWarn,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = (validation.errors + validation.warnings).take(2).joinToString(" | "),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isErr) CrimsonAlert else AmberWarn
                    )
                }
            }
        } else if (isEditable && validation != null && isModifiedInWorkspace) {
            Surface(
                color = EmeraldOk.copy(alpha = 0.1f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.CheckCircleOutline, contentDescription = null, tint = EmeraldOk, modifier = Modifier.size(14.dp))
                    Text("Syntax check passed — ready to rebuild.", style = MaterialTheme.typography.labelSmall, color = EmeraldOk)
                }
            }
        }

        // In-File Find & Replace Panel
        if (showFindReplace) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(GraphiteElevated.copy(alpha = 0.85f))
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = findQuery,
                        onValueChange = {
                            findQuery = it
                            currentMatchCursor = 0
                        },
                        placeholder = { Text("Find (${matchLineIndices.size} lines)") },
                        singleLine = true,
                        trailingIcon = {
                            if (findQuery.isNotEmpty()) {
                                IconButton(onClick = { findQuery = "" }) {
                                    Icon(Icons.Default.Close, contentDescription = "Clear find")
                                }
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("editor_find_input")
                    )
                    OutlinedButton(
                        onClick = {
                            if (matchLineIndices.isNotEmpty()) {
                                val nextIdx = matchLineIndices[currentMatchCursor % matchLineIndices.size]
                                currentMatchCursor = (currentMatchCursor + 1) % matchLineIndices.size
                                verticalScroll.let {
                                    // Triggered below via state or immediate coroutine
                                }
                            }
                        },
                        enabled = matchLineIndices.isNotEmpty(),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("editor_find_next_button")
                    ) {
                        Text("Next", color = MutedGold)
                    }
                }
                LaunchedEffect(currentMatchCursor, findQuery) {
                    if (matchLineIndices.isNotEmpty()) {
                        val lineIdx = matchLineIndices[currentMatchCursor % matchLineIndices.size]
                        verticalScroll.animateScrollTo((lineIdx * lineHeightPx).toInt().coerceAtLeast(0))
                    }
                }
                if (isEditable) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = replaceQuery,
                            onValueChange = { replaceQuery = it },
                            placeholder = { Text("Replace with...") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("editor_replace_input")
                        )
                        Button(
                            onClick = {
                                if (findQuery.isNotEmpty()) {
                                    val idx = editorText.indexOf(findQuery, ignoreCase = true)
                                    if (idx >= 0) {
                                        val replaced = editorText.replaceRange(idx, idx + findQuery.length, replaceQuery)
                                        pushUndoAndUpdate(replaced)
                                    }
                                }
                            },
                            enabled = findQuery.isNotEmpty() && editorText.contains(findQuery, ignoreCase = true),
                            colors = ButtonDefaults.buttonColors(containerColor = MutedGold, contentColor = ObsidianBlack),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.testTag("editor_replace_one_button")
                        ) {
                            Text("Replace")
                        }
                        OutlinedButton(
                            onClick = {
                                if (findQuery.isNotEmpty()) {
                                    val replaced = editorText.replace(findQuery, replaceQuery, ignoreCase = true)
                                    pushUndoAndUpdate(replaced)
                                }
                            },
                            enabled = findQuery.isNotEmpty() && editorText.contains(findQuery, ignoreCase = true),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.testTag("editor_replace_all_button")
                        ) {
                            Text("All", color = BoneWhite)
                        }
                    }
                }
            }
        }

        // Line-Numbered Synchronized Editor Surface
        Row(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(verticalScroll)
                .padding(vertical = 8.dp)
        ) {
            // Line Number Gutter
            Column(
                modifier = Modifier
                    .width(44.dp)
                    .padding(end = 6.dp)
            ) {
                for (i in lines.indices) {
                    val lineNum = i + 1
                    val isTargetLine = scrollToLine == lineNum
                    Text(
                        text = "$lineNum",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 11.sp,
                        lineHeight = lineHeightSp,
                        textAlign = TextAlign.End,
                        color = if (isTargetLine) MutedGold else DimSteel,
                        fontWeight = if (isTargetLine) FontWeight.Bold else FontWeight.Normal,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (isTargetLine) DeepGoldContainer.copy(alpha = 0.6f) else Color.Transparent)
                            .padding(end = 4.dp)
                    )
                }
            }

            // Code Buffer (Editable or Read-Only)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(horizontalScroll)
                    .padding(end = 12.dp)
            ) {
                BasicTextField(
                    value = editorText,
                    onValueChange = { next ->
                        if (isEditable) {
                            pushUndoAndUpdate(next)
                        }
                    },
                    readOnly = !isEditable,
                    textStyle = TextStyle(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 12.sp,
                        lineHeight = lineHeightSp,
                        color = BoneWhite
                    ),
                    cursorBrush = SolidColor(MutedGold),
                    visualTransformation = visualTransformation,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("integrated_code_editor_field")
                )
            }
        }
    }
}

private fun buildHighlightedCode(
    text: String,
    language: CodeLanguage,
    findQuery: String
): AnnotatedString {
    // Guard against sluggish regex spans on very large files (>90KB)
    if (text.length > 90_000) {
        return buildAnnotatedString {
            append(text)
            addStyle(SpanStyle(color = BoneWhite), 0, text.length)
        }
    }

    return buildAnnotatedString {
        append(text)
        addStyle(SpanStyle(color = BoneWhite), 0, text.length)

        when (language) {
            CodeLanguage.JAVA -> {
                Regex("//[^\\n]*").findAll(text).forEach {
                    addStyle(SpanStyle(color = DimSteel), it.range.first, it.range.last + 1)
                }
                Regex("\"([^\"\\\\]|\\\\.)*\"").findAll(text).forEach {
                    addStyle(SpanStyle(color = CoralString), it.range.first, it.range.last + 1)
                }
                Regex("\\b[A-Za-z_][A-Za-z0-9_]*\\b").findAll(text).forEach { m ->
                    val w = m.value
                    when {
                        w in EDITOR_JAVA_KEYWORDS -> addStyle(SpanStyle(color = MutedGold, fontWeight = FontWeight.Medium), m.range.first, m.range.last + 1)
                        w.first().isUpperCase() -> addStyle(SpanStyle(color = SteelCyan), m.range.first, m.range.last + 1)
                    }
                }
            }
            CodeLanguage.SMALI -> {
                Regex("#[^\\n]*").findAll(text).forEach {
                    addStyle(SpanStyle(color = DimSteel), it.range.first, it.range.last + 1)
                }
                Regex("\\.[a-z\\-]+").findAll(text).forEach {
                    addStyle(SpanStyle(color = MutedGold, fontWeight = FontWeight.Medium), it.range.first, it.range.last + 1)
                }
                Regex("\\b[vp]\\d+\\b").findAll(text).forEach {
                    addStyle(SpanStyle(color = LavenderSymbol), it.range.first, it.range.last + 1)
                }
                Regex("L[^;\\s]+;").findAll(text).forEach {
                    addStyle(SpanStyle(color = SteelCyan), it.range.first, it.range.last + 1)
                }
                Regex("\"([^\"\\\\]|\\\\.)*\"").findAll(text).forEach {
                    addStyle(SpanStyle(color = CoralString), it.range.first, it.range.last + 1)
                }
            }
            CodeLanguage.XML -> {
                Regex("<!--([\\s\\S]*?)-->").findAll(text).forEach {
                    addStyle(SpanStyle(color = DimSteel), it.range.first, it.range.last + 1)
                }
                Regex("</?[A-Za-z0-9_:\\-.]+").findAll(text).forEach {
                    addStyle(SpanStyle(color = SteelCyan, fontWeight = FontWeight.Medium), it.range.first, it.range.last + 1)
                }
                Regex("[A-Za-z0-9_:]+=").findAll(text).forEach {
                    addStyle(SpanStyle(color = MutedGold), it.range.first, it.range.last)
                }
                Regex("\"[^\"]*\"").findAll(text).forEach {
                    addStyle(SpanStyle(color = CoralString), it.range.first, it.range.last + 1)
                }
            }
            CodeLanguage.JSON -> {
                Regex("\"([^\"\\\\]|\\\\.)*\"\\s*:").findAll(text).forEach {
                    addStyle(SpanStyle(color = SteelCyan), it.range.first, it.range.last)
                }
                Regex(":\\s*\"([^\"\\\\]|\\\\.)*\"").findAll(text).forEach {
                    addStyle(SpanStyle(color = CoralString), it.range.first + 1, it.range.last + 1)
                }
                Regex("\\b(true|false|null)\\b").findAll(text).forEach {
                    addStyle(SpanStyle(color = MutedGold, fontWeight = FontWeight.Medium), it.range.first, it.range.last + 1)
                }
                Regex("-?\\b\\d+(\\.\\d+)?\\b").findAll(text).forEach {
                    addStyle(SpanStyle(color = LavenderSymbol), it.range.first, it.range.last + 1)
                }
            }
            CodeLanguage.ASM -> {
                Regex("0x[0-9a-fA-F]+").findAll(text).forEach {
                    addStyle(SpanStyle(color = AmberWarn), it.range.first, it.range.last + 1)
                }
                Regex(";[^\\n]*").findAll(text).forEach {
                    addStyle(SpanStyle(color = EmeraldOk), it.range.first, it.range.last + 1)
                }
            }
        }

        if (findQuery.isNotEmpty()) {
            val qRegex = Regex(Regex.escape(findQuery), RegexOption.IGNORE_CASE)
            qRegex.findAll(text).take(250).forEach {
                addStyle(
                    SpanStyle(background = MutedGold.copy(alpha = 0.38f), color = BoneWhite, fontWeight = FontWeight.Bold),
                    it.range.first,
                    it.range.last + 1
                )
            }
        }
    }
}
