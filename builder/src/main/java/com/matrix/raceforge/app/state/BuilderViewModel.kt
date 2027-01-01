package com.matrix.raceforge.app.state

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.matrix.raceforge.app.data.BuilderWorkspaceStore
import com.matrix.raceforge.app.data.GpuPrefsStore
import com.matrix.raceforge.app.data.SavedMrfRecord
import com.matrix.raceforge.app.render.PendingGpuBakeRequest
import com.matrix.raceforge.app.render.ViewportState
import com.matrix.raceforge.core.analyzer.CpuMeshAnalyzer
import com.matrix.raceforge.core.codec.MrfBinaryCodec
import com.matrix.raceforge.core.converter.LegacyRecipeConverter
import com.matrix.raceforge.core.gpu.GpuPipelineConfig
import com.matrix.raceforge.core.gpu.GpuShadingMode
import com.matrix.raceforge.core.gpu.GpuTelemetry
import com.matrix.raceforge.core.importer.CpuAssetImporters
import com.matrix.raceforge.core.model.MrfAsset
import com.matrix.raceforge.core.model.MrfAssetKind
import com.matrix.raceforge.core.model.MrfTexture
import com.matrix.raceforge.core.model.MrfValidationReport
import com.matrix.raceforge.core.texture.MrfTextureProcessor
import com.matrix.raceforge.core.world.CpuTexturePreset
import com.matrix.raceforge.core.world.MrfBuilders
import com.matrix.raceforge.core.world.PropArchetype
import com.matrix.raceforge.core.world.VehicleBuildParams
import com.matrix.raceforge.core.world.WorldBuildParams
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicReference

enum class StudioTab(val label: String) {
    WORLD("World"),
    VEHICLE("Vehicle"),
    PROP("Props"),
    TEXTURE("Textures"),
    IMPORT("Import"),
    LEGACY("Legacy"),
    EXPORT("Export")
}

data class BuilderUiState(
    val activeTab: StudioTab = StudioTab.WORLD,
    val activeAsset: MrfAsset? = null,
    val report: MrfValidationReport? = null,
    val activeTexture: MrfTexture? = null,
    val normalPreview: MrfTexture? = null,
    val library: List<SavedMrfRecord> = emptyList(),
    val selectedPackFilenames: Set<String> = emptySet(),
    val worldParams: WorldBuildParams = WorldBuildParams(),
    val vehicleParams: VehicleBuildParams = VehicleBuildParams(),
    val propArchetype: PropArchetype = PropArchetype.PINE_TREE,
    val propScale: Float = 1.0f,
    val texturePreset: CpuTexturePreset = CpuTexturePreset.ASPHALT,
    val importKind: MrfAssetKind = MrfAssetKind.ENV_PROP,
    val legacyFixes: List<String> = emptyList(),
    val gpuConfig: GpuPipelineConfig = GpuPipelineConfig(),
    val gpuTelemetry: GpuTelemetry = GpuTelemetry(),
    val gpuDrawerExpanded: Boolean = false,
    val lastGpuBakeLabel: String? = null,
    val busyMessage: String? = null,
    val statusBanner: String? = null,
    val errorBanner: String? = null,
    val pendingExportBytes: ByteArray? = null,
    val pendingExportFilename: String? = null
)

class BuilderViewModel(application: Application) : AndroidViewModel(application) {
    private val store = BuilderWorkspaceStore(application)
    private val gpuPrefs = GpuPrefsStore(application)
    private val _state = MutableStateFlow(BuilderUiState())
    val state: StateFlow<BuilderUiState> = _state.asStateFlow()

