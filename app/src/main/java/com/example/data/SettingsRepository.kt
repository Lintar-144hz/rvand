package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.AnalysisSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "reverse_lab_settings")

class SettingsRepository(private val context: Context) {
    private object Keys {
        val MAX_APK_SIZE_MB = intPreferencesKey("max_apk_size_mb")
        val MAX_DECOMPILE_METHODS = intPreferencesKey("max_decompile_methods")
        val SHOW_SMALI_DEFAULT = booleanPreferencesKey("show_smali_default")
        val RESOLVE_RESOURCE_IDS = booleanPreferencesKey("resolve_resource_ids")
        val NATIVE_DISASM_LIMIT_KB = intPreferencesKey("native_disasm_limit_kb")
    }

    val settingsFlow: Flow<AnalysisSettings> = context.dataStore.data.map { prefs ->
        AnalysisSettings(
            maxApkSizeMb = prefs[Keys.MAX_APK_SIZE_MB] ?: 250,
            maxDecompileMethodsPerClass = prefs[Keys.MAX_DECOMPILE_METHODS] ?: 300,
            showSmaliByDefault = prefs[Keys.SHOW_SMALI_DEFAULT] ?: false,
            resolveResourceIdsInCode = prefs[Keys.RESOLVE_RESOURCE_IDS] ?: true,
            autoDisassembleNativeLimitKb = prefs[Keys.NATIVE_DISASM_LIMIT_KB] ?: 512
        )
    }

    suspend fun updateSettings(transform: (AnalysisSettings) -> AnalysisSettings) {
        context.dataStore.edit { prefs ->
            val current = AnalysisSettings(
                maxApkSizeMb = prefs[Keys.MAX_APK_SIZE_MB] ?: 250,
                maxDecompileMethodsPerClass = prefs[Keys.MAX_DECOMPILE_METHODS] ?: 300,
                showSmaliByDefault = prefs[Keys.SHOW_SMALI_DEFAULT] ?: false,
                resolveResourceIdsInCode = prefs[Keys.RESOLVE_RESOURCE_IDS] ?: true,
                autoDisassembleNativeLimitKb = prefs[Keys.NATIVE_DISASM_LIMIT_KB] ?: 512
            )
            val updated = transform(current)
            prefs[Keys.MAX_APK_SIZE_MB] = updated.maxApkSizeMb
            prefs[Keys.MAX_DECOMPILE_METHODS] = updated.maxDecompileMethodsPerClass
            prefs[Keys.SHOW_SMALI_DEFAULT] = updated.showSmaliByDefault
            prefs[Keys.RESOLVE_RESOURCE_IDS] = updated.resolveResourceIdsInCode
            prefs[Keys.NATIVE_DISASM_LIMIT_KB] = updated.autoDisassembleNativeLimitKb
        }
    }
}
