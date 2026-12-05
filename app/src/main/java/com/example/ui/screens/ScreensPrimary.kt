package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.db.ProjectEntity
import com.example.engine.ActiveWorkspace
import com.example.model.AnalysisProgress
import com.example.model.EntryCategory
import com.example.model.ManifestComponent
import com.example.ui.components.BadgeChip
import com.example.ui.components.CodeLanguage
import com.example.ui.components.CodeViewerPanel
import com.example.ui.components.EmptyWorkspaceCard
import com.example.ui.components.MetricTile
import com.example.ui.components.SectionHeader
import com.example.ui.navigation.WorkstationRoute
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DashboardScreen(
    workspace: ActiveWorkspace?,
    savedProjects: List<ProjectEntity>,
    onNavigate: (WorkstationRoute) -> Unit,
    onPickApk: () -> Unit,
    onInspectSelf: () -> Unit,
    onOpenSavedProject: (ProjectEntity) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            // Hero Workstation Header with generated circuit artwork
            Surface(
                shape = MaterialTheme.shapes.large,
                color = CarbonSurface,
                border = BorderStroke(1.dp, SlateBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    Image(
                        painter = painterResource(id = R.drawable.img_workstation_hero_1796457456965),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        alpha = 0.55f,
                        modifier = Modifier
                            .matchParentSize()
                            .clip(MaterialTheme.shapes.large)
                    )
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(
                                        ObsidianBlack.copy(alpha = 0.94f),
                                        ObsidianBlack.copy(alpha = 0.68f)
                                    )
                                )
                            )
                    )
                    Column(modifier = Modifier.padding(18.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            BadgeChip("OFFLINE WORKSTATION", MutedGold, DeepGoldContainer)
                            BadgeChip("ARM64 NATIVE", SteelCyan, GraphiteElevated)
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = workspace?.manifest?.packageName ?: "REVERSE LAB",
                            style = MaterialTheme.typography.headlineMedium,
                            color = BoneWhite,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (workspace != null) {
                                "${workspace.metadata.displayName} • v${workspace.manifest?.versionName ?: "?"} (${workspace.manifest?.versionCode ?: "?"})"
                            } else {
                                "Select an APK via Storage Access Framework to inspect ZIP, AXML Manifest, ARSC resources, DEX bytecode, Smali, Java IR, and ELF binaries."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = AshGray
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = onPickApk,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MutedGold,
                                    contentColor = ObsidianBlack
                                ),
                                modifier = Modifier.testTag("dashboard_open_apk_button")
                            ) {
                                Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Open APK", fontWeight = FontWeight.SemiBold)
                            }
                            if (workspace == null) {
                                OutlinedButton(
                                    onClick = onInspectSelf,
                                    border = BorderStroke(1.dp, MutedGold.copy(alpha = 0.6f)),
                                    modifier = Modifier.testTag("dashboard_inspect_self_button")
                                ) {
                                    Text("Inspect Self APK", color = ChampagneGold)
                                }
                            } else {
                                OutlinedButton(
                                    onClick = { onNavigate(WorkstationRoute.REPORTS) },
                                    border = BorderStroke(1.dp, SlateBorder),
                                    modifier = Modifier.testTag("dashboard_view_report_button")
                                ) {
                                    Text("Report", color = BoneWhite)
                                }
                            }
                        }
                    }
                }
            }
        }

        if (workspace != null) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MetricTile(
                        label = "DEX Files",
                        value = "${workspace.metadata.dexFiles.size}",
                        accent = MutedGold,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        label = "Classes",
                        value = "${workspace.dexIndex?.classes?.size ?: 0}",
                        accent = SteelCyan,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        label = "Native .so",
                        value = "${workspace.metadata.nativeLibPaths.size}",
                        accent = EmeraldOk,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MetricTile(
                        label = "Methods",
                        value = "${workspace.dexIndex?.totalMethods ?: 0}",
                        accent = BoneWhite,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        label = "Resources",
                        value = "${workspace.arscSummary?.totalEntries ?: 0}",
                        accent = BoneWhite,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        label = "Minified",
                        value = "${workspace.dexIndex?.obfuscatedClassCount ?: 0}",
                        accent = if ((workspace.dexIndex?.obfuscatedClassCount ?: 0) > 0) AmberWarn else EmeraldOk,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            item {
                SectionHeader(
                    title = "Workstation Modules",
                    subtitle = "Jump directly into active binary analysis subsystems"
                )
                val quickModules = listOf(
                    Triple("DEX & Classes", Icons.Default.Code, WorkstationRoute.DEX_EXPLORER),
                    Triple("Source / Smali", Icons.Default.Description, WorkstationRoute.SOURCE_VIEWER),
                    Triple("Code Search", Icons.Default.Search, WorkstationRoute.SEARCH),
                    Triple("Rebuild APK", Icons.Default.Build, WorkstationRoute.REBUILD),
                    Triple("Manifest AXML", Icons.Default.Security, WorkstationRoute.MANIFEST_INSPECTOR),
                    Triple("ELF / ARM64", Icons.Default.Memory, WorkstationRoute.NATIVE_ANALYZER),
                    Triple("Resources", Icons.Outlined.Layers, WorkstationRoute.RESOURCE_EXPLORER),
                    Triple("APK & ZIP", Icons.Outlined.Archive, WorkstationRoute.APK_EXPLORER)
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    quickModules.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            pair.forEach { (label, icon, route) ->
                                Surface(
                                    color = CarbonSurface,
                                    shape = MaterialTheme.shapes.medium,
                                    border = BorderStroke(1.dp, SlateBorder),
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable { onNavigate(route) }
                                        .testTag("quick_module_${route.route}")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(icon, contentDescription = label, tint = MutedGold, modifier = Modifier.size(20.dp))
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Text(label, style = MaterialTheme.typography.titleSmall, color = BoneWhite)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                Surface(
                    color = CarbonSurface,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, SlateBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Protection & Toolchain Signals", style = MaterialTheme.typography.titleSmall, color = ChampagneGold)
                        Text(
                            text = buildString {
                                append("• Multidex: ${if (workspace.metadata.isMultidex) "Yes (${workspace.metadata.dexFiles.size} DEX)" else "Single DEX"}\n")
                                append("• Kotlin Bytecode: ${if (workspace.dexIndex?.hasKotlinMetadata == true) "Detected (@kotlin.Metadata)" else "Not detected"}\n")
                                append("• Missing Debug SourceFile: ${workspace.dexIndex?.missingDebugInfoCount ?: 0} classes\n")
                                append("• Signatures: ${workspace.metadata.signatureSchemes.joinToString(", ").ifEmpty { "None" }}\n")
                                append("• SHA-256: ${workspace.metadata.sha256.take(24)}...")
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = AshGray
                        )
                    }
                }
            }
        }

        if (savedProjects.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "Recent Projects",
                    subtitle = "${savedProjects.size} locally cached in Room",
                    trailing = {
                        Text(
                            text = "View All",
                            style = MaterialTheme.typography.labelLarge,
                            color = MutedGold,
                            modifier = Modifier
                                .clickable { onNavigate(WorkstationRoute.PROJECTS) }
                                .padding(6.dp)
                        )
                    }
                )
            }
            items(savedProjects.take(4), key = { it.projectId }) { proj ->
                ProjectRowCard(
                    project = proj,
                    onClick = { onOpenSavedProject(proj) },
                    onDelete = null
                )
            }
        }
    }
}

