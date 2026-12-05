package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.SettingsRepository
import com.example.data.db.ProjectEntity
import com.example.data.db.ProjectRepository
import com.example.data.db.ReverseLabDatabase
import com.example.engine.ActiveWorkspace
import com.example.engine.ResourcePreviewContent
import com.example.engine.ReverseLabOrchestrator
import com.example.engine.apk.ApkImporter
import com.example.engine.apk.ApkStructureParser
import com.example.engine.manifest.BinaryXmlDecoder
import com.example.engine.rebuild.ApkRebuildEngine
import com.example.engine.rebuild.LocalSigningKeyManager
import com.example.engine.rebuild.SmaliCompiler
import com.example.engine.rebuild.WorkspaceEditStore
import com.example.engine.search.GlobalCodeSearchEngine
import com.example.engine.search.GlobalCodeSearchOptions
import com.example.model.AnalysisProgress
import com.example.model.AnalysisSettings
import com.example.model.ApkRebuildResult
import com.example.model.CodeSearchFileType
import com.example.model.CodeSearchMatch
import com.example.model.CrossReference
import com.example.model.DecompiledClassResult
import com.example.model.EditableFileKind
import com.example.model.ElfAnalysisResult
import com.example.model.SearchResultItem
import com.example.model.SearchScope
import com.example.model.SmaliValidationResult
import com.example.model.WorkspaceFileDocument
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class SourceViewerTab { JAVA_IR, SMALI, XREFS }

