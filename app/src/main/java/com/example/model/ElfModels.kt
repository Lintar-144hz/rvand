package com.example.model

data class ElfAnalysisResult(
    val apkEntryPath: String,
    val fileSizeBytes: Long,
    val header: ElfHeaderInfo,
    val programHeaders: List<ElfProgramHeader>,
    val sections: List<ElfSectionHeader>,
    val neededLibraries: List<String>,
    val exportedSymbols: List<ElfSymbolInfo>,
    val importedSymbols: List<ElfSymbolInfo>,
    val relocations: List<ElfRelocationInfo>,
    val strings: List<ElfStringEntry>,
    val disassembly: List<Arm64Instruction>,
    val securityFindings: List<String>,
    val limitations: List<String>,
    val parseError: String? = null
)

data class ElfHeaderInfo(
    val isValidElf: Boolean,
    val elfClass: String,
    val endianness: String,
    val elfType: String,
    val machine: String,
    val machineCode: Int,
    val entryPoint: Long,
    val phOff: Long,
    val shOff: Long,
    val phNum: Int,
    val shNum: Int,
    val isArm64: Boolean,
    val isArm32: Boolean
)

data class ElfProgramHeader(
    val typeName: String,
    val flags: String,
    val offset: Long,
    val virtualAddress: Long,
    val fileSize: Long,
    val memSize: Long,
    val align: Long
)

data class ElfSectionHeader(
    val index: Int,
    val name: String,
    val typeName: String,
    val flags: String,
    val virtualAddress: Long,
    val offset: Long,
    val size: Long,
    val entSize: Long
)

data class ElfSymbolInfo(
    val name: String,
    val value: Long,
    val size: Long,
    val type: String,
    val binding: String,
    val visibility: String,
    val sectionIndex: Int,
    val isJniExport: Boolean = false
)

data class ElfRelocationInfo(
    val offset: Long,
    val typeName: String,
    val symbolName: String,
    val addend: Long
)

data class ElfStringEntry(
    val sectionName: String,
    val offset: Long,
    val value: String
)

data class Arm64Instruction(
    val address: Long,
    val rawWordHex: String,
    val mnemonic: String,
    val operands: String,
    val annotation: String? = null
)
