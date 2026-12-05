package com.example.engine.rebuild

import com.example.model.EditableFileKind
import com.example.model.SmaliValidationResult
import com.example.model.WorkspaceFileDocument
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.StringReader
import java.security.MessageDigest

class WorkspaceEditStore(
    private val projectsRootDir: File,
    private val smaliCompiler: SmaliCompiler = SmaliCompiler()
) {
    private val activeDocs = LinkedHashMap<String, WorkspaceFileDocument>()
    private var currentProjectId: String? = null

    fun loadProjectEdits(projectId: String): Map<String, WorkspaceFileDocument> {
        activeDocs.clear()
        currentProjectId = projectId
        val editsDir = editsDirFor(projectId)
        val indexFile = File(editsDir, "edits_index.json")
        if (!indexFile.exists()) return emptyMap()

        return try {
            val arr = JSONArray(indexFile.readText(Charsets.UTF_8))
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val key = obj.getString("fileKey")
                val safeId = sha256Short(key)
                val origFile = File(editsDir, "$safeId.orig")
                val savedFile = File(editsDir, "$safeId.saved")
                if (origFile.exists() && savedFile.exists()) {
                    val kind = runCatching {
                        EditableFileKind.valueOf(obj.getString("kind"))
                    }.getOrDefault(EditableFileKind.ASSET_TEXT)
                    val doc = WorkspaceFileDocument(
                        fileKey = key,
                        displayPath = obj.getString("displayPath"),
                        kind = kind,
                        classDescriptor = obj.optString("classDescriptor").takeIf { it.isNotEmpty() },
                        dexFileName = obj.optString("dexFileName").takeIf { it.isNotEmpty() },
                        originalContent = origFile.readText(Charsets.UTF_8),
                        savedContent = savedFile.readText(Charsets.UTF_8),
                        isBinaryCompiledResource = obj.optBoolean("isBinaryCompiledResource", false),
                        lastModifiedEpochMs = obj.optLong("lastModifiedEpochMs", System.currentTimeMillis())
                    )
                    if (doc.isModifiedInWorkspace) {
                        activeDocs[key] = doc
                    }
                }
            }
            activeDocs.toMap()
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun getModifiedDocuments(): Map<String, WorkspaceFileDocument> =
        activeDocs.filterValues { it.isModifiedInWorkspace }

    fun getDocument(fileKey: String): WorkspaceFileDocument? = activeDocs[fileKey]

    fun saveEdit(projectId: String, doc: WorkspaceFileDocument): Result<WorkspaceFileDocument> {
        if (!doc.kind.isEditable) {
            return Result.failure(
                IllegalStateException("${doc.kind.label} is read-only. Edit Smali or supported resources instead.")
            )
        }
        currentProjectId = projectId
        val updated = doc.copy(lastModifiedEpochMs = System.currentTimeMillis())
        if (updated.isModifiedInWorkspace) {
            activeDocs[updated.fileKey] = updated
        } else {
            activeDocs.remove(updated.fileKey)
        }
        persistIndexAndBlobs(projectId)
        return Result.success(updated)
    }

    fun discardEdit(projectId: String, fileKey: String): Boolean {
        val removed = activeDocs.remove(fileKey) != null
        val editsDir = editsDirFor(projectId)
        val safeId = sha256Short(fileKey)
        File(editsDir, "$safeId.orig").delete()
        File(editsDir, "$safeId.saved").delete()
        persistIndexAndBlobs(projectId)
        return removed
    }

    fun clearProjectEdits(projectId: String) {
        if (currentProjectId == projectId) {
            activeDocs.clear()
        }
        editsDirFor(projectId).deleteRecursively()
    }

    fun validateDocumentContent(
        kind: EditableFileKind,
        content: String,
        isBinaryCompiledResource: Boolean,
        apiLevel: Int = 26
    ): SmaliValidationResult {
        return when (kind) {
            EditableFileKind.JAVA_READONLY -> SmaliValidationResult(
                isValid = false,
                errors = emptyList(),
                warnings = listOf("Java IR output is read-only and cannot be recompiled back into DEX. Switch to Smali to make rebuildable code changes.")
            )
            EditableFileKind.SMALI -> smaliCompiler.validateSmali(content, apiLevel)
            EditableFileKind.MANIFEST_XML, EditableFileKind.RESOURCE_XML -> {
                val errors = mutableListOf<String>()
                val warnings = mutableListOf<String>()
                if (isBinaryCompiledResource) {
                    warnings.add(
                        "Decoded binary AXML: AndroidManifest.xml and compiled res/*.xml require AAPT2 to re-encode back to binary AXML. Changes here will trigger a build validation error unless plain-text XML is used."
                    )
                }
                val xmlError = validateXmlWellFormed(content)
                if (xmlError != null) errors.add(xmlError)
                SmaliValidationResult(isValid = errors.isEmpty(), errors = errors, warnings = warnings)
            }
            EditableFileKind.JSON -> {
                val trimmed = content.trim()
                try {
                    if (trimmed.startsWith("[")) {
                        JSONArray(trimmed)
                    } else {
                        JSONObject(trimmed)
                    }
                    SmaliValidationResult(isValid = true, errors = emptyList(), warnings = emptyList())
                } catch (e: Exception) {
                    SmaliValidationResult(
                        isValid = false,
                        errors = listOf("Invalid JSON syntax: ${e.message ?: "parse error"}"),
                        warnings = emptyList()
                    )
                }
            }
            EditableFileKind.ASSET_TEXT -> {
                val warnings = mutableListOf<String>()
                if (content.contains('\uFFFD')) {
                    warnings.add("Contains replacement characters; verify UTF-8 encoding.")
                }
                SmaliValidationResult(isValid = true, errors = emptyList(), warnings = warnings)
            }
        }
    }

    private fun validateXmlWellFormed(xml: String): String? {
        if (xml.isBlank()) return "XML content cannot be empty."
        return try {
            val factory = XmlPullParserFactory.newInstance()
            factory.isNamespaceAware = false
            val parser = factory.newPullParser()
            parser.setInput(StringReader(xml))
            var eventType = parser.eventType
            var sawRoot = false
            while (eventType != XmlPullParser.END_DOCUMENT) {
                if (eventType == XmlPullParser.START_TAG) sawRoot = true
                eventType = parser.next()
            }
            if (!sawRoot) "XML document has no root element." else null
        } catch (e: Exception) {
            "Malformed XML: ${e.message ?: "parse failure"}"
        }
    }

    private fun persistIndexAndBlobs(projectId: String) {
        val editsDir = editsDirFor(projectId).apply { mkdirs() }
        val arr = JSONArray()
        for ((key, doc) in activeDocs) {
            if (!doc.isModifiedInWorkspace) continue
            val safeId = sha256Short(key)
            File(editsDir, "$safeId.orig").writeText(doc.originalContent, Charsets.UTF_8)
            File(editsDir, "$safeId.saved").writeText(doc.savedContent, Charsets.UTF_8)
            val obj = JSONObject().apply {
                put("fileKey", doc.fileKey)
                put("displayPath", doc.displayPath)
                put("kind", doc.kind.name)
                put("classDescriptor", doc.classDescriptor ?: "")
                put("dexFileName", doc.dexFileName ?: "")
                put("isBinaryCompiledResource", doc.isBinaryCompiledResource)
                put("lastModifiedEpochMs", doc.lastModifiedEpochMs)
            }
            arr.put(obj)
        }
        File(editsDir, "edits_index.json").writeText(arr.toString(), Charsets.UTF_8)
    }

    private fun editsDirFor(projectId: String): File = File(projectsRootDir, "$projectId/edits")

    private fun sha256Short(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }
}
