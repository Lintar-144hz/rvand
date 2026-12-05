package com.example.engine.dex

import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Annotation
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Field
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.MethodImplementation
import com.android.tools.smali.dexlib2.iface.debug.StartLocal
import com.android.tools.smali.dexlib2.iface.instruction.DualReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ThreeRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.ArrayPayload
import com.android.tools.smali.dexlib2.iface.instruction.formats.PackedSwitchPayload
import com.android.tools.smali.dexlib2.iface.instruction.formats.SparseSwitchPayload
import com.android.tools.smali.dexlib2.iface.reference.CallSiteReference
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.iface.value.AnnotationEncodedValue
import com.android.tools.smali.dexlib2.iface.value.ArrayEncodedValue
import com.android.tools.smali.dexlib2.iface.value.BooleanEncodedValue
import com.android.tools.smali.dexlib2.iface.value.ByteEncodedValue
import com.android.tools.smali.dexlib2.iface.value.CharEncodedValue
import com.android.tools.smali.dexlib2.iface.value.DoubleEncodedValue
import com.android.tools.smali.dexlib2.iface.value.EncodedValue
import com.android.tools.smali.dexlib2.iface.value.EnumEncodedValue
import com.android.tools.smali.dexlib2.iface.value.FieldEncodedValue
import com.android.tools.smali.dexlib2.iface.value.FloatEncodedValue
import com.android.tools.smali.dexlib2.iface.value.IntEncodedValue
import com.android.tools.smali.dexlib2.iface.value.LongEncodedValue
import com.android.tools.smali.dexlib2.iface.value.MethodEncodedValue
import com.android.tools.smali.dexlib2.iface.value.NullEncodedValue
import com.android.tools.smali.dexlib2.iface.value.ShortEncodedValue
import com.android.tools.smali.dexlib2.iface.value.StringEncodedValue
import com.android.tools.smali.dexlib2.iface.value.TypeEncodedValue
import com.example.model.ArscTableSummary
import java.util.TreeSet

data class DecompiledSourceOutput(
    val javaSource: String,
    val methodLineMap: Map<String, Int>,
    val notes: List<String>
)

class DalvikDecompiler {

    fun decompileClass(
        classDef: ClassDef,
        arsc: ArscTableSummary? = null,
        maxMethods: Int = 300
    ): DecompiledSourceOutput {
        val fullName = descriptorToJavaName(classDef.type)
        val pkgName = fullName.substringBeforeLast('.', "")
        val simpleName = fullName.substringAfterLast('.')
        val notes = mutableListOf<String>()
        val imports = TreeSet<String>()
        val methodLineMap = LinkedHashMap<String, Int>()

        val hasKotlinMeta = classDef.annotations.any { it.type == "Lkotlin/Metadata;" }
        if (hasKotlinMeta) {
            notes.add("Kotlin-compiled class (@kotlin.Metadata detected).")
        }
        if (classDef.sourceFile == null) {
            notes.add("Debug SourceFile attribute missing (likely stripped by R8/ProGuard).")
        }
        if (simpleName.length <= 2) {
            notes.add("Short minified identifier '$simpleName' suggests R8/ProGuard obfuscation.")
        }

        val bodyBuilder = StringBuilder()

        // Class annotations (excluding bulky kotlin.Metadata internals, summarized instead)
        for (ann in classDef.annotations) {
            if (ann.type == "Lkotlin/Metadata;") {
                bodyBuilder.append("// @kotlin.Metadata (Kotlin bytecode)\n")
            } else {
                collectTypeImport(ann.type, pkgName, imports)
                bodyBuilder.append(formatAnnotation(ann, pkgName, imports)).append('\n')
            }
        }

        val flags = classDef.accessFlags
        val kindKeyword = when {
            AccessFlags.ANNOTATION.isSet(flags) -> "@interface"
            AccessFlags.INTERFACE.isSet(flags) -> "interface"
            AccessFlags.ENUM.isSet(flags) -> "enum"
            else -> "class"
        }
        val classMods = formatClassModifiers(flags, kindKeyword)
        bodyBuilder.append(classMods).append(kindKeyword).append(' ').append(simpleName)

        val superDesc = classDef.superclass
        if (superDesc != null &&
            superDesc != "Ljava/lang/Object;" &&
            !(kindKeyword == "enum" && superDesc == "Ljava/lang/Enum;") &&
            kindKeyword != "interface"
        ) {
            val superShort = shortenType(superDesc, pkgName, imports)
            bodyBuilder.append(" extends ").append(superShort)
        }

        val ifaces = classDef.interfaces
        if (ifaces.isNotEmpty() && kindKeyword != "@interface") {
            val keyword = if (kindKeyword == "interface") " extends " else " implements "
            val ifaceNames = ifaces.joinToString(", ") { shortenType(it, pkgName, imports) }
            bodyBuilder.append(keyword).append(ifaceNames)
        }
        bodyBuilder.append(" {\n")

        // Fields
        val allFields = classDef.fields.toList()
        if (allFields.isNotEmpty()) {
            for (field in allFields) {
                emitField(field, pkgName, imports, arsc, bodyBuilder)
            }
            bodyBuilder.append('\n')
        }

        // Methods
        val allMethods = classDef.methods.toList()
        val methodsToRender = allMethods.take(maxMethods)
        if (allMethods.size > maxMethods) {
            notes.add("Truncated method decompilation at $maxMethods of ${allMethods.size} methods per settings limit.")
        }

        val methodEntries = mutableListOf<Pair<String, String>>() // key -> lines
        for (method in methodsToRender) {
            val mKey = "${method.name}(${method.parameterTypes.joinToString(",") { descriptorToSimpleType(it.toString()) }})"
            val mCode = decompileMethod(method, simpleName, pkgName, imports, arsc, kindKeyword == "interface")
            methodEntries.add(mKey to mCode)
        }

        // Assemble final header + imports + body + tracked method lines
        val header = StringBuilder()
        header.append("/*\n")
        header.append(" * Reconstructed by Reverse Lab Dalvik IR Decompiler\n")
        header.append(" * NOTE: This is static bytecode reconstruction, not original source code.\n")
        if (!classDef.sourceFile.isNullOrEmpty()) {
            header.append(" * Debug SourceFile: ").append(classDef.sourceFile).append('\n')
        }
        header.append(" */\n")
        if (pkgName.isNotEmpty()) {
            header.append("package ").append(pkgName).append(";\n\n")
        }
        val filteredImports = imports.filter {
            !it.startsWith("java.lang.") || it.substringAfter("java.lang.").contains('.')
        }
        if (filteredImports.isNotEmpty()) {
            for (imp in filteredImports) {
                header.append("import ").append(imp).append(";\n")
            }
            header.append('\n')
        }

        val fullOut = StringBuilder(header)
        fullOut.append(bodyBuilder)

        var currentLine = fullOut.toString().count { it == '\n' } + 1
        for ((idx, pair) in methodEntries.withIndex()) {
            methodLineMap[pair.first] = currentLine
            fullOut.append(pair.second)
            currentLine += pair.second.count { it == '\n' }
            if (idx < methodEntries.lastIndex) {
                fullOut.append('\n')
                currentLine += 1
            }
        }
        fullOut.append("}\n")

        return DecompiledSourceOutput(
            javaSource = fullOut.toString(),
            methodLineMap = methodLineMap,
            notes = notes
        )
    }

