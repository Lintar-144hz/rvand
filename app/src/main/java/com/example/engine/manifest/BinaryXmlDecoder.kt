package com.example.engine.manifest

import com.example.engine.resources.ResChunks
import com.example.engine.resources.ResValueTypes
import com.example.engine.resources.StringPoolReader
import com.example.model.ArscTableSummary
import com.example.model.ComponentType
import com.example.model.DecodedManifest
import com.example.model.IntentFilterInfo
import com.example.model.ManifestComponent
import com.example.model.UsesPermissionInfo
import java.nio.ByteBuffer
import java.nio.ByteOrder

class BinaryXmlDecoder {
    private val poolReader = StringPoolReader()

    companion object {
        private val ANDROID_ATTR_RES_MAP = mapOf(
            0x01010000 to "theme",
            0x01010001 to "label",
            0x01010002 to "icon",
            0x01010003 to "name",
            0x01010006 to "permission",
            0x0101000f to "debuggable",
            0x01010010 to "exported",
            0x01010011 to "process",
            0x01010018 to "authorities",
            0x0101001b to "scheme",
            0x01010024 to "value",
            0x01010025 to "resource",
            0x0101001e to "launchMode",
            0x0101001f to "screenOrientation",
            0x0101020c to "minSdkVersion",
            0x0101021b to "versionCode",
            0x0101021c to "versionName",
            0x01010270 to "targetSdkVersion",
            0x01010280 to "allowBackup",
            0x010104ec to "usesCleartextTraffic",
            0x0101057a to "appComponentFactory",
            0x0101022a to "host",
            0x01010271 to "maxSdkVersion"
        )

        private val DANGEROUS_PERMISSIONS = setOf(
            "android.permission.READ_CONTACTS",
            "android.permission.WRITE_CONTACTS",
            "android.permission.ACCESS_FINE_LOCATION",
            "android.permission.ACCESS_COARSE_LOCATION",
            "android.permission.ACCESS_BACKGROUND_LOCATION",
            "android.permission.CAMERA",
            "android.permission.RECORD_AUDIO",
            "android.permission.READ_PHONE_STATE",
            "android.permission.CALL_PHONE",
            "android.permission.READ_CALL_LOG",
            "android.permission.SEND_SMS",
            "android.permission.RECEIVE_SMS",
            "android.permission.READ_SMS",
            "android.permission.READ_EXTERNAL_STORAGE",
            "android.permission.WRITE_EXTERNAL_STORAGE",
            "android.permission.MANAGE_EXTERNAL_STORAGE",
            "android.permission.READ_MEDIA_IMAGES",
            "android.permission.READ_MEDIA_VIDEO",
            "android.permission.REQUEST_INSTALL_PACKAGES",
            "android.permission.SYSTEM_ALERT_WINDOW",
            "android.permission.BIND_ACCESSIBILITY_SERVICE",
            "android.permission.QUERY_ALL_PACKAGES",
            "android.permission.POST_NOTIFICATIONS"
        )
    }

