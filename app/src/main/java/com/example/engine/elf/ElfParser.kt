package com.example.engine.elf

import com.example.model.Arm64Instruction
import com.example.model.ElfAnalysisResult
import com.example.model.ElfHeaderInfo
import com.example.model.ElfProgramHeader
import com.example.model.ElfRelocationInfo
import com.example.model.ElfSectionHeader
import com.example.model.ElfStringEntry
import com.example.model.ElfSymbolInfo
import java.nio.ByteBuffer
import java.nio.ByteOrder

class ElfParser(
    private val arm64Disassembler: Arm64Disassembler = Arm64Disassembler()
) {
    companion object {
        private const val EM_386 = 3
        private const val EM_ARM = 40
        private const val EM_X86_64 = 62
        private const val EM_AARCH64 = 183
        private const val EM_RISCV = 243

        private const val PT_LOAD = 1
        private const val PT_DYNAMIC = 2
        private const val PT_INTERP = 3
        private const val PT_NOTE = 4
        private const val PT_GNU_STACK = 0x6474e551
        private const val PT_GNU_RELRO = 0x6474e552

        private const val SHT_NULL = 0
        private const val SHT_PROGBITS = 1
        private const val SHT_SYMTAB = 2
        private const val SHT_STRTAB = 3
        private const val SHT_RELA = 4
        private const val SHT_DYNAMIC = 6
        private const val SHT_NOBITS = 8
        private const val SHT_REL = 9
        private const val SHT_DYNSYM = 11

        private const val DT_NULL = 0L
        private const val DT_NEEDED = 1L
    }

    fun parse(apkEntryPath: String, bytes: ByteArray, maxDisasmInstructions: Int = 600): ElfAnalysisResult {
        if (bytes.size < 52 ||
            bytes[0] != 0x7F.toByte() ||
            bytes[1] != 'E'.code.toByte() ||
            bytes[2] != 'L'.code.toByte() ||
            bytes[3] != 'F'.code.toByte()
        ) {
            return invalidElf(apkEntryPath, bytes.size.toLong(), "Invalid ELF magic header (expected 0x7F 'E' 'L' 'F').")
        }

        val eiClass = bytes[4].toInt() and 0xFF
        val eiData = bytes[5].toInt() and 0xFF
        val is64 = eiClass == 2
        val isLe = eiData == 1
        if (eiClass !in 1..2 || eiData !in 1..2) {
            return invalidElf(apkEntryPath, bytes.size.toLong(), "Unsupported ELF class=$eiClass data=$eiData.")
        }

        val buf = ByteBuffer.wrap(bytes).order(if (isLe) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)
        val eType = buf.getShort(16).toInt() and 0xFFFF
        val eMachine = buf.getShort(18).toInt() and 0xFFFF

        val entryPoint: Long
        val phOff: Long
        val shOff: Long
        val phEntSize: Int
        val phNum: Int
        val shEntSize: Int
        val shNum: Int
        val shStrNdx: Int

        if (is64) {
            if (bytes.size < 64) return invalidElf(apkEntryPath, bytes.size.toLong(), "Truncated ELF64 header.")
            entryPoint = buf.getLong(24)
            phOff = buf.getLong(32)
            shOff = buf.getLong(40)
            phEntSize = buf.getShort(54).toInt() and 0xFFFF
            phNum = buf.getShort(56).toInt() and 0xFFFF
            shEntSize = buf.getShort(58).toInt() and 0xFFFF
            shNum = buf.getShort(60).toInt() and 0xFFFF
            shStrNdx = buf.getShort(62).toInt() and 0xFFFF
        } else {
            entryPoint = buf.getInt(24).toLong() and 0xFFFFFFFFL
            phOff = buf.getInt(28).toLong() and 0xFFFFFFFFL
            shOff = buf.getInt(32).toLong() and 0xFFFFFFFFL
            phEntSize = buf.getShort(42).toInt() and 0xFFFF
            phNum = buf.getShort(44).toInt() and 0xFFFF
            shEntSize = buf.getShort(46).toInt() and 0xFFFF
            shNum = buf.getShort(48).toInt() and 0xFFFF
            shStrNdx = buf.getShort(50).toInt() and 0xFFFF
        }

        val header = ElfHeaderInfo(
            isValidElf = true,
            elfClass = if (is64) "ELF64" else "ELF32",
            endianness = if (isLe) "Little Endian (LSB)" else "Big Endian (MSB)",
            elfType = when (eType) {
                1 -> "ET_REL (Relocatable)"
                2 -> "ET_EXEC (Executable)"
                3 -> "ET_DYN (Shared Object)"
                4 -> "ET_CORE (Core)"
                else -> "TYPE_$eType"
            },
            machine = machineName(eMachine),
            machineCode = eMachine,
            entryPoint = entryPoint,
            phOff = phOff,
            shOff = shOff,
            phNum = phNum,
            shNum = shNum,
            isArm64 = eMachine == EM_AARCH64,
            isArm32 = eMachine == EM_ARM
        )

        val programHeaders = parseProgramHeaders(buf, bytes.size, is64, phOff, phEntSize, phNum)
        val rawSections = parseRawSections(buf, bytes.size, is64, shOff, shEntSize, shNum)
        val shStrSection = rawSections.getOrNull(shStrNdx)
        val namedSections = rawSections.mapIndexed { idx, s ->
            val name = if (shStrSection != null && s.nameIdx > 0) {
                readCString(bytes, shStrSection.offset.toInt() + s.nameIdx)
            } else if (idx == 0) "" else "section_$idx"
            ElfSectionHeader(
                index = idx,
                name = name,
                typeName = sectionTypeName(s.type),
                flags = formatSectionFlags(s.flags),
                virtualAddress = s.addr,
                offset = s.offset,
                size = s.size,
                entSize = s.entSize
            ) to s
        }

        val sections = namedSections.map { it.first }
        val exported = mutableListOf<ElfSymbolInfo>()
        val imported = mutableListOf<ElfSymbolInfo>()
        val symbolByAddress = HashMap<Long, String>()

        // Parse .dynsym and .symtab
        for ((sec, raw) in namedSections) {
            if (raw.type == SHT_DYNSYM || raw.type == SHT_SYMTAB) {
                val strRaw = rawSections.getOrNull(raw.link) ?: continue
                parseSymbols(bytes, buf, is64, raw, strRaw, exported, imported, symbolByAddress)
            }
        }

        // Parse DT_NEEDED from .dynamic
        val neededLibraries = mutableListOf<String>()
        val dynamicPair = namedSections.firstOrNull { it.second.type == SHT_DYNAMIC }
        if (dynamicPair != null) {
            val dynRaw = dynamicPair.second
            val dynStrRaw = rawSections.getOrNull(dynRaw.link)
            if (dynStrRaw != null) {
                parseDynamicNeeded(bytes, buf, is64, dynRaw, dynStrRaw, neededLibraries)
            }
        }

        // Parse Relocations (.rela.* / .rel.*)
        val relocations = mutableListOf<ElfRelocationInfo>()
        for ((_, raw) in namedSections) {
            if (raw.type == SHT_RELA || raw.type == SHT_REL) {
                val symRaw = rawSections.getOrNull(raw.link) ?: continue
                val strRaw = rawSections.getOrNull(symRaw.link) ?: continue
                parseRelocations(bytes, buf, is64, raw, symRaw, strRaw, eMachine, relocations)
            }
        }

        // Extract Strings from .rodata / .data
        val strings = mutableListOf<ElfStringEntry>()
        for (sec in sections) {
            if (sec.name == ".rodata" || sec.name == ".data") {
                extractStringsFromSection(bytes, sec, strings, maxStrings = 600)
            }
        }

        // Security findings from program headers & symbols
        val securityFindings = mutableListOf<String>()
        val gnuStack = programHeaders.firstOrNull { it.typeName == "PT_GNU_STACK" }
        if (gnuStack == null || !gnuStack.flags.contains("X")) {
            securityFindings.add("NX Stack Enabled (non-executable stack)")
        } else {
            securityFindings.add("WARNING: Executable Stack (PT_GNU_STACK has X flag)")
        }
        if (programHeaders.any { it.typeName == "PT_GNU_RELRO" }) {
            securityFindings.add("RELRO Present (Read-Only Relocations)")
        }
        val jniCount = exported.count { it.isJniExport }
        if (jniCount > 0) {
            securityFindings.add("Detected $jniCount JNI native export(s) (JNI_OnLoad / Java_*)")
        }

        // Disassemble .text for ARM64
        val disassembly = mutableListOf<Arm64Instruction>()
        val limitations = mutableListOf<String>()
        val textSec = sections.firstOrNull { it.name == ".text" }
        if (header.isArm64 && textSec != null && textSec.size > 0) {
            val start = textSec.offset.toInt()
            val len = minOf(textSec.size.toInt(), maxDisasmInstructions * 4, (bytes.size - start).coerceAtLeast(0))
            if (start >= 0 && len > 0) {
                val slice = bytes.copyOfRange(start, start + len)
                disassembly.addAll(
                    arm64Disassembler.disassemble(
                        codeBytes = slice,
                        baseVirtualAddress = textSec.virtualAddress,
                        symbolByAddress = symbolByAddress,
                        maxInstructions = maxDisasmInstructions
                    )
                )
                if (textSec.size > len) {
                    limitations.add(
                        ".text disassembly capped at $maxDisasmInstructions instructions (${len} of ${textSec.size} bytes) to preserve device responsiveness."
                    )
                }
            }
        } else if (header.isArm32) {
            limitations.add("ARM32/Thumb-2 instruction disassembly is not expanded; full ELF headers, sections, symbols, relocations, and strings are inspected.")
        } else if (!header.isArm64) {
            limitations.add("${header.machine} disassembly is outside ARM64 scope; ELF metadata, symbols, relocations, and strings are available.")
        }
        limitations.add("Native C/C++ source decompilation is not performed (only ELF metadata, symbols, strings, and ARM64 disassembly).")

        return ElfAnalysisResult(
            apkEntryPath = apkEntryPath,
            fileSizeBytes = bytes.size.toLong(),
            header = header,
            programHeaders = programHeaders,
            sections = sections,
            neededLibraries = neededLibraries.distinct(),
            exportedSymbols = exported.distinctBy { "${it.name}@${it.value}" }.sortedBy { it.name },
            importedSymbols = imported.distinctBy { it.name }.sortedBy { it.name },
            relocations = relocations.take(500),
            strings = strings,
            disassembly = disassembly,
            securityFindings = securityFindings,
            limitations = limitations
        )
    }

    private data class RawSection(
        val nameIdx: Int,
        val type: Int,
        val flags: Long,
        val addr: Long,
        val offset: Long,
        val size: Long,
        val link: Int,
        val entSize: Long
    )

    private fun parseProgramHeaders(
        buf: ByteBuffer,
        fileLen: Int,
        is64: Boolean,
        phOff: Long,
        phEntSize: Int,
        phNum: Int
    ): List<ElfProgramHeader> {
        val list = mutableListOf<ElfProgramHeader>()
        if (phOff <= 0 || phEntSize <= 0 || phNum <= 0) return list
        for (i in 0 until minOf(phNum, 64)) {
            val pos = (phOff + i.toLong() * phEntSize).toInt()
            if (pos + phEntSize > fileLen || pos < 0) break
            if (is64 && phEntSize >= 56) {
                val type = buf.getInt(pos)
                val flags = buf.getInt(pos + 4)
                val offset = buf.getLong(pos + 8)
                val vaddr = buf.getLong(pos + 16)
                val filesz = buf.getLong(pos + 32)
                val memsz = buf.getLong(pos + 40)
                val align = buf.getLong(pos + 48)
                list.add(ElfProgramHeader(phTypeName(type), formatPhFlags(flags), offset, vaddr, filesz, memsz, align))
            } else if (!is64 && phEntSize >= 32) {
                val type = buf.getInt(pos)
                val offset = buf.getInt(pos + 4).toLong() and 0xFFFFFFFFL
                val vaddr = buf.getInt(pos + 8).toLong() and 0xFFFFFFFFL
                val filesz = buf.getInt(pos + 16).toLong() and 0xFFFFFFFFL
                val memsz = buf.getInt(pos + 20).toLong() and 0xFFFFFFFFL
                val flags = buf.getInt(pos + 24)
                val align = buf.getInt(pos + 28).toLong() and 0xFFFFFFFFL
                list.add(ElfProgramHeader(phTypeName(type), formatPhFlags(flags), offset, vaddr, filesz, memsz, align))
            }
        }
        return list
    }

    private fun parseRawSections(
        buf: ByteBuffer,
        fileLen: Int,
        is64: Boolean,
        shOff: Long,
        shEntSize: Int,
        shNum: Int
    ): List<RawSection> {
        val list = mutableListOf<RawSection>()
        if (shOff <= 0 || shEntSize <= 0 || shNum <= 0) return list
        for (i in 0 until minOf(shNum, 256)) {
            val pos = (shOff + i.toLong() * shEntSize).toInt()
            if (pos + shEntSize > fileLen || pos < 0) break
            if (is64 && shEntSize >= 64) {
                list.add(
                    RawSection(
                        nameIdx = buf.getInt(pos),
                        type = buf.getInt(pos + 4),
                        flags = buf.getLong(pos + 8),
                        addr = buf.getLong(pos + 16),
                        offset = buf.getLong(pos + 24),
                        size = buf.getLong(pos + 32),
                        link = buf.getInt(pos + 40),
                        entSize = buf.getLong(pos + 56)
                    )
                )
            } else if (!is64 && shEntSize >= 40) {
                list.add(
                    RawSection(
                        nameIdx = buf.getInt(pos),
                        type = buf.getInt(pos + 4),
                        flags = buf.getInt(pos + 8).toLong() and 0xFFFFFFFFL,
                        addr = buf.getInt(pos + 12).toLong() and 0xFFFFFFFFL,
                        offset = buf.getInt(pos + 16).toLong() and 0xFFFFFFFFL,
                        size = buf.getInt(pos + 20).toLong() and 0xFFFFFFFFL,
                        link = buf.getInt(pos + 24),
                        entSize = buf.getInt(pos + 36).toLong() and 0xFFFFFFFFL
                    )
                )
            }
        }
        return list
    }

    private fun parseSymbols(
        bytes: ByteArray,
        buf: ByteBuffer,
        is64: Boolean,
        symSec: RawSection,
        strSec: RawSection,
        exported: MutableList<ElfSymbolInfo>,
        imported: MutableList<ElfSymbolInfo>,
        symbolByAddress: MutableMap<Long, String>
    ) {
        val entSize = if (symSec.entSize > 0) symSec.entSize.toInt() else if (is64) 24 else 16
        val count = (symSec.size / entSize).toInt().coerceAtMost(20_000)
        for (i in 0 until count) {
            val pos = (symSec.offset + i.toLong() * entSize).toInt()
            if (pos + entSize > bytes.size || pos < 0) break

            val nameIdx: Int
            val info: Int
            val other: Int
            val shndx: Int
            val value: Long
            val size: Long

            if (is64) {
                nameIdx = buf.getInt(pos)
                info = bytes[pos + 4].toInt() and 0xFF
                other = bytes[pos + 5].toInt() and 0xFF
                shndx = buf.getShort(pos + 6).toInt() and 0xFFFF
                value = buf.getLong(pos + 8)
                size = buf.getLong(pos + 16)
            } else {
                nameIdx = buf.getInt(pos)
                value = buf.getInt(pos + 4).toLong() and 0xFFFFFFFFL
                size = buf.getInt(pos + 8).toLong() and 0xFFFFFFFFL
                info = bytes[pos + 12].toInt() and 0xFF
                other = bytes[pos + 13].toInt() and 0xFF
                shndx = buf.getShort(pos + 14).toInt() and 0xFFFF
            }

            if (nameIdx <= 0) continue
            val name = readCString(bytes, strSec.offset.toInt() + nameIdx)
            if (name.isBlank()) continue

            val symType = symTypeName(info and 0xF)
            val symBind = symBindName((info ushr 4) and 0xF)
            val symVis = symVisName(other and 0x3)
            val isJni = name == "JNI_OnLoad" || name == "JNI_OnUnload" || name.startsWith("Java_")

            val sym = ElfSymbolInfo(
                name = name,
                value = value,
                size = size,
                type = symType,
                binding = symBind,
                visibility = symVis,
                sectionIndex = shndx,
                isJniExport = isJni
            )

            if (shndx == 0) {
                imported.add(sym)
            } else {
                exported.add(sym)
                if (value != 0L) {
                    symbolByAddress.putIfAbsent(value, name)
                }
            }
        }
    }

    private fun parseDynamicNeeded(
        bytes: ByteArray,
        buf: ByteBuffer,
        is64: Boolean,
        dynSec: RawSection,
        dynStrSec: RawSection,
        out: MutableList<String>
    ) {
        val entSize = if (is64) 16 else 8
        val count = (dynSec.size / entSize).toInt().coerceAtMost(1024)
        for (i in 0 until count) {
            val pos = (dynSec.offset + i.toLong() * entSize).toInt()
            if (pos + entSize > bytes.size || pos < 0) break
            val tag = if (is64) buf.getLong(pos) else buf.getInt(pos).toLong()
            val dVal = if (is64) buf.getLong(pos + 8) else (buf.getInt(pos + 4).toLong() and 0xFFFFFFFFL)
            if (tag == DT_NULL) break
            if (tag == DT_NEEDED) {
                val libName = readCString(bytes, dynStrSec.offset.toInt() + dVal.toInt())
                if (libName.isNotBlank()) out.add(libName)
            }
        }
    }

    private fun parseRelocations(
        bytes: ByteArray,
        buf: ByteBuffer,
        is64: Boolean,
        relSec: RawSection,
        symSec: RawSection,
        strSec: RawSection,
        machine: Int,
        out: MutableList<ElfRelocationInfo>
    ) {
        val isRela = relSec.type == SHT_RELA
        val entSize = if (relSec.entSize > 0) relSec.entSize.toInt() else {
            if (is64) (if (isRela) 24 else 16) else (if (isRela) 12 else 8)
        }
        val symEntSize = if (symSec.entSize > 0) symSec.entSize.toInt() else if (is64) 24 else 16
        val count = (relSec.size / entSize).toInt().coerceAtMost(500)
        for (i in 0 until count) {
            val pos = (relSec.offset + i.toLong() * entSize).toInt()
            if (pos + entSize > bytes.size || pos < 0) break
            val rOffset: Long
            val symIdx: Int
            val rType: Int
            val addend: Long
            if (is64) {
                rOffset = buf.getLong(pos)
                val info = buf.getLong(pos + 8)
                symIdx = (info ushr 32).toInt()
                rType = (info and 0xFFFFFFFFL).toInt()
                addend = if (isRela) buf.getLong(pos + 16) else 0L
            } else {
                rOffset = buf.getInt(pos).toLong() and 0xFFFFFFFFL
                val info = buf.getInt(pos + 4)
                symIdx = info ushr 8
                rType = info and 0xFF
                addend = if (isRela) buf.getInt(pos + 8).toLong() else 0L
            }
            val symPos = (symSec.offset + symIdx.toLong() * symEntSize).toInt()
            val symName = if (symIdx > 0 && symPos + 4 <= bytes.size && symPos >= 0) {
                val nameIdx = buf.getInt(symPos)
                readCString(bytes, strSec.offset.toInt() + nameIdx).ifBlank { "sym#$symIdx" }
            } else "rel"

            out.add(
                ElfRelocationInfo(
                    offset = rOffset,
                    typeName = relocTypeName(machine, rType),
                    symbolName = symName,
                    addend = addend
                )
            )
        }
    }

    private fun extractStringsFromSection(
        bytes: ByteArray,
        sec: ElfSectionHeader,
        out: MutableList<ElfStringEntry>,
        maxStrings: Int
    ) {
        val start = sec.offset.toInt()
        val end = minOf(bytes.size, start + sec.size.toInt())
        if (start < 0 || start >= end) return
        val sb = StringBuilder()
        var strStart = start
        for (i in start until end) {
            val b = bytes[i].toInt() and 0xFF
            if (b in 32..126) {
                if (sb.isEmpty()) strStart = i
                sb.append(b.toChar())
            } else {
                if (sb.length >= 4) {
                    out.add(ElfStringEntry(sec.name, strStart.toLong(), sb.toString()))
                    if (out.size >= maxStrings) return
                }
                sb.setLength(0)
            }
        }
    }

    private fun readCString(bytes: ByteArray, offset: Int): String {
        if (offset < 0 || offset >= bytes.size) return ""
        var end = offset
        while (end < bytes.size && end - offset < 512 && bytes[end] != 0.toByte()) {
            end++
        }
        return String(bytes, offset, end - offset, Charsets.UTF_8)
    }

    private fun machineName(code: Int): String = when (code) {
        EM_AARCH64 -> "AArch64 (ARM64)"
        EM_ARM -> "ARM (32-bit)"
        EM_X86_64 -> "x86-64 (AMD64)"
        EM_386 -> "x86 (IA-32)"
        EM_RISCV -> "RISC-V"
        else -> "MACHINE_$code"
    }

    private fun phTypeName(type: Int): String = when (type) {
        PT_LOAD -> "PT_LOAD"
        PT_DYNAMIC -> "PT_DYNAMIC"
        PT_INTERP -> "PT_INTERP"
        PT_NOTE -> "PT_NOTE"
        PT_GNU_STACK -> "PT_GNU_STACK"
        PT_GNU_RELRO -> "PT_GNU_RELRO"
        else -> "0x${type.toString(16)}"
    }

    private fun formatPhFlags(flags: Int): String {
        val r = if ((flags and 4) != 0) "R" else "-"
        val w = if ((flags and 2) != 0) "W" else "-"
        val x = if ((flags and 1) != 0) "X" else "-"
        return "$r$w$x"
    }

    private fun sectionTypeName(type: Int): String = when (type) {
        SHT_NULL -> "NULL"
        SHT_PROGBITS -> "PROGBITS"
        SHT_SYMTAB -> "SYMTAB"
        SHT_STRTAB -> "STRTAB"
        SHT_RELA -> "RELA"
        SHT_DYNAMIC -> "DYNAMIC"
        SHT_NOBITS -> "NOBITS"
        SHT_REL -> "REL"
        SHT_DYNSYM -> "DYNSYM"
        else -> "0x${type.toString(16)}"
    }

    private fun formatSectionFlags(flags: Long): String {
        val sb = StringBuilder()
        if ((flags and 0x1L) != 0L) sb.append('W')
        if ((flags and 0x2L) != 0L) sb.append('A')
        if ((flags and 0x4L) != 0L) sb.append('X')
        return if (sb.isEmpty()) "-" else sb.toString()
    }

    private fun symTypeName(t: Int): String = when (t) {
        0 -> "NOTYPE"
        1 -> "OBJECT"
        2 -> "FUNC"
        3 -> "SECTION"
        4 -> "FILE"
        else -> "T_$t"
    }

    private fun symBindName(b: Int): String = when (b) {
        0 -> "LOCAL"
        1 -> "GLOBAL"
        2 -> "WEAK"
        else -> "B_$b"
    }

    private fun symVisName(v: Int): String = when (v) {
        0 -> "DEFAULT"
        1 -> "INTERNAL"
        2 -> "HIDDEN"
        3 -> "PROTECTED"
        else -> "V_$v"
    }

    private fun relocTypeName(machine: Int, type: Int): String {
        if (machine == EM_AARCH64) {
            return when (type) {
                257 -> "R_AARCH64_ABS64"
                1025 -> "R_AARCH64_GLOB_DAT"
                1026 -> "R_AARCH64_JUMP_SLOT"
                1027 -> "R_AARCH64_RELATIVE"
                else -> "R_AARCH64_$type"
            }
        }
        return "REL_$type"
    }

    private fun invalidElf(path: String, size: Long, err: String) = ElfAnalysisResult(
        apkEntryPath = path,
        fileSizeBytes = size,
        header = ElfHeaderInfo(
            isValidElf = false,
            elfClass = "unknown",
            endianness = "unknown",
            elfType = "unknown",
            machine = "unknown",
            machineCode = 0,
            entryPoint = 0L,
            phOff = 0L,
            shOff = 0L,
            phNum = 0,
            shNum = 0,
            isArm64 = false,
            isArm32 = false
        ),
        programHeaders = emptyList(),
        sections = emptyList(),
        neededLibraries = emptyList(),
        exportedSymbols = emptyList(),
        importedSymbols = emptyList(),
        relocations = emptyList(),
        strings = emptyList(),
        disassembly = emptyList(),
        securityFindings = emptyList(),
        limitations = emptyList(),
        parseError = err
    )
}
