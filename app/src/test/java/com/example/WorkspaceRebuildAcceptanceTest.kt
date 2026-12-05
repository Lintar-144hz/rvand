package com.example

import com.android.apksig.ApkVerifier
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction11x
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21c
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction22b
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction35c
import com.android.tools.smali.dexlib2.iface.Annotation
import com.android.tools.smali.dexlib2.iface.Field
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.MethodParameter
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference
import com.android.tools.smali.dexlib2.immutable.value.ImmutableIntEncodedValue
import com.android.tools.smali.dexlib2.writer.io.MemoryDataStore
import com.android.tools.smali.dexlib2.writer.pool.DexPool
import com.example.engine.ActiveWorkspace
import com.example.engine.apk.ApkStructureParser
import com.example.engine.dex.DexAnalysisEngine
import com.example.engine.manifest.BinaryXmlDecoder
import com.example.engine.rebuild.ApkRebuildEngine
import com.example.engine.rebuild.LocalSigningKeyManager
import com.example.engine.rebuild.SmaliCompiler
import com.example.engine.rebuild.WorkspaceEditStore
import com.example.engine.report.ReportGenerator
import com.example.engine.resources.ArscParser
import com.example.engine.resources.ResChunks
import com.example.engine.resources.ResValueTypes
import com.example.engine.search.GlobalCodeSearchEngine
import com.example.engine.search.GlobalCodeSearchOptions
import com.example.model.CodeSearchFileType
import com.example.model.EditableFileKind
import com.example.model.WorkspaceFileDocument
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WorkspaceRebuildAcceptanceTest {

    @Test
    fun `global search finds source, smali, and asset lines accurately with regex and case filters`() = runBlocking {
        val tempRoot = createTempWorkDir("search_accept")
        try {
            val apkFile = createSampleApk(File(tempRoot, "source.apk"))
            val (workspace, dexEngine) = analyzeSampleApk(apkFile, "proj_search")
            val searchEngine = GlobalCodeSearchEngine(dexEngine)

            // 1. Search inside Java IR source (not just filename)
            val javaHits = searchEngine.search(
                workspace = workspace,
                editedDocs = emptyMap(),
                options = GlobalCodeSearchOptions(
                    query = "https://api.reverse-lab.local/v1",
                    fileTypeFilter = CodeSearchFileType.JAVA
                )
            ).getOrThrow()
            assertTrue("Expected Java IR content hit", javaHits.isNotEmpty())
            val javaHit = javaHits.first()
            assertTrue(javaHit.lineNumber > 1)
            assertEquals("com.reverse.sample.SecretCalc", javaHit.className)
            val decomp = dexEngine.decompileAndBaksmaliClass(javaHit.classDescriptor!!)!!
            assertTrue(decomp.javaSource.lines()[javaHit.lineNumber - 1].contains("api.reverse-lab.local"))

            // 2. Search inside Smali source with regex
            val smaliRegexHits = searchEngine.search(
                workspace = workspace,
                editedDocs = emptyMap(),
                options = GlobalCodeSearchOptions(
                    query = "add-int/lit8\\s+v\\d+",
                    useRegex = true,
                    fileTypeFilter = CodeSearchFileType.SMALI
                )
            ).getOrThrow()
            assertTrue("Expected Smali regex match", smaliRegexHits.isNotEmpty())
            val smaliHit = smaliRegexHits.first()
            assertTrue(decomp.smaliSource.lines()[smaliHit.lineNumber - 1].contains("add-int/lit8"))

            // 3. Search inside JSON asset with case-sensitivity
            val jsonSensitiveMiss = searchEngine.search(
                workspace = workspace,
                editedDocs = emptyMap(),
                options = GlobalCodeSearchOptions(
                    query = "ENDPOINT_URL",
                    caseSensitive = true,
                    fileTypeFilter = CodeSearchFileType.JSON_TEXT
                )
            ).getOrThrow()
            assertTrue("Case-sensitive uppercase search should not hit lowercase key", jsonSensitiveMiss.isEmpty())

            val jsonSensitiveHit = searchEngine.search(
                workspace = workspace,
                editedDocs = emptyMap(),
                options = GlobalCodeSearchOptions(
                    query = "endpoint_url",
                    caseSensitive = true,
                    fileTypeFilter = CodeSearchFileType.JSON_TEXT
                )
            ).getOrThrow()
            assertEquals(1, jsonSensitiveHit.size)
            assertEquals(2, jsonSensitiveHit.first().lineNumber)
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun `editing smali and json rebuilds a valid signed apk while leaving original apk untouched`() = runBlocking {
        val tempRoot = createTempWorkDir("rebuild_accept")
        try {
            val projectsDir = File(tempRoot, "projects").apply { mkdirs() }
            val signingDir = File(tempRoot, "signing").apply { mkdirs() }
            val apkFile = createSampleApk(File(projectsDir, "proj1/source.apk").apply { parentFile?.mkdirs() })
            val originalShaBefore = sha256File(apkFile)

            val (workspace, dexEngine) = analyzeSampleApk(apkFile, "proj1")
            val smaliCompiler = SmaliCompiler()
            val editStore = WorkspaceEditStore(projectsDir, smaliCompiler)
            val signingMgr = LocalSigningKeyManager(signingDir)
            val rebuildEngine = ApkRebuildEngine(dexEngine, smaliCompiler, editStore, signingMgr)

            // Confirm Java IR is enforced read-only
            val readOnlyAttempt = editStore.saveEdit(
                "proj1",
                WorkspaceFileDocument(
                    fileKey = "java:Lcom/reverse/sample/SecretCalc;",
                    displayPath = "SecretCalc.java",
                    kind = EditableFileKind.JAVA_READONLY,
                    originalContent = "class SecretCalc {}",
                    savedContent = "class SecretCalc { int x = 1; }"
                )
            )
            assertTrue("Java IR must remain read-only", readOnlyAttempt.isFailure)

            // Edit Smali and persist to workspace
            val decomp = dexEngine.decompileAndBaksmaliClass("Lcom/reverse/sample/SecretCalc;")!!
            val patchedSmali = decomp.smaliSource.replace(
                "https://api.reverse-lab.local/v1",
                "https://patched.reverse-lab.local/v2"
            )
            assertTrue(patchedSmali != decomp.smaliSource)
            val smaliDoc = WorkspaceFileDocument(
                fileKey = "smali:${decomp.descriptor}",
                displayPath = "classes.dex/com/reverse/sample/SecretCalc.smali",
                kind = EditableFileKind.SMALI,
                classDescriptor = decomp.descriptor,
                dexFileName = decomp.dexFileName,
                originalContent = decomp.smaliSource,
                savedContent = patchedSmali
            )
            assertTrue(editStore.saveEdit("proj1", smaliDoc).isSuccess)

            // Edit JSON asset and persist to workspace
            val originalJson = "{\n  \"endpoint_url\": \"https://api.reverse-lab.local/v1\"\n}"
            val patchedJson = "{\n  \"endpoint_url\": \"https://patched.reverse-lab.local/v2\"\n}"
            val jsonDoc = WorkspaceFileDocument(
                fileKey = "asset:assets/config.json",
                displayPath = "assets/config.json",
                kind = EditableFileKind.JSON,
                originalContent = originalJson,
                savedContent = patchedJson
            )
            assertTrue(editStore.saveEdit("proj1", jsonDoc).isSuccess)

            // Verify reload from disk reflects workspace edits
            val reloadedEdits = editStore.loadProjectEdits("proj1")
            assertEquals(2, reloadedEdits.size)

            // Rebuild & Sign APK
            val outputDir = File(projectsDir, "proj1/rebuilt")
            val rebuildResult = rebuildEngine.rebuildAndSignApk(
                projectId = "proj1",
                sourceApkFile = apkFile,
                outputDir = outputDir,
                outputBaseName = workspace.metadata.displayName,
                editedDocs = reloadedEdits,
                minSdkVersion = 24
            )

            assertTrue("Rebuild failed: ${rebuildResult.validationErrors}", rebuildResult.success)
            assertTrue(rebuildResult.signatureVerified)
            assertTrue(rebuildResult.verifiedSchemes.isNotEmpty())
            assertTrue(rebuildResult.originalApkUntouched)
            assertEquals(originalShaBefore, sha256File(apkFile))

            val rebuiltFile = File(rebuildResult.outputApkPath!!)
            assertTrue(rebuiltFile.exists())
            assertTrue(rebuiltFile.absolutePath != apkFile.absolutePath)

            // Verify cryptographic signature via ApkVerifier
            val verifyRes = ApkVerifier.Builder(rebuiltFile)
                .setMinCheckedPlatformVersion(24)
                .build()
                .verify()
            assertTrue("ApkVerifier must verify rebuilt APK", verifyRes.isVerified)
            assertFalse("ApkVerifier must report zero errors: ${verifyRes.allErrors}", verifyRes.containsErrors())

            // Re-parse rebuilt APK to verify edited Smali & asset really took effect
            val verifyDexEngine = DexAnalysisEngine()
            val rebuiltIndex = verifyDexEngine.indexApkDexFiles(rebuiltFile, listOf("classes.dex"))
            assertTrue(rebuiltIndex.strings.any { it.value == "https://patched.reverse-lab.local/v2" })
            assertFalse(rebuiltIndex.strings.any { it.value == "https://api.reverse-lab.local/v1" })
            ZipFile(rebuiltFile).use { zip ->
                val cfgBytes = zip.getInputStream(zip.getEntry("assets/config.json")).readBytes()
                assertTrue(cfgBytes.toString(Charsets.UTF_8).contains("patched.reverse-lab.local/v2"))
            }
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun `invalid smali syntax fails build validation accurately and does not claim success`() = runBlocking {
        val tempRoot = createTempWorkDir("invalid_smali_accept")
        try {
            val projectsDir = File(tempRoot, "projects").apply { mkdirs() }
            val signingDir = File(tempRoot, "signing").apply { mkdirs() }
            val apkFile = createSampleApk(File(projectsDir, "proj_bad/source.apk").apply { parentFile?.mkdirs() })
            val (_, dexEngine) = analyzeSampleApk(apkFile, "proj_bad")
            val smaliCompiler = SmaliCompiler()
            val editStore = WorkspaceEditStore(projectsDir, smaliCompiler)
            val signingMgr = LocalSigningKeyManager(signingDir)
            val rebuildEngine = ApkRebuildEngine(dexEngine, smaliCompiler, editStore, signingMgr)

            val decomp = dexEngine.decompileAndBaksmaliClass("Lcom/reverse/sample/SecretCalc;")!!
            val brokenSmali = decomp.smaliSource.replace("return v1", "bogus-invalid-opcode v99, v100")

            val valRes = smaliCompiler.validateSmali(brokenSmali, 26)
            assertFalse("Invalid Smali must fail validation", valRes.isValid)
            assertTrue(valRes.errors.isNotEmpty())

            val brokenDoc = WorkspaceFileDocument(
                fileKey = "smali:${decomp.descriptor}",
                displayPath = "classes.dex/com/reverse/sample/SecretCalc.smali",
                kind = EditableFileKind.SMALI,
                classDescriptor = decomp.descriptor,
                dexFileName = decomp.dexFileName,
                originalContent = decomp.smaliSource,
                savedContent = brokenSmali
            )

            val rebuildResult = rebuildEngine.rebuildAndSignApk(
                projectId = "proj_bad",
                sourceApkFile = apkFile,
                outputDir = File(projectsDir, "proj_bad/rebuilt"),
                outputBaseName = "sample.apk",
                editedDocs = mapOf(brokenDoc.fileKey to brokenDoc),
                minSdkVersion = 24
            )

            assertFalse("Build must fail on invalid Smali", rebuildResult.success)
            assertFalse(rebuildResult.signatureVerified)
            assertTrue(rebuildResult.validationErrors.isNotEmpty())
            assertTrue(rebuildResult.stages.any { !it.succeeded && it.stageName.contains("Smali", ignoreCase = true) })
            assertTrue(rebuildResult.originalApkUntouched)
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    private fun createTempWorkDir(prefix: String): File {
        val dir = File(System.getProperty("java.io.tmpdir"), "${prefix}_${System.nanoTime()}")
        dir.mkdirs()
        return dir
    }

    private suspend fun analyzeSampleApk(apkFile: File, projectId: String): Pair<ActiveWorkspace, DexAnalysisEngine> {
        val structureParser = ApkStructureParser()
        val arscParser = ArscParser()
        val xmlDecoder = BinaryXmlDecoder()
        val dexEngine = DexAnalysisEngine()

        val sha = sha256File(apkFile)
        val archive = structureParser.parseArchive(apkFile, projectId, apkFile.name, sha, "md5", System.currentTimeMillis())
        val arsc = structureParser.readEntryBytesSafe(apkFile, "resources.arsc")?.let { arscParser.parse(it) }
        val manifest = structureParser.readEntryBytesSafe(apkFile, "AndroidManifest.xml")?.let { xmlDecoder.decodeManifest(it, arsc) }
        val dexIndex = dexEngine.indexApkDexFiles(apkFile, archive.metadata.dexFiles)
        val report = ReportGenerator().generateReport(archive.metadata, manifest, arsc, dexIndex, emptyMap())

        return ActiveWorkspace(
            metadata = archive.metadata,
            zipEntries = archive.entries,
            manifest = manifest,
            arscSummary = arsc,
            dexIndex = dexIndex,
            elfResults = emptyMap(),
            report = report
        ) to dexEngine
    }

    private fun createSampleApk(outFile: File): File {
        val arscBytes = buildMinimalArsc("com.reverse.sample", "ReverseSample")
        val manifestBytes = buildMinimalBinaryManifest("com.reverse.sample", "android.permission.INTERNET")
        val dexBytes = buildRealSampleDexBytes()
        val jsonBytes = "{\n  \"endpoint_url\": \"https://api.reverse-lab.local/v1\"\n}".toByteArray(Charsets.UTF_8)

        ZipOutputStream(outFile.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("AndroidManifest.xml"))
            zos.write(manifestBytes)
            zos.closeEntry()

            // resources.arsc stored uncompressed
            val arscEntry = ZipEntry("resources.arsc").apply {
                method = ZipEntry.STORED
                size = arscBytes.size.toLong()
                compressedSize = arscBytes.size.toLong()
                crc = CRC32().apply { update(arscBytes) }.value
            }
            zos.putNextEntry(arscEntry)
            zos.write(arscBytes)
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("classes.dex"))
            zos.write(dexBytes)
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("assets/config.json"))
            zos.write(jsonBytes)
            zos.closeEntry()
        }
        return outFile
    }

    private fun buildRealSampleDexBytes(): ByteArray {
        val opcodes = Opcodes.forApi(28)
        val impl = MutableMethodImplementation(4)
        impl.addInstruction(BuilderInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference("https://api.reverse-lab.local/v1")))
        impl.addInstruction(BuilderInstruction22b(Opcode.ADD_INT_LIT8, 1, 3, 7))
        impl.addInstruction(
            BuilderInstruction35c(
                Opcode.INVOKE_VIRTUAL,
                1, 0, 0, 0, 0, 0,
                ImmutableMethodReference("Ljava/lang/String;", "length", emptyList(), "I")
            )
        )
        impl.addInstruction(BuilderInstruction11x(Opcode.MOVE_RESULT, 2))
        impl.addInstruction(BuilderInstruction11x(Opcode.RETURN, 1))

        val method: Method = ImmutableMethod(
            "Lcom/reverse/sample/SecretCalc;",
            "compute",
            listOf<MethodParameter>(ImmutableMethodParameter("I", emptySet(), "seed")),
            "I",
            AccessFlags.PUBLIC.value or AccessFlags.STATIC.value,
            emptySet<Annotation>(),
            emptySet(),
            impl
        )
        val field: Field = ImmutableField(
            "Lcom/reverse/sample/SecretCalc;",
            "VERSION_CODE",
            "I",
            AccessFlags.PUBLIC.value or AccessFlags.STATIC.value or AccessFlags.FINAL.value,
            ImmutableIntEncodedValue(42),
            emptySet(),
            emptySet()
        )
        val cls = ImmutableClassDef(
            "Lcom/reverse/sample/SecretCalc;",
            AccessFlags.PUBLIC.value,
            "Ljava/lang/Object;",
            emptyList(),
            "SecretCalc.java",
            emptySet(),
            listOf(field),
            listOf(method)
        )
        val dexPool = DexPool(opcodes)
        dexPool.internClass(cls)
        val store = MemoryDataStore()
        dexPool.writeTo(store)
        return store.data.copyOf(store.size)
    }

    private fun buildStringPoolChunk(strings: List<String>): ByteArray {
        val strData = ByteArrayOutputStream()
        val offsets = IntArray(strings.size)
        for ((i, s) in strings.withIndex()) {
            offsets[i] = strData.size()
            val utf8 = s.toByteArray(Charsets.UTF_8)
            strData.write(s.length and 0x7F)
            strData.write(utf8.size and 0x7F)
            strData.write(utf8)
            strData.write(0)
        }
        while (strData.size() % 4 != 0) strData.write(0)
        val headerSize = 28
        val offsetsSize = strings.size * 4
        val stringsStart = headerSize + offsetsSize
        val totalSize = stringsStart + strData.size()
        val out = ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN)
        out.putShort(ResChunks.RES_STRING_POOL_TYPE.toShort())
        out.putShort(headerSize.toShort())
        out.putInt(totalSize)
        out.putInt(strings.size)
        out.putInt(0)
        out.putInt(ResChunks.UTF8_FLAG)
        out.putInt(stringsStart)
        out.putInt(0)
        offsets.forEach { out.putInt(it) }
        out.put(strData.toByteArray())
        return out.array()
    }

    private fun buildMinimalArsc(pkgName: String, appNameValue: String): ByteArray {
        val globalPool = buildStringPoolChunk(listOf(appNameValue))
        val typePool = buildStringPoolChunk(listOf("string"))
        val keyPool = buildStringPoolChunk(listOf("app_name"))
        val typeHeaderSize = 84
        val typeChunkSize = typeHeaderSize + 4 + 16
        val typeBuf = ByteBuffer.allocate(typeChunkSize).order(ByteOrder.LITTLE_ENDIAN)
        typeBuf.putShort(ResChunks.RES_TABLE_TYPE_TYPE.toShort())
        typeBuf.putShort(typeHeaderSize.toShort())
        typeBuf.putInt(typeChunkSize)
        typeBuf.put(1.toByte())
        typeBuf.put(0.toByte())
        typeBuf.putShort(0)
        typeBuf.putInt(1)
        typeBuf.putInt(typeHeaderSize + 4)
        typeBuf.putInt(20, 48)
        typeBuf.putInt(typeHeaderSize, 0)
        val ep = typeHeaderSize + 4
        typeBuf.putShort(ep, 8.toShort())
        typeBuf.putShort(ep + 2, 0.toShort())
        typeBuf.putInt(ep + 4, 0)
        typeBuf.putShort(ep + 8, 8.toShort())
        typeBuf.put(ep + 10, 0.toByte())
        typeBuf.put(ep + 11, ResValueTypes.TYPE_STRING.toByte())
        typeBuf.putInt(ep + 12, 0)

        val pkgHeaderSize = 288
        val typeStringsOff = pkgHeaderSize
        val keyStringsOff = typeStringsOff + typePool.size
        val pkgSize = pkgHeaderSize + typePool.size + keyPool.size + typeChunkSize
        val pkgBuf = ByteBuffer.allocate(pkgSize).order(ByteOrder.LITTLE_ENDIAN)
        pkgBuf.putShort(ResChunks.RES_TABLE_PACKAGE_TYPE.toShort())
        pkgBuf.putShort(pkgHeaderSize.toShort())
        pkgBuf.putInt(pkgSize)
        pkgBuf.putInt(0x7f)
        pkgName.forEachIndexed { idx, c -> if (idx < 127) pkgBuf.putShort(12 + idx * 2, c.code.toShort()) }
        pkgBuf.putInt(268, typeStringsOff)
        pkgBuf.putInt(276, keyStringsOff)
        pkgBuf.position(typeStringsOff)
        pkgBuf.put(typePool)
        pkgBuf.put(keyPool)
        pkgBuf.put(typeBuf.array())

        val tableSize = 12 + globalPool.size + pkgSize
        val tableBuf = ByteBuffer.allocate(tableSize).order(ByteOrder.LITTLE_ENDIAN)
        tableBuf.putShort(ResChunks.RES_TABLE_TYPE.toShort())
        tableBuf.putShort(12.toShort())
        tableBuf.putInt(tableSize)
        tableBuf.putInt(1)
        tableBuf.put(globalPool)
        tableBuf.put(pkgBuf.array())
        return tableBuf.array()
    }

    private fun buildMinimalBinaryManifest(pkgName: String, permissionName: String): ByteArray {
        val strings = listOf("manifest", "package", pkgName, "application", "label", "uses-permission", "name", permissionName)
        val pool = buildStringPoolChunk(strings)

        fun startElem(nameIdx: Int, attrs: List<Triple<Int, Int, Int>>): ByteArray {
            val size = 36 + attrs.size * 20
            val b = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
            b.putShort(ResChunks.RES_XML_START_ELEMENT_TYPE.toShort())
            b.putShort(16.toShort())
            b.putInt(size)
            b.putInt(1); b.putInt(-1); b.putInt(-1); b.putInt(nameIdx)
            b.putShort(20.toShort()); b.putShort(20.toShort())
            b.putShort(attrs.size.toShort()); b.putShort(0); b.putShort(0); b.putShort(0)
            attrs.forEach { (aNameIdx, valType, valData) ->
                b.putInt(-1); b.putInt(aNameIdx)
                b.putInt(if (valType == ResValueTypes.TYPE_STRING) valData else -1)
                b.putShort(8.toShort()); b.put(0); b.put(valType.toByte()); b.putInt(valData)
            }
            return b.array()
        }

        fun endElem(nameIdx: Int): ByteArray {
            val b = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
            b.putShort(ResChunks.RES_XML_END_ELEMENT_TYPE.toShort())
            b.putShort(16.toShort())
            b.putInt(24)
            b.putInt(1); b.putInt(-1); b.putInt(-1); b.putInt(nameIdx)
            return b.array()
        }

        val chunks = listOf(
            pool,
            startElem(0, listOf(Triple(1, ResValueTypes.TYPE_STRING, 2))),
            startElem(5, listOf(Triple(6, ResValueTypes.TYPE_STRING, 7))),
            endElem(5),
            startElem(3, listOf(Triple(4, ResValueTypes.TYPE_REFERENCE, 0x7f010000))),
            endElem(3),
            endElem(0)
        )
        val total = 8 + chunks.sumOf { it.size }
        val root = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
        root.putShort(ResChunks.RES_XML_TYPE.toShort())
        root.putShort(8.toShort())
        root.putInt(total)
        chunks.forEach { root.put(it) }
        return root.array()
    }

    private fun sha256File(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(16 * 1024)
            var n = input.read(buf)
            while (n > 0) {
                digest.update(buf, 0, n)
                n = input.read(buf)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
