package com.example.engine

/**
 * Memory-safe, bounds-checked Unity IL2CPP global-metadata.dat parser.
 * Parses header magic (0xFAB11BAF), validates every declared table range against file bounds,
 * and decodes images, types, methods, fields, parameters, properties, and string literals
 * for supported metadata versions (24, 27, 29, 31).
 */
object Il2CppMetadataParser {

    const val MAGIC_LE = 0xFAB11BAFL
    const val MAGIC_BE = 0xAF1BB1FAL

    val FULLY_SUPPORTED_VERSIONS = setOf(24, 27, 29, 31)

    private const val HEADER_SIZE_256 = 256
    private const val STRING_LITERAL_ENTRY_SIZE = 8
    private const val FIELD_DEF_SIZE = 12
    private const val PARAM_DEF_SIZE = 12
    private const val IMAGE_DEF_SIZE_40 = 40
    private const val IMAGE_DEF_SIZE_32 = 32
    private const val PROPERTY_DEF_SIZE_20 = 20
    private const val PROPERTY_DEF_SIZE_24 = 24
    private const val EVENT_DEF_SIZE_24 = 24
    private const val FIELD_DEFAULT_VALUE_SIZE = 12
    private const val GENERIC_CONTAINER_SIZE = 16
    private const val ASSEMBLY_DEF_SIZE_64 = 64
    private const val METHOD_DEF_SIZE_32 = 32
    private const val METHOD_DEF_SIZE_36 = 36
    private const val TYPE_DEF_SIZE_88 = 88
    private const val TYPE_DEF_SIZE_92 = 92
    private const val TYPE_DEF_SIZE_100 = 100

    private const val MAX_DISPLAY_TYPES = 20000
    private const val MAX_DISPLAY_LITERALS_DEFAULT = 25000

    fun inspectQuickFormat(headerBytes: ByteArray): Pair<String, Boolean> {
        if (headerBytes.size < 8) return "Too small (${headerBytes.size} B)" to false
        val magicLe = (headerBytes[0].toLong() and 0xFFL) or
            ((headerBytes[1].toLong() and 0xFFL) shl 8) or
            ((headerBytes[2].toLong() and 0xFFL) shl 16) or
            ((headerBytes[3].toLong() and 0xFFL) shl 24)
        val versionLe = (headerBytes[4].toInt() and 0xFF) or
            ((headerBytes[5].toInt() and 0xFF) shl 8) or
            ((headerBytes[6].toInt() and 0xFF) shl 16) or
            ((headerBytes[7].toInt() and 0xFF) shl 24)

        return when {
            magicLe == MAGIC_LE -> {
                val supportLabel = if (versionLe in FULLY_SUPPORTED_VERSIONS) "supported" else "limited"
                "IL2CPP Metadata v$versionLe ($supportLabel)" to (versionLe in 16..39)
            }
            magicLe == MAGIC_BE -> "IL2CPP Metadata (big-endian / unsupported)" to false
            else -> "Invalid magic (0x${magicLe.toString(16).uppercase()}) — encrypted or non-metadata" to false
        }
    }

    fun unityVersionHint(version: Int): String = when (version) {
        16 -> "Unity 5.3"
        19 -> "Unity 5.3.2–5.4"
        20 -> "Unity 5.4.x"
        21 -> "Unity 5.5"
        22 -> "Unity 5.6"
        23 -> "Unity 2017.x"
        24 -> "Unity 2018.x – 2020.1"
        27 -> "Unity 2020.2 – 2021.3 LTS"
        29 -> "Unity 2022.1 – 2022.3 LTS"
        31 -> "Unity 2022.3.x / Unity 6 early"
        35, 39 -> "Unity 6+"
        else -> "Unknown Unity release (v$version)"
    }

