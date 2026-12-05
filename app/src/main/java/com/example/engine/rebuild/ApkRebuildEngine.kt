package com.example.engine.rebuild

import com.android.apksig.ApkSigner
import com.android.apksig.ApkVerifier
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.example.engine.dex.DexAnalysisEngine
import com.example.engine.dex.DexHeaderValidator
import com.example.model.ApkRebuildResult
import com.example.model.BuildStageLog
import com.example.model.EditableFileKind
import com.example.model.WorkspaceFileDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.FilterOutputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class ApkRebuildEngine(
    private val dexEngine: DexAnalysisEngine,
    private val smaliCompiler: SmaliCompiler = SmaliCompiler(),
    private val editStore: WorkspaceEditStore,
    private val signingKeyManager: LocalSigningKeyManager
) {
    private val headerValidator = DexHeaderValidator()

    suspend fun rebuildAndSignApk(
        projectId: String,
        sourceApkFile: File,
        outputDir: File,
        outputBaseName: String,
        editedDocs: Map<String, WorkspaceFileDocument>,
        minSdkVersion: Int = 24
    ): ApkRebuildResult = withContext(Dispatchers.Default) {
        val stages = mutableListOf<BuildStageLog>()
        val validationErrors = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        fun timestampNow(): String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date())

        fun failResult(originalSha: String): ApkRebuildResult = ApkRebuildResult(
            success = false,
            outputApkPath = null,
            outputApkSizeBytes = 0L,
            originalApkUntouched = sourceApkFile.exists() && computeSha256(sourceApkFile) == originalSha,
            originalApkSha256 = originalSha,
            signatureVerified = false,
            verifiedSchemes = emptyList(),
            stages = stages,
            validationErrors = validationErrors,
            warnings = warnings,
            timestampIso = timestampNow()
        )

        // Stage 1: Original APK Integrity
        if (!sourceApkFile.exists() || !sourceApkFile.isFile) {
            stages.add(BuildStageLog("Original APK Check", false, "Source APK file not found: ${sourceApkFile.absolutePath}"))
            validationErrors.add("Source APK file is missing.")
            return@withContext failResult("")
        }
        val originalShaBefore = computeSha256(sourceApkFile)
        val activeEdits = editedDocs.values.filter { it.isModifiedInWorkspace }
        stages.add(
            BuildStageLog(
                stageName = "Workspace & Source Integrity",
                succeeded = true,
                details = "Source APK SHA-256=${originalShaBefore.take(16)}... • ${activeEdits.size} modified workspace file(s)."
            )
        )

        // Stage 2: Resource & Editability Validation
        val assetOverrides = LinkedHashMap<String, ByteArray>()
        val binaryResourceConflicts = mutableListOf<String>()
        for (doc in activeEdits) {
            if (!doc.kind.isEditable) {
                validationErrors.add("${doc.displayPath}: ${doc.kind.label} is read-only and cannot be compiled.")
                continue
            }
            if (doc.isBinaryCompiledResource) {
                binaryResourceConflicts.add(
                    "${doc.displayPath}: Decoded binary AXML cannot be re-encoded without AAPT2. Discard this edit or edit Smali / plain assets instead."
                )
                continue
            }
            if (doc.kind != EditableFileKind.SMALI) {
                val resCheck = editStore.validateDocumentContent(
                    kind = doc.kind,
                    content = doc.savedContent,
                    isBinaryCompiledResource = false,
                    apiLevel = minSdkVersion
                )
                if (!resCheck.isValid) {
                    resCheck.errors.forEach { err ->
                        validationErrors.add("${doc.displayPath}: $err")
                    }
                } else {
                    val zipEntryName = when {
                        doc.fileKey.startsWith("xml:") -> doc.fileKey.removePrefix("xml:")
                        doc.fileKey.startsWith("asset:") -> doc.fileKey.removePrefix("asset:")
                        else -> doc.displayPath
                    }
                    assetOverrides[zipEntryName] = doc.savedContent.toByteArray(Charsets.UTF_8)
                }
                warnings.addAll(resCheck.warnings.map { "${doc.displayPath}: $it" })
            }
        }
        validationErrors.addAll(binaryResourceConflicts)

        if (validationErrors.isNotEmpty()) {
            stages.add(
                BuildStageLog(
                    stageName = "Resource & Syntax Validation",
                    succeeded = false,
                    details = validationErrors.joinToString("\n")
                )
            )
            return@withContext failResult(originalShaBefore)
        }
        stages.add(
            BuildStageLog(
                stageName = "Resource & Syntax Validation",
                succeeded = true,
                details = "Validated ${assetOverrides.size} modified asset/XML file(s) with 0 errors."
            )
        )

        // Stage 3: Smali Compilation & DEX Patching
        val smaliEdits = activeEdits.filter { it.kind == EditableFileKind.SMALI }
        val patchedDexBytes = LinkedHashMap<String, ByteArray>()
        if (smaliEdits.isNotEmpty()) {
            val editsByDex = LinkedHashMap<String, MutableList<WorkspaceFileDocument>>()
            for (doc in smaliEdits) {
                val dexName = doc.dexFileName
                    ?: doc.classDescriptor?.let { dexEngine.getClassDexName(it) }
                    ?: "classes.dex"
                editsByDex.getOrPut(dexName) { mutableListOf() }.add(doc)
            }

            for ((dexName, docsForDex) in editsByDex) {
                val originalDex = resolveOriginalDex(sourceApkFile, dexName)
                if (originalDex == null) {
                    validationErrors.add("Original DEX '$dexName' could not be loaded from source APK.")
                    continue
                }
                val apiLevel = maxOf(minSdkVersion.coerceIn(21, 35), 26)
                val compiledMap = LinkedHashMap<String, ClassDef>()
                for (doc in docsForDex) {
                    val compileRes = smaliCompiler.compileToClassDef(doc.savedContent, apiLevel)
                    compileRes.fold(
                        onSuccess = { unit ->
                            val targetDesc = doc.classDescriptor ?: unit.classDef.type
                            compiledMap[targetDesc] = unit.classDef
                            if (unit.warnings.isNotEmpty()) {
                                warnings.addAll(unit.warnings.map { "${doc.displayPath}: $it" })
                            }
                        },
                        onFailure = { err ->
                            validationErrors.add("${doc.displayPath}: ${err.message ?: "Smali compilation error"}")
                        }
                    )
                }
                if (validationErrors.isEmpty()) {
                    try {
                        patchedDexBytes[dexName] = smaliCompiler.patchDexFile(
                            originalDex = originalDex,
                            modifiedClasses = compiledMap,
                            apiLevel = apiLevel
                        )
                    } catch (e: Exception) {
                        validationErrors.add("Failed writing patched $dexName: ${e.message ?: "DEX serialization error"}")
                    }
                }
            }

            if (validationErrors.isNotEmpty()) {
                stages.add(
                    BuildStageLog(
                        stageName = "Smali Assembly & DEX Patching",
                        succeeded = false,
                        details = validationErrors.joinToString("\n")
                    )
                )
                return@withContext failResult(originalShaBefore)
            }
            stages.add(
                BuildStageLog(
                    stageName = "Smali Assembly & DEX Patching",
                    succeeded = true,
                    details = "Compiled ${smaliEdits.size} Smali class(es) into ${patchedDexBytes.keys.joinToString(", ")}."
                )
            )
        } else {
            stages.add(
                BuildStageLog(
                    stageName = "Smali Assembly & DEX Patching",
                    succeeded = true,
                    details = "No Smali classes modified; existing DEX bytecode preserved."
                )
            )
        }

        // Stage 4: ZIP Repackaging & 4-byte / 4096-byte Alignment
        outputDir.mkdirs()
        val safeBase = outputBaseName.removeSuffix(".apk").replace(Regex("[^A-Za-z0-9._-]"), "_")
        val unsignedFile = File(outputDir, "${safeBase}-unsigned.apk")
        val signedFile = File(outputDir, "${safeBase}-rebuilt-signed.apk")
        unsignedFile.delete()
        signedFile.delete()

        try {
            repackageAndAlignZip(
                sourceApkFile = sourceApkFile,
                unsignedOutFile = unsignedFile,
                patchedDexBytes = patchedDexBytes,
                assetOverrides = assetOverrides
            )
            stages.add(
                BuildStageLog(
                    stageName = "Archive Repackaging & Alignment",
                    succeeded = true,
                    details = "Packaged & aligned ${unsignedFile.name} (${unsignedFile.length()} bytes); stripped stale META-INF signatures."
                )
            )
        } catch (e: Exception) {
            stages.add(
                BuildStageLog(
                    stageName = "Archive Repackaging & Alignment",
                    succeeded = false,
                    details = "ZIP packaging failed: ${e.message ?: e::class.java.simpleName}"
                )
            )
            validationErrors.add("ZIP packaging failed: ${e.message}")
            unsignedFile.delete()
            return@withContext failResult(originalShaBefore)
        }

        // Stage 5: Sign with Local Signing Key (ApkSigner v1 + v2 + v3)
        try {
            val creds = signingKeyManager.getOrCreateCredentials()
            val signerConfig = ApkSigner.SignerConfig.Builder(
                "REVERSE_LAB",
                creds.privateKey,
                listOf(creds.certificate)
            ).build()

            ApkSigner.Builder(listOf(signerConfig))
                .setInputApk(unsignedFile)
                .setOutputApk(signedFile)
                .setMinSdkVersion(minSdkVersion.coerceIn(21, 35))
                .setV1SigningEnabled(true)
                .setV2SigningEnabled(true)
                .setV3SigningEnabled(true)
                .setDebuggableApkPermitted(true)
                .setAlignmentPreserved(true)
                .setLibraryPageAlignmentBytes(4096)
                .setCreatedBy("Reverse Lab Rebuild Engine")
                .build()
                .sign()

            unsignedFile.delete()
            stages.add(
                BuildStageLog(
                    stageName = "APK Signing (v1/v2/v3)",
                    succeeded = true,
                    details = "Signed ${signedFile.name} with local RSA-2048 key (${creds.certSha256Fingerprint.take(23)}...)."
                )
            )
        } catch (e: Exception) {
            stages.add(
                BuildStageLog(
                    stageName = "APK Signing (v1/v2/v3)",
                    succeeded = false,
                    details = "ApkSigner failed: ${e.message ?: e::class.java.simpleName}"
                )
            )
            validationErrors.add("APK signing failed: ${e.message}")
            unsignedFile.delete()
            signedFile.delete()
            return@withContext failResult(originalShaBefore)
        }

        // Stage 6: Verify Signature Cryptographically (ApkVerifier)
        val verifiedSchemes = mutableListOf<String>()
        var sigVerified = false
        try {
            val verifyResult = ApkVerifier.Builder(signedFile)
                .setMinCheckedPlatformVersion(minSdkVersion.coerceIn(18, 35))
                .build()
                .verify()
            if (verifyResult.isVerifiedUsingV1Scheme) verifiedSchemes.add("v1 (JAR)")
            if (verifyResult.isVerifiedUsingV2Scheme) verifiedSchemes.add("v2 (APK Sig Block)")
            if (verifyResult.isVerifiedUsingV3Scheme) verifiedSchemes.add("v3 (Key Rotation)")
            verifyResult.warnings.forEach { w -> warnings.add("ApkVerifier warning: $w") }

            if (!verifyResult.isVerified || verifyResult.containsErrors()) {
                val errMsgs = verifyResult.allErrors.map { it.toString() }
                validationErrors.addAll(errMsgs.ifEmpty { listOf("ApkVerifier rejected signature.") })
                stages.add(
                    BuildStageLog(
                        stageName = "Signature Verification",
                        succeeded = false,
                        details = validationErrors.joinToString("\n")
                    )
                )
                return@withContext failResult(originalShaBefore)
            }
            sigVerified = true
            stages.add(
                BuildStageLog(
                    stageName = "Signature Verification",
                    succeeded = true,
                    details = "Verified cleanly via ${verifiedSchemes.joinToString(", ")}."
                )
            )
        } catch (e: Exception) {
            stages.add(
                BuildStageLog(
                    stageName = "Signature Verification",
                    succeeded = false,
                    details = "ApkVerifier failed: ${e.message}"
                )
            )
            validationErrors.add("ApkVerifier exception: ${e.message}")
            return@withContext failResult(originalShaBefore)
        }

        // Stage 7: Confirm Original APK Untouched
        val originalShaAfter = computeSha256(sourceApkFile)
        val untouched = originalShaAfter == originalShaBefore
        stages.add(
            BuildStageLog(
                stageName = "Original APK Safety Check",
                succeeded = untouched,
                details = if (untouched) {
                    "Original APK unchanged (SHA-256 preserved)."
                } else {
                    "WARNING: Original APK hash changed unexpectedly!"
                }
            )
        )

        ApkRebuildResult(
            success = sigVerified && untouched && validationErrors.isEmpty(),
            outputApkPath = signedFile.absolutePath,
            outputApkSizeBytes = signedFile.length(),
            originalApkUntouched = untouched,
            originalApkSha256 = originalShaBefore,
            signatureVerified = sigVerified,
            verifiedSchemes = verifiedSchemes,
            stages = stages,
            validationErrors = validationErrors,
            warnings = warnings,
            timestampIso = timestampNow()
        )
    }

    private fun resolveOriginalDex(sourceApkFile: File, dexName: String): DexBackedDexFile? {
        dexEngine.getOriginalDexFile(dexName)?.let { return it }
        return ZipFile(sourceApkFile).use { zip ->
            val entry = zip.getEntry(dexName) ?: return null
            val bytes = zip.getInputStream(entry).use { it.readBytes() }
            val hdr = headerValidator.inspectHeader(dexName, bytes)
            val dexVer = hdr.dexVersion.toIntOrNull() ?: 35
            val api = when {
                dexVer >= 41 -> 35
                dexVer >= 39 -> 28
                dexVer >= 38 -> 26
                else -> 24
            }
            DexBackedDexFile(Opcodes.forApi(api), bytes)
        }
    }

    private fun repackageAndAlignZip(
        sourceApkFile: File,
        unsignedOutFile: File,
        patchedDexBytes: Map<String, ByteArray>,
        assetOverrides: Map<String, ByteArray>
    ) {
        val writtenNames = HashSet<String>()
        val countingOut = CountingOutputStream(BufferedOutputStream(FileOutputStream(unsignedOutFile)))
        ZipOutputStream(countingOut).use { zos ->
            ZipFile(sourceApkFile).use { srcZip ->
                val entries = srcZip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    val name = entry.name
                    if (isSignatureEntry(name)) continue
                    if (entry.isDirectory) {
                        zos.putNextEntry(ZipEntry(name))
                        zos.closeEntry()
                        writtenNames.add(name)
                        continue
                    }

                    val overrideBytes = patchedDexBytes[name] ?: assetOverrides[name]
                    val bytes = overrideBytes ?: srcZip.getInputStream(entry).use { it.readBytes() }
                    val shouldStoreUncompressed = entry.method == ZipEntry.STORED ||
                        name == "resources.arsc" ||
                        name.endsWith(".so", ignoreCase = true)

                    writeZipEntryAligned(
                        zos = zos,
                        countingOut = countingOut,
                        name = name,
                        bytes = bytes,
                        storeUncompressed = shouldStoreUncompressed,
                        time = entry.time
                    )
                    writtenNames.add(name)
                }
            }

            // Write any newly added overrides that were not already in source APK
            for ((name, bytes) in patchedDexBytes + assetOverrides) {
                if (!writtenNames.contains(name)) {
                    val store = name == "resources.arsc" || name.endsWith(".so", ignoreCase = true)
                    writeZipEntryAligned(
                        zos = zos,
                        countingOut = countingOut,
                        name = name,
                        bytes = bytes,
                        storeUncompressed = store,
                        time = System.currentTimeMillis()
                    )
                }
            }
        }
    }

    private fun writeZipEntryAligned(
        zos: ZipOutputStream,
        countingOut: CountingOutputStream,
        name: String,
        bytes: ByteArray,
        storeUncompressed: Boolean,
        time: Long
    ) {
        val outEntry = ZipEntry(name).apply {
            if (time > 0) this.time = time
        }
        if (storeUncompressed) {
            outEntry.method = ZipEntry.STORED
            outEntry.size = bytes.size.toLong()
            outEntry.compressedSize = bytes.size.toLong()
            val crc = CRC32().apply { update(bytes) }
            outEntry.crc = crc.value

            val alignBoundary = if (name.endsWith(".so", ignoreCase = true)) 4096 else 4
            zos.flush()
            val nameLen = name.toByteArray(Charsets.UTF_8).size
            val dataOffsetWithoutExtra = countingOut.bytesWritten + 30L + nameLen
            val remainder = (dataOffsetWithoutExtra % alignBoundary).toInt()
            if (remainder != 0) {
                val pad = alignBoundary - remainder
                outEntry.extra = ByteArray(pad)
            }
        } else {
            outEntry.method = ZipEntry.DEFLATED
        }
        zos.putNextEntry(outEntry)
        zos.write(bytes)
        zos.closeEntry()
    }

    private fun isSignatureEntry(name: String): Boolean {
        val upper = name.uppercase(Locale.US)
        return upper == "META-INF/MANIFEST.MF" ||
            (upper.startsWith("META-INF/") && (
                upper.endsWith(".SF") ||
                    upper.endsWith(".RSA") ||
                    upper.endsWith(".DSA") ||
                    upper.endsWith(".EC") ||
                    upper.endsWith(".SIG")
                ))
    }

    private fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            var read = input.read(buf)
            while (read > 0) {
                digest.update(buf, 0, read)
                read = input.read(buf)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private class CountingOutputStream(out: OutputStream) : FilterOutputStream(out) {
        var bytesWritten: Long = 0L
            private set

        override fun write(b: Int) {
            out.write(b)
            bytesWritten++
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            out.write(b, off, len)
            bytesWritten += len
        }
    }
}
