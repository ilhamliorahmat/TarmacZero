package com.matrix.raceforge.core.analyzer

import com.matrix.raceforge.core.model.MrfAnalysisStats
import com.matrix.raceforge.core.model.MrfAsset
import com.matrix.raceforge.core.model.MrfAssetKind
import com.matrix.raceforge.core.model.MrfBounds
import com.matrix.raceforge.core.model.MrfColliderBox
import com.matrix.raceforge.core.model.MrfIssueSeverity
import com.matrix.raceforge.core.model.MrfLodLevel
import com.matrix.raceforge.core.model.MrfMesh
import com.matrix.raceforge.core.model.MrfSocket
import com.matrix.raceforge.core.model.MrfSocketKind
import com.matrix.raceforge.core.model.MrfValidationIssue
import com.matrix.raceforge.core.model.MrfValidationReport
import com.matrix.raceforge.core.model.MrfVec3
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Pure-CPU deterministic mesh analysis, repair, LOD decimation, and collision baking pipeline.
 * Runs strictly on the device CPU with zero AI or cloud calls.
 */
object CpuMeshAnalyzer {

    private const val TRI_BUDGET_PROP = 15_000
    private const val TRI_BUDGET_VEHICLE = 35_000
    private const val TRI_BUDGET_WORLD = 140_000
    private const val MIN_TRI_AREA_SQ = 1e-10f
    private const val MAX_SAFE_WORLD_SLOPE_DEG = 42f

    data class RepairResult(
        val asset: MrfAsset,
        val report: MrfValidationReport
    )

    fun analyzeAndRepair(
        asset: MrfAsset,
        centerAndGroundPivot: Boolean = asset.kind != MrfAssetKind.WORLD_MAP,
        generateLods: Boolean = true,
        autoDetectSockets: Boolean = asset.kind == MrfAssetKind.VEHICLE
    ): RepairResult {
        val startNs = System.nanoTime()
        var totalDegenerate = 0
        var totalWelded = 0

        val repairedMeshes = asset.meshes.map { raw ->
            val cleaned = cleanAndWeld(raw, weldTolerance = if (asset.kind == MrfAssetKind.WORLD_MAP) 0.002f else 0.0005f)
            totalDegenerate += cleaned.degenerateRemoved
            totalWelded += cleaned.duplicatesWelded
            val withNormals = recomputeNormals(cleaned.mesh)
            withNormals
        }

        val groundedMeshes = if (centerAndGroundPivot && repairedMeshes.isNotEmpty()) {
            val combined = MrfAsset(id = asset.id, name = asset.name, kind = asset.kind, meshes = repairedMeshes).combinedBounds
            val shiftX = -combined.centerX
            val shiftY = -combined.minY
            val shiftZ = -combined.centerZ
            repairedMeshes.map { translateMesh(it, shiftX, shiftY, shiftZ) }
        } else {
            repairedMeshes
        }

        val lods = if (generateLods && groundedMeshes.isNotEmpty()) {
            val primary = mergeMeshes(groundedMeshes, "${asset.name}_lod_src")
            if (primary.triangleCount >= 24) {
                listOf(
                    MrfLodLevel(1, 0.45f, decimateVertexCluster(primary, gridDivisions = 18)),
                    MrfLodLevel(2, 0.18f, decimateVertexCluster(primary, gridDivisions = 10))
                ).filter { it.mesh.triangleCount in 4 until primary.triangleCount }
            } else {
                emptyList()
            }
        } else {
            asset.lods
        }

        val sockets = if (autoDetectSockets && asset.sockets.isEmpty() && groundedMeshes.isNotEmpty()) {
            detectVehicleSockets(asset.copy(meshes = groundedMeshes))
        } else {
            asset.sockets
        }

        val colliders = if (asset.colliders.isEmpty() && groundedMeshes.isNotEmpty()) {
            buildDefaultColliders(groundedMeshes, asset.kind)
        } else {
            asset.colliders
        }

        val updatedAsset = asset.copy(
            meshes = groundedMeshes,
            lods = lods,
            sockets = sockets,
            colliders = colliders
        )

        val report = validate(updatedAsset, totalDegenerate, totalWelded, startNs)
        return RepairResult(updatedAsset, report)
    }

