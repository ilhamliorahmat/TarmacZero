package com.matrix.raceforge.app.state

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.matrix.raceforge.app.data.BuilderWorkspaceStore
import com.matrix.raceforge.app.data.GpuPrefsStore
import com.matrix.raceforge.app.data.SavedMrfRecord
import com.matrix.raceforge.app.data.SavedProjectRecord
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
import com.matrix.raceforge.core.model.MrfSocketKind
import com.matrix.raceforge.core.model.MrfTexture
import com.matrix.raceforge.core.model.MrfValidationReport
import com.matrix.raceforge.core.model.MrfVec3
import com.matrix.raceforge.core.modeler.ModelLoadMode
import com.matrix.raceforge.core.modeler.MrfPartMaterial
import com.matrix.raceforge.core.modeler.MrfPartTransform
import com.matrix.raceforge.core.modeler.MrfPrimitiveCompiler
import com.matrix.raceforge.core.modeler.MrfPrimitiveKind
import com.matrix.raceforge.core.modeler.MrfProjectCodec
import com.matrix.raceforge.core.modeler.MrfSceneDocument
import com.matrix.raceforge.core.modeler.MrfScenePart
import com.matrix.raceforge.core.modeler.MrfSceneSocket
import com.matrix.raceforge.core.modeler.MrfSceneTemplate
import com.matrix.raceforge.core.modeler.MrfSceneTemplates
import com.matrix.raceforge.core.modeler.MrfUndoHistory
import com.matrix.raceforge.core.texture.MrfTextureProcessor
import com.matrix.raceforge.core.world.CpuTexturePreset
import com.matrix.raceforge.core.world.HighlandMrfBuilder
import com.matrix.raceforge.core.world.MrfBuilders
import com.matrix.raceforge.core.world.MrfPropPlacementCodec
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
    MODELER("Modeler"),
    WORLD("World"),
    VEHICLE("Vehicle"),
    PROP("Props"),
    TEXTURE("Textures"),
    IMPORT("Import"),
    LEGACY("Legacy"),
    EXPORT("Export")
}

data class BuilderUiState(
    val activeTab: StudioTab = StudioTab.MODELER,
    val activeAsset: MrfAsset? = null,
    val activeLoadMode: ModelLoadMode = ModelLoadMode.LATEST,
    val activeCompatNotice: String? = null,
    val report: MrfValidationReport? = null,
    val sceneDoc: MrfSceneDocument = MrfSceneTemplates.create(MrfSceneTemplate.VEHICLE, "Custom GT-1"),
    val selectedPartId: String? = "chassis",
    val selectedSocketId: String? = "w_fl",
    val newModelName: String = "",
    val newModelTemplate: MrfSceneTemplate = MrfSceneTemplate.BLANK,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val projects: List<SavedProjectRecord> = emptyList(),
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
    val placementSummary: String? = null,
    val missingPropIds: List<String> = emptyList(),
    val pendingExportBytes: ByteArray? = null,
    val pendingExportFilename: String? = null
)

class BuilderViewModel(application: Application) : AndroidViewModel(application) {
    private val store = BuilderWorkspaceStore(application)
    private val gpuPrefs = GpuPrefsStore(application)
    private val undoHistory = MrfUndoHistory<MrfSceneDocument>(maxDepth = 60)
    private val _state = MutableStateFlow(BuilderUiState())
    val state: StateFlow<BuilderUiState> = _state.asStateFlow()