@Composable
fun OpenApkScreen(
    progress: AnalysisProgress,
    maxApkSizeMb: Int,
    onPickApk: () -> Unit,
    onInspectSelf: () -> Unit,
    onCancel: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionHeader(
                title = "Import APK Archive",
                subtitle = "Zero-permission Storage Access Framework ingestion (max $maxApkSizeMb MB)"
            )
        }

        item {
            Surface(
                color = CarbonSurface,
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, MutedGold.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null, tint = MutedGold, modifier = Modifier.size(36.dp))
                    Text("Select Local APK File", style = MaterialTheme.typography.headlineSmall, color = BoneWhite)
                    Text(
                        "Streams the selected .apk into an isolated sandbox directory, verifies ZIP signatures and ZipSlip safety, computes SHA-256, decodes AndroidManifest.xml and resources.arsc, indexes DEX bytecode, and prepares ELF inspection.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = AshGray
                    )
                    Button(
                        onClick = onPickApk,
                        enabled = !progress.isRunning,
                        colors = ButtonDefaults.buttonColors(containerColor = MutedGold, contentColor = ObsidianBlack),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("open_apk_picker_button")
                    ) {
                        Icon(Icons.Default.UploadFile, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Browse Device Storage (.apk)", fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = onInspectSelf,
                        enabled = !progress.isRunning,
                        border = BorderStroke(1.dp, SlateBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("open_apk_self_button")
                    ) {
                        Icon(Icons.Outlined.Android, contentDescription = null, tint = ChampagneGold)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Inspect Reverse Lab Installed APK", color = ChampagneGold)
                    }
                }
            }
        }

        if (progress.isRunning) {
            item {
                Surface(
                    color = GraphiteElevated,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, MutedGold),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(progress.stage, style = MaterialTheme.typography.titleSmall, color = ChampagneGold)
                            Text("${(progress.fraction * 100).toInt()}%", style = MaterialTheme.typography.labelLarge, color = MutedGold)
                        }
                        LinearProgressIndicator(
                            progress = { progress.fraction.coerceIn(0f, 1f) },
                            color = MutedGold,
                            trackColor = SlateBorder,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(progress.detail, style = MaterialTheme.typography.labelMedium, color = AshGray)
                        OutlinedButton(
                            onClick = onCancel,
                            border = BorderStroke(1.dp, CrimsonAlert),
                            modifier = Modifier.testTag("cancel_analysis_button")
                        ) {
                            Text("Cancel Analysis", color = CrimsonAlert)
                        }
                    }
                }
            }
        }

        item {
            Surface(
                color = CarbonSurface,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, SlateBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Security & Isolation Guarantees", style = MaterialTheme.typography.titleSmall, color = BoneWhite)
                    Text(
                        "• Untrusted APKs are never installed or executed.\n" +
                            "• No network upload or remote decompilation server is used.\n" +
                            "• ZIP entries are validated against path traversal (ZipSlip) and memory bounds.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AshGray
                    )
                }
            }
        }
    }
}