data class WorkstationUiState(
    val workspace: ActiveWorkspace? = null,
    val progress: AnalysisProgress = AnalysisProgress(),
    val selectedClassDescriptor: String? = null,
    val decompiledClass: DecompiledClassResult? = null,
    val isDecompilingClass: Boolean = false,
    val sourcePreferredTab: SourceViewerTab? = null,
    val sourceScrollToLine: Int? = null,
    val selectedElfPath: String? = null,
    val activeElfResult: ElfAnalysisResult? = null,
    val isAnalyzingElf: Boolean = false,
    val previewTitle: String? = null,
    val previewContent: ResourcePreviewContent? = null,
    val searchQuery: String = "",
    val searchScope: SearchScope = SearchScope.ALL,
    val searchResults: List<SearchResultItem> = emptyList(),
    val globalSearchQuery: String = "",
    val globalSearchCaseSensitive: Boolean = false,
    val globalSearchUseRegex: Boolean = false,
    val globalSearchFileType: CodeSearchFileType = CodeSearchFileType.ALL,
    val globalSearchResults: List<CodeSearchMatch> = emptyList(),
    val isSearchingGlobal: Boolean = false,
    val globalSearchError: String? = null,
    val xrefQuery: String = "",
    val xrefResults: List<CrossReference> = emptyList(),
    val isSearchingXrefs: Boolean = false,
    val editedDocs: Map<String, WorkspaceFileDocument> = emptyMap(),
    val activeEditorDoc: WorkspaceFileDocument? = null,
    val editorScrollToLine: Int? = null,
    val isRebuildingApk: Boolean = false,
    val rebuildResult: ApkRebuildResult? = null,
    val cacheSizeBytes: Long = 0L,
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val projectsRootDir = File(application.filesDir, "projects").apply { mkdirs() }
    private val signingDir = File(application.filesDir, "signing").apply { mkdirs() }
    private val database = ReverseLabDatabase.getInstance(application)
    private val projectRepository = ProjectRepository(database.projectDao(), projectsRootDir)
    private val settingsRepository = SettingsRepository(application)
    private val orchestrator = ReverseLabOrchestrator(
        projectRepository = projectRepository,
        importer = ApkImporter(projectsRootDir)
    )
    private val structureParser = ApkStructureParser()
    private val xmlDecoder = BinaryXmlDecoder()
    private val smaliCompiler = SmaliCompiler()
    private val editStore = WorkspaceEditStore(projectsRootDir, smaliCompiler)
    private val signingKeyManager = LocalSigningKeyManager(signingDir)
    private val globalCodeSearchEngine = GlobalCodeSearchEngine(
        dexEngine = orchestrator.dexEngine,
        structureParser = structureParser,
        xmlDecoder = xmlDecoder
    )
    private val apkRebuildEngine = ApkRebuildEngine(
        dexEngine = orchestrator.dexEngine,
        smaliCompiler = smaliCompiler,
        editStore = editStore,
        signingKeyManager = signingKeyManager
    )

    val savedProjects: StateFlow<List<ProjectEntity>> = projectRepository.allProjects
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val settings: StateFlow<AnalysisSettings> = settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AnalysisSettings())

    private val _uiState = MutableStateFlow(WorkstationUiState())
    val uiState: StateFlow<WorkstationUiState> = _uiState.asStateFlow()

    private var activeAnalysisJob: Job? = null
    private var globalSearchJob: Job? = null

    init {
        refreshCacheSize()
    }

    fun importApkFromUri(uri: Uri, onComplete: () -> Unit = {}) {
        startAnalysisJob(onComplete) {
            orchestrator.importAndAnalyzeUri(
                contentResolver = getApplication<Application>().contentResolver,
                uri = uri,
                settings = settings.value
            ) { prog ->
                _uiState.update { it.copy(progress = prog) }
            }
        }
    }

    fun inspectSelfApk(onComplete: () -> Unit = {}) {
        val selfPath = getApplication<Application>().applicationInfo.sourceDir
        if (selfPath.isNullOrBlank()) {
            _uiState.update { it.copy(errorMessage = "Unable to locate application APK path.") }
            return
        }
        startAnalysisJob(onComplete) {
            orchestrator.importAndAnalyzeLocalFile(
                sourceFile = File(selfPath),
                displayName = "reverse-lab-self.apk",
                settings = settings.value
            ) { prog ->
                _uiState.update { it.copy(progress = prog) }
            }
        }
    }

    fun inspectRebuiltApkFile(apkPath: String, onComplete: () -> Unit = {}) {
        val file = File(apkPath)
        if (!file.exists()) {
            _uiState.update { it.copy(errorMessage = "Rebuilt APK file not found on disk.") }
            return
        }
        startAnalysisJob(onComplete) {
            orchestrator.importAndAnalyzeLocalFile(
                sourceFile = file,
                displayName = file.name,
                settings = settings.value
            ) { prog ->
                _uiState.update { it.copy(progress = prog) }
            }
        }
    }

    fun openProject(entity: ProjectEntity, onComplete: () -> Unit = {}) {
        startAnalysisJob(onComplete) {
            orchestrator.openSavedProject(
                entity = entity,
                settings = settings.value
            ) { prog ->
                _uiState.update { it.copy(progress = prog) }
            }
        }
    }

    private fun startAnalysisJob(onComplete: () -> Unit, block: suspend () -> ActiveWorkspace) {
        activeAnalysisJob?.cancel()
        globalSearchJob?.cancel()
        activeAnalysisJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    errorMessage = null,
                    statusMessage = null,
                    progress = AnalysisProgress(true, "Starting Engine", "Initializing pipeline...", 0.05f)
                )
            }
            try {
                val result = block()
                val loadedEdits = withContext(Dispatchers.IO) {
                    editStore.loadProjectEdits(result.metadata.projectId)
                }
                val firstClass = result.dexIndex?.classes?.firstOrNull()?.descriptor
                val firstElfPath = result.elfResults.keys.firstOrNull()
                    ?: result.metadata.nativeLibPaths.firstOrNull()
                val firstElf = firstElfPath?.let { result.elfResults[it] }

                _uiState.update {
                    it.copy(
                        workspace = result,
                        progress = AnalysisProgress(false, "Ready", result.metadata.displayName, 1f),
                        selectedClassDescriptor = firstClass,
                        decompiledClass = null,
                        sourcePreferredTab = null,
                        sourceScrollToLine = null,
                        selectedElfPath = firstElfPath,
                        activeElfResult = firstElf,
                        searchResults = emptyList(),
                        globalSearchResults = emptyList(),
                        globalSearchError = null,
                        xrefResults = emptyList(),
                        editedDocs = loadedEdits,
                        activeEditorDoc = null,
                        editorScrollToLine = null,
                        rebuildResult = null,
                        statusMessage = "Analyzed ${result.metadata.displayName}"
                    )
                }
                if (firstClass != null) {
                    openClassSource(firstClass)
                }
                refreshCacheSize()
                onComplete()
            } catch (_: CancellationException) {
                _uiState.update {
                    it.copy(
                        progress = AnalysisProgress(),
                        statusMessage = "Analysis cancelled."
                    )
                }
            } catch (oom: OutOfMemoryError) {
                orchestrator.dexEngine.clearLoadedDexCache()
                _uiState.update {
                    it.copy(
                        progress = AnalysisProgress(),
                        errorMessage = "Out of memory while analyzing APK. Lower max APK size or method limits in Settings."
                    )
                }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        progress = AnalysisProgress(),
                        errorMessage = t.message ?: "Failed to analyze APK."
                    )
                }
            }
        }
    }

    fun cancelActiveAnalysis() {
        activeAnalysisJob?.cancel()
        activeAnalysisJob = null
        _uiState.update { it.copy(progress = AnalysisProgress(), statusMessage = "Analysis cancelled.") }
    }

    fun openClassSource(
        descriptor: String,
        preferredTab: SourceViewerTab? = null,
        scrollToLine: Int? = null
    ) {
        val ws = _uiState.value.workspace ?: return
        _uiState.update {
            it.copy(
                selectedClassDescriptor = descriptor,
                isDecompilingClass = true,
                sourcePreferredTab = preferredTab,
                sourceScrollToLine = scrollToLine
            )
        }
        viewModelScope.launch {
            try {
                val result = orchestrator.getOrDecompileClass(
                    descriptor = descriptor,
                    arsc = ws.arscSummary,
                    settings = settings.value
                )
                _uiState.update {
                    it.copy(
                        decompiledClass = result,
                        isDecompilingClass = false
                    )
                }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isDecompilingClass = false,
                        errorMessage = "Decompilation failed: ${t.message}"
                    )
                }
            }
        }
    }

    fun saveSmaliEdit(decompiled: DecompiledClassResult, updatedSmali: String) {
        val ws = _uiState.value.workspace ?: return
        val fileKey = "smali:${decompiled.descriptor}"
        val doc = WorkspaceFileDocument(
            fileKey = fileKey,
            displayPath = "${decompiled.dexFileName}/${decompiled.fullName.replace('.', '/')}.smali",
            kind = EditableFileKind.SMALI,
            classDescriptor = decompiled.descriptor,
            dexFileName = decompiled.dexFileName,
            originalContent = decompiled.smaliSource,
            savedContent = updatedSmali,
            isBinaryCompiledResource = false
        )
        persistWorkspaceDocument(ws.metadata.projectId, doc)
    }

    fun saveFileDocumentEdit(doc: WorkspaceFileDocument, updatedContent: String) {
        val ws = _uiState.value.workspace ?: return
        val updated = doc.copy(savedContent = updatedContent)
        persistWorkspaceDocument(ws.metadata.projectId, updated)
    }

    private fun persistWorkspaceDocument(projectId: String, doc: WorkspaceFileDocument) {
        val api = _uiState.value.workspace?.manifest?.minSdk ?: 26
        val validation = editStore.validateDocumentContent(
            kind = doc.kind,
            content = doc.savedContent,
            isBinaryCompiledResource = doc.isBinaryCompiledResource,
            apiLevel = api
        )
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) { editStore.saveEdit(projectId, doc) }
            res.fold(
                onSuccess = { saved ->
                    val currentModified = editStore.getModifiedDocuments()
                    val warnNote = when {
                        validation.errors.isNotEmpty() -> " Saved with syntax errors (${validation.errors.first()})."
                        validation.warnings.isNotEmpty() -> " Saved with warning: ${validation.warnings.first()}"
                        else -> " Saved to workspace."
                    }
                    _uiState.update { state ->
                        state.copy(
                            editedDocs = currentModified,
                            activeEditorDoc = if (state.activeEditorDoc?.fileKey == saved.fileKey) saved else state.activeEditorDoc,
                            statusMessage = "${saved.displayPath}:$warnNote"
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "Unable to save file.") }
                }
            )
        }
    }

    fun discardWorkspaceEdit(fileKey: String) {
        val ws = _uiState.value.workspace ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                editStore.discardEdit(ws.metadata.projectId, fileKey)
            }
            val remaining = editStore.getModifiedDocuments()
            _uiState.update { state ->
                val resetActive = state.activeEditorDoc?.let { active ->
                    if (active.fileKey == fileKey) active.copy(savedContent = active.originalContent) else active
                }
                state.copy(
                    editedDocs = remaining,
                    activeEditorDoc = resetActive,
                    statusMessage = "Reverted workspace edit."
                )
            }
        }
    }

    fun validateEditorContent(
        kind: EditableFileKind,
        content: String,
        isBinaryCompiledResource: Boolean
    ): SmaliValidationResult {
        val api = _uiState.value.workspace?.manifest?.minSdk ?: 26
        return editStore.validateDocumentContent(kind, content, isBinaryCompiledResource, api)
    }

    fun openEntryInCodeEditor(
        entryPath: String,
        scrollToLine: Int? = null,
        onReady: () -> Unit = {}
    ) {
        val ws = _uiState.value.workspace ?: return
        val key = if (entryPath.endsWith(".xml", true)) "xml:$entryPath" else "asset:$entryPath"
        val existing = _uiState.value.editedDocs[key]
        if (existing != null) {
            _uiState.update {
                it.copy(
                    activeEditorDoc = existing,
                    editorScrollToLine = scrollToLine,
                    previewTitle = null,
                    previewContent = null
                )
            }
            onReady()
            return
        }

        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                val apkFile = File(ws.metadata.localApkPath)
                val bytes = structureParser.readEntryBytesSafe(apkFile, entryPath, maxBytes = 2L * 1024 * 1024)
                    ?: return@withContext null
                val lower = entryPath.lowercase()
                val isXml = lower.endsWith(".xml")
                val isBinaryAxml = isXml && bytes.size >= 4 && bytes[0] == 0x03.toByte() && bytes[1] == 0x00.toByte()
                val text = if (isBinaryAxml) {
                    xmlDecoder.decodeXml(bytes, ws.arscSummary).first
                } else {
                    bytes.toString(Charsets.UTF_8)
                }
                val kind = when {
                    entryPath == "AndroidManifest.xml" -> EditableFileKind.MANIFEST_XML
                    isXml -> EditableFileKind.RESOURCE_XML
                    lower.endsWith(".json") -> EditableFileKind.JSON
                    else -> EditableFileKind.ASSET_TEXT
                }
                WorkspaceFileDocument(
                    fileKey = key,
                    displayPath = entryPath,
                    kind = kind,
                    originalContent = text,
                    savedContent = text,
                    isBinaryCompiledResource = isBinaryAxml
                )
            }
            if (loaded != null) {
                _uiState.update {
                    it.copy(
                        activeEditorDoc = loaded,
                        editorScrollToLine = scrollToLine,
                        previewTitle = null,
                        previewContent = null
                    )
                }
                onReady()
            } else {
                _uiState.update { it.copy(errorMessage = "Unable to open '$entryPath' as text in Code Editor.") }
            }
        }
    }

    fun openCodeSearchMatch(
        match: CodeSearchMatch,
        onOpenSourceViewer: () -> Unit,
        onOpenFileEditor: () -> Unit
    ) {
        when {
            match.fileKey.startsWith("smali:") && match.classDescriptor != null -> {
                openClassSource(
                    descriptor = match.classDescriptor,
                    preferredTab = SourceViewerTab.SMALI,
                    scrollToLine = match.lineNumber
                )
                onOpenSourceViewer()
            }
            match.fileKey.startsWith("java:") && match.classDescriptor != null -> {
                openClassSource(
                    descriptor = match.classDescriptor,
                    preferredTab = SourceViewerTab.JAVA_IR,
                    scrollToLine = match.lineNumber
                )
                onOpenSourceViewer()
            }
            match.fileKey.startsWith("xml:") -> {
                openEntryInCodeEditor(match.fileKey.removePrefix("xml:"), scrollToLine = match.lineNumber) {
                    onOpenFileEditor()
                }
            }
            match.fileKey.startsWith("asset:") -> {
                openEntryInCodeEditor(match.fileKey.removePrefix("asset:"), scrollToLine = match.lineNumber) {
                    onOpenFileEditor()
                }
            }
            match.fileKey.startsWith("str:") -> {
                val needle = match.fileKey.removePrefix("str:").take(60)
                runCrossReferenceSearch(needle)
            }
        }
    }

    fun updateGlobalCodeSearch(
        query: String = _uiState.value.globalSearchQuery,
        caseSensitive: Boolean = _uiState.value.globalSearchCaseSensitive,
        useRegex: Boolean = _uiState.value.globalSearchUseRegex,
        fileType: CodeSearchFileType = _uiState.value.globalSearchFileType
    ) {
        val ws = _uiState.value.workspace
        _uiState.update {
            it.copy(
                globalSearchQuery = query,
                globalSearchCaseSensitive = caseSensitive,
                globalSearchUseRegex = useRegex,
                globalSearchFileType = fileType,
                globalSearchError = null
            )
        }
        if (ws == null || query.trim().length < 2) {
            globalSearchJob?.cancel()
            _uiState.update { it.copy(globalSearchResults = emptyList(), isSearchingGlobal = false) }
            return
        }

        globalSearchJob?.cancel()
        globalSearchJob = viewModelScope.launch {
            _uiState.update { it.copy(isSearchingGlobal = true, globalSearchError = null) }
            val result = globalCodeSearchEngine.search(
                workspace = ws,
                editedDocs = _uiState.value.editedDocs,
                options = GlobalCodeSearchOptions(
                    query = query,
                    caseSensitive = caseSensitive,
                    useRegex = useRegex,
                    fileTypeFilter = fileType
                )
            )
            result.fold(
                onSuccess = { hits ->
                    _uiState.update {
                        it.copy(
                            globalSearchResults = hits,
                            isSearchingGlobal = false,
                            globalSearchError = null
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            globalSearchResults = emptyList(),
                            isSearchingGlobal = false,
                            globalSearchError = err.message
                        )
                    }
                }
            )
        }
    }

    fun triggerApkRebuild() {
        val ws = _uiState.value.workspace ?: return
        if (_uiState.value.isRebuildingApk) return
        viewModelScope.launch {
            _uiState.update { it.copy(isRebuildingApk = true, errorMessage = null) }
            try {
                val outputDir = File(projectsRootDir, "${ws.metadata.projectId}/rebuilt")
                val result = apkRebuildEngine.rebuildAndSignApk(
                    projectId = ws.metadata.projectId,
                    sourceApkFile = File(ws.metadata.localApkPath),
                    outputDir = outputDir,
                    outputBaseName = ws.metadata.displayName,
                    editedDocs = _uiState.value.editedDocs,
                    minSdkVersion = ws.manifest?.minSdk ?: 24
                )
                _uiState.update {
                    it.copy(
                        isRebuildingApk = false,
                        rebuildResult = result,
                        statusMessage = if (result.success) {
                            "Rebuilt & signed APK verified cleanly."
                        } else {
                            "APK rebuild failed validation; check build logs."
                        }
                    )
                }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isRebuildingApk = false,
                        errorMessage = "Rebuild failed: ${t.message}"
                    )
                }
            }
        }
    }

    fun exportRebuiltApkToUri(uri: Uri) {
        val path = _uiState.value.rebuildResult?.outputApkPath ?: return
        val file = File(path)
        if (!file.exists()) {
            _uiState.update { it.copy(errorMessage = "Rebuilt APK file does not exist.") }
            return
        }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openOutputStream(uri)?.use { os ->
                        file.inputStream().use { it.copyTo(os) }
                    }
                }
                _uiState.update { it.copy(statusMessage = "Exported signed APK separately from original.") }
            } catch (e: Exception) {
                _uiState.update { it.copy(errorMessage = "Export failed: ${e.message}") }
            }
        }
    }

    fun selectElfLibrary(entryPath: String) {
        val ws = _uiState.value.workspace ?: return
        _uiState.update { it.copy(selectedElfPath = entryPath, isAnalyzingElf = true) }
        viewModelScope.launch {
            try {
                val res = orchestrator.inspectElfLibrary(
                    apkFile = File(ws.metadata.localApkPath),
                    entryPath = entryPath,
                    settings = settings.value
                )
                _uiState.update { it.copy(activeElfResult = res, isAnalyzingElf = false) }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isAnalyzingElf = false,
                        errorMessage = "ELF inspection failed: ${t.message}"
                    )
                }
            }
        }
    }

    fun previewEntry(entryPath: String) {
        val ws = _uiState.value.workspace ?: return
        viewModelScope.launch {
            val content = orchestrator.previewArchiveEntry(
                apkFile = File(ws.metadata.localApkPath),
                entryPath = entryPath,
                arsc = ws.arscSummary
            )
            _uiState.update { it.copy(previewTitle = entryPath, previewContent = content) }
        }
    }

    fun dismissPreview() {
        _uiState.update { it.copy(previewTitle = null, previewContent = null) }
    }

    fun updateSearch(query: String, scope: SearchScope = _uiState.value.searchScope) {
        val ws = _uiState.value.workspace
        val results = if (ws != null) orchestrator.searchWorkspace(ws, query, scope) else emptyList()
        _uiState.update {
            it.copy(
                searchQuery = query,
                searchScope = scope,
                searchResults = results
            )
        }
    }

    fun runCrossReferenceSearch(query: String) {
        _uiState.update { it.copy(xrefQuery = query, isSearchingXrefs = true) }
        viewModelScope.launch {
            try {
                val hits = orchestrator.findCrossReferences(query)
                _uiState.update { it.copy(xrefResults = hits, isSearchingXrefs = false) }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isSearchingXrefs = false,
                        errorMessage = "Xref search failed: ${t.message}"
                    )
                }
            }
        }
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch {
            val activeId = _uiState.value.workspace?.metadata?.projectId
            projectRepository.deleteProject(projectId)
            editStore.clearProjectEdits(projectId)
            if (activeId == projectId) {
                orchestrator.dexEngine.clearLoadedDexCache()
                _uiState.update {
                    it.copy(
                        workspace = null,
                        decompiledClass = null,
                        activeElfResult = null,
                        selectedClassDescriptor = null,
                        selectedElfPath = null,
                        editedDocs = emptyMap(),
                        activeEditorDoc = null,
                        rebuildResult = null
                    )
                }
            }
            refreshCacheSize()
        }
    }

    fun clearAllProjectsAndCache() {
        viewModelScope.launch {
            orchestrator.dexEngine.clearLoadedDexCache()
            projectRepository.clearAllProjectsAndCaches()
            _uiState.update {
                it.copy(
                    workspace = null,
                    decompiledClass = null,
                    activeElfResult = null,
                    selectedClassDescriptor = null,
                    selectedElfPath = null,
                    editedDocs = emptyMap(),
                    activeEditorDoc = null,
                    rebuildResult = null,
                    statusMessage = "Cleared all analysis projects and caches."
                )
            }
            refreshCacheSize()
        }
    }

    fun updateSettings(transform: (AnalysisSettings) -> AnalysisSettings) {
        viewModelScope.launch {
            settingsRepository.updateSettings(transform)
        }
    }

    fun exportReportToUri(uri: Uri, asJson: Boolean) {
        val report = _uiState.value.workspace?.report ?: return
        viewModelScope.launch {
            try {
                val content = if (asJson) report.jsonReport else report.markdownReport
                getApplication<Application>().contentResolver.openOutputStream(uri)?.use { os ->
                    os.write(content.toByteArray(Charsets.UTF_8))
                }
                _uiState.update { it.copy(statusMessage = "Report saved locally.") }
            } catch (e: Exception) {
                _uiState.update { it.copy(errorMessage = "Failed saving report: ${e.message}") }
            }
        }
    }

    fun clearMessages() {
        _uiState.update { it.copy(statusMessage = null, errorMessage = null) }
    }

    private fun refreshCacheSize() {
        _uiState.update { it.copy(cacheSizeBytes = projectRepository.calculateCacheSizeBytes()) }
    }
}
