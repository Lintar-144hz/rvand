package com.example.engine.dex

import com.example.model.DexHeaderInfo
import java.nio.ByteBuffer
import java.nio.ByteOrder

class DexHeaderValidator {

    fun inspectHeader(dexFileName: String, bytes: ByteArray): DexHeaderInfo {
        if (bytes.size < 112) {
            return DexHeaderInfo(
                dexFileName = dexFileName,
                fileSizeBytes = bytes.size.toLong(),
                magicValid = false,
                dexVersion = "invalid",
                checksum = 0L,
                endianTag = 0L,
                stringIdsCount = 0,
                typeIdsCount = 0,
                protoIdsCount = 0,
                fieldIdsCount = 0,
                methodIdsCount = 0,
                classDefsCount = 0,
                dataSize = 0,
                parseError = "File smaller than 112-byte DEX header (${bytes.size} bytes)."
            )
        }

        val magicPrefix = String(bytes, 0, 4, Charsets.US_ASCII)
        val versionStr = String(bytes, 4, 3, Charsets.US_ASCII)
        val zeroByte = bytes[7]
        val magicValid = magicPrefix == "dex\n" && zeroByte == 0.toByte() && versionStr.all { it.isDigit() }

        val buf = ByteBuffer.wrap(bytes, 0, 112).order(ByteOrder.LITTLE_ENDIAN)
        buf.position(8)
        val checksum = buf.int.toLong() and 0xFFFFFFFFL
        buf.position(32)
        val declaredFileSize = buf.int.toLong() and 0xFFFFFFFFL
        val headerSize = buf.int
        val endianTag = buf.int.toLong() and 0xFFFFFFFFL
        buf.position(56)
        val stringIdsSize = buf.int
        buf.int // string_ids_off
        val typeIdsSize = buf.int
        buf.int // type_ids_off
        val protoIdsSize = buf.int
        buf.int // proto_ids_off
        val fieldIdsSize = buf.int
        buf.int // field_ids_off
        val methodIdsSize = buf.int
        buf.int // method_ids_off
        val classDefsSize = buf.int
        buf.int // class_defs_off
        val dataSize = buf.int

        val error = when {
            !magicValid -> "Invalid DEX magic header (expected 'dex\\n0xx\\0')."
            endianTag != 0x12345678L -> "Unsupported DEX endianness tag 0x${endianTag.toString(16)}."
            headerSize != 0x70 -> "Unexpected DEX header size: 0x${headerSize.toString(16)}."
            declaredFileSize > bytes.size.toLong() -> "Truncated DEX: header declares $declaredFileSize bytes, found ${bytes.size}."
            else -> null
        }

        return DexHeaderInfo(
            dexFileName = dexFileName,
            fileSizeBytes = bytes.size.toLong(),
            magicValid = magicValid,
            dexVersion = if (magicValid) versionStr else "invalid",
            checksum = checksum,
            endianTag = endianTag,
            stringIdsCount = stringIdsSize.coerceAtLeast(0),
            typeIdsCount = typeIdsSize.coerceAtLeast(0),
            protoIdsCount = protoIdsSize.coerceAtLeast(0),
            fieldIdsCount = fieldIdsSize.coerceAtLeast(0),
            methodIdsCount = methodIdsSize.coerceAtLeast(0),
            classDefsCount = classDefsSize.coerceAtLeast(0),
            dataSize = dataSize.coerceAtLeast(0),
            parseError = error
        )
    }
}