    private fun emitField(
        field: Field,
        pkgName: String,
        imports: MutableSet<String>,
        arsc: ArscTableSummary?,
        out: StringBuilder
    ) {
        for (ann in field.annotations) {
            out.append("    ").append(formatAnnotation(ann, pkgName, imports)).append('\n')
        }
        val mods = formatMemberModifiers(field.accessFlags)
        val typeName = shortenType(field.type, pkgName, imports)
        out.append("    ").append(mods).append(typeName).append(' ').append(field.name)
        val init = field.initialValue
        if (init != null) {
            val formatted = formatEncodedValue(init, pkgName, imports)
            out.append(" = ").append(formatted)
            if (init is IntEncodedValue && arsc != null) {
                val resName = arsc.idToNameMap[init.value]
                if (resName != null) {
                    out.append(" /* ").append(resName).append(" */")
                }
            }
        }
        out.append(";\n")
    }

    private fun decompileMethod(
        method: Method,
        ownerSimpleName: String,
        pkgName: String,
        imports: MutableSet<String>,
        arsc: ArscTableSummary?,
        inInterface: Boolean
    ): String {
        val out = StringBuilder()
        for (ann in method.annotations) {
            out.append("    ").append(formatAnnotation(ann, pkgName, imports)).append('\n')
        }

        val isStatic = AccessFlags.STATIC.isSet(method.accessFlags)
        val isAbstract = AccessFlags.ABSTRACT.isSet(method.accessFlags)
        val isNative = AccessFlags.NATIVE.isSet(method.accessFlags)
        val isCtor = method.name == "<init>"
        val isClinit = method.name == "<clinit>"

        val impl = method.implementation
        val debugNames = extractDebugParamAndLocalNames(impl, method, isStatic)

        if (isClinit) {
            out.append("    static {\n")
        } else {
            val mods = formatMethodModifiers(method.accessFlags, inInterface)
            out.append("    ").append(mods)
            if (!isCtor) {
                out.append(shortenType(method.returnType, pkgName, imports)).append(' ')
                out.append(method.name)
            } else {
                out.append(ownerSimpleName)
            }
            out.append('(')
            val paramNames = buildParamNames(method, isStatic, debugNames)
            method.parameters.forEachIndexed { idx, param ->
                if (idx > 0) out.append(", ")
                val pType = shortenType(param.type, pkgName, imports)
                val pName = param.name ?: paramNames.getOrNull(idx) ?: "arg$idx"
                out.append(pType).append(' ').append(pName)
            }
            out.append(')')
            if (impl == null || isAbstract || isNative) {
                out.append(";\n")
                return out.toString()
            }
            out.append(" {\n")
        }

        val methodImpl = impl ?: return out.toString()
        try {
            val bodyLines = decompileInstructions(method, methodImpl, pkgName, imports, arsc, isStatic, debugNames)
            for (line in bodyLines) {
                out.append("        ").append(line).append('\n')
            }
        } catch (e: Exception) {
            out.append("        // Decompilation fallback due to irregular bytecode: ${e.message}\n")
        }
        out.append("    }\n")
        return out.toString()
    }

    private data class IndexedInsn(
        val offset: Int,
        val insn: Instruction
    )

