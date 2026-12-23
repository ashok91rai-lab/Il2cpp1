package com.example.engine

/**
 * Memory-safe, bounds-checked ELF32 and ELF64 parser for static analysis of authorized binaries
 * (e.g., Android libil2cpp.so). Supports little-endian and big-endian ELF files.
 * Never disassembles code, patches bytes, or invents missing symbols/offsets.
 */
object ElfParser {

    private val ELF_MAGIC = byteArrayOf(0x7F, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte())
    private const val ELF_CLASS_32 = 1
    private const val ELF_CLASS_64 = 2
    private const val ELF_DATA_LSB = 1
    private const val ELF_DATA_MSB = 2

    private const val PT_LOAD = 1L
    private const val PT_DYNAMIC = 2L
    private const val PT_NOTE = 4L

    private const val SHT_SYMTAB = 2L
    private const val SHT_STRTAB = 3L
    private const val SHT_NOTE = 7L
    private const val SHT_DYNSYM = 11L

    private const val DT_NULL = 0L
    private const val DT_NEEDED = 1L
    private const val DT_STRTAB = 5L
    private const val DT_STRSZ = 10L
    private const val DT_SONAME = 14L

    private val IL2CPP_SYMBOL_MARKERS = listOf(
        "il2cpp_",
        "g_coderegistration",
        "g_metadataregistration",
        "jni_onload",
        "unity",
        "mono_"
    )

    fun isElfMagic(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        for (i in ELF_MAGIC.indices) {
            if (bytes[i] != ELF_MAGIC[i]) return false
        }
        return true
    }

    fun inspectQuickFormat(headerBytes: ByteArray): Pair<String, Boolean> {
        if (headerBytes.size < 16) return "Too small (${headerBytes.size} B)" to false
        if (!isElfMagic(headerBytes)) {
            if (headerBytes[0] == 'P'.code.toByte() && headerBytes[1] == 'K'.code.toByte()) {
                return "ZIP / APK archive (extract libil2cpp.so first)" to false
            }
            if (headerBytes[0] == 'M'.code.toByte() && headerBytes[1] == 'Z'.code.toByte()) {
                return "PE/COFF Windows binary (ELF required)" to false
            }
            return "Unknown / non-ELF binary" to false
        }
        val elfClass = headerBytes[4].toInt() and 0xFF
        val bits = when (elfClass) {
            ELF_CLASS_32 -> "32-bit"
            ELF_CLASS_64 -> "64-bit"
            else -> return "Invalid ELF class ($elfClass)" to false
        }
        val machine = if (headerBytes.size >= 20) {
            val little = (headerBytes[5].toInt() and 0xFF) == ELF_DATA_LSB
            val b0 = headerBytes[18].toInt() and 0xFF
            val b1 = headerBytes[19].toInt() and 0xFF
            val code = if (little) b0 or (b1 shl 8) else (b0 shl 8) or b1
            machineName(code)
        } else {
            "Unknown arch"
        }
        return "ELF $bits • $machine" to true
    }

