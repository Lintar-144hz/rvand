package com.example

import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction11x
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21c
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21s
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction22b
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction35c
import com.android.tools.smali.dexlib2.iface.Annotation
import com.android.tools.smali.dexlib2.iface.Field
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.MethodParameter
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableDexFile
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference
import com.android.tools.smali.dexlib2.immutable.value.ImmutableIntEncodedValue
import com.android.tools.smali.dexlib2.writer.io.MemoryDataStore
import com.android.tools.smali.dexlib2.writer.pool.DexPool
import com.example.engine.apk.ApkStructureParser
import com.example.engine.dex.DexAnalysisEngine
import com.example.engine.dex.DexHeaderValidator
import com.example.engine.elf.Arm64Disassembler
import com.example.engine.elf.ElfParser
import com.example.engine.manifest.BinaryXmlDecoder
import com.example.engine.resources.ArscParser
import com.example.engine.resources.ResChunks
import com.example.engine.resources.ResValueTypes
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ReverseLabEngineTest {

    @Test
    fun `apk structure parser blocks ZipSlip and detects multidex and ABIs`() {
        val tempApk = File.createTempFile("test_sample", ".apk")
        try {
            ZipOutputStream(tempApk.outputStream()).use { zos ->
                zos.putNextEntry(ZipEntry("AndroidManifest.xml"))
                zos.write(byteArrayOf(0x03, 0x00, 0x08, 0x00))
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("classes.dex"))
                zos.write("dex\n035\u0000".toByteArray())
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("classes2.dex"))
                zos.write("dex\n035\u0000".toByteArray())
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("lib/arm64-v8a/libnative.so"))
                zos.write(byteArrayOf(0x7F, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte()))
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("../traversal.txt"))
                zos.write("evil".toByteArray())
                zos.closeEntry()
            }

            val parsed = ApkStructureParser().parseArchive(
                apkFile = tempApk,
                projectId = "proj1",
                displayName = "sample.apk",
                sha256 = "abc",
                md5 = "def",
                importedAtEpochMs = 1000L
            )

            assertTrue(parsed.metadata.isMultidex)
            assertEquals(listOf("classes.dex", "classes2.dex"), parsed.metadata.dexFiles)
            assertEquals(listOf("arm64-v8a"), parsed.metadata.nativeAbis)
            assertTrue(parsed.entries.none { it.name.contains("..") })
            assertTrue(parsed.metadata.structuralWarnings.any { it.contains("Zip", true) || it.contains("traversal", true) })
        } finally {
            tempApk.delete()
        }
    }

    @Test
    fun `dex header validator detects truncated and malformed dex safely`() {
        val validator = DexHeaderValidator()
        val shortHdr = validator.inspectHeader("classes.dex", ByteArray(20))
        assertFalse(shortHdr.magicValid)
        assertNotNull(shortHdr.parseError)

        val badMagic = ByteArray(120)
        val badHdr = validator.inspectHeader("classes.dex", badMagic)
        assertFalse(badHdr.magicValid)
        assertNotNull(badHdr.parseError)
    }

    @Test
    fun `dex engine decompiles real dex bytecode to java and smali and finds xrefs`() = runBlocking {
        val dexBytes = buildRealSampleDexBytes()
        val tempApk = File.createTempFile("real_dex", ".apk")
        try {
            ZipOutputStream(tempApk.outputStream()).use { zos ->
                zos.putNextEntry(ZipEntry("classes.dex"))
                zos.write(dexBytes)
                zos.closeEntry()
            }

            val engine = DexAnalysisEngine()
            val index = engine.indexApkDexFiles(tempApk, listOf("classes.dex"))

            assertEquals(1, index.headers.size)
            assertTrue(index.headers.first().magicValid)
            assertEquals(1, index.classes.size)
            val clsSummary = index.classes.first()
            assertEquals("com.reverse.sample.SecretCalc", clsSummary.fullName)
            assertTrue(index.strings.any { it.value == "https://api.reverse-lab.local/v1" })

            val decompiled = engine.decompileAndBaksmaliClass(clsSummary.descriptor)
            assertNotNull(decompiled)
            val java = decompiled!!.javaSource
            val smali = decompiled.smaliSource

            assertTrue("Expected package declaration in Java output:\n$java", java.contains("package com.reverse.sample;"))
            assertTrue("Expected class declaration in Java output:\n$java", java.contains("class SecretCalc"))
            assertTrue("Expected constant string in Java output:\n$java", java.contains("https://api.reverse-lab.local/v1"))
            assertTrue("Expected arithmetic in Java output:\n$java", java.contains("+ 7"))
            assertTrue("Expected Smali .class directive:\n$smali", smali.contains(".class public Lcom/reverse/sample/SecretCalc;"))
            assertTrue("Expected Smali const-string:\n$smali", smali.contains("const-string"))

            val xrefs = engine.findCrossReferences("api.reverse-lab.local")
            assertTrue("Expected cross-reference hit for URL string", xrefs.isNotEmpty())
        } finally {
            tempApk.delete()
        }
    }

    @Test
    fun `elf parser and arm64 disassembler decode symbols, sections, strings, and instructions`() {
        val elfBytes = buildMinimalElf64Arm64()
        val result = ElfParser(Arm64Disassembler()).parse("lib/arm64-v8a/libtest.so", elfBytes)

        assertNullIfNull(result.parseError)
        assertTrue(result.header.isValidElf)
        assertEquals("ELF64", result.header.elfClass)
        assertTrue(result.header.isArm64)
        assertTrue(result.exportedSymbols.any { it.name == "JNI_OnLoad" && it.isJniExport })
        assertTrue(result.importedSymbols.any { it.name == "malloc" })
        assertTrue(result.strings.any { it.value == "ReverseLabNative" })
        assertTrue(result.securityFindings.any { it.contains("RELRO") })
        assertTrue(result.disassembly.isNotEmpty())
        assertEquals("stp", result.disassembly[0].mnemonic)
        assertEquals("movz", result.disassembly[1].mnemonic)
        assertEquals("ret", result.disassembly[2].mnemonic)
    }

    @Test
    fun `binary xml decoder and arsc parser decode manifest and resolve resources`() {
        val arscBytes = buildMinimalArsc("com.test.app", "ReverseSample")
        val arsc = ArscParser().parse(arscBytes)
        assertEquals("com.test.app", arsc.packageName)
        assertEquals("@string/app_name", arsc.idToNameMap[0x7f010000])
        assertEquals("ReverseSample", arsc.idToDisplayValueMap[0x7f010000])

        val manifestBytes = buildMinimalBinaryManifest("com.test.app", "android.permission.INTERNET")
        val decoded = BinaryXmlDecoder().decodeManifest(manifestBytes, arsc)
        assertEquals("com.test.app", decoded.packageName)
        assertTrue(decoded.permissions.any { it.name == "android.permission.INTERNET" })
        assertTrue(decoded.rawXml.contains("<manifest"))
        assertTrue(decoded.rawXml.contains("@string/app_name"))
    }

    private fun assertNullIfNull(v: String?) {
        assertEquals(null, v)
    }

    private fun buildRealSampleDexBytes(): ByteArray {
        val opcodes = Opcodes.forApi(28)
        val impl = MutableMethodImplementation(4)
        // v0 = "https://api.reverse-lab.local/v1"
        impl.addInstruction(BuilderInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference("https://api.reverse-lab.local/v1")))
        // v1 = p0 + 7 (p0 is reg 3 in 4-reg static? Let's make static method(I)I -> total 4 regs => p0 = reg 3)
        impl.addInstruction(BuilderInstruction22b(Opcode.ADD_INT_LIT8, 1, 3, 7))
        // invoke-virtual v0.length()
        impl.addInstruction(
            BuilderInstruction35c(
                Opcode.INVOKE_VIRTUAL,
                1, 0, 0, 0, 0, 0,
                ImmutableMethodReference("Ljava/lang/String;", "length", emptyList(), "I")
            )
        )
        impl.addInstruction(BuilderInstruction11x(Opcode.MOVE_RESULT, 2))
        impl.addInstruction(BuilderInstruction22b(Opcode.ADD_INT_LIT8, 1, 1, 1))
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

    private fun buildMinimalElf64Arm64(): ByteArray {
        // Layout:
        // 0x000: Elf64_Ehdr (64)
        // 0x040: Elf64_Phdr PT_GNU_RELRO (56)
        // 0x080: .shstrtab
        // 0x0C0: .dynstr
        // 0x100: .dynsym (3 entries * 24 = 72)
        // 0x160: .rodata ("ReverseLabNative\0")
        // 0x180: .text (3 ARM64 insns = 12 bytes)
        // 0x1A0: Section Headers (6 * 64 = 384 bytes)
        val total = 0x340
        val bytes = ByteArray(total)
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

        // ELF Magic
        bytes[0] = 0x7F; bytes[1] = 'E'.code.toByte(); bytes[2] = 'L'.code.toByte(); bytes[3] = 'F'.code.toByte()
        bytes[4] = 2 // ELFCLASS64
        bytes[5] = 1 // ELFDATA2LSB
        bytes[6] = 1 // EV_CURRENT
        buf.putShort(16, 3.toShort()) // ET_DYN
        buf.putShort(18, 183.toShort()) // EM_AARCH64
        buf.putInt(20, 1)
        buf.putLong(24, 0x1000L) // e_entry
        buf.putLong(32, 0x40L) // e_phoff
        buf.putLong(40, 0x1A0L) // e_shoff
        buf.putShort(52, 64.toShort()) // ehsize
        buf.putShort(54, 56.toShort()) // phentsize
        buf.putShort(56, 1.toShort()) // phnum
        buf.putShort(58, 64.toShort()) // shentsize
        buf.putShort(60, 6.toShort()) // shnum
        buf.putShort(62, 1.toShort()) // shstrndx

        // Program Header: PT_GNU_RELRO
        buf.putInt(0x40, 0x6474e552)
        buf.putInt(0x44, 4) // PF_R

        val shstrtab = "\u0000.shstrtab\u0000.dynstr\u0000.dynsym\u0000.rodata\u0000.text\u0000".toByteArray()
        System.arraycopy(shstrtab, 0, bytes, 0x80, shstrtab.size)

        val dynstr = "\u0000JNI_OnLoad\u0000malloc\u0000".toByteArray()
        System.arraycopy(dynstr, 0, bytes, 0xC0, dynstr.size)

        // .dynsym: [0] null, [1] JNI_OnLoad (offset 1, shndx 5, val 0x1000), [2] malloc (offset 12, shndx 0)
        buf.putInt(0x100 + 24, 1) // st_name = JNI_OnLoad
        bytes[0x100 + 24 + 4] = 0x12 // STB_GLOBAL | STT_FUNC
        buf.putShort(0x100 + 24 + 6, 5.toShort())
        buf.putLong(0x100 + 24 + 8, 0x1000L)

        buf.putInt(0x100 + 48, 12) // st_name = malloc
        bytes[0x100 + 48 + 4] = 0x12
        buf.putShort(0x100 + 48 + 6, 0.toShort())

        val rodata = "ReverseLabNative\u0000".toByteArray()
        System.arraycopy(rodata, 0, bytes, 0x160, rodata.size)

        // .text ARM64 instructions:
        // stp x29, x30, [sp, #-16]! -> 0xa9bf7bfd
        // movz x0, #0x42 -> 0xd2800840
        // ret -> 0xd65f03c0
        buf.putInt(0x180, 0xa9bf7bfd.toInt())
        buf.putInt(0x184, 0xd2800840.toInt())
        buf.putInt(0x188, 0xd65f03c0.toInt())

        fun writeSh(idx: Int, nameOff: Int, type: Int, flags: Long, addr: Long, off: Long, size: Long, link: Int, entSize: Long) {
            val p = 0x1A0 + idx * 64
            buf.putInt(p, nameOff)
            buf.putInt(p + 4, type)
            buf.putLong(p + 8, flags)
            buf.putLong(p + 16, addr)
            buf.putLong(p + 24, off)
            buf.putLong(p + 32, size)
            buf.putInt(p + 40, link)
            buf.putLong(p + 56, entSize)
        }
        writeSh(0, 0, 0, 0, 0, 0, 0, 0, 0)
        writeSh(1, 1, 3, 0, 0, 0x80, shstrtab.size.toLong(), 0, 0) // .shstrtab
        writeSh(2, 11, 3, 2, 0xC0, 0xC0, dynstr.size.toLong(), 0, 0) // .dynstr
        writeSh(3, 19, 11, 2, 0x100, 0x100, 72, 2, 24) // .dynsym (link=2 .dynstr)
        writeSh(4, 27, 1, 2, 0x160, 0x160, rodata.size.toLong(), 0, 0) // .rodata
        writeSh(5, 35, 1, 6, 0x1000, 0x180, 12, 0, 0) // .text

        return bytes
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
        out.putInt(0) // styleCount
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

        // Type chunk (1 entry: 0x7f010000)
        val typeHeaderSize = 84 // standard ResTable_type header with config
        val typeChunkSize = typeHeaderSize + 4 + 16
        val typeBuf = ByteBuffer.allocate(typeChunkSize).order(ByteOrder.LITTLE_ENDIAN)
        typeBuf.putShort(ResChunks.RES_TABLE_TYPE_TYPE.toShort())
        typeBuf.putShort(typeHeaderSize.toShort())
        typeBuf.putInt(typeChunkSize)
        typeBuf.put(1.toByte()) // id = 1 ("string")
        typeBuf.put(0.toByte()) // flags
        typeBuf.putShort(0)
        typeBuf.putInt(1) // entryCount
        typeBuf.putInt(typeHeaderSize + 4) // entriesStart
        // ResTable_config (48 bytes starting at 20, size=48)
        typeBuf.putInt(20, 48)
        // entry offset[0] = 0
        typeBuf.putInt(typeHeaderSize, 0)
        // ResTable_entry + Res_value
        val ep = typeHeaderSize + 4
        typeBuf.putShort(ep, 8.toShort())
        typeBuf.putShort(ep + 2, 0.toShort())
        typeBuf.putInt(ep + 4, 0) // keyIdx = 0 ("app_name")
        typeBuf.putShort(ep + 8, 8.toShort())
        typeBuf.put(ep + 10, 0.toByte())
        typeBuf.put(ep + 11, ResValueTypes.TYPE_STRING.toByte())
        typeBuf.putInt(ep + 12, 0) // globalStrings[0]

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
            b.putInt(1) // lineNumber
            b.putInt(-1) // comment
            b.putInt(-1) // ns
            b.putInt(nameIdx)
            b.putShort(20.toShort()) // attrStart
            b.putShort(20.toShort()) // attrSize
            b.putShort(attrs.size.toShort())
            b.putShort(0); b.putShort(0); b.putShort(0)
            attrs.forEach { (aNameIdx, valType, valData) ->
                b.putInt(-1) // ns
                b.putInt(aNameIdx)
                b.putInt(if (valType == ResValueTypes.TYPE_STRING) valData else -1)
                b.putShort(8.toShort())
                b.put(0)
                b.put(valType.toByte())
                b.putInt(valData)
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
            startElem(0, listOf(Triple(1, ResValueTypes.TYPE_STRING, 2))), // <manifest package="com.test.app">
            startElem(5, listOf(Triple(6, ResValueTypes.TYPE_STRING, 7))), // <uses-permission name="android.permission.INTERNET">
            endElem(5),
            startElem(3, listOf(Triple(4, ResValueTypes.TYPE_REFERENCE, 0x7f010000))), // <application label="@string/app_name">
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
}