    private fun decompileInstructions(
        method: Method,
        impl: MethodImplementation,
        pkgName: String,
        imports: MutableSet<String>,
        arsc: ArscTableSummary?,
        isStatic: Boolean,
        debugNames: Map<Int, String>
    ): List<String> {
        val indexed = mutableListOf<IndexedInsn>()
        val payloads = HashMap<Int, Instruction>()
        var pc = 0
        for (insn in impl.instructions) {
            val op = insn.opcode
            if (op == Opcode.PACKED_SWITCH_PAYLOAD || op == Opcode.SPARSE_SWITCH_PAYLOAD || op == Opcode.ARRAY_PAYLOAD) {
                payloads[pc] = insn
            } else {
                indexed.add(IndexedInsn(pc, insn))
            }
            pc += insn.codeUnits
        }
        if (indexed.isEmpty()) return listOf("// empty method body")

        val totalRegs = impl.registerCount
        val paramRegCount = countParameterRegisters(method, isStatic)
        val firstParamReg = (totalRegs - paramRegCount).coerceAtLeast(0)

        // Register state: expression text + inferred type + whether it is a named variable
        val regExpr = HashMap<Int, String>()
        val regType = HashMap<Int, String>()
        val regVarName = HashMap<Int, String>()

        var cursorReg = firstParamReg
        if (!isStatic) {
            regExpr[cursorReg] = "this"
            regVarName[cursorReg] = "this"
            regType[cursorReg] = method.definingClass
            cursorReg++
        }
        method.parameters.forEachIndexed { idx, param ->
            val pName = param.name ?: debugNames[cursorReg] ?: "arg$idx"
            regExpr[cursorReg] = pName
            regVarName[cursorReg] = pName
            regType[cursorReg] = param.type
            cursorReg += if (param.type == "J" || param.type == "D") 2 else 1
        }
        debugNames.forEach { (reg, name) ->
            if (!regVarName.containsKey(reg) && name.isNotBlank()) {
                regVarName[reg] = name
            }
        }

        // Collect branch targets and loop headers
        val branchTargets = HashSet<Int>()
        val loopHeaders = HashSet<Int>()
        for (item in indexed) {
            val insn = item.insn
            if (insn is OffsetInstruction) {
                val target = item.offset + insn.codeOffset
                branchTargets.add(target)
                if (insn.codeOffset < 0) {
                    loopHeaders.add(target)
                }
            }
        }

        // Try-catch map by offset
        val tryStartMap = HashMap<Int, MutableList<String>>()
        val tryEndMap = HashMap<Int, MutableList<Pair<String, Int>>>()
        val catchEntryMap = HashMap<Int, MutableList<String>>()
        for (tb in impl.tryBlocks) {
            val tStart = tb.startCodeAddress
            val tEnd = tStart + tb.codeUnitCount
            tryStartMap.getOrPut(tStart) { mutableListOf() }.add("try {")
            for (h in tb.exceptionHandlers) {
                val exType = h.exceptionType?.let { shortenType(it, pkgName, imports) } ?: "Throwable"
                tryEndMap.getOrPut(tEnd) { mutableListOf() }.add(exType to h.handlerCodeAddress)
                catchEntryMap.getOrPut(h.handlerCodeAddress) { mutableListOf() }.add("catch ($exType ex_${h.handlerCodeAddress})")
            }
        }

        val lines = mutableListOf<String>()
        var indentLevel = 0
        fun emit(s: String) {
            val prefix = if (indentLevel > 0) "    ".repeat(indentLevel) else ""
            lines.add(prefix + s)
        }

        var lastResultExpr = "/* result */"
        var lastResultType = "Ljava/lang/Object;"
        var pendingNewInstanceType: String? = null
        val declaredVars = HashSet<String>()
        val openIfElseEnds = ArrayDeque<Int>()

        fun regRead(r: Int): String = regExpr[r] ?: regVarName[r] ?: "v$r"

        fun assignReg(r: Int, expr: String, typeDesc: String? = null, materialize: Boolean = false) {
            if (typeDesc != null) regType[r] = typeDesc
            val preferredName = regVarName[r]
            if (materialize || (preferredName != null && preferredName != "this" && !expr.startsWith(preferredName))) {
                val varName = preferredName ?: "v$r"
                val javaType = regType[r]?.let { shortenType(it, pkgName, imports) } ?: "var"
                if (declaredVars.add(varName)) {
                    emit("$javaType $varName = $expr;")
                } else {
                    emit("$varName = $expr;")
                }
                regExpr[r] = varName
            } else {
                regExpr[r] = expr
            }
        }

        // Map of if-branch skips (simple forward conditional inversion)
        val elseTargets = HashSet<Int>()

        for (idx in indexed.indices) {
            val (curPc, insn) = indexed[idx]

            // Close structured blocks ending at curPc
            while (openIfElseEnds.isNotEmpty() && openIfElseEnds.last() == curPc) {
                openIfElseEnds.removeLast()
                indentLevel = (indentLevel - 1).coerceAtLeast(0)
                if (curPc in elseTargets) {
                    elseTargets.remove(curPc)
                    emit("} else {")
                    indentLevel++
                } else {
                    emit("}")
                }
            }

            tryEndMap[curPc]?.let { handlers ->
                if (indentLevel > 0) indentLevel--
                val exList = handlers.joinToString(" | ") { it.first }
                emit("} // catch ($exList)")
            }
            catchEntryMap[curPc]?.let { catches ->
                emit("// handler: ${catches.joinToString(", ")}")
            }
            tryStartMap[curPc]?.forEach {
                emit(it)
                indentLevel++
            }
            if (curPc in loopHeaders) {
                emit("while (true) { // loop @0x${curPc.toString(16)}")
                indentLevel++
            } else if (curPc in branchTargets && openIfElseEnds.none { it == curPc }) {
                // Only emit label comment when jump isn't already structurally folded
                emit("/* L_${curPc.toString(16)}: */")
            }

            val op = insn.opcode
            when (op) {
                Opcode.NOP -> Unit
                Opcode.MOVE, Opcode.MOVE_FROM16, Opcode.MOVE_16,
                Opcode.MOVE_WIDE, Opcode.MOVE_WIDE_FROM16, Opcode.MOVE_WIDE_16,
                Opcode.MOVE_OBJECT, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_16 -> {
                    val t = insn as TwoRegisterInstruction
                    regExpr[t.registerA] = regRead(t.registerB)
                    regType[t.registerA] = regType[t.registerB] ?: "Ljava/lang/Object;"
                }
                Opcode.MOVE_RESULT, Opcode.MOVE_RESULT_WIDE, Opcode.MOVE_RESULT_OBJECT -> {
                    val o = insn as OneRegisterInstruction
                    val shouldMat = lastResultExpr.length > 48 || lastResultExpr.contains('(')
                    assignReg(o.registerA, lastResultExpr, lastResultType, materialize = shouldMat)
                }
                Opcode.MOVE_EXCEPTION -> {
                    val o = insn as OneRegisterInstruction
                    assignReg(o.registerA, "ex_${curPc.toString(16)}", "Ljava/lang/Throwable;", materialize = false)
                }
                Opcode.RETURN_VOID -> {
                    if (idx < indexed.lastIndex) emit("return;")
                }
                Opcode.RETURN, Opcode.RETURN_WIDE, Opcode.RETURN_OBJECT -> {
                    val o = insn as OneRegisterInstruction
                    emit("return ${regRead(o.registerA)};")
                }
                Opcode.CONST_4, Opcode.CONST_16, Opcode.CONST, Opcode.CONST_HIGH16 -> {
                    val o = insn as OneRegisterInstruction
                    val lit = (insn as NarrowLiteralInstruction).narrowLiteral
                    val resAnnotation = if (arsc != null && (lit ushr 24) == (arsc.packageId and 0xFF)) {
                        arsc.idToNameMap[lit]?.let { " /* $it */" } ?: ""
                    } else ""
                    val expr = if (lit == 0 && regType[o.registerA]?.startsWith("L") == true) {
                        "null"
                    } else if (lit in -9..1024) {
                        "$lit$resAnnotation"
                    } else {
                        "0x${lit.toString(16)}$resAnnotation"
                    }
                    assignReg(o.registerA, expr, "I")
                }
                Opcode.CONST_WIDE_16, Opcode.CONST_WIDE_32, Opcode.CONST_WIDE, Opcode.CONST_WIDE_HIGH16 -> {
                    val o = insn as OneRegisterInstruction
                    val lit = (insn as WideLiteralInstruction).wideLiteral
                    assignReg(o.registerA, "${lit}L", "J")
                }
                Opcode.CONST_STRING, Opcode.CONST_STRING_JUMBO -> {
                    val o = insn as OneRegisterInstruction
                    val str = ((insn as ReferenceInstruction).reference as StringReference).string
                    assignReg(o.registerA, "\"${escapeJavaString(str)}\"", "Ljava/lang/String;")
                }
                Opcode.CONST_CLASS -> {
                    val o = insn as OneRegisterInstruction
                    val typeDesc = ((insn as ReferenceInstruction).reference as TypeReference).type
                    assignReg(o.registerA, "${shortenType(typeDesc, pkgName, imports)}.class", "Ljava/lang/Class;")
                }
                Opcode.MONITOR_ENTER -> {
                    val o = insn as OneRegisterInstruction
                    emit("synchronized (${regRead(o.registerA)}) {")
                    indentLevel++
                }
                Opcode.MONITOR_EXIT -> {
                    indentLevel = (indentLevel - 1).coerceAtLeast(0)
                    emit("}")
                }
                Opcode.CHECK_CAST -> {
                    val o = insn as OneRegisterInstruction
                    val typeDesc = ((insn as ReferenceInstruction).reference as TypeReference).type
                    val jType = shortenType(typeDesc, pkgName, imports)
                    val cur = regRead(o.registerA)
                    val casted = if (cur.startsWith("((")) cur else "(($jType) $cur)"
                    assignReg(o.registerA, casted, typeDesc)
                }
                Opcode.INSTANCE_OF -> {
                    val t = insn as TwoRegisterInstruction
                    val typeDesc = ((insn as ReferenceInstruction).reference as TypeReference).type
                    val jType = shortenType(typeDesc, pkgName, imports)
                    assignReg(t.registerA, "(${regRead(t.registerB)} instanceof $jType)", "Z")
                }
                Opcode.ARRAY_LENGTH -> {
                    val t = insn as TwoRegisterInstruction
                    assignReg(t.registerA, "${regRead(t.registerB)}.length", "I")
                }
                Opcode.NEW_INSTANCE -> {
                    val o = insn as OneRegisterInstruction
                    val typeDesc = ((insn as ReferenceInstruction).reference as TypeReference).type
                    pendingNewInstanceType = typeDesc
                    regType[o.registerA] = typeDesc
                    regExpr[o.registerA] = "/* new ${shortenType(typeDesc, pkgName, imports)} */"
                }
                Opcode.NEW_ARRAY -> {
                    val t = insn as TwoRegisterInstruction
                    val typeDesc = ((insn as ReferenceInstruction).reference as TypeReference).type
                    val base = shortenType(typeDesc.removePrefix("["), pkgName, imports)
                    val sizeExpr = regRead(t.registerB)
                    assignReg(t.registerA, "new $base[$sizeExpr]", typeDesc, materialize = true)
                }
                Opcode.FILLED_NEW_ARRAY, Opcode.FILLED_NEW_ARRAY_RANGE -> {
                    val typeDesc = ((insn as ReferenceInstruction).reference as TypeReference).type
                    val base = shortenType(typeDesc.removePrefix("["), pkgName, imports)
                    val args = extractInvokeArgs(insn).joinToString(", ") { regRead(it) }
                    lastResultExpr = "new $base[]{$args}"
                    lastResultType = typeDesc
                }
                Opcode.FILL_ARRAY_DATA -> {
                    val o = insn as OneRegisterInstruction
                    val off = (insn as OffsetInstruction).codeOffset
                    val payload = payloads[curPc + off] as? ArrayPayload
                    if (payload != null) {
                        val elems = payload.arrayElements.take(16).joinToString(", ") { it.toString() }
                        val more = if (payload.arrayElements.size > 16) ", /* +${payload.arrayElements.size - 16} more */" else ""
                        emit("// fill ${regRead(o.registerA)} = {$elems$more};")
                    }
                }
                Opcode.THROW -> {
                    val o = insn as OneRegisterInstruction
                    emit("throw ${regRead(o.registerA)};")
                }
                Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32 -> {
                    val off = (insn as OffsetInstruction).codeOffset
                    val target = curPc + off
                    if (off < 0) {
                        emit("continue; // jump -> 0x${target.toString(16)}")
                        if (indentLevel > 0) {
                            indentLevel--
                            emit("}")
                        }
                    } else if (openIfElseEnds.isNotEmpty()) {
                        // Likely end of 'if' branch jumping over 'else'
                        elseTargets.add(openIfElseEnds.last())
                    } else {
                        emit("// goto L_${target.toString(16)}")
                    }
                }
                Opcode.PACKED_SWITCH, Opcode.SPARSE_SWITCH -> {
                    val o = insn as OneRegisterInstruction
                    val off = (insn as OffsetInstruction).codeOffset
                    val keyExpr = regRead(o.registerA)
                    emit("switch ($keyExpr) {")
                    indentLevel++
                    when (val p = payloads[curPc + off]) {
                        is PackedSwitchPayload -> {
                            p.switchElements.take(24).forEach { elem ->
                                emit("case ${elem.key}: /* -> L_${(curPc + elem.offset).toString(16)} */ break;")
                            }
                        }
                        is SparseSwitchPayload -> {
                            p.switchElements.take(24).forEach { elem ->
                                emit("case ${elem.key}: /* -> L_${(curPc + elem.offset).toString(16)} */ break;")
                            }
                        }
                    }
                    indentLevel = (indentLevel - 1).coerceAtLeast(0)
                    emit("}")
                }
                Opcode.IF_EQ, Opcode.IF_NE, Opcode.IF_LT, Opcode.IF_GE, Opcode.IF_GT, Opcode.IF_LE -> {
                    val t = insn as TwoRegisterInstruction
                    val condOp = invertedTwoRegCond(op)
                    val target = curPc + (insn as OffsetInstruction).codeOffset
                    val cond = "${regRead(t.registerA)} $condOp ${regRead(t.registerB)}"
                    if (insn.codeOffset > 0) {
                        emit("if ($cond) {")
                        indentLevel++
                        openIfElseEnds.addLast(target)
                    } else {
                        emit("if (${directTwoRegCond(op, regRead(t.registerA), regRead(t.registerB))}) continue;")
                    }
                }
                Opcode.IF_EQZ, Opcode.IF_NEZ, Opcode.IF_LTZ, Opcode.IF_GEZ, Opcode.IF_GTZ, Opcode.IF_LEZ -> {
                    val o = insn as OneRegisterInstruction
                    val target = curPc + (insn as OffsetInstruction).codeOffset
                    val valExpr = regRead(o.registerA)
                    val zeroLit = if (regType[o.registerA] == "Z") "false"
                    else if (regType[o.registerA]?.startsWith("L") == true || regType[o.registerA]?.startsWith("[") == true) "null"
                    else "0"
                    val condOp = invertedZeroCond(op)
                    if (insn.codeOffset > 0) {
                        emit("if ($valExpr $condOp $zeroLit) {")
                        indentLevel++
                        openIfElseEnds.addLast(target)
                    } else {
                        emit("if ($valExpr ${directZeroCond(op)} $zeroLit) continue;")
                    }
                }
                Opcode.AGET, Opcode.AGET_WIDE, Opcode.AGET_OBJECT, Opcode.AGET_BOOLEAN,
                Opcode.AGET_BYTE, Opcode.AGET_CHAR, Opcode.AGET_SHORT -> {
                    val t = insn as ThreeRegisterInstruction
                    val arr = regRead(t.registerB)
                    val index = regRead(t.registerC)
                    assignReg(t.registerA, "$arr[$index]", regType[t.registerB]?.removePrefix("["))
                }
                Opcode.APUT, Opcode.APUT_WIDE, Opcode.APUT_OBJECT, Opcode.APUT_BOOLEAN,
                Opcode.APUT_BYTE, Opcode.APUT_CHAR, Opcode.APUT_SHORT -> {
                    val t = insn as ThreeRegisterInstruction
                    emit("${regRead(t.registerB)}[${regRead(t.registerC)}] = ${regRead(t.registerA)};")
                }
                Opcode.IGET, Opcode.IGET_WIDE, Opcode.IGET_OBJECT, Opcode.IGET_BOOLEAN,
                Opcode.IGET_BYTE, Opcode.IGET_CHAR, Opcode.IGET_SHORT -> {
                    val t = insn as TwoRegisterInstruction
                    val fRef = (insn as ReferenceInstruction).reference as FieldReference
                    val recv = regRead(t.registerB)
                    assignReg(t.registerA, "$recv.${fRef.name}", fRef.type)
                }
                Opcode.IPUT, Opcode.IPUT_WIDE, Opcode.IPUT_OBJECT, Opcode.IPUT_BOOLEAN,
                Opcode.IPUT_BYTE, Opcode.IPUT_CHAR, Opcode.IPUT_SHORT -> {
                    val t = insn as TwoRegisterInstruction
                    val fRef = (insn as ReferenceInstruction).reference as FieldReference
                    emit("${regRead(t.registerB)}.${fRef.name} = ${regRead(t.registerA)};")
                }
                Opcode.SGET, Opcode.SGET_WIDE, Opcode.SGET_OBJECT, Opcode.SGET_BOOLEAN,
                Opcode.SGET_BYTE, Opcode.SGET_CHAR, Opcode.SGET_SHORT -> {
                    val o = insn as OneRegisterInstruction
                    val fRef = (insn as ReferenceInstruction).reference as FieldReference
                    val cls = shortenType(fRef.definingClass, pkgName, imports)
                    assignReg(o.registerA, "$cls.${fRef.name}", fRef.type)
                }
                Opcode.SPUT, Opcode.SPUT_WIDE, Opcode.SPUT_OBJECT, Opcode.SPUT_BOOLEAN,
                Opcode.SPUT_BYTE, Opcode.SPUT_CHAR, Opcode.SPUT_SHORT -> {
                    val o = insn as OneRegisterInstruction
                    val fRef = (insn as ReferenceInstruction).reference as FieldReference
                    val cls = shortenType(fRef.definingClass, pkgName, imports)
                    emit("$cls.${fRef.name} = ${regRead(o.registerA)};")
                }
                Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_SUPER, Opcode.INVOKE_DIRECT,
                Opcode.INVOKE_STATIC, Opcode.INVOKE_INTERFACE,
                Opcode.INVOKE_VIRTUAL_RANGE, Opcode.INVOKE_SUPER_RANGE, Opcode.INVOKE_DIRECT_RANGE,
                Opcode.INVOKE_STATIC_RANGE, Opcode.INVOKE_INTERFACE_RANGE -> {
                    val mRef = (insn as ReferenceInstruction).reference as MethodReference
                    val argRegs = extractInvokeArgs(insn)
                    val isStaticInvoke = op == Opcode.INVOKE_STATIC || op == Opcode.INVOKE_STATIC_RANGE

                    if (mRef.name == "<init>" && argRegs.isNotEmpty()) {
                        val targetReg = argRegs[0]
                        val clsName = shortenType(mRef.definingClass, pkgName, imports)
                        val ctorArgs = argRegs.drop(1).joinToString(", ") { regRead(it) }
                        if (targetReg == firstParamReg && !isStatic && mRef.definingClass != method.definingClass) {
                            emit("super($ctorArgs);")
                        } else if (targetReg == firstParamReg && !isStatic && mRef.definingClass == method.definingClass) {
                            emit("this($ctorArgs);")
                        } else {
                            val ctorExpr = "new $clsName($ctorArgs)"
                            assignReg(targetReg, ctorExpr, mRef.definingClass, materialize = false)
                            if (pendingNewInstanceType == mRef.definingClass) pendingNewInstanceType = null
                        }
                    } else {
                        val callExpr = if (isStaticInvoke) {
                            val clsName = shortenType(mRef.definingClass, pkgName, imports)
                            val args = argRegs.joinToString(", ") { regRead(it) }
                            "$clsName.${mRef.name}($args)"
                        } else if (argRegs.isNotEmpty()) {
                            val recv = if (op == Opcode.INVOKE_SUPER || op == Opcode.INVOKE_SUPER_RANGE) {
                                "super"
                            } else {
                                regRead(argRegs[0])
                            }
                            val args = argRegs.drop(1).joinToString(", ") { regRead(it) }
                            "$recv.${mRef.name}($args)"
                        } else {
                            "${mRef.name}()"
                        }

                        if (mRef.returnType == "V") {
                            emit("$callExpr;")
                        } else {
                            // Check if next instruction consumes result via move-result*
                            val nextOp = indexed.getOrNull(idx + 1)?.insn?.opcode
                            if (nextOp == Opcode.MOVE_RESULT || nextOp == Opcode.MOVE_RESULT_WIDE || nextOp == Opcode.MOVE_RESULT_OBJECT) {
                                lastResultExpr = callExpr
                                lastResultType = mRef.returnType
                            } else {
                                emit("$callExpr;")
                            }
                        }
                    }
                }
                Opcode.INVOKE_CUSTOM, Opcode.INVOKE_CUSTOM_RANGE -> {
                    val cs = (insn as ReferenceInstruction).reference as? CallSiteReference
                    val argRegs = extractInvokeArgs(insn)
                    val args = argRegs.joinToString(", ") { regRead(it) }
                    val expr = "/* lambda/invokedynamic */ ${cs?.methodName ?: "call"}($args)"
                    val nextOp = indexed.getOrNull(idx + 1)?.insn?.opcode
                    if (nextOp == Opcode.MOVE_RESULT_OBJECT || nextOp == Opcode.MOVE_RESULT || nextOp == Opcode.MOVE_RESULT_WIDE) {
                        lastResultExpr = expr
                        lastResultType = "Ljava/lang/Object;"
                    } else {
                        emit("$expr;")
                    }
                }
                Opcode.INVOKE_POLYMORPHIC, Opcode.INVOKE_POLYMORPHIC_RANGE -> {
                    val mRef = (insn as DualReferenceInstruction).reference as? MethodReference
                    val argRegs = extractInvokeArgs(insn)
                    val recv = argRegs.firstOrNull()?.let { regRead(it) } ?: "handle"
                    val args = argRegs.drop(1).joinToString(", ") { regRead(it) }
                    val expr = "$recv.${mRef?.name ?: "invoke"}($args)"
                    lastResultExpr = expr
                    lastResultType = mRef?.returnType ?: "Ljava/lang/Object;"
                }
                else -> {
                    handleArithmeticOrConversion(op, insn, ::regRead, ::assignReg)
                }
            }
        }

        while (openIfElseEnds.isNotEmpty()) {
            openIfElseEnds.removeLast()
            indentLevel = (indentLevel - 1).coerceAtLeast(0)
            emit("}")
        }
        while (indentLevel > 0) {
            indentLevel--
            emit("}")
        }

        return lines
    }

