package com.example.engine.resources

import com.example.model.ArscTableSummary
import com.example.model.ResourceEntry
import com.example.model.ResourceTypeGroup
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal object ResChunks {
    const val RES_STRING_POOL_TYPE = 0x0001
    const val RES_TABLE_TYPE = 0x0002
    const val RES_XML_TYPE = 0x0003
    const val RES_XML_START_NAMESPACE_TYPE = 0x0100
    const val RES_XML_END_NAMESPACE_TYPE = 0x0101
    const val RES_XML_START_ELEMENT_TYPE = 0x0102
    const val RES_XML_END_ELEMENT_TYPE = 0x0103
    const val RES_XML_CDATA_TYPE = 0x0104
    const val RES_XML_RESOURCE_MAP_TYPE = 0x0180
    const val RES_TABLE_PACKAGE_TYPE = 0x0200
    const val RES_TABLE_TYPE_TYPE = 0x0201
    const val RES_TABLE_TYPE_SPEC_TYPE = 0x0202
    const val UTF8_FLAG = 1 shl 8
}

internal object ResValueTypes {
    const val TYPE_NULL = 0x00
    const val TYPE_REFERENCE = 0x01
    const val TYPE_ATTRIBUTE = 0x02
    const val TYPE_STRING = 0x03
    const val TYPE_FLOAT = 0x04
    const val TYPE_DIMENSION = 0x05
    const val TYPE_FRACTION = 0x06
    const val TYPE_DYNAMIC_REFERENCE = 0x07
    const val TYPE_INT_DEC = 0x10
    const val TYPE_INT_HEX = 0x11
    const val TYPE_INT_BOOLEAN = 0x12
    const val TYPE_FIRST_COLOR_INT = 0x1c
    const val TYPE_LAST_COLOR_INT = 0x1f
}

internal class StringPoolReader {
    fun readStringPool(buf: ByteBuffer, chunkStart: Int, chunkSize: Int): List<String> {
        if (chunkStart + 28 > buf.limit() || chunkStart + chunkSize > buf.limit()) return emptyList()
        buf.position(chunkStart + 8)
        val stringCount = buf.int
        val styleCount = buf.int
        val flags = buf.int
        val stringsStart = buf.int
        buf.int // stylesStart

        if (stringCount <= 0 || stringCount > 2_000_000) return emptyList()
        val isUtf8 = (flags and ResChunks.UTF8_FLAG) != 0

        val offsets = IntArray(stringCount)
        for (i in 0 until stringCount) {
            if (buf.remaining() < 4) break
            offsets[i] = buf.int
        }

        val poolDataBase = chunkStart + stringsStart
        val result = ArrayList<String>(stringCount)
        for (i in 0 until stringCount) {
            val strPos = poolDataBase + offsets[i]
            if (strPos < chunkStart || strPos >= chunkStart + chunkSize || strPos >= buf.limit()) {
                result.add("")
                continue
            }
            result.add(if (isUtf8) readUtf8String(buf, strPos) else readUtf16String(buf, strPos))
        }
        return result
    }

    private fun readUtf8String(buf: ByteBuffer, offset: Int): String {
        return try {
            var pos = offset
            // skip char length (1 or 2 bytes)
            val c1 = buf.get(pos).toInt() and 0xFF
            pos += if ((c1 and 0x80) != 0) 2 else 1
            // read byte length (1 or 2 bytes)
            val b1 = buf.get(pos).toInt() and 0xFF
            val byteLen: Int
            if ((b1 and 0x80) != 0) {
                val b2 = buf.get(pos + 1).toInt() and 0xFF
                byteLen = ((b1 and 0x7F) shl 8) or b2
                pos += 2
            } else {
                byteLen = b1
                pos += 1
            }
            if (byteLen <= 0 || pos + byteLen > buf.limit()) return ""
            val bytes = ByteArray(byteLen)
            for (k in 0 until byteLen) {
                bytes[k] = buf.get(pos + k)
            }
            String(bytes, Charsets.UTF_8)
        } catch (_: Exception) {
            ""
        }
    }

    private fun readUtf16String(buf: ByteBuffer, offset: Int): String {
        return try {
            var pos = offset
            val u1 = buf.getShort(pos).toInt() and 0xFFFF
            val charLen: Int
            if ((u1 and 0x8000) != 0) {
                val u2 = buf.getShort(pos + 2).toInt() and 0xFFFF
                charLen = ((u1 and 0x7FFF) shl 16) or u2
                pos += 4
            } else {
                charLen = u1
                pos += 2
            }
            if (charLen <= 0 || pos + charLen * 2 > buf.limit()) return ""
            val chars = CharArray(charLen)
            for (k in 0 until charLen) {
                chars[k] = buf.getShort(pos + k * 2).toInt().toChar()
            }
            String(chars)
        } catch (_: Exception) {
            ""
        }
    }
}

