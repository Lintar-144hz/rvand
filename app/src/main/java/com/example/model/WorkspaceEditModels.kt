package com.example.model

enum class EditableFileKind(val label: String, val isEditable: Boolean) {
    SMALI("Smali", true),
    JAVA_READONLY("Java IR (Read-Only)", false),
    MANIFEST_XML("Manifest XML", true),
    RESOURCE_XML("Resource XML", true),
    ASSET_TEXT("Asset / Text", true),
    JSON("JSON", true)
}

data class WorkspaceFileDocument(
    val fileKey: String,
    val displayPath: String,
    val kind: EditableFileKind,
    val classDescriptor: String? = null,
    val dexFileName: String? = null,
    val originalContent: String,
    val savedContent: String,
    val isBinaryCompiledResource: Boolean = false,
    val lastModifiedEpochMs: Long = System.currentTimeMillis()
) {
    val isModifiedInWorkspace: Boolean
        get() = savedContent != originalContent
}

enum class CodeSearchFileType(val label: String) {
    ALL("All Files"),
    JAVA("Java IR"),
    SMALI("Smali"),
    XML("XML"),
    JSON_TEXT("JSON/TXT/Props"),
    SYMBOLS("Classes/Methods/Fields"),
    STRINGS("String Constants")
}

data class CodeSearchMatch(
    val id: String,
    val fileKey: String,
    val fileName: String,
    val className: String?,
    val classDescriptor: String?,
    val fileType: CodeSearchFileType,
    val lineNumber: Int,
    val matchCountInFile: Int,
    val contextBefore: String?,
    val matchingLine: String,
    val contextAfter: String?
)

data class SmaliValidationResult(
    val isValid: Boolean,
    val errors: List<String>,
    val warnings: List<String>
)

data class BuildStageLog(
    val stageName: String,
    val succeeded: Boolean,
    val details: String
)

data class ApkRebuildResult(
    val success: Boolean,
    val outputApkPath: String?,
    val outputApkSizeBytes: Long,
    val originalApkUntouched: Boolean,
    val originalApkSha256: String,
    val signatureVerified: Boolean,
    val verifiedSchemes: List<String>,
    val stages: List<BuildStageLog>,
    val validationErrors: List<String>,
    val warnings: List<String>,
    val timestampIso: String
)
