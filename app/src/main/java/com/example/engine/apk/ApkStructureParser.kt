package com.example.engine.apk

import com.example.model.ApkMetadata
import com.example.model.CertificateInfo
import com.example.model.EntryCategory
import com.example.model.ZipEntryInfo
import java.io.ByteArrayInputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

data class ParsedApkArchive(
    val metadata: ApkMetadata,
    val entries: List<ZipEntryInfo>
)

class ApkStructureParser {

    companion object {
        private const val MAX_ZIP_ENTRIES = 100_000
        private const val APK_SIG_BLOCK_MAGIC = "APK Sig Block 42"
        private const val APK_SIG_V2_ID = 0x7109871a
        private const val APK_SIG_V3_ID = 0xf05368c0.toInt()
        private const val APK_SIG_V31_ID = 0x1b93ad61
        private const val SOURCE_STAMP_V1_ID = 0x42726577
        private const val SOURCE_STAMP_V2_ID = 0x6dff800d
        private const val MAX_ENTRY_READ_BYTES = 128L * 1024 * 1024
    }

    fun parseArchive(
        apkFile: File,
        projectId: String,
        displayName: String,
        sha256: String,
        md5: String,
        importedAtEpochMs: Long
    ): ParsedApkArchive {
        val warnings = mutableListOf<String>()
        val entries = mutableListOf<ZipEntryInfo>()
        val dexFiles = mutableListOf<String>()
        val nativeAbis = linkedSetOf<String>()
        val nativeLibPaths = mutableListOf<String>()
        val v1CertFiles = mutableListOf<String>()
        var hasResourcesArsc = false
        var hasManifest = false
        var hasV1ManifestMf = false

        ZipFile(apkFile).use { zip ->
            val enumEntries = zip.entries()
            var count = 0
            while (enumEntries.hasMoreElements()) {
                val entry = enumEntries.nextElement()
                count++
                if (count > MAX_ZIP_ENTRIES) {
                    warnings.add("Archive exceeds $MAX_ZIP_ENTRIES entries; remaining entries truncated.")
                    break
                }

                val name = entry.name
                if (isSuspiciousPath(name)) {
                    warnings.add("Blocked suspicious ZIP path traversal entry: $name")
                    continue
                }

                val category = categorizeEntry(name)
                if (name == "AndroidManifest.xml") hasManifest = true
                if (name == "resources.arsc") hasResourcesArsc = true
                if (name == "META-INF/MANIFEST.MF") hasV1ManifestMf = true
                if (name.matches(Regex("^classes\\d*\\.dex$"))) {
                    dexFiles.add(name)
                }
                if (name.startsWith("lib/") && name.endsWith(".so") && !entry.isDirectory) {
                    nativeLibPaths.add(name)
                    val parts = name.split('/')
                    if (parts.size >= 3) {
                        nativeAbis.add(parts[1])
                    }
                }
                if (name.startsWith("META-INF/") &&
                    (name.endsWith(".RSA", true) || name.endsWith(".DSA", true) || name.endsWith(".EC", true))
                ) {
                    v1CertFiles.add(name)
                }

                entries.add(
                    ZipEntryInfo(
                        name = name,
                        compressedSize = entry.compressedSize.coerceAtLeast(0L),
                        uncompressedSize = entry.size.coerceAtLeast(0L),
                        crc32 = entry.crc,
                        compressionMethod = when (entry.method) {
                            ZipEntry.STORED -> "STORED"
                            ZipEntry.DEFLATED -> "DEFLATED"
                            else -> "METHOD_${entry.method}"
                        },
                        isDirectory = entry.isDirectory,
                        category = category
                    )
                )
            }

            dexFiles.sortWith(compareBy({ dexOrderIndex(it) }, { it }))

            if (!hasManifest) {
                warnings.add("Missing AndroidManifest.xml at archive root.")
            }
            if (dexFiles.isEmpty()) {
                warnings.add("No root classes*.dex bytecode files found (native-only, split, or packed APK).")
            }

            val signatureSchemes = mutableListOf<String>()
            val certificates = mutableListOf<CertificateInfo>()

            if (hasV1ManifestMf && v1CertFiles.isNotEmpty()) {
                signatureSchemes.add("v1 (JAR Signing)")
                for (certEntryName in v1CertFiles) {
                    val ze = zip.getEntry(certEntryName) ?: continue
                    if (ze.size > 2L * 1024 * 1024) continue
                    val bytes = zip.getInputStream(ze).use { it.readBytes() }
                    certificates.addAll(parsePkcs7Certificates(certEntryName, bytes, warnings))
                }
            }

            val sigBlockResult = inspectApkSigningBlock(apkFile, warnings)
            signatureSchemes.addAll(sigBlockResult.schemes)
            if (certificates.isEmpty() && sigBlockResult.certificates.isNotEmpty()) {
                certificates.addAll(sigBlockResult.certificates)
            } else if (sigBlockResult.certificates.isNotEmpty()) {
                val existingFingerprints = certificates.map { it.sha256Fingerprint }.toSet()
                sigBlockResult.certificates.forEach { cert ->
                    if (cert.sha256Fingerprint !in existingFingerprints) {
                        certificates.add(cert)
                    }
                }
            }

            if (signatureSchemes.isEmpty()) {
                warnings.add("No APK v1/v2/v3 signature detected (unsigned archive).")
            }

            val metadata = ApkMetadata(
                projectId = projectId,
                displayName = displayName,
                localApkPath = apkFile.absolutePath,
                fileSizeBytes = apkFile.length(),
                sha256 = sha256,
                md5 = md5,
                entryCount = entries.size,
                dexFiles = dexFiles,
                isMultidex = dexFiles.size > 1,
                nativeAbis = nativeAbis.sorted(),
                nativeLibPaths = nativeLibPaths.sorted(),
                hasResourcesArsc = hasResourcesArsc,
                hasManifest = hasManifest,
                signatureSchemes = signatureSchemes.distinct(),
                certificates = certificates,
                structuralWarnings = warnings,
                importedAtEpochMs = importedAtEpochMs
            )

            return ParsedApkArchive(
                metadata = metadata,
                entries = entries.sortedWith(compareBy({ it.category.ordinal }, { it.name }))
            )
        }
    }

