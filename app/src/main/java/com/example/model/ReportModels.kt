package com.example.model

enum class SearchScope(val label: String) {
    ALL("All"),
    CLASSES("Classes"),
    METHODS("Methods"),
    STRINGS("Strings"),
    MANIFEST("Manifest"),
    RESOURCES("Resources"),
    NATIVE("Native Symbols")
}

data class SearchResultItem(
    val title: String,
    val subtitle: String,
    val scope: SearchScope,
    val targetId: String,
    val badge: String
)

data class AnalysisReport(
    val projectId: String,
    val generatedAtIso: String,
    val markdownReport: String,
    val jsonReport: String
)