    private fun handleArithmeticOrConversion(
        op: Opcode,
        insn: Instruction,
        regRead: (Int) -> String,
        assignReg: (Int, String, String?, Boolean) -> Unit
    ) {
        val name = op.name.uppercase().replace('-', '_').replace('/', '_')
        when {
            // Unary / conversions (TwoRegisterInstruction)
            insn is TwoRegisterInstruction && (name.startsWith("NEG_") || name.startsWith("NOT_")) -> {
                val sym = if (name.startsWith("NEG_")) "-" else "~"
                assignReg(insn.registerA, "($sym${regRead(insn.registerB)})", null, false)
            }
            insn is TwoRegisterInstruction && name.contains("_TO_") -> {
                val targetType = when {
                    name.endsWith("_INT") -> "int"
                    name.endsWith("_LONG") -> "long"
                    name.endsWith("_FLOAT") -> "float"
                    name.endsWith("_DOUBLE") -> "double"
                    name.endsWith("_BYTE") -> "byte"
                    name.endsWith("_CHAR") -> "char"
                    name.endsWith("_SHORT") -> "short"
                    else -> "int"
                }
                assignReg(insn.registerA, "(($targetType) ${regRead(insn.registerB)})", null, false)
            }
            // Binary 2addr (TwoRegisterInstruction)
            insn is TwoRegisterInstruction && name.endsWith("_2ADDR") -> {
                val sym = binaryOpSymbol(name)
                assignReg(insn.registerA, "(${regRead(insn.registerA)} $sym ${regRead(insn.registerB)})", null, false)
            }
            // Binary 3-reg (ThreeRegisterInstruction)
            insn is ThreeRegisterInstruction -> {
                val sym = binaryOpSymbol(name)
                assignReg(insn.registerA, "(${regRead(insn.registerB)} $sym ${regRead(insn.registerC)})", null, false)
            }
            // Binary literal (TwoRegisterInstruction + NarrowLiteralInstruction)
            insn is TwoRegisterInstruction && insn is NarrowLiteralInstruction -> {
                val sym = binaryOpSymbol(name)
                assignReg(insn.registerA, "(${regRead(insn.registerB)} $sym ${insn.narrowLiteral})", null, false)
            }
        }
    }