    fun validate(
        asset: MrfAsset,
        degenerateRemoved: Int = 0,
        duplicatesWelded: Int = 0,
        startNs: Long = System.nanoTime()
    ): MrfValidationReport {
        val issues = mutableListOf<MrfValidationIssue>()
        var openEdges = 0
        var nonManifoldEdges = 0
        var uvOutOfRange = 0
        var totalVerts = 0
        var totalTris = 0

        if (asset.meshes.isEmpty() && asset.textures.isEmpty()) {
            issues += MrfValidationIssue(MrfIssueSeverity.ERROR, "EMPTY_ASSET", "Asset contains no mesh or texture data.")
        }

        for (mesh in asset.meshes) {
            if (!mesh.isValid()) {
                issues += MrfValidationIssue(MrfIssueSeverity.ERROR, "INVALID_BUFFERS", "Mesh '${mesh.name}' has mismatched attribute buffers.")
                continue
            }
            totalVerts += mesh.vertexCount
            totalTris += mesh.triangleCount

            val edgeCounts = HashMap<Long, Int>()
            for (t in 0 until mesh.triangleCount) {
                val a = mesh.indices[t * 3]
                val b = mesh.indices[t * 3 + 1]
                val c = mesh.indices[t * 3 + 2]
                addEdge(edgeCounts, a, b)
                addEdge(edgeCounts, b, c)
                addEdge(edgeCounts, c, a)
            }
            for (count in edgeCounts.values) {
                if (count == 1) openEdges++
                else if (count > 2) nonManifoldEdges++
            }

            var u = 0
            while (u < mesh.uvs.size) {
                val uv = mesh.uvs[u]
                if (!uv.isFinite() || uv < -2f || uv > 3f) uvOutOfRange++
                u++
            }
        }

        val budget = when (asset.kind) {
            MrfAssetKind.ENV_PROP -> TRI_BUDGET_PROP
            MrfAssetKind.VEHICLE -> TRI_BUDGET_VEHICLE
            MrfAssetKind.WORLD_MAP -> TRI_BUDGET_WORLD
            else -> TRI_BUDGET_PROP
        }
        if (totalTris > budget) {
            issues += MrfValidationIssue(
                MrfIssueSeverity.WARNING,
                "TRI_BUDGET_EXCEEDED",
                "Triangle count ($totalTris) exceeds recommended mobile budget ($budget) for ${asset.kind.label}."
            )
        }
        if (openEdges > 0 && asset.kind != MrfAssetKind.WORLD_MAP) {
            issues += MrfValidationIssue(
                MrfIssueSeverity.WARNING,
                "OPEN_EDGES",
                "Detected $openEdges open boundary edge(s). Consider capping holes before export."
            )
        }
        if (nonManifoldEdges > 0) {
            issues += MrfValidationIssue(
                MrfIssueSeverity.WARNING,
                "NON_MANIFOLD",
                "Detected $nonManifoldEdges non-manifold edge(s) sharing more than 2 triangles."
            )
        }
        if (uvOutOfRange > 0) {
            issues += MrfValidationIssue(
                MrfIssueSeverity.INFO,
                "UV_WRAP_WIDE",
                "$uvOutOfRange UV coordinate(s) extend beyond [-2, 3] wrap range."
            )
        }

        var maxSlopeDeg = 0f
        if (asset.kind == MrfAssetKind.WORLD_MAP) {
            val hf = asset.heightfield
            if (hf == null || !hf.isValid()) {
                issues += MrfValidationIssue(
                    MrfIssueSeverity.ERROR,
                    "MISSING_HEIGHTFIELD",
                    "World Map asset is missing a unified baked heightfield collision layer."
                )
            } else {
                val maxDelta = hf.maxAdjacentDelta()
                maxSlopeDeg = Math.toDegrees(atan((maxDelta / hf.cellSize).toDouble())).toFloat()
                if (maxSlopeDeg > MAX_SAFE_WORLD_SLOPE_DEG) {
                    issues += MrfValidationIssue(
                        MrfIssueSeverity.WARNING,
                        "STEEP_CLIFF_DELTA",
                        "Steepest terrain delta reaches ${String.format("%.1f", maxSlopeDeg)} deg (safe max ${MAX_SAFE_WORLD_SLOPE_DEG.toInt()} deg)."
                    )
                }
                val spawn = asset.sockets.firstOrNull { it.kind == MrfSocketKind.SPAWN }
                if (spawn == null) {
                    issues += MrfValidationIssue(
                        MrfIssueSeverity.ERROR,
                        "MISSING_SPAWN",
                        "World Map must declare a SPAWN socket anchor."
                    )
                } else {
                    val groundY = hf.heightAt(spawn.position.x, spawn.position.z)
                    if (spawn.position.y < groundY - 0.05f) {
                        issues += MrfValidationIssue(
                            MrfIssueSeverity.ERROR,
                            "UNDER_DECK_SPAWN",
                            "Spawn socket Y (${String.format("%.2f", spawn.position.y)}) is below baked ground (${String.format("%.2f", groundY)})."
                        )
                    } else if (spawn.position.y - groundY > 2.2f) {
                        issues += MrfValidationIssue(
                            MrfIssueSeverity.WARNING,
                            "FLOATING_SPAWN",
                            "Spawn socket floats ${String.format("%.2f", spawn.position.y - groundY)}m above baked ground."
                        )
                    }
                }
                // Detect floating elevated deck colliders with no ground abutment
                for (box in asset.colliders) {
                    if (box.isSolidDeck) {
                        val deckBottom = box.center.y - box.halfExtents.y
                        val ground = hf.heightAt(box.center.x, box.center.z)
                        if (deckBottom > ground + 0.5f) {
                            issues += MrfValidationIssue(
                                MrfIssueSeverity.ERROR,
                                "FLOATING_DECK",
                                "Deck collider '${box.label}' hovers ${String.format("%.2f", deckBottom - ground)}m above ground with no solid abutment."
                            )
                        }
                    }
                }
            }
        } else if (asset.kind == MrfAssetKind.VEHICLE) {
            val wheels = asset.sockets.filter {
                it.kind == MrfSocketKind.WHEEL_FL || it.kind == MrfSocketKind.WHEEL_FR ||
                    it.kind == MrfSocketKind.WHEEL_RL || it.kind == MrfSocketKind.WHEEL_RR
            }
            if (wheels.size < 4) {
                issues += MrfValidationIssue(
                    MrfIssueSeverity.WARNING,
                    "MISSING_WHEEL_SOCKETS",
                    "Vehicle declares ${wheels.size}/4 wheel contact sockets."
                )
            }
            val bounds = asset.combinedBounds
            if (abs(bounds.minY) > 0.15f) {
                issues += MrfValidationIssue(
                    MrfIssueSeverity.WARNING,
                    "PIVOT_NOT_GROUNDED",
                    "Vehicle bottom minY is ${String.format("%.2f", bounds.minY)}m (expected ~0.00m)."
                )
            }
        }

        if (degenerateRemoved > 0) {
            issues += MrfValidationIssue(
                MrfIssueSeverity.INFO,
                "DEGENERATE_FIXED",
                "Stripped $degenerateRemoved zero-area / invalid triangle(s)."
            )
        }
        if (duplicatesWelded > 0) {
            issues += MrfValidationIssue(
                MrfIssueSeverity.INFO,
                "VERTICES_WELDED",
                "Welded $duplicatesWelded duplicate vertex reference(s)."
            )
        }

        val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
        return MrfValidationReport(
            stats = MrfAnalysisStats(
                vertexCount = totalVerts,
                triangleCount = totalTris,
                degenerateRemoved = degenerateRemoved,
                duplicatesWelded = duplicatesWelded,
                openEdges = openEdges,
                nonManifoldEdges = nonManifoldEdges,
                uvOutOfRangeCount = uvOutOfRange,
                bounds = asset.combinedBounds,
                lodCount = asset.lods.size,
                maxSlopeDeg = maxSlopeDeg,
                analyzedOnCpuMs = elapsedMs
            ),
            issues = issues
        )
    }

