package com.example.engine

/**
 * Strongly-typed models shared across the parsing engines, repository, and Compose UI.
 * Note: Metadata Token, Method Index, File Offset, RVA, Virtual Address, and Field Offset
 * are intentionally modeled as separate typed fields and never conflated or fabricated.
 */

enum class EngineBackend(val displayName: String, val isNativeRust: Boolean) {
    RUST_JNI("Rust Native Engine (JNI)", true),
    KOTLIN_SAFE("Kotlin Safe Engine", false)
}

enum class CompatibilityLevel {
    OK,
    WARNING,
    ERROR
}

data class CompatibilityIssue(
    val level: CompatibilityLevel,
    val title: String,
    val detail: String
)

data class ImportedFileInfo(
    val displayName: String,
    val sizeBytes: Long,
    val sha256: String,
    val detectedFormat: String,
    val isValid: Boolean,
    val validationNote: String
)

// --- ELF Binary Structures ---

data class ElfHeaderInfo(
    val elfClass: Int, // 32 or 64
    val isLittleEndian: Boolean,
    val abiName: String,
    val typeName: String,
    val machineName: String,
    val machineCode: Int,
    val entryPointVa: Long,
    val programHeaderOffset: Long,
    val sectionHeaderOffset: Long,
    val programHeaderCount: Int,
    val sectionHeaderCount: Int,
    val flags: Long,
    val soName: String?,
    val buildIdHex: String?,
    val neededLibraries: List<String>,
    val isStripped: Boolean,
    val hasDynamicSymbols: Boolean,
    val fileSizeBytes: Long,
    val entropy: Double
)

data class ElfSegment(
    val index: Int,
    val typeName: String,
    val rawType: Long,
    val fileOffset: Long,
    val virtualAddress: Long,
    val physicalAddress: Long,
    val fileSize: Long,
    val memSize: Long,
    val flags: String,
    val align: Long
)

data class ElfSection(
    val index: Int,
    val name: String,
    val typeName: String,
    val flags: String,
    val virtualAddress: Long,
    val fileOffset: Long,
    val size: Long,
    val link: Int,
    val info: Int,
    val align: Long,
    val entrySize: Long
)

data class ElfSymbol(
    val index: Int,
    val name: String,
    val tableSource: String, // ".symtab" or ".dynsym"
    val binding: String,
    val typeName: String,
    val sectionIndex: Int,
    val virtualAddress: Long?,
    val rva: Long?,
    val fileOffset: Long?,
    val size: Long,
    val isIl2CppRelevant: Boolean
)

data class ElfAnalysisResult(
    val fileName: String,
    val header: ElfHeaderInfo,
    val segments: List<ElfSegment>,
    val sections: List<ElfSection>,
    val symbols: List<ElfSymbol>,
    val il2CppExportSymbols: List<ElfSymbol>,
    val totalSymbolCount: Int,
    val symbolsTruncated: Boolean,
    val minLoadVa: Long,
    val warnings: List<CompatibilityIssue>
) {
    /**
     * Converts a verified virtual address to a file offset using PT_LOAD segments only.
     * Returns null when the VA does not map cleanly into file-backed segment bytes.
     */
    fun vaToFileOffset(va: Long): Long? {
        for (seg in segments) {
            if (seg.rawType == 1L && seg.fileSize > 0L) {
                if (va >= seg.virtualAddress && va < seg.virtualAddress + seg.fileSize) {
                    return seg.fileOffset + (va - seg.virtualAddress)
                }
            }
        }
        return null
    }

    /**
     * Converts a verified file offset to a Relative Virtual Address (relative to min PT_LOAD VA).
     */
    fun fileOffsetToRva(fileOffset: Long): Long? {
        for (seg in segments) {
            if (seg.rawType == 1L && seg.fileSize > 0L) {
                if (fileOffset >= seg.fileOffset && fileOffset < seg.fileOffset + seg.fileSize) {
                    val va = seg.virtualAddress + (fileOffset - seg.fileOffset)
                    return va - minLoadVa
                }
            }
        }
        return null
    }

    /**
     * Converts a verified Relative Virtual Address (relative to min PT_LOAD VA) to VA and file offset.
     */
    fun rvaToVa(rva: Long): Long? {
        val candidateVa = minLoadVa + rva
        for (seg in segments) {
            if (seg.rawType == 1L && seg.memSize > 0L) {
                if (candidateVa >= seg.virtualAddress && candidateVa < seg.virtualAddress + seg.memSize) {
                    return candidateVa
                }
            }
        }
        return null
    }

    fun rvaToFileOffset(rva: Long): Long? {
        val va = rvaToVa(rva) ?: return null
        return vaToFileOffset(va)
    }

    fun vaToRva(va: Long): Long? {
        for (seg in segments) {
            if (seg.rawType == 1L && seg.memSize > 0L) {
                if (va >= seg.virtualAddress && va < seg.virtualAddress + seg.memSize) {
                    return va - minLoadVa
                }
            }
        }
        return null
    }
}

