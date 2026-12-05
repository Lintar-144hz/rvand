package com.example.engine.dex

import com.android.tools.smali.baksmali.Adaptors.ClassDefinition
import com.android.tools.smali.baksmali.BaksmaliOptions
import com.android.tools.smali.baksmali.formatter.BaksmaliWriter
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.dexbacked.DexBackedClassDef
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.example.model.ArscTableSummary
import com.example.model.ClassKind
import com.example.model.CrossReference
import com.example.model.DecompiledClassResult
import com.example.model.DexAnalysisIndex
import com.example.model.DexClassSummary
import com.example.model.DexFieldSummary
import com.example.model.DexHeaderInfo
import com.example.model.DexMethodSummary
import com.example.model.DexStringEntry
import com.example.model.XrefKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.StringWriter
import java.util.TreeMap
import java.util.zip.ZipFile
import kotlin.coroutines.coroutineContext

class DexAnalysisEngine(
    private val headerValidator: DexHeaderValidator = DexHeaderValidator(),
    private val decompiler: DalvikDecompiler = DalvikDecompiler()
) {
    private val loadedDexFiles = LinkedHashMap<String, DexBackedDexFile>()
    private val classLookup = LinkedHashMap<String, Pair<String, DexBackedClassDef>>()

    fun clearLoadedDexCache() {
        loadedDexFiles.clear()
        classLookup.clear()
    }

    fun getOriginalDexFile(dexFileName: String): DexBackedDexFile? = loadedDexFiles[dexFileName]

    fun getClassDexName(descriptor: String): String? = classLookup[descriptor]?.first

    fun getLoadedDexNames(): List<String> = loadedDexFiles.keys.toList()

    suspend fun indexApkDexFiles(
        apkFile: File,
        dexFileNames: List<String>,
        onProgress: (String, Float) -> Unit = { _, _ -> }
    ): DexAnalysisIndex = withContext(Dispatchers.Default) {
        clearLoadedDexCache()
        val headers = mutableListOf<DexHeaderInfo>()
        val classes = mutableListOf<DexClassSummary>()
        val allStrings = mutableListOf<DexStringEntry>()
        val seenStrings = HashSet<String>()
        val warnings = mutableListOf<String>()

        var totalMethods = 0
        var totalFields = 0
        var obfuscatedClassCount = 0
        var hasKotlinMetadata = false
        var missingDebugInfoCount = 0

        ZipFile(apkFile).use { zip ->
            val total = dexFileNames.size.coerceAtLeast(1)
            for ((idx, dexName) in dexFileNames.withIndex()) {
                coroutineContext.ensureActive()
                onProgress("Analyzing $dexName", (idx.toFloat() / total))
                val entry = zip.getEntry(dexName)
                if (entry == null) {
                    warnings.add("Expected DEX entry missing: $dexName")
                    continue
                }

                try {
                    val bytes = zip.getInputStream(entry).use { BufferedInputStream(it).readBytes() }
                    val hdr = headerValidator.inspectHeader(dexName, bytes)
                    headers.add(hdr)
                    if (hdr.parseError != null) {
                        warnings.add("$dexName: ${hdr.parseError}")
                    }
                    if (!hdr.magicValid) continue

                    val dexVersionNum = hdr.dexVersion.toIntOrNull() ?: 35
                    val api = when {
                        dexVersionNum >= 41 -> 35
                        dexVersionNum >= 39 -> 28
                        dexVersionNum >= 38 -> 26
                        else -> 24
                    }
                    val dexFile = DexBackedDexFile(Opcodes.forApi(api), bytes)
                    loadedDexFiles[dexName] = dexFile

                    for (cls in dexFile.classes) {
                        coroutineContext.ensureActive()
                        val fullName = DalvikDecompiler.descriptorToJavaName(cls.type)
                        val pkg = fullName.substringBeforeLast('.', "(default)")
                        val simple = fullName.substringAfterLast('.')
                        val flags = cls.accessFlags
                        val kind = when {
                            AccessFlags.ANNOTATION.isSet(flags) -> ClassKind.ANNOTATION
                            AccessFlags.INTERFACE.isSet(flags) -> ClassKind.INTERFACE
                            AccessFlags.ENUM.isSet(flags) -> ClassKind.ENUM
                            else -> ClassKind.CLASS
                        }
                        val annotations = cls.annotations.map { DalvikDecompiler.descriptorToJavaName(it.type) }
                        if (annotations.any { it == "kotlin.Metadata" }) {
                            hasKotlinMetadata = true
                        }
                        if (cls.sourceFile == null) {
                            missingDebugInfoCount++
                        }
                        val isObf = simple.length <= 2 || (pkg.length <= 2 && pkg != "(default)")
                        if (isObf) obfuscatedClassCount++

                        val mCount = cls.methods.count()
                        val fCount = cls.fields.count()
                        totalMethods += mCount
                        totalFields += fCount

                        classLookup[cls.type] = dexName to cls

                        classes.add(
                            DexClassSummary(
                                descriptor = cls.type,
                                fullName = fullName,
                                simpleName = simple,
                                packageName = pkg,
                                dexFileName = dexName,
                                accessFlags = flags,
                                accessModifiers = formatFlags(flags),
                                kind = kind,
                                superclassName = cls.superclass?.let { DalvikDecompiler.descriptorToJavaName(it) },
                                interfaces = cls.interfaces.map { DalvikDecompiler.descriptorToJavaName(it) },
                                sourceFile = cls.sourceFile,
                                methodCount = mCount,
                                fieldCount = fCount,
                                annotations = annotations,
                                isLikelyObfuscated = isObf
                            )
                        )
                    }

                    // Sample up to 6,000 meaningful strings per DEX to prevent memory bloat
                    var strCount = 0
                    for (sRef in dexFile.stringReferences) {
                        if (strCount >= 6000) break
                        val s = sRef.string
                        if (s.length in 3..512 && seenStrings.add("$dexName|$s")) {
                            allStrings.add(
                                DexStringEntry(
                                    value = s,
                                    dexFileName = dexName,
                                    category = classifyString(s)
                                )
                            )
                            strCount++
                        }
                    }
                } catch (oom: OutOfMemoryError) {
                    warnings.add("Memory limit reached while indexing $dexName; remaining DEX files skipped.")
                    break
                } catch (e: Exception) {
                    warnings.add("Failed parsing $dexName: ${e.message}")
                }
            }
        }

        val sortedClasses = classes.sortedBy { it.fullName }
        val pkgTree = TreeMap<String, MutableList<DexClassSummary>>()
        for (c in sortedClasses) {
            pkgTree.getOrPut(c.packageName) { mutableListOf() }.add(c)
        }

        DexAnalysisIndex(
            headers = headers,
            classes = sortedClasses,
            packageTree = pkgTree,
            strings = allStrings,
            totalMethods = totalMethods,
            totalFields = totalFields,
            obfuscatedClassCount = obfuscatedClassCount,
            hasKotlinMetadata = hasKotlinMetadata,
            missingDebugInfoCount = missingDebugInfoCount,
            warnings = warnings
        )
    }

    suspend fun decompileAndBaksmaliClass(
        descriptor: String,
        arsc: ArscTableSummary? = null,
        maxMethods: Int = 300
    ): DecompiledClassResult? = withContext(Dispatchers.Default) {
        val pair = classLookup[descriptor] ?: return@withContext null
        val (dexFileName, classDef) = pair

        val decomp = decompiler.decompileClass(classDef, arsc, maxMethods)
        val smali = generateSmali(classDef, arsc)
        val methods = classDef.methods.map { m ->
            val called = linkedSetOf<String>()
            val fields = linkedSetOf<String>()
            val strings = linkedSetOf<String>()
            val types = linkedSetOf<String>()
            var insnCount = 0
            m.implementation?.instructions?.forEach { insn ->
                insnCount++
                extractInstructionRefs(insn, called, fields, strings, types)
            }
            DexMethodSummary(
                id = "${classDef.type}->${m.name}(${m.parameterTypes.joinToString("")})${m.returnType}",
                definingClassDescriptor = classDef.type,
                name = m.name,
                returnType = DalvikDecompiler.descriptorToJavaName(m.returnType),
                parameterTypes = m.parameterTypes.map { DalvikDecompiler.descriptorToJavaName(it) },
                accessFlags = m.accessFlags,
                accessModifiers = formatFlags(m.accessFlags),
                registerCount = m.implementation?.registerCount ?: 0,
                instructionCount = insnCount,
                isConstructor = m.name == "<init>" || m.name == "<clinit>",
                hasImplementation = m.implementation != null,
                calledMethods = called.toList(),
                referencedFields = fields.toList(),
                referencedStrings = strings.toList(),
                referencedTypes = types.toList()
            )
        }

        val fields = classDef.fields.map { f ->
            DexFieldSummary(
                definingClassDescriptor = classDef.type,
                name = f.name,
                type = DalvikDecompiler.descriptorToJavaName(f.type),
                accessFlags = f.accessFlags,
                accessModifiers = formatFlags(f.accessFlags),
                initialValue = f.initialValue?.toString()
            )
        }

        DecompiledClassResult(
            descriptor = descriptor,
            fullName = DalvikDecompiler.descriptorToJavaName(descriptor),
            dexFileName = dexFileName,
            javaSource = decomp.javaSource,
            smaliSource = smali,
            methods = methods,
            fields = fields,
            methodLineMap = decomp.methodLineMap,
            decompilationNotes = decomp.notes
        )
    }

    suspend fun findCrossReferences(
        queryTarget: String,
        maxResults: Int = 150
    ): List<CrossReference> = withContext(Dispatchers.Default) {
        if (queryTarget.isBlank()) return@withContext emptyList()
        val results = mutableListOf<CrossReference>()
        val needle = queryTarget.trim()

        outer@ for ((_, pair) in classLookup) {
            coroutineContext.ensureActive()
            val classDef = pair.second
            val className = DalvikDecompiler.descriptorToJavaName(classDef.type)

            for (method in classDef.methods) {
                val impl = method.implementation ?: continue
                val mSig = "${method.name}(${method.parameterTypes.joinToString(", ") { DalvikDecompiler.descriptorToSimpleType(it) }})"
                for (insn in impl.instructions) {
                    val ref = (insn as? ReferenceInstruction)?.reference ?: continue
                    val match: Pair<XrefKind, String>? = when (ref) {
                        is MethodReference -> {
                            val fullRef = "${DalvikDecompiler.descriptorToJavaName(ref.definingClass)}.${ref.name}"
                            if (fullRef.contains(needle, ignoreCase = true) || ref.name == needle) {
                                XrefKind.CALLS to "$fullRef(...)"
                            } else null
                        }
                        is FieldReference -> {
                            val fullRef = "${DalvikDecompiler.descriptorToJavaName(ref.definingClass)}.${ref.name}"
                            if (fullRef.contains(needle, ignoreCase = true) || ref.name == needle) {
                                val kind = if (insn.opcode.name.contains("put", ignoreCase = true)) XrefKind.FIELD_WRITE else XrefKind.FIELD_READ
                                kind to fullRef
                            } else null
                        }
                        is TypeReference -> {
                            val fullRef = DalvikDecompiler.descriptorToJavaName(ref.type)
                            if (fullRef.contains(needle, ignoreCase = true) || ref.type == needle) {
                                XrefKind.TYPE_REF to fullRef
                            } else null
                        }
                        is StringReference -> {
                            if (ref.string.contains(needle, ignoreCase = true)) {
                                XrefKind.STRING_REF to "\"${ref.string.take(80)}\""
                            } else null
                        }
                        else -> null
                    }

                    if (match != null) {
                        results.add(
                            CrossReference(
                                sourceClass = className,
                                sourceMethod = mSig,
                                kind = match.first,
                                detail = match.second
                            )
                        )
                        if (results.size >= maxResults) break@outer
                        break // one hit per method keeps results clean
                    }
                }
            }
        }
        results
    }

    private fun generateSmali(classDef: ClassDef, arsc: ArscTableSummary?): String {
        return try {
            val options = BaksmaliOptions().apply {
                parameterRegisters = true
                localsDirective = true
                sequentialLabels = true
                debugInfo = true
                codeOffsets = true
                accessorComments = true
                if (arsc != null && arsc.idToNameMap.isNotEmpty()) {
                    resourceIds = arsc.idToNameMap
                }
            }
            val sw = StringWriter()
            val bw = BaksmaliWriter(sw)
            ClassDefinition(options, classDef).writeTo(bw)
            bw.flush()
            sw.toString()
        } catch (e: Exception) {
            "# Smali generation failed: ${e.message}"
        }
    }

    private fun extractInstructionRefs(
        insn: Instruction,
        called: MutableSet<String>,
        fields: MutableSet<String>,
        strings: MutableSet<String>,
        types: MutableSet<String>
    ) {
        val ref = (insn as? ReferenceInstruction)?.reference ?: return
        when (ref) {
            is MethodReference -> called.add("${DalvikDecompiler.descriptorToJavaName(ref.definingClass)}.${ref.name}")
            is FieldReference -> fields.add("${DalvikDecompiler.descriptorToJavaName(ref.definingClass)}.${ref.name}")
            is StringReference -> strings.add(ref.string)
            is TypeReference -> types.add(DalvikDecompiler.descriptorToJavaName(ref.type))
        }
    }

    private fun classifyString(s: String): String {
        val lower = s.lowercase()
        return when {
            lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("wss://") -> "URL"
            lower.contains("api_key") || lower.contains("secret") || lower.contains("bearer ") ||
                lower.contains("token") || lower.contains("password") -> "Credential/Key Hint"
            s.contains('/') && !s.contains(' ') -> "Path/MIME"
            s.matches(Regex("^[a-z][a-z0-9_]*(\\.[a-zA-Z0-9_]+){2,}$")) -> "Package/ID"
            s.startsWith("SELECT ") || s.startsWith("INSERT ") || s.startsWith("CREATE TABLE") -> "SQL"
            else -> "General"
        }
    }

    private fun formatFlags(flags: Int): String {
        return AccessFlags.getAccessFlagsForClass(flags).joinToString(" ") { it.toString() }
    }
}
