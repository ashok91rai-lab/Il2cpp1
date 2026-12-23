package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.engine.ElfSection
import com.example.engine.ElfSegment
import com.example.engine.ElfSymbol
import com.example.engine.Il2CppTypeInfo
import com.example.engine.formatFileSize
import com.example.engine.toHex
import com.example.ui.AnalyzerTab
import com.example.ui.ToolkitUiState
import com.example.ui.components.AddressKind
import com.example.ui.components.CompatibilityIssueRow
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.ErrorBanner
import com.example.ui.components.MetricTile
import com.example.ui.components.SearchBarField
import com.example.ui.components.TypedAddressPill
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ElectricBlueBright
import com.example.ui.theme.ElectricBlueContainer
import com.example.ui.theme.EmeraldOk
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.InkTertiary
import com.example.ui.theme.IrisVioletBright
import com.example.ui.theme.IrisVioletContainer
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.NavyElevated
import com.example.ui.theme.RoseError

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StaticAnalyzerScreen(
    uiState: ToolkitUiState,
    onSelectTab: (AnalyzerTab) -> Unit,
    onSearchChange: (String) -> Unit,
    onPickBinary: () -> Unit,
    onPickMetadata: () -> Unit,
    onRunAnalysis: () -> Unit,
    onExportReport: () -> Unit = {},
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier
) {
    val session = uiState.session
    val query = uiState.analyzerSearchQuery.trim().lowercase()

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp)
                .testTag("analyzer_screen"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (uiState.errorTitle != null) {
                item {
                    ErrorBanner(
                        title = uiState.errorTitle,
                        detail = uiState.errorDetail,
                        onDismiss = onDismissError
                    )
                }
            }

            if (session == null) {
                item {
                    EmptyStatePanel(
                        icon = Icons.Outlined.Analytics,
                        title = "No binary loaded for inspection",
                        subtitle = "Import an authorized libil2cpp.so and/or global-metadata.dat to inspect ELF architecture, segments, sections, symbols, class layouts, and verified offsets.",
                        action = {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    OutlinedButton(
                                        onClick = onPickBinary,
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, ElectricBlue.copy(alpha = 0.55f)),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = ElectricBlueBright),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("analyzer_pick_binary")
                                    ) {
                                        Icon(Icons.Outlined.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("libil2cpp.so", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    OutlinedButton(
                                        onClick = onPickMetadata,
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, IrisVioletBright.copy(alpha = 0.55f)),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = IrisVioletBright),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("analyzer_pick_metadata")
                                    ) {
                                        Icon(Icons.Outlined.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("metadata.dat", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                if (uiState.binaryInfo != null || uiState.metadataInfo != null) {
                                    Button(
                                        onClick = onRunAnalysis,
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("analyzer_run_button")
                                    ) {
                                        Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Analyze Selected Files")
                                    }
                                }
                            }
                        }
                    )
                }
                return@LazyColumn
            }

            // Address Taxonomy Legend (keeps all 6 concepts strictly separate!)
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, HairlineBorder)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = "STRICT ADDRESS & IDENTIFIER SEPARATION",
                            style = MaterialTheme.typography.labelSmall,
                            color = InkTertiary
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            TypedAddressPill(AddressKind.TOKEN, "Metadata ID")
                            TypedAddressPill(AddressKind.METHOD_INDEX, "Table Idx")
                            TypedAddressPill(AddressKind.FILE_OFFSET, "Raw File Byte")
                            TypedAddressPill(AddressKind.RVA, "Rel. Virtual")
                            TypedAddressPill(AddressKind.VA, "Virtual Addr")
                            TypedAddressPill(AddressKind.FIELD_OFFSET, "Struct Byte")
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = onExportReport,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, ElectricBlue.copy(alpha = 0.45f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = ElectricBlueBright),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("export_static_report_button")
                        ) {
                            Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Export Static Analysis Report (.json)", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }

            // Category Filter Chips
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AnalyzerTab.entries.forEach { tab ->
                        val selected = uiState.analyzerTab == tab
                        val count = when (tab) {
                            AnalyzerTab.SEGMENTS -> session.elfAnalysis?.segments?.size
                            AnalyzerTab.SECTIONS -> session.elfAnalysis?.sections?.size
                            AnalyzerTab.SYMBOLS -> session.elfAnalysis?.symbols?.size
                            AnalyzerTab.CLASSES -> session.metadataAnalysis?.types?.size
                            AnalyzerTab.WARNINGS -> session.compatibilityIssues.size
                            AnalyzerTab.OVERVIEW -> null
                        }
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectTab(tab) },
                            label = {
                                Text(
                                    text = if (count != null) "${tab.label} ($count)" else tab.label,
                                    style = MaterialTheme.typography.labelLarge
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ElectricBlueContainer,
                                selectedLabelColor = ElectricBlueBright,
                                containerColor = MaterialTheme.colorScheme.surface,
                                labelColor = InkSecondary
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = selected,
                                borderColor = HairlineBorder,
                                selectedBorderColor = ElectricBlue.copy(alpha = 0.6f)
                            ),
                            modifier = Modifier.testTag("analyzer_tab_${tab.name.lowercase()}")
                        )
                    }
                }
            }

            // Search bar on searchable tabs
            if (uiState.analyzerTab != AnalyzerTab.OVERVIEW) {
                item {
                    SearchBarField(
                        query = uiState.analyzerSearchQuery,
                        placeholder = "Filter ${uiState.analyzerTab.label.lowercase()}…",
                        onQueryChange = onSearchChange,
                        testTag = "analyzer_search_input"
                    )
                }
            }

            when (uiState.analyzerTab) {
                AnalyzerTab.OVERVIEW -> {
                    session.elfAnalysis?.let { elf ->
                        item {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, HairlineBorder)
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Outlined.Memory, contentDescription = null, tint = ElectricBlueBright, modifier = Modifier.size(20.dp))
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("ELF Binary Structure", style = MaterialTheme.typography.titleMedium, color = InkPrimary)
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                        MetricTile("Format", "ELF${elf.header.elfClass} ${if (elf.header.isLittleEndian) "LE" else "BE"}", modifier = Modifier.weight(1f))
                                        MetricTile("Type", elf.header.typeName.substringBefore(" "), modifier = Modifier.weight(1f))
                                        MetricTile("Stripped", if (elf.header.isStripped) "Yes" else "No", accent = if (elf.header.isStripped) AmberWarn else EmeraldOk, modifier = Modifier.weight(1f))
                                    }
                                    KeyValueRow("File", elf.fileName)
                                    KeyValueRow("Architecture", elf.header.machineName)
                                    KeyValueRow("OS / ABI", elf.header.abiName)
                                    KeyValueRow("Entry Point (VA)", elf.header.entryPointVa.toHex())
                                    KeyValueRow("Min PT_LOAD VA", elf.minLoadVa.toHex())
                                    KeyValueRow("Size", formatFileSize(elf.header.fileSizeBytes))
                                    KeyValueRow("Entropy", "${"%.2f".format(elf.header.entropy)} bits/byte")
                                    elf.header.soName?.let { KeyValueRow("DT_SONAME", it) }
                                    elf.header.buildIdHex?.let { KeyValueRow("GNU Build-ID", it) }
                                    if (elf.header.neededLibraries.isNotEmpty()) {
                                        KeyValueRow("DT_NEEDED", elf.header.neededLibraries.joinToString(", "))
                                    }
                                }
                            }
                        }
                        item {
                            VerifiedAddressConverterCard(elf = elf)
                        }
                    } ?: item {
                        CompatibilityIssueRow(
                            com.example.engine.CompatibilityIssue(
                                com.example.engine.CompatibilityLevel.WARNING,
                                "No ELF binary loaded",
                                "Attach libil2cpp.so from the Dumper tab to inspect CPU architecture, segments, sections, and symbols."
                            )
                        )
                    }

                    session.metadataAnalysis?.let { meta ->
                        item {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, HairlineBorder)
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text("IL2CPP Metadata Header", style = MaterialTheme.typography.titleMedium, color = InkPrimary)
                                    KeyValueRow("Sanity Magic", meta.header.sanityHex)
                                    KeyValueRow("Version", "${meta.header.version} (${meta.header.unityVersionHint})")
                                    KeyValueRow("Layout", meta.header.structLayoutNote)
                                    KeyValueRow("File Size", formatFileSize(meta.header.fileSizeBytes))
                                    KeyValueRow("Entropy", "${"%.2f".format(meta.header.entropy)} bits/byte")
                                    KeyValueRow("Images / Types", "${meta.images.size} / ${meta.types.size}")
                                    KeyValueRow("Methods / Fields", "${meta.totalMethodCount} / ${meta.totalFieldCount}")
                                    KeyValueRow("Props / Events", "${meta.totalPropertyCount} / ${meta.totalEventCount}")
                                    KeyValueRow("Assemblies / Defaults", "${meta.totalAssemblyCount} / ${meta.totalFieldDefaultValueCount}")
                                    KeyValueRow("Generic Containers", meta.totalGenericContainerCount.toString())
                                    KeyValueRow("String Literals", meta.totalStringLiteralCount.toString())

                                    HorizontalDivider(color = HairlineBorder)
                                    Text("Header Table Bounds Validation", style = MaterialTheme.typography.titleSmall, color = InkSecondary)
                                    meta.header.tableRanges.forEach { tbl ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = tbl.name,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = InkPrimary,
                                                modifier = Modifier.weight(1f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "${tbl.offset.toHex()} (+${tbl.sizeBytes} B)",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (tbl.isInBounds) EmeraldOk else RoseError
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                AnalyzerTab.SEGMENTS -> {
                    val segs = session.elfAnalysis?.segments.orEmpty()
                        .filter { query.isEmpty() || it.typeName.lowercase().contains(query) || it.flags.lowercase().contains(query) }
                    if (segs.isEmpty()) {
                        item { EmptyFilterMessage("No matching ELF segments.") }
                    } else {
                        items(segs, key = { "seg_${it.index}" }) { seg -> SegmentCard(seg) }
                    }
                }

                AnalyzerTab.SECTIONS -> {
                    val secs = session.elfAnalysis?.sections.orEmpty()
                        .filter { query.isEmpty() || it.name.lowercase().contains(query) || it.typeName.lowercase().contains(query) }
                    if (secs.isEmpty()) {
                        item { EmptyFilterMessage("No matching ELF sections.") }
                    } else {
                        items(secs, key = { "sec_${it.index}" }) { sec -> SectionCard(sec) }
                    }
                }

                AnalyzerTab.SYMBOLS -> {
                    val syms = session.elfAnalysis?.symbols.orEmpty()
                        .filter { query.isEmpty() || it.name.lowercase().contains(query) || it.tableSource.lowercase().contains(query) }
                    if (syms.isEmpty()) {
                        item { EmptyFilterMessage("No symbols found (or binary is fully stripped).") }
                    } else {
                        items(syms.take(500), key = { "sym_${it.tableSource}_${it.index}_${it.name}" }) { sym -> SymbolCard(sym) }
                    }
                }

                AnalyzerTab.CLASSES -> {
                    val types = session.metadataAnalysis?.types.orEmpty()
                        .filter {
                            query.isEmpty() ||
                                it.fullName.lowercase().contains(query) ||
                                it.imageName.lowercase().contains(query) ||
                                it.methods.any { m -> m.name.lowercase().contains(query) } ||
                                it.fields.any { f -> f.name.lowercase().contains(query) }
                        }
                    if (types.isEmpty()) {
                        item { EmptyFilterMessage("No matching classes or metadata not loaded.") }
                    } else {
                        items(types.take(300), key = { "type_${it.typeIndex}" }) { type -> ExpandableTypeCard(type) }
                    }
                }

                AnalyzerTab.WARNINGS -> {
                    val issues = session.compatibilityIssues
                        .filter { query.isEmpty() || it.title.lowercase().contains(query) || it.detail.lowercase().contains(query) }
                    if (issues.isEmpty()) {
                        item { EmptyFilterMessage("No compatibility warnings or diagnostics.") }
                    } else {
                        items(issues) { issue -> CompatibilityIssueRow(issue) }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(12.dp)) }
        }
    }
}

