package com.example

import com.example.engine.AnalysisCancelledException
import com.example.engine.AnalysisEngine
import com.example.engine.AppSettings
import com.example.engine.BinaryParseException
import com.example.engine.ElfParser
import com.example.engine.ExportFormat
import com.example.engine.ExportFormatter
import com.example.engine.Il2CppMetadataParser
import com.example.engine.ImportedFileInfo
import com.example.engine.NativeEngineBridge
import com.example.engine.ParseErrorCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.zip.ZipInputStream

class Il2CppEngineTest {

    // --- Synthetic ELF64 builder ---
    private fun buildSyntheticElf64(
        machine: Int = 183, // EM_AARCH64
        includeIl2CppSymbol: Boolean = true,
        includePlayerMoveSymbol: Boolean = true
    ): ByteArray {
        val shstr = "\u0000.text\u0000.symtab\u0000.strtab\u0000.shstrtab\u0000".toByteArray(StandardCharsets.UTF_8)
        val symNames = buildList {
            add("")
            if (includeIl2CppSymbol) add("il2cpp_init")
            if (includePlayerMoveSymbol) add("PlayerController_Move")
        }
        val strTabStream = ByteArrayOutputStream()
        val symNameOffsets = symNames.map { name ->
            val off = strTabStream.size()
            strTabStream.write(name.toByteArray(StandardCharsets.UTF_8))
            strTabStream.write(0)
            off
        }
        val strTab = strTabStream.toByteArray()

        val textOffset = 0x100L
        val textSize = 0x40L
        val symTabOffset = 0x140L
        val symEntSize = 24L
        val symTabSize = symNames.size * symEntSize
        val strTabOffset = symTabOffset + symTabSize
        val shStrTabOffset = strTabOffset + strTab.size
        val shOffset = (shStrTabOffset + shstr.size + 7L) and 7L.inv()
        val totalSize = (shOffset + 5 * 64L).toInt()

        val buf = ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN)
        // ELF64 header
        buf.put(0x7F).put('E'.code.toByte()).put('L'.code.toByte()).put('F'.code.toByte())
        buf.put(2) // ELFCLASS64
        buf.put(1) // ELFDATA2LSB
        buf.put(1) // EV_CURRENT
        buf.put(3) // Linux ABI
        buf.position(16)
        buf.putShort(3) // ET_DYN
        buf.putShort(machine.toShort())
        buf.putInt(1) // version
        buf.putLong(0x1000L + textOffset) // e_entry
        buf.putLong(64L) // e_phoff
        buf.putLong(shOffset) // e_shoff
        buf.putInt(0) // e_flags
        buf.putShort(64) // e_ehsize
        buf.putShort(56) // e_phentsize
        buf.putShort(1) // e_phnum
        buf.putShort(64) // e_shentsize
        buf.putShort(5) // e_shnum
        buf.putShort(4) // e_shstrndx

        // One PT_LOAD segment mapping [0x0..0x200) -> VA [0x1000..0x1200)
        buf.position(64)
        buf.putInt(1) // PT_LOAD
        buf.putInt(5) // PF_R | PF_X
        buf.putLong(0L) // p_offset
        buf.putLong(0x1000L) // p_vaddr
        buf.putLong(0x1000L) // p_paddr
        buf.putLong(0x200L) // p_filesz
        buf.putLong(0x200L) // p_memsz
        buf.putLong(0x1000L) // p_align

        // Symbols
        buf.position(symTabOffset.toInt())
        symNames.forEachIndexed { idx, name ->
            buf.putInt(symNameOffsets[idx])
            buf.put(if (idx == 0) 0 else ((1 shl 4) or 2).toByte()) // STB_GLOBAL | STT_FUNC
            buf.put(0) // st_other
            buf.putShort(if (idx == 0) 0 else 1) // .text
            val va = if (idx == 0) 0L else 0x1000L + textOffset + (idx - 1) * 0x10L
            buf.putLong(va)
            buf.putLong(if (idx == 0) 0L else 16L)
        }

        buf.position(strTabOffset.toInt())
        buf.put(strTab)
        buf.position(shStrTabOffset.toInt())
        buf.put(shstr)