class ArscParser {
    private val poolReader = StringPoolReader()

    fun parse(bytes: ByteArray): ArscTableSummary {
        val warnings = mutableListOf<String>()
        if (bytes.size < 12) {
            return emptySummary("Binary resources.arsc truncated (< 12 bytes).")
        }
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val tableType = buf.short.toInt() and 0xFFFF
        val tableHeaderSize = buf.short.toInt() and 0xFFFF
        val tableSize = buf.int
        if (tableType != ResChunks.RES_TABLE_TYPE) {
            return emptySummary("Unexpected resources.arsc header chunk: 0x${tableType.toString(16)}")
        }
        val packageCount = buf.int
        var pos = tableHeaderSize
        var globalStrings: List<String> = emptyList()

        var primaryPkgName = "unknown"
        var primaryPkgId = 0x7f
        val idToNameMap = LinkedHashMap<Int, String>()
        val idToDisplayValueMap = LinkedHashMap<Int, String>()
        val groupedEntries = LinkedHashMap<String, LinkedHashMap<Int, MutableList<Pair<String, Boolean>>>>()

        while (pos + 8 <= buf.limit() && pos < tableSize) {
            buf.position(pos)
            val chunkType = buf.short.toInt() and 0xFFFF
            val headerSize = buf.short.toInt() and 0xFFFF
            val chunkSize = buf.int
            if (chunkSize < 8 || pos + chunkSize > buf.limit()) {
                warnings.add("Stopped ARSC scan at malformed chunk offset 0x${pos.toString(16)}")
                break
            }

            when (chunkType) {
                ResChunks.RES_STRING_POOL_TYPE -> {
                    globalStrings = poolReader.readStringPool(buf, pos, chunkSize)
                }
                ResChunks.RES_TABLE_PACKAGE_TYPE -> {
                    parsePackageChunk(
                        buf = buf,
                        pkgStart = pos,
                        headerSize = headerSize,
                        chunkSize = chunkSize,
                        globalStrings = globalStrings,
                        onPackageHeader = { id, name ->
                            if (primaryPkgName == "unknown") {
                                primaryPkgId = id
                                primaryPkgName = name
                            }
                        },
                        idToNameMap = idToNameMap,
                        idToDisplayValueMap = idToDisplayValueMap,
                        groupedEntries = groupedEntries
                    )
                }
            }
            pos += chunkSize
        }

        val typeGroups = groupedEntries.map { (typeName, entryMap) ->
            val items = entryMap.map { (resId, samples) ->
                val refName = idToNameMap[resId] ?: "@0x${resId.toString(16)}"
                val entryName = refName.substringAfter('/')
                val first = samples.firstOrNull()
                ResourceEntry(
                    resourceId = resId,
                    typeName = typeName,
                    entryName = entryName,
                    configCount = samples.size,
                    sampleValue = first?.first ?: "",
                    isComplexBag = first?.second ?: false
                )
            }.sortedBy { it.entryName }
            ResourceTypeGroup(
                typeName = typeName,
                entryCount = items.size,
                entries = items
            )
        }.sortedBy { it.typeName }

        if (packageCount > 1) {
            warnings.add("ARSC contains $packageCount resource packages; indexed all into unified lookup.")
        }

        return ArscTableSummary(
            packageName = primaryPkgName,
            packageId = primaryPkgId,
            totalEntries = idToNameMap.size,
            typeGroups = typeGroups,
            idToNameMap = idToNameMap,
            idToDisplayValueMap = idToDisplayValueMap,
            warnings = warnings
        )
    }