    fun parse(
        bytes: ByteArray,
        fileName: String,
        maxSymbols: Int = 5000,
        isCancelled: () -> Boolean = { false },
        onProgress: (String, Float) -> Unit = { _, _ -> }
    ): ElfAnalysisResult {
        val reader = BinaryReader(bytes, littleEndian = true, isCancelled = isCancelled)
        val warnings = mutableListOf<CompatibilityIssue>()

        if (bytes.size < 52) {
            throw BinaryParseException(
                ParseErrorCode.TRUNCATED_FILE,
                "ELF file is truncated (${bytes.size} bytes).",
                "Minimum ELF32 header size is 52 bytes."
            )
        }
        if (!reader.startsWith(ELF_MAGIC)) {
            throw BinaryParseException(
                ParseErrorCode.INVALID_MAGIC,
                "Invalid ELF magic header. Expected 7F 45 4C 46 (\\x7FELF).",
                "Verify this is an extracted libil2cpp.so binary and not an APK or compressed file."
            )
        }

        val elfClass = reader.u8(4)
        val elfData = reader.u8(5)
        val osAbi = reader.u8(7)

        if (elfClass != ELF_CLASS_32 && elfClass != ELF_CLASS_64) {
            throw BinaryParseException(
                ParseErrorCode.UNSUPPORTED_FORMAT,
                "Unsupported ELF class identifier: $elfClass.",
                "Only ELF32 (1) and ELF64 (2) binaries are supported."
            )
        }
        if (elfData != ELF_DATA_LSB && elfData != ELF_DATA_MSB) {
            throw BinaryParseException(
                ParseErrorCode.UNSUPPORTED_ENDIANNESS,
                "Unsupported ELF endianness encoding: $elfData."
            )
        }

        reader.littleEndian = (elfData == ELF_DATA_LSB)
        val is64 = (elfClass == ELF_CLASS_64)
        if (is64 && bytes.size < 64) {
            throw BinaryParseException(
                ParseErrorCode.TRUNCATED_FILE,
                "ELF64 file is truncated (${bytes.size} bytes).",
                "Minimum ELF64 header size is 64 bytes."
            )
        }

        onProgress("Reading ELF header", 0.1f)
        reader.checkCancelled()

        val eType = reader.u16(16)
        val eMachine = reader.u16(18)
        val eEntry: Long
        val ePhOff: Long
        val eShOff: Long
        val eFlags: Long
        val ePhEntSize: Int
        val ePhNum: Int
        val eShEntSize: Int
        val eShNum: Int
        val eShStrNdx: Int

        if (is64) {
            eEntry = reader.u64(24)
            ePhOff = reader.u64(32)
            eShOff = reader.u64(40)
            eFlags = reader.u32(48)
            ePhEntSize = reader.u16(54)
            ePhNum = reader.u16(56)
            eShEntSize = reader.u16(58)
            eShNum = reader.u16(60)
            eShStrNdx = reader.u16(62)
        } else {
            eEntry = reader.u32(24)
            ePhOff = reader.u32(28)
            eShOff = reader.u32(32)
            eFlags = reader.u32(36)
            ePhEntSize = reader.u16(42)
            ePhNum = reader.u16(44)
            eShEntSize = reader.u16(46)
            eShNum = reader.u16(48)
            eShStrNdx = reader.u16(50)
        }

        // Parse Program Headers (Segments)
        onProgress("Parsing program segments", 0.25f)
        val segments = mutableListOf<ElfSegment>()
        val minPhEntSize = if (is64) 56 else 32
        if (ePhOff > 0L && ePhNum > 0) {
            if (ePhEntSize < minPhEntSize) {
                warnings.add(
                    CompatibilityIssue(
                        CompatibilityLevel.WARNING,
                        "Unusual program header entry size ($ePhEntSize B)",
                        "Expected at least $minPhEntSize bytes; segment table skipped."
                    )
                )
            } else {
                val cappedPhNum = minOf(ePhNum, 256)
                for (i in 0 until cappedPhNum) {
                    reader.checkCancelled()
                    val off = ePhOff + i.toLong() * ePhEntSize.toLong()
                    if (!reader.hasRange(off, minPhEntSize.toLong())) {
                        warnings.add(
                            CompatibilityIssue(
                                CompatibilityLevel.WARNING,
                                "Truncated program header table",
                                "Stopped at segment $i of $ePhNum (out of bounds)."
                            )
                        )
                        break
                    }
                    val o = off.toInt()
                    val seg = if (is64) {
                        val pType = reader.u32(o)
                        val pFlags = reader.u32(o + 4)
                        val pOffset = reader.u64(o + 8)
                        val pVaddr = reader.u64(o + 16)
                        val pPaddr = reader.u64(o + 24)
                        val pFilesz = reader.u64(o + 32)
                        val pMemsz = reader.u64(o + 40)
                        val pAlign = reader.u64(o + 48)
                        ElfSegment(i, segmentTypeName(pType), pType, pOffset, pVaddr, pPaddr, pFilesz, pMemsz, segmentFlags(pFlags), pAlign)
                    } else {
                        val pType = reader.u32(o)
                        val pOffset = reader.u32(o + 4)
                        val pVaddr = reader.u32(o + 8)
                        val pPaddr = reader.u32(o + 12)
                        val pFilesz = reader.u32(o + 16)
                        val pMemsz = reader.u32(o + 20)
                        val pFlags = reader.u32(o + 24)
                        val pAlign = reader.u32(o + 28)
                        ElfSegment(i, segmentTypeName(pType), pType, pOffset, pVaddr, pPaddr, pFilesz, pMemsz, segmentFlags(pFlags), pAlign)
                    }
                    segments.add(seg)
                }
            }
        }

        val minLoadVa = segments
            .filter { it.rawType == PT_LOAD }
            .minOfOrNull { it.virtualAddress } ?: 0L

        // Parse Section Headers
        onProgress("Parsing section headers", 0.45f)
        val rawSections = mutableListOf<RawSection>()
        val minShEntSize = if (is64) 64 else 40
        if (eShOff > 0L && eShNum > 0) {
            if (eShEntSize < minShEntSize) {
                warnings.add(
                    CompatibilityIssue(
                        CompatibilityLevel.WARNING,
                        "Unusual section header entry size ($eShEntSize B)",
                        "Expected at least $minShEntSize bytes; section table skipped."
                    )
                )
            } else {
                val cappedShNum = minOf(eShNum, 512)
                for (i in 0 until cappedShNum) {
                    reader.checkCancelled()
                    val off = eShOff + i.toLong() * eShEntSize.toLong()
                    if (!reader.hasRange(off, minShEntSize.toLong())) {
                        warnings.add(
                            CompatibilityIssue(
                                CompatibilityLevel.WARNING,
                                "Truncated section header table",
                                "Stopped at section $i of $eShNum (out of bounds)."
                            )
                        )
                        break
                    }
                    val o = off.toInt()
                    val rs = if (is64) {
                        RawSection(
                            index = i,
                            nameOffset = reader.u32(o).toInt(),
                            type = reader.u32(o + 4),
                            flags = reader.u64(o + 8),
                            addr = reader.u64(o + 16),
                            offset = reader.u64(o + 24),
                            size = reader.u64(o + 32),
                            link = reader.u32(o + 40).toInt(),
                            info = reader.u32(o + 44).toInt(),
                            align = reader.u64(o + 48),
                            entSize = reader.u64(o + 56)
                        )
                    } else {
                        RawSection(
                            index = i,
                            nameOffset = reader.u32(o).toInt(),
                            type = reader.u32(o + 4),
                            flags = reader.u32(o + 8),
                            addr = reader.u32(o + 12),
                            offset = reader.u32(o + 16),
                            size = reader.u32(o + 20),
                            link = reader.u32(o + 24).toInt(),
                            info = reader.u32(o + 28).toInt(),
                            align = reader.u32(o + 32),
                            entSize = reader.u32(o + 36)
                        )
                    }
                    rawSections.add(rs)
                }
            }
        } else {
            warnings.add(
                CompatibilityIssue(
                    CompatibilityLevel.WARNING,
                    "Section headers missing or stripped",
                    "ELF section table is absent; analysis relies on program segments."
                )
            )
        }

        // Resolve section names via shstrtab
        val shstrtab = rawSections.getOrNull(eShStrNdx)
        val sections = rawSections.map { rs ->
            val name = if (shstrtab != null && shstrtab.type == SHT_STRTAB &&
                reader.hasRange(shstrtab.offset, shstrtab.size)
            ) {
                reader.readCStringBounded(shstrtab.offset.toInt(), shstrtab.size.toInt(), rs.nameOffset)
            } else {
                ""
            }
            ElfSection(
                index = rs.index,
                name = name.ifEmpty { if (rs.index == 0) "<NULL>" else "<sec_${rs.index}>" },
                typeName = sectionTypeName(rs.type),
                flags = sectionFlags(rs.flags),
                virtualAddress = rs.addr,
                fileOffset = rs.offset,
                size = rs.size,
                link = rs.link,
                info = rs.info,
                align = rs.align,
                entrySize = rs.entSize
            )
        }

        // Parse Build-ID note (GNU note type 3)
        val buildIdHex = parseBuildId(reader, sections, segments)

        // Parse Symbol Tables (.symtab and .dynsym)
        onProgress("Extracting symbol tables", 0.7f)
        val allSymbols = mutableListOf<ElfSymbol>()
        var totalSymbolCount = 0
        var symbolsTruncated = false
        var hasSymtab = false
        var hasDynsym = false

        for (sec in sections) {
            val rawSec = rawSections.getOrNull(sec.index) ?: continue
            if (rawSec.type != SHT_SYMTAB && rawSec.type != SHT_DYNSYM) continue
            if (rawSec.type == SHT_SYMTAB) hasSymtab = true
            if (rawSec.type == SHT_DYNSYM) hasDynsym = true

            val strSec = rawSections.getOrNull(rawSec.link) ?: continue
            if (strSec.type != SHT_STRTAB || !reader.hasRange(strSec.offset, strSec.size)) continue
            val symEntSize = if (is64) 24L else 16L
            val actualEntSize = if (rawSec.entSize >= symEntSize) rawSec.entSize else symEntSize
            if (!reader.hasRange(rawSec.offset, rawSec.size)) continue

            val count = (rawSec.size / actualEntSize).toInt()
            val tableName = if (rawSec.type == SHT_SYMTAB) ".symtab" else ".dynsym"
            for (i in 0 until count) {
                reader.checkCancelled()
                val symOff = rawSec.offset + i.toLong() * actualEntSize
                if (!reader.hasRange(symOff, symEntSize)) break
                val o = symOff.toInt()
                val nameOff: Int
                val stInfo: Int
                val stShndx: Int
                val stValue: Long
                val stSize: Long
                if (is64) {
                    nameOff = reader.u32(o).toInt()
                    stInfo = reader.u8(o + 4)
                    stShndx = reader.u16(o + 6)
                    stValue = reader.u64(o + 8)
                    stSize = reader.u64(o + 16)
                } else {
                    nameOff = reader.u32(o).toInt()
                    stValue = reader.u32(o + 4)
                    stSize = reader.u32(o + 8)
                    stInfo = reader.u8(o + 12)
                    stShndx = reader.u16(o + 14)
                }
                val symName = reader.readCStringBounded(strSec.offset.toInt(), strSec.size.toInt(), nameOff)
                if (symName.isEmpty()) continue
                totalSymbolCount++
                val isRelevant = isIl2CppRelevant(symName)
                if (allSymbols.size < maxSymbols || isRelevant) {
                    val va = if (stValue != 0L) stValue else null
                    val rva = if (va != null && segments.any { it.rawType == PT_LOAD && va >= it.virtualAddress && va < it.virtualAddress + it.memSize }) {
                        va - minLoadVa
                    } else null
                    val fOff = if (va != null) vaToFileOffset(va, segments) else null
                    allSymbols.add(
                        ElfSymbol(
                            index = i,
                            name = symName,
                            tableSource = tableName,
                            binding = symbolBinding(stInfo ushr 4),
                            typeName = symbolType(stInfo and 0x0F),
                            sectionIndex = stShndx,
                            virtualAddress = va,
                            rva = rva,
                            fileOffset = fOff,
                            size = stSize,
                            isIl2CppRelevant = isRelevant
                        )
                    )
                } else {
                    symbolsTruncated = true
                }
            }
        }

        // Parse DT_SONAME / DT_NEEDED from PT_DYNAMIC
        onProgress("Inspecting dynamic entries", 0.9f)
        val (soName, neededLibs) = parseDynamicInfo(reader, is64, segments, sections)

        val entropy = reader.estimateEntropy(0, minOf(bytes.size, 65536))
        if (entropy > 7.6) {
            warnings.add(
                CompatibilityIssue(
                    CompatibilityLevel.WARNING,
                    "High binary entropy (${"%.2f".format(entropy)} bits/byte)",
                    "Binary may be compressed, packed, or encrypted. Static metadata mapping may fail."
                )
            )
        }
        if (!hasSymtab) {
            warnings.add(
                CompatibilityIssue(
                    CompatibilityLevel.WARNING,
                    "Full symbol table (.symtab) is stripped",
                    "This is normal for release Unity builds. Internal method RVAs cannot be verified from ELF symbols alone without CodeRegistration parsing."
                )
            )
        }

        val il2CppExports = allSymbols.filter { it.isIl2CppRelevant }.distinctBy { "${it.tableSource}:${it.name}:${it.virtualAddress}" }

        val header = ElfHeaderInfo(
            elfClass = if (is64) 64 else 32,
            isLittleEndian = reader.littleEndian,
            abiName = osAbiName(osAbi),
            typeName = elfTypeName(eType),
            machineName = machineName(eMachine),
            machineCode = eMachine,
            entryPointVa = eEntry,
            programHeaderOffset = ePhOff,
            sectionHeaderOffset = eShOff,
            programHeaderCount = segments.size,
            sectionHeaderCount = sections.size,
            flags = eFlags,
            soName = soName,
            buildIdHex = buildIdHex,
            neededLibraries = neededLibs,
            isStripped = !hasSymtab,
            hasDynamicSymbols = hasDynsym,
            fileSizeBytes = bytes.size.toLong(),
            entropy = entropy
        )

        onProgress("ELF analysis complete", 1f)
        return ElfAnalysisResult(
            fileName = fileName,
            header = header,
            segments = segments,
            sections = sections,
            symbols = allSymbols.sortedWith(compareByDescending<ElfSymbol> { it.isIl2CppRelevant }.thenBy { it.name }),
            il2CppExportSymbols = il2CppExports,
            totalSymbolCount = totalSymbolCount,
            symbolsTruncated = symbolsTruncated,
            minLoadVa = minLoadVa,
            warnings = warnings
        )
    }

