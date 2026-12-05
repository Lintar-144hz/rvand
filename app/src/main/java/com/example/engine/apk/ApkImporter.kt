package com.example.engine.apk

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID
import kotlin.coroutines.coroutineContext

data class ImportedApkFile(
    val projectId: String,
    val displayName: String,
    val localFile: File,
    val fileSizeBytes: Long,
    val sha256: String,
    val md5: String
)

class ApkImporter(private val projectsRootDir: File) {

    suspend fun importFromUri(
        contentResolver: ContentResolver,
        uri: Uri,
        maxSizeBytes: Long,
        onProgress: (Long) -> Unit = {}
    ): ImportedApkFile = withContext(Dispatchers.IO) {
        val displayName = resolveDisplayName(contentResolver, uri) ?: "imported.apk"
        val projectId = UUID.randomUUID().toString().take(12)
        val projectDir = File(projectsRootDir, projectId).apply { mkdirs() }
        val targetFile = File(projectDir, "source.apk")

        try {
            contentResolver.openInputStream(uri)?.use { input ->
                streamAndHash(input, targetFile, maxSizeBytes, onProgress)
            } ?: throw IllegalStateException("Unable to open input stream for selected URI.")

            validateZipMagic(targetFile)
            val hashes = computeFileHashes(targetFile)

            ImportedApkFile(
                projectId = projectId,
                displayName = displayName,
                localFile = targetFile,
                fileSizeBytes = targetFile.length(),
                sha256 = hashes.first,
                md5 = hashes.second
            )
        } catch (t: Throwable) {
            projectDir.deleteRecursively()
            throw t
        }
    }

    suspend fun importFromLocalFile(
        sourceFile: File,
        displayName: String,
        maxSizeBytes: Long,
        onProgress: (Long) -> Unit = {}
    ): ImportedApkFile = withContext(Dispatchers.IO) {
        require(sourceFile.exists() && sourceFile.canRead()) {
            "Source APK is unreadable: ${sourceFile.name}"
        }
        val projectId = UUID.randomUUID().toString().take(12)
        val projectDir = File(projectsRootDir, projectId).apply { mkdirs() }
        val targetFile = File(projectDir, "source.apk")

        try {
            FileInputStream(sourceFile).use { input ->
                streamAndHash(input, targetFile, maxSizeBytes, onProgress)
            }
            validateZipMagic(targetFile)
            val hashes = computeFileHashes(targetFile)
            ImportedApkFile(
                projectId = projectId,
                displayName = displayName,
                localFile = targetFile,
                fileSizeBytes = targetFile.length(),
                sha256 = hashes.first,
                md5 = hashes.second
            )
        } catch (t: Throwable) {
            projectDir.deleteRecursively()
            throw t
        }
    }

    private suspend fun streamAndHash(
        input: InputStream,
        targetFile: File,
        maxSizeBytes: Long,
        onProgress: (Long) -> Unit
    ) {
        val buffer = ByteArray(64 * 1024)
        var totalBytes = 0L
        FileOutputStream(targetFile).use { output ->
            while (true) {
                coroutineContext.ensureActive()
                val read = input.read(buffer)
                if (read <= 0) break
                totalBytes += read
                if (totalBytes > maxSizeBytes) {
                    throw IllegalArgumentException(
                        "APK exceeds configured size limit (${maxSizeBytes / (1024 * 1024)} MB)."
                    )
                }
                output.write(buffer, 0, read)
                onProgress(totalBytes)
            }
        }
        if (totalBytes < 22L) {
            throw IllegalArgumentException("File is too small to be a valid APK/ZIP archive.")
        }
    }

    private fun validateZipMagic(file: File) {
        val header = ByteArray(4)
        FileInputStream(file).use { fis ->
            val read = fis.read(header)
            if (read < 4 ||
                header[0] != 0x50.toByte() ||
                header[1] != 0x4B.toByte()
            ) {
                throw IllegalArgumentException("Invalid archive signature: file is not a valid ZIP/APK.")
            }
        }
    }

    fun computeFileHashes(file: File): Pair<String, String> {
        val sha256Digest = MessageDigest.getInstance("SHA-256")
        val md5Digest = MessageDigest.getInstance("MD5")
        val buffer = ByteArray(64 * 1024)
        FileInputStream(file).use { fis ->
            while (true) {
                val read = fis.read(buffer)
                if (read <= 0) break
                sha256Digest.update(buffer, 0, read)
                md5Digest.update(buffer, 0, read)
            }
        }
        return sha256Digest.digest().toHex() to md5Digest.digest().toHex()
    }

    private fun resolveDisplayName(contentResolver: ContentResolver, uri: Uri): String? {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) return cursor.getString(idx)
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}
