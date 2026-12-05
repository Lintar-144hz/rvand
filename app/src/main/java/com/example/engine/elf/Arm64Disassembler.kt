package com.example.engine.elf

import com.example.model.Arm64Instruction
import java.nio.ByteBuffer
import java.nio.ByteOrder

class Arm64Disassembler {

    companion object {
        private val COND_CODES = arrayOf(
            "eq", "ne", "cs", "cc", "mi", "pl", "vs", "vc",
            "hi", "ls", "ge", "lt", "gt", "le", "al", "nv"
        )
    }

    fun disassemble(
        codeBytes: ByteArray,
        baseVirtualAddress: Long,
        symbolByAddress: Map<Long, String> = emptyMap(),
        maxInstructions: Int = 600
    ): List<Arm64Instruction> {
        val result = mutableListOf<Arm64Instruction>()
        val buf = ByteBuffer.wrap(codeBytes).order(ByteOrder.LITTLE_ENDIAN)
        var offset = 0
        while (offset + 4 <= codeBytes.size && result.size < maxInstructions) {
            val insn = buf.getInt(offset)
            val addr = baseVirtualAddress + offset
            val decoded = decodeInstruction(insn, addr, symbolByAddress)
            result.add(decoded)
            offset += 4
        }
        return result
    }

    private fun decodeInstruction(
        insn: Int,
        addr: Long,
        symbolByAddress: Map<Long, String>
    ): Arm64Instruction {
        val rawHex = "%08x".format(insn)
        val symAtAddr = symbolByAddress[addr]

        // NOP / HINT
        if (insn == 0xd503201f.toInt()) {
            return Arm64Instruction(addr, rawHex, "nop", "", symAtAddr)
        }
        if ((insn and 0xfffff01f.toInt()) == 0xd503201f.toInt()) {
            val crm = (insn ushr 8) and 0xF
            val op2 = (insn ushr 5) and 0x7
            val imm = (crm shl 3) or op2
            val mnem = when (imm) {
                0x22 -> "bti"
                0x19 -> "paciasp"
                0x1d -> "autiasp"
                else -> "hint"
            }
            val ops = if (mnem == "hint") "#0x${imm.toString(16)}" else ""
            return Arm64Instruction(addr, rawHex, mnem, ops, symAtAddr)
        }

        // Unconditional branch B / BL: 0x14000000 / 0x94000000
        if ((insn and 0x7c000000) == 0x14000000) {
            val isLink = (insn ushr 31) != 0
            val imm26 = signExtend(insn and 0x03ffffff, 26) shl 2
            val target = addr + imm26
            val targetSym = symbolByAddress[target]
            val note = buildNote(symAtAddr, targetSym)
            return Arm64Instruction(
                address = addr,
                rawWordHex = rawHex,
                mnemonic = if (isLink) "bl" else "b",
                operands = "0x${target.toString(16)}",
                annotation = note
            )
        }

        // Conditional branch B.cond: 01010100 imm19 0 cond
        if ((insn and 0xff000010.toInt()) == 0x54000000) {
            val cond = COND_CODES[insn and 0xF]
            val imm19 = signExtend((insn ushr 5) and 0x7ffff, 19) shl 2
            val target = addr + imm19
            val note = buildNote(symAtAddr, symbolByAddress[target])
            return Arm64Instruction(addr, rawHex, "b.$cond", "0x${target.toString(16)}", note)
        }

        // CBZ / CBNZ: sf 011010 op imm19 rt
        if ((insn and 0x7e000000) == 0x34000000) {
            val sf = (insn ushr 31) and 1
            val isNz = ((insn ushr 24) and 1) != 0
            val imm19 = signExtend((insn ushr 5) and 0x7ffff, 19) shl 2
            val rt = regName(insn and 0x1F, sf == 1, allowZero = true)
            val target = addr + imm19
            val note = buildNote(symAtAddr, symbolByAddress[target])
            return Arm64Instruction(addr, rawHex, if (isNz) "cbnz" else "cbz", "$rt, 0x${target.toString(16)}", note)
        }

        // TBZ / TBNZ: b5 011011 op b40 imm14 rt
        if ((insn and 0x7e000000) == 0x36000000) {
            val b5 = (insn ushr 31) and 1
            val isNz = ((insn ushr 24) and 1) != 0
            val b40 = (insn ushr 19) and 0x1F
            val bit = (b5 shl 5) or b40
            val imm14 = signExtend((insn ushr 5) and 0x3fff, 14) shl 2
            val rt = regName(insn and 0x1F, is64 = b5 == 1, allowZero = true)
            val target = addr + imm14
            return Arm64Instruction(addr, rawHex, if (isNz) "tbnz" else "tbz", "$rt, #$bit, 0x${target.toString(16)}", symAtAddr)
        }

        // Unconditional branch register BR / BLR / RET
        if ((insn and 0xff9ffc1f.toInt()) == 0xd61f0000.toInt()) {
            val op = (insn ushr 21) and 0x3
            val rn = (insn ushr 5) and 0x1F
            return when (op) {
                0 -> Arm64Instruction(addr, rawHex, "br", regName(rn, is64 = true), symAtAddr)
                1 -> Arm64Instruction(addr, rawHex, "blr", regName(rn, is64 = true), symAtAddr)
                2 -> {
                    val ops = if (rn == 30) "" else regName(rn, is64 = true)
                    Arm64Instruction(addr, rawHex, "ret", ops, symAtAddr)
                }
                else -> Arm64Instruction(addr, rawHex, ".word", "0x$rawHex", symAtAddr)
            }
        }

        // SVC / BRK / HLT
        if ((insn and 0xffe0001f.toInt()) == 0xd4000001.toInt()) {
            val imm16 = (insn ushr 5) and 0xffff
            return Arm64Instruction(addr, rawHex, "svc", "#0x${imm16.toString(16)}", symAtAddr ?: "syscall")
        }
        if ((insn and 0xffe0001f.toInt()) == 0xd4200000.toInt()) {
            val imm16 = (insn ushr 5) and 0xffff
            return Arm64Instruction(addr, rawHex, "brk", "#0x${imm16.toString(16)}", symAtAddr)
        }

        // ADR / ADRP: op immlo 10000 immhi rd
        if ((insn and 0x1f000000) == 0x10000000) {
            val isAdrp = (insn ushr 31) != 0
            val immlo = (insn ushr 29) and 0x3
            val immhi = (insn ushr 5) and 0x7ffff
            val imm21 = signExtend((immhi shl 2) or immlo, 21)
            val rd = regName(insn and 0x1F, is64 = true)
            val target = if (isAdrp) {
                (addr and -4096L) + (imm21.toLong() shl 12)
            } else {
                addr + imm21
            }
            return Arm64Instruction(
                addr,
                rawHex,
                if (isAdrp) "adrp" else "adr",
                "$rd, 0x${target.toString(16)}",
                buildNote(symAtAddr, symbolByAddress[target])
            )
        }

        // Move wide immediate: MOVN / MOVZ / MOVK (sf opc 100101 hw imm16 rd)
        if ((insn and 0x1f800000) == 0x12800000) {
            val is64 = ((insn ushr 31) and 1) == 1
            val opc = (insn ushr 29) and 0x3
            val hw = ((insn ushr 21) and 0x3) * 16
            val imm16 = (insn ushr 5) and 0xffff
            val rd = regName(insn and 0x1F, is64)
            val mnem = when (opc) {
                0 -> "movn"
                2 -> "movz"
                3 -> "movk"
                else -> null
            }
            if (mnem != null) {
                val shift = if (hw > 0) ", lsl #$hw" else ""
                return Arm64Instruction(addr, rawHex, mnem, "$rd, #0x${imm16.toString(16)}$shift", symAtAddr)
            }
        }

        // ADD / ADDS / SUB / SUBS (immediate): sf op S 10001 sh imm12 rn rd
        if ((insn and 0x1f000000) == 0x11000000) {
            val is64 = ((insn ushr 31) and 1) == 1
            val isSub = ((insn ushr 30) and 1) == 1
            val isSetFlags = ((insn ushr 29) and 1) == 1
            val sh = ((insn ushr 22) and 1) == 1
            val imm12 = (insn ushr 10) and 0xfff
            val rnIdx = (insn ushr 5) and 0x1F
            val rdIdx = insn and 0x1F
            val immVal = if (sh) imm12 shl 12 else imm12
            val rn = regName(rnIdx, is64, allowZero = false) // SP allowed
            val rd = regName(rdIdx, is64, allowZero = isSetFlags)
            if (isSetFlags && rdIdx == 31) {
                val mnem = if (isSub) "cmp" else "cmn"
                return Arm64Instruction(addr, rawHex, mnem, "$rn, #0x${immVal.toString(16)}", symAtAddr)
            }
            if (!isSub && !isSetFlags && immVal == 0 && (rdIdx == 31 || rnIdx == 31)) {
                return Arm64Instruction(addr, rawHex, "mov", "$rd, $rn", symAtAddr)
            }
            val mnem = when {
                isSub && isSetFlags -> "subs"
                isSub -> "sub"
                isSetFlags -> "adds"
                else -> "add"
            }
            return Arm64Instruction(addr, rawHex, mnem, "$rd, $rn, #0x${immVal.toString(16)}", symAtAddr)
        }

        // Load/Store Pair (LDP/STP)
        if ((insn and 0x3a000000) == 0x28000000) {
            val opc = (insn ushr 30) and 0x3
            val isLoad = ((insn ushr 22) and 1) == 1
            val mode = (insn ushr 23) and 0x3
            val is64 = opc >= 2
            val scale = if (is64) 8 else 4
            val imm7 = signExtend((insn ushr 15) and 0x7f, 7) * scale
            val rt2 = regName((insn ushr 10) and 0x1F, is64, allowZero = true)
            val rn = regName((insn ushr 5) and 0x1F, is64 = true, allowZero = false)
            val rt1 = regName(insn and 0x1F, is64, allowZero = true)
            val mnem = if (isLoad) "ldp" else "stp"
            val addrMode = when (mode) {
                1 -> "[$rn], #$imm7"
                3 -> "[$rn, #$imm7]!"
                else -> if (imm7 == 0) "[$rn]" else "[$rn, #$imm7]"
            }
            return Arm64Instruction(addr, rawHex, mnem, "$rt1, $rt2, $addrMode", symAtAddr)
        }

        // Load/Store Register (unsigned immediate): size 111 V 01 opc imm12 rn rt
        if ((insn and 0x3b000000) == 0x39000000) {
            val size = (insn ushr 30) and 0x3
            val v = (insn ushr 26) and 1
            val opc = (insn ushr 22) and 0x3
            val imm12 = (insn ushr 10) and 0xfff
            val rn = regName((insn ushr 5) and 0x1F, is64 = true, allowZero = false)
            val rtIdx = insn and 0x1F
            if (v == 0) {
                val scale = 1 shl size
                val offsetBytes = imm12 * scale
                val isLoad = opc != 0
                val is64Reg = size == 3 || (size == 2 && opc == 2)
                val rt = regName(rtIdx, is64Reg, allowZero = true)
                val mnem = when {
                    size == 0 && opc == 0 -> "strb"
                    size == 0 && opc == 1 -> "ldrb"
                    size == 0 && opc >= 2 -> "ldrsb"
                    size == 1 && opc == 0 -> "strh"
                    size == 1 && opc == 1 -> "ldrh"
                    size == 1 && opc >= 2 -> "ldrsh"
                    size == 2 && opc == 2 -> "ldrsw"
                    isLoad -> "ldr"
                    else -> "str"
                }
                val mem = if (offsetBytes == 0) "[$rn]" else "[$rn, #0x${offsetBytes.toString(16)}]"
                return Arm64Instruction(addr, rawHex, mnem, "$rt, $mem", symAtAddr)
            }
        }

        // Logical shifted register: ORR / MOV (reg) / AND / EOR
        if ((insn and 0x1f000000) == 0x0a000000) {
            val is64 = ((insn ushr 31) and 1) == 1
            val opc = (insn ushr 29) and 0x3
            val n = (insn ushr 21) and 1
            val rmIdx = (insn ushr 16) and 0x1F
            val imm6 = (insn ushr 10) and 0x3f
            val rnIdx = (insn ushr 5) and 0x1F
            val rdIdx = insn and 0x1F
            val rd = regName(rdIdx, is64, allowZero = true)
            val rn = regName(rnIdx, is64, allowZero = true)
            val rm = regName(rmIdx, is64, allowZero = true)
            if (opc == 1 && n == 0 && rnIdx == 31 && imm6 == 0) {
                return Arm64Instruction(addr, rawHex, "mov", "$rd, $rm", symAtAddr)
            }
            val mnem = when (opc) {
                0 -> "and"
                1 -> "orr"
                2 -> "eor"
                3 -> if (rdIdx == 31) "tst" else "ands"
                else -> "and"
            }
            val ops = if (mnem == "tst") "$rn, $rm" else "$rd, $rn, $rm"
            return Arm64Instruction(addr, rawHex, mnem, ops, symAtAddr)
        }

        // ADD / SUB shifted register
        if ((insn and 0x1f200000) == 0x0b000000) {
            val is64 = ((insn ushr 31) and 1) == 1
            val isSub = ((insn ushr 30) and 1) == 1
            val isSetFlags = ((insn ushr 29) and 1) == 1
            val rm = regName((insn ushr 16) and 0x1F, is64, allowZero = true)
            val rn = regName((insn ushr 5) and 0x1F, is64, allowZero = true)
            val rdIdx = insn and 0x1F
            val rd = regName(rdIdx, is64, allowZero = true)
            if (isSetFlags && rdIdx == 31) {
                return Arm64Instruction(addr, rawHex, if (isSub) "cmp" else "cmn", "$rn, $rm", symAtAddr)
            }
            val mnem = when {
                isSub && isSetFlags -> "subs"
                isSub -> "sub"
                isSetFlags -> "adds"
                else -> "add"
            }
            return Arm64Instruction(addr, rawHex, mnem, "$rd, $rn, $rm", symAtAddr)
        }

        return Arm64Instruction(addr, rawHex, ".word", "0x$rawHex", symAtAddr)
    }

    private fun buildNote(symAtAddr: String?, targetSym: String?): String? {
        return when {
            targetSym != null && symAtAddr != null -> "$symAtAddr | -> $targetSym"
            targetSym != null -> "-> $targetSym"
            else -> symAtAddr
        }
    }

    private fun regName(idx: Int, is64: Boolean, allowZero: Boolean = true): String {
        if (idx == 31) {
            return when {
                allowZero && is64 -> "xzr"
                allowZero -> "wzr"
                is64 -> "sp"
                else -> "wsp"
            }
        }
        return if (is64) "x$idx" else "w$idx"
    }

    private fun signExtend(value: Int, bits: Int): Int {
        val shift = 32 - bits
        return (value shl shift) shr shift
    }
}
