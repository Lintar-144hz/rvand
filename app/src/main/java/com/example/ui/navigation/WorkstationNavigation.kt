package com.example.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.FindInPage
import androidx.compose.material.icons.filled.FolderSpecial
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.ui.graphics.vector.ImageVector

enum class WorkstationRoute(
    val route: String,
    val label: String,
    val icon: ImageVector
) {
    DASHBOARD("dashboard", "Dashboard", Icons.Default.Dashboard),
    OPEN_APK("open_apk", "Open APK", Icons.Default.UploadFile),
    PROJECTS("projects", "Projects", Icons.Default.FolderSpecial),
    APK_EXPLORER("apk_explorer", "APK Explorer", Icons.Outlined.Archive),
    DEX_EXPLORER("dex_explorer", "DEX Explorer", Icons.Default.Code),
    SOURCE_VIEWER("source_viewer", "Source & Smali", Icons.Default.Description),
    FILE_EDITOR("file_editor", "Code Editor", Icons.Default.EditNote),
    MANIFEST_INSPECTOR("manifest_inspector", "Manifest", Icons.Default.Security),
    RESOURCE_EXPLORER("resource_explorer", "Resources", Icons.Outlined.Layers),
    NATIVE_ANALYZER("native_analyzer", "Native ELF", Icons.Default.Memory),
    SEARCH("search", "Code Search", Icons.Default.Search),
    REBUILD("rebuild", "Rebuild APK", Icons.Default.Build),
    REPORTS("reports", "Reports", Icons.Default.FindInPage),
    SETTINGS("settings", "Settings", Icons.Default.Settings);

    companion object {
        val PRIMARY_BAR_ROUTES = listOf(
            DASHBOARD,
            DEX_EXPLORER,
            SOURCE_VIEWER,
            SEARCH,
            REBUILD
        )
    }
}
