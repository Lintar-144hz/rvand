package com.example.engine.search

import com.example.engine.ActiveWorkspace
import com.example.engine.apk.ApkStructureParser
import com.example.engine.dex.DexAnalysisEngine
import com.example.engine.manifest.BinaryXmlDecoder
import com.example.model.CodeSearchFileType
import com.example.model.CodeSearchMatch
import com.example.model.WorkspaceFileDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipFile
import kotlin.coroutines.coroutineContext

data class GlobalCodeSearchOptions(
    val query: String,
    val caseSensitive: Boolean = false,
    val useRegex: Boolean = false,
    val fileTypeFilter: CodeSearchFileType = CodeSearchFileType.ALL,
    val maxResults: Int = 200
)

class GlobalCodeSearchEngine(
    private val dexEngine: DexAnalysisEngine,
    private val structureParser: ApkStructureParser = ApkStructureParser(),
    private val xmlDecoder: BinaryXmlDecoder = BinaryXmlDecoder()
) {

    suspend fun search(
        workspace: ActiveWorkspace,
        editedDocs: Map<String, WorkspaceFileDocument>,
        options: GlobalCodeSearchOptions,
        maxClassesToScan: Int = 400
    ): Result<List<CodeSearchMatch>> = withContext(Dispatchers.Default) {
        val rawQuery = options.query.trim()
        if (rawQuery.isEmpty()) return@withContext Result.success(emptyList())

        val matcher: (String) -> Boolean = try {
            if (options.useRegex) {
                val regex = if (options.caseSensitive) {
                    Regex(rawQuery)
                } else {
                    Regex(rawQuery, RegexOption.IGNORE_CASE)
                }
                val fn: (String) -> Boolean = { line -> regex.containsMatchIn(line) }
                fn
            } else {
                val fn: (String) -> Boolean = { line -> line.contains(rawQuery, ignoreCase = !options.caseSensitive) }
                fn
            }
        } catch (e: Exception) {
            return@withContext Result.failure(IllegalArgumentException("Invalid regular expression: ${e.message}"))
        }

        val matches = mutableListOf<CodeSearchMatch>()
        val filter = options.fileTypeFilter
        val limit = options.maxResults

        fun addFileLineMatches(
            fileKey: String,
            fileName: String,
            className: String?,
            classDescriptor: String?,
            fileType: CodeSearchFileType,
            text: String
        ) {
            if (matches.size >= limit) return
            val lines = text.lines()
            val hitLineIndices = mutableListOf<Int>()
            for (i in lines.indices) {
                if (matcher(lines[i])) {
                    hitLineIndices.add(i)
                }
            }
            if (hitLineIndices.isEmpty()) return
            val totalHits = hitLineIndices.size
            for (lineIdx in hitLineIndices.take(10)) {
                if (matches.size >= limit) break
                matches.add(
                    CodeSearchMatch(
                        id = "$fileKey:${lineIdx + 1}",
                        fileKey = fileKey,
                        fileName = fileName,
                        className = className,
                        classDescriptor = classDescriptor,
                        fileType = fileType,
                        lineNumber = lineIdx + 1,
                        matchCountInFile = totalHits,
                        contextBefore = lines.getOrNull(lineIdx - 1)?.take(140),
                        matchingLine = lines[lineIdx].take(200),
                        contextAfter = lines.getOrNull(lineIdx + 1)?.take(140)
                    )
                )
            }
        }

        // 1. Search edited/saved workspace docs first (reflects latest user edits)
        for ((key, doc) in editedDocs) {
            coroutineContext.ensureActive()
            if (matches.size >= limit) break
            val mappedType = when (doc.kind) {
                com.example.model.EditableFileKind.SMALI -> CodeSearchFileType.SMALI
                com.example.model.EditableFileKind.JAVA_READONLY -> CodeSearchFileType.JAVA
                com.example.model.EditableFileKind.MANIFEST_XML,
                com.example.model.EditableFileKind.RESOURCE_XML -> CodeSearchFileType.XML
                com.example.model.EditableFileKind.JSON,
                com.example.model.EditableFileKind.ASSET_TEXT -> CodeSearchFileType.JSON_TEXT
            }
            if (filter == CodeSearchFileType.ALL || filter == mappedType) {
                addFileLineMatches(
                    fileKey = key,
                    fileName = doc.displayPath,
                    className = doc.classDescriptor?.let { it.removePrefix("L").removeSuffix(";").replace('/', '.') },
                    classDescriptor = doc.classDescriptor,
                    fileType = mappedType,
                    text = doc.savedContent
                )
            }
        }

        // 2. Search Symbols (class names, method names, field names)
        if ((filter == CodeSearchFileType.ALL || filter == CodeSearchFileType.SYMBOLS) && matches.size < limit) {
            for (cls in workspace.dexIndex?.classes.orEmpty()) {
                coroutineContext.ensureActive()
                if (matches.size >= limit) break
                if (matcher(cls.fullName)) {
                    matches.add(
                        CodeSearchMatch(
                            id = "sym_cls:${cls.descriptor}",
                            fileKey = "smali:${cls.descriptor}",
                            fileName = cls.dexFileName,
                            className = cls.fullName,
                            classDescriptor = cls.descriptor,
                            fileType = CodeSearchFileType.SYMBOLS,
                            lineNumber = 1,
                            matchCountInFile = 1,
                            contextBefore = null,
                            matchingLine = "${cls.accessModifiers} ${cls.kind.label} ${cls.fullName}",
                            contextAfter = cls.superclassName?.let { "extends $it" }
                        )
                    )
                }
            }
        }

        // 3. Search DEX String Constants
        if ((filter == CodeSearchFileType.ALL || filter == CodeSearchFileType.STRINGS) && matches.size < limit) {
            for (str in workspace.dexIndex?.strings.orEmpty()) {
                coroutineContext.ensureActive()
                if (matches.size >= limit) break
                if (matcher(str.value)) {
                    matches.add(
                        CodeSearchMatch(
                            id = "str:${str.dexFileName}:${str.value.hashCode()}:${matches.size}",
                            fileKey = "str:${str.value}",
                            fileName = str.dexFileName,
                            className = null,
                            classDescriptor = null,
                            fileType = CodeSearchFileType.STRINGS,
                            lineNumber = 1,
                            matchCountInFile = 1,
                            contextBefore = "Category: ${str.category}",
                            matchingLine = "\"${str.value.take(180)}\"",
                            contextAfter = null
                        )
                    )
                }
            }
        }

        // 4. Search AndroidManifest.xml (unless overridden in editedDocs)
        val manifestKey = "xml:AndroidManifest.xml"
        if ((filter == CodeSearchFileType.ALL || filter == CodeSearchFileType.XML) &&
            !editedDocs.containsKey(manifestKey) &&
            workspace.manifest != null &&
            matches.size < limit
        ) {
            addFileLineMatches(
                fileKey = manifestKey,
                fileName = "AndroidManifest.xml",
                className = null,
                classDescriptor = null,
                fileType = CodeSearchFileType.XML,
                text = workspace.manifest.rawXml
            )
        }

        // 5. Search XML, JSON, TXT, properties inside APK archive
        val apkFile = File(workspace.metadata.localApkPath)
        if ((filter == CodeSearchFileType.ALL || filter == CodeSearchFileType.XML || filter == CodeSearchFileType.JSON_TEXT) &&
            apkFile.exists() &&
            matches.size < limit
        ) {
            ZipFile(apkFile).use { zip ->
                val textEntries = workspace.zipEntries.filter { entry ->
                    !entry.isDirectory && entry.uncompressedSize in 1..(512 * 1024) && (
                        ((filter == CodeSearchFileType.ALL || filter == CodeSearchFileType.XML) &&
                            entry.name.endsWith(".xml", true) && entry.name != "AndroidManifest.xml") ||
                            ((filter == CodeSearchFileType.ALL || filter == CodeSearchFileType.JSON_TEXT) &&
                                isTextAssetOrResource(entry.name))
                        )
                }.take(160)

                for (entry in textEntries) {
                    coroutineContext.ensureActive()
                    if (matches.size >= limit) break
                    val isXml = entry.name.endsWith(".xml", true)
                    val key = if (isXml) "xml:${entry.name}" else "asset:${entry.name}"
                    if (editedDocs.containsKey(key)) continue

                    val ze = zip.getEntry(entry.name) ?: continue
                    val bytes = zip.getInputStream(ze).use { it.readBytes() }
                    val text = if (isXml && bytes.size >= 4 && bytes[0] == 0x03.toByte() && bytes[1] == 0x00.toByte()) {
                        xmlDecoder.decodeXml(bytes, workspace.arscSummary).first
                    } else {
                        bytes.toString(Charsets.UTF_8)
                    }
                    addFileLineMatches(
                        fileKey = key,
                        fileName = entry.name,
                        className = null,
                        classDescriptor = null,
                        fileType = if (isXml) CodeSearchFileType.XML else CodeSearchFileType.JSON_TEXT,
                        text = text
                    )
                }
            }
        }

        // 6. Full-text search inside Java-like decompiled source & Smali + methods/fields
        val needJava = filter == CodeSearchFileType.ALL || filter == CodeSearchFileType.JAVA
        val needSmali = filter == CodeSearchFileType.ALL || filter == CodeSearchFileType.SMALI
        val needSymbols = filter == CodeSearchFileType.ALL || filter == CodeSearchFileType.SYMBOLS

        if ((needJava || needSmali || needSymbols) && matches.size < limit) {
            val classes = workspace.dexIndex?.classes.orEmpty()
            // Prioritize non-framework app classes first so user/target logic hits appear immediately
            val pkgPrefix = workspace.manifest?.packageName.orEmpty()
            val prioritized = classes.sortedByDescending {
                pkgPrefix.isNotEmpty() && it.fullName.startsWith(pkgPrefix)
            }.take(maxClassesToScan)

            for (cls in prioritized) {
                coroutineContext.ensureActive()
                if (matches.size >= limit) break

                val smaliKey = "smali:${cls.descriptor}"
                val javaKey = "java:${cls.descriptor}"
                val smaliEdited = editedDocs[smaliKey]

                // Fast symbol scan on class metadata before full decompile
                if (needSymbols || needJava || needSmali) {
                    val decomp = dexEngine.decompileAndBaksmaliClass(
                        descriptor = cls.descriptor,
                        arsc = workspace.arscSummary,
                        maxMethods = 250
                    ) ?: continue

                    if (needSymbols && matches.size < limit) {
                        for (m in decomp.methods) {
                            if (matcher(m.name)) {
                                val line = decomp.methodLineMap.entries.firstOrNull {
                                    it.key.startsWith("${m.name}(")
                                }?.value ?: 1
                                matches.add(
                                    CodeSearchMatch(
                                        id = "sym_m:${cls.descriptor}:${m.id}",
                                        fileKey = javaKey,
                                        fileName = "${cls.simpleName}.java",
                                        className = cls.fullName,
                                        classDescriptor = cls.descriptor,
                                        fileType = CodeSearchFileType.SYMBOLS,
                                        lineNumber = line,
                                        matchCountInFile = 1,
                                        contextBefore = cls.fullName,
                                        matchingLine = "${m.accessModifiers} ${m.returnType} ${m.name}(${m.parameterTypes.joinToString(", ")})",
                                        contextAfter = null
                                    )
                                )
                                if (matches.size >= limit) break
                            }
                        }
                        for (f in decomp.fields) {
                            if (matches.size >= limit) break
                            if (matcher(f.name)) {
                                matches.add(
                                    CodeSearchMatch(
                                        id = "sym_f:${cls.descriptor}:${f.name}",
                                        fileKey = javaKey,
                                        fileName = "${cls.simpleName}.java",
                                        className = cls.fullName,
                                        classDescriptor = cls.descriptor,
                                        fileType = CodeSearchFileType.SYMBOLS,
                                        lineNumber = 1,
                                        matchCountInFile = 1,
                                        contextBefore = cls.fullName,
                                        matchingLine = "${f.accessModifiers} ${f.type} ${f.name}",
                                        contextAfter = null
                                    )
                                )
                            }
                        }
                    }

                    if (needJava && matches.size < limit) {
                        addFileLineMatches(
                            fileKey = javaKey,
                            fileName = "${cls.simpleName}.java",
                            className = cls.fullName,
                            classDescriptor = cls.descriptor,
                            fileType = CodeSearchFileType.JAVA,
                            text = decomp.javaSource
                        )
                    }

                    if (needSmali && smaliEdited == null && matches.size < limit) {
                        addFileLineMatches(
                            fileKey = smaliKey,
                            fileName = "${cls.simpleName}.smali",
                            className = cls.fullName,
                            classDescriptor = cls.descriptor,
                            fileType = CodeSearchFileType.SMALI,
                            text = decomp.smaliSource
                        )
                    }
                }
            }
        }

        Result.success(matches)
    }

    private fun isTextAssetOrResource(name: String): Boolean {
        val lower = name.lowercase()
        return lower.endsWith(".json") || lower.endsWith(".txt") ||
            lower.endsWith(".properties") || lower.endsWith(".cfg") ||
            lower.endsWith(".conf") || lower.endsWith(".html") ||
            lower.endsWith(".js") || lower.endsWith(".css") ||
            lower.endsWith(".yaml") || lower.endsWith(".yml") ||
            lower.endsWith(".pro")
    }
}