    fun parse(
        bytes: ByteArray,
        fileName: String,
        maxStringLiterals: Int = MAX_DISPLAY_LITERALS_DEFAULT,
        isCancelled: () -> Boolean = { false },
        onProgress: (String, Float) -> Unit = { _, _ -> }
    ): MetadataAnalysisResult {
        val reader = BinaryReader(bytes, littleEndian = true, isCancelled = isCancelled)
        val warnings = mutableListOf<CompatibilityIssue>()

        if (bytes.size < 8) {
            throw BinaryParseException(
                ParseErrorCode.TRUNCATED_FILE,
                "Metadata file is too small (${bytes.size} bytes).",
                "Minimum header prefix is 8 bytes (magic + version)."
            )
        }

        val magic = reader.u32(0)
        if (magic == MAGIC_BE) {
            throw BinaryParseException(
                ParseErrorCode.UNSUPPORTED_ENDIANNESS,
                "Big-endian IL2CPP metadata detected (0xAF1BB1FA).",
                "Only little-endian Unity global-metadata.dat (0xFAB11BAF) is supported."
            )
        }
        if (magic != MAGIC_LE) {
            val entropy = reader.estimateEntropy(0, minOf(bytes.size, 65536))
            val hint = if (entropy > 7.4) {
                "High entropy (${"%.2f".format(entropy)} bits/byte) suggests this file is encrypted, compressed, or protected."
            } else {
                "Verify this is an unencrypted Unity global-metadata.dat file."
            }
            throw BinaryParseException(
                ParseErrorCode.INVALID_MAGIC,
                "Invalid metadata magic: 0x${magic.toString(16).uppercase().padStart(8, '0')}. Expected 0xFAB11BAF.",
                hint
            )
        }

        val version = reader.i32(4)
        if (version < 16 || version > 64) {
            throw BinaryParseException(
                ParseErrorCode.UNSUPPORTED_VERSION,
                "Unsupported IL2CPP metadata version: $version.",
                "Expected a valid Unity metadata version (16–39)."
            )
        }

        val isFullySupported = version in FULLY_SUPPORTED_VERSIONS
        if (bytes.size < HEADER_SIZE_256) {
            throw BinaryParseException(
                ParseErrorCode.TRUNCATED_FILE,
                "Metadata header is truncated (${bytes.size} bytes).",
                "Expected at least $HEADER_SIZE_256 bytes for Il2CppGlobalMetadataHeader."
            )
        }

        onProgress("Validating metadata header (v$version)", 0.1f)
        reader.checkCancelled()

        val tablePairs = readHeaderTablePairs(reader, version)
        val tableRanges = tablePairs.map { (name, off, sz) ->
            val inBounds = off >= 0L && sz >= 0L && reader.hasRange(off, sz)
            MetadataTableRange(name = name, offset = off, sizeBytes = sz, isInBounds = inBounds)
        }

        val outOfBounds = tableRanges.filter { !it.isInBounds }
        if (outOfBounds.isNotEmpty()) {
            warnings.add(
                CompatibilityIssue(
                    CompatibilityLevel.ERROR,
                    "${outOfBounds.size} header table range(s) exceed file bounds",
                    "Out-of-bounds: ${outOfBounds.take(4).joinToString { it.name }}. File may be truncated or use a modified header layout."
                )
            )
        }

        val entropy = reader.estimateEntropy(0, minOf(bytes.size, 65536))
        if (entropy > 7.6) {
            warnings.add(
                CompatibilityIssue(
                    CompatibilityLevel.WARNING,
                    "High metadata entropy (${"%.2f".format(entropy)} bits/byte)",
                    "Header magic matched, but payload entropy is unusually high."
                )
            )
        }

        if (!isFullySupported) {
            warnings.add(
                CompatibilityIssue(
                    CompatibilityLevel.WARNING,
                    "Limited support for metadata v$version (${unityVersionHint(version)})",
                    "Header tables were validated, but full struct decoding is implemented for versions 24, 27, 29, and 31."
                )
            )
            val headerInfo = Il2CppMetadataHeaderInfo(
                sanityHex = magic.toHex(8),
                version = version,
                headerSizeBytes = HEADER_SIZE_256,
                isVersionFullySupported = false,
                unityVersionHint = unityVersionHint(version),
                structLayoutNote = "Header validated only (v$version struct layout differs from v24/v27/v29/v31).",
                fileSizeBytes = bytes.size.toLong(),
                entropy = entropy,
                tableRanges = tableRanges
            )
            return MetadataAnalysisResult(
                fileName = fileName,
                header = headerInfo,
                images = emptyList(),
                types = emptyList(),
                totalMethodCount = 0,
                totalFieldCount = 0,
                totalPropertyCount = 0,
                stringLiterals = emptyList(),
                totalStringLiteralCount = 0,
                warnings = warnings,
                parsingCompletedFully = false
            )
        }

        fun table(name: String): MetadataTableRange? = tableRanges.firstOrNull { it.name == name && it.isInBounds }

        val strLitTable = table("stringLiteral")
        val strLitDataTable = table("stringLiteralData")
        val stringTable = table("string")
        val imagesTable = table("images")
        val typesTable = table("typeDefinitions")
        val methodsTable = table("methods")
        val fieldsTable = table("fields")
        val paramsTable = table("parameters")
        val propsTable = table("properties")
        val eventsTable = table("events")
        val assembliesTable = table("assemblies")
        val fieldDefaultsTable = table("fieldDefaultValues")
        val genericContainersTable = table("genericContainers")

        if (stringTable == null || imagesTable == null || typesTable == null) {
            warnings.add(
                CompatibilityIssue(
                    CompatibilityLevel.ERROR,
                    "Core metadata tables invalid or out of bounds",
                    "Cannot complete type decoding because string, images, or typeDefinitions table failed validation."
                )
            )
            val headerInfo = Il2CppMetadataHeaderInfo(
                sanityHex = magic.toHex(8),
                version = version,
                headerSizeBytes = HEADER_SIZE_256,
                isVersionFullySupported = true,
                unityVersionHint = unityVersionHint(version),
                structLayoutNote = "Core tables failed bounds check.",
                fileSizeBytes = bytes.size.toLong(),
                entropy = entropy,
                tableRanges = tableRanges
            )
            return MetadataAnalysisResult(
                fileName = fileName,
                header = headerInfo,
                images = emptyList(),
                types = emptyList(),
                totalMethodCount = 0,
                totalFieldCount = 0,
                totalPropertyCount = 0,
                stringLiterals = emptyList(),
                totalStringLiteralCount = 0,
                warnings = warnings,
                parsingCompletedFully = false
            )
        }

        // Detect struct entry sizes safely based on version and divisibility
        val imageEntrySize = when {
            imagesTable.sizeBytes == 0L -> IMAGE_DEF_SIZE_40
            imagesTable.sizeBytes % IMAGE_DEF_SIZE_40 == 0L -> IMAGE_DEF_SIZE_40
            version <= 24 && imagesTable.sizeBytes % IMAGE_DEF_SIZE_32 == 0L -> IMAGE_DEF_SIZE_32
            else -> {
                warnings.add(
                    CompatibilityIssue(
                        CompatibilityLevel.WARNING,
                        "Non-standard image table alignment (${imagesTable.sizeBytes} B)",
                        "Expected a multiple of 40 bytes (or 32 on v24.0). Image entries may be incomplete."
                    )
                )
                IMAGE_DEF_SIZE_40
            }
        }

        val typeEntrySize = when {
            typesTable.sizeBytes == 0L -> TYPE_DEF_SIZE_88
            version >= 27 && typesTable.sizeBytes % TYPE_DEF_SIZE_88 == 0L -> TYPE_DEF_SIZE_88
            version == 24 && typesTable.sizeBytes % TYPE_DEF_SIZE_88 == 0L -> TYPE_DEF_SIZE_88
            version == 24 && typesTable.sizeBytes % TYPE_DEF_SIZE_92 == 0L -> TYPE_DEF_SIZE_92
            version == 24 && typesTable.sizeBytes % TYPE_DEF_SIZE_100 == 0L -> TYPE_DEF_SIZE_100
            typesTable.sizeBytes % TYPE_DEF_SIZE_88 == 0L -> TYPE_DEF_SIZE_88
            else -> {
                warnings.add(
                    CompatibilityIssue(
                        CompatibilityLevel.WARNING,
                        "Non-standard typeDefinitions alignment (${typesTable.sizeBytes} B)",
                        "Metadata v$version may use a custom or patched Il2CppTypeDefinition size."
                    )
                )
                TYPE_DEF_SIZE_88
            }
        }

        val methodEntrySize = when {
            methodsTable == null || methodsTable.sizeBytes == 0L ->
                if (version >= 31) METHOD_DEF_SIZE_36 else METHOD_DEF_SIZE_32
            version >= 31 && methodsTable.sizeBytes % METHOD_DEF_SIZE_36 == 0L -> METHOD_DEF_SIZE_36
            methodsTable.sizeBytes % METHOD_DEF_SIZE_32 == 0L -> METHOD_DEF_SIZE_32
            methodsTable.sizeBytes % METHOD_DEF_SIZE_36 == 0L -> METHOD_DEF_SIZE_36
            else -> {
                warnings.add(
                    CompatibilityIssue(
                        CompatibilityLevel.WARNING,
                        "Non-standard methods table alignment (${methodsTable.sizeBytes} B)",
                        "Method signatures could be partially skipped."
                    )
                )
                if (version >= 31) METHOD_DEF_SIZE_36 else METHOD_DEF_SIZE_32
            }
        }

        val propEntrySize = when {
            propsTable == null || propsTable.sizeBytes == 0L -> PROPERTY_DEF_SIZE_20
            propsTable.sizeBytes % PROPERTY_DEF_SIZE_20 == 0L -> PROPERTY_DEF_SIZE_20
            version <= 24 && propsTable.sizeBytes % PROPERTY_DEF_SIZE_24 == 0L -> PROPERTY_DEF_SIZE_24
            else -> PROPERTY_DEF_SIZE_20
        }

        val layoutNote = "v$version • Img=${imageEntrySize}B • Type=${typeEntrySize}B • Method=${methodEntrySize}B • Field=${FIELD_DEF_SIZE}B"

        // 1. Parse String Literals
        onProgress("Decoding string literals", 0.25f)
        val stringLiterals = mutableListOf<Il2CppStringLiteralInfo>()
        var totalStringLiterals = 0
        if (strLitTable != null && strLitDataTable != null && strLitTable.sizeBytes >= STRING_LITERAL_ENTRY_SIZE) {
            totalStringLiterals = (strLitTable.sizeBytes / STRING_LITERAL_ENTRY_SIZE).toInt()
            val cap = minOf(totalStringLiterals, maxStringLiterals)
            for (i in 0 until cap) {
                if (i % 500 == 0) reader.checkCancelled()
                val off = (strLitTable.offset + i.toLong() * STRING_LITERAL_ENTRY_SIZE).toInt()
                val len = reader.u32(off).toInt()
                val dataIdx = reader.i32(off + 4)
                if (len < 0 || dataIdx < 0 || dataIdx.toLong() + len.toLong() > strLitDataTable.sizeBytes) {
                    continue
                }
                val fileOff = strLitDataTable.offset + dataIdx.toLong()
                val safeLen = minOf(len, 4096)
                val value = if (reader.hasRange(fileOff, safeLen.toLong())) {
                    reader.readUtf8(fileOff.toInt(), safeLen, "stringLiteral[$i]")
                } else ""
                stringLiterals.add(
                    Il2CppStringLiteralInfo(
                        index = i,
                        value = value,
                        dataOffset = fileOff,
                        lengthBytes = len
                    )
                )
            }
            if (totalStringLiterals > maxStringLiterals) {
                warnings.add(
                    CompatibilityIssue(
                        CompatibilityLevel.WARNING,
                        "String literal export capped at $maxStringLiterals of $totalStringLiterals",
                        "Increase the limit in Settings to export additional string literals."
                    )
                )
            }
        }

        // Helper for metadata identifier strings
        val strOff = stringTable.offset.toInt()
        val strSz = stringTable.sizeBytes.toInt()
        fun readName(idx: Int): String = reader.readCStringBounded(strOff, strSz, idx)

        // 2. Parse Images (Assemblies)
        onProgress("Parsing assembly images", 0.4f)
        val images = mutableListOf<Il2CppImageInfo>()
        val imageCount = (imagesTable.sizeBytes / imageEntrySize).toInt()
        for (i in 0 until imageCount) {
            reader.checkCancelled()
            val o = (imagesTable.offset + i.toLong() * imageEntrySize).toInt()
            val nameIdx = reader.i32(o)
            val asmIdx = reader.i32(o + 4)
            val typeStart = reader.i32(o + 8)
            val typeCount = reader.u32(o + 12).toInt()
            val expStart = if (imageEntrySize >= 32) reader.i32(o + 16) else -1
            val expCount = if (imageEntrySize >= 32) reader.u32(o + 20).toInt() else 0
            val token = if (imageEntrySize >= 32) reader.u32(o + 28) else 0L
            images.add(
                Il2CppImageInfo(
                    index = i,
                    name = readName(nameIdx).ifEmpty { "<image_$i>" },
                    assemblyIndex = asmIdx,
                    typeStart = typeStart,
                    typeCount = typeCount.coerceAtLeast(0),
                    exportedTypeStart = expStart,
                    exportedTypeCount = expCount.coerceAtLeast(0),
                    metadataToken = token
                )
            )
        }

        // Build fast lookup: typeIndex -> imageName
        val totalTypeCount = (typesTable.sizeBytes / typeEntrySize).toInt()
        val typeToImage = HashMap<Int, String>(minOf(totalTypeCount, 16384))
        for (img in images) {
            if (img.typeStart >= 0 && img.typeCount > 0) {
                val end = minOf(img.typeStart.toLong() + img.typeCount.toLong(), totalTypeCount.toLong()).toInt()
                for (tIdx in img.typeStart until end) {
                    typeToImage[tIdx] = img.name
                }
            }
        }

        // 3. Parse Fields
        onProgress("Parsing field definitions", 0.55f)
        val totalFieldCount = fieldsTable?.let { (it.sizeBytes / FIELD_DEF_SIZE).toInt() } ?: 0
        fun readField(index: Int): Il2CppFieldInfo? {
            val ft = fieldsTable ?: return null
            if (index < 0 || index >= totalFieldCount) return null
            val o = (ft.offset + index.toLong() * FIELD_DEF_SIZE).toInt()
            if (!reader.hasRange(o.toLong(), FIELD_DEF_SIZE.toLong())) return null
            val nameIdx = reader.i32(o)
            val typeIdx = reader.i32(o + 4)
            val token = reader.u32(o + 8)
            return Il2CppFieldInfo(
                fieldIndex = index,
                name = readName(nameIdx).ifEmpty { "field_$index" },
                typeIndex = typeIdx,
                metadataToken = token,
                fieldOffset = null // Never fabricated; requires runtime/type-offset registration table
            )
        }

        // 4. Parse Parameters
        val totalParamCount = paramsTable?.let { (it.sizeBytes / PARAM_DEF_SIZE).toInt() } ?: 0
        fun readParam(index: Int): Il2CppParameterInfo? {
            val pt = paramsTable ?: return null
            if (index < 0 || index >= totalParamCount) return null
            val o = (pt.offset + index.toLong() * PARAM_DEF_SIZE).toInt()
            if (!reader.hasRange(o.toLong(), PARAM_DEF_SIZE.toLong())) return null
            val nameIdx = reader.i32(o)
            val token = reader.u32(o + 4)
            val typeIdx = reader.i32(o + 8)
            return Il2CppParameterInfo(
                parameterIndex = index,
                name = readName(nameIdx).ifEmpty { "param_$index" },
                typeIndex = typeIdx,
                metadataToken = token
            )
        }

        // 5. Parse Properties
        val totalPropCount = propsTable?.let { (it.sizeBytes / propEntrySize).toInt() } ?: 0
        fun readProperty(index: Int): Il2CppPropertyInfo? {
            val pt = propsTable ?: return null
            if (index < 0 || index >= totalPropCount) return null
            val o = (pt.offset + index.toLong() * propEntrySize).toInt()
            if (!reader.hasRange(o.toLong(), propEntrySize.toLong())) return null
            val nameIdx = reader.i32(o)
            val getIdx = reader.i32(o + 4)
            val setIdx = reader.i32(o + 8)
            val attrs = reader.i32(o + 12)
            val token = reader.u32(o + if (propEntrySize >= 24) 20 else 16)
            return Il2CppPropertyInfo(
                propertyIndex = index,
                name = readName(nameIdx).ifEmpty { "prop_$index" },
                getterIndex = getIdx,
                setterIndex = setIdx,
                attrs = attrs,
                metadataToken = token
            )
        }

        // 5b. Parse Events (24 bytes: nameIndex, typeIndex, add, remove, raise, token)
        val totalEventCount = eventsTable?.let { (it.sizeBytes / EVENT_DEF_SIZE_24).toInt() } ?: 0
        val totalAssemblyCount = assembliesTable?.let { (it.sizeBytes / ASSEMBLY_DEF_SIZE_64).toInt() } ?: 0
        val totalFieldDefaultValueCount = fieldDefaultsTable?.let { (it.sizeBytes / FIELD_DEFAULT_VALUE_SIZE).toInt() } ?: 0
        val totalGenericContainerCount = genericContainersTable?.let { (it.sizeBytes / GENERIC_CONTAINER_SIZE).toInt() } ?: 0
        fun readEvent(index: Int): Il2CppEventInfo? {
            val et = eventsTable ?: return null
            if (index < 0 || index >= totalEventCount) return null
            val o = (et.offset + index.toLong() * EVENT_DEF_SIZE_24).toInt()
            if (!reader.hasRange(o.toLong(), EVENT_DEF_SIZE_24.toLong())) return null
            val nameIdx = reader.i32(o)
            val typeIdx = reader.i32(o + 4)
            val addIdx = reader.i32(o + 8)
            val removeIdx = reader.i32(o + 12)
            val raiseIdx = reader.i32(o + 16)
            val token = reader.u32(o + 20)
            return Il2CppEventInfo(
                eventIndex = index,
                name = readName(nameIdx).ifEmpty { "event_$index" },
                typeIndex = typeIdx,
                addIndex = addIdx,
                removeIndex = removeIdx,
                raiseIndex = raiseIdx,
                metadataToken = token
            )
        }

        // 6. Parse Methods
        onProgress("Parsing method definitions", 0.7f)
        val totalMethodCount = methodsTable?.let { (it.sizeBytes / methodEntrySize).toInt() } ?: 0
        fun readMethod(index: Int): Il2CppMethodInfo? {
            val mt = methodsTable ?: return null
            if (index < 0 || index >= totalMethodCount) return null
            val o = (mt.offset + index.toLong() * methodEntrySize).toInt()
            if (!reader.hasRange(o.toLong(), methodEntrySize.toLong())) return null
            val nameIdx = reader.i32(o)
            val declaringType = reader.i32(o + 4)
            val returnType = reader.i32(o + 8)
            val paramStart: Int
            val token: Long
            val flags: Int
            val iflags: Int
            val slot: Int
            val paramCount: Int
            if (methodEntrySize == METHOD_DEF_SIZE_36) {
                // v31 adds returnParameterToken at +12
                paramStart = reader.i32(o + 16)
                token = reader.u32(o + 24)
                flags = reader.u16(o + 28)
                iflags = reader.u16(o + 30)
                slot = reader.u16(o + 32)
                paramCount = reader.u16(o + 34)
            } else {
                paramStart = reader.i32(o + 12)
                token = reader.u32(o + 20)
                flags = reader.u16(o + 24)
                iflags = reader.u16(o + 26)
                slot = reader.u16(o + 28)
                paramCount = reader.u16(o + 30)
            }
            val params = if (paramStart >= 0 && paramCount in 1..64) {
                (0 until paramCount).mapNotNull { p -> readParam(paramStart + p) }
            } else emptyList()

            return Il2CppMethodInfo(
                methodIndex = index,
                declaringTypeIndex = declaringType,
                name = readName(nameIdx).ifEmpty { "method_$index" },
                returnTypeIndex = returnType,
                parameterStart = paramStart,
                parameterCount = paramCount,
                parameters = params,
                flags = flags,
                implFlags = iflags,
                vtableSlot = slot,
                metadataToken = token,
                verifiedRva = null,
                verifiedVa = null,
                verifiedFileOffset = null,
                addressSourceNote = "Unavailable — no matching verified ELF symbol"
            )
        }

        // 7. Parse Type Definitions
        onProgress("Parsing type definitions", 0.85f)
        val types = mutableListOf<Il2CppTypeInfo>()
        val typeCap = minOf(totalTypeCount, MAX_DISPLAY_TYPES)
        val extraBeforeFlags = when (typeEntrySize) {
            TYPE_DEF_SIZE_92 -> 4 // byrefTypeIndex in v24
            TYPE_DEF_SIZE_100 -> 4
            else -> 0
        }
        val extraBeforeBitfield = if (typeEntrySize == TYPE_DEF_SIZE_100) 8 else 0

        for (i in 0 until typeCap) {
            if (i % 250 == 0) reader.checkCancelled()
            val o = (typesTable.offset + i.toLong() * typeEntrySize).toInt()
            val nameIdx = reader.i32(o)
            val nsIdx = reader.i32(o + 4)
            val byvalTypeIdx = reader.i32(o + 8)
            val declaringTypeIdx = reader.i32(o + 12 + extraBeforeFlags)
            val parentIdx = reader.i32(o + 16 + extraBeforeFlags)
            val flags = reader.i32(o + 28 + extraBeforeFlags)
            val fieldStart = reader.i32(o + 32 + extraBeforeFlags)
            val methodStart = reader.i32(o + 36 + extraBeforeFlags)
            val eventStart = reader.i32(o + 40 + extraBeforeFlags)
            val propStart = reader.i32(o + 44 + extraBeforeFlags)
            val countBase = o + 64 + extraBeforeFlags
            val methodCount = reader.u16(countBase)
            val propCount = reader.u16(countBase + 2)
            val fieldCount = reader.u16(countBase + 4)
            val eventCount = reader.u16(countBase + 6)
            val bitfield = reader.u32(countBase + 16 + extraBeforeBitfield).toInt()
            val token = reader.u32(countBase + 20 + extraBeforeBitfield)

            val name = readName(nameIdx).ifEmpty { "<Type_$i>" }
            val namespace = readName(nsIdx)
            val fullName = if (namespace.isNotEmpty()) "$namespace.$name" else name
            val imageName = typeToImage[i] ?: "Unknown"
            val kind = classifyTypeKind(flags, bitfield)

            val fields = if (fieldStart >= 0 && fieldCount in 1..2048) {
                (0 until fieldCount).mapNotNull { f -> readField(fieldStart + f) }
            } else emptyList()

            val methods = if (methodStart >= 0 && methodCount in 1..4096) {
                (0 until methodCount).mapNotNull { m -> readMethod(methodStart + m) }
            } else emptyList()

            val props = if (propStart >= 0 && propCount in 1..1024) {
                (0 until propCount).mapNotNull { p -> readProperty(propStart + p) }
            } else emptyList()

            val events = if (eventStart >= 0 && eventCount in 1..1024) {
                (0 until eventCount).mapNotNull { e -> readEvent(eventStart + e) }
            } else emptyList()

            types.add(
                Il2CppTypeInfo(
                    typeIndex = i,
                    imageName = imageName,
                    namespace = namespace,
                    name = name,
                    fullName = fullName,
                    kind = kind,
                    flags = flags,
                    byvalTypeIndex = byvalTypeIdx,
                    parentTypeIndex = parentIdx,
                    declaringTypeIndex = declaringTypeIdx,
                    fieldStart = fieldStart,
                    fieldCount = fieldCount,
                    methodStart = methodStart,
                    methodCount = methodCount,
                    propertyStart = propStart,
                    propertyCount = propCount,
                    eventStart = eventStart,
                    eventCount = eventCount,
                    metadataToken = token,
                    fields = fields,
                    methods = methods,
                    properties = props,
                    events = events
                )
            )
        }

        if (totalTypeCount > MAX_DISPLAY_TYPES) {
            warnings.add(
                CompatibilityIssue(
                    CompatibilityLevel.WARNING,
                    "Type definitions capped at $MAX_DISPLAY_TYPES of $totalTypeCount",
                    "Protects device memory on very large Unity metadata files."
                )
            )
        }

        val headerInfo = Il2CppMetadataHeaderInfo(
            sanityHex = magic.toHex(8),
            version = version,
            headerSizeBytes = HEADER_SIZE_256,
            isVersionFullySupported = true,
            unityVersionHint = unityVersionHint(version),
            structLayoutNote = layoutNote,
            fileSizeBytes = bytes.size.toLong(),
            entropy = entropy,
            tableRanges = tableRanges
        )

        onProgress("Metadata parsing complete", 1f)
        return MetadataAnalysisResult(
            fileName = fileName,
            header = headerInfo,
            images = images,
            types = types,
            totalMethodCount = totalMethodCount,
            totalFieldCount = totalFieldCount,
            totalPropertyCount = totalPropCount,
            totalEventCount = totalEventCount,
            totalAssemblyCount = totalAssemblyCount,
            totalFieldDefaultValueCount = totalFieldDefaultValueCount,
            totalGenericContainerCount = totalGenericContainerCount,
            stringLiterals = stringLiterals,
            totalStringLiteralCount = totalStringLiterals,
            warnings = warnings,
            parsingCompletedFully = outOfBounds.isEmpty()
        )
    }