    private fun parsePackageChunk(
        buf: ByteBuffer,
        pkgStart: Int,
        headerSize: Int,
        chunkSize: Int,
        globalStrings: List<String>,
        onPackageHeader: (Int, String) -> Unit,
        idToNameMap: MutableMap<Int, String>,
        idToDisplayValueMap: MutableMap<Int, String>,
        groupedEntries: MutableMap<String, LinkedHashMap<Int, MutableList<Pair<String, Boolean>>>>
    ) {
        if (pkgStart + 268 > buf.limit()) return
        buf.position(pkgStart + 8)
        val pkgId = buf.int
        val nameChars = CharArray(128)
        for (i in 0 until 128) {
            nameChars[i] = buf.short.toInt().toChar()
        }
        val pkgName = String(nameChars).substringBefore('\u0000')
        onPackageHeader(pkgId, pkgName.ifBlank { "pkg_$pkgId" })

        val typeStringsOffset = buf.int
        buf.int // lastPublicType
        val keyStringsOffset = buf.int
        buf.int // lastPublicKey

        var typeStrings: List<String> = emptyList()
        var keyStrings: List<String> = emptyList()

        if (typeStringsOffset > 0 && pkgStart + typeStringsOffset + 8 <= pkgStart + chunkSize) {
            buf.position(pkgStart + typeStringsOffset)
            val tType = buf.short.toInt() and 0xFFFF
            buf.short
            val tSize = buf.int
            if (tType == ResChunks.RES_STRING_POOL_TYPE) {
                typeStrings = poolReader.readStringPool(buf, pkgStart + typeStringsOffset, tSize)
            }
        }
        if (keyStringsOffset > 0 && pkgStart + keyStringsOffset + 8 <= pkgStart + chunkSize) {
            buf.position(pkgStart + keyStringsOffset)
            val kType = buf.short.toInt() and 0xFFFF
            buf.short
            val kSize = buf.int
            if (kType == ResChunks.RES_STRING_POOL_TYPE) {
                keyStrings = poolReader.readStringPool(buf, pkgStart + keyStringsOffset, kSize)
            }
        }

        var cursor = pkgStart + headerSize
        val pkgEnd = pkgStart + chunkSize
        while (cursor + 8 <= pkgEnd && cursor + 8 <= buf.limit()) {
            buf.position(cursor)
            val childType = buf.short.toInt() and 0xFFFF
            val childHeaderSize = buf.short.toInt() and 0xFFFF
            val childSize = buf.int
            if (childSize < 8 || cursor + childSize > pkgEnd) break

            if (childType == ResChunks.RES_TABLE_TYPE_TYPE && cursor + 20 <= pkgEnd) {
                parseTypeChunk(
                    buf = buf,
                    chunkStart = cursor,
                    headerSize = childHeaderSize,
                    chunkSize = childSize,
                    pkgId = pkgId,
                    typeStrings = typeStrings,
                    keyStrings = keyStrings,
                    globalStrings = globalStrings,
                    idToNameMap = idToNameMap,
                    idToDisplayValueMap = idToDisplayValueMap,
                    groupedEntries = groupedEntries
                )
            }
            cursor += childSize
        }
    }

    private fun parseTypeChunk(
        buf: ByteBuffer,
        chunkStart: Int,
        headerSize: Int,
        chunkSize: Int,
        pkgId: Int,
        typeStrings: List<String>,
        keyStrings: List<String>,
        globalStrings: List<String>,
        idToNameMap: MutableMap<Int, String>,
        idToDisplayValueMap: MutableMap<Int, String>,
        groupedEntries: MutableMap<String, LinkedHashMap<Int, MutableList<Pair<String, Boolean>>>>
    ) {
        buf.position(chunkStart + 8)
        val typeId = buf.get().toInt() and 0xFF
        val flags = buf.get().toInt() and 0xFF
        buf.short // reserved
        val entryCount = buf.int
        val entriesStart = buf.int

        if (typeId == 0 || entryCount <= 0 || entryCount > 200_000) return
        val typeName = typeStrings.getOrNull(typeId - 1) ?: "type_$typeId"
        val isSparse = (flags and 0x01) != 0
        val isOffset16 = (flags and 0x02) != 0

        val offsetsBase = chunkStart + headerSize
        val entriesDataBase = chunkStart + entriesStart
        val chunkEnd = chunkStart + chunkSize

        val groupMap = groupedEntries.getOrPut(typeName) { LinkedHashMap() }

        for (idx in 0 until entryCount) {
            val entryIndex: Int
            val entryRelOffset: Int
            if (isSparse) {
                val pairPos = offsetsBase + idx * 4
                if (pairPos + 4 > chunkEnd) break
                entryIndex = buf.getShort(pairPos).toInt() and 0xFFFF
                entryRelOffset = (buf.getShort(pairPos + 2).toInt() and 0xFFFF) * 4
            } else if (isOffset16) {
                val offPos = offsetsBase + idx * 2
                if (offPos + 2 > chunkEnd) break
                val raw = buf.getShort(offPos).toInt() and 0xFFFF
                if (raw == 0xFFFF) continue
                entryIndex = idx
                entryRelOffset = raw * 4
            } else {
                val offPos = offsetsBase + idx * 4
                if (offPos + 4 > chunkEnd) break
                val raw = buf.getInt(offPos)
                if (raw == -1) continue
                entryIndex = idx
                entryRelOffset = raw
            }

            val entryPos = entriesDataBase + entryRelOffset
            if (entryPos + 8 > chunkEnd || entryPos < chunkStart) continue

            val entryFlags = buf.getShort(entryPos + 2).toInt() and 0xFFFF
            val keyIndex = buf.getInt(entryPos + 4)
            val keyName = keyStrings.getOrNull(keyIndex) ?: "res_${entryIndex.toString(16)}"
            val resId = (pkgId shl 24) or (typeId shl 16) or (entryIndex and 0xFFFF)

            idToNameMap.putIfAbsent(resId, "@$typeName/$keyName")

            val isComplex = (entryFlags and 0x0001) != 0
            val displayVal: String
            if (isComplex) {
                if (entryPos + 16 <= chunkEnd) {
                    val bagCount = buf.getInt(entryPos + 12)
                    displayVal = "<bag count=$bagCount>"
                } else {
                    displayVal = "<bag>"
                }
            } else {
                // Standard Res_value right after 8-byte ResTable_entry
                if (entryPos + 16 <= chunkEnd) {
                    val valType = buf.get(entryPos + 11).toInt() and 0xFF
                    val valData = buf.getInt(entryPos + 12)
                    displayVal = formatTypedValue(valType, valData, globalStrings)
                } else {
                    displayVal = ""
                }
            }

            if (displayVal.isNotEmpty() && !idToDisplayValueMap.containsKey(resId)) {
                idToDisplayValueMap[resId] = displayVal
            }
            groupMap.getOrPut(resId) { ArrayList(1) }.add(displayVal to isComplex)
        }
    }

