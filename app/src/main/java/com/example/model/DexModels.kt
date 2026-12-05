package com.example.model

data class DexHeaderInfo(
    val dexFileName: String,
    val fileSizeBytes: Long,
    val magicValid: Boolean,
    val dexVersion: String,
    val checksum: Long,
    val endianTag: Long,
    val stringIdsCount: Int,
    val typeIdsCount: Int,
    val protoIdsCount: Int,
    val fieldIdsCount: Int,
    val methodIdsCount: Int,
    val classDefsCount: Int,
    val dataSize: Int,
    val parseError: String? = null
)

data class DexClassSummary(
    val descriptor: String,
    val fullName: String,
    val simpleName: String,
    val packageName: String,
    val dexFileName: String,
    val accessFlags: Int,
    val accessModifiers: String,
    val kind: ClassKind,
    val superclassName: String?,
    val interfaces: List<String>,
    val sourceFile: String?,
    val methodCount: Int,
    val fieldCount: Int,
    val annotations: List<String>,
    val isLikelyObfuscated: Boolean
)

enum class ClassKind(val label: String) {
    CLASS("class"),
    INTERFACE("interface"),
    ENUM("enum"),
    ANNOTATION("@interface")
}

data class DexMethodSummary(
    val id: String,
    val definingClassDescriptor: String,
    val name: String,
    val returnType: String,
    val parameterTypes: List<String>,
    val accessFlags: Int,
    val accessModifiers: String,
    val registerCount: Int,
    val instructionCount: Int,
    val isConstructor: Boolean,
    val hasImplementation: Boolean,
    val calledMethods: List<String>,
    val referencedFields: List<String>,
    val referencedStrings: List<String>,
    val referencedTypes: List<String>
)

data class DexFieldSummary(
    val definingClassDescriptor: String,
    val name: String,
    val type: String,
    val accessFlags: Int,
    val accessModifiers: String,
    val initialValue: String?
)

data class DexStringEntry(
    val value: String,
    val dexFileName: String,
    val category: String,
    val referencingClasses: List<String> = emptyList()
)

data class DecompiledClassResult(
    val descriptor: String,
    val fullName: String,
    val dexFileName: String,
    val javaSource: String,
    val smaliSource: String,
    val methods: List<DexMethodSummary>,
    val fields: List<DexFieldSummary>,
    val methodLineMap: Map<String, Int>,
    val decompilationNotes: List<String>
)

data class CrossReference(
    val sourceClass: String,
    val sourceMethod: String,
    val kind: XrefKind,
    val detail: String
)

enum class XrefKind(val label: String) {
    CALLS("Calls"),
    FIELD_READ("Reads"),
    FIELD_WRITE("Writes"),
    TYPE_REF("Type Ref"),
    STRING_REF("String Ref")
}

data class DexAnalysisIndex(
    val headers: List<DexHeaderInfo>,
    val classes: List<DexClassSummary>,
    val packageTree: Map<String, List<DexClassSummary>>,
    val strings: List<DexStringEntry>,
    val totalMethods: Int,
    val totalFields: Int,
    val obfuscatedClassCount: Int,
    val hasKotlinMetadata: Boolean,
    val missingDebugInfoCount: Int,
    val warnings: List<String>
)