    private data class RawSection(
        val index: Int,
        val nameOffset: Int,
        val type: Long,
        val flags: Long,
        val addr: Long,
        val offset: Long,
        val size: Long,
        val link: Int,
        val info: Int,
        val align: Long,
        val entSize: Long
    )

    private fun vaToFileOffset(va: Long, segments: List<ElfSegment>): Long? {
        for (seg in segments) {
            if (seg.rawType == PT_LOAD && seg.fileSize > 0L) {
                if (va >= seg.virtualAddress && va < seg.virtualAddress + seg.fileSize) {
                    return seg.fileOffset + (va - seg.virtualAddress)
                }
            }
        }
        return null
    }

    private fun parseBuildId(
        reader: BinaryReader,
        sections: List<ElfSection>,
        segments: List<ElfSegment>
    ): String? {
        val candidates = mutableListOf<Pair<Long, Long>>()
        sections.filter { it.name == ".note.gnu.build-id" || it.typeName == "SHT_NOTE" }
            .forEach { candidates.add(it.fileOffset to it.size) }
        if (candidates.isEmpty()) {
            segments.filter { it.rawType == PT_NOTE }.forEach { candidates.add(it.fileOffset to it.fileSize) }
        }
        for ((offset, size) in candidates) {
            if (!reader.hasRange(offset, size) || size < 16L) continue
            var cursor = offset
            val end = offset + minOf(size, 4096L)
            while (cursor + 12L <= end) {
                val namesz = reader.u32(cursor.toInt())
                val descsz = reader.u32((cursor + 4L).toInt())
                val nType = reader.u32((cursor + 8L).toInt())
                val nameStart = cursor + 12L
                val namePad = (namesz + 3L) and 3L.inv()
                val descStart = nameStart + namePad
                val descPad = (descsz + 3L) and 3L.inv()
                if (descStart + descsz > end || namesz > 64L || descsz > 128L) break
                val name = reader.readCStringBounded(nameStart.toInt(), namesz.toInt(), 0, 64)
                if (name == "GNU" && nType == 3L && descsz > 0L) {
                    val idBytes = reader.readBytes(descStart.toInt(), descsz.toInt(), "build-id")
                    return idBytes.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
                }
                cursor = descStart + descPad
            }
        }
        return null
    }