    fun decodeXml(bytes: ByteArray, arsc: ArscTableSummary? = null): Pair<String, List<String>> {
        val warnings = mutableListOf<String>()
        if (bytes.size < 8) {
            return "<!-- Binary XML truncated (< 8 bytes) -->" to listOf("Truncated XML binary")
        }
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val rootType = buf.short.toInt() and 0xFFFF
        val rootHeaderSize = buf.short.toInt() and 0xFFFF
        val rootSize = buf.int

        if (rootType != ResChunks.RES_XML_TYPE) {
            // Check if it is already plain UTF-8 XML
            val textPreview = bytes.take(64).toByteArray().toString(Charsets.UTF_8).trimStart()
            if (textPreview.startsWith("<")) {
                return bytes.toString(Charsets.UTF_8) to emptyList()
            }
            return "<!-- Unsupported XML chunk 0x${rootType.toString(16)} -->" to
                listOf("Not an Android binary XML file (0x${rootType.toString(16)})")
        }

        var strings: List<String> = emptyList()
        var resourceIds = IntArray(0)
        val namespaces = LinkedHashMap<String, String>()
        val pendingNamespaces = LinkedHashMap<String, String>()
        val xmlOut = StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n")
        var indent = 0
        var pos = rootHeaderSize
        val endLimit = minOf(rootSize, bytes.size)

        while (pos + 8 <= endLimit) {
            buf.position(pos)
            val chunkType = buf.short.toInt() and 0xFFFF
            val headerSize = buf.short.toInt() and 0xFFFF
            val chunkSize = buf.int
            if (chunkSize < 8 || pos + chunkSize > endLimit) {
                warnings.add("Truncated XML chunk at offset 0x${pos.toString(16)}")
                break
            }

            when (chunkType) {
                ResChunks.RES_STRING_POOL_TYPE -> {
                    strings = poolReader.readStringPool(buf, pos, chunkSize)
                }
                ResChunks.RES_XML_RESOURCE_MAP_TYPE -> {
                    val count = (chunkSize - headerSize) / 4
                    resourceIds = IntArray(count)
                    buf.position(pos + headerSize)
                    for (i in 0 until count) {
                        resourceIds[i] = buf.int
                    }
                }
                ResChunks.RES_XML_START_NAMESPACE_TYPE -> {
                    if (pos + 24 <= endLimit) {
                        buf.position(pos + 16)
                        val prefixIdx = buf.int
                        val uriIdx = buf.int
                        val prefix = strings.getOrNull(prefixIdx).orEmpty()
                        val uri = strings.getOrNull(uriIdx).orEmpty()
                        if (uri.isNotEmpty()) {
                            namespaces[uri] = prefix
                            pendingNamespaces[prefix] = uri
                        }
                    }
                }
                ResChunks.RES_XML_START_ELEMENT_TYPE -> {
                    if (pos + 36 <= endLimit) {
                        buf.position(pos + 16)
                        val nsIdx = buf.int
                        val nameIdx = buf.int
                        val attrStart = buf.short.toInt() and 0xFFFF
                        val attrSize = buf.short.toInt() and 0xFFFF
                        val attrCount = buf.short.toInt() and 0xFFFF

                        val elemName = strings.getOrNull(nameIdx) ?: "elem"
                        val elemNs = if (nsIdx >= 0) strings.getOrNull(nsIdx) else null
                        val prefix = elemNs?.let { namespaces[it] }
                        val fullElem = if (!prefix.isNullOrEmpty()) "$prefix:$elemName" else elemName

                        xmlOut.append("  ".repeat(indent)).append('<').append(fullElem)
                        if (pendingNamespaces.isNotEmpty()) {
                            pendingNamespaces.forEach { (p, u) ->
                                val nsDecl = if (p.isEmpty()) "xmlns" else "xmlns:$p"
                                xmlOut.append(" ").append(nsDecl).append("=\"").append(escapeXml(u)).append("\"")
                            }
                            pendingNamespaces.clear()
                        }

                        val attrsBase = pos + 16 + attrStart
                        val step = if (attrSize >= 20) attrSize else 20
                        for (i in 0 until attrCount) {
                            val attrPos = attrsBase + i * step
                            if (attrPos + 20 > pos + chunkSize) break
                            buf.position(attrPos)
                            val aNsIdx = buf.int
                            val aNameIdx = buf.int
                            val aRawValIdx = buf.int
                            val aTypedSize = buf.short.toInt() and 0xFFFF
                            buf.get() // res0
                            val aTypedType = buf.get().toInt() and 0xFF
                            val aTypedData = buf.int

                            val rawAttrName = strings.getOrNull(aNameIdx).orEmpty()
                            val attrName = if (rawAttrName.isNotEmpty()) {
                                rawAttrName
                            } else {
                                val resId = resourceIds.getOrNull(aNameIdx) ?: 0
                                ANDROID_ATTR_RES_MAP[resId] ?: "attr_${aNameIdx}"
                            }
                            val aNs = if (aNsIdx >= 0) strings.getOrNull(aNsIdx) else null
                            val aPrefix = aNs?.let { namespaces[it] }
                            val fullAttr = if (!aPrefix.isNullOrEmpty()) "$aPrefix:$attrName" else attrName

                            val formattedValue = formatAttrValue(
                                rawValueIdx = aRawValIdx,
                                typedType = aTypedType,
                                typedData = aTypedData,
                                strings = strings,
                                arsc = arsc
                            )
                            xmlOut.append('\n').append("  ".repeat(indent + 1))
                                .append(fullAttr).append("=\"").append(escapeXml(formattedValue)).append('"')
                        }
                        xmlOut.append(">\n")
                        indent++
                    }
                }
                ResChunks.RES_XML_END_ELEMENT_TYPE -> {
                    if (pos + 24 <= endLimit) {
                        indent = (indent - 1).coerceAtLeast(0)
                        buf.position(pos + 16)
                        val nsIdx = buf.int
                        val nameIdx = buf.int
                        val elemName = strings.getOrNull(nameIdx) ?: "elem"
                        val elemNs = if (nsIdx >= 0) strings.getOrNull(nsIdx) else null
                        val prefix = elemNs?.let { namespaces[it] }
                        val fullElem = if (!prefix.isNullOrEmpty()) "$prefix:$elemName" else elemName
                        xmlOut.append("  ".repeat(indent)).append("</").append(fullElem).append(">\n")
                    }
                }
                ResChunks.RES_XML_CDATA_TYPE -> {
                    if (pos + 20 <= endLimit) {
                        buf.position(pos + 16)
                        val dataIdx = buf.int
                        val text = strings.getOrNull(dataIdx).orEmpty().trim()
                        if (text.isNotEmpty()) {
                            xmlOut.append("  ".repeat(indent)).append(escapeXml(text)).append('\n')
                        }
                    }
                }
            }
            pos += chunkSize
        }

        return xmlOut.toString() to warnings
    }