    val viewportStateRef = AtomicReference(ViewportState())
    val bakeRequestRef = AtomicReference<PendingGpuBakeRequest?>(null)
    private var viewportRevision = 0
    private var propLibraryRevision = 1
    private var propLibrary: Map<String, MrfAsset> = HighlandMrfBuilder.buildHighlandProps()
    private var activeJob: Job? = null
    private var pendingSliderUndoDoc: MrfSceneDocument? = null
    private var partSeq = 10
    private var socketSeq = 10

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val savedGpu = runCatching { gpuPrefs.load() }.getOrDefault(GpuPipelineConfig())
            _state.update {
                syncViewport(it.activeAsset, savedGpu, bumpRev = false)
                it.copy(gpuConfig = savedGpu)
            }
        }
        refreshLibrary()
        compileAndPublishScene(_state.value.sceneDoc, "Ready: '${_state.value.sceneDoc.name}' loaded in Modeler")
        synthesizeTexture(CpuTexturePreset.ASPHALT)
    }

    fun selectTab(tab: StudioTab) {
        _state.update { it.copy(activeTab = tab, errorBanner = null) }
        if (tab == StudioTab.MODELER) {
            compileAndPublishScene(_state.value.sceneDoc, null)
        }
    }

    // ---- Kitbash Modeler actions ----

    fun updateNewModelName(name: String) {
        _state.update { it.copy(newModelName = name.take(36)) }
    }

    fun selectNewModelTemplate(template: MrfSceneTemplate) {
        _state.update { it.copy(newModelTemplate = template) }
    }

    fun createNewModel() {
        val st = _state.value
        val existingIds = (st.projects.map { it.id } + st.library.map { it.id }).toSet()
        val chosenName = st.newModelName.trim().ifBlank { "${st.newModelTemplate.label} ${st.projects.size + 1}" }
        val doc = MrfSceneTemplates.create(st.newModelTemplate, chosenName, existingIds)
        undoHistory.clear()
        pendingSliderUndoDoc = null
        val firstPart = doc.parts.firstOrNull()?.id
        val firstSock = doc.sockets.firstOrNull()?.id
        _state.update {
            it.copy(
                activeTab = StudioTab.MODELER,
                sceneDoc = doc,
                selectedPartId = firstPart,
                selectedSocketId = firstSock,
                newModelName = "",
                activeLoadMode = ModelLoadMode.LATEST,
                activeCompatNotice = null,
                canUndo = false,
                canRedo = false
            )
        }
        compileAndPublishScene(doc, "Created new model '${doc.name}' (id: ${doc.id})")
    }

    fun renameActiveModel(name: String) {
        val clean = name.take(36)
        val cur = _state.value.sceneDoc
        if (cur.name == clean) return
        val next = cur.copy(name = clean)
        _state.update { it.copy(sceneDoc = next) }
        compileAndPublishScene(next, null)
    }

    fun setActiveModelKind(kind: MrfAssetKind) {
        mutateScene(recordUndo = true) { it.copy(kind = kind) }
        compileAndPublishScene(_state.value.sceneDoc, "Model type set to ${kind.label}")
    }

    fun selectPart(partId: String) {
        _state.update { it.copy(selectedPartId = partId) }
        compileAndPublishScene(_state.value.sceneDoc, null)
    }

    fun addPart(primitive: MrfPrimitiveKind) {
        val newId = "part_${++partSeq}"
        val part = MrfScenePart(
            id = newId,
            name = "${primitive.label} $partSeq",
            primitive = primitive,
            transform = MrfPartTransform(posX = 0f, posY = 0.6f, posZ = 0f, scaleX = 1.0f, scaleY = 1.0f, scaleZ = 1.0f),
            material = MrfPartMaterial(colorArgb = 0xFF94A3B8.toInt(), roughness = 0.48f, metallic = 0.25f)
        )
        mutateScene(recordUndo = true, selectPartId = newId) { doc ->
            doc.copy(parts = doc.parts + part)
        }
        compileAndPublishScene(_state.value.sceneDoc, "Added ${primitive.label} part")
    }

    fun duplicateSelectedPart() {
        val st = _state.value
        val src = st.sceneDoc.parts.firstOrNull { it.id == st.selectedPartId } ?: return
        val newId = "part_${++partSeq}"
        val copy = src.copy(
            id = newId,
            name = "${src.name} Copy",
            transform = src.transform.copy(posY = src.transform.posY + 0.35f)
        )
        mutateScene(recordUndo = true, selectPartId = newId) { doc ->
            doc.copy(parts = doc.parts + copy)
        }
        compileAndPublishScene(_state.value.sceneDoc, "Duplicated '${src.name}'")
    }

    fun deleteSelectedPart() {
        val st = _state.value
        val targetId = st.selectedPartId ?: return
        if (st.sceneDoc.parts.size <= 1) {
            _state.update { it.copy(errorBanner = "Keep at least one part in the model.") }
            return
        }
        val remaining = st.sceneDoc.parts.filterNot { it.id == targetId }
        mutateScene(recordUndo = true, selectPartId = remaining.firstOrNull()?.id) { doc ->
            doc.copy(parts = remaining)
        }
        compileAndPublishScene(_state.value.sceneDoc, "Removed part")
    }

    fun togglePartMirrorX() {
        val id = _state.value.selectedPartId ?: return
        mutateScene(recordUndo = true) { doc ->
            doc.copy(parts = doc.parts.map { if (it.id == id) it.copy(mirrorX = !it.mirrorX) else it })
        }
        compileAndPublishScene(_state.value.sceneDoc, "Toggled Mirror X")
    }

    fun togglePartVisibility() {
        val id = _state.value.selectedPartId ?: return
        mutateScene(recordUndo = true) { doc ->
            doc.copy(parts = doc.parts.map { if (it.id == id) it.copy(visible = !it.visible) else it })
        }
        compileAndPublishScene(_state.value.sceneDoc, null)
    }

    fun setSelectedPartPrimitive(primitive: MrfPrimitiveKind) {
        val id = _state.value.selectedPartId ?: return
        mutateScene(recordUndo = true) { doc ->
            doc.copy(parts = doc.parts.map { if (it.id == id) it.copy(primitive = primitive) else it })
        }
        compileAndPublishScene(_state.value.sceneDoc, "Changed shape to ${primitive.label}")
    }

    fun renameSelectedPart(name: String) {
        val id = _state.value.selectedPartId ?: return
        val clean = name.take(28)
        mutateScene(recordUndo = false) { doc ->
            doc.copy(parts = doc.parts.map { if (it.id == id) it.copy(name = clean) else it })
        }
    }

    fun beginPartDrag() {
        if (pendingSliderUndoDoc == null) {
            pendingSliderUndoDoc = _state.value.sceneDoc
        }
    }

    fun commitPartDrag() {
        val before = pendingSliderUndoDoc
        pendingSliderUndoDoc = null
        if (before != null && before != _state.value.sceneDoc) {
            undoHistory.record(before)
            _state.update { it.copy(canUndo = undoHistory.canUndo, canRedo = undoHistory.canRedo) }
        }
    }

    fun updateSelectedPartTransform(transform: MrfPartTransform) {
        val id = _state.value.selectedPartId ?: return
        beginPartDrag()
        mutateScene(recordUndo = false) { doc ->
            doc.copy(parts = doc.parts.map { if (it.id == id) it.copy(transform = transform) else it })
        }
        compileAndPublishScene(_state.value.sceneDoc, null)
    }

    fun updateSelectedPartMaterial(material: MrfPartMaterial, recordUndo: Boolean = false) {
        val id = _state.value.selectedPartId ?: return
        if (!recordUndo) beginPartDrag()
        mutateScene(recordUndo = recordUndo) { doc ->
            doc.copy(parts = doc.parts.map { if (it.id == id) it.copy(material = material) else it })
        }
        compileAndPublishScene(_state.value.sceneDoc, null)
    }

    fun addSocket(kind: MrfSocketKind) {
        val newId = "sock_${++socketSeq}"
        val s = MrfSceneSocket(
            id = newId,
            kind = kind,
            label = "${kind.label} $socketSeq",
            position = MrfVec3(0f, 0.4f, 0f)
        )
        mutateScene(recordUndo = true, selectSocketId = newId) { doc ->
            doc.copy(sockets = doc.sockets + s)
        }
        compileAndPublishScene(_state.value.sceneDoc, "Added ${kind.label} socket")
    }

    fun selectSocket(id: String) {
        _state.update { it.copy(selectedSocketId = id) }
    }

    fun updateSelectedSocketPosition(pos: MrfVec3) {
        val id = _state.value.selectedSocketId ?: return
        beginPartDrag()
        mutateScene(recordUndo = false) { doc ->
            doc.copy(sockets = doc.sockets.map { if (it.id == id) it.copy(position = pos) else it })
        }
        compileAndPublishScene(_state.value.sceneDoc, null)
    }

    fun deleteSelectedSocket() {
        val id = _state.value.selectedSocketId ?: return
        val remaining = _state.value.sceneDoc.sockets.filterNot { it.id == id }
        mutateScene(recordUndo = true, selectSocketId = remaining.firstOrNull()?.id) { doc ->
            doc.copy(sockets = remaining)
        }
        compileAndPublishScene(_state.value.sceneDoc, "Removed socket")
    }

    fun undoScene() {
        val prev = undoHistory.undo(_state.value.sceneDoc) ?: return
        val selPart = prev.parts.firstOrNull { it.id == _state.value.selectedPartId }?.id ?: prev.parts.firstOrNull()?.id
        val selSock = prev.sockets.firstOrNull { it.id == _state.value.selectedSocketId }?.id ?: prev.sockets.firstOrNull()?.id
        _state.update {
            it.copy(
                sceneDoc = prev,
                selectedPartId = selPart,
                selectedSocketId = selSock,
                canUndo = undoHistory.canUndo,
                canRedo = undoHistory.canRedo
            )
        }
        compileAndPublishScene(prev, "Undid last edit")
    }

    fun redoScene() {
        val next = undoHistory.redo(_state.value.sceneDoc) ?: return
        val selPart = next.parts.firstOrNull { it.id == _state.value.selectedPartId }?.id ?: next.parts.firstOrNull()?.id
        val selSock = next.sockets.firstOrNull { it.id == _state.value.selectedSocketId }?.id ?: next.sockets.firstOrNull()?.id
        _state.update {
            it.copy(
                sceneDoc = next,
                selectedPartId = selPart,
                selectedSocketId = selSock,
                canUndo = undoHistory.canUndo,
                canRedo = undoHistory.canRedo
            )
        }
        compileAndPublishScene(next, "Redid edit")
    }

    fun saveModelProjectAndMrf() = runCpuJob("Saving editable project + baking .mrf v1...") {
        val doc = _state.value.sceneDoc.copy(schemaVersion = MrfSceneDocument.CURRENT_SCHEMA_VERSION)
        val projRec = store.saveProject(doc)
        val cleanAsset = MrfPrimitiveCompiler.compileToAsset(doc, selectedPartId = null, highlightSelected = false)
        val mrfRec = store.saveAsset(cleanAsset)
        val report = CpuMeshAnalyzer.validate(cleanAsset)
        val projects = store.listProjects()
        val library = store.listRecords()
        _state.update {
            it.copy(
                sceneDoc = doc,
                projects = projects,
                library = library,
                selectedPackFilenames = it.selectedPackFilenames + mrfRec.filename,
                report = report,
                activeLoadMode = ModelLoadMode.LATEST,
                activeCompatNotice = null,
                statusBanner = "Saved ${projRec.filename} + ${mrfRec.filename} (${mrfRec.sizeBytes / 1024} KB)"
            )
        }
    }

    fun loadProject(record: SavedProjectRecord) = runCpuJob("Opening project ${record.filename}...") {
        val compat = store.loadProjectWithCompat(record.filename)
            ?: throw IllegalStateException("Project file not found.")
        val doc = compat.value
        undoHistory.clear()
        pendingSliderUndoDoc = null
        _state.update {
            it.copy(
                activeTab = StudioTab.MODELER,
                sceneDoc = doc,
                selectedPartId = doc.parts.firstOrNull()?.id,
                selectedSocketId = doc.sockets.firstOrNull()?.id,
                activeLoadMode = compat.loadMode,
                activeCompatNotice = compat.notice,
                canUndo = false,
                canRedo = false
            )
        }
        val msg = compat.notice ?: "Opened project '${doc.name}' (${doc.parts.size} parts)"
        compileAndPublishScene(doc, msg)
    }

    fun deleteProject(record: SavedProjectRecord) {
        viewModelScope.launch(Dispatchers.IO) {
            store.deleteProject(record.filename)
            _state.update {
                it.copy(
                    projects = store.listProjects(),
                    statusBanner = "Deleted project ${record.filename}"
                )
            }
        }
    }

    fun importProjectJsonUri(uri: Uri) = runCpuJob("Opening .mrfproj.json project...") {
        val text = getApplication<Application>().contentResolver.openInputStream(uri)?.use {
            it.readBytes().toString(Charsets.UTF_8)
        } ?: throw IllegalStateException("Unable to read project file.")
        val compat = MrfProjectCodec.decode(text)
        val doc = compat.value
        undoHistory.clear()
        _state.update {
            it.copy(
                activeTab = StudioTab.MODELER,
                sceneDoc = doc,
                selectedPartId = doc.parts.firstOrNull()?.id,
                selectedSocketId = doc.sockets.firstOrNull()?.id,
                activeLoadMode = compat.loadMode,
                activeCompatNotice = compat.notice,
                canUndo = false,
                canRedo = false
            )
        }
        compileAndPublishScene(doc, compat.notice ?: "Imported project '${doc.name}'")
    }

    private fun mutateScene(
        recordUndo: Boolean,
        selectPartId: String? = _state.value.selectedPartId,
        selectSocketId: String? = _state.value.selectedSocketId,
        transform: (MrfSceneDocument) -> MrfSceneDocument
    ) {
        _state.update { st ->
            if (recordUndo) undoHistory.record(st.sceneDoc)
            val next = transform(st.sceneDoc)
            st.copy(
                sceneDoc = next,
                selectedPartId = selectPartId,
                selectedSocketId = selectSocketId,
                canUndo = undoHistory.canUndo,
                canRedo = undoHistory.canRedo
            )
        }
    }

    private fun compileAndPublishScene(doc: MrfSceneDocument, statusMsg: String?) {
        val selected = _state.value.selectedPartId
        val previewAsset = MrfPrimitiveCompiler.compileToAsset(
            doc = doc,
            selectedPartId = selected,
            highlightSelected = true
        )
        val report = CpuMeshAnalyzer.validate(previewAsset)
        _state.update {
            syncViewport(previewAsset, it.gpuConfig, bumpRev = true)
            it.copy(
                activeAsset = previewAsset,
                report = report,
                statusBanner = statusMsg ?: it.statusBanner,
                errorBanner = null
            )
        }
    }

    // ---- GPU Pipeline actions ----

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

    // ---- Existing Parametric / Import / Legacy / Export actions ----

    fun updateWorldParams(params: WorldBuildParams) {
        _state.update { it.copy(worldParams = params) }
    }

    fun rebuildWorld() = runCpuJob("Building watertight world mesh on CPU...") {
        val params = _state.value.worldParams
        val world = MrfBuilders.buildWorld(params)
        val report = CpuMeshAnalyzer.validate(world)
        publishAsset(world, report, "Built '${world.name}' (${world.totalTriangles} tris)", ModelLoadMode.LATEST, null)
    }

    fun loadHighlandWorldAndProps() = runCpuJob("Building Highland (.mrf) + separated props...") {
        val builtInProps = HighlandMrfBuilder.buildHighlandProps()
        val merged = LinkedHashMap<String, MrfAsset>(builtInProps)
        merged.putAll(loadSavedPropOverrides())
        propLibrary = merged
        propLibraryRevision++

        val world = HighlandMrfBuilder.buildHighlandWorld()
        val report = CpuMeshAnalyzer.validate(world)
        val placements = MrfPropPlacementCodec.decode(world.metadataJson)
        val resolved = MrfPropPlacementCodec.resolve(placements, propLibrary)
        val summary = "${placements.size} placements across ${resolved.resolved.size} prop IDs (zero baked props)"
        publishAsset(
            world,
            report,
            "Loaded Highland (.mrf): $summary",
            ModelLoadMode.LATEST,
            null
        )
    }

    fun saveHighlandBundle() = runCpuJob("Saving Highland map + 3 separated prop .mrf files...") {
        val builtInProps = HighlandMrfBuilder.buildHighlandProps()
        val world = HighlandMrfBuilder.buildHighlandWorld()
        val savedNames = LinkedHashSet<String>()
        savedNames.add(store.saveAsset(world).filename)
        for (prop in builtInProps.values) {
            savedNames.add(store.saveAsset(prop).filename)
        }
        reloadPropLibrarySync()
        val records = store.listRecords()
        val report = CpuMeshAnalyzer.validate(world)
        _state.update {
            syncViewport(world, it.gpuConfig, bumpRev = true)
            it.copy(
                activeAsset = world,
                report = report,
                library = records,
                selectedPackFilenames = it.selectedPackFilenames + savedNames,
                placementSummary = computePlacementSummary(world).first,
                missingPropIds = computePlacementSummary(world).second,
                statusBanner = "Saved Highland map + 3 separated props (${savedNames.size} files selected for .mrf.pak)"
            )
        }
    }

    fun updateVehicleParams(params: VehicleBuildParams) {
        _state.update { it.copy(vehicleParams = params) }
    }

    fun rebuildVehicle() = runCpuJob("Building grounded vehicle rig on CPU...") {
        val params = _state.value.vehicleParams
        val car = MrfBuilders.buildVehicle(params)
        val report = CpuMeshAnalyzer.validate(car)
        publishAsset(car, report, "Built '${car.name}' with 4 grounded wheel sockets", ModelLoadMode.LATEST, null)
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
        publishAsset(prop, report, "Built '${prop.name}' (${prop.totalTriangles} tris)", ModelLoadMode.LATEST, null)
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
            "CPU analyzed '$filename': ${repaired.report.stats.triangleCount} tris, ${repaired.report.stats.degenerateRemoved} degenerate removed",
            ModelLoadMode.LATEST,
            null
        )
    }

    fun importLegacyJsonUri(uri: Uri) = runCpuJob("Converting legacy maps.json in Legacy mode...") {
        val cr = getApplication<Application>().contentResolver
        val text = cr.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: throw IllegalArgumentException("Unable to read legacy JSON file.")
        val compat = MrfProjectCodec.loadLegacyRecipeWithCompat(text)
        val fixes = LegacyRecipeConverter.convertMapsJson(text).first().fixesApplied
        val report = CpuMeshAnalyzer.validate(compat.value)
        _state.update { it.copy(legacyFixes = fixes) }
        publishAsset(
            compat.value,
            report,
            compat.notice ?: "Converted legacy recipe '${compat.value.name}'",
            ModelLoadMode.LEGACY,
            compat.notice
        )
    }

    fun convertBuiltInLegacySample() = runCpuJob("Converting Harbor legacy sample...") {
        val sample = """
            {"schemaVersion":2,"maps":[{"id":"harbor_ref","displayName":"Harbor Ref","roadHalfWidth":9.5,"defaultSlopePct":18,"biome":"harbor","rawPts":[[0,-110],[120,-20],[60,110],[-90,80],[-110,-40]],"jump":{"launchStartT":0.45,"gapStartT":0.5,"gapEndT":0.55,"landEndT":0.6}}]}
        """.trimIndent()
        val compat = MrfProjectCodec.loadLegacyRecipeWithCompat(sample)
        val fixes = LegacyRecipeConverter.convertMapsJson(sample).first().fixesApplied
        val report = CpuMeshAnalyzer.validate(compat.value)
        _state.update { it.copy(legacyFixes = fixes) }
        publishAsset(
            compat.value,
            report,
            "Converted legacy Harbor sample in Legacy mode",
            ModelLoadMode.LEGACY,
            compat.notice
        )
    }

    fun saveActiveToLibrary() = runCpuJob("Encoding .mrf binary and saving to library...") {
        val asset = if (_state.value.activeTab == StudioTab.MODELER) {
            MrfPrimitiveCompiler.compileToAsset(_state.value.sceneDoc, selectedPartId = null, highlightSelected = false)
        } else {
            _state.value.activeAsset
        } ?: throw IllegalStateException("No active asset to save.")
        val record = store.saveAsset(asset)
        if (asset.kind == MrfAssetKind.ENV_PROP) {
            reloadPropLibrarySync()
        }
        val records = store.listRecords()
        _state.update {
            if (asset.kind == MrfAssetKind.ENV_PROP) {
                syncViewport(it.activeAsset, it.gpuConfig, bumpRev = false)
            }
            val (summary, missing) = computePlacementSummary(it.activeAsset)
            it.copy(
                library = records,
                selectedPackFilenames = it.selectedPackFilenames + record.filename,
                activeLoadMode = ModelLoadMode.LATEST,
                activeCompatNotice = null,
                placementSummary = summary,
                missingPropIds = missing,
                statusBanner = "Saved ${record.filename} (${record.sizeBytes / 1024} KB, sha256:${record.sha256Short})"
            )
        }
    }

    fun loadFromLibrary(record: SavedMrfRecord) = runCpuJob("Loading ${record.filename}...") {
        val compat = store.loadAssetWithCompat(record.filename) ?: throw IllegalStateException("Asset not found.")
        val report = CpuMeshAnalyzer.validate(compat.value)
        publishAsset(
            compat.value,
            report,
            compat.notice ?: "Loaded '${compat.value.name}' from library",
            compat.loadMode,
            compat.notice
        )
    }

    fun deleteFromLibrary(record: SavedMrfRecord) {
        viewModelScope.launch(Dispatchers.IO) {
            store.delete(record.filename)
            if (record.kind == MrfAssetKind.ENV_PROP) {
                reloadPropLibrarySync()
            }
            val records = store.listRecords()
            _state.update {
                if (record.kind == MrfAssetKind.ENV_PROP) {
                    syncViewport(it.activeAsset, it.gpuConfig, bumpRev = false)
                }
                val (summary, missing) = computePlacementSummary(it.activeAsset)
                it.copy(
                    library = records,
                    selectedPackFilenames = it.selectedPackFilenames - record.filename,
                    placementSummary = summary,
                    missingPropIds = missing,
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
        val asset = if (_state.value.activeTab == StudioTab.MODELER) {
            MrfPrimitiveCompiler.compileToAsset(_state.value.sceneDoc, selectedPartId = null, highlightSelected = false)
        } else {
            _state.value.activeAsset
        } ?: throw IllegalStateException("No active asset.")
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
            reloadPropLibrarySync()
            _state.update {
                syncViewport(it.activeAsset, it.gpuConfig, bumpRev = false)
                val (summary, missing) = computePlacementSummary(it.activeAsset)
                it.copy(
                    library = store.listRecords(),
                    projects = store.listProjects(),
                    placementSummary = summary,
                    missingPropIds = missing
                )
            }
        }
    }

    private fun publishAsset(
        asset: MrfAsset,
        report: MrfValidationReport,
        message: String,
        loadMode: ModelLoadMode,
        compatNotice: String?
    ) {
        val (summary, missing) = computePlacementSummary(asset)
        _state.update {
            syncViewport(asset, it.gpuConfig, bumpRev = true)
            it.copy(
                activeAsset = asset,
                activeLoadMode = loadMode,
                activeCompatNotice = compatNotice,
                report = report,
                placementSummary = summary,
                missingPropIds = missing,
                statusBanner = message,
                errorBanner = null
            )
        }
    }

    private fun syncViewport(asset: MrfAsset?, gpuConfig: GpuPipelineConfig, bumpRev: Boolean) {
        if (bumpRev) viewportRevision++
        viewportStateRef.set(ViewportState(asset, viewportRevision, gpuConfig, propLibrary, propLibraryRevision))
    }

    private fun reloadPropLibrarySync() {
        val merged = LinkedHashMap<String, MrfAsset>(HighlandMrfBuilder.buildHighlandProps())
        merged.putAll(loadSavedPropOverrides())
        propLibrary = merged
        propLibraryRevision++
    }

    private fun loadSavedPropOverrides(): Map<String, MrfAsset> {
        val out = LinkedHashMap<String, MrfAsset>()
        for (rec in store.listRecords()) {
            if (rec.kind == MrfAssetKind.ENV_PROP) {
                store.loadAsset(rec.filename)?.let { prop ->
                    out[prop.id] = prop
                }
            }
        }
        return out
    }

    private fun computePlacementSummary(asset: MrfAsset?): Pair<String?, List<String>> {
        if (asset == null || asset.kind != MrfAssetKind.WORLD_MAP) return null to emptyList()
        val placements = MrfPropPlacementCodec.decode(asset.metadataJson)
        if (placements.isEmpty()) return null to emptyList()
        val res = MrfPropPlacementCodec.resolve(placements, propLibrary)
        val summary = "${placements.size} placements across ${res.resolved.size}/${res.resolved.size + res.missingPropIds.size} prop IDs"
        return summary to res.missingPropIds.toList()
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
