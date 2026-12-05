package com.example.engine.rebuild

import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.writer.builder.DexBuilder
import com.android.tools.smali.dexlib2.writer.io.MemoryDataStore
import com.android.tools.smali.dexlib2.writer.pool.DexPool
import com.android.tools.smali.smali.smaliFlexLexer
import com.android.tools.smali.smali.smaliParser
import com.android.tools.smali.smali.smaliTreeWalker
import com.example.model.SmaliValidationResult
import org.antlr.runtime.CommonTokenStream
import org.antlr.runtime.RecognitionException
import org.antlr.runtime.tree.CommonTreeNodeStream
import java.io.StringReader

data class CompiledSmaliUnit(
    val classDef: ClassDef,
    val warnings: List<String> = emptyList()
)

class SmaliCompiler {

    fun validateSmali(smaliSource: String, apiLevel: Int = 26): SmaliValidationResult {
        return compileToClassDef(smaliSource, apiLevel).fold(
            onSuccess = { unit ->
                SmaliValidationResult(
                    isValid = true,
                    errors = emptyList(),
                    warnings = unit.warnings
                )
            },
            onFailure = { err ->
                val lines = (err.message ?: "Unknown Smali syntax error")
                    .lines()
                    .filter { it.isNotBlank() }
                SmaliValidationResult(
                    isValid = false,
                    errors = lines.ifEmpty { listOf("Smali syntax validation failed.") },
                    warnings = emptyList()
                )
            }
        )
    }

    fun compileToClassDef(
        smaliSource: String,
        apiLevel: Int = 26,
        sharedDexBuilder: DexBuilder? = null
    ): Result<CompiledSmaliUnit> {
        if (smaliSource.isBlank()) {
            return Result.failure(IllegalArgumentException("Smali source is empty."))
        }
        val effectiveApi = apiLevel.coerceIn(19, 35)
        val collectedErrors = mutableListOf<String>()
        val collectedWarnings = mutableListOf<String>()

        if (!smaliSource.contains(".class ")) {
            collectedErrors.add("Missing required '.class' directive.")
        }

        return try {
            val lexer = object : smaliFlexLexer(StringReader(smaliSource), effectiveApi) {
                override fun getErrorHeader(invalidToken: com.android.tools.smali.smali.InvalidToken): String {
                    val header = super.getErrorHeader(invalidToken)
                    collectedErrors.add("Lexer error at $header: ${invalidToken.message ?: invalidToken.text}")
                    return header
                }
            }
            lexer.setSuppressErrors(false)
            val tokens = CommonTokenStream(lexer)

            val parser = object : smaliParser(tokens) {
                override fun emitErrorMessage(msg: String?) {
                    if (!msg.isNullOrBlank()) {
                        collectedErrors.add("Syntax error: $msg")
                    }
                }
            }
            parser.setApiLevel(effectiveApi)
            parser.setVerboseErrors(true)
            parser.setAllowOdex(false)

            val parseResult = parser.smali_file()
            if (lexer.numberOfSyntaxErrors > 0 || parser.numberOfSyntaxErrors > 0 || collectedErrors.isNotEmpty()) {
                if (collectedErrors.isEmpty()) {
                    collectedErrors.add("Smali parser reported ${parser.numberOfSyntaxErrors + lexer.numberOfSyntaxErrors} syntax error(s).")
                }
                return Result.failure(IllegalArgumentException(collectedErrors.distinct().joinToString("\n")))
            }

            val tree = parseResult.tree
                ?: return Result.failure(IllegalArgumentException("Smali parser returned an empty AST."))

            val dexBuilder = sharedDexBuilder ?: DexBuilder(Opcodes.forApi(effectiveApi))
            val treeStream = CommonTreeNodeStream(tree).apply {
                tokenStream = tokens
            }
            val walker = object : smaliTreeWalker(treeStream) {
                override fun emitErrorMessage(msg: String?) {
                    if (!msg.isNullOrBlank()) {
                        collectedErrors.add("Assembler error: $msg")
                    }
                }
            }
            walker.setApiLevel(effectiveApi)
            walker.setDexBuilder(dexBuilder)
            walker.setVerboseErrors(true)

            val classDef = walker.smali_file()
            if (walker.numberOfSyntaxErrors > 0 || collectedErrors.isNotEmpty() || classDef == null) {
                if (collectedErrors.isEmpty()) {
                    collectedErrors.add("Smali tree walker failed to assemble class definition.")
                }
                return Result.failure(IllegalArgumentException(collectedErrors.distinct().joinToString("\n")))
            }

            if (classDef.methods.none() && classDef.fields.none()) {
                collectedWarnings.add("Compiled class contains no methods or fields.")
            }

            Result.success(CompiledSmaliUnit(classDef = classDef, warnings = collectedWarnings))
        } catch (re: RecognitionException) {
            val line = re.line
            val col = re.charPositionInLine
            collectedErrors.add("Line $line:$col: ${re.message ?: "Unexpected token"}")
            Result.failure(IllegalArgumentException(collectedErrors.distinct().joinToString("\n"), re))
        } catch (t: Throwable) {
            val detail = t.message ?: t::class.java.simpleName
            if (collectedErrors.none { it.contains(detail) }) {
                collectedErrors.add("Smali assembly failed: $detail")
            }
            Result.failure(IllegalStateException(collectedErrors.distinct().joinToString("\n"), t))
        }
    }

    /**
     * Patches [originalDex] by replacing any class whose type matches a ClassDef in
     * [modifiedClasses], or appending new classes, and emits valid serialized DEX bytes.
     */
    fun patchDexFile(
        originalDex: DexBackedDexFile,
        modifiedClasses: Map<String, ClassDef>,
        apiLevel: Int = 26
    ): ByteArray {
        val opcodes = Opcodes.forApi(apiLevel.coerceIn(19, 35))
        val dexPool = DexPool(opcodes)
        val seenTypes = HashSet<String>()

        for (existingClass in originalDex.classes) {
            seenTypes.add(existingClass.type)
            val replacement = modifiedClasses[existingClass.type]
            dexPool.internClass(replacement ?: existingClass)
        }
        for ((typeDescriptor, newClass) in modifiedClasses) {
            if (!seenTypes.contains(typeDescriptor)) {
                dexPool.internClass(newClass)
            }
        }

        val store = MemoryDataStore()
        dexPool.writeTo(store)
        return store.data
    }

    /**
     * Compiles standalone Smali source list into a fresh DEX byte array.
     */
    fun compileStandaloneDex(smaliSources: List<String>, apiLevel: Int = 26): Result<ByteArray> {
        val effectiveApi = apiLevel.coerceIn(19, 35)
        val builder = DexBuilder(Opcodes.forApi(effectiveApi))
        for (src in smaliSources) {
            val res = compileToClassDef(src, effectiveApi, builder)
            if (res.isFailure) return Result.failure(res.exceptionOrNull()!!)
        }
        val store = MemoryDataStore()
        builder.writeTo(store)
        return Result.success(store.data)
    }
}