    fun decodeManifest(bytes: ByteArray, arsc: ArscTableSummary? = null): DecodedManifest {
        val (rawXml, xmlWarnings) = decodeXml(bytes, arsc)
        val warnings = xmlWarnings.toMutableList()

        if (bytes.size < 8) {
            return emptyManifest(rawXml, warnings)
        }
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val rootType = buf.short.toInt() and 0xFFFF
        val rootHeaderSize = buf.short.toInt() and 0xFFFF
        val rootSize = buf.int
        if (rootType != ResChunks.RES_XML_TYPE) {
            return emptyManifest(rawXml, warnings)
        }

        var strings: List<String> = emptyList()
        var resourceIds = IntArray(0)

        var packageName = ""
        var versionCode: Long? = null
        var versionName: String? = null
        var minSdk: Int? = null
        var targetSdk: Int? = null
        var compileSdk: Int? = null
        var appLabel: String? = null
        var appClass: String? = null
        var debuggable = false
        var allowBackup: Boolean? = null
        var usesCleartextTraffic: Boolean? = null
        var appComponentFactory: String? = null

        val permissions = mutableListOf<UsesPermissionInfo>()
        val customPermissions = mutableListOf<String>()
        val usesFeatures = mutableListOf<String>()
        val activities = mutableListOf<ManifestComponent>()
        val services = mutableListOf<ManifestComponent>()
        val receivers = mutableListOf<ManifestComponent>()
        val providers = mutableListOf<ManifestComponent>()
        val metaData = mutableListOf<Pair<String, String>>()

        // Parsing stack for nested intent-filters
        data class ComponentDraft(
            val type: ComponentType,
            val name: String,
            val exported: Boolean?,
            val permission: String?,
            val process: String?,
            val authorities: String?,
            val intentFilters: MutableList<IntentFilterInfo> = mutableListOf()
        )
        data class IntentFilterDraft(
            val actions: MutableList<String> = mutableListOf(),
            val categories: MutableList<String> = mutableListOf(),
            val dataSchemes: MutableList<String> = mutableListOf(),
            val dataHosts: MutableList<String> = mutableListOf()
        )

        var currentComponent: ComponentDraft? = null
        var currentIntentFilter: IntentFilterDraft? = null

        var pos = rootHeaderSize
        val endLimit = minOf(rootSize, bytes.size)

        while (pos + 8 <= endLimit) {
            buf.position(pos)
            val chunkType = buf.short.toInt() and 0xFFFF
            val headerSize = buf.short.toInt() and 0xFFFF
            val chunkSize = buf.int
            if (chunkSize < 8 || pos + chunkSize > endLimit) break

            when (chunkType) {
                ResChunks.RES_STRING_POOL_TYPE -> {
                    strings = poolReader.readStringPool(buf, pos, chunkSize)
                }
                ResChunks.RES_XML_RESOURCE_MAP_TYPE -> {
                    val count = (chunkSize - headerSize) / 4
                    resourceIds = IntArray(count)
                    buf.position(pos + headerSize)
                    for (i in 0 until count) resourceIds[i] = buf.int
                }
                ResChunks.RES_XML_START_ELEMENT_TYPE -> {
                    if (pos + 36 <= endLimit) {
                        buf.position(pos + 20)
                        val nameIdx = buf.int
                        val attrStart = buf.short.toInt() and 0xFFFF
                        val attrSize = buf.short.toInt() and 0xFFFF
                        val attrCount = buf.short.toInt() and 0xFFFF
                        val elemName = strings.getOrNull(nameIdx).orEmpty()

                        val attrs = LinkedHashMap<String, Pair<String, Int>>()
                        val attrsBase = pos + 16 + attrStart
                        val step = if (attrSize >= 20) attrSize else 20
                        for (i in 0 until attrCount) {
                            val attrPos = attrsBase + i * step
                            if (attrPos + 20 > pos + chunkSize) break
                            buf.position(attrPos)
                            buf.int // ns
                            val aNameIdx = buf.int
                            val aRawValIdx = buf.int
                            buf.short
                            buf.get()
                            val aTypedType = buf.get().toInt() and 0xFF
                            val aTypedData = buf.int

                            val rawAttrName = strings.getOrNull(aNameIdx).orEmpty()
                            val attrName = rawAttrName.ifEmpty {
                                val resId = resourceIds.getOrNull(aNameIdx) ?: 0
                                ANDROID_ATTR_RES_MAP[resId] ?: "attr_$aNameIdx"
                            }
                            val strVal = formatAttrValue(aRawValIdx, aTypedType, aTypedData, strings, arsc)
                            attrs[attrName] = strVal to aTypedData
                        }

                        when (elemName) {
                            "manifest" -> {
                                packageName = attrs["package"]?.first.orEmpty()
                                versionCode = attrs["versionCodeMajor"]?.second?.toLong()?.shl(32)
                                    ?.or(attrs["versionCode"]?.second?.toLong()?.and(0xFFFFFFFFL) ?: 0L)
                                    ?: attrs["versionCode"]?.second?.toLong()
                                versionName = attrs["versionName"]?.first
                                compileSdk = attrs["compileSdkVersion"]?.second
                            }
                            "uses-sdk" -> {
                                minSdk = attrs["minSdkVersion"]?.second
                                targetSdk = attrs["targetSdkVersion"]?.second
                            }
                            "uses-permission", "uses-permission-sdk-23" -> {
                                val permName = attrs["name"]?.first.orEmpty()
                                if (permName.isNotEmpty()) {
                                    permissions.add(
                                        UsesPermissionInfo(
                                            name = permName,
                                            maxSdkVersion = attrs["maxSdkVersion"]?.second,
                                            isDangerousOrSensitive = permName in DANGEROUS_PERMISSIONS
                                        )
                                    )
                                }
                            }
                            "permission" -> {
                                attrs["name"]?.first?.takeIf { it.isNotEmpty() }?.let { customPermissions.add(it) }
                            }
                            "uses-feature" -> {
                                val feat = attrs["name"]?.first
                                    ?: attrs["glEsVersion"]?.first?.let { "OpenGL ES $it" }
                                if (!feat.isNullOrEmpty()) usesFeatures.add(feat)
                            }
                            "application" -> {
                                val rawLabel = attrs["label"]?.first
                                val labelResId = attrs["label"]?.second
                                appLabel = if (rawLabel?.startsWith("@") == true && labelResId != null) {
                                    arsc?.idToDisplayValueMap?.get(labelResId) ?: rawLabel
                                } else rawLabel
                                appClass = attrs["name"]?.first
                                debuggable = attrs["debuggable"]?.second?.let { it != 0 } ?: false
                                allowBackup = attrs["allowBackup"]?.second?.let { it != 0 }
                                usesCleartextTraffic = attrs["usesCleartextTraffic"]?.second?.let { it != 0 }
                                appComponentFactory = attrs["appComponentFactory"]?.first
                            }
                            "activity", "activity-alias", "service", "receiver", "provider" -> {
                                val type = when (elemName) {
                                    "activity", "activity-alias" -> ComponentType.ACTIVITY
                                    "service" -> ComponentType.SERVICE
                                    "receiver" -> ComponentType.RECEIVER
                                    else -> ComponentType.PROVIDER
                                }
                                val rawName = attrs["name"]?.first ?: attrs["targetActivity"]?.first ?: "<unnamed>"
                                val resolvedName = if (rawName.startsWith(".") && packageName.isNotEmpty()) {
                                    "$packageName$rawName"
                                } else rawName
                                val exp = attrs["exported"]?.let { it.second != 0 }
                                currentComponent = ComponentDraft(
                                    type = type,
                                    name = resolvedName,
                                    exported = exp,
                                    permission = attrs["permission"]?.first,
                                    process = attrs["process"]?.first,
                                    authorities = attrs["authorities"]?.first
                                )
                            }
                            "intent-filter" -> {
                                if (currentComponent != null) {
                                    currentIntentFilter = IntentFilterDraft()
                                }
                            }
                            "action" -> {
                                attrs["name"]?.first?.let { currentIntentFilter?.actions?.add(it) }
                            }
                            "category" -> {
                                attrs["name"]?.first?.let { currentIntentFilter?.categories?.add(it) }
                            }
                            "data" -> {
                                attrs["scheme"]?.first?.let { currentIntentFilter?.dataSchemes?.add(it) }
                                attrs["host"]?.first?.let { currentIntentFilter?.dataHosts?.add(it) }
                            }
                            "meta-data" -> {
                                val k = attrs["name"]?.first.orEmpty()
                                val v = attrs["value"]?.first ?: attrs["resource"]?.first ?: ""
                                if (k.isNotEmpty()) metaData.add(k to v)
                            }
                        }
                    }
                }
                ResChunks.RES_XML_END_ELEMENT_TYPE -> {
                    if (pos + 24 <= endLimit) {
                        buf.position(pos + 20)
                        val nameIdx = buf.int
                        val elemName = strings.getOrNull(nameIdx).orEmpty()
                        when (elemName) {
                            "intent-filter" -> {
                                val draft = currentIntentFilter
                                if (draft != null) {
                                    currentComponent?.intentFilters?.add(
                                        IntentFilterInfo(
                                            actions = draft.actions.toList(),
                                            categories = draft.categories.toList(),
                                            dataSchemes = draft.dataSchemes.toList(),
                                            dataHosts = draft.dataHosts.toList()
                                        )
                                    )
                                }
                                currentIntentFilter = null
                            }
                            "activity", "activity-alias", "service", "receiver", "provider" -> {
                                val comp = currentComponent
                                if (comp != null) {
                                    val effectivelyExported = comp.exported ?: comp.intentFilters.isNotEmpty()
                                    val built = ManifestComponent(
                                        name = comp.name,
                                        type = comp.type,
                                        exported = comp.exported,
                                        effectivelyExported = effectivelyExported,
                                        permission = comp.permission,
                                        process = comp.process,
                                        authorities = comp.authorities,
                                        intentFilters = comp.intentFilters.toList()
                                    )
                                    when (comp.type) {
                                        ComponentType.ACTIVITY -> activities.add(built)
                                        ComponentType.SERVICE -> services.add(built)
                                        ComponentType.RECEIVER -> receivers.add(built)
                                        ComponentType.PROVIDER -> providers.add(built)
                                    }
                                }
                                currentComponent = null
                            }
                        }
                    }
                }
            }
            pos += chunkSize
        }

        return DecodedManifest(
            packageName = packageName.ifBlank { "unknown.package" },
            versionCode = versionCode,
            versionName = versionName,
            minSdk = minSdk,
            targetSdk = targetSdk,
            compileSdk = compileSdk,
            applicationLabel = appLabel,
            applicationClass = appClass,
            debuggable = debuggable,
            allowBackup = allowBackup,
            usesCleartextTraffic = usesCleartextTraffic,
            appComponentFactory = appComponentFactory,
            permissions = permissions,
            customPermissions = customPermissions,
            usesFeatures = usesFeatures,
            activities = activities,
            services = services,
            receivers = receivers,
            providers = providers,
            metaData = metaData,
            rawXml = rawXml,
            parseWarnings = warnings
        )
    }