    private fun binaryOpSymbol(opName: String): String = when {
        opName.startsWith("ADD_") -> "+"
        opName.startsWith("SUB_") -> "-"
        opName.startsWith("RSUB_") -> "-"
        opName.startsWith("MUL_") -> "*"
        opName.startsWith("DIV_") -> "/"
        opName.startsWith("REM_") -> "%"
        opName.startsWith("AND_") -> "&"
        opName.startsWith("OR_") -> "|"
        opName.startsWith("XOR_") -> "^"
        opName.startsWith("SHL_") -> "<<"
        opName.startsWith("SHR_") -> ">>"
        opName.startsWith("USHR_") -> ">>>"
        opName.startsWith("CMP") -> "-"
        else -> "?"
    }

    private fun invertedTwoRegCond(op: Opcode): String = when (op) {
        Opcode.IF_EQ -> "!="
        Opcode.IF_NE -> "=="
        Opcode.IF_LT -> ">="
        Opcode.IF_GE -> "<"
        Opcode.IF_GT -> "<="
        Opcode.IF_LE -> ">"
        else -> "=="
    }

    private fun directTwoRegCond(op: Opcode, a: String, b: String): String {
        val sym = when (op) {
            Opcode.IF_EQ -> "=="
            Opcode.IF_NE -> "!="
            Opcode.IF_LT -> "<"
            Opcode.IF_GE -> ">="
            Opcode.IF_GT -> ">"
            Opcode.IF_LE -> "<="
            else -> "=="
        }
        return "$a $sym $b"
    }