@Composable
fun ProjectsScreen(
    projects: List<ProjectEntity>,
    activeProjectId: String?,
    onOpenProject: (ProjectEntity) -> Unit,
    onDeleteProject: (String) -> Unit,
    onPickApk: () -> Unit
) {
    if (projects.isEmpty()) {
        EmptyWorkspaceCard(
            title = "No Saved Projects",
            description = "Imported APKs and their parsed metadata indexes are cached locally in Room so you can reopen workspaces instantly.",
            actionLabel = "Import First APK",
            onAction = onPickApk
        )
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            SectionHeader(
                title = "Analysis Projects",
                subtitle = "${projects.size} cached APK workspace(s)"
            )
        }
        items(projects, key = { it.projectId }) { proj ->
            ProjectRowCard(
                project = proj,
                isActive = proj.projectId == activeProjectId,
                onClick = { onOpenProject(proj) },
                onDelete = { onDeleteProject(proj.projectId) }
            )
        }
    }
}

@Composable
private fun ProjectRowCard(
    project: ProjectEntity,
    isActive: Boolean = false,
    onClick: () -> Unit,
    onDelete: (() -> Unit)?
) {
    val dateFmt = remember { SimpleDateFormat("MMM d, HH:mm", Locale.US) }
    Surface(
        color = if (isActive) DeepGoldContainer.copy(alpha = 0.45f) else CarbonSurface,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, if (isActive) MutedGold else SlateBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("project_card_${project.projectId}")
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = project.packageName,
                        style = MaterialTheme.typography.titleSmall,
                        color = BoneWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isActive) BadgeChip("ACTIVE", EmeraldOk, GraphiteElevated)
                }
                Text(
                    text = "${project.displayName} • v${project.versionName} • ${"%.1f".format(project.fileSizeBytes / (1024.0 * 1024.0))} MB",
                    style = MaterialTheme.typography.bodySmall,
                    color = AshGray
                )
                Text(
                    text = "${project.dexCount} DEX • ${project.classCount} classes • ${project.nativeLibCount} .so • ${dateFmt.format(Date(project.lastOpenedEpochMs))}",
                    style = MaterialTheme.typography.labelSmall,
                    color = DimSteel
                )
            }
            if (onDelete != null) {
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.testTag("delete_project_${project.projectId}")
                ) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = "Delete project", tint = CrimsonAlert)
                }
            }
        }
    }
}

