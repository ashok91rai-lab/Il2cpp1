package com.example.engine

/**
 * Orchestrates static ELF parsing, IL2CPP metadata parsing, verified symbol-to-method
 * cross-referencing, compatibility checks, and export generation.
 */
object AnalysisEngine {

    fun runCombinedAnalysis(
        binaryBytes: ByteArray?,
        binaryInfo: ImportedFileInfo?,
        metadataBytes: ByteArray?,
        metadataInfo: ImportedFileInfo?,
        settings: AppSettings,
        isCancelled: () -> Boolean = { false },
        onProgress: (AnalysisProgress) -> Unit = {}
    ): CombinedAnalysisSession {
        val startedAt = System.currentTimeMillis()
        val backend = NativeEngineBridge.activeBackend()
        val compatibilityIssues = mutableListOf<CompatibilityIssue>()

        var elfResult: ElfAnalysisResult? = null
        var metadataResult: MetadataAnalysisResult? = null

        if (binaryBytes != null && binaryInfo != null) {
            onProgress(AnalysisProgress("Analyzing ELF binary", binaryInfo.displayName, 0.1f))
            elfResult = ElfParser.parse(
                bytes = binaryBytes,
                fileName = binaryInfo.displayName,
                maxSymbols = settings.maxSymbolsToIndex,
                isCancelled = isCancelled
            ) { msg, frac ->
                val scaled = if (metadataBytes != null) frac * 0.4f else frac * 0.9f
                onProgress(AnalysisProgress("Analyzing ELF binary", msg, scaled))
            }
            compatibilityIssues.addAll(elfResult.warnings)
        }

        if (metadataBytes != null && metadataInfo != null) {
            val baseFrac = if (elfResult != null) 0.42f else 0.05f
            val span = if (elfResult != null) 0.45f else 0.8f
            onProgress(AnalysisProgress("Parsing global-metadata.dat", metadataInfo.displayName, baseFrac))
            metadataResult = Il2CppMetadataParser.parse(
                bytes = metadataBytes,
                fileName = metadataInfo.displayName,
                maxStringLiterals = settings.maxStringLiteralsToExport,
                isCancelled = isCancelled
            ) { msg, frac ->
                onProgress(AnalysisProgress("Parsing metadata", msg, baseFrac + frac * span))
            }
            compatibilityIssues.addAll(metadataResult.warnings)
        }

        // Cross-reference ONLY verifiable ELF symbols with metadata methods. Never invent RVAs.
        var verifiedMethodMatches = 0
        if (elfResult != null && metadataResult != null) {
            onProgress(AnalysisProgress("Checking compatibility", "Cross-referencing ELF symbols with metadata", 0.9f))
            val enriched = crossReferenceSymbols(elfResult, metadataResult)
            metadataResult = enriched.first
            verifiedMethodMatches = enriched.second
            compatibilityIssues.addAll(checkPairCompatibility(elfResult, metadataResult, verifiedMethodMatches))
        } else if (metadataResult != null && elfResult == null) {
            compatibilityIssues.add(
                CompatibilityIssue(
                    CompatibilityLevel.WARNING,
                    "Metadata analyzed without libil2cpp.so",
                    "Import a matching ELF binary to inspect architecture, segments, and verify exported symbols."
                )
            )
        } else if (elfResult != null && metadataResult == null) {
            compatibilityIssues.add(
                CompatibilityIssue(
                    CompatibilityLevel.WARNING,
                    "Binary analyzed without global-metadata.dat",
                    "Import global-metadata.dat to inspect classes, methods, fields, and generate dump outputs."
                )
            )
        }

        if (!NativeEngineBridge.isAvailable) {
            compatibilityIssues.add(
                CompatibilityIssue(
                    CompatibilityLevel.OK,
                    "Running Kotlin Safe Engine",
                    NativeEngineBridge.unavailableReason ?: "Native Rust JNI library not loaded."
                )
            )
        }

        onProgress(AnalysisProgress("Generating export formats", "Building dump.cs, script.json, stringliteral.json, il2cpp.h", 0.95f))
        val exports = ExportFormatter.generateAll(metadataResult, elfResult, settings)
        val elapsed = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L)

