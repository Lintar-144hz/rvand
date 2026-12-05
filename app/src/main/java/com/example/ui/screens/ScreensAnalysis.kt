package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FindInPage
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.engine.ActiveWorkspace
import com.example.model.AnalysisSettings
import com.example.model.CrossReference
import com.example.model.DecompiledClassResult
import com.example.model.ElfAnalysisResult
import com.example.model.SearchResultItem
import com.example.model.SearchScope
import com.example.ui.components.BadgeChip
import com.example.ui.components.CodeLanguage
import com.example.ui.components.CodeViewerPanel
import com.example.ui.components.EmptyWorkspaceCard
import com.example.ui.components.MetricTile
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
fun DexExplorerScreen(
    workspace: ActiveWorkspace?,
    onPickApk: () -> Unit,
    onSelectClass: (String) -> Unit
) {
    val dex = workspace?.dexIndex
    if (workspace == null || dex == null) {
        EmptyWorkspaceCard("No DEX Bytecode Loaded", "Import an APK to explore DEX headers, packages, classes, methods, and fields.", "Open APK", Icons.Default.Code, onPickApk)
        return
    }
    var selectedDexFilter by remember { mutableStateOf<String?>(null) }
    var classQuery by remember { mutableStateOf("") }
    var viewMode by remember { mutableIntStateOf(0) } // 0 = Packages, 1 = Classes, 2 = Headers
    var expandedPkg by remember { mutableStateOf<String?>(null) }

    val filteredClasses = remember(dex.classes, selectedDexFilter, classQuery) {
        dex.classes.filter { cls ->
            (selectedDexFilter == null || cls.dexFileName == selectedDexFilter) &&
                (classQuery.isBlank() || cls.fullName.contains(classQuery, true))
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TabRow(
            selectedTabIndex = viewMode,
            containerColor = CarbonSurface,
            contentColor = MutedGold,
            indicator = { positions ->
                TabRowDefaults.SecondaryIndicator(
                    modifier = Modifier.tabIndicatorOffset(positions[viewMode]),
                    color = MutedGold
                )
            }
        ) {
            Tab(selected = viewMode == 0, onClick = { viewMode = 0 }, text = { Text("Packages (${dex.packageTree.size})") })
            Tab(selected = viewMode == 1, onClick = { viewMode = 1 }, text = { Text("Classes (${dex.classes.size})") })
            Tab(selected = viewMode == 2, onClick = { viewMode = 2 }, text = { Text("DEX Headers") })
        }

        if (viewMode != 2) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = classQuery,
                    onValueChange = { classQuery = it },
                    placeholder = { Text("Filter package or class name...") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dex_class_filter_input")
                )
                if (dex.headers.size > 1) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            FilterChip(
                                selected = selectedDexFilter == null,
                                onClick = { selectedDexFilter = null },
                                label = { Text("All DEX (${dex.headers.size})") },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = DeepGoldContainer, selectedLabelColor = ChampagneGold)
                            )
                        }
                        items(dex.headers) { hdr ->
                            FilterChip(
                                selected = selectedDexFilter == hdr.dexFileName,
                                onClick = { selectedDexFilter = hdr.dexFileName },
                                label = { Text(hdr.dexFileName) },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = DeepGoldContainer, selectedLabelColor = ChampagneGold)
                            )
                        }
                    }
                }
            }
        }

        when (viewMode) {
            0 -> {
                val grouped = remember(filteredClasses) { filteredClasses.groupBy { it.packageName } }
                val pkgs = remember(grouped) { grouped.keys.sorted() }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(pkgs.take(300), key = { it }) { pkg ->
                        val clsList = grouped[pkg].orEmpty()
                        val isExp = expandedPkg == pkg || classQuery.isNotBlank()
                        Surface(
                            color = CarbonSurface,
                            shape = MaterialTheme.shapes.small,
                            border = BorderStroke(1.dp, if (isExp) MutedGold.copy(alpha = 0.5f) else SlateBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { expandedPkg = if (expandedPkg == pkg) null else pkg }
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text(pkg, style = MaterialTheme.typography.titleSmall, color = ChampagneGold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    BadgeChip("${clsList.size} cls", BoneWhite, GraphiteElevated)
                                }
                                if (isExp) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    clsList.take(80).forEach { cls ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { onSelectClass(cls.descriptor) }
                                                .padding(vertical = 6.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(cls.simpleName, style = MaterialTheme.typography.labelLarge, color = BoneWhite)
                                                Text(
                                                    "${cls.kind.label} • ${cls.methodCount}m ${cls.fieldCount}f" +
                                                        (cls.superclassName?.let { " • extends ${it.substringAfterLast('.')}" } ?: ""),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = DimSteel
                                                )
                                            }
                                            if (cls.isLikelyObfuscated) {
                                                BadgeChip("OBF", AmberWarn, GraphiteElevated)
                                            }
                                        }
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
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(filteredClasses.take(400), key = { it.descriptor }) { cls ->
                        Surface(
                            color = CarbonSurface,
                            shape = MaterialTheme.shapes.small,
                            border = BorderStroke(1.dp, SlateBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectClass(cls.descriptor) }
                                .testTag("dex_class_item_${cls.simpleName}")
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text(cls.simpleName, style = MaterialTheme.typography.titleSmall, color = BoneWhite, modifier = Modifier.weight(1f))
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        if (cls.isLikelyObfuscated) BadgeChip("MINIFIED", AmberWarn, GraphiteElevated)
                                        BadgeChip(cls.kind.label.uppercase(), SteelCyan, GraphiteElevated)
                                    }
                                }
                                Text(cls.packageName, style = MaterialTheme.typography.labelSmall, color = DimSteel)
                                Text("${cls.dexFileName} • ${cls.methodCount} methods • ${cls.fieldCount} fields", style = MaterialTheme.typography.labelSmall, color = AshGray)
                            }
                        }
                    }
                }
            }
            2 -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(dex.headers) { hdr ->
                        Surface(
                            color = CarbonSurface,
                            shape = MaterialTheme.shapes.medium,
                            border = BorderStroke(1.dp, if (hdr.magicValid) SlateBorder else CrimsonAlert),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("${hdr.dexFileName} (DEX v${hdr.dexVersion})", style = MaterialTheme.typography.titleSmall, color = ChampagneGold)
                                    BadgeChip(if (hdr.magicValid) "VALID" else "INVALID", if (hdr.magicValid) EmeraldOk else CrimsonAlert, GraphiteElevated)
                                }
                                KeyValueLine("Size / Checksum", "${formatCompactBytes(hdr.fileSizeBytes)} • 0x${hdr.checksum.toString(16)}")
                                KeyValueLine("Classes / Methods", "${hdr.classDefsCount} classes • ${hdr.methodIdsCount} methods")
                                KeyValueLine("Fields / Strings", "${hdr.fieldIdsCount} fields • ${hdr.stringIdsCount} strings")
                                KeyValueLine("Types / Protos", "${hdr.typeIdsCount} types • ${hdr.protoIdsCount} protos")
                                hdr.parseError?.let { Text("Error: $it", style = MaterialTheme.typography.bodySmall, color = CrimsonAlert) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SourceViewerScreen(
    decompiled: DecompiledClassResult?,
    isLoading: Boolean,
    defaultShowSmali: Boolean,
    xrefResults: List<CrossReference>,
    isSearchingXrefs: Boolean,
    onPickClass: () -> Unit,
    onFindXrefs: (String) -> Unit,
    onNavigateToClassByName: (String) -> Unit
) {
    if (isLoading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator(color = MutedGold)
                Text("Decompiling Dalvik bytecode & generating Smali...", color = AshGray)
            }
        }
        return
    }
    if (decompiled == null) {
        EmptyWorkspaceCard(
            title = "No Class Selected",
            description = "Select any class in DEX Explorer to decompile Dalvik bytecode to Java-like source and Smali.",
            actionLabel = "Browse DEX Classes",
            icon = Icons.Default.Code,
            onAction = onPickClass
        )
        return
    }

    var showSmali by remember(decompiled.descriptor, defaultShowSmali) { mutableStateOf(defaultShowSmali) }
    var showXrefTab by remember { mutableStateOf(false) }
    var jumpLine by remember(decompiled.descriptor) { mutableStateOf<Int?>(null) }
    var methodMenuOpen by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Class Header + Mode Switch
        Surface(
            color = CarbonSurface,
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(1.dp, SlateBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(decompiled.fullName, style = MaterialTheme.typography.titleSmall, color = BoneWhite, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (decompiled.decompilationNotes.isNotEmpty()) {
                    Text(
                        decompiled.decompilationNotes.joinToString(" • "),
                        style = MaterialTheme.typography.labelSmall,
                        color = AmberWarn
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = !showSmali && !showXrefTab,
                        onClick = { showSmali = false; showXrefTab = false },
                        label = { Text("Java IR") },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = DeepGoldContainer, selectedLabelColor = ChampagneGold),
                        modifier = Modifier.testTag("source_mode_java_chip")
                    )
                    FilterChip(
                        selected = showSmali && !showXrefTab,
                        onClick = { showSmali = true; showXrefTab = false },
                        label = { Text("Smali") },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = DeepGoldContainer, selectedLabelColor = ChampagneGold),
                        modifier = Modifier.testTag("source_mode_smali_chip")
                    )
                    FilterChip(
                        selected = showXrefTab,
                        onClick = {
                            showXrefTab = true
                            onFindXrefs(decompiled.fullName.substringAfterLast('.'))
                        },
                        label = { Text("Xrefs") },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = DeepGoldContainer, selectedLabelColor = ChampagneGold),
                        modifier = Modifier.testTag("source_mode_xref_chip")
                    )

                    Spacer(modifier = Modifier.weight(1f))

                    if (decompiled.methodLineMap.isNotEmpty() && !showSmali && !showXrefTab) {
                        Box {
                            OutlinedButton(
                                onClick = { methodMenuOpen = true },
                                border = BorderStroke(1.dp, SlateBorder),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text("Methods (${decompiled.methods.size})", style = MaterialTheme.typography.labelMedium, color = MutedGold)
                            }
                            DropdownMenu(
                                expanded = methodMenuOpen,
                                onDismissRequest = { methodMenuOpen = false },
                                modifier = Modifier.background(GraphiteElevated)
                            ) {
                                decompiled.methodLineMap.entries.take(30).forEach { (sig, line) ->
                                    DropdownMenuItem(
                                        text = { Text(sig, style = MaterialTheme.typography.labelMedium, color = BoneWhite, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                        onClick = {
                                            jumpLine = line
                                            methodMenuOpen = false
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showXrefTab) {
            if (isSearchingXrefs) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = MutedGold)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (xrefResults.isEmpty()) {
                        item {
                            Text("No static cross-references found for ${decompiled.fullName.substringAfterLast('.')}.", color = AshGray, modifier = Modifier.padding(12.dp))
                        }
                    }
                    items(xrefResults) { xref ->
                        Surface(
                            color = CarbonSurface,
                            shape = MaterialTheme.shapes.small,
                            border = BorderStroke(1.dp, SlateBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onNavigateToClassByName(xref.sourceClass) }
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    BadgeChip(xref.kind.label.uppercase(), MutedGold, DeepGoldContainer)
                                    Text(xref.sourceClass, style = MaterialTheme.typography.labelLarge, color = BoneWhite, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Text("in ${xref.sourceMethod}", style = MaterialTheme.typography.labelSmall, color = SteelCyan)
                                Text(xref.detail, style = MaterialTheme.typography.labelSmall, color = AshGray)
                            }
                        }
                    }
                }
            }
        } else {
            CodeViewerPanel(
                code = if (showSmali) decompiled.smaliSource else decompiled.javaSource,
                language = if (showSmali) CodeLanguage.SMALI else CodeLanguage.JAVA,
                scrollToLine = if (!showSmali) jumpLine else null,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
fun NativeAnalyzerScreen(
    workspace: ActiveWorkspace?,
    selectedElfPath: String?,
    elfResult: ElfAnalysisResult?,
    isAnalyzing: Boolean,
    onPickApk: () -> Unit,
    onSelectElf: (String) -> Unit
) {
    if (workspace == null) {
        EmptyWorkspaceCard("No APK Loaded", "Import an APK to inspect native ELF (.so) binaries, symbols, and ARM64 disassembly.", "Open APK", Icons.Default.Memory, onPickApk)
        return
    }
    val libs = workspace.metadata.nativeLibPaths
    if (libs.isEmpty()) {
        EmptyWorkspaceCard("No Native Libraries", "This APK contains no lib/*/*.so ELF shared libraries (pure Dalvik/DEX application).", "Open Another APK", Icons.Default.Memory, onPickApk)
        return
    }

    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = listOf("ELF & Sec", "Symbols", "ARM64 Disasm", "Strings & Reloc")

    Column(modifier = Modifier.fillMaxSize()) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(libs) { path ->
                FilterChip(
                    selected = path == selectedElfPath,
                    onClick = { onSelectElf(path) },
                    label = { Text(path.removePrefix("lib/")) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = DeepGoldContainer, selectedLabelColor = ChampagneGold)
                )
            }
        }

        if (isAnalyzing || elfResult == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (isAnalyzing) CircularProgressIndicator(color = MutedGold)
                else Text("Select a native library above to inspect ELF metadata.", color = AshGray)
            }
            return
        }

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
                Tab(selected = selectedTab == idx, onClick = { selectedTab = idx }, text = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) })
            }
        }

        when (selectedTab) {
            0 -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricTile("Class", elfResult.header.elfClass, MutedGold, Modifier.weight(1f))
                            MetricTile("Machine", elfResult.header.machine.substringBefore(" "), SteelCyan, Modifier.weight(1f))
                            MetricTile("Sections", "${elfResult.sections.size}", BoneWhite, Modifier.weight(1f))
                        }
                    }
                    item {
                        Surface(
                            color = CarbonSurface,
                            shape = MaterialTheme.shapes.medium,
                            border = BorderStroke(1.dp, SlateBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text("ELF Header & Dependencies", style = MaterialTheme.typography.titleSmall, color = ChampagneGold)
                                KeyValueLine("Type", elfResult.header.elfType)
                                KeyValueLine("Endianness", elfResult.header.endianness)
                                KeyValueLine("Entry Point", "0x${elfResult.header.entryPoint.toString(16)}")
                                KeyValueLine("DT_NEEDED", elfResult.neededLibraries.joinToString(", ").ifEmpty { "None" })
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
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Security & Scope", style = MaterialTheme.typography.titleSmall, color = EmeraldOk)
                                elfResult.securityFindings.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = BoneWhite) }
                                elfResult.limitations.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = AmberWarn) }
                            }
                        }
                    }
                    items(elfResult.sections) { sec ->
                        Surface(
                            color = CarbonSurface,
                            shape = MaterialTheme.shapes.small,
                            border = BorderStroke(1.dp, SlateBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(Modifier.padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                Column(Modifier.weight(1f)) {
                                    Text(sec.name.ifEmpty { "<null>" }, style = MaterialTheme.typography.labelLarge, color = BoneWhite)
                                    Text("${sec.typeName} • flags=${sec.flags} • vaddr=0x${sec.virtualAddress.toString(16)}", style = MaterialTheme.typography.labelSmall, color = DimSteel)
                                }
                                Text(formatCompactBytes(sec.size), style = MaterialTheme.typography.labelMedium, color = MutedGold)
                            }
                        }
                    }
                }
            }
            1 -> {
                var symFilter by remember { mutableStateOf("") }
                val exports = remember(elfResult.exportedSymbols, symFilter) {
                    elfResult.exportedSymbols.filter { symFilter.isBlank() || it.name.contains(symFilter, true) }
                }
                val imports = remember(elfResult.importedSymbols, symFilter) {
                    elfResult.importedSymbols.filter { symFilter.isBlank() || it.name.contains(symFilter, true) }
                }
                Column(Modifier.fillMaxSize()) {
                    OutlinedTextField(
                        value = symFilter,
                        onValueChange = { symFilter = it },
                        placeholder = { Text("Filter symbols (JNI_OnLoad, Java_*, malloc...)...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(12.dp)
                    )
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        item { SectionHeader("Exported Symbols (${exports.size})") }
                        items(exports.take(250)) { sym ->
                            Surface(color = CarbonSurface, shape = MaterialTheme.shapes.small, border = BorderStroke(1.dp, if (sym.isJniExport) MutedGold else SlateBorder)) {
                                Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(sym.name, style = MaterialTheme.typography.labelLarge, color = if (sym.isJniExport) ChampagneGold else BoneWhite, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${sym.type} • ${sym.binding} • 0x${sym.value.toString(16)}", style = MaterialTheme.typography.labelSmall, color = DimSteel)
                                    }
                                    if (sym.isJniExport) BadgeChip("JNI", MutedGold, DeepGoldContainer)
                                }
                            }
                        }
                        item { SectionHeader("Imported Symbols (${imports.size})") }
                        items(imports.take(250)) { sym ->
                            Surface(color = CarbonSurface, shape = MaterialTheme.shapes.small, border = BorderStroke(1.dp, SlateBorder)) {
                                Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(sym.name, style = MaterialTheme.typography.labelMedium, color = SteelCyan, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(sym.type, style = MaterialTheme.typography.labelSmall, color = DimSteel)
                                }
                            }
                        }
                    }
                }
            }
            2 -> {
                if (elfResult.disassembly.isEmpty()) {
                    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Text(
                            elfResult.limitations.firstOrNull() ?: "No ARM64 .text disassembly available for this architecture.",
                            color = AshGray
                        )
                    }
                } else {
                    val disasmText = remember(elfResult.disassembly) {
                        elfResult.disassembly.joinToString("\n") { ins ->
                            val base = "%08x:  %s   %-8s %s".format(ins.address, ins.rawWordHex, ins.mnemonic, ins.operands)
                            if (ins.annotation != null) "$base  ; ${ins.annotation}" else base
                        }
                    }
                    Box(Modifier.fillMaxSize().padding(12.dp)) {
                        CodeViewerPanel(
                            code = disasmText,
                            language = CodeLanguage.ASM,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
            3 -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    item { SectionHeader("Extracted ELF Strings (${elfResult.strings.size})") }
                    items(elfResult.strings.take(250)) { s ->
                        Surface(color = CarbonSurface, shape = MaterialTheme.shapes.small, border = BorderStroke(1.dp, SlateBorder)) {
                            Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(s.value, style = MaterialTheme.typography.labelMedium, color = BoneWhite, modifier = Modifier.weight(1f))
                                Text("${s.sectionName}@0x${s.offset.toString(16)}", style = MaterialTheme.typography.labelSmall, color = DimSteel)
                            }
                        }
                    }
                    item { SectionHeader("Relocations (${elfResult.relocations.size})") }
                    items(elfResult.relocations.take(200)) { rel ->
                        Surface(color = CarbonSurface, shape = MaterialTheme.shapes.small, border = BorderStroke(1.dp, SlateBorder)) {
                            Column(Modifier.fillMaxWidth().padding(10.dp)) {
                                Text(rel.symbolName, style = MaterialTheme.typography.labelLarge, color = SteelCyan)
                                Text("${rel.typeName} @ 0x${rel.offset.toString(16)}", style = MaterialTheme.typography.labelSmall, color = DimSteel)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SearchScreen(
    workspace: ActiveWorkspace?,
    query: String,
    scope: SearchScope,
    results: List<SearchResultItem>,
    xrefQuery: String,
    xrefResults: List<CrossReference>,
    isSearchingXrefs: Boolean,
    onPickApk: () -> Unit,
    onQueryChange: (String, SearchScope) -> Unit,
    onRunXref: (String) -> Unit,
    onOpenClass: (String) -> Unit,
    onOpenManifest: () -> Unit,
    onOpenNative: (String) -> Unit
) {
    if (workspace == null) {
        EmptyWorkspaceCard("No Active Workspace", "Import an APK to search classes, strings, URLs, manifest components, resources, and cross-references.", "Open APK", Icons.Default.Search, onPickApk)
        return
    }
    var modeTab by remember { mutableIntStateOf(0) }
    var xrefInput by remember(xrefQuery) { mutableStateOf(xrefQuery) }

    Column(modifier = Modifier.fillMaxSize()) {
        TabRow(
            selectedTabIndex = modeTab,
            containerColor = CarbonSurface,
            contentColor = MutedGold,
            indicator = { positions ->
                TabRowDefaults.SecondaryIndicator(
                    modifier = Modifier.tabIndicatorOffset(positions[modeTab]),
                    color = MutedGold
                )
            }
        ) {
            Tab(selected = modeTab == 0, onClick = { modeTab = 0 }, text = { Text("Global Search") })
            Tab(selected = modeTab == 1, onClick = { modeTab = 1 }, text = { Text("Cross-References") })
        }

        if (modeTab == 0) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { onQueryChange(it, scope) },
                    placeholder = { Text("Search classes, URLs, strings, permissions, symbols...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = MutedGold) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("global_search_input")
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(SearchScope.entries) { sc ->
                        FilterChip(
                            selected = scope == sc,
                            onClick = { onQueryChange(query, sc) },
                            label = { Text(sc.label) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = DeepGoldContainer, selectedLabelColor = ChampagneGold)
                        )
                    }
                }
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(results) { item ->
                    Surface(
                        color = CarbonSurface,
                        shape = MaterialTheme.shapes.small,
                        border = BorderStroke(1.dp, SlateBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                when (item.scope) {
                                    SearchScope.CLASSES -> onOpenClass(item.targetId)
                                    SearchScope.MANIFEST -> onOpenManifest()
                                    SearchScope.NATIVE -> onOpenNative(item.targetId)
                                    SearchScope.STRINGS -> {
                                        modeTab = 1
                                        xrefInput = item.targetId.take(40)
                                        onRunXref(xrefInput)
                                    }
                                    else -> Unit
                                }
                            }
                    ) {
                        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(item.title, style = MaterialTheme.typography.labelLarge, color = BoneWhite, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(item.subtitle, style = MaterialTheme.typography.labelSmall, color = AshGray, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            BadgeChip(item.badge, MutedGold, DeepGoldContainer)
                        }
                    }
                }
            }
        } else {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = xrefInput,
                    onValueChange = { xrefInput = it },
                    placeholder = { Text("Class, method, field, or string to trace...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("xref_search_input")
                )
                Button(
                    onClick = { onRunXref(xrefInput) },
                    colors = ButtonDefaults.buttonColors(containerColor = MutedGold, contentColor = ObsidianBlack),
                    modifier = Modifier.fillMaxWidth().testTag("xref_run_button")
                ) {
                    Icon(Icons.Default.AccountTree, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Find Usages Across DEX", fontWeight = FontWeight.SemiBold)
                }
            }
            if (isSearchingXrefs) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = MutedGold)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(xrefResults) { xref ->
                        Surface(color = CarbonSurface, shape = MaterialTheme.shapes.small, border = BorderStroke(1.dp, SlateBorder)) {
                            Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    BadgeChip(xref.kind.label.uppercase(), MutedGold, DeepGoldContainer)
                                    Text(xref.sourceClass, style = MaterialTheme.typography.labelLarge, color = BoneWhite)
                                }
                                Text("Method: ${xref.sourceMethod}", style = MaterialTheme.typography.labelSmall, color = SteelCyan)
                                Text(xref.detail, style = MaterialTheme.typography.labelSmall, color = AshGray)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ReportsScreen(
    workspace: ActiveWorkspace?,
    onPickApk: () -> Unit,
    onExportMarkdown: () -> Unit,
    onExportJson: () -> Unit,
    onShareReport: (String) -> Unit
) {
    if (workspace == null) {
        EmptyWorkspaceCard("No Report Generated", "Analyze an APK to generate a comprehensive local Markdown & JSON report.", "Open APK", Icons.Default.FindInPage, onPickApk)
        return
    }
    var showJson by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionHeader(
            title = "Analysis Report",
            subtitle = "Generated ${workspace.report.generatedAtIso}"
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            FilterChip(
                selected = !showJson,
                onClick = { showJson = false },
                label = { Text("Markdown") },
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = DeepGoldContainer, selectedLabelColor = ChampagneGold)
            )
            FilterChip(
                selected = showJson,
                onClick = { showJson = true },
                label = { Text("JSON") },
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = DeepGoldContainer, selectedLabelColor = ChampagneGold)
            )
            Spacer(Modifier.weight(1f))
            OutlinedButton(onClick = { if (showJson) onExportJson() else onExportMarkdown() }) {
                Icon(Icons.Default.Download, contentDescription = "Save report", tint = MutedGold, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Save", color = MutedGold)
            }
            OutlinedButton(onClick = { onShareReport(if (showJson) workspace.report.jsonReport else workspace.report.markdownReport) }) {
                Icon(Icons.Default.Share, contentDescription = "Share report", tint = BoneWhite, modifier = Modifier.size(18.dp))
            }
        }

        CodeViewerPanel(
            code = if (showJson) workspace.report.jsonReport else workspace.report.markdownReport,
            language = if (showJson) CodeLanguage.JAVA else CodeLanguage.XML,
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Composable
fun SettingsScreen(
    settings: AnalysisSettings,
    cacheSizeBytes: Long,
    onUpdateSettings: ((AnalysisSettings) -> AnalysisSettings) -> Unit,
    onClearAllCache: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionHeader(
                title = "Workstation Settings",
                subtitle = "Bounded memory limits, decompiler defaults, and local storage"
            )
        }

        item {
            Surface(color = CarbonSurface, shape = MaterialTheme.shapes.medium, border = BorderStroke(1.dp, SlateBorder)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Max APK Import Limit: ${settings.maxApkSizeMb} MB", style = MaterialTheme.typography.titleSmall, color = BoneWhite)
                    Slider(
                        value = settings.maxApkSizeMb.toFloat(),
                        onValueChange = { v -> onUpdateSettings { it.copy(maxApkSizeMb = v.toInt()) } },
                        valueRange = 50f..600f,
                        colors = SliderDefaults.colors(thumbColor = MutedGold, activeTrackColor = MutedGold)
                    )

                    Text("Max Decompiled Methods / Class: ${settings.maxDecompileMethodsPerClass}", style = MaterialTheme.typography.titleSmall, color = BoneWhite)
                    Slider(
                        value = settings.maxDecompileMethodsPerClass.toFloat(),
                        onValueChange = { v -> onUpdateSettings { it.copy(maxDecompileMethodsPerClass = v.toInt()) } },
                        valueRange = 50f..600f,
                        colors = SliderDefaults.colors(thumbColor = MutedGold, activeTrackColor = MutedGold)
                    )

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Default to Smali View", style = MaterialTheme.typography.titleSmall, color = BoneWhite)
                            Text("Open classes in raw Smali instead of Java IR", style = MaterialTheme.typography.bodySmall, color = AshGray)
                        }
                        Switch(
                            checked = settings.showSmaliByDefault,
                            onCheckedChange = { c -> onUpdateSettings { it.copy(showSmaliByDefault = c) } },
                            colors = SwitchDefaults.colors(checkedThumbColor = ObsidianBlack, checkedTrackColor = MutedGold)
                        )
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Resolve Resource IDs in Code", style = MaterialTheme.typography.titleSmall, color = BoneWhite)
                            Text("Annotate 0x7f... constants with @type/name from ARSC", style = MaterialTheme.typography.bodySmall, color = AshGray)
                        }
                        Switch(
                            checked = settings.resolveResourceIdsInCode,
                            onCheckedChange = { c -> onUpdateSettings { it.copy(resolveResourceIdsInCode = c) } },
                            colors = SwitchDefaults.colors(checkedThumbColor = ObsidianBlack, checkedTrackColor = MutedGold)
                        )
                    }
                }
            }
        }

        item {
            Surface(color = CarbonSurface, shape = MaterialTheme.shapes.medium, border = BorderStroke(1.dp, CrimsonAlert.copy(alpha = 0.45f))) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Local Sandbox & Cache", style = MaterialTheme.typography.titleSmall, color = BoneWhite)
                    Text("Current cached APK storage: ${formatCompactBytes(cacheSizeBytes)}", style = MaterialTheme.typography.bodySmall, color = AshGray)
                    OutlinedButton(
                        onClick = onClearAllCache,
                        border = BorderStroke(1.dp, CrimsonAlert),
                        modifier = Modifier.fillMaxWidth().testTag("clear_cache_button")
                    ) {
                        Icon(Icons.Default.DeleteSweep, contentDescription = null, tint = CrimsonAlert)
                        Spacer(Modifier.width(8.dp))
                        Text("Delete All Projects & Caches", color = CrimsonAlert)
                    }
                }
            }
        }
    }
}