    private fun parseDynamicInfo(
        reader: BinaryReader,
        is64: Boolean,
        segments: List<ElfSegment>,
        sections: List<ElfSection>
    ): Pair<String?, List<String>> {
        val dynSeg = segments.firstOrNull { it.rawType == PT_DYNAMIC } ?: return null to emptyList()
        if (!reader.hasRange(dynSeg.fileOffset, dynSeg.fileSize)) return null to emptyList()

        val entSize = if (is64) 16L else 8L
        val entries = mutableListOf<Pair<Long, Long>>()
        var strTabVa = 0L
        var strTabSize = 0L
        val maxEntries = minOf((dynSeg.fileSize / entSize).toInt(), 1024)
        for (i in 0 until maxEntries) {
            val o = (dynSeg.fileOffset + i.toLong() * entSize).toInt()
            val tag = if (is64) reader.u64(o) else reader.u32(o)
            val valPtr = if (is64) reader.u64(o + 8) else reader.u32(o + 4)
            if (tag == DT_NULL) break
            when (tag) {
                DT_STRTAB -> strTabVa = valPtr
                DT_STRSZ -> strTabSize = valPtr
                DT_NEEDED, DT_SONAME -> entries.add(tag to valPtr)
            }
        }

        val dynStrOffset = if (strTabVa != 0L) {
            vaToFileOffset(strTabVa, segments)
        } else {
            sections.firstOrNull { it.name == ".dynstr" }?.fileOffset
        } ?: return null to emptyList()

        val effectiveSize = if (strTabSize > 0L) strTabSize else {
            sections.firstOrNull { it.name == ".dynstr" }?.size ?: 0L
        }
        if (effectiveSize <= 0L || !reader.hasRange(dynStrOffset, effectiveSize)) {
            return null to emptyList()
        }

        var soName: String? = null
        val needed = mutableListOf<String>()
        for ((tag, strIdx) in entries) {
            if (strIdx < 0L || strIdx >= effectiveSize) continue
            val value = reader.readCStringBounded(dynStrOffset.toInt(), effectiveSize.toInt(), strIdx.toInt())
            if (value.isNotEmpty()) {
                if (tag == DT_SONAME) soName = value
                else if (tag == DT_NEEDED) needed.add(value)
            }
        }
        return soName to needed
    }