@Composable
fun ApkExplorerScreen(
    workspace: ActiveWorkspace?,
    onPickApk: () -> Unit,
    onPreviewEntry: (String) -> Unit
) {
    if (workspace == null) {
        EmptyWorkspaceCard("No APK Loaded", "Import an APK to inspect its ZIP structure, hashes, and signing certificates.", "Open APK", onAction = onPickApk)
        return
    }
    var selectedCategory by remember { mutableStateOf<EntryCategory?>(null) }
    var filterText by remember { mutableStateOf("") }

    val filteredEntries = remember(workspace.zipEntries, selectedCategory, filterText) {
        workspace.zipEntries.filter { entry ->
            (selectedCategory == null || entry.category == selectedCategory) &&
                (filterText.isBlank() || entry.name.contains(filterText, ignoreCase = true))
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            SectionHeader(
                title = "APK & Signature Inspector",
                subtitle = "${workspace.metadata.entryCount} ZIP entries • ${workspace.metadata.signatureSchemes.joinToString(", ").ifEmpty { "Unsigned" }}"
            )
        }

        if (workspace.metadata.certificates.isNotEmpty()) {
            items(workspace.metadata.certificates) { cert ->
                Surface(
                    color = CarbonSurface,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, MutedGold.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            BadgeChip("CERT", MutedGold, DeepGoldContainer)
                            Text(cert.aliasFile, style = MaterialTheme.typography.titleSmall, color = BoneWhite)
                        }
                        Text("Subject: ${cert.subjectDn}", style = MaterialTheme.typography.labelMedium, color = AshGray)
                        Text("Issuer: ${cert.issuerDn}", style = MaterialTheme.typography.labelMedium, color = AshGray)
                        Text("Valid: ${cert.validFrom} → ${cert.validUntil}", style = MaterialTheme.typography.labelSmall, color = DimSteel)
                        Text("SHA-256: ${cert.sha256Fingerprint}", style = MaterialTheme.typography.labelSmall, color = SteelCyan)
                    }
                }
            }
        }

        if (workspace.metadata.structuralWarnings.isNotEmpty()) {
            item {
                Surface(
                    color = GraphiteElevated,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, AmberWarn.copy(alpha = 0.5f))
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = AmberWarn, modifier = Modifier.size(18.dp))
                            Text("Structural Diagnostics", style = MaterialTheme.typography.titleSmall, color = AmberWarn)
                        }
                        workspace.metadata.structuralWarnings.forEach { w ->
                            Text("• $w", style = MaterialTheme.typography.bodySmall, color = BoneWhite)
                        }
                    }
                }
            }
        }

        item {
            OutlinedTextField(
                value = filterText,
                onValueChange = { filterText = it },
                label = { Text("Filter ZIP entries") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("apk_explorer_filter_input")
            )
            Spacer(modifier = Modifier.height(8.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    FilterChip(
                        selected = selectedCategory == null,
                        onClick = { selectedCategory = null },
                        label = { Text("All (${workspace.zipEntries.size})") },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = DeepGoldContainer, selectedLabelColor = ChampagneGold)
                    )
                }
                items(EntryCategory.entries) { cat ->
                    val count = workspace.zipEntries.count { it.category == cat }
                    if (count > 0) {
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = if (selectedCategory == cat) null else cat },
                            label = { Text("${cat.label} ($count)") },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = DeepGoldContainer, selectedLabelColor = ChampagneGold)
                        )
                    }
                }
            }
        }

        items(filteredEntries.take(400), key = { it.name }) { entry ->
            Surface(
                color = CarbonSurface,
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(1.dp, SlateBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !entry.isDirectory) { onPreviewEntry(entry.name) }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(entry.name, style = MaterialTheme.typography.labelLarge, color = BoneWhite, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${entry.category.label} • ${entry.compressionMethod} • CRC 0x${entry.crc32.toString(16)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = DimSteel
                        )
                    }
                    Text(
                        text = formatCompactBytes(entry.uncompressedSize),
                        style = MaterialTheme.typography.labelMedium,
                        color = MutedGold
                    )
                }
            }
        }
    }
}

