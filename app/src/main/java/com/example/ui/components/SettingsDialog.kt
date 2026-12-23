package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.engine.AppSettings
import com.example.engine.EngineBackend
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ElectricBlueBright
import com.example.ui.theme.EmeraldOk
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.InkTertiary
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.NavyElevated

@Composable
fun SettingsDialog(
    backend: EngineBackend,
    nativeUnavailableReason: String?,
    settings: AppSettings,
    onUpdateSettings: (AppSettings) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(20.dp),
        title = {
            Text(
                text = "Engine & Analysis Settings",
                style = MaterialTheme.typography.titleLarge,
                color = InkPrimary
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = NavyElevated,
                    border = BorderStroke(1.dp, HairlineBorder)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = "ACTIVE BACKEND",
                            style = MaterialTheme.typography.labelSmall,
                            color = InkTertiary
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = backend.displayName,
                            style = MaterialTheme.typography.titleSmall,
                            color = if (backend.isNativeRust) EmeraldOk else ElectricBlueBright
                        )
                        if (!nativeUnavailableReason.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = nativeUnavailableReason,
                                style = MaterialTheme.typography.bodySmall,
                                color = AmberWarn
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Supported full metadata decoding: v24, v27, v29, v31. Authorized static ELF32/ELF64 inspection only.",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSecondary
                        )
                    }
                }

                HorizontalDivider(color = HairlineBorder)

                SettingSlider(
                    label = "Max indexed ELF symbols",
                    value = settings.maxSymbolsToIndex,
                    range = 500f..20000f,
                    onValueChange = { onUpdateSettings(settings.copy(maxSymbolsToIndex = it)) }
                )

                SettingSlider(
                    label = "Max exported string literals",
                    value = settings.maxStringLiteralsToExport,
                    range = 1000f..50000f,
                    onValueChange = { onUpdateSettings(settings.copy(maxStringLiteralsToExport = it)) }
                )

                SettingSlider(
                    label = "Preview line limit",
                    value = settings.maxPreviewLines,
                    range = 100f..1500f,
                    onValueChange = { onUpdateSettings(settings.copy(maxPreviewLines = it)) }
                )

                HorizontalDivider(color = HairlineBorder)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Include compatibility warnings",
                            style = MaterialTheme.typography.bodyMedium,
                            color = InkPrimary
                        )
                        Text(
                            text = "Display entropy, stripped table, and version alerts",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkTertiary
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = settings.includeCompatibilityWarnings,
                        onCheckedChange = {
                            onUpdateSettings(settings.copy(includeCompatibilityWarnings = it))
                        }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Unresolved offset comments",
                            style = MaterialTheme.typography.bodyMedium,
                            color = InkPrimary
                        )
                        Text(
                            text = "Mark missing RVAs as <unavailable> in dump.cs",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkTertiary
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = settings.includeUnresolvedAddressesInDump,
                        onCheckedChange = {
                            onUpdateSettings(settings.copy(includeUnresolvedAddressesInDump = it))
                        }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("settings_close_button")
            ) {
                Text("Done", color = ElectricBlueBright)
            }
        }
    )
}

@Composable
private fun SettingSlider(
    label: String,
    value: Int,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Int) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = label, style = MaterialTheme.typography.bodyMedium, color = InkPrimary)
            Text(
                text = value.toString(),
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
                color = ElectricBlueBright
            )
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { onValueChange(it.toInt()) },
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = ElectricBlueBright,
                activeTrackColor = ElectricBlue
            )
        )
    }
}