    private data class CleanMeshResult(
        val mesh: MrfMesh,
        val degenerateRemoved: Int,
        val duplicatesWelded: Int
    )

    private fun cleanAndWeld(mesh: MrfMesh, weldTolerance: Float): CleanMeshResult {
        val inv = 1f / weldTolerance.coerceAtLeast(1e-5f)
        val map = HashMap<String, Int>()
        val outPos = ArrayList<Float>(mesh.positions.size)
        val outNrm = ArrayList<Float>(mesh.normals.size)
        val outUv = ArrayList<Float>(mesh.uvs.size)
        val outCol = ArrayList<Float>(mesh.colors.size)
        val remap = IntArray(mesh.vertexCount)
        var welded = 0

        for (i in 0 until mesh.vertexCount) {
            val px = mesh.positions[i * 3].let { if (it.isFinite()) it else 0f }
            val py = mesh.positions[i * 3 + 1].let { if (it.isFinite()) it else 0f }
            val pz = mesh.positions[i * 3 + 2].let { if (it.isFinite()) it else 0f }
            val u = mesh.uvs.getOrElse(i * 2) { 0f }.let { if (it.isFinite()) it else 0f }
            val v = mesh.uvs.getOrElse(i * 2 + 1) { 0f }.let { if (it.isFinite()) it else 0f }
            val cr = mesh.colors.getOrElse(i * 3) { 0.8f }.let { if (it.isFinite()) it.coerceIn(0f, 1f) else 0.8f }
            val cg = mesh.colors.getOrElse(i * 3 + 1) { 0.8f }.let { if (it.isFinite()) it.coerceIn(0f, 1f) else 0.8f }
            val cb = mesh.colors.getOrElse(i * 3 + 2) { 0.8f }.let { if (it.isFinite()) it.coerceIn(0f, 1f) else 0.8f }

            val key = "${Math.round(px * inv)}_${Math.round(py * inv)}_${Math.round(pz * inv)}_${Math.round(u * 200)}_${Math.round(v * 200)}_${Math.round(cr * 31)}_${Math.round(cg * 31)}_${Math.round(cb * 31)}"
            val existing = map[key]
            if (existing != null) {
                remap[i] = existing
                welded++
            } else {
                val newIdx = outPos.size / 3
                map[key] = newIdx
                remap[i] = newIdx
                outPos.add(px); outPos.add(py); outPos.add(pz)
                outNrm.add(mesh.normals.getOrElse(i * 3) { 0f })
                outNrm.add(mesh.normals.getOrElse(i * 3 + 1) { 1f })
                outNrm.add(mesh.normals.getOrElse(i * 3 + 2) { 0f })
                outUv.add(u); outUv.add(v)
                outCol.add(cr); outCol.add(cg); outCol.add(cb)
            }
        }

        val outIdx = ArrayList<Int>(mesh.indices.size)
        var degenerate = 0
        val triCount = mesh.indices.size / 3
        for (t in 0 until triCount) {
            val a = remap[mesh.indices[t * 3].coerceIn(0, max(0, remap.size - 1))]
            val b = remap[mesh.indices[t * 3 + 1].coerceIn(0, max(0, remap.size - 1))]
            val c = remap[mesh.indices[t * 3 + 2].coerceIn(0, max(0, remap.size - 1))]
            if (a == b || b == c || a == c) {
                degenerate++
                continue
            }
            val ax = outPos[a * 3]; val ay = outPos[a * 3 + 1]; val az = outPos[a * 3 + 2]
            val bx = outPos[b * 3]; val by = outPos[b * 3 + 1]; val bz = outPos[b * 3 + 2]
            val cx = outPos[c * 3]; val cy = outPos[c * 3 + 1]; val cz = outPos[c * 3 + 2]
            val abx = bx - ax; val aby = by - ay; val abz = bz - az
            val acx = cx - ax; val acy = cy - ay; val acz = cz - az
            val nx = aby * acz - abz * acy
            val ny = abz * acx - abx * acz
            val nz = abx * acy - aby * acx
            val areaSq = nx * nx + ny * ny + nz * nz
            if (areaSq < MIN_TRI_AREA_SQ || !areaSq.isFinite()) {
                degenerate++
                continue
            }
            outIdx.add(a); outIdx.add(b); outIdx.add(c)
        }

        return CleanMeshResult(
            mesh = MrfMesh(
                name = mesh.name,
                positions = outPos.toFloatArray(),
                normals = outNrm.toFloatArray(),
                uvs = outUv.toFloatArray(),
                colors = outCol.toFloatArray(),
                indices = outIdx.toIntArray(),
                materialIndex = mesh.materialIndex
            ),
            degenerateRemoved = degenerate,
            duplicatesWelded = welded
        )
    }