    private fun isIl2CppRelevant(name: String): Boolean {
        val lower = name.lowercase()
        return IL2CPP_SYMBOL_MARKERS.any { lower.contains(it) }
    }

    private fun osAbiName(code: Int): String = when (code) {
        0 -> "System V"
        3 -> "Linux"
        9 -> "FreeBSD"
        else -> "ABI #$code"
    }

    private fun elfTypeName(code: Int): String = when (code) {
        0 -> "ET_NONE (None)"
        1 -> "ET_REL (Relocatable)"
        2 -> "ET_EXEC (Executable)"
        3 -> "ET_DYN (Shared Object)"
        4 -> "ET_CORE (Core)"
        else -> "ET_0x${code.toString(16).uppercase()}"
    }

    private fun machineName(code: Int): String = when (code) {
        3 -> "x86 (EM_386)"
        8 -> "MIPS"
        40 -> "ARMv7 / ARM32 (EM_ARM)"
        62 -> "x86_64 (EM_X86_64)"
        183 -> "ARM64 / AArch64 (EM_AARCH64)"
        243 -> "RISC-V (EM_RISCV)"
        else -> "Machine #$code"
    }

    private fun segmentTypeName(type: Long): String = when (type) {
        0L -> "PT_NULL"
        1L -> "PT_LOAD"
        2L -> "PT_DYNAMIC"
        3L -> "PT_INTERP"
        4L -> "PT_NOTE"
        5L -> "PT_SHLIB"
        6L -> "PT_PHDR"
        7L -> "PT_TLS"
        0x6474E550L -> "PT_GNU_EH_FRAME"
        0x6474E551L -> "PT_GNU_STACK"
        0x6474E552L -> "PT_GNU_RELRO"
        else -> "0x${java.lang.Long.toHexString(type).uppercase()}"
    }

