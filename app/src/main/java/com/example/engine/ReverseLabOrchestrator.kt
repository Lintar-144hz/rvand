package com.example.engine

import android.content.ContentResolver
import android.net.Uri
import com.example.data.db.ProjectEntity
import com.example.data.db.ProjectRepository
import com.example.engine.apk.ApkImporter
import com.example.engine.apk.ApkStructureParser
import com.example.engine.dex.DexAnalysisEngine
import com.example.engine.elf.ElfParser
import com.example.engine.manifest.BinaryXmlDecoder
import com.example.engine.report.ReportGenerator
import com.example.engine.resources.ArscParser
import com.example.model.AnalysisProgress
import com.example.model.AnalysisReport
import com.example.model.AnalysisSettings
import com.example.model.ApkMetadata
import com.example.model.ArscTableSummary
import com.example.model.CrossReference
import com.example.model.DecodedManifest
import com.example.model.DecompiledClassResult
import com.example.model.DexAnalysisIndex
import com.example.model.ElfAnalysisResult
import com.example.model.SearchResultItem
import com.example.model.SearchScope
import com.example.model.ZipEntryInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class ActiveWorkspace(
    val metadata: ApkMetadata,
    val zipEntries: List<ZipEntryInfo>,
    val manifest: DecodedManifest?,
    val arscSummary: ArscTableSummary?,
    val dexIndex: DexAnalysisIndex?,
    val elfResults: Map<String, ElfAnalysisResult>,
    val report: AnalysisReport
)

sealed interface ResourcePreviewContent {
    data class TextOrXml(val content: String, val isDecodedBinaryXml: Boolean) : ResourcePreviewContent
    data class ImageBytes(val bytes: ByteArray, val widthHint: Int = 0) : ResourcePreviewContent
    data class HexDump(val preview: String, val totalSize: Long) : ResourcePreviewContent
    data class Error(val message: String) : ResourcePreviewContent
}