    fun recomputeNormals(mesh: MrfMesh): MrfMesh {
        val normals = FloatArray(mesh.vertexCount * 3)
        for (t in 0 until mesh.triangleCount) {
            val a = mesh.indices[t * 3]
            val b = mesh.indices[t * 3 + 1]
            val c = mesh.indices[t * 3 + 2]
            val ax = mesh.positions[a * 3]; val ay = mesh.positions[a * 3 + 1]; val az = mesh.positions[a * 3 + 2]
            val bx = mesh.positions[b * 3]; val by = mesh.positions[b * 3 + 1]; val bz = mesh.positions[b * 3 + 2]
            val cx = mesh.positions[c * 3]; val cy = mesh.positions[c * 3 + 1]; val cz = mesh.positions[c * 3 + 2]
            val abx = bx - ax; val aby = by - ay; val abz = bz - az
            val acx = cx - ax; val acy = cy - ay; val acz = cz - az
            val nx = aby * acz - abz * acy
            val ny = abz * acx - abx * acz
            val nz = abx * acy - aby * acx
            normals[a * 3] += nx; normals[a * 3 + 1] += ny; normals[a * 3 + 2] += nz
            normals[b * 3] += nx; normals[b * 3 + 1] += ny; normals[b * 3 + 2] += nz
            normals[c * 3] += nx; normals[c * 3 + 1] += ny; normals[c * 3 + 2] += nz
        }
        for (i in 0 until mesh.vertexCount) {
            val nx = normals[i * 3]
            val ny = normals[i * 3 + 1]
            val nz = normals[i * 3 + 2]
            val len = sqrt(nx * nx + ny * ny + nz * nz)
            if (len > 1e-6f) {
                normals[i * 3] = nx / len
                normals[i * 3 + 1] = ny / len
                normals[i * 3 + 2] = nz / len
            } else {
                normals[i * 3] = 0f
                normals[i * 3 + 1] = 1f
                normals[i * 3 + 2] = 0f
            }
        }
        return mesh.copy(normals = normals)
    }