    private fun segmentFlags(flags: Long): String = buildString {
        append(if ((flags and 4L) != 0L) 'R' else '-')
        append(if ((flags and 2L) != 0L) 'W' else '-')
        append(if ((flags and 1L) != 0L) 'X' else '-')
    }

    private fun sectionTypeName(type: Long): String = when (type) {
        0L -> "SHT_NULL"
        1L -> "SHT_PROGBITS"
        2L -> "SHT_SYMTAB"
        3L -> "SHT_STRTAB"
        4L -> "SHT_RELA"
        5L -> "SHT_HASH"
        6L -> "SHT_DYNAMIC"
        7L -> "SHT_NOTE"
        8L -> "SHT_NOBITS"
        9L -> "SHT_REL"
        11L -> "SHT_DYNSYM"
        14L -> "SHT_INIT_ARRAY"
        15L -> "SHT_FINI_ARRAY"
        0x6FFFFFF6L -> "SHT_GNU_HASH"
        else -> "0x${java.lang.Long.toHexString(type).uppercase()}"
    }

    private fun sectionFlags(flags: Long): String = buildString {
        if ((flags and 0x2L) != 0L) append('A') // SHF_ALLOC
        if ((flags and 0x1L) != 0L) append('W') // SHF_WRITE
        if ((flags and 0x4L) != 0L) append('X') // SHF_EXECINSTR
        if ((flags and 0x20L) != 0L) append('S') // SHF_STRINGS
        if (isEmpty()) append('-')
    }

    private fun symbolBinding(bind: Int): String = when (bind) {
        0 -> "LOCAL"
        1 -> "GLOBAL"
        2 -> "WEAK"
        else -> "BIND_$bind"
    }

    private fun symbolType(type: Int): String = when (type) {
        0 -> "NOTYPE"
        1 -> "OBJECT"
        2 -> "FUNC"
        3 -> "SECTION"
        4 -> "FILE"
        else -> "TYPE_$type"
    }
}
