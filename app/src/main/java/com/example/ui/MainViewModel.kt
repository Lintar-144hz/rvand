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
import com.example.model.AnalysisProgress
import com.example.model.AnalysisSettings
import com.example.model.CrossReference
import com.example.model.DecompiledClassResult
import com.example.model.ElfAnalysisResult
import com.example.model.SearchResultItem
import com.example.model.SearchScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class WorkstationUiState(
    val workspace: ActiveWorkspace? = null,
    val progress: AnalysisProgress = AnalysisProgress(),
    val selectedClassDescriptor: String? = null,
    val decompiledClass: DecompiledClassResult? = null,
    val isDecompilingClass: Boolean = false,
    val selectedElfPath: String? = null,
    val activeElfResult: ElfAnalysisResult? = null,
    val isAnalyzingElf: Boolean = false,
    val previewTitle: String? = null,
    val previewContent: ResourcePreviewContent? = null,
    val searchQuery: String = "",
    val searchScope: SearchScope = SearchScope.ALL,
    val searchResults: List<SearchResultItem> = emptyList(),
    val xrefQuery: String = "",
    val xrefResults: List<CrossReference> = emptyList(),
    val isSearchingXrefs: Boolean = false,
    val cacheSizeBytes: Long = 0L,
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val projectsRootDir = File(application.filesDir, "projects").apply { mkdirs() }
    private val database = ReverseLabDatabase.getInstance(application)
    private val projectRepository = ProjectRepository(database.projectDao(), projectsRootDir)
    private val settingsRepository = SettingsRepository(application)
    private val orchestrator = ReverseLabOrchestrator(
        projectRepository = projectRepository,
        importer = ApkImporter(projectsRootDir)
    )

    val savedProjects: StateFlow<List<ProjectEntity>> = projectRepository.allProjects
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val settings: StateFlow<AnalysisSettings> = settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AnalysisSettings())

    private val _uiState = MutableStateFlow(WorkstationUiState())
    val uiState: StateFlow<WorkstationUiState> = _uiState.asStateFlow()

    private var activeAnalysisJob: Job? = null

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
                        selectedElfPath = firstElfPath,
                        activeElfResult = firstElf,
                        searchResults = emptyList(),
                        xrefResults = emptyList(),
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

    fun openClassSource(descriptor: String) {
        val ws = _uiState.value.workspace ?: return
        _uiState.update { it.copy(selectedClassDescriptor = descriptor, isDecompilingClass = true) }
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
            if (activeId == projectId) {
                orchestrator.dexEngine.clearLoadedDexCache()
                _uiState.update {
                    it.copy(
                        workspace = null,
                        decompiledClass = null,
                        activeElfResult = null,
                        selectedClassDescriptor = null,
                        selectedElfPath = null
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