    private fun invertedZeroCond(op: Opcode): String = when (op) {
        Opcode.IF_EQZ -> "!="
        Opcode.IF_NEZ -> "=="
        Opcode.IF_LTZ -> ">="
        Opcode.IF_GEZ -> "<"
        Opcode.IF_GTZ -> "<="
        Opcode.IF_LEZ -> ">"
        else -> "=="
    }

    private fun directZeroCond(op: Opcode): String = when (op) {
        Opcode.IF_EQZ -> "=="
        Opcode.IF_NEZ -> "!="
        Opcode.IF_LTZ -> "<"
        Opcode.IF_GEZ -> ">="
        Opcode.IF_GTZ -> ">"
        Opcode.IF_LEZ -> "<="
        else -> "=="
    }

    private fun extractInvokeArgs(insn: Instruction): List<Int> {
        return when (insn) {
            is FiveRegisterInstruction -> {
                val count = insn.registerCount
                listOf(insn.registerC, insn.registerD, insn.registerE, insn.registerF, insn.registerG).take(count)
            }
            is RegisterRangeInstruction -> {
                val start = insn.startRegister
                (0 until insn.registerCount).map { start + it }
            }
            else -> emptyList()
        }
    }

    private fun extractDebugParamAndLocalNames(
        impl: MethodImplementation?,
        method: Method,
        isStatic: Boolean
    ): Map<Int, String> {
        val map = HashMap<Int, String>()
        if (impl == null) return map
        for (item in impl.debugItems) {
            if (item is StartLocal) {
                val n = item.name
                if (!n.isNullOrBlank()) {
                    map[item.register] = n
                }
            }
        }
        return map
    }