    fun readEntryBytesSafe(apkFile: File, entryName: String, maxBytes: Long = MAX_ENTRY_READ_BYTES): ByteArray? {
        if (isSuspiciousPath(entryName)) return null
        ZipFile(apkFile).use { zip ->
            val entry = zip.getEntry(entryName) ?: return null
            if (entry.isDirectory) return null
            if (entry.size > maxBytes) {
                throw IllegalStateException("Entry $entryName (${entry.size} bytes) exceeds safe memory cap ($maxBytes bytes).")
            }
            return zip.getInputStream(entry).use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                var total = 0L
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > maxBytes) {
                        throw IllegalStateException("Decompressed stream for $entryName exceeded safe cap ($maxBytes bytes).")
                    }
                    out.write(buf, 0, read)
                }
                out.toByteArray()
            }
        }
    }

    private fun isSuspiciousPath(name: String): Boolean {
        if (name.startsWith("/") || name.startsWith("\\")) return true
        val segments = name.split('/', '\\')
        return segments.any { it == ".." }
    }

    private fun categorizeEntry(name: String): EntryCategory {
        return when {
            name == "AndroidManifest.xml" -> EntryCategory.MANIFEST
            name.endsWith(".dex", ignoreCase = true) -> EntryCategory.DEX
            name == "resources.arsc" || name.startsWith("res/") -> EntryCategory.RESOURCES
            name.startsWith("assets/") -> EntryCategory.ASSETS
            name.startsWith("lib/") && name.endsWith(".so") -> EntryCategory.NATIVE
            name.startsWith("META-INF/") -> EntryCategory.SIGNATURE
            else -> EntryCategory.OTHER
        }
    }

    private fun dexOrderIndex(name: String): Int {
        if (name == "classes.dex") return 1
        val num = name.removePrefix("classes").removeSuffix(".dex").toIntOrNull()
        return num ?: Int.MAX_VALUE
    }

    private fun parsePkcs7Certificates(
        aliasFile: String,
        bytes: ByteArray,
        warnings: MutableList<String>
    ): List<CertificateInfo> {
        return try {
            val cf = CertificateFactory.getInstance("X.509")
            val certs = cf.generateCertificates(ByteArrayInputStream(bytes))
            certs.filterIsInstance<X509Certificate>().map { cert ->
                toCertificateInfo(aliasFile, cert)
            }
        } catch (e: Exception) {
            warnings.add("Could not parse v1 certificate $aliasFile: ${e.message}")
            emptyList()
        }
    }

    private data class SigningBlockResult(
        val schemes: List<String>,
        val certificates: List<CertificateInfo>
    )

    private fun inspectApkSigningBlock(
        apkFile: File,
        warnings: MutableList<String>
    ): SigningBlockResult {
        val schemes = mutableListOf<String>()
        val certs = mutableListOf<CertificateInfo>()
        try {
            RandomAccessFile(apkFile, "r").use { raf ->
                val len = raf.length()
                if (len < 22) return SigningBlockResult(schemes, certs)

                val searchWindow = minOf(len, 65536L + 22L).toInt()
                val tail = ByteArray(searchWindow)
                raf.seek(len - searchWindow)
                raf.readFully(tail)

                var eocdOffsetInTail = -1
                for (i in searchWindow - 22 downTo 0) {
                    if (tail[i] == 0x50.toByte() &&
                        tail[i + 1] == 0x4b.toByte() &&
                        tail[i + 2] == 0x05.toByte() &&
                        tail[i + 3] == 0x06.toByte()
                    ) {
                        val commentLen = (tail[i + 20].toInt() and 0xFF) or
                            ((tail[i + 21].toInt() and 0xFF) shl 8)
                        if (i + 22 + commentLen == searchWindow) {
                            eocdOffsetInTail = i
                            break
                        }
                    }
                }
                if (eocdOffsetInTail < 0) return SigningBlockResult(schemes, certs)

                val centralDirOffset = ByteBuffer.wrap(tail, eocdOffsetInTail + 16, 4)
                    .order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL

                if (centralDirOffset < 32L || centralDirOffset > len) {
                    return SigningBlockResult(schemes, certs)
                }

                // Footer of APK Signing Block: 8-byte sizeOfBlock + 16-byte "APK Sig Block 42"
                val footer = ByteArray(24)
                raf.seek(centralDirOffset - 24L)
                raf.readFully(footer)
                val magic = String(footer, 8, 16, Charsets.US_ASCII)
                if (magic != APK_SIG_BLOCK_MAGIC) {
                    return SigningBlockResult(schemes, certs)
                }

                val sizeOfBlock = ByteBuffer.wrap(footer, 0, 8)
                    .order(ByteOrder.LITTLE_ENDIAN).long
                val totalBlockBytes = sizeOfBlock + 8L
                if (sizeOfBlock < 24L || totalBlockBytes > centralDirOffset || totalBlockBytes > 16L * 1024 * 1024) {
                    return SigningBlockResult(schemes, certs)
                }

                val blockStart = centralDirOffset - totalBlockBytes
                val pairsRegionSize = (sizeOfBlock - 24L).toInt()
                val pairsBytes = ByteArray(pairsRegionSize)
                raf.seek(blockStart + 8L)
                raf.readFully(pairsBytes)

                val buf = ByteBuffer.wrap(pairsBytes).order(ByteOrder.LITTLE_ENDIAN)
                while (buf.remaining() >= 12) {
                    val pairLen = buf.long
                    if (pairLen < 4 || pairLen > buf.remaining()) break
                    val id = buf.int
                    val valueLen = (pairLen - 4).toInt()
                    val valueBytes = ByteArray(valueLen)
                    buf.get(valueBytes)

                    when (id) {
                        APK_SIG_V2_ID -> {
                            schemes.add("v2 (APK Signature Scheme v2)")
                            certs.addAll(extractV2V3Certificates("APK Sig v2", valueBytes))
                        }
                        APK_SIG_V3_ID -> {
                            schemes.add("v3 (APK Signature Scheme v3)")
                            certs.addAll(extractV2V3Certificates("APK Sig v3", valueBytes))
                        }
                        APK_SIG_V31_ID -> schemes.add("v3.1 (APK Signature Scheme v3.1)")
                        SOURCE_STAMP_V1_ID, SOURCE_STAMP_V2_ID -> schemes.add("SourceStamp")
                    }
                }
            }
        } catch (e: Exception) {
            warnings.add("APK Signing Block inspection skipped: ${e.message}")
        }
        return SigningBlockResult(schemes, certs)
    }

    private fun extractV2V3Certificates(label: String, schemeBlock: ByteArray): List<CertificateInfo> {
        val result = mutableListOf<CertificateInfo>()
        try {
            val buf = ByteBuffer.wrap(schemeBlock).order(ByteOrder.LITTLE_ENDIAN)
            if (buf.remaining() < 4) return result
            val signersLen = buf.int
            if (signersLen <= 0 || signersLen > buf.remaining()) return result
            val signersEnd = buf.position() + signersLen
            val cf = CertificateFactory.getInstance("X.509")

            while (buf.position() < signersEnd && buf.remaining() >= 4) {
                val signerLen = buf.int
                if (signerLen <= 0 || signerLen > buf.remaining()) break
                val signerEnd = buf.position() + signerLen

                if (buf.remaining() < 4) {
                    buf.position(signerEnd)
                    continue
                }
                val signedDataLen = buf.int
                if (signedDataLen > 0 && signedDataLen <= buf.remaining()) {
                    val signedDataEnd = buf.position() + signedDataLen
                    // digests
                    if (buf.remaining() >= 4) {
                        val digestsLen = buf.int
                        if (digestsLen in 0..buf.remaining()) {
                            buf.position(buf.position() + digestsLen)
                        }
                    }
                    // certificates
                    if (buf.remaining() >= 4) {
                        val certsLen = buf.int
                        val certsEnd = (buf.position() + certsLen).coerceAtMost(signedDataEnd)
                        while (buf.position() < certsEnd && buf.remaining() >= 4) {
                            val certLen = buf.int
                            if (certLen <= 0 || certLen > buf.remaining()) break
                            val certBytes = ByteArray(certLen)
                            buf.get(certBytes)
                            val x509 = cf.generateCertificate(ByteArrayInputStream(certBytes)) as? X509Certificate
                            if (x509 != null) {
                                result.add(toCertificateInfo(label, x509))
                            }
                        }
                    }
                }
                buf.position(signerEnd)
            }
        } catch (_: Exception) {
            // Gracefully ignore malformed v2/v3 signer substructures
        }
        return result
    }

    private fun toCertificateInfo(alias: String, cert: X509Certificate): CertificateInfo {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm 'UTC'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val sha256 = MessageDigest.getInstance("SHA-256")
            .digest(cert.encoded)
            .joinToString(":") { "%02X".format(it) }

        return CertificateInfo(
            aliasFile = alias,
            subjectDn = cert.subjectX500Principal.name,
            issuerDn = cert.issuerX500Principal.name,
            serialNumberHex = cert.serialNumber.toString(16).uppercase(Locale.US),
            sigAlgName = cert.sigAlgName,
            publicKeyAlgorithm = cert.publicKey.algorithm,
            validFrom = fmt.format(cert.notBefore),
            validUntil = fmt.format(cert.notAfter),
            sha256Fingerprint = sha256
        )
    }
}