// --- IL2CPP Metadata Structures ---

data class MetadataTableRange(
    val name: String,
    val offset: Long,
    val sizeBytes: Long,
    val isInBounds: Boolean
)

data class Il2CppImageInfo(
    val index: Int,
    val name: String,
    val assemblyIndex: Int,
    val typeStart: Int,
    val typeCount: Int,
    val exportedTypeStart: Int,
    val exportedTypeCount: Int,
    val metadataToken: Long
)

data class Il2CppFieldInfo(
    val fieldIndex: Int,
    val name: String,
    val typeIndex: Int,
    val metadataToken: Long,
    /**
     * Field byte offset inside an instance struct.
     * Always null unless verifiably extracted from runtime/type-offset registration tables.
     */
    val fieldOffset: Long?
)

data class Il2CppParameterInfo(
    val parameterIndex: Int,
    val name: String,
    val typeIndex: Int,
    val metadataToken: Long
)

data class Il2CppMethodInfo(
    val methodIndex: Int,
    val declaringTypeIndex: Int,
    val name: String,
    val returnTypeIndex: Int,
    val parameterStart: Int,
    val parameterCount: Int,
    val parameters: List<Il2CppParameterInfo>,
    val flags: Int,
    val implFlags: Int,
    val vtableSlot: Int,
    val metadataToken: Long,
    /** Verified relative virtual address from ELF symbol match, if available. Never fabricated. */
    val verifiedRva: Long?,
    /** Verified virtual address from ELF symbol match, if available. Never fabricated. */
    val verifiedVa: Long?,
    /** Verified file offset from PT_LOAD mapping, if available. Never fabricated. */
    val verifiedFileOffset: Long?,
    val addressSourceNote: String
)

data class Il2CppPropertyInfo(
    val propertyIndex: Int,
    val name: String,
    val getterIndex: Int,
    val setterIndex: Int,
    val attrs: Int,
    val metadataToken: Long
)

data class Il2CppEventInfo(
    val eventIndex: Int,
    val name: String,
    val typeIndex: Int,
    val addIndex: Int,
    val removeIndex: Int,
    val raiseIndex: Int,
    val metadataToken: Long
)

enum class TypeKind(val keyword: String) {
    CLASS("class"),
    STRUCT("struct"),
    INTERFACE("interface"),
    ENUM("enum"),
    DELEGATE("delegate")
}

data class Il2CppTypeInfo(
    val typeIndex: Int,
    val imageName: String,
    val namespace: String,
    val name: String,
    val fullName: String,
    val kind: TypeKind,
    val flags: Int,
    val byvalTypeIndex: Int,
    val parentTypeIndex: Int,
    val declaringTypeIndex: Int,
    val fieldStart: Int,
    val fieldCount: Int,
    val methodStart: Int,
    val methodCount: Int,
    val propertyStart: Int,
    val propertyCount: Int,
    val eventStart: Int,
    val eventCount: Int,
    val metadataToken: Long,
    val fields: List<Il2CppFieldInfo>,
    val methods: List<Il2CppMethodInfo>,
    val properties: List<Il2CppPropertyInfo>,
    val events: List<Il2CppEventInfo> = emptyList()
)