    private fun formatAttrValue(
        rawValueIdx: Int,
        typedType: Int,
        typedData: Int,
        strings: List<String>,
        arsc: ArscTableSummary?
    ): String {
        if (rawValueIdx >= 0 && typedType == ResValueTypes.TYPE_STRING) {
            return strings.getOrNull(rawValueIdx) ?: ""
        }
        return when (typedType) {
            ResValueTypes.TYPE_STRING -> strings.getOrNull(typedData) ?: ""
            ResValueTypes.TYPE_REFERENCE, ResValueTypes.TYPE_DYNAMIC_REFERENCE -> {
                val resolved = arsc?.idToNameMap?.get(typedData)
                resolved ?: "@0x${typedData.toString(16).padStart(8, '0')}"
            }
            ResValueTypes.TYPE_ATTRIBUTE -> "?0x${typedData.toString(16).padStart(8, '0')}"
            ResValueTypes.TYPE_INT_BOOLEAN -> if (typedData != 0) "true" else "false"
            ResValueTypes.TYPE_INT_DEC -> typedData.toString()
            ResValueTypes.TYPE_INT_HEX -> "0x${typedData.toString(16)}"
            ResValueTypes.TYPE_FLOAT -> java.lang.Float.intBitsToFloat(typedData).toString()
            in ResValueTypes.TYPE_FIRST_COLOR_INT..ResValueTypes.TYPE_LAST_COLOR_INT ->
                "#${typedData.toUInt().toString(16).padStart(8, '0').uppercase()}"
            else -> if (rawValueIdx >= 0) strings.getOrNull(rawValueIdx) ?: "0x${typedData.toString(16)}"
            else "0x${typedData.toString(16)}"
        }
    }

    private fun escapeXml(s: String): String {
        return s.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
    }

    private fun emptyManifest(rawXml: String, warnings: List<String>) = DecodedManifest(
        packageName = "unknown.package",
        versionCode = null,
        versionName = null,
        minSdk = null,
        targetSdk = null,
        compileSdk = null,
        applicationLabel = null,
        applicationClass = null,
        debuggable = false,
        allowBackup = null,
        usesCleartextTraffic = null,
        appComponentFactory = null,
        permissions = emptyList(),
        customPermissions = emptyList(),
        usesFeatures = emptyList(),
        activities = emptyList(),
        services = emptyList(),
        receivers = emptyList(),
        providers = emptyList(),
        metaData = emptyList(),
        rawXml = rawXml,
        parseWarnings = warnings
    )
}