    private fun buildParamNames(method: Method, isStatic: Boolean, debugNames: Map<Int, String>): List<String> {
        val impl = method.implementation ?: return method.parameters.mapIndexed { i, p -> p.name ?: "arg$i" }
        val totalRegs = impl.registerCount
        val paramRegs = countParameterRegisters(method, isStatic)
        var reg = (totalRegs - paramRegs).coerceAtLeast(0)
        if (!isStatic) reg++
        return method.parameters.mapIndexed { idx, param ->
            val name = param.name ?: debugNames[reg] ?: "arg$idx"
            reg += if (param.type == "J" || param.type == "D") 2 else 1
            name
        }
    }

    private fun countParameterRegisters(method: Method, isStatic: Boolean): Int {
        var count = if (isStatic) 0 else 1
        for (p in method.parameterTypes) {
            count += if (p == "J" || p == "D") 2 else 1
        }
        return count
    }

    private fun formatAnnotation(ann: Annotation, pkgName: String, imports: MutableSet<String>): String {
        val name = shortenType(ann.type, pkgName, imports)
        if (ann.elements.isEmpty()) return "@$name"
        val args = ann.elements.joinToString(", ") { elem ->
            "${elem.name} = ${formatEncodedValue(elem.value, pkgName, imports)}"
        }
        return "@$name($args)"
    }