        fun writeSectionHeader(
            index: Int,
            nameOff: Int,
            type: Int,
            flags: Long,
            addr: Long,
            offset: Long,
            size: Long,
            link: Int,
            info: Int,
            align: Long,
            entSize: Long
        ) {
            buf.position((shOffset + index * 64L).toInt())
            buf.putInt(nameOff)
            buf.putInt(type)
            buf.putLong(flags)
            buf.putLong(addr)
            buf.putLong(offset)
            buf.putLong(size)
            buf.putInt(link)
            buf.putInt(info)
            buf.putLong(align)
            buf.putLong(entSize)
        }

        writeSectionHeader(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0)
        writeSectionHeader(1, 1, 1, 6, 0x1000L + textOffset, textOffset, textSize, 0, 0, 16, 0)
        writeSectionHeader(2, 7, 2, 0, 0, symTabOffset, symTabSize, 3, 1, 8, symEntSize)
        writeSectionHeader(3, 15, 3, 0, 0, strTabOffset, strTab.size.toLong(), 0, 0, 1, 0)
        writeSectionHeader(4, 23, 3, 0, 0, shStrTabOffset, shstr.size.toLong(), 0, 0, 1, 0)
        return buf.array()
    }

    // --- Synthetic IL2CPP global-metadata.dat builder ---
    private fun buildSyntheticMetadata(version: Int = 29): ByteArray {
        val stringPoolOut = ByteArrayOutputStream()
        fun addStr(s: String): Int {
            val off = stringPoolOut.size()
            stringPoolOut.write(s.toByteArray(StandardCharsets.UTF_8))
            stringPoolOut.write(0)
            return off
        }
        val imgName = addStr("Assembly-CSharp.dll")
        val nsGame = addStr("Game.Core")
        val typePlayer = addStr("PlayerController")
        val fieldSpeed = addStr("moveSpeed")
        val methodMove = addStr("Move")
        val methodReset = addStr("ResetState")
        val paramDelta = addStr("deltaTime")
        val propSpeed = addStr("Speed")
        val stringPool = stringPoolOut.toByteArray()

        val literalText = "PlayerInitialized".toByteArray(StandardCharsets.UTF_8)
        val headerSize = 256
        val strLitOff = headerSize
        val strLitSize = 8
        val strLitDataOff = strLitOff + strLitSize
        val strLitDataSize = literalText.size
        val strOff = strLitDataOff + strLitDataSize
        val strSize = stringPool.size
        val propOff = strOff + strSize
        val propSize = 20
        val methodStride = if (version >= 31) 36 else 32
        val methodOff = propOff + propSize
        val methodSize = methodStride * 2
        val paramOff = methodOff + methodSize
        val paramSize = 12
        val fieldOff = paramOff + paramSize
        val fieldSize = 12
        val typeOff = fieldOff + fieldSize
        val typeSize = 88
        val imageOff = typeOff + typeSize
        val imageSize = 40
        val totalSize = imageOff + imageSize

        val buf = ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(0xFAB11BAF.toInt())
        buf.putInt(version)

        fun putTablePair(pairIndex: Int, offset: Int, size: Int) {
            buf.position(8 + pairIndex * 8)
            buf.putInt(offset)
            buf.putInt(size)
        }
        putTablePair(0, strLitOff, strLitSize) // stringLiteral
        putTablePair(1, strLitDataOff, strLitDataSize) // stringLiteralData
        putTablePair(2, strOff, strSize) // string
        putTablePair(4, propOff, propSize) // properties
        putTablePair(5, methodOff, methodSize) // methods
        putTablePair(10, paramOff, paramSize) // parameters
        putTablePair(11, fieldOff, fieldSize) // fields
        putTablePair(19, typeOff, typeSize) // typeDefinitions
        putTablePair(20, imageOff, imageSize) // images

        // String literal entry
        buf.position(strLitOff)
        buf.putInt(literalText.size)
        buf.putInt(0)
        buf.position(strLitDataOff)
        buf.put(literalText)
        buf.position(strOff)
        buf.put(stringPool)

        // Property
        buf.position(propOff)
        buf.putInt(propSpeed)
        buf.putInt(0)
        buf.putInt(-1)
        buf.putInt(0)
        buf.putInt(0x17000001)

        // Method 0: Move(deltaTime) -> matched in ELF
        buf.position(methodOff)
        buf.putInt(methodMove)
        buf.putInt(0) // declaringType
        buf.putInt(1) // returnType
        if (version >= 31) buf.putInt(0x08000001) // returnParameterToken
        buf.putInt(0) // parameterStart
        buf.putInt(-1) // genericContainerIndex
        if (version >= 31) buf.putInt(0) // padding/unused in synthetic
        buf.putInt(0x06000001) // token
        buf.putShort(0x0086) // flags
        buf.putShort(0) // iflags
        buf.putShort(0) // slot
        buf.putShort(1) // paramCount

        // Method 1: ResetState() -> NOT matched in ELF (must stay null!)
        buf.position(methodOff + methodStride)
        buf.putInt(methodReset)
        buf.putInt(0)
        buf.putInt(1)
        if (version >= 31) buf.putInt(0x08000002)
        buf.putInt(-1)
        buf.putInt(-1)
        if (version >= 31) buf.putInt(0)
        buf.putInt(0x06000002)
        buf.putShort(0x0086)
        buf.putShort(0)
        buf.putShort(1)
        buf.putShort(0)

        // Parameter 0
        buf.position(paramOff)
        buf.putInt(paramDelta)
        buf.putInt(0x08000003)
        buf.putInt(5)

        // Field 0
        buf.position(fieldOff)
        buf.putInt(fieldSpeed)
        buf.putInt(5)
        buf.putInt(0x04000001)

        // TypeDefinition 0 (88 bytes)
        buf.position(typeOff)
        buf.putInt(typePlayer) // +0 nameIndex
        buf.putInt(nsGame) // +4 namespaceIndex
        buf.putInt(10) // +8 byvalTypeIndex
        buf.putInt(-1) // +12 declaringTypeIndex
        buf.putInt(0) // +16 parentIndex
        buf.putInt(-1) // +20 elementTypeIndex
        buf.putInt(-1) // +24 genericContainerIndex
        buf.putInt(0x00100001) // +28 flags
        buf.putInt(0) // +32 fieldStart
        buf.putInt(0) // +36 methodStart
        buf.putInt(-1) // +40 eventStart
        buf.putInt(0) // +44 propertyStart
        buf.position(typeOff + 64)
        buf.putShort(2) // method_count
        buf.putShort(1) // property_count
        buf.putShort(1) // field_count
        buf.putShort(0) // event_count
        buf.position(typeOff + 80)
        buf.putInt(0) // bitfield (class)
        buf.putInt(0x02000001) // token

        // ImageDefinition 0 (40 bytes)
        buf.position(imageOff)
        buf.putInt(imgName)
        buf.putInt(0)
        buf.putInt(0)
        buf.putInt(1)
        buf.putInt(-1)
        buf.putInt(0)
        buf.putInt(-1)
        buf.putInt(0x20000001)
        buf.putInt(0)
        buf.putInt(0)

        return buf.array()
    }

    @Test
    fun elfParserReadsValidElf64AndSegmentsAndSymbols() {
        val elfBytes = buildSyntheticElf64()
        val result = ElfParser.parse(elfBytes, "libil2cpp.so")

        assertEquals(64, result.header.elfClass)
        assertTrue(result.header.isLittleEndian)
        assertEquals("ARM64 / AArch64 (EM_AARCH64)", result.header.machineName)
        assertFalse(result.header.isStripped)
        assertEquals(1, result.segments.size)
        assertEquals(5, result.sections.size)
        assertEquals(2, result.symbols.size)
        assertEquals(1, result.il2CppExportSymbols.size)
        assertEquals("il2cpp_init", result.il2CppExportSymbols.first().name)
        assertEquals(0x100L, result.vaToFileOffset(0x1100L))
        assertEquals(0x100L, result.fileOffsetToRva(0x100L))
    }

    @Test
    fun elfParserRejectsInvalidMagicAndTruncatedInput() {
        try {
            ElfParser.parse(ByteArray(12), "tiny.so")
            fail("Expected BinaryParseException for truncated file")
        } catch (e: BinaryParseException) {
            assertEquals(ParseErrorCode.TRUNCATED_FILE, e.code)
        }

        try {
            ElfParser.parse(ByteArray(64) { 0x42 }, "bad.so")
            fail("Expected BinaryParseException for invalid magic")
        } catch (e: BinaryParseException) {
            assertEquals(ParseErrorCode.INVALID_MAGIC, e.code)
        }
    }

    @Test
    fun metadataParserDecodesV29AndV31AndSeparatesIdentifiers() {
        listOf(29, 31).forEach { version ->
            val bytes = buildSyntheticMetadata(version)
            val result = Il2CppMetadataParser.parse(bytes, "global-metadata.dat")
            assertEquals(version, result.header.version)
            assertTrue(result.parsingCompletedFully)
            assertEquals(1, result.images.size)
            assertEquals("Assembly-CSharp.dll", result.images[0].name)
            assertEquals(1, result.types.size)
            assertEquals("Game.Core.PlayerController", result.types[0].fullName)
            assertEquals(0x02000001L, result.types[0].metadataToken)
            assertEquals(2, result.types[0].methods.size)
            assertEquals(1, result.types[0].fields.size)
            assertNull("Field offset must never be fabricated", result.types[0].fields[0].fieldOffset)
            assertEquals("PlayerInitialized", result.stringLiterals[0].value)
        }
    }

    @Test
    fun metadataParserHandlesUnsupportedAndOutOfBoundsGracefully() {
        // Unsupported version 42
        val badVer = ByteBuffer.allocate(256).order(ByteOrder.LITTLE_ENDIAN)
        badVer.putInt(0xFAB11BAF.toInt())
        badVer.putInt(42)
        val res = Il2CppMetadataParser.parse(badVer.array(), "future.dat")
        assertFalse(res.header.isVersionFullySupported)
        assertFalse(res.parsingCompletedFully)
        assertTrue(res.warnings.isNotEmpty())

        // Out-of-bounds table offset
        val oob = ByteBuffer.allocate(256).order(ByteOrder.LITTLE_ENDIAN)
        oob.putInt(0xFAB11BAF.toInt())
        oob.putInt(29)
        oob.putInt(0x70000000) // stringLiteralOffset
        oob.putInt(512)
        val oobRes = Il2CppMetadataParser.parse(oob.array(), "corrupt.dat")
        assertFalse(oobRes.parsingCompletedFully)
        assertTrue(oobRes.warnings.isNotEmpty())

        // Wrong endianness
        val be = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN)
        be.putInt(0xAF1BB1FA.toInt())
        be.putInt(29)
        try {
            Il2CppMetadataParser.parse(be.array(), "bigendian.dat")
            fail("Expected UNSUPPORTED_ENDIANNESS")
        } catch (e: BinaryParseException) {
            assertEquals(ParseErrorCode.UNSUPPORTED_ENDIANNESS, e.code)
        }
    }

    @Test
    fun combinedAnalysisMatchesOnlyVerifiedElfSymbolsAndGeneratesExports() {
        val elfBytes = buildSyntheticElf64()
        val metaBytes = buildSyntheticMetadata(29)
        val session = AnalysisEngine.runCombinedAnalysis(
            binaryBytes = elfBytes,
            binaryInfo = ImportedFileInfo("libil2cpp.so", elfBytes.size.toLong(), "abc", "ELF 64-bit", true, "OK"),
            metadataBytes = metaBytes,
            metadataInfo = ImportedFileInfo("global-metadata.dat", metaBytes.size.toLong(), "def", "IL2CPP v29", true, "OK"),
            settings = AppSettings()
        )

        assertEquals(1, session.verifiedMethodAddressCount)
        val methods = session.metadataAnalysis!!.types[0].methods
        val moveMethod = methods.first { it.name == "Move" }
        val resetMethod = methods.first { it.name == "ResetState" }

        assertNotNull(moveMethod.verifiedVa)
        assertNotNull(moveMethod.verifiedRva)
        assertNotNull(moveMethod.verifiedFileOffset)
        assertNull("Unmatched method must not have fabricated RVA", resetMethod.verifiedRva)
        assertNull("Unmatched method must not have fabricated VA", resetMethod.verifiedVa)
        assertNull("Unmatched method must not have fabricated file offset", resetMethod.verifiedFileOffset)

        assertTrue(session.exportArtifacts.containsKey(ExportFormat.DUMP_CS))
        assertTrue(session.exportArtifacts.containsKey(ExportFormat.SCRIPT_JSON))
        assertTrue(session.exportArtifacts.containsKey(ExportFormat.STRING_LITERAL_JSON))
        assertTrue(session.exportArtifacts.containsKey(ExportFormat.IL2CPP_H))
        assertFalse(ExportFormat.DUMMY_DLL.isSupported)

        val dumpCs = session.exportArtifacts[ExportFormat.DUMP_CS]!!.content
        assertTrue(dumpCs.contains("PlayerController"))
        assertTrue(dumpCs.contains("<unavailable>"))

        val zipBytes = ExportFormatter.buildZipBundle(session.exportArtifacts)
        val names = mutableListOf<String>()
        ZipInputStream(zipBytes.inputStream()).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                names.add(entry.name)
            }
        }
        assertEquals(4, names.size)
        assertTrue(names.contains("dump.cs"))
        assertTrue(names.contains("script.json"))
    }

    @Test
    fun cancellationStopsParsingSafely() {
        val bytes = buildSyntheticMetadata(29)
        try {
            Il2CppMetadataParser.parse(bytes, "meta.dat", isCancelled = { true })
            fail("Expected AnalysisCancelledException")
        } catch (_: AnalysisCancelledException) {
            // Expected
        }
    }

    @Test
    fun nativeBridgeReportsHonestFallbackWhenLibraryAbsent() {
        assertFalse(NativeEngineBridge.isAvailable)
        assertNotNull(NativeEngineBridge.unavailableReason)
    }

    @Test
    fun elf32Armv7AndAddressConverterWorkAndRejectUnmapped() {
        val buf = ByteBuffer.allocate(52 + 32).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(0x7F).put('E'.code.toByte()).put('L'.code.toByte()).put('F'.code.toByte())
        buf.put(1) // ELF32
        buf.put(1) // LE
        buf.put(1)
        buf.position(16)
        buf.putShort(3) // ET_DYN
        buf.putShort(40) // EM_ARM
        buf.putInt(1)
        buf.putInt(0x2000) // entry
        buf.putInt(52) // phoff
        buf.putInt(0) // shoff
        buf.putInt(0) // flags
        buf.putShort(52) // ehsize
        buf.putShort(32) // phentsize
        buf.putShort(1) // phnum
        buf.putShort(40)
        buf.putShort(0)
        buf.putShort(0)

        // PT_LOAD: file [0..84) -> VA [0x2000..0x2054)
        buf.position(52)
        buf.putInt(1) // PT_LOAD
        buf.putInt(0) // p_offset
        buf.putInt(0x2000) // p_vaddr
        buf.putInt(0x2000) // p_paddr
        buf.putInt(84) // p_filesz
        buf.putInt(84) // p_memsz
        buf.putInt(5) // PF_R | PF_X
        buf.putInt(0x1000)

        val res = ElfParser.parse(buf.array(), "libil2cpp_v7.so")
        assertEquals(32, res.header.elfClass)
        assertEquals("ARMv7 / ARM32 (EM_ARM)", res.header.machineName)
        assertEquals(0x2000L, res.minLoadVa)
        assertEquals(0x2010L, res.rvaToVa(0x10L))
        assertEquals(0x10L, res.rvaToFileOffset(0x10L))
        assertEquals(0x10L, res.vaToRva(0x2010L))
        assertNull("Unmapped RVA must return null", res.rvaToVa(0x99999L))
        assertNull("Unmapped VA must return null", res.vaToFileOffset(0x99999L))
    }

    @Test
    fun elfParserWarnsGracefullyOnTruncatedSegmentTable() {
        val buf = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(0x7F).put('E'.code.toByte()).put('L'.code.toByte()).put('F'.code.toByte())
        buf.put(2).put(1).put(1)
        buf.position(16)
        buf.putShort(3).putShort(183)
        buf.position(32)
        buf.putLong(64L) // phoff at EOF
        buf.position(54)
        buf.putShort(56).putShort(3) // 3 segments claimed
        val res = ElfParser.parse(buf.array(), "trunc_seg.so")
        assertTrue(res.segments.isEmpty())
        assertTrue(res.warnings.any { it.title.contains("Truncated program header") })
    }

    @Test
    fun staticAnalysisReportJsonContainsVerifiedFieldsOnly() {
        val elfBytes = buildSyntheticElf64()
        val metaBytes = buildSyntheticMetadata(29)
        val session = AnalysisEngine.runCombinedAnalysis(
            binaryBytes = elfBytes,
            binaryInfo = ImportedFileInfo("libil2cpp.so", elfBytes.size.toLong(), "abc", "ELF 64-bit", true, "OK"),
            metadataBytes = metaBytes,
            metadataInfo = ImportedFileInfo("global-metadata.dat", metaBytes.size.toLong(), "def", "IL2CPP v29", true, "OK"),
            settings = AppSettings()
        )
        val report = ExportFormatter.buildStaticAnalysisReportJson(session)
        assertTrue(report.contains("\"tool\": \"IL2CPP Toolkit\""))
        assertTrue(report.contains("\"classBits\": 64"))
        assertTrue(report.contains("\"version\": 29"))
        assertTrue(report.contains("\"verifiedMethodAddressCount\": 1"))
        assertTrue(report.contains("\"diagnostics\":"))
    }
}
