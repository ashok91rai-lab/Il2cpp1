package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.PrimaryDestination
import com.example.ui.ToolkitUiState
import com.example.ui.ToolkitViewModel
import com.example.ui.components.SettingsDialog
import com.example.ui.screens.MetadataDumperScreen
import com.example.ui.screens.StaticAnalyzerScreen
import com.example.ui.theme.ElectricBlueBright
import com.example.ui.theme.ElectricBlueContainer
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.Il2CppToolkitTheme
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.IrisVioletBright
import com.example.ui.theme.NavyElevated
import kotlinx.coroutines.flow.collectLatest

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            Il2CppToolkitTheme {
                ToolkitApp()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolkitApp(viewModel: ToolkitViewModel = viewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        viewModel.snackbarEvents.collectLatest { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    // Back from Analyzer returns to Dumper cleanly
    BackHandler(enabled = uiState.activeDestination == PrimaryDestination.STATIC_ANALYZER) {
        viewModel.selectDestination(PrimaryDestination.METADATA_DUMPER)
    }

    val binaryPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { viewModel.importBinary(it) } }

    val metadataPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { viewModel.importMetadata(it) } }

    val exportTextLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri -> uri?.let { viewModel.writePendingExport(it) } }

    val exportJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> uri?.let { viewModel.writePendingExport(it) } }

    val exportZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri -> uri?.let { viewModel.writePendingExport(it) } }

    ToolkitAppScaffold(
        uiState = uiState,
        snackbarHostState = snackbarHostState,
        onSelectDestination = viewModel::selectDestination,
        onOpenSettings = { viewModel.toggleSettingsDialog(true) },
        onPickBinary = { binaryPicker.launch(arrayOf("*/*")) },
        onPickMetadata = { metadataPicker.launch(arrayOf("*/*")) },
        onRemoveBinary = viewModel::removeBinary,
        onRemoveMetadata = viewModel::removeMetadata,
        onStartDump = { viewModel.startAnalysis() },
        onCancelDump = viewModel::cancelAnalysis,
        onDismissError = viewModel::clearError,
        onPreviewFormat = viewModel::togglePreviewFormat,
        onExportFormat = { format ->
            val prepared = viewModel.prepareExport(format)
            if (prepared != null) {
                val (fileName, mime) = prepared
                if (mime == "application/json") exportJsonLauncher.launch(fileName)
                else exportTextLauncher.launch(fileName)
            }
        },
        onExportZip = {
            val prepared = viewModel.prepareZipBundle()
            if (prepared != null) exportZipLauncher.launch(prepared.first)
        },
        onExportReport = {
            val prepared = viewModel.prepareStaticReportExport()
            if (prepared != null) exportJsonLauncher.launch(prepared.first)
        },
        onSelectAnalyzerTab = viewModel::selectAnalyzerTab,
        onSearchChange = viewModel::updateSearchQuery
    )

    if (uiState.showSettingsDialog) {
        SettingsDialog(
            backend = uiState.activeBackend,
            nativeUnavailableReason = uiState.nativeUnavailableReason,
            settings = uiState.settings,
            onUpdateSettings = viewModel::updateSettings,
            onDismiss = { viewModel.toggleSettingsDialog(false) }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolkitAppScaffold(
    uiState: ToolkitUiState,
    snackbarHostState: SnackbarHostState,
    onSelectDestination: (PrimaryDestination) -> Unit,
    onOpenSettings: () -> Unit,
    onPickBinary: () -> Unit,
    onPickMetadata: () -> Unit,
    onRemoveBinary: () -> Unit,
    onRemoveMetadata: () -> Unit,
    onStartDump: () -> Unit,
    onCancelDump: () -> Unit,
    onDismissError: () -> Unit,
    onPreviewFormat: (com.example.engine.ExportFormat?) -> Unit,
    onExportFormat: (com.example.engine.ExportFormat) -> Unit,
    onExportZip: () -> Unit,
    onExportReport: () -> Unit,
    onSelectAnalyzerTab: (com.example.ui.AnalyzerTab) -> Unit,
    onSearchChange: (String) -> Unit
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                Surface(color = MaterialTheme.colorScheme.surface) {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                            titleContentColor = InkPrimary
                        ),
                        title = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = stringResource(R.string.app_name),
                                    style = MaterialTheme.typography.titleLarge,
                                    color = InkPrimary
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = NavyElevated,
                                    border = BorderStroke(1.dp, HairlineBorder)
                                ) {
                                    Text(
                                        text = if (uiState.activeDestination == PrimaryDestination.METADATA_DUMPER)
                                            "DUMPER" else "ANALYZER",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = if (uiState.activeDestination == PrimaryDestination.METADATA_DUMPER)
                                            ElectricBlueBright else IrisVioletBright,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        },
                        actions = {
                            IconButton(
                                onClick = onOpenSettings,
                                modifier = Modifier.testTag("settings_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Settings,
                                    contentDescription = stringResource(R.string.settings_content_desc),
                                    tint = InkSecondary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    )
                    HorizontalDivider(color = HairlineBorder, thickness = 1.dp, modifier = Modifier.align(Alignment.BottomCenter))
                }
            },
            bottomBar = {
                if (!useRail) {
                    Surface(color = MaterialTheme.colorScheme.surface) {
                        HorizontalDivider(color = HairlineBorder, thickness = 1.dp)
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                            tonalElevation = 0.dp
                        ) {
                            NavigationBarItem(
                                selected = uiState.activeDestination == PrimaryDestination.METADATA_DUMPER,
                                onClick = { onSelectDestination(PrimaryDestination.METADATA_DUMPER) },
                                icon = {
                                    Icon(
                                        imageVector = if (uiState.activeDestination == PrimaryDestination.METADATA_DUMPER)
                                            Icons.Rounded.Code else Icons.Outlined.Code,
                                        contentDescription = stringResource(R.string.nav_dumper)
                                    )
                                },
                                label = { Text(stringResource(R.string.nav_dumper)) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = ElectricBlueBright,
                                    selectedTextColor = ElectricBlueBright,
                                    indicatorColor = ElectricBlueContainer,
                                    unselectedIconColor = InkSecondary,
                                    unselectedTextColor = InkSecondary
                                ),
                                modifier = Modifier.testTag("nav_dumper")
                            )
                            NavigationBarItem(
                                selected = uiState.activeDestination == PrimaryDestination.STATIC_ANALYZER,
                                onClick = { onSelectDestination(PrimaryDestination.STATIC_ANALYZER) },
                                icon = {
                                    Icon(
                                        imageVector = if (uiState.activeDestination == PrimaryDestination.STATIC_ANALYZER)
                                            Icons.Rounded.Analytics else Icons.Outlined.Analytics,
                                        contentDescription = stringResource(R.string.nav_analyzer)
                                    )
                                },
                                label = { Text(stringResource(R.string.nav_analyzer)) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = IrisVioletBright,
                                    selectedTextColor = IrisVioletBright,
                                    indicatorColor = ElectricBlueContainer,
                                    unselectedIconColor = InkSecondary,
                                    unselectedTextColor = InkSecondary
                                ),
                                modifier = Modifier.testTag("nav_analyzer")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        Spacer(modifier = Modifier.weight(1f))
                        NavigationRailItem(
                            selected = uiState.activeDestination == PrimaryDestination.METADATA_DUMPER,
                            onClick = { onSelectDestination(PrimaryDestination.METADATA_DUMPER) },
                            icon = {
                                Icon(
                                    imageVector = if (uiState.activeDestination == PrimaryDestination.METADATA_DUMPER)
                                        Icons.Rounded.Code else Icons.Outlined.Code,
                                    contentDescription = stringResource(R.string.nav_dumper)
                                )
                            },
                            label = { Text(stringResource(R.string.nav_dumper_short)) },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = ElectricBlueBright,
                                selectedTextColor = ElectricBlueBright,
                                indicatorColor = ElectricBlueContainer,
                                unselectedIconColor = InkSecondary,
                                unselectedTextColor = InkSecondary
                            ),
                            modifier = Modifier.testTag("nav_dumper")
                        )
                        NavigationRailItem(
                            selected = uiState.activeDestination == PrimaryDestination.STATIC_ANALYZER,
                            onClick = { onSelectDestination(PrimaryDestination.STATIC_ANALYZER) },
                            icon = {
                                Icon(
                                    imageVector = if (uiState.activeDestination == PrimaryDestination.STATIC_ANALYZER)
                                        Icons.Rounded.Analytics else Icons.Outlined.Analytics,
                                    contentDescription = stringResource(R.string.nav_analyzer)
                                )
                            },
                            label = { Text(stringResource(R.string.nav_analyzer_short)) },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = IrisVioletBright,
                                selectedTextColor = IrisVioletBright,
                                indicatorColor = ElectricBlueContainer,
                                unselectedIconColor = InkSecondary,
                                unselectedTextColor = InkSecondary
                            ),
                            modifier = Modifier.testTag("nav_analyzer")
                        )
                        Spacer(modifier = Modifier.weight(1f))
                    }
                    VerticalDivider(color = HairlineBorder, thickness = 1.dp)
                }

                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    AnimatedContent(
                        targetState = uiState.activeDestination,
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        label = "destination_transition"
                    ) { dest ->
                        when (dest) {
                            PrimaryDestination.METADATA_DUMPER -> {
                                MetadataDumperScreen(
                                    uiState = uiState,
                                    onPickBinary = onPickBinary,
                                    onPickMetadata = onPickMetadata,
                                    onRemoveBinary = onRemoveBinary,
                                    onRemoveMetadata = onRemoveMetadata,
                                    onStartDump = onStartDump,
                                    onCancelDump = onCancelDump,
                                    onDismissError = onDismissError,
                                    onPreviewFormat = onPreviewFormat,
                                    onExportFormat = onExportFormat,
                                    onExportZip = onExportZip,
                                    onOpenAnalyzer = { onSelectDestination(PrimaryDestination.STATIC_ANALYZER) }
                                )
                            }

                            PrimaryDestination.STATIC_ANALYZER -> {
                                StaticAnalyzerScreen(
                                    uiState = uiState,
                                    onSelectTab = onSelectAnalyzerTab,
                                    onSearchChange = onSearchChange,
                                    onPickBinary = onPickBinary,
                                    onPickMetadata = onPickMetadata,
                                    onRunAnalysis = onStartDump,
                                    onExportReport = onExportReport,
                                    onDismissError = onDismissError
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