class ReverseLabOrchestrator(
    private val projectRepository: ProjectRepository,
    private val importer: ApkImporter,
    private val structureParser: ApkStructureParser = ApkStructureParser(),
    private val arscParser: ArscParser = ArscParser(),
    private val xmlDecoder: BinaryXmlDecoder = BinaryXmlDecoder(),
    val dexEngine: DexAnalysisEngine = DexAnalysisEngine(),
    private val elfParser: ElfParser = ElfParser(),
    private val reportGenerator: ReportGenerator = ReportGenerator()
) {
    private val classDecompCache = LinkedHashMap<String, DecompiledClassResult>()
    private val elfCache = LinkedHashMap<String, ElfAnalysisResult>()

    suspend fun importAndAnalyzeUri(
        contentResolver: ContentResolver,
        uri: Uri,
        settings: AnalysisSettings,
        onProgress: (AnalysisProgress) -> Unit
    ): ActiveWorkspace {
        onProgress(AnalysisProgress(true, "Importing APK", "Streaming archive via Storage Access Framework...", 0.08f))
        val imported = importer.importFromUri(
            contentResolver = contentResolver,
            uri = uri,
            maxSizeBytes = settings.maxApkSizeMb.toLong() * 1024L * 1024L
        ) { bytes ->
            val mb = "%.1f MB".format(bytes / (1024.0 * 1024.0))
            onProgress(AnalysisProgress(true, "Importing APK", "Copied $mb...", 0.15f))
        }
        return runFullPipeline(
            apkFile = imported.localFile,
            projectId = imported.projectId,
            displayName = imported.displayName,
            sha256 = imported.sha256,
            md5 = imported.md5,
            importedAt = System.currentTimeMillis(),
            settings = settings,
            onProgress = onProgress
        )
    }

    suspend fun importAndAnalyzeLocalFile(
        sourceFile: File,
        displayName: String,
        settings: AnalysisSettings,
        onProgress: (AnalysisProgress) -> Unit
    ): ActiveWorkspace {
        onProgress(AnalysisProgress(true, "Reading APK", "Copying $displayName to sandbox...", 0.1f))
        val imported = importer.importFromLocalFile(
            sourceFile = sourceFile,
            displayName = displayName,
            maxSizeBytes = settings.maxApkSizeMb.toLong() * 1024L * 1024L
        )
        return runFullPipeline(
            apkFile = imported.localFile,
            projectId = imported.projectId,
            displayName = imported.displayName,
            sha256 = imported.sha256,
            md5 = imported.md5,
            importedAt = System.currentTimeMillis(),
            settings = settings,
            onProgress = onProgress
        )
    }

    suspend fun openSavedProject(
        entity: ProjectEntity,
        settings: AnalysisSettings,
        onProgress: (AnalysisProgress) -> Unit
    ): ActiveWorkspace {
        val file = File(entity.localApkPath)
        require(file.exists()) { "Cached APK for ${entity.displayName} is no longer on disk." }
        projectRepository.markOpened(entity.projectId)
        val hashes = importer.computeFileHashes(file)
        return runFullPipeline(
            apkFile = file,
            projectId = entity.projectId,
            displayName = entity.displayName,
            sha256 = hashes.first,
            md5 = hashes.second,
            importedAt = entity.importedAtEpochMs,
            settings = settings,
            onProgress = onProgress
        )
    }

    private suspend fun runFullPipeline(
        apkFile: File,
        projectId: String,
        displayName: String,
        sha256: String,
        md5: String,
        importedAt: Long,
        settings: AnalysisSettings,
        onProgress: (AnalysisProgress) -> Unit
    ): ActiveWorkspace = withContext(Dispatchers.Default) {
        classDecompCache.clear()
        elfCache.clear()

        onProgress(AnalysisProgress(true, "Parsing ZIP & Signatures", "Inspecting central directory and certificates...", 0.25f))
        val archive = structureParser.parseArchive(
            apkFile = apkFile,
            projectId = projectId,
            displayName = displayName,
            sha256 = sha256,
            md5 = md5,
            importedAtEpochMs = importedAt
        )

        var arscSummary: ArscTableSummary? = null
        if (archive.metadata.hasResourcesArsc) {
            onProgress(AnalysisProgress(true, "Parsing resources.arsc", "Building resource ID table...", 0.38f))
            val arscBytes = structureParser.readEntryBytesSafe(apkFile, "resources.arsc")
            if (arscBytes != null) {
                arscSummary = arscParser.parse(arscBytes)
            }
        }

        var decodedManifest: DecodedManifest? = null
        if (archive.metadata.hasManifest) {
            onProgress(AnalysisProgress(true, "Decoding AndroidManifest.xml", "Decoding binary AXML & components...", 0.50f))
            val manifestBytes = structureParser.readEntryBytesSafe(apkFile, "AndroidManifest.xml")
            if (manifestBytes != null) {
                decodedManifest = xmlDecoder.decodeManifest(manifestBytes, arscSummary)
            }
        }

        var dexIndex: DexAnalysisIndex? = null
        if (archive.metadata.dexFiles.isNotEmpty()) {
            dexIndex = dexEngine.indexApkDexFiles(apkFile, archive.metadata.dexFiles) { detail, frac ->
                onProgress(
                    AnalysisProgress(
                        isRunning = true,
                        stage = "Analyzing DEX Bytecode",
                        detail = detail,
                        fraction = 0.55f + frac * 0.30f
                    )
                )
            }
        }

        // Pre-analyze first native library (or up to 2 small ones) so Native Analyzer opens immediately populated
        val initialElfMap = LinkedHashMap<String, ElfAnalysisResult>()
        val firstElf = archive.metadata.nativeLibPaths.firstOrNull { it.contains("arm64") }
            ?: archive.metadata.nativeLibPaths.firstOrNull()
        if (firstElf != null) {
            onProgress(AnalysisProgress(true, "Inspecting Native ELF", firstElf, 0.90f))
            inspectElfLibrary(apkFile, firstElf, settings)?.let {
                initialElfMap[firstElf] = it
            }
        }

        val report = reportGenerator.generateReport(
            apk = archive.metadata,
            manifest = decodedManifest,
            arsc = arscSummary,
            dexIndex = dexIndex,
            elfResults = initialElfMap
        )

        val pkgName = decodedManifest?.packageName ?: archive.metadata.displayName
        val entity = ProjectEntity(
            projectId = projectId,
            displayName = displayName,
            packageName = pkgName,
            versionName = decodedManifest?.versionName ?: "—",
            versionCode = decodedManifest?.versionCode ?: 0L,
            minSdk = decodedManifest?.minSdk,
            targetSdk = decodedManifest?.targetSdk,
            localApkPath = apkFile.absolutePath,
            fileSizeBytes = archive.metadata.fileSizeBytes,
            sha256 = sha256,
            dexCount = archive.metadata.dexFiles.size,
            classCount = dexIndex?.classes?.size ?: 0,
            methodCount = dexIndex?.totalMethods ?: 0,
            nativeLibCount = archive.metadata.nativeLibPaths.size,
            signatureSchemes = archive.metadata.signatureSchemes.joinToString(", ").ifEmpty { "Unsigned" },
            importedAtEpochMs = importedAt,
            lastOpenedEpochMs = System.currentTimeMillis()
        )
        projectRepository.saveProject(entity)

        onProgress(AnalysisProgress(false, "Analysis Ready", displayName, 1.0f))

        ActiveWorkspace(
            metadata = archive.metadata,
            zipEntries = archive.entries,
            manifest = decodedManifest,
            arscSummary = arscSummary,
            dexIndex = dexIndex,
            elfResults = initialElfMap,
            report = report
        )
    }

    suspend fun getOrDecompileClass(
        descriptor: String,
        arsc: ArscTableSummary?,
        settings: AnalysisSettings
    ): DecompiledClassResult? {
        classDecompCache[descriptor]?.let { return it }
        val result = dexEngine.decompileAndBaksmaliClass(
            descriptor = descriptor,
            arsc = if (settings.resolveResourceIdsInCode) arsc else null,
            maxMethods = settings.maxDecompileMethodsPerClass
        ) ?: return null
        if (classDecompCache.size >= 24) {
            val oldest = classDecompCache.keys.firstOrNull()
            if (oldest != null) classDecompCache.remove(oldest)
        }
        classDecompCache[descriptor] = result
        return result
    }

    suspend fun inspectElfLibrary(
        apkFile: File,
        entryPath: String,
        settings: AnalysisSettings
    ): ElfAnalysisResult? = withContext(Dispatchers.Default) {
        elfCache[entryPath]?.let { return@withContext it }
        val bytes = structureParser.readEntryBytesSafe(apkFile, entryPath, maxBytes = 64L * 1024 * 1024)
            ?: return@withContext null
        val maxInsns = if (bytes.size <= settings.autoDisassembleNativeLimitKb * 1024) 700 else 350
        val parsed = elfParser.parse(entryPath, bytes, maxDisasmInstructions = maxInsns)
        elfCache[entryPath] = parsed
        parsed
    }

    suspend fun previewArchiveEntry(
        apkFile: File,
        entryPath: String,
        arsc: ArscTableSummary?
    ): ResourcePreviewContent = withContext(Dispatchers.IO) {
        try {
            val bytes = structureParser.readEntryBytesSafe(apkFile, entryPath, maxBytes = 8L * 1024 * 1024)
                ?: return@withContext ResourcePreviewContent.Error("Entry not found or is a directory.")

            val lower = entryPath.lowercase()
            when {
                lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".webp") -> {
                    ResourcePreviewContent.ImageBytes(bytes)
                }
                lower.endsWith(".xml") -> {
                    if (bytes.size >= 4 && bytes[0] == 0x03.toByte() && bytes[1] == 0x00.toByte()) {
                        val (decoded, _) = xmlDecoder.decodeXml(bytes, arsc)
                        ResourcePreviewContent.TextOrXml(decoded, isDecodedBinaryXml = true)
                    } else {
                        ResourcePreviewContent.TextOrXml(bytes.toString(Charsets.UTF_8), isDecodedBinaryXml = false)
                    }
                }
                lower.endsWith(".txt") || lower.endsWith(".json") || lower.endsWith(".properties") ||
                    lower.endsWith(".html") || lower.endsWith(".js") || lower.endsWith(".css") ||
                    lower.endsWith(".pro") || lower.endsWith(".sf") || lower.endsWith(".mf") ||
                    lower.endsWith(".version") -> {
                    ResourcePreviewContent.TextOrXml(
                        bytes.take(256 * 1024).toByteArray().toString(Charsets.UTF_8),
                        isDecodedBinaryXml = false
                    )
                }
                else -> {
                    ResourcePreviewContent.HexDump(formatHexDump(bytes, maxBytes = 2048), bytes.size.toLong())
                }
            }
        } catch (e: Exception) {
            ResourcePreviewContent.Error(e.message ?: "Unable to preview entry.")
        }
    }

    suspend fun findCrossReferences(query: String): List<CrossReference> {
        return dexEngine.findCrossReferences(query)
    }

    fun searchWorkspace(
        workspace: ActiveWorkspace,
        query: String,
        scope: SearchScope
    ): List<SearchResultItem> {
        val q = query.trim()
        if (q.length < 2) return emptyList()
        val results = mutableListOf<SearchResultItem>()
        val limit = 150

        if (scope == SearchScope.ALL || scope == SearchScope.CLASSES) {
            workspace.dexIndex?.classes?.forEach { cls ->
                if (results.size >= limit) return results
                if (cls.fullName.contains(q, ignoreCase = true)) {
                    results.add(
                        SearchResultItem(
                            title = cls.simpleName,
                            subtitle = "${cls.packageName} • ${cls.dexFileName}",
                            scope = SearchScope.CLASSES,
                            targetId = cls.descriptor,
                            badge = cls.kind.label.uppercase()
                        )
                    )
                }
            }
        }

        if (scope == SearchScope.ALL || scope == SearchScope.STRINGS) {
            workspace.dexIndex?.strings?.forEach { str ->
                if (results.size >= limit) return results
                if (str.value.contains(q, ignoreCase = true)) {
                    results.add(
                        SearchResultItem(
                            title = str.value.take(90),
                            subtitle = "${str.dexFileName} • ${str.category}",
                            scope = SearchScope.STRINGS,
                            targetId = str.value,
                            badge = str.category.uppercase()
                        )
                    )
                }
            }
        }

        if (scope == SearchScope.ALL || scope == SearchScope.MANIFEST) {
            workspace.manifest?.let { m ->
                m.permissions.filter { it.name.contains(q, ignoreCase = true) }.forEach { perm ->
                    if (results.size >= limit) return results
                    results.add(
                        SearchResultItem(
                            title = perm.name.substringAfterLast('.'),
                            subtitle = perm.name,
                            scope = SearchScope.MANIFEST,
                            targetId = "manifest",
                            badge = "PERM"
                        )
                    )
                }
                (m.activities + m.services + m.receivers + m.providers)
                    .filter { it.name.contains(q, ignoreCase = true) }
                    .forEach { comp ->
                        if (results.size >= limit) return results
                        results.add(
                            SearchResultItem(
                                title = comp.name.substringAfterLast('.'),
                                subtitle = comp.name,
                                scope = SearchScope.MANIFEST,
                                targetId = "manifest",
                                badge = comp.type.label.uppercase()
                            )
                        )
                    }
            }
        }

        if (scope == SearchScope.ALL || scope == SearchScope.RESOURCES) {
            workspace.arscSummary?.typeGroups?.forEach { grp ->
                grp.entries.forEach { entry ->
                    if (results.size >= limit) return results
                    if (entry.entryName.contains(q, ignoreCase = true) || entry.sampleValue.contains(q, ignoreCase = true)) {
                        results.add(
                            SearchResultItem(
                                title = "@${entry.typeName}/${entry.entryName}",
                                subtitle = "0x${entry.resourceId.toString(16)} • ${entry.sampleValue.take(60)}",
                                scope = SearchScope.RESOURCES,
                                targetId = entry.entryName,
                                badge = entry.typeName.uppercase()
                            )
                        )
                    }
                }
            }
        }

        if (scope == SearchScope.ALL || scope == SearchScope.NATIVE) {
            workspace.elfResults.forEach { (libPath, elf) ->
                (elf.exportedSymbols + elf.importedSymbols).forEach { sym ->
                    if (results.size >= limit) return results
                    if (sym.name.contains(q, ignoreCase = true)) {
                        results.add(
                            SearchResultItem(
                                title = sym.name,
                                subtitle = "$libPath • 0x${sym.value.toString(16)}",
                                scope = SearchScope.NATIVE,
                                targetId = libPath,
                                badge = if (sym.sectionIndex == 0) "IMPORT" else "EXPORT"
                            )
                        )
                    }
                }
            }
        }

        return results
    }

    private fun formatHexDump(bytes: ByteArray, maxBytes: Int): String {
        val len = minOf(bytes.size, maxBytes)
        val sb = StringBuilder()
        var offset = 0
        while (offset < len) {
            sb.append("%06x: ".format(offset))
            val lineLen = minOf(16, len - offset)
            for (i in 0 until 16) {
                if (i < lineLen) sb.append("%02x ".format(bytes[offset + i])) else sb.append("   ")
                if (i == 7) sb.append(' ')
            }
            sb.append(" |")
            for (i in 0 until lineLen) {
                val c = bytes[offset + i].toInt() and 0xFF
                sb.append(if (c in 32..126) c.toChar() else '.')
            }
            sb.append("|\n")
            offset += 16
        }
        if (bytes.size > maxBytes) {
            sb.append("... (${bytes.size - maxBytes} more bytes)")
        }
        return sb.toString()
    }
}