    private fun formatTypedValue(type: Int, data: Int, globalStrings: List<String>): String {
        return when (type) {
            ResValueTypes.TYPE_STRING -> globalStrings.getOrNull(data) ?: "str#$data"
            ResValueTypes.TYPE_REFERENCE -> "@0x${data.toString(16).padStart(8, '0')}"
            ResValueTypes.TYPE_ATTRIBUTE -> "?0x${data.toString(16).padStart(8, '0')}"
            ResValueTypes.TYPE_INT_DEC -> data.toString()
            ResValueTypes.TYPE_INT_HEX -> "0x${data.toString(16)}"
            ResValueTypes.TYPE_INT_BOOLEAN -> if (data != 0) "true" else "false"
            ResValueTypes.TYPE_FLOAT -> java.lang.Float.intBitsToFloat(data).toString()
            in ResValueTypes.TYPE_FIRST_COLOR_INT..ResValueTypes.TYPE_LAST_COLOR_INT ->
                "#${data.toUInt().toString(16).padStart(8, '0').uppercase()}"
            ResValueTypes.TYPE_DIMENSION -> decodeComplex(data, isFraction = false)
            ResValueTypes.TYPE_FRACTION -> decodeComplex(data, isFraction = true)
            ResValueTypes.TYPE_NULL -> "null"
            else -> "0x${data.toString(16)}"
        }
    }

    private fun decodeComplex(data: Int, isFraction: Boolean): String {
        val mantissaShift = 8
        val radixShift = 4
        val unitMask = 0x0F
        val radixMultipliers = floatArrayOf(1.0f, 1.0f / (1 shl 7), 1.0f / (1 shl 15), 1.0f / (1 shl 23))
        val mantissa = (data shr mantissaShift)
        val radix = (data shr radixShift) and 0x03
        val value = mantissa * radixMultipliers[radix]
        val unit = data and unitMask
        val suffix = if (isFraction) {
            when (unit) {
                0 -> "%"
                1 -> "%p"
                else -> "%"
            }
        } else {
            when (unit) {
                0 -> "px"
                1 -> "dp"
                2 -> "sp"
                3 -> "pt"
                4 -> "in"
                5 -> "mm"
                else -> "dim"
            }
        }
        return if (value % 1.0f == 0f) "${value.toInt()}$suffix" else "${"%.2f".format(value)}$suffix"
    }

    private fun emptySummary(warning: String) = ArscTableSummary(
        packageName = "unknown",
        packageId = 0x7f,
        totalEntries = 0,
        typeGroups = emptyList(),
        idToNameMap = emptyMap(),
        idToDisplayValueMap = emptyMap(),
        warnings = listOf(warning)
    )
}