data class Il2CppStringLiteralInfo(
    val index: Int,
    val value: String,
    val dataOffset: Long,
    val lengthBytes: Int
)

data class Il2CppMetadataHeaderInfo(
    val sanityHex: String,
    val version: Int,
    val headerSizeBytes: Int,
    val isVersionFullySupported: Boolean,
    val unityVersionHint: String,
    val structLayoutNote: String,
    val fileSizeBytes: Long,
    val entropy: Double,
    val tableRanges: List<MetadataTableRange>
)

data class MetadataAnalysisResult(
    val fileName: String,
    val header: Il2CppMetadataHeaderInfo,
    val images: List<Il2CppImageInfo>,
    val types: List<Il2CppTypeInfo>,
    val totalMethodCount: Int,
    val totalFieldCount: Int,
    val totalPropertyCount: Int,
    val totalEventCount: Int = 0,
    val totalAssemblyCount: Int = 0,
    val totalFieldDefaultValueCount: Int = 0,
    val totalGenericContainerCount: Int = 0,
    val stringLiterals: List<Il2CppStringLiteralInfo>,
    val totalStringLiteralCount: Int,
    val warnings: List<CompatibilityIssue>,
    val parsingCompletedFully: Boolean
)

// --- Export Formats ---

enum class ExportFormat(
    val fileName: String,
    val mimeType: String,
    val description: String,
    val isSupported: Boolean
) {
    DUMP_CS(
        "dump.cs",
        "text/plain",
        "C#-style classes, fields, properties, method signatures, tokens, and verified offsets",
        true
    ),
    SCRIPT_JSON(
        "script.json",
        "application/json",
        "Structured JSON with ScriptMethod, ScriptMetadata, and ScriptString records",
        true
    ),
    STRING_LITERAL_JSON(
        "stringliteral.json",
        "application/json",
        "Extracted UTF-8 string literals with table index and file offset",
        true
    ),
    IL2CPP_H(
        "il2cpp.h",
        "text/plain",
        "Sanitized C header declarations representing parsed metadata structures",
        true
    ),
    DUMMY_DLL(
        "DummyDLL",
        "application/octet-stream",
        "Requires ECMA-335 .NET PE assembly emitter (e.g., Mono.Cecil); not emitted by this engine",
        false
    )
}

data class ExportArtifact(
    val format: ExportFormat,
    val content: String,
    val byteSize: Int,
    val lineCount: Int
)

data class CombinedAnalysisSession(
    val timestampMillis: Long,
    val backend: EngineBackend,
    val binaryInfo: ImportedFileInfo?,
    val metadataInfo: ImportedFileInfo?,
    val elfAnalysis: ElfAnalysisResult?,
    val metadataAnalysis: MetadataAnalysisResult?,
    val verifiedMethodAddressCount: Int,
    val compatibilityIssues: List<CompatibilityIssue>,
    val exportArtifacts: Map<ExportFormat, ExportArtifact>,
    val durationMillis: Long
)

data class AnalysisProgress(
    val stage: String,
    val detail: String,
    val fraction: Float
)

data class AppSettings(
    val maxSymbolsToIndex: Int = 5000,
    val maxStringLiteralsToExport: Int = 25000,
    val maxPreviewLines: Int = 400,
    val includeCompatibilityWarnings: Boolean = true,
    val includeUnresolvedAddressesInDump: Boolean = true
)

fun Long.toHex(padDigits: Int = 0): String {
    val unsigned = if (this >= 0L) this.toString(16).uppercase() else java.lang.Long.toUnsignedString(this, 16).uppercase()
    return "0x" + if (padDigits > 0) unsigned.padStart(padDigits, '0') else unsigned
}

fun formatFileSize(bytes: Long): String {
    if (bytes < 0L) return "Unknown"
    return when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "%.1f KB".format(bytes / 1024.0)
        bytes < 1024L * 1024L * 1024L -> "%.2f MB".format(bytes / (1024.0 * 1024.0))
        else -> "%.2f GB".format(bytes / (1024.0 * 1024.0 * 1024.0))
    }
}
