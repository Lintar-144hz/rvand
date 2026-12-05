package com.example.model

data class ApkMetadata(
    val projectId: String,
    val displayName: String,
    val localApkPath: String,
    val fileSizeBytes: Long,
    val sha256: String,
    val md5: String,
    val entryCount: Int,
    val dexFiles: List<String>,
    val isMultidex: Boolean,
    val nativeAbis: List<String>,
    val nativeLibPaths: List<String>,
    val hasResourcesArsc: Boolean,
    val hasManifest: Boolean,
    val signatureSchemes: List<String>,
    val certificates: List<CertificateInfo>,
    val structuralWarnings: List<String>,
    val importedAtEpochMs: Long
)

data class ZipEntryInfo(
    val name: String,
    val compressedSize: Long,
    val uncompressedSize: Long,
    val crc32: Long,
    val compressionMethod: String,
    val isDirectory: Boolean,
    val category: EntryCategory
)

enum class EntryCategory(val label: String) {
    MANIFEST("Manifest"),
    DEX("DEX Bytecode"),
    RESOURCES("Resources"),
    ASSETS("Assets"),
    NATIVE("Native Lib"),
    SIGNATURE("Signature"),
    OTHER("Other")
}

data class CertificateInfo(
    val aliasFile: String,
    val subjectDn: String,
    val issuerDn: String,
    val serialNumberHex: String,
    val sigAlgName: String,
    val publicKeyAlgorithm: String,
    val validFrom: String,
    val validUntil: String,
    val sha256Fingerprint: String
)

data class AnalysisProgress(
    val isRunning: Boolean = false,
    val stage: String = "",
    val detail: String = "",
    val fraction: Float = 0f
)

data class AnalysisSettings(
    val maxApkSizeMb: Int = 250,
    val maxDecompileMethodsPerClass: Int = 300,
    val showSmaliByDefault: Boolean = false,
    val resolveResourceIdsInCode: Boolean = true,
    val autoDisassembleNativeLimitKb: Int = 512
)