    fun decimateVertexCluster(mesh: MrfMesh, gridDivisions: Int): MrfMesh {
        val b = mesh.bounds
        val sx = b.sizeX.coerceAtLeast(0.01f)
        val sy = b.sizeY.coerceAtLeast(0.01f)
        val sz = b.sizeZ.coerceAtLeast(0.01f)
        val cellMap = HashMap<Long, Int>()
        val sums = ArrayList<FloatArray>()
        val remap = IntArray(mesh.vertexCount)

        for (i in 0 until mesh.vertexCount) {
            val px = mesh.positions[i * 3]
            val py = mesh.positions[i * 3 + 1]
            val pz = mesh.positions[i * 3 + 2]
            val gx = (((px - b.minX) / sx) * gridDivisions).toInt().coerceIn(0, gridDivisions)
            val gy = (((py - b.minY) / sy) * gridDivisions).toInt().coerceIn(0, gridDivisions)
            val gz = (((pz - b.minZ) / sz) * gridDivisions).toInt().coerceIn(0, gridDivisions)
            val key = (gx.toLong() shl 40) or (gy.toLong() shl 20) or gz.toLong()
            val idx = cellMap[key]
            if (idx == null) {
                val nIdx = sums.size
                cellMap[key] = nIdx
                remap[i] = nIdx
                sums.add(
                    floatArrayOf(
                        px, py, pz,
                        mesh.uvs.getOrElse(i * 2) { 0f },
                        mesh.uvs.getOrElse(i * 2 + 1) { 0f },
                        mesh.colors.getOrElse(i * 3) { 0.8f },
                        mesh.colors.getOrElse(i * 3 + 1) { 0.8f },
                        mesh.colors.getOrElse(i * 3 + 2) { 0.8f },
                        1f
                    )
                )
            } else {
                remap[i] = idx
                val acc = sums[idx]
                acc[0] += px; acc[1] += py; acc[2] += pz
                acc[3] += mesh.uvs.getOrElse(i * 2) { 0f }
                acc[4] += mesh.uvs.getOrElse(i * 2 + 1) { 0f }
                acc[5] += mesh.colors.getOrElse(i * 3) { 0.8f }
                acc[6] += mesh.colors.getOrElse(i * 3 + 1) { 0.8f }
                acc[7] += mesh.colors.getOrElse(i * 3 + 2) { 0.8f }
                acc[8] += 1f
            }
        }

        val vCount = sums.size
        val pos = FloatArray(vCount * 3)
        val nrm = FloatArray(vCount * 3)
        val uv = FloatArray(vCount * 2)
        val col = FloatArray(vCount * 3)
        for (i in 0 until vCount) {
            val acc = sums[i]
            val inv = 1f / acc[8]
            pos[i * 3] = acc[0] * inv
            pos[i * 3 + 1] = acc[1] * inv
            pos[i * 3 + 2] = acc[2] * inv
            uv[i * 2] = acc[3] * inv
            uv[i * 2 + 1] = acc[4] * inv
            col[i * 3] = (acc[5] * inv).coerceIn(0f, 1f)
            col[i * 3 + 1] = (acc[6] * inv).coerceIn(0f, 1f)
            col[i * 3 + 2] = (acc[7] * inv).coerceIn(0f, 1f)
        }

        val indices = ArrayList<Int>(mesh.indices.size)
        for (t in 0 until mesh.triangleCount) {
            val a = remap[mesh.indices[t * 3]]
            val bIdx = remap[mesh.indices[t * 3 + 1]]
            val c = remap[mesh.indices[t * 3 + 2]]
            if (a != bIdx && bIdx != c && a != c) {
                indices.add(a); indices.add(bIdx); indices.add(c)
            }
        }
        return recomputeNormals(
            MrfMesh("${mesh.name}_lod", pos, nrm, uv, col, indices.toIntArray(), mesh.materialIndex)
        )
    }