    val viewportStateRef = AtomicReference(ViewportState())
    val bakeRequestRef = AtomicReference<PendingGpuBakeRequest?>(null)
    private var viewportRevision = 0
    private var activeJob: Job? = null

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val savedGpu = runCatching { gpuPrefs.load() }.getOrDefault(GpuPipelineConfig())
            _state.update {
                syncViewport(it.activeAsset, savedGpu, bumpRev = false)
                it.copy(gpuConfig = savedGpu)
            }
        }
        refreshLibrary()
        rebuildWorld()
        synthesizeTexture(CpuTexturePreset.ASPHALT)
    }

    fun selectTab(tab: StudioTab) {
        _state.update { it.copy(activeTab = tab, errorBanner = null) }
    }

    fun toggleGpuDrawer() {
        _state.update { it.copy(gpuDrawerExpanded = !it.gpuDrawerExpanded) }
    }

    fun setShadingMode(mode: GpuShadingMode) {
        updateGpuConfig(_state.value.gpuConfig.copy(shadingMode = mode))
    }

    fun toggleGrid() {
        val cfg = _state.value.gpuConfig
        updateGpuConfig(cfg.copy(showGrid = !cfg.showGrid))
    }

    fun toggleSockets() {
        val cfg = _state.value.gpuConfig
        updateGpuConfig(cfg.copy(showSockets = !cfg.showSockets))
    }

    fun toggleTelemetry() {
        val cfg = _state.value.gpuConfig
        updateGpuConfig(cfg.copy(showTelemetry = !cfg.showTelemetry))
    }

    fun updateGpuConfig(next: GpuPipelineConfig) {
        val clamped = next.copy(
            renderScale = next.renderScale.coerceIn(0.5f, 1.0f),
            scatterInstances = next.scatterInstances.coerceIn(0, 500)
        )
        _state.update {
            syncViewport(it.activeAsset, clamped, bumpRev = false)
            it.copy(gpuConfig = clamped)
        }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { gpuPrefs.save(clamped) }
        }
    }

    fun onGpuTelemetry(sample: GpuTelemetry) {
        _state.update { it.copy(gpuTelemetry = sample) }
    }

    fun requestGpuTextureBake(preset: CpuTexturePreset = _state.value.texturePreset) {
        val res = _state.value.gpuConfig.bakeResolution
        _state.update {
            it.copy(
                texturePreset = preset,
                busyMessage = "Baking ${preset.label} ${res}x${res} PBR pair on GPU...",
                errorBanner = null
            )
        }
        bakeRequestRef.set(PendingGpuBakeRequest(preset = preset, resolution = res))
    }

    fun onGpuTextureBaked(albedo: MrfTexture, normal: MrfTexture, actualRes: Int, elapsedMs: Float) {
        val timing = String.format("%.1f ms", elapsedMs)
        _state.update {
            it.copy(
                busyMessage = null,
                activeTexture = albedo,
                normalPreview = normal,
                lastGpuBakeLabel = "GPU ${actualRes}x${actualRes} ($timing)",
                statusBanner = "Baked ${it.texturePreset.label} ${actualRes}x${actualRes} Albedo + Sobel Normal on GPU in $timing"
            )
        }
    }

    fun updateWorldParams(params: WorldBuildParams) {
        _state.update { it.copy(worldParams = params) }
    }

    fun rebuildWorld() = runCpuJob("Building watertight world mesh on CPU...") {
        val params = _state.value.worldParams
        val world = MrfBuilders.buildWorld(params)
        val report = CpuMeshAnalyzer.validate(world)
        publishAsset(world, report, "Built '${world.name}' (${world.totalTriangles} tris)")
    }

    fun updateVehicleParams(params: VehicleBuildParams) {
        _state.update { it.copy(vehicleParams = params) }
    }

    fun rebuildVehicle() = runCpuJob("Building grounded vehicle rig on CPU...") {
        val params = _state.value.vehicleParams
        val car = MrfBuilders.buildVehicle(params)
        val report = CpuMeshAnalyzer.validate(car)
        publishAsset(car, report, "Built '${car.name}' with 4 grounded wheel sockets")
    }

    fun updatePropSelection(archetype: PropArchetype, scale: Float) {
        _state.update { it.copy(propArchetype = archetype, propScale = scale) }
    }

    fun rebuildProp() = runCpuJob("Building prop mesh on CPU...") {
        val st = _state.value
        val prop = MrfBuilders.buildProp(
            id = "prop_${st.propArchetype.key}",
            name = st.propArchetype.label,
            archetype = st.propArchetype,
            scale = st.propScale
        )
        val report = CpuMeshAnalyzer.validate(prop)
        publishAsset(prop, report, "Built '${prop.name}' (${prop.totalTriangles} tris)")
    }

    fun synthesizeTexture(preset: CpuTexturePreset) = runCpuJob("Synthesizing CPU texture + normal map...") {
        val tex = MrfBuilders.generateTexture(preset, size = 128)
        val nrm = MrfBuilders.buildNormalMapFromAlbedo(tex, strength = 2.2f)
        _state.update {
            it.copy(
                texturePreset = preset,
                activeTexture = tex,
                normalPreview = nrm,
                lastGpuBakeLabel = "CPU ${tex.width}x${tex.height}",
                statusBanner = "Generated ${preset.label} ${tex.width}x${tex.height} RGBA + normal map"
            )
        }
    }

    fun importTextureUri(uri: Uri) = runCpuJob("Decoding texture on CPU...") {
        val cr = getApplication<Application>().contentResolver
        val bytes = cr.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalArgumentException("Unable to read selected image.")
        val name = queryDisplayName(uri) ?: "imported_tex.png"
        val albedo = MrfTextureProcessor.decodeImageToMrfTexture(name, bytes, maxDim = 512)
        val normal = MrfTextureProcessor.deriveNormalMap(albedo, strength = 2.2f)
        _state.update {
            it.copy(
                activeTexture = albedo,
                normalPreview = normal,
                lastGpuBakeLabel = "Import ${albedo.width}x${albedo.height}",
                statusBanner = "Imported ${albedo.name} (${albedo.width}x${albedo.height}) on CPU"
            )
        }
    }

    fun setImportKind(kind: MrfAssetKind) {
        _state.update { it.copy(importKind = kind) }
    }

    fun importModelUri(uri: Uri) = runCpuJob("Scanning and repairing 3D asset on CPU...") {
        val cr = getApplication<Application>().contentResolver
        val bytes = cr.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalArgumentException("Unable to open selected 3D file.")
        val filename = queryDisplayName(uri) ?: "model.obj"
        val raw = CpuAssetImporters.importByExtension(filename, bytes, _state.value.importKind)
        val repaired = CpuMeshAnalyzer.analyzeAndRepair(raw)
        publishAsset(
            repaired.asset,
            repaired.report,
            "CPU analyzed '$filename': ${repaired.report.stats.triangleCount} tris, ${repaired.report.stats.degenerateRemoved} degenerate removed"
        )
    }

    fun importLegacyJsonUri(uri: Uri) = runCpuJob("Converting legacy maps.json to watertight .mrf...") {
        val cr = getApplication<Application>().contentResolver
        val text = cr.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: throw IllegalArgumentException("Unable to read legacy JSON file.")
        val converted = LegacyRecipeConverter.convertMapsJson(text).first()
        val report = CpuMeshAnalyzer.validate(converted.asset)
        _state.update { it.copy(legacyFixes = converted.fixesApplied) }
        publishAsset(
            converted.asset,
            report,
            "Converted legacy '${converted.sourceId}' into '${converted.asset.name}'"
        )
    }

    fun convertBuiltInLegacySample() = runCpuJob("Converting Harbor legacy sample...") {
        val sample = """
            {"schemaVersion":2,"maps":[{"id":"harbor_ref","displayName":"Harbor Ref","roadHalfWidth":9.5,"defaultSlopePct":18,"biome":"harbor","rawPts":[[0,-110],[120,-20],[60,110],[-90,80],[-110,-40]],"jump":{"launchStartT":0.45,"gapStartT":0.5,"gapEndT":0.55,"landEndT":0.6}}]}
        """.trimIndent()
        val converted = LegacyRecipeConverter.convertMapsJson(sample).first()
        val report = CpuMeshAnalyzer.validate(converted.asset)
        _state.update { it.copy(legacyFixes = converted.fixesApplied) }
        publishAsset(converted.asset, report, "Converted legacy sample with solid ramp abutment")
    }

    fun saveActiveToLibrary() = runCpuJob("Encoding .mrf binary and saving to library...") {
        val asset = _state.value.activeAsset ?: throw IllegalStateException("No active asset to save.")
        val record = store.saveAsset(asset)
        val records = store.listRecords()
        _state.update {
            it.copy(
                library = records,
                selectedPackFilenames = it.selectedPackFilenames + record.filename,
                statusBanner = "Saved ${record.filename} (${record.sizeBytes / 1024} KB, sha256:${record.sha256Short})"
            )
        }
    }

    fun loadFromLibrary(record: SavedMrfRecord) = runCpuJob("Loading ${record.filename}...") {
        val asset = store.loadAsset(record.filename) ?: throw IllegalStateException("Asset not found.")
        val report = CpuMeshAnalyzer.validate(asset)
        publishAsset(asset, report, "Loaded '${asset.name}' from library")
    }

    fun deleteFromLibrary(record: SavedMrfRecord) {
        viewModelScope.launch(Dispatchers.IO) {
            store.delete(record.filename)
            val records = store.listRecords()
            _state.update {
                it.copy(
                    library = records,
                    selectedPackFilenames = it.selectedPackFilenames - record.filename,
                    statusBanner = "Deleted ${record.filename}"
                )
            }
        }
    }

    fun togglePackSelection(filename: String) {
        _state.update {
            val next = if (filename in it.selectedPackFilenames) {
                it.selectedPackFilenames - filename
            } else {
                it.selectedPackFilenames + filename
            }
            it.copy(selectedPackFilenames = next)
        }
    }

    fun prepareSingleMrfExport() = runCpuJob("Packing .mrf binary...") {
        val asset = _state.value.activeAsset ?: throw IllegalStateException("No active asset.")
        val bytes = MrfBinaryCodec.encodeAsset(asset)
        val safeName = asset.id.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "asset" } + ".mrf"
        _state.update {
            it.copy(
                pendingExportBytes = bytes,
                pendingExportFilename = safeName,
                statusBanner = "Ready to export $safeName (${bytes.size / 1024} KB)"
            )
        }
    }

    fun preparePakExport() = runCpuJob("Bundling .mrf.pak archive...") {
        val selected = _state.value.selectedPackFilenames
        if (selected.isEmpty()) throw IllegalStateException("Select at least one saved .mrf asset to bundle.")
        val assets = selected.mapNotNull { store.loadAsset(it) }
        if (assets.isEmpty()) throw IllegalStateException("Selected library files could not be decoded.")
        val bytes = MrfBinaryCodec.encodePackage(
            packageId = "raceforge_pack_${assets.size}",
            displayName = "Matrix Raceforge Pack (${assets.size})",
            version = "1.0.0",
            assets = assets
        )
        val name = "matrix_bundle_${assets.size}.mrf.pak"
        _state.update {
            it.copy(
                pendingExportBytes = bytes,
                pendingExportFilename = name,
                statusBanner = "Ready to export $name (${bytes.size / 1024} KB)"
            )
        }
    }

    fun writePendingExportToUri(uri: Uri) {
        val bytes = _state.value.pendingExportBytes ?: return
        val name = _state.value.pendingExportFilename ?: "asset.mrf"
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(bytes)
                    out.flush()
                } ?: throw IllegalStateException("Cannot open destination document.")
            }.onSuccess {
                _state.update {
                    it.copy(
                        pendingExportBytes = null,
                        pendingExportFilename = null,
                        statusBanner = "Exported $name (${bytes.size / 1024} KB)"
                    )
                }
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        pendingExportBytes = null,
                        pendingExportFilename = null,
                        errorBanner = err.message ?: "Export failed."
                    )
                }
            }
        }
    }

    fun clearPendingExport() {
        _state.update { it.copy(pendingExportBytes = null, pendingExportFilename = null) }
    }

    fun cancelActiveJob() {
        activeJob?.cancel()
        bakeRequestRef.set(null)
        _state.update { it.copy(busyMessage = null, statusBanner = "Cancelled active operation") }
    }

    fun refreshLibrary() {
        viewModelScope.launch(Dispatchers.IO) {
            _state.update { it.copy(library = store.listRecords()) }
        }
    }

    private fun publishAsset(asset: MrfAsset, report: MrfValidationReport, message: String) {
        _state.update {
            syncViewport(asset, it.gpuConfig, bumpRev = true)
            it.copy(activeAsset = asset, report = report, statusBanner = message, errorBanner = null)
        }
    }

    private fun syncViewport(asset: MrfAsset?, gpuConfig: GpuPipelineConfig, bumpRev: Boolean) {
        if (bumpRev) viewportRevision++
        viewportStateRef.set(ViewportState(asset, viewportRevision, gpuConfig))
    }

    private fun runCpuJob(label: String, block: suspend () -> Unit) {
        activeJob?.cancel()
        activeJob = viewModelScope.launch(Dispatchers.Default) {
            _state.update { it.copy(busyMessage = label, errorBanner = null) }
            try {
                block()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                _state.update { it.copy(errorBanner = e.message ?: "CPU processing failed.") }
            } finally {
                _state.update { it.copy(busyMessage = null) }
            }
        }
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        getApplication<Application>().contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
        }
    }.getOrNull()
}