@Composable
private fun KeyValueRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = InkTertiary,
            modifier = Modifier.padding(end = 12.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
            color = InkPrimary
        )
    }
}

@Composable
private fun EmptyFilterMessage(message: String) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, HairlineBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = InkSecondary,
            modifier = Modifier.padding(20.dp)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SegmentCard(seg: ElfSegment) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, HairlineBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "[${seg.index}] ${seg.typeName}",
                    style = MaterialTheme.typography.titleSmall.copy(fontFamily = MonoFontFamily),
                    color = ElectricBlueBright
                )
                Surface(shape = RoundedCornerShape(6.dp), color = NavyElevated) {
                    Text(
                        text = seg.flags,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (seg.flags.contains('X')) AmberWarn else EmeraldOk,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                TypedAddressPill(AddressKind.FILE_OFFSET, seg.fileOffset.toHex())
                TypedAddressPill(AddressKind.VA, seg.virtualAddress.toHex())
            }
            Text(
                text = "FileSize: ${formatFileSize(seg.fileSize)} • MemSize: ${formatFileSize(seg.memSize)} • Align: ${seg.align.toHex()}",
                style = MaterialTheme.typography.labelSmall,
                color = InkSecondary
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SectionCard(sec: ElfSection) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, HairlineBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = sec.name,
                    style = MaterialTheme.typography.titleSmall.copy(fontFamily = MonoFontFamily),
                    color = IrisVioletBright,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "${sec.typeName} • ${sec.flags}",
                    style = MaterialTheme.typography.labelSmall,
                    color = InkSecondary
                )
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                TypedAddressPill(AddressKind.FILE_OFFSET, sec.fileOffset.toHex())
                TypedAddressPill(AddressKind.VA, sec.virtualAddress.toHex())
            }
            Text(
                text = "Size: ${formatFileSize(sec.size)} (${sec.size} B) • Align: ${sec.align}",
                style = MaterialTheme.typography.labelSmall,
                color = InkTertiary
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SymbolCard(sym: ElfSymbol) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (sym.isIl2CppRelevant) ElectricBlue.copy(alpha = 0.55f) else HairlineBorder
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = sym.name,
                style = MaterialTheme.typography.labelLarge.copy(fontFamily = MonoFontFamily),
                color = if (sym.isIl2CppRelevant) ElectricBlueBright else InkPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${sym.tableSource} • ${sym.binding} • ${sym.typeName} • Size: ${sym.size} B",
                style = MaterialTheme.typography.labelSmall,
                color = InkSecondary
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                sym.virtualAddress?.let { TypedAddressPill(AddressKind.VA, it.toHex()) }
                sym.rva?.let { TypedAddressPill(AddressKind.RVA, it.toHex()) }
                sym.fileOffset?.let { TypedAddressPill(AddressKind.FILE_OFFSET, it.toHex()) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExpandableTypeCard(type: Il2CppTypeInfo) {
    var expanded by remember(type.typeIndex) { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, if (expanded) IrisVioletBright.copy(alpha = 0.55f) else HairlineBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = IrisVioletContainer
                        ) {
                            Text(
                                text = type.kind.keyword.uppercase(),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = IrisVioletBright,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = type.fullName,
                            style = MaterialTheme.typography.titleSmall.copy(fontFamily = MonoFontFamily),
                            color = InkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "${type.imageName} • ${type.fields.size} fields • ${type.methods.size} methods • ${type.events.size} events",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSecondary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    TypedAddressPill(AddressKind.TOKEN, type.metadataToken.toHex(8))
                }
                Icon(
                    imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = if (expanded) "Collapse class" else "Expand class",
                    tint = InkSecondary,
                    modifier = Modifier.size(22.dp)
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 14.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(NavyElevated)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (type.fields.isNotEmpty()) {
                        Text("FIELDS", style = MaterialTheme.typography.labelSmall, color = InkTertiary)
                        type.fields.forEach { field ->
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "type_${field.typeIndex} ${field.name}",
                                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
                                    color = InkPrimary
                                )
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    TypedAddressPill(AddressKind.TOKEN, field.metadataToken.toHex(8))
                                    TypedAddressPill(
                                        AddressKind.FIELD_OFFSET,
                                        field.fieldOffset?.toHex() ?: "Unavailable"
                                    )
                                }
                            }
                        }
                    }

                    if (type.methods.isNotEmpty()) {
                        if (type.fields.isNotEmpty()) HorizontalDivider(color = HairlineBorder)
                        Text("METHODS", style = MaterialTheme.typography.labelSmall, color = InkTertiary)
                        type.methods.forEach { method ->
                            val params = method.parameters.joinToString(", ") { "type_${it.typeIndex} ${it.name}" }
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "type_${method.returnTypeIndex} ${method.name}($params)",
                                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
                                    color = ElectricBlueBright
                                )
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    TypedAddressPill(AddressKind.METHOD_INDEX, method.methodIndex.toString())
                                    TypedAddressPill(AddressKind.TOKEN, method.metadataToken.toHex(8))
                                    TypedAddressPill(AddressKind.RVA, method.verifiedRva?.toHex() ?: "Unavailable")
                                    TypedAddressPill(AddressKind.VA, method.verifiedVa?.toHex() ?: "Unavailable")
                                    TypedAddressPill(AddressKind.FILE_OFFSET, method.verifiedFileOffset?.toHex() ?: "Unavailable")
                                }
                            }
                        }
                    }

                    if (type.events.isNotEmpty()) {
                        if (type.fields.isNotEmpty() || type.methods.isNotEmpty()) HorizontalDivider(color = HairlineBorder)
                        Text("EVENTS", style = MaterialTheme.typography.labelSmall, color = InkTertiary)
                        type.events.forEach { evt ->
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "event type_${evt.typeIndex} ${evt.name}",
                                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
                                    color = IrisVioletBright
                                )
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    TypedAddressPill(AddressKind.TOKEN, evt.metadataToken.toHex(8))
                                    TypedAddressPill(AddressKind.METHOD_INDEX, "add=${evt.addIndex} rem=${evt.removeIndex}")
                                }
                            }
                        }
                    }

                    if (type.fields.isEmpty() && type.methods.isEmpty() && type.events.isEmpty()) {
                        Text(
                            text = "No fields, methods, or events declared in this metadata entry.",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSecondary
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VerifiedAddressConverterCard(elf: com.example.engine.ElfAnalysisResult) {
    var inputHex by remember(elf.fileName) { mutableStateOf("") }
    var inputMode by remember { mutableStateOf("VA") } // VA, RVA, or FILE

    val parsedValue = remember(inputHex) {
        val cleaned = inputHex.trim().removePrefix("0x").removePrefix("0X")
        if (cleaned.isEmpty()) null else cleaned.toULongOrNull(16)?.toLong()
    }

    val (mappedVa, mappedRva, mappedFileOff) = remember(parsedValue, inputMode, elf) {
        if (parsedValue == null) {
            Triple(null, null, null)
        } else when (inputMode) {
            "VA" -> Triple(
                if (elf.vaToRva(parsedValue) != null) parsedValue else null,
                elf.vaToRva(parsedValue),
                elf.vaToFileOffset(parsedValue)
            )
            "RVA" -> Triple(
                elf.rvaToVa(parsedValue),
                if (elf.rvaToVa(parsedValue) != null) parsedValue else null,
                elf.rvaToFileOffset(parsedValue)
            )
            else -> {
                val rva = elf.fileOffsetToRva(parsedValue)
                val va = rva?.let { elf.rvaToVa(it) }
                Triple(va, rva, if (rva != null) parsedValue else null)
            }
        }
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, HairlineBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("address_converter_card")
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.SwapHoriz, contentDescription = null, tint = IrisVioletBright, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("PT_LOAD Address Converter", style = MaterialTheme.typography.titleMedium, color = InkPrimary)
            }
            Text(
                text = "Translates only addresses backed by verified ELF PT_LOAD segments. Unmapped addresses return Unavailable.",
                style = MaterialTheme.typography.bodySmall,
                color = InkSecondary
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("VA", "RVA", "FILE").forEach { mode ->
                    FilterChip(
                        selected = inputMode == mode,
                        onClick = { inputMode = mode },
                        label = { Text(mode, style = MaterialTheme.typography.labelLarge) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ElectricBlueContainer,
                            selectedLabelColor = ElectricBlueBright,
                            containerColor = NavyElevated,
                            labelColor = InkSecondary
                        )
                    )
                }
            }
            OutlinedTextField(
                value = inputHex,
                onValueChange = { inputHex = it },
                singleLine = true,
                placeholder = { Text("Enter hex e.g. 0x1100", style = MaterialTheme.typography.bodyMedium, color = InkTertiary) },
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFontFamily),
                shape = RoundedCornerShape(10.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = NavyElevated,
                    unfocusedContainerColor = NavyElevated,
                    focusedBorderColor = ElectricBlue,
                    unfocusedBorderColor = HairlineBorder,
                    focusedTextColor = InkPrimary,
                    unfocusedTextColor = InkPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("address_converter_input")
            )
            if (inputHex.isNotBlank()) {
                if (parsedValue == null) {
                    Text("Invalid hexadecimal value.", style = MaterialTheme.typography.bodySmall, color = RoseError)
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        TypedAddressPill(AddressKind.VA, mappedVa?.toHex() ?: "Unmapped")
                        TypedAddressPill(AddressKind.RVA, mappedRva?.toHex() ?: "Unmapped")
                        TypedAddressPill(AddressKind.FILE_OFFSET, mappedFileOff?.toHex() ?: "Unmapped")
                    }
                }
            }
        }
    }
}