        onProgress(AnalysisProgress("Complete", "Analysis finished in ${elapsed} ms", 1f))
        return CombinedAnalysisSession(
            timestampMillis = System.currentTimeMillis(),
            backend = backend,
            binaryInfo = binaryInfo,
            metadataInfo = metadataInfo,
            elfAnalysis = elfResult,
            metadataAnalysis = metadataResult,
            verifiedMethodAddressCount = verifiedMethodMatches,
            compatibilityIssues = compatibilityIssues,
            exportArtifacts = exports,
            durationMillis = elapsed
        )
    }

    /**
     * Strictly matches unstripped ELF symbol names containing exact type + method names
     * to attach verified VA / RVA / FileOffset values. If no exact match exists, all
     * address fields remain null.
     */
    private fun crossReferenceSymbols(
        elf: ElfAnalysisResult,
        metadata: MetadataAnalysisResult
    ): Pair<MetadataAnalysisResult, Int> {
        val symList = elf.symbols.filter { it.virtualAddress != null && it.name.length >= 6 }
        if (symList.isEmpty()) return metadata to 0

        val exactMap = HashMap<String, ElfSymbol>(symList.size)
        for (sym in symList) {
            exactMap[sym.name] = sym
        }

        var matched = 0
        val updatedTypes = metadata.types.map { type ->
            val sanitizedType = type.fullName.replace('.', '_').replace('<', '_').replace('>', '_')
            val updatedMethods = type.methods.map { method ->
                val directCandidates = listOf(
                    "${type.name}_${method.name}",
                    "${sanitizedType}_${method.name}",
                    "il2cpp_${method.name}"
                )
                val sym = directCandidates.firstNotNullOfOrNull { exactMap[it] }
                if (sym != null && sym.virtualAddress != null) {
                    matched++
                    method.copy(
                        verifiedRva = sym.rva,
                        verifiedVa = sym.virtualAddress,
                        verifiedFileOffset = sym.fileOffset,
                        addressSourceNote = "Verified from ${sym.tableSource} symbol '${sym.name}'"
                    )
                } else {
                    method
                }
            }
            type.copy(methods = updatedMethods)
        }
        return metadata.copy(types = updatedTypes) to matched
    }

    private fun checkPairCompatibility(
        elf: ElfAnalysisResult,
        metadata: MetadataAnalysisResult,
        verifiedMatches: Int
    ): List<CompatibilityIssue> {
        val issues = mutableListOf<CompatibilityIssue>()
        val isExpectedElfType = elf.header.typeName.startsWith("ET_DYN")
        if (!isExpectedElfType) {
            issues.add(
                CompatibilityIssue(
                    CompatibilityLevel.WARNING,
                    "Unexpected ELF type: ${elf.header.typeName}",
                    "Android libil2cpp.so binaries are typically ET_DYN shared objects."
                )
            )
        }
        val hasIl2CppExports = elf.il2CppExportSymbols.isNotEmpty()
        if (!hasIl2CppExports) {
            issues.add(
                CompatibilityIssue(
                    CompatibilityLevel.WARNING,
                    "No standard IL2CPP export symbols detected",
                    "This binary may not be a Unity IL2CPP library, or its dynamic symbol table was heavily stripped."
                )
            )
        } else {
            issues.add(
                CompatibilityIssue(
                    CompatibilityLevel.OK,
                    "${elf.il2CppExportSymbols.size} Unity/IL2CPP-related symbol(s) found",
                    "Verified directly in ELF symbol table(s)."
                )
            )
        }

        if (metadata.header.isVersionFullySupported && verifiedMatches == 0) {
            issues.add(
                CompatibilityIssue(
                    CompatibilityLevel.WARNING,
                    "0 method RVAs resolved from ELF symbols",
                    "Release builds strip per-method C++ symbols. Tokens and method indices are real; RVAs remain marked unavailable rather than fabricated."
                )
            )
        }
        return issues
    }
}
