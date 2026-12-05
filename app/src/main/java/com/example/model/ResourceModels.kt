package com.example.model

data class ArscTableSummary(
    val packageName: String,
    val packageId: Int,
    val totalEntries: Int,
    val typeGroups: List<ResourceTypeGroup>,
    val idToNameMap: Map<Int, String>,
    val idToDisplayValueMap: Map<Int, String>,
    val warnings: List<String> = emptyList()
)

data class ResourceTypeGroup(
    val typeName: String,
    val entryCount: Int,
    val entries: List<ResourceEntry>
)

data class ResourceEntry(
    val resourceId: Int,
    val typeName: String,
    val entryName: String,
    val configCount: Int,
    val sampleValue: String,
    val isComplexBag: Boolean
)