@Composable
fun ManifestInspectorScreen(
    workspace: ActiveWorkspace?,
    onPickApk: () -> Unit,
    onOpenManifestInEditor: () -> Unit = {}
) {
    val manifest = workspace?.manifest
    if (workspace == null || manifest == null) {
        EmptyWorkspaceCard("No Manifest Decoded", "Import an APK with AndroidManifest.xml to decode binary AXML.", "Open APK", onAction = onPickApk)
        return
    }
    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Overview", "Permissions (${manifest.permissions.size})", "Components", "XML")

    Column(modifier = Modifier.fillMaxSize()) {
        TabRow(
            selectedTabIndex = selectedTab,
            containerColor = CarbonSurface,
            contentColor = MutedGold,
            indicator = { positions ->
                TabRowDefaults.SecondaryIndicator(
                    modifier = Modifier.tabIndicatorOffset(positions[selectedTab]),
                    color = MutedGold
                )
            }
        ) {
            tabs.forEachIndexed { idx, title ->
                Tab(
                    selected = selectedTab == idx,
                    onClick = { selectedTab = idx },
                    text = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.testTag("manifest_tab_$idx")
                )
            }
        }

        when (selectedTab) {
            0 -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricTile("Min SDK", manifest.minSdk?.toString() ?: "?", SteelCyan, Modifier.weight(1f))
                            MetricTile("Target SDK", manifest.targetSdk?.toString() ?: "?", MutedGold, Modifier.weight(1f))
                            MetricTile(
                                "Debuggable",
                                if (manifest.debuggable) "TRUE" else "FALSE",
                                if (manifest.debuggable) CrimsonAlert else EmeraldOk,
                                Modifier.weight(1f)
                            )
                        }
                    }
                    item {
                        Surface(
                            color = CarbonSurface,
                            shape = MaterialTheme.shapes.medium,
                            border = BorderStroke(1.dp, SlateBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Application Metadata", style = MaterialTheme.typography.titleSmall, color = ChampagneGold)
                                KeyValueLine("Package", manifest.packageName)
                                KeyValueLine("Version", "${manifest.versionName ?: "?"} (code ${manifest.versionCode ?: "?"})")
                                KeyValueLine("Label", manifest.applicationLabel ?: "—")
                                KeyValueLine("App Class", manifest.applicationClass ?: "Default")
                                KeyValueLine("Allow Backup", manifest.allowBackup?.toString() ?: "Default (true)")
                                KeyValueLine("Cleartext Traffic", manifest.usesCleartextTraffic?.toString() ?: "Platform default")
                                manifest.appComponentFactory?.let { KeyValueLine("Component Factory", it) }
                            }
                        }
                    }
                    if (manifest.usesFeatures.isNotEmpty()) {
                        item {
                            Surface(
                                color = CarbonSurface,
                                shape = MaterialTheme.shapes.medium,
                                border = BorderStroke(1.dp, SlateBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("Uses Features (${manifest.usesFeatures.size})", style = MaterialTheme.typography.titleSmall, color = BoneWhite)
                                    manifest.usesFeatures.forEach { feat ->
                                        Text("• $feat", style = MaterialTheme.typography.labelMedium, color = AshGray)
                                    }
                                }
                            }
                        }
                    }
                    if (manifest.metaData.isNotEmpty()) {
                        item {
                            Surface(
                                color = CarbonSurface,
                                shape = MaterialTheme.shapes.medium,
                                border = BorderStroke(1.dp, SlateBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("<meta-data> Entries (${manifest.metaData.size})", style = MaterialTheme.typography.titleSmall, color = BoneWhite)
                                    manifest.metaData.take(30).forEach { (k, v) ->
                                        KeyValueLine(k, v)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            1 -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(manifest.permissions) { perm ->
                        Surface(
                            color = CarbonSurface,
                            shape = MaterialTheme.shapes.small,
                            border = BorderStroke(1.dp, if (perm.isDangerousOrSensitive) AmberWarn.copy(alpha = 0.45f) else SlateBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(perm.name.substringAfterLast('.'), style = MaterialTheme.typography.titleSmall, color = BoneWhite)
                                    Text(perm.name, style = MaterialTheme.typography.labelSmall, color = DimSteel)
                                }
                                if (perm.isDangerousOrSensitive) {
                                    BadgeChip("SENSITIVE", AmberWarn, GraphiteElevated)
                                }
                            }
                        }
                    }
                }
            }
            2 -> {
                val all = manifest.activities + manifest.services + manifest.receivers + manifest.providers
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(all) { comp ->
                        ComponentCard(comp)
                    }
                }
            }
            3 -> {
                Column(modifier = Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onOpenManifestInEditor,
                        border = BorderStroke(1.dp, MutedGold.copy(alpha = 0.6f)),
                        modifier = Modifier.fillMaxWidth().testTag("manifest_open_editor_button")
                    ) {
                        Text("Inspect in Code Editor (Find / Highlight)", color = ChampagneGold)
                    }
                    CodeViewerPanel(
                        code = manifest.rawXml,
                        language = CodeLanguage.XML,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }
}

@Composable
private fun ComponentCard(comp: ManifestComponent) {
    Surface(
        color = CarbonSurface,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, if (comp.effectivelyExported) AmberWarn.copy(alpha = 0.4f) else SlateBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                BadgeChip(comp.type.label.uppercase(), SteelCyan, GraphiteElevated)
                if (comp.effectivelyExported) {
                    BadgeChip("EXPORTED", AmberWarn, DeepGoldContainer)
                } else {
                    BadgeChip("INTERNAL", EmeraldOk, GraphiteElevated)
                }
            }
            Text(comp.name, style = MaterialTheme.typography.labelLarge, color = BoneWhite)
            comp.permission?.let { Text("Permission: $it", style = MaterialTheme.typography.labelSmall, color = AshGray) }
            comp.authorities?.let { Text("Authorities: $it", style = MaterialTheme.typography.labelSmall, color = AshGray) }
            comp.intentFilters.forEach { flt ->
                val actions = flt.actions.joinToString(", ")
                val schemes = flt.dataSchemes.joinToString(", ")
                if (actions.isNotEmpty() || schemes.isNotEmpty()) {
                    Text(
                        text = buildString {
                            if (actions.isNotEmpty()) append("Actions: $actions ")
                            if (schemes.isNotEmpty()) append("| Schemes: $schemes")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = ChampagneGold
                    )
                }
            }
        }
    }
}

@Composable
fun ResourceExplorerScreen(
    workspace: ActiveWorkspace?,
    onPickApk: () -> Unit,
    onPreviewEntry: (String) -> Unit
) {
    if (workspace == null) {
        EmptyWorkspaceCard("No Resources Loaded", "Import an APK to inspect resources.arsc, decoded XML layouts, drawables, and assets.", "Open APK", onAction = onPickApk)
        return
    }
    var selectedTab by remember { mutableIntStateOf(0) }
    var filter by remember { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxSize()) {
        TabRow(
            selectedTabIndex = selectedTab,
            containerColor = CarbonSurface,
            contentColor = MutedGold,
            indicator = { positions ->
                TabRowDefaults.SecondaryIndicator(
                    modifier = Modifier.tabIndicatorOffset(positions[selectedTab]),
                    color = MutedGold
                )
            }
        ) {
            Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("ARSC Table") })
            Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("res/ Files") })
            Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("assets/") })
        }

        OutlinedTextField(
            value = filter,
            onValueChange = { filter = it },
            placeholder = { Text("Filter resource names, values, or paths...") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .testTag("resource_filter_input")
        )

        when (selectedTab) {
            0 -> {
                val arsc = workspace.arscSummary
                if (arsc == null || arsc.typeGroups.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("No resources.arsc entries found.", color = AshGray)
                    }
                } else {
                    var selectedType by remember(arsc) { mutableStateOf(arsc.typeGroups.first().typeName) }
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(arsc.typeGroups) { grp ->
                            FilterChip(
                                selected = selectedType == grp.typeName,
                                onClick = { selectedType = grp.typeName },
                                label = { Text("${grp.typeName} (${grp.entryCount})") },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = DeepGoldContainer, selectedLabelColor = ChampagneGold)
                            )
                        }
                    }
                    val entries = remember(arsc, selectedType, filter) {
                        val grp = arsc.typeGroups.firstOrNull { it.typeName == selectedType }?.entries.orEmpty()
                        if (filter.isBlank()) grp else grp.filter {
                            it.entryName.contains(filter, true) || it.sampleValue.contains(filter, true)
                        }
                    }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(entries.take(400), key = { it.resourceId }) { res ->
                            val isFileRef = res.sampleValue.startsWith("res/")
                            Surface(
                                color = CarbonSurface,
                                shape = MaterialTheme.shapes.small,
                                border = BorderStroke(1.dp, SlateBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = isFileRef) { onPreviewEntry(res.sampleValue) }
                            ) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("@${res.typeName}/${res.entryName}", style = MaterialTheme.typography.labelLarge, color = ChampagneGold)
                                        Text("0x${res.resourceId.toString(16)}", style = MaterialTheme.typography.labelSmall, color = DimSteel)
                                    }
                                    if (res.sampleValue.isNotEmpty()) {
                                        Text(res.sampleValue, style = MaterialTheme.typography.bodySmall, color = BoneWhite, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            1, 2 -> {
                val prefix = if (selectedTab == 1) "res/" else "assets/"
                val files = remember(workspace.zipEntries, prefix, filter) {
                    workspace.zipEntries.filter {
                        !it.isDirectory && it.name.startsWith(prefix) &&
                            (filter.isBlank() || it.name.contains(filter, true))
                    }
                }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (files.isEmpty()) {
                        item {
                            Text("No entries under $prefix matching filter.", color = AshGray, modifier = Modifier.padding(12.dp))
                        }
                    }
                    items(files.take(400), key = { it.name }) { entry ->
                        Surface(
                            color = CarbonSurface,
                            shape = MaterialTheme.shapes.small,
                            border = BorderStroke(1.dp, SlateBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPreviewEntry(entry.name) }
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(entry.name.removePrefix(prefix), style = MaterialTheme.typography.labelLarge, color = BoneWhite, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(formatCompactBytes(entry.uncompressedSize), style = MaterialTheme.typography.labelSmall, color = MutedGold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun KeyValueLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = DimSteel, modifier = Modifier.width(130.dp))
        Text(value, style = MaterialTheme.typography.labelMedium, color = BoneWhite, modifier = Modifier.weight(1f))
    }
}

internal fun formatCompactBytes(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
    bytes >= 1024 -> "%.1f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}