    private fun classifyTypeKind(flags: Int, bitfield: Int): TypeKind {
        val isValueType = (bitfield and 0x1) != 0
        val isEnum = (bitfield and 0x2) != 0
        val isInterface = (flags and 0x00000020) != 0
        return when {
            isInterface -> TypeKind.INTERFACE
            isEnum -> TypeKind.ENUM
            isValueType -> TypeKind.STRUCT
            else -> TypeKind.CLASS
        }
    }

    private fun readHeaderTablePairs(reader: BinaryReader, version: Int): List<Triple<String, Long, Long>> {
        val baseNames = listOf(
            "stringLiteral",
            "stringLiteralData",
            "string",
            "events",
            "properties",
            "methods",
            "parameterDefaultValues",
            "fieldDefaultValues",
            "fieldAndParameterDefaultValueData",
            "fieldMarshaledSizes",
            "parameters",
            "fields",
            "genericParameters",
            "genericParameterConstraints",
            "genericContainers",
            "nestedTypes",
            "interfaces",
            "vtableMethods",
            "interfaceOffsets",
            "typeDefinitions",
            "images",
            "assemblies",
            "fieldRefs",
            "referencedAssemblies",
            if (version >= 29) "attributeData" else "attributesInfo",
            if (version >= 29) "attributeDataRange" else "attributeTypes",
            "unresolvedVirtualCallParameterTypes",
            "unresolvedVirtualCallParameterRanges",
            "windowsRuntimeTypeNames",
            "windowsRuntimeStrings",
            "exportedTypeDefinitions"
        )
        val result = mutableListOf<Triple<String, Long, Long>>()
        var offset = 8
        for (name in baseNames) {
            if (!reader.hasRange(offset.toLong(), 8L)) break
            val tblOff = reader.i32(offset).toLong() and 0xFFFFFFFFL
            val tblSize = reader.i32(offset + 4).toLong() and 0xFFFFFFFFL
            result.add(Triple(name, tblOff, tblSize))
            offset += 8
        }
        return result
    }
}
