package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.engine.AnalysisCancelledException
import com.example.engine.AnalysisEngine
import com.example.engine.AnalysisProgress
import com.example.engine.AnalysisRepository
import com.example.engine.AppSettings
import com.example.engine.BinaryParseException
import com.example.engine.CombinedAnalysisSession
import com.example.engine.EngineBackend
import com.example.engine.ExportFormat
import com.example.engine.ExportFormatter
import com.example.engine.FileRole
import com.example.engine.ImportedFileInfo
import com.example.engine.NativeEngineBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean

enum class PrimaryDestination {
    METADATA_DUMPER,
    STATIC_ANALYZER
}

enum class AnalyzerTab(val label: String) {
    OVERVIEW("Overview"),
    SEGMENTS("Segments"),
    SECTIONS("Sections"),
    SYMBOLS("Symbols"),
    CLASSES("Classes"),
    WARNINGS("Diagnostics")
}

data class ToolkitUiState(
    val activeDestination: PrimaryDestination = PrimaryDestination.METADATA_DUMPER,
    val activeBackend: EngineBackend = NativeEngineBridge.activeBackend(),
    val nativeUnavailableReason: String? = NativeEngineBridge.unavailableReason,
    val binaryInfo: ImportedFileInfo? = null,
    val metadataInfo: ImportedFileInfo? = null,
    val isImportingBinary: Boolean = false,
    val isImportingMetadata: Boolean = false,
    val isAnalyzing: Boolean = false,
    val progress: AnalysisProgress? = null,
    val errorTitle: String? = null,
    val errorDetail: String? = null,
    val session: CombinedAnalysisSession? = null,
    val previewFormat: ExportFormat? = null,
    val analyzerTab: AnalyzerTab = AnalyzerTab.OVERVIEW,
    val analyzerSearchQuery: String = "",
    val settings: AppSettings = AppSettings(),
    val showSettingsDialog: Boolean = false
)

class ToolkitViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = AnalysisRepository(application.applicationContext)

    private val _uiState = MutableStateFlow(ToolkitUiState())
    val uiState: StateFlow<ToolkitUiState> = _uiState.asStateFlow()

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    private var binaryBytes: ByteArray? = null
    private var metadataBytes: ByteArray? = null
    private var activeJob: Job? = null
    private val cancelFlag = AtomicBoolean(false)

    private var pendingExportBytes: ByteArray? = null
    private var pendingExportName: String? = null

    fun selectDestination(dest: PrimaryDestination) {
        _uiState.update { it.copy(activeDestination = dest) }
    }

    fun selectAnalyzerTab(tab: AnalyzerTab) {
        _uiState.update { it.copy(analyzerTab = tab) }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(analyzerSearchQuery = query) }
    }

    fun toggleSettingsDialog(show: Boolean) {
        _uiState.update { it.copy(showSettingsDialog = show) }
    }

    fun updateSettings(newSettings: AppSettings) {
        _uiState.update { it.copy(settings = newSettings) }
        val existing = _uiState.value.session
        if (existing != null) {
            val refreshedExports = ExportFormatter.generateAll(
                existing.metadataAnalysis,
                existing.elfAnalysis,
                newSettings
            )
            _uiState.update { it.copy(session = existing.copy(exportArtifacts = refreshedExports)) }
        }
    }

    fun clearError() {
        _uiState.update { it.copy(errorTitle = null, errorDetail = null) }
    }

    fun togglePreviewFormat(format: ExportFormat?) {
        _uiState.update { current ->
            val next = if (current.previewFormat == format) null else format
            current.copy(previewFormat = next)
        }
    }

    fun importBinary(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isImportingBinary = true, errorTitle = null, errorDetail = null) }
            try {
                val (info, bytes) = repository.importFile(uri, FileRole.ELF_BINARY)
                binaryBytes = bytes
                _uiState.update { it.copy(binaryInfo = info, isImportingBinary = false) }
                _snackbarEvents.tryEmit(
                    if (info.isValid) "Imported ${info.displayName}"
                    else "Warning: ${info.validationNote}"
                )
            } catch (e: BinaryParseException) {
                _uiState.update {
                    it.copy(
                        isImportingBinary = false,
                        errorTitle = e.message,
                        errorDetail = e.detail
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isImportingBinary = false,
                        errorTitle = "Failed to import binary file",
                        errorDetail = e.message ?: "Unexpected read error."
                    )
                }
            }
        }
    }

    fun importMetadata(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isImportingMetadata = true, errorTitle = null, errorDetail = null) }
            try {
                val (info, bytes) = repository.importFile(uri, FileRole.METADATA)
                metadataBytes = bytes
                _uiState.update { it.copy(metadataInfo = info, isImportingMetadata = false) }
                _snackbarEvents.tryEmit(
                    if (info.isValid) "Imported ${info.displayName}"
                    else "Warning: ${info.validationNote}"
                )
            } catch (e: BinaryParseException) {
                _uiState.update {
                    it.copy(
                        isImportingMetadata = false,
                        errorTitle = e.message,
                        errorDetail = e.detail
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isImportingMetadata = false,
                        errorTitle = "Failed to import metadata file",
                        errorDetail = e.message ?: "Unexpected read error."
                    )
                }
            }
        }
    }

    fun removeBinary() {
        binaryBytes = null
        _uiState.update { it.copy(binaryInfo = null, errorTitle = null, errorDetail = null) }
    }

    fun removeMetadata() {
        metadataBytes = null
        _uiState.update { it.copy(metadataInfo = null, errorTitle = null, errorDetail = null) }
    }

    fun startAnalysis(targetTabAfterFinish: PrimaryDestination? = null) {
        val current = _uiState.value
        if (binaryBytes == null && metadataBytes == null) {
            _uiState.update {
                it.copy(
                    errorTitle = "No input files selected",
                    errorDetail = "Import libil2cpp.so, global-metadata.dat, or both to start analysis."
                )
            }
            return
        }

        activeJob?.cancel()
        cancelFlag.set(false)
        val binCopy = binaryBytes
        val metaCopy = metadataBytes
        val binInfo = current.binaryInfo
        val metaInfo = current.metadataInfo
        val settings = current.settings

        activeJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isAnalyzing = true,
                    errorTitle = null,
                    errorDetail = null,
                    progress = AnalysisProgress("Starting engine", "Validating imported files", 0.04f)
                )
            }
            try {
                val result = withContext(Dispatchers.Default) {
                    AnalysisEngine.runCombinedAnalysis(
                        binaryBytes = binCopy,
                        binaryInfo = binInfo,
                        metadataBytes = metaCopy,
                        metadataInfo = metaInfo,
                        settings = settings,
                        isCancelled = { cancelFlag.get() },
                        onProgress = { p ->
                            _uiState.update { it.copy(progress = p) }
                        }
                    )
                }
                _uiState.update {
                    it.copy(
                        isAnalyzing = false,
                        progress = null,
                        session = result,
                        previewFormat = if (result.exportArtifacts.containsKey(ExportFormat.DUMP_CS)) ExportFormat.DUMP_CS else null,
                        activeDestination = targetTabAfterFinish ?: it.activeDestination
                    )
                }
                _snackbarEvents.tryEmit("Analysis finished in ${result.durationMillis} ms")
            } catch (e: AnalysisCancelledException) {
                _uiState.update {
                    it.copy(
                        isAnalyzing = false,
                        progress = null,
                        errorTitle = "Analysis cancelled",
                        errorDetail = e.message
                    )
                }
            } catch (e: BinaryParseException) {
                _uiState.update {
                    it.copy(
                        isAnalyzing = false,
                        progress = null,
                        errorTitle = e.message,
                        errorDetail = e.detail
                    )
                }
            } catch (e: OutOfMemoryError) {
                _uiState.update {
                    it.copy(
                        isAnalyzing = false,
                        progress = null,
                        errorTitle = "Out of memory while parsing input",
                        errorDetail = "Try analyzing one file at a time or reducing Max Symbols / String Literals in Settings."
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isAnalyzing = false,
                        progress = null,
                        errorTitle = "Analysis failed safely",
                        errorDetail = e.message ?: "Unexpected error while parsing input."
                    )
                }
            }
        }
    }

    fun cancelAnalysis() {
        cancelFlag.set(true)
        if (NativeEngineBridge.isAvailable) {
            runCatching { NativeEngineBridge.nativeCancel() }
        }
        activeJob?.cancel()
        _uiState.update { it.copy(isAnalyzing = false, progress = null) }
        _snackbarEvents.tryEmit("Analysis cancelled")
    }

    fun prepareExport(format: ExportFormat): Pair<String, String>? {
        val artifact = _uiState.value.session?.exportArtifacts?.get(format) ?: return null
        pendingExportBytes = artifact.content.toByteArray(StandardCharsets.UTF_8)
        pendingExportName = format.fileName
        return format.fileName to format.mimeType
    }

    fun prepareZipBundle(): Pair<String, String>? {
        val artifacts = _uiState.value.session?.exportArtifacts ?: return null
        if (artifacts.isEmpty()) return null
        pendingExportBytes = ExportFormatter.buildZipBundle(artifacts)
        pendingExportName = "il2cpp_toolkit_dump.zip"
        return "il2cpp_toolkit_dump.zip" to "application/zip"
    }

    fun prepareStaticReportExport(): Pair<String, String>? {
        val session = _uiState.value.session ?: return null
        val json = ExportFormatter.buildStaticAnalysisReportJson(session)
        pendingExportBytes = json.toByteArray(StandardCharsets.UTF_8)
        pendingExportName = "static_analysis_report.json"
        return "static_analysis_report.json" to "application/json"
    }

    fun writePendingExport(uri: Uri) {
        val bytes = pendingExportBytes ?: return
        val name = pendingExportName ?: "export"
        viewModelScope.launch {
            try {
                repository.writeBytesToUri(uri, bytes)
                _snackbarEvents.tryEmit("Saved $name")
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        errorTitle = "Failed to export $name",
                        errorDetail = e.message ?: "Document provider denied write access."
                    )
                }
            } finally {
                pendingExportBytes = null
                pendingExportName = null
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        cancelFlag.set(true)
        activeJob?.cancel()
        repository.cleanupTempFiles()
    }
}
