package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.engine.ActiveWorkspace
import com.example.model.ApkRebuildResult
import com.example.model.EditableFileKind
import com.example.model.SmaliValidationResult
import com.example.model.WorkspaceFileDocument
import com.example.ui.components.BadgeChip
import com.example.ui.components.CodeLanguage
import com.example.ui.components.EmptyWorkspaceCard
import com.example.ui.components.IntegratedCodeEditorPanel
import com.example.ui.components.SectionHeader
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.AshGray
import com.example.ui.theme.BoneWhite
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.DeepGoldContainer
import com.example.ui.theme.DimSteel
import com.example.ui.theme.EmeraldOk
import com.example.ui.theme.GraphiteElevated
import com.example.ui.theme.MutedGold
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SlateBorder
import com.example.ui.theme.SteelCyan

@Composable
fun FileEditorScreen(
    workspace: ActiveWorkspace?,
    document: WorkspaceFileDocument?,
    scrollToLine: Int?,
    onBrowseResources: () -> Unit,
    onValidateContent: (EditableFileKind, String, Boolean) -> SmaliValidationResult,
    onSaveDocument: (WorkspaceFileDocument, String) -> Unit,
    onDiscardEdit: (String) -> Unit,
    onGoToRebuild: () -> Unit
) {
    if (workspace == null || document == null) {
        EmptyWorkspaceCard(
            title = "No File Open in Editor",
            description = "Open any XML, JSON, TXT, properties asset from Resources/APK Explorer or click a hit from Code Search to edit it in the workspace.",
            actionLabel = "Browse Resources & Assets",
            icon = Icons.Default.EditNote,
            onAction = onBrowseResources
        )
        return
    }

    val lang = when (document.kind) {
        EditableFileKind.SMALI -> CodeLanguage.SMALI
        EditableFileKind.JAVA_READONLY -> CodeLanguage.JAVA
        EditableFileKind.MANIFEST_XML, EditableFileKind.RESOURCE_XML -> CodeLanguage.XML
        EditableFileKind.JSON -> CodeLanguage.JSON
        EditableFileKind.ASSET_TEXT -> CodeLanguage.JAVA
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Surface(
            color = CarbonSurface,
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(1.dp, SlateBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = document.displayPath,
                        style = MaterialTheme.typography.titleSmall,
                        color = BoneWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        BadgeChip(document.kind.label, MutedGold, DeepGoldContainer)
                        if (document.isBinaryCompiledResource) {
                            BadgeChip("DECODED AXML", AmberWarn, GraphiteElevated)
                        }
                    }
                }
                OutlinedButton(
                    onClick = onGoToRebuild,
                    border = BorderStroke(1.dp, MutedGold.copy(alpha = 0.6f)),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.testTag("file_editor_go_rebuild_button")
                ) {
                    Icon(Icons.Default.Build, contentDescription = null, tint = MutedGold, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Rebuild", color = ChampagneGold)
                }
            }
        }

        IntegratedCodeEditorPanel(
            fileKey = document.fileKey,
            initialSavedText = document.savedContent,
            originalBaselineText = document.originalContent,
            language = lang,
            isEditable = document.kind.isEditable,
            readOnlyReason = if (!document.kind.isEditable) {
                "Read-only preview. Edit Smali or supported assets to rebuild the APK."
            } else null,
            scrollToLine = scrollToLine,
            onValidate = { txt -> onValidateContent(document.kind, txt, document.isBinaryCompiledResource) },
            onSaveToWorkspace = { updated -> onSaveDocument(document, updated) },
            onDiscardWorkspaceEdit = { onDiscardEdit(document.fileKey) },
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Composable
fun RebuildWorkspaceScreen(
    workspace: ActiveWorkspace?,
    modifiedDocs: Map<String, WorkspaceFileDocument>,
    isRebuilding: Boolean,
    rebuildResult: ApkRebuildResult?,
    onPickApk: () -> Unit,
    onOpenEditedDoc: (WorkspaceFileDocument) -> Unit,
    onDiscardEdit: (String) -> Unit,
    onTriggerRebuild: () -> Unit,
    onExportRebuiltApk: () -> Unit,
    onInspectRebuiltApk: (String) -> Unit
) {
    if (workspace == null) {
        EmptyWorkspaceCard(
            title = "No APK Workspace Active",
            description = "Import an APK first, edit Smali classes or supported asset/resource files, then rebuild, align, sign, and verify your output APK.",
            actionLabel = "Open APK",
            icon = Icons.Default.Build,
            onAction = onPickApk
        )
        return
    }

    val modifiedList = modifiedDocs.values.filter { it.isModifiedInWorkspace }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionHeader(
                title = "APK Rebuild & Sign Engine",
                subtitle = "Original ${workspace.metadata.displayName} stays isolated and untouched"
            )
        }

        item {
            Surface(
                color = CarbonSurface,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, MutedGold.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Modified Workspace Files: ${modifiedList.size}", style = MaterialTheme.typography.titleSmall, color = ChampagneGold)
                            Text(
                                "Smali edits compile via Android Smali 3.0.9 + DexPool; signed locally via ApkSigner v1/v2/v3 and verified with ApkVerifier.",
                                style = MaterialTheme.typography.bodySmall,
                                color = AshGray
                            )
                        }
                    }

                    Button(
                        onClick = onTriggerRebuild,
                        enabled = !isRebuilding,
                        colors = ButtonDefaults.buttonColors(containerColor = MutedGold, contentColor = ObsidianBlack),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("rebuild_apk_button")
                    ) {
                        if (isRebuilding) {
                            CircularProgressIndicator(
                                color = ObsidianBlack,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Compiling, Aligning & Signing...", fontWeight = FontWeight.SemiBold)
                        } else {
                            Icon(Icons.Default.Build, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Validate, Rebuild & Sign APK", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        if (modifiedList.isNotEmpty()) {
            item {
                SectionHeader("Staged Workspace Modifications (${modifiedList.size})")
            }
            items(modifiedList, key = { it.fileKey }) { doc ->
                Surface(
                    color = CarbonSurface,
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(1.dp, if (doc.isBinaryCompiledResource) AmberWarn else SlateBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenEditedDoc(doc) }
                        .testTag("modified_doc_${doc.fileKey}")
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(doc.displayPath, style = MaterialTheme.typography.labelLarge, color = BoneWhite, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                BadgeChip(doc.kind.label.uppercase(), MutedGold, DeepGoldContainer)
                                if (doc.isBinaryCompiledResource) {
                                    BadgeChip("BINARY AXML WARNING", AmberWarn, GraphiteElevated)
                                }
                            }
                        }
                        IconButton(
                            onClick = { onDiscardEdit(doc.fileKey) },
                            modifier = Modifier.testTag("discard_doc_${doc.fileKey}")
                        ) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "Discard change", tint = CrimsonAlert)
                        }
                    }
                }
            }
        }

        if (rebuildResult != null) {
            item {
                Surface(
                    color = CarbonSurface,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, if (rebuildResult.success) EmeraldOk else CrimsonAlert),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("rebuild_result_card")
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                if (rebuildResult.success) Icons.Default.CheckCircle else Icons.Default.Error,
                                contentDescription = null,
                                tint = if (rebuildResult.success) EmeraldOk else CrimsonAlert
                            )
                            Text(
                                text = if (rebuildResult.success) "APK Rebuilt & Cryptographically Verified" else "APK Rebuild Failed Validation",
                                style = MaterialTheme.typography.titleSmall,
                                color = if (rebuildResult.success) EmeraldOk else CrimsonAlert
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            BadgeChip(
                                if (rebuildResult.originalApkUntouched) "ORIGINAL UNTOUCHED" else "ORIGINAL CHANGED",
                                if (rebuildResult.originalApkUntouched) EmeraldOk else CrimsonAlert,
                                GraphiteElevated
                            )
                            if (rebuildResult.signatureVerified) {
                                BadgeChip(
                                    "SIGNED: ${rebuildResult.verifiedSchemes.joinToString("+")}",
                                    SteelCyan,
                                    GraphiteElevated
                                )
                            }
                        }

                        if (rebuildResult.validationErrors.isNotEmpty()) {
                            Surface(
                                color = CrimsonAlert.copy(alpha = 0.14f),
                                shape = MaterialTheme.shapes.small,
                                border = BorderStroke(1.dp, CrimsonAlert.copy(alpha = 0.6f))
                            ) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("Build Validation Errors", style = MaterialTheme.typography.labelLarge, color = CrimsonAlert)
                                    rebuildResult.validationErrors.forEach { err ->
                                        Text("• $err", style = MaterialTheme.typography.bodySmall, color = BoneWhite)
                                    }
                                }
                            }
                        }

                        if (rebuildResult.warnings.isNotEmpty()) {
                            Surface(
                                color = AmberWarn.copy(alpha = 0.12f),
                                shape = MaterialTheme.shapes.small,
                                border = BorderStroke(1.dp, AmberWarn.copy(alpha = 0.5f))
                            ) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text("Warnings", style = MaterialTheme.typography.labelLarge, color = AmberWarn)
                                    rebuildResult.warnings.forEach { w ->
                                        Text("• $w", style = MaterialTheme.typography.bodySmall, color = BoneWhite)
                                    }
                                }
                            }
                        }

                        if (rebuildResult.success && rebuildResult.outputApkPath != null) {
                            Text(
                                "Output: ${rebuildResult.outputApkPath.substringAfterLast('/')} (${formatCompactBytes(rebuildResult.outputApkSizeBytes)})",
                                style = MaterialTheme.typography.labelMedium,
                                color = AshGray
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = onExportRebuiltApk,
                                    colors = ButtonDefaults.buttonColors(containerColor = MutedGold, contentColor = ObsidianBlack),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("export_rebuilt_apk_button")
                                ) {
                                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Export APK", fontWeight = FontWeight.SemiBold)
                                }
                                OutlinedButton(
                                    onClick = { onInspectRebuiltApk(rebuildResult.outputApkPath) },
                                    border = BorderStroke(1.dp, SteelCyan),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("inspect_rebuilt_apk_button")
                                ) {
                                    Icon(Icons.Default.VerifiedUser, contentDescription = null, tint = SteelCyan, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Inspect Output", color = SteelCyan)
                                }
                            }
                        }
                    }
                }
            }

            item {
                SectionHeader("Stage-by-Stage Build Logs")
            }
            items(rebuildResult.stages) { stage ->
                Surface(
                    color = CarbonSurface,
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(1.dp, if (stage.succeeded) SlateBorder else CrimsonAlert)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(stage.stageName, style = MaterialTheme.typography.labelLarge, color = BoneWhite)
                            BadgeChip(
                                if (stage.succeeded) "PASS" else "FAIL",
                                if (stage.succeeded) EmeraldOk else CrimsonAlert,
                                GraphiteElevated
                            )
                        }
                        Text(stage.details, style = MaterialTheme.typography.bodySmall, color = AshGray)
                    }
                }
            }
        }
    }
}
