package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.DataObject
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.engine.ExportArtifact
import com.example.engine.ExportFormat
import com.example.engine.formatFileSize
import com.example.ui.ToolkitUiState
import com.example.ui.components.CompatibilityIssueRow
import com.example.ui.components.ErrorBanner
import com.example.ui.components.FileImportCard
import com.example.ui.components.MetricTile
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ElectricBlueBright
import com.example.ui.theme.ElectricBlueContainer
import com.example.ui.theme.EmeraldOk
import com.example.ui.theme.GraphiteBackground
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.InkTertiary
import com.example.ui.theme.IrisViolet
import com.example.ui.theme.IrisVioletBright
import com.example.ui.theme.IrisVioletContainer
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.NavyElevated
import com.example.ui.theme.RoseError

@Composable
fun MetadataDumperScreen(
    uiState: ToolkitUiState,
    onPickBinary: () -> Unit,
    onPickMetadata: () -> Unit,
    onRemoveBinary: () -> Unit,
    onRemoveMetadata: () -> Unit,
    onStartDump: () -> Unit,
    onCancelDump: () -> Unit,
    onDismissError: () -> Unit,
    onPreviewFormat: (ExportFormat?) -> Unit,
    onExportFormat: (ExportFormat) -> Unit,
    onExportZip: () -> Unit,
    onOpenAnalyzer: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp)
                .testTag("dumper_screen"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Hero Header Card
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(
                                        ElectricBlueContainer.copy(alpha = 0.65f),
                                        IrisVioletContainer.copy(alpha = 0.50f),
                                        MaterialTheme.colorScheme.surface
                                    )
                                )
                            )
                            .padding(18.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "IL2CPP Metadata Dumper",
                                style = MaterialTheme.typography.headlineSmall,
                                color = InkPrimary
                            )
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (uiState.activeBackend.isNativeRust)
                                    EmeraldOk.copy(alpha = 0.16f) else ElectricBlue.copy(alpha = 0.16f),
                                border = BorderStroke(
                                    1.dp,
                                    if (uiState.activeBackend.isNativeRust)
                                        EmeraldOk.copy(alpha = 0.45f) else ElectricBlue.copy(alpha = 0.45f)
                                )
                            ) {
                                Text(
                                    text = if (uiState.activeBackend.isNativeRust) "RUST JNI" else "SAFE PARSER",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (uiState.activeBackend.isNativeRust) EmeraldOk else ElectricBlueBright,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Import authorized Unity binaries to validate metadata headers (v24, v27, v29, v31), cross-reference real ELF symbols, and export dump.cs, script.json, stringliteral.json, and il2cpp.h.",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSecondary
                        )
                    }
                }
            }

            // Error Banner
            if (uiState.errorTitle != null) {
                item {
                    ErrorBanner(
                        title = uiState.errorTitle,
                        detail = uiState.errorDetail,
                        onDismiss = onDismissError
                    )
                }
            }

            // Input File Cards
            item {
                FileImportCard(
                    title = "Native Binary",
                    expectedFileName = "libil2cpp.so",
                    description = "ELF32/ELF64 shared object. Used for architecture checks, segment mapping, and verifying real symbol addresses.",
                    icon = Icons.Outlined.Memory,
                    accentColor = ElectricBlueBright,
                    fileInfo = uiState.binaryInfo,
                    isImporting = uiState.isImportingBinary,
                    onPickFile = onPickBinary,
                    onRemoveFile = onRemoveBinary,
                    pickButtonTag = "pick_binary_button",
                    removeButtonTag = "remove_binary_button"
                )
            }

            item {
                FileImportCard(
                    title = "Metadata File",
                    expectedFileName = "global-metadata.dat",
                    description = "Unencrypted Unity IL2CPP metadata table (magic 0xFAB11BAF). Required to emit dump outputs.",
                    icon = Icons.Outlined.DataObject,
                    accentColor = IrisVioletBright,
                    fileInfo = uiState.metadataInfo,
                    isImporting = uiState.isImportingMetadata,
                    onPickFile = onPickMetadata,
                    onRemoveFile = onRemoveMetadata,
                    pickButtonTag = "pick_metadata_button",
                    removeButtonTag = "remove_metadata_button"
                )
            }

            // Run / Cancel Action & Real Progress
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val canRun = (uiState.binaryInfo != null || uiState.metadataInfo != null) && !uiState.isAnalyzing
                    if (uiState.isAnalyzing) {
                        Button(
                            onClick = onCancelDump,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = RoseError),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("cancel_dump_button")
                        ) {
                            Icon(Icons.Outlined.Stop, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Cancel Analysis", style = MaterialTheme.typography.titleSmall)
                        }
                    } else {
                        Button(
                            onClick = onStartDump,
                            enabled = canRun,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ElectricBlue,
                                disabledContainerColor = NavyElevated,
                                disabledContentColor = InkTertiary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("run_dump_button")
                        ) {
                            Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(22.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = when {
                                    uiState.binaryInfo != null && uiState.metadataInfo != null -> "Validate & Generate Dump"
                                    uiState.metadataInfo != null -> "Parse & Dump Metadata"
                                    uiState.binaryInfo != null -> "Validate & Inspect Binary"
                                    else -> "Select Input Files to Begin"
                                },
                                style = MaterialTheme.typography.titleSmall
                            )
                        }
                    }

                    AnimatedVisibility(visible = uiState.isAnalyzing && uiState.progress != null) {
                        uiState.progress?.let { prog ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, ElectricBlue.copy(alpha = 0.45f))
                            ) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = prog.stage,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = InkPrimary
                                        )
                                        Text(
                                            text = "${(prog.fraction * 100).toInt()}%",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = ElectricBlueBright
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(8.dp))
                                    LinearProgressIndicator(
                                        progress = { prog.fraction.coerceIn(0f, 1f) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(RoundedCornerShape(4.dp)),
                                        color = ElectricBlueBright,
                                        trackColor = NavyElevated
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = prog.detail,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = InkSecondary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Results Section
            val session = uiState.session
            if (session != null) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, HairlineBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("dump_results_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        text = "Analysis Summary",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = InkPrimary
                                    )
                                    Text(
                                        text = "Completed in ${session.durationMillis} ms • ${session.backend.displayName}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = InkSecondary
                                    )
                                }
                                TextButton(
                                    onClick = onOpenAnalyzer,
                                    modifier = Modifier.testTag("open_analyzer_from_results")
                                ) {
                                    Text("Inspect", color = IrisVioletBright)
                                }
                            }

                            val meta = session.metadataAnalysis
                            val elf = session.elfAnalysis
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                MetricTile(
                                    label = "Metadata",
                                    value = meta?.let { "v${it.header.version}" } ?: "—",
                                    accent = IrisVioletBright,
                                    modifier = Modifier.weight(1f)
                                )
                                MetricTile(
                                    label = "Images",
                                    value = meta?.images?.size?.toString() ?: "—",
                                    modifier = Modifier.weight(1f)
                                )
                                MetricTile(
                                    label = "Types",
                                    value = meta?.types?.size?.toString() ?: "—",
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                MetricTile(
                                    label = "Methods",
                                    value = meta?.totalMethodCount?.toString() ?: "—",
                                    modifier = Modifier.weight(1f)
                                )
                                MetricTile(
                                    label = "Verified RVAs",
                                    value = session.verifiedMethodAddressCount.toString(),
                                    accent = if (session.verifiedMethodAddressCount > 0) EmeraldOk else AmberWarn,
                                    modifier = Modifier.weight(1f)
                                )
                                MetricTile(
                                    label = "ELF Arch",
                                    value = elf?.let { "${it.header.elfClass}-bit" } ?: "—",
                                    accent = ElectricBlueBright,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                // Export Formats
                if (session.exportArtifacts.isNotEmpty()) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Generated Outputs",
                                style = MaterialTheme.typography.titleMedium,
                                color = InkPrimary
                            )
                            OutlinedButton(
                                onClick = onExportZip,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, IrisViolet.copy(alpha = 0.6f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = IrisVioletBright),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("export_zip_button")
                            ) {
                                Icon(Icons.Outlined.Archive, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Export ZIP", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }

                    ExportFormat.entries.forEach { format ->
                        item(key = format.name) {
                            val artifact = session.exportArtifacts[format]
                            ExportFormatRow(
                                format = format,
                                artifact = artifact,
                                isPreviewOpen = uiState.previewFormat == format,
                                maxPreviewLines = uiState.settings.maxPreviewLines,
                                onTogglePreview = { onPreviewFormat(format) },
                                onSave = { onExportFormat(format) }
                            )
                        }
                    }
                }

                // Compatibility Warnings
                if (uiState.settings.includeCompatibilityWarnings && session.compatibilityIssues.isNotEmpty()) {
                    item {
                        Text(
                            text = "Validation & Compatibility",
                            style = MaterialTheme.typography.titleMedium,
                            color = InkPrimary,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    items(session.compatibilityIssues.size) { index ->
                        CompatibilityIssueRow(issue = session.compatibilityIssues[index])
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(12.dp)) }
        }
    }
}

@Composable
private fun ExportFormatRow(
    format: ExportFormat,
    artifact: ExportArtifact?,
    isPreviewOpen: Boolean,
    maxPreviewLines: Int,
    onTogglePreview: () -> Unit,
    onSave: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (isPreviewOpen) ElectricBlue.copy(alpha = 0.65f) else HairlineBorder
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (format.isSupported) ElectricBlueContainer else NavyElevated
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Description,
                        contentDescription = null,
                        tint = if (format.isSupported) ElectricBlueBright else InkTertiary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = format.fileName,
                            style = MaterialTheme.typography.titleSmall.copy(fontFamily = MonoFontFamily),
                            color = if (format.isSupported) InkPrimary else InkSecondary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (format.isSupported) EmeraldOk.copy(alpha = 0.14f) else AmberWarn.copy(alpha = 0.14f)
                        ) {
                            Text(
                                text = if (format.isSupported) "READY" else "UNSUPPORTED",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (format.isSupported) EmeraldOk else AmberWarn,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = if (artifact != null) {
                            "${formatFileSize(artifact.byteSize.toLong())} • ${artifact.lineCount} lines"
                        } else {
                            format.description
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (artifact != null && format.isSupported) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedButton(
                        onClick = onTogglePreview,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, HairlineBorder),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = InkPrimary),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("preview_${format.name.lowercase()}")
                    ) {
                        Icon(Icons.Outlined.Visibility, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (isPreviewOpen) "Hide" else "Preview", style = MaterialTheme.typography.labelLarge)
                    }
                    Button(
                        onClick = onSave,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("save_${format.name.lowercase()}")
                    ) {
                        Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Save", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            AnimatedVisibility(visible = isPreviewOpen && artifact != null) {
                artifact?.let { art ->
                    val snippet = remember(art.content, maxPreviewLines) {
                        val lines = art.content.lineSequence().take(maxPreviewLines).toList()
                        val joined = lines.joinToString("\n")
                        if (art.lineCount > maxPreviewLines) {
                            "$joined\n\n// … showing first $maxPreviewLines of ${art.lineCount} lines. Save file for full output."
                        } else joined
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(GraphiteBackground)
                            .horizontalScroll(rememberScrollState())
                            .padding(12.dp)
                    ) {
                        Text(
                            text = snippet,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                            color = InkPrimary
                        )
                    }
                }
            }
        }
    }
}
