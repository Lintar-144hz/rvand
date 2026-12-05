package com.example.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ui.components.EntryPreviewDialog
import com.example.ui.navigation.WorkstationRoute
import com.example.ui.screens.ApkExplorerScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.DexExplorerScreen
import com.example.ui.screens.FileEditorScreen
import com.example.ui.screens.ManifestInspectorScreen
import com.example.ui.screens.NativeAnalyzerScreen
import com.example.ui.screens.OpenApkScreen
import com.example.ui.screens.ProjectsScreen
import com.example.ui.screens.RebuildWorkspaceScreen
import com.example.ui.screens.ReportsScreen
import com.example.ui.screens.ResourceExplorerScreen
import com.example.ui.screens.SearchScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SourceViewerScreen
import com.example.ui.theme.AshGray
import com.example.ui.theme.BoneWhite
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.DeepGoldContainer
import com.example.ui.theme.DimSteel
import com.example.ui.theme.MutedGold
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SlateBorder
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReverseLabApp(viewModel: MainViewModel = viewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val savedProjects by viewModel.savedProjects.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: WorkstationRoute.DASHBOARD.route
    val currentTitle = WorkstationRoute.entries.firstOrNull { it.route == currentRoute }?.label ?: "Reverse Lab"

    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current

    fun navigateTo(route: WorkstationRoute) {
        if (currentRoute != route.route) {
            navController.navigate(route.route) {
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    val openApkLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            navigateTo(WorkstationRoute.OPEN_APK)
            viewModel.importApkFromUri(uri) {
                navigateTo(WorkstationRoute.DASHBOARD)
            }
        }
    }

    val saveMarkdownLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/markdown")
    ) { uri ->
        if (uri != null) viewModel.exportReportToUri(uri, asJson = false)
    }

    val saveJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) viewModel.exportReportToUri(uri, asJson = true)
    }

    val saveRebuiltApkLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/vnd.android.package-archive")
    ) { uri ->
        if (uri != null) viewModel.exportRebuiltApkToUri(uri)
    }

    val launchApkPicker = {
        openApkLauncher.launch(
            arrayOf(
                "application/vnd.android.package-archive",
                "application/octet-stream",
                "*/*"
            )
        )
    }

    LaunchedEffect(uiState.errorMessage, uiState.statusMessage) {
        val msg = uiState.errorMessage ?: uiState.statusMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearMessages()
        }
    }

    BackHandler(enabled = drawerState.isOpen) {
        scope.launch { drawerState.close() }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = CarbonSurface,
                drawerContentColor = BoneWhite,
                modifier = Modifier.width(290.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 12.dp)
                ) {
                    Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                        Text("REVERSE LAB", style = MaterialTheme.typography.headlineSmall, color = MutedGold)
                        Text(
                            text = uiState.workspace?.manifest?.packageName ?: "No active APK",
                            style = MaterialTheme.typography.labelSmall,
                            color = AshGray,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    HorizontalDivider(color = SlateBorder, modifier = Modifier.padding(vertical = 8.dp))

                    WorkstationRoute.entries.forEach { dest ->
                        val selected = currentRoute == dest.route
                        NavigationDrawerItem(
                            icon = { Icon(dest.icon, contentDescription = dest.label) },
                            label = { Text(dest.label) },
                            selected = selected,
                            onClick = {
                                scope.launch { drawerState.close() }
                                navigateTo(dest)
                            },
                            colors = NavigationDrawerItemDefaults.colors(
                                selectedContainerColor = DeepGoldContainer,
                                selectedIconColor = MutedGold,
                                selectedTextColor = ChampagneGold,
                                unselectedIconColor = AshGray,
                                unselectedTextColor = BoneWhite
                            ),
                            modifier = Modifier
                                .padding(horizontal = 12.dp, vertical = 2.dp)
                                .testTag("drawer_nav_${dest.route}")
                        )
                    }
                }
            }
        }
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize().background(ObsidianBlack)) {
            val useRail = maxWidth >= 600.dp

            Scaffold(
                containerColor = ObsidianBlack,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                contentWindowInsets = WindowInsets.navigationBars,
                topBar = {
                    Column {
                        TopAppBar(
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = CarbonSurface,
                                titleContentColor = BoneWhite
                            ),
                            navigationIcon = {
                                IconButton(
                                    onClick = { scope.launch { drawerState.open() } },
                                    modifier = Modifier.testTag("open_drawer_button")
                                ) {
                                    Icon(Icons.Default.Menu, contentDescription = "Open workstation menu", tint = MutedGold)
                                }
                            },
                            title = {
                                Column {
                                    Text(currentTitle, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                                    val sub = uiState.workspace?.metadata?.displayName
                                    if (sub != null) {
                                        Text(sub, style = MaterialTheme.typography.labelSmall, color = DimSteel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            },
                            actions = {
                                IconButton(
                                    onClick = { navigateTo(WorkstationRoute.SEARCH) },
                                    modifier = Modifier.testTag("topbar_search_button")
                                ) {
                                    Icon(Icons.Default.Search, contentDescription = "Global Search", tint = BoneWhite)
                                }
                                IconButton(
                                    onClick = launchApkPicker,
                                    modifier = Modifier.testTag("topbar_open_apk_button")
                                ) {
                                    Icon(Icons.Default.UploadFile, contentDescription = "Open APK", tint = MutedGold)
                                }
                            }
                        )
                        if (uiState.progress.isRunning) {
                            LinearProgressIndicator(
                                progress = { uiState.progress.fraction.coerceIn(0f, 1f) },
                                color = MutedGold,
                                trackColor = SlateBorder,
                                modifier = Modifier.fillMaxWidth().height(3.dp)
                            )
                        }
                    }
                },
                bottomBar = {
                    if (!useRail) {
                        NavigationBar(
                            containerColor = CarbonSurface,
                            windowInsets = WindowInsets.navigationBars
                        ) {
                            WorkstationRoute.PRIMARY_BAR_ROUTES.forEach { dest ->
                                val selected = currentRoute == dest.route
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateTo(dest) },
                                    icon = { Icon(dest.icon, contentDescription = dest.label) },
                                    label = { Text(dest.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MutedGold,
                                        selectedTextColor = ChampagneGold,
                                        indicatorColor = DeepGoldContainer,
                                        unselectedIconColor = AshGray,
                                        unselectedTextColor = AshGray
                                    ),
                                    modifier = Modifier.testTag("bottom_nav_${dest.route}")
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (useRail) {
                        NavigationRail(containerColor = CarbonSurface) {
                            Spacer(Modifier.height(8.dp))
                            WorkstationRoute.PRIMARY_BAR_ROUTES.forEach { dest ->
                                val selected = currentRoute == dest.route
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { navigateTo(dest) },
                                    icon = { Icon(dest.icon, contentDescription = dest.label) },
                                    label = { Text(dest.label) },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = MutedGold,
                                        selectedTextColor = ChampagneGold,
                                        indicatorColor = DeepGoldContainer,
                                        unselectedIconColor = AshGray,
                                        unselectedTextColor = AshGray
                                    )
                                )
                            }
                        }
                    }

                    NavHost(
                        navController = navController,
                        startDestination = WorkstationRoute.DASHBOARD.route,
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    ) {
                        composable(WorkstationRoute.DASHBOARD.route) {
                            DashboardScreen(
                                workspace = uiState.workspace,
                                savedProjects = savedProjects,
                                onNavigate = ::navigateTo,
                                onPickApk = launchApkPicker,
                                onInspectSelf = {
                                    navigateTo(WorkstationRoute.OPEN_APK)
                                    viewModel.inspectSelfApk { navigateTo(WorkstationRoute.DASHBOARD) }
                                },
                                onOpenSavedProject = { proj ->
                                    viewModel.openProject(proj) { navigateTo(WorkstationRoute.DASHBOARD) }
                                }
                            )
                        }
                        composable(WorkstationRoute.OPEN_APK.route) {
                            OpenApkScreen(
                                progress = uiState.progress,
                                maxApkSizeMb = settings.maxApkSizeMb,
                                onPickApk = launchApkPicker,
                                onInspectSelf = {
                                    viewModel.inspectSelfApk { navigateTo(WorkstationRoute.DASHBOARD) }
                                },
                                onCancel = viewModel::cancelActiveAnalysis
                            )
                        }
                        composable(WorkstationRoute.PROJECTS.route) {
                            ProjectsScreen(
                                projects = savedProjects,
                                activeProjectId = uiState.workspace?.metadata?.projectId,
                                onOpenProject = { proj ->
                                    viewModel.openProject(proj) { navigateTo(WorkstationRoute.DASHBOARD) }
                                },
                                onDeleteProject = viewModel::deleteProject,
                                onPickApk = launchApkPicker
                            )
                        }
                        composable(WorkstationRoute.APK_EXPLORER.route) {
                            ApkExplorerScreen(
                                workspace = uiState.workspace,
                                onPickApk = launchApkPicker,
                                onPreviewEntry = viewModel::previewEntry
                            )
                        }
                        composable(WorkstationRoute.DEX_EXPLORER.route) {
                            DexExplorerScreen(
                                workspace = uiState.workspace,
                                onPickApk = launchApkPicker,
                                onSelectClass = { desc ->
                                    viewModel.openClassSource(desc)
                                    navigateTo(WorkstationRoute.SOURCE_VIEWER)
                                }
                            )
                        }
                        composable(WorkstationRoute.SOURCE_VIEWER.route) {
                            SourceViewerScreen(
                                decompiled = uiState.decompiledClass,
                                isLoading = uiState.isDecompilingClass,
                                defaultShowSmali = settings.showSmaliByDefault,
                                preferredTab = uiState.sourcePreferredTab,
                                scrollToLine = uiState.sourceScrollToLine,
                                editedDocs = uiState.editedDocs,
                                xrefResults = uiState.xrefResults,
                                isSearchingXrefs = uiState.isSearchingXrefs,
                                onPickClass = { navigateTo(WorkstationRoute.DEX_EXPLORER) },
                                onFindXrefs = viewModel::runCrossReferenceSearch,
                                onNavigateToClassByName = { fullName ->
                                    val match = uiState.workspace?.dexIndex?.classes?.firstOrNull { it.fullName == fullName }
                                    if (match != null) {
                                        viewModel.openClassSource(match.descriptor)
                                    }
                                },
                                onValidateSmali = { txt ->
                                    viewModel.validateEditorContent(
                                        kind = com.example.model.EditableFileKind.SMALI,
                                        content = txt,
                                        isBinaryCompiledResource = false
                                    )
                                },
                                onSaveSmaliEdit = viewModel::saveSmaliEdit,
                                onDiscardSmaliEdit = viewModel::discardWorkspaceEdit,
                                onGoToRebuild = { navigateTo(WorkstationRoute.REBUILD) }
                            )
                        }
                        composable(WorkstationRoute.FILE_EDITOR.route) {
                            FileEditorScreen(
                                workspace = uiState.workspace,
                                document = uiState.activeEditorDoc,
                                scrollToLine = uiState.editorScrollToLine,
                                onBrowseResources = { navigateTo(WorkstationRoute.RESOURCE_EXPLORER) },
                                onValidateContent = viewModel::validateEditorContent,
                                onSaveDocument = viewModel::saveFileDocumentEdit,
                                onDiscardEdit = viewModel::discardWorkspaceEdit,
                                onGoToRebuild = { navigateTo(WorkstationRoute.REBUILD) }
                            )
                        }
                        composable(WorkstationRoute.MANIFEST_INSPECTOR.route) {
                            ManifestInspectorScreen(
                                workspace = uiState.workspace,
                                onPickApk = launchApkPicker,
                                onOpenManifestInEditor = {
                                    viewModel.openEntryInCodeEditor("AndroidManifest.xml") {
                                        navigateTo(WorkstationRoute.FILE_EDITOR)
                                    }
                                }
                            )
                        }
                        composable(WorkstationRoute.RESOURCE_EXPLORER.route) {
                            ResourceExplorerScreen(
                                workspace = uiState.workspace,
                                onPickApk = launchApkPicker,
                                onPreviewEntry = viewModel::previewEntry
                            )
                        }
                        composable(WorkstationRoute.NATIVE_ANALYZER.route) {
                            NativeAnalyzerScreen(
                                workspace = uiState.workspace,
                                selectedElfPath = uiState.selectedElfPath,
                                elfResult = uiState.activeElfResult,
                                isAnalyzing = uiState.isAnalyzingElf,
                                onPickApk = launchApkPicker,
                                onSelectElf = viewModel::selectElfLibrary
                            )
                        }
                        composable(WorkstationRoute.SEARCH.route) {
                            SearchScreen(
                                workspace = uiState.workspace,
                                query = uiState.globalSearchQuery,
                                caseSensitive = uiState.globalSearchCaseSensitive,
                                useRegex = uiState.globalSearchUseRegex,
                                fileTypeFilter = uiState.globalSearchFileType,
                                results = uiState.globalSearchResults,
                                isSearchingGlobal = uiState.isSearchingGlobal,
                                searchError = uiState.globalSearchError,
                                xrefQuery = uiState.xrefQuery,
                                xrefResults = uiState.xrefResults,
                                isSearchingXrefs = uiState.isSearchingXrefs,
                                onPickApk = launchApkPicker,
                                onSearchOptionsChange = viewModel::updateGlobalCodeSearch,
                                onOpenCodeMatch = { match ->
                                    viewModel.openCodeSearchMatch(
                                        match = match,
                                        onOpenSourceViewer = { navigateTo(WorkstationRoute.SOURCE_VIEWER) },
                                        onOpenFileEditor = { navigateTo(WorkstationRoute.FILE_EDITOR) }
                                    )
                                },
                                onRunXref = viewModel::runCrossReferenceSearch
                            )
                        }
                        composable(WorkstationRoute.REBUILD.route) {
                            RebuildWorkspaceScreen(
                                workspace = uiState.workspace,
                                modifiedDocs = uiState.editedDocs,
                                isRebuilding = uiState.isRebuildingApk,
                                rebuildResult = uiState.rebuildResult,
                                onPickApk = launchApkPicker,
                                onOpenEditedDoc = { doc ->
                                    if (doc.classDescriptor != null) {
                                        viewModel.openClassSource(doc.classDescriptor, SourceViewerTab.SMALI)
                                        navigateTo(WorkstationRoute.SOURCE_VIEWER)
                                    } else {
                                        viewModel.openEntryInCodeEditor(doc.displayPath) {
                                            navigateTo(WorkstationRoute.FILE_EDITOR)
                                        }
                                    }
                                },
                                onDiscardEdit = viewModel::discardWorkspaceEdit,
                                onTriggerRebuild = viewModel::triggerApkRebuild,
                                onExportRebuiltApk = {
                                    val base = uiState.workspace?.metadata?.displayName?.removeSuffix(".apk") ?: "app"
                                    saveRebuiltApkLauncher.launch("${base}-rebuilt-signed.apk")
                                },
                                onInspectRebuiltApk = { apkPath ->
                                    viewModel.inspectRebuiltApkFile(apkPath) {
                                        navigateTo(WorkstationRoute.DASHBOARD)
                                    }
                                }
                            )
                        }
                        composable(WorkstationRoute.REPORTS.route) {
                            ReportsScreen(
                                workspace = uiState.workspace,
                                onPickApk = launchApkPicker,
                                onExportMarkdown = { saveMarkdownLauncher.launch("reverse-lab-report.md") },
                                onExportJson = { saveJsonLauncher.launch("reverse-lab-report.json") },
                                onShareReport = { text ->
                                    val send = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_SUBJECT, "Reverse Lab Analysis Report")
                                        putExtra(Intent.EXTRA_TEXT, text)
                                    }
                                    context.startActivity(Intent.createChooser(send, "Share Report"))
                                }
                            )
                        }
                        composable(WorkstationRoute.SETTINGS.route) {
                            SettingsScreen(
                                settings = settings,
                                cacheSizeBytes = uiState.cacheSizeBytes,
                                onUpdateSettings = viewModel::updateSettings,
                                onClearAllCache = viewModel::clearAllProjectsAndCache
                            )
                        }
                    }
                }
            }
        }
    }

    val previewTitle = uiState.previewTitle
    val previewContent = uiState.previewContent
    if (previewTitle != null && previewContent != null) {
        EntryPreviewDialog(
            title = previewTitle,
            content = previewContent,
            onDismiss = viewModel::dismissPreview,
            onOpenInEditor = {
                viewModel.openEntryInCodeEditor(previewTitle) {
                    navigateTo(WorkstationRoute.FILE_EDITOR)
                }
            }
        )
    }
}
