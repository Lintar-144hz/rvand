package com.example.engine.report

import com.example.model.AnalysisReport
import com.example.model.ApkMetadata
import com.example.model.ArscTableSummary
import com.example.model.DecodedManifest
import com.example.model.DexAnalysisIndex
import com.example.model.ElfAnalysisResult
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class ReportGenerator {

    fun generateReport(
        apk: ApkMetadata,
        manifest: DecodedManifest?,
        arsc: ArscTableSummary?,
        dexIndex: DexAnalysisIndex?,
        elfResults: Map<String, ElfAnalysisResult>
    ): AnalysisReport {
        val isoFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val timestamp = isoFmt.format(Date())

        val md = buildString {
            appendLine("# Reverse Lab Static Analysis Report")
            appendLine("- **Generated**: $timestamp")
            appendLine("- **File**: `${apk.displayName}` (${formatBytes(apk.fileSizeBytes)})")
            appendLine("- **SHA-256**: `${apk.sha256}`")
            appendLine("- **MD5**: `${apk.md5}`")
            appendLine()

            appendLine("## 1. APK Structure & Signing")
            appendLine("- **ZIP Entries**: ${apk.entryCount}")
            appendLine("- **DEX Files (${apk.dexFiles.size})**: ${apk.dexFiles.joinToString(", ").ifEmpty { "None" }} (Multidex: ${apk.isMultidex})")
            appendLine("- **Native ABIs**: ${apk.nativeAbis.joinToString(", ").ifEmpty { "None" }}")
            appendLine("- **Signature Schemes**: ${apk.signatureSchemes.joinToString(", ").ifEmpty { "Unsigned" }}")
            if (apk.certificates.isNotEmpty()) {
                appendLine("### Certificates")
                apk.certificates.forEach { cert ->
                    appendLine("- **${cert.aliasFile}**: `${cert.subjectDn}` (SHA-256: `${cert.sha256Fingerprint}`, Valid: `${cert.validFrom}` -> `${cert.validUntil}`)")
                }
            }
            if (apk.structuralWarnings.isNotEmpty()) {
                appendLine("### Structural Warnings")
                apk.structuralWarnings.forEach { appendLine("- $it") }
            }
            appendLine()

            appendLine("## 2. AndroidManifest Summary")
            if (manifest != null) {
                appendLine("- **Package**: `${manifest.packageName}`")
                appendLine("- **Version**: `${manifest.versionName ?: "?"}` (code `${manifest.versionCode ?: "?"}`)")
                appendLine("- **SDK**: minSdk=${manifest.minSdk ?: "?"}, targetSdk=${manifest.targetSdk ?: "?"}, compileSdk=${manifest.compileSdk ?: "?"}")
                appendLine("- **Debuggable**: ${manifest.debuggable} | **AllowBackup**: ${manifest.allowBackup} | **CleartextTraffic**: ${manifest.usesCleartextTraffic}")
                appendLine("- **Permissions**: ${manifest.permissions.size} total (${manifest.permissions.count { it.isDangerousOrSensitive }} dangerous/sensitive)")
                val exportedTotal = manifest.activities.count { it.effectivelyExported } +
                    manifest.services.count { it.effectivelyExported } +
                    manifest.receivers.count { it.effectivelyExported } +
                    manifest.providers.count { it.effectivelyExported }
                appendLine("- **Components**: ${manifest.activities.size} Activities, ${manifest.services.size} Services, ${manifest.receivers.size} Receivers, ${manifest.providers.size} Providers ($exportedTotal effectively exported)")
            } else {
                appendLine("- Manifest could not be decoded.")
            }
            appendLine()

            appendLine("## 3. DEX Bytecode & Protection Analysis")
            if (dexIndex != null) {
                appendLine("- **Total Classes**: ${dexIndex.classes.size}")
                appendLine("- **Total Methods**: ${dexIndex.totalMethods}")
                appendLine("- **Total Fields**: ${dexIndex.totalFields}")
                appendLine("- **Indexed Strings**: ${dexIndex.strings.size}")
                appendLine("- **Kotlin Metadata Detected**: ${dexIndex.hasKotlinMetadata}")
                appendLine("- **Minified / Obfuscated Classes (heuristic)**: ${dexIndex.obfuscatedClassCount}")
                appendLine("- **Classes Missing Debug SourceFile**: ${dexIndex.missingDebugInfoCount}")
                if (dexIndex.headers.isNotEmpty()) {
                    appendLine("### DEX Headers")
                    dexIndex.headers.forEach { h ->
                        appendLine("- `${h.dexFileName}` v${h.dexVersion}: ${h.classDefsCount} classes, ${h.methodIdsCount} methods, ${h.stringIdsCount} strings, checksum=0x${h.checksum.toString(16)}")
                    }
                }
            } else {
                appendLine("- No DEX bytecode indexed.")
            }
            appendLine()

            appendLine("## 4. Resources & Native Libraries")
            appendLine("- **resources.arsc Entries**: ${arsc?.totalEntries ?: 0} across ${arsc?.typeGroups?.size ?: 0} types")
            appendLine("- **Native .so Files (${apk.nativeLibPaths.size})**:")
            apk.nativeLibPaths.forEach { path ->
                val analyzed = elfResults[path]
                if (analyzed != null) {
                    appendLine("  - `$path` (${analyzed.header.machine}, ${analyzed.exportedSymbols.size} exports, ${analyzed.importedSymbols.size} imports, deps: ${analyzed.neededLibraries.joinToString(", ")})")
                } else {
                    appendLine("  - `$path` (pending on-demand ELF inspection)")
                }
            }
            appendLine()

            appendLine("## 5. Analysis Limitations & Disclaimers")
            appendLine("- **Static Analysis Only**: Imported APKs are never executed on-device; dynamic runtime unpacking, reflection-only targets, or encrypted dex payloads loaded via custom `ClassLoader` cannot be statically reconstructed.")
            appendLine("- **Decompilation Fidelity**: Java-like output is reconstructed from Dalvik bytecode registers and CFG structures; R8/ProGuard optimizations, synthetic lambdas, and stripped debug symbols may reduce identifier readability.")
            appendLine("- **Native Binaries**: ELF inspection parses headers, sections, symbols, relocations, strings, and bounded ARM64 instruction disassembly; full C/C++ decompilation is not provided.")
            appendLine("- **Bounded Resource Limits**: Large string pools, resource bags, and `.text` disassembly are capped to maintain mobile memory safety.")
        }

        val json = buildString {
            append("{\n")
            append("  \"generatedAt\": \"${escapeJson(timestamp)}\",\n")
            append("  \"displayName\": \"${escapeJson(apk.displayName)}\",\n")
            append("  \"fileSizeBytes\": ${apk.fileSizeBytes},\n")
            append("  \"sha256\": \"${escapeJson(apk.sha256)}\",\n")
            append("  \"packageName\": \"${escapeJson(manifest?.packageName ?: "unknown")}\",\n")
            append("  \"versionName\": \"${escapeJson(manifest?.versionName ?: "")}\",\n")
            append("  \"versionCode\": ${manifest?.versionCode ?: 0},\n")
            append("  \"minSdk\": ${manifest?.minSdk ?: 0},\n")
            append("  \"targetSdk\": ${manifest?.targetSdk ?: 0},\n")
            append("  \"dexFiles\": ${apk.dexFiles.size},\n")
            append("  \"isMultidex\": ${apk.isMultidex},\n")
            append("  \"classCount\": ${dexIndex?.classes?.size ?: 0},\n")
            append("  \"methodCount\": ${dexIndex?.totalMethods ?: 0},\n")
            append("  \"obfuscatedClassCount\": ${dexIndex?.obfuscatedClassCount ?: 0},\n")
            append("  \"nativeLibraries\": ${apk.nativeLibPaths.size},\n")
            append("  \"resourceEntries\": ${arsc?.totalEntries ?: 0}\n")
            append("}")
        }

        return AnalysisReport(
            projectId = apk.projectId,
            generatedAtIso = timestamp,
            markdownReport = md,
            jsonReport = json
        )
    }

    private fun formatBytes(bytes: Long): String {
        return when {
            bytes >= 1024 * 1024 -> "%.2f MB".format(bytes / (1024.0 * 1024.0))
            bytes >= 1024 -> "%.1f KB".format(bytes / 1024.0)
            else -> "$bytes B"
        }
    }

    private fun escapeJson(s: String): String =
        s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
}