    private fun formatEncodedValue(v: EncodedValue, pkgName: String, imports: MutableSet<String>): String {
        return when (v) {
            is StringEncodedValue -> "\"${escapeJavaString(v.value)}\""
            is IntEncodedValue -> v.value.toString()
            is LongEncodedValue -> "${v.value}L"
            is FloatEncodedValue -> "${v.value}f"
            is DoubleEncodedValue -> v.value.toString()
            is BooleanEncodedValue -> v.value.toString()
            is ByteEncodedValue -> "(byte) ${v.value}"
            is ShortEncodedValue -> "(short) ${v.value}"
            is CharEncodedValue -> "'${v.value}'"
            is NullEncodedValue -> "null"
            is TypeEncodedValue -> "${shortenType(v.value, pkgName, imports)}.class"
            is EnumEncodedValue -> "${shortenType(v.value.definingClass, pkgName, imports)}.${v.value.name}"
            is FieldEncodedValue -> "${shortenType(v.value.definingClass, pkgName, imports)}.${v.value.name}"
            is MethodEncodedValue -> "${shortenType(v.value.definingClass, pkgName, imports)}::${v.value.name}"
            is ArrayEncodedValue -> "{${v.value.take(12).joinToString(", ") { formatEncodedValue(it, pkgName, imports) }}}"
            is AnnotationEncodedValue -> "@${shortenType(v.type, pkgName, imports)}"
            else -> v.toString()
        }
    }

    private fun formatClassModifiers(flags: Int, kind: String): String {
        val sb = StringBuilder()
        if (AccessFlags.PUBLIC.isSet(flags)) sb.append("public ")
        else if (AccessFlags.PROTECTED.isSet(flags)) sb.append("protected ")
        else if (AccessFlags.PRIVATE.isSet(flags)) sb.append("private ")
        if (AccessFlags.ABSTRACT.isSet(flags) && kind == "class") sb.append("abstract ")
        if (AccessFlags.STATIC.isSet(flags)) sb.append("static ")
        if (AccessFlags.FINAL.isSet(flags) && kind == "class") sb.append("final ")
        return sb.toString()
    }

    private fun formatMemberModifiers(flags: Int): String {
        val sb = StringBuilder()
        if (AccessFlags.PUBLIC.isSet(flags)) sb.append("public ")
        else if (AccessFlags.PROTECTED.isSet(flags)) sb.append("protected ")
        else if (AccessFlags.PRIVATE.isSet(flags)) sb.append("private ")
        if (AccessFlags.STATIC.isSet(flags)) sb.append("static ")
        if (AccessFlags.FINAL.isSet(flags)) sb.append("final ")
        if (AccessFlags.VOLATILE.isSet(flags)) sb.append("volatile ")
        if (AccessFlags.TRANSIENT.isSet(flags)) sb.append("transient ")
        return sb.toString()
    }

    private fun formatMethodModifiers(flags: Int, inInterface: Boolean): String {
        val sb = StringBuilder()
        if (AccessFlags.PUBLIC.isSet(flags)) sb.append("public ")
        else if (AccessFlags.PROTECTED.isSet(flags)) sb.append("protected ")
        else if (AccessFlags.PRIVATE.isSet(flags)) sb.append("private ")
        if (AccessFlags.STATIC.isSet(flags)) sb.append("static ")
        if (AccessFlags.FINAL.isSet(flags)) sb.append("final ")
        if (AccessFlags.ABSTRACT.isSet(flags) && !inInterface) sb.append("abstract ")
        if (AccessFlags.NATIVE.isSet(flags)) sb.append("native ")
        if (AccessFlags.SYNCHRONIZED.isSet(flags)) sb.append("synchronized ")
        return sb.toString()
    }

    private fun collectTypeImport(desc: String, currentPkg: String, imports: MutableSet<String>) {
        var clean = desc
        while (clean.startsWith("[")) clean = clean.substring(1)
        if (clean.startsWith("L") && clean.endsWith(";")) {
            val fq = clean.substring(1, clean.length - 1).replace('/', '.').replace('$', '.')
            val pkg = fq.substringBeforeLast('.', "")
            if (pkg.isNotEmpty() && pkg != currentPkg) {
                imports.add(fq)
            }
        }
    }

    private fun shortenType(desc: String, currentPkg: String, imports: MutableSet<String>): String {
        var dims = 0
        var cur = desc
        while (cur.startsWith("[")) {
            dims++
            cur = cur.substring(1)
        }
        val base = when (cur) {
            "V" -> "void"
            "Z" -> "boolean"
            "B" -> "byte"
            "S" -> "short"
            "C" -> "char"
            "I" -> "int"
            "J" -> "long"
            "F" -> "float"
            "D" -> "double"
            else -> {
                if (cur.startsWith("L") && cur.endsWith(";")) {
                    val fq = cur.substring(1, cur.length - 1).replace('/', '.').replace('$', '.')
                    val pkg = fq.substringBeforeLast('.', "")
                    if (pkg.isNotEmpty() && pkg != currentPkg) {
                        imports.add(fq)
                    }
                    fq.substringAfterLast('.')
                } else cur
            }
        }
        return base + "[]".repeat(dims)
    }

    private fun escapeJavaString(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) {
            when (c) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (c.code in 32..126) sb.append(c) else sb.append("\\u%04x".format(c.code))
            }
        }
        return sb.toString()
    }

    companion object {
        fun descriptorToJavaName(desc: String): String {
            var cur = desc
            var dims = 0
            while (cur.startsWith("[")) {
                dims++
                cur = cur.substring(1)
            }
            val base = when (cur) {
                "V" -> "void"
                "Z" -> "boolean"
                "B" -> "byte"
                "S" -> "short"
                "C" -> "char"
                "I" -> "int"
                "J" -> "long"
                "F" -> "float"
                "D" -> "double"
                else -> if (cur.startsWith("L") && cur.endsWith(";")) {
                    cur.substring(1, cur.length - 1).replace('/', '.')
                } else cur
            }
            return base + "[]".repeat(dims)
        }

        fun descriptorToSimpleType(desc: String): String {
            return descriptorToJavaName(desc).substringAfterLast('.')
        }
    }
}
