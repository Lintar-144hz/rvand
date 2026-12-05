package com.example.model

data class DecodedManifest(
    val packageName: String,
    val versionCode: Long?,
    val versionName: String?,
    val minSdk: Int?,
    val targetSdk: Int?,
    val compileSdk: Int?,
    val applicationLabel: String?,
    val applicationClass: String?,
    val debuggable: Boolean,
    val allowBackup: Boolean?,
    val usesCleartextTraffic: Boolean?,
    val appComponentFactory: String?,
    val permissions: List<UsesPermissionInfo>,
    val customPermissions: List<String>,
    val usesFeatures: List<String>,
    val activities: List<ManifestComponent>,
    val services: List<ManifestComponent>,
    val receivers: List<ManifestComponent>,
    val providers: List<ManifestComponent>,
    val metaData: List<Pair<String, String>>,
    val rawXml: String,
    val parseWarnings: List<String> = emptyList()
)

data class UsesPermissionInfo(
    val name: String,
    val maxSdkVersion: Int? = null,
    val isDangerousOrSensitive: Boolean = false
)

enum class ComponentType(val label: String) {
    ACTIVITY("Activity"),
    SERVICE("Service"),
    RECEIVER("Receiver"),
    PROVIDER("Provider")
}

data class ManifestComponent(
    val name: String,
    val type: ComponentType,
    val exported: Boolean?,
    val effectivelyExported: Boolean,
    val permission: String?,
    val process: String?,
    val authorities: String? = null,
    val intentFilters: List<IntentFilterInfo> = emptyList()
)

data class IntentFilterInfo(
    val actions: List<String>,
    val categories: List<String>,
    val dataSchemes: List<String>,
    val dataHosts: List<String>
)