    fun mergeMeshes(meshes: List<MrfMesh>, name: String): MrfMesh {
        val totalV = meshes.sumOf { it.vertexCount }
        val totalI = meshes.sumOf { it.indices.size }
        val pos = FloatArray(totalV * 3)
        val nrm = FloatArray(totalV * 3)
        val uv = FloatArray(totalV * 2)
        val col = FloatArray(totalV * 3)
        val idx = IntArray(totalI)
        var vOff = 0
        var iOff = 0
        for (m in meshes) {
            m.positions.copyInto(pos, vOff * 3)
            m.normals.copyInto(nrm, vOff * 3)
            m.uvs.copyInto(uv, vOff * 2)
            m.colors.copyInto(col, vOff * 3)
            for (k in m.indices.indices) idx[iOff + k] = m.indices[k] + vOff
            vOff += m.vertexCount
            iOff += m.indices.size
        }
        return MrfMesh(name, pos, nrm, uv, col, idx, 0)
    }

    private fun translateMesh(mesh: MrfMesh, dx: Float, dy: Float, dz: Float): MrfMesh {
        val pos = mesh.positions.copyOf()
        var i = 0
        while (i + 2 < pos.size) {
            pos[i] += dx
            pos[i + 1] += dy
            pos[i + 2] += dz
            i += 3
        }
        return mesh.copy(positions = pos)
    }

    private fun detectVehicleSockets(asset: MrfAsset): List<MrfSocket> {
        val b = asset.combinedBounds
        val halfW = (b.sizeX * 0.42f).coerceAtLeast(0.55f)
        val frontZ = (b.sizeZ * 0.30f).coerceAtLeast(0.95f)
        val rearZ = -(b.sizeZ * 0.30f).coerceAtLeast(0.95f)
        val wheelR = (b.sizeY * 0.24f).coerceIn(0.24f, 0.45f)
        return listOf(
            MrfSocket(MrfSocketKind.WHEEL_FL, "FL", MrfVec3(-halfW, 0f, frontZ), 0f, wheelR),
            MrfSocket(MrfSocketKind.WHEEL_FR, "FR", MrfVec3(halfW, 0f, frontZ), 0f, wheelR),
            MrfSocket(MrfSocketKind.WHEEL_RL, "RL", MrfVec3(-halfW, 0f, rearZ), 0f, wheelR),
            MrfSocket(MrfSocketKind.WHEEL_RR, "RR", MrfVec3(halfW, 0f, rearZ), 0f, wheelR),
            MrfSocket(MrfSocketKind.DRIVER_EYE, "Driver", MrfVec3(0f, b.sizeY * 0.76f, -b.sizeZ * 0.05f), 0f, 0.12f)
        )
    }

    private fun buildDefaultColliders(meshes: List<MrfMesh>, kind: MrfAssetKind): List<MrfColliderBox> {
        if (kind == MrfAssetKind.WORLD_MAP) return emptyList()
        val b = MrfAsset(id = "tmp", name = "tmp", kind = kind, meshes = meshes).combinedBounds
        return listOf(
            MrfColliderBox(
                label = "${kind.label}_hull",
                center = MrfVec3(b.centerX, b.centerY, b.centerZ),
                halfExtents = MrfVec3(
                    (b.sizeX * 0.5f).coerceAtLeast(0.1f),
                    (b.sizeY * 0.5f).coerceAtLeast(0.1f),
                    (b.sizeZ * 0.5f).coerceAtLeast(0.1f)
                ),
                isSolidDeck = false
            )
        )
    }

    private fun addEdge(counts: HashMap<Long, Int>, i0: Int, i1: Int) {
        val lo = if (i0 < i1) i0 else i1
        val hi = if (i0 < i1) i1 else i0
        val key = (lo.toLong() shl 32) or (hi.toLong() and 0xFFFFFFFFL)
        counts[key] = (counts[key] ?: 0) + 1
    }
}
