package com.seelut.app.project

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.seelut.app.color.*
import com.seelut.app.ui.glass.GlassConfig
import com.seelut.app.ui.glass.GlassPreset
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class ProjectSortOrder(val label: String) {
    RECENTLY_EDITED("Recently Edited"),
    OLDEST_EDITED("Oldest Edited"),
    RECENTLY_ADDED("Recently Added"),
    OLDEST_ADDED("Oldest Added")
}

data class SavedProject(
    val id: String,
    val name: String,
    val photoUriString: String?,
    val isVideo: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val durationMs: Long = 0L,
    val aspectRatio: Float = 1.333f,
    val grade: ColorGradeParams = ColorGradeParams()
)

data class SavedPreset(
    val id: String,
    val name: String,
    val grade: ColorGradeParams,
    val isBuiltIn: Boolean = false
)

data class LinkedLutFolder(
    val uriString: String,
    val displayName: String,
    val lutCount: Int = 0
)

data class AppPrefs(
    val previewImageUriString: String? = null,
    val keepColorSpaceOnPresets: Boolean = false,
    val splitAxis: Int = 0, // 0 = Vertical, 1 = Horizontal
    val scopeMode: ScopeMode = ScopeMode.HISTOGRAM,
    val sfxEnabled: Boolean = true
)

class ProjectRepository(private val context: Context) {

    private val rootDir = File(context.filesDir, "seelut_data").apply { mkdirs() }
    private val customLutsDir = File(rootDir, "luts").apply { mkdirs() }
    private val glassFile = File(rootDir, "glass_config.json")
    private val projectsFile = File(rootDir, "projects.json")
    private val presetsFile = File(rootDir, "presets.json")
    private val foldersFile = File(rootDir, "linked_folders.json")
    private val prefsFile = File(rootDir, "app_prefs.json")

    fun loadAppPrefs(): AppPrefs {
        if (!prefsFile.exists()) return AppPrefs()
        return runCatching {
            val o = JSONObject(prefsFile.readText())
            AppPrefs(
                previewImageUriString = o.optString("previewImageUriString").takeIf { it.isNotBlank() },
                keepColorSpaceOnPresets = o.optBoolean("keepColorSpaceOnPresets", false),
                splitAxis = o.optInt("splitAxis", 0),
                scopeMode = runCatching { ScopeMode.valueOf(o.optString("scopeMode", ScopeMode.HISTOGRAM.name)) }
                    .getOrDefault(ScopeMode.HISTOGRAM),
                sfxEnabled = o.optBoolean("sfxEnabled", true)
            )
        }.getOrElse { AppPrefs() }
    }

    fun saveAppPrefs(prefs: AppPrefs) {
        val o = JSONObject().apply {
            put("previewImageUriString", prefs.previewImageUriString ?: "")
            put("keepColorSpaceOnPresets", prefs.keepColorSpaceOnPresets)
            put("splitAxis", prefs.splitAxis)
            put("scopeMode", prefs.scopeMode.name)
            put("sfxEnabled", prefs.sfxEnabled)
        }
        prefsFile.writeText(o.toString(2))
    }

    fun loadGlassConfig(): GlassConfig {
        if (!glassFile.exists()) return GlassConfig.Clear
        return runCatching {
            val o = JSONObject(glassFile.readText())
            GlassConfig(
                preset = GlassPreset.valueOf(o.optString("preset", GlassPreset.CLEAR.name)),
                transparency = o.optDouble("transparency", 0.92).toFloat(),
                blurDp = o.optDouble("blurDp", 2.0).toFloat(),
                refraction = o.optDouble("refraction", 70.0).toFloat(),
                rimWidthDp = o.optDouble("rimWidthDp", 0.9).toFloat(),
                rimShine = o.optDouble("rimShine", 0.85).toFloat(),
                chromaticDispersion = o.optDouble("chromaticDispersion", 0.55).toFloat(),
                tintColorArgb = o.optInt("tintColorArgb", 0xFFFFFFFF.toInt()),
                tintStrength = o.optDouble("tintStrength", 0.06).toFloat(),
                backdropSaturation = o.optDouble("backdropSaturation", 1.25).toFloat(),
                cornerRadiusDp = o.optDouble("cornerRadiusDp", 28.0).toFloat(),
                shadowStrength = o.optDouble("shadowStrength", 0.24).toFloat(),
                animationSpeed = o.optDouble("animationSpeed", 1.0).toFloat(),
                springFlexibility = o.optDouble("springFlexibility", 0.65).toFloat()
            )
        }.getOrElse { GlassConfig.Clear }
    }

    fun saveGlassConfig(cfg: GlassConfig) {
        val o = JSONObject().apply {
            put("preset", cfg.preset.name)
            put("transparency", cfg.transparency.toDouble())
            put("blurDp", cfg.blurDp.toDouble())
            put("refraction", cfg.refraction.toDouble())
            put("rimWidthDp", cfg.rimWidthDp.toDouble())
            put("rimShine", cfg.rimShine.toDouble())
            put("chromaticDispersion", cfg.chromaticDispersion.toDouble())
            put("tintColorArgb", cfg.tintColorArgb)
            put("tintStrength", cfg.tintStrength.toDouble())
            put("backdropSaturation", cfg.backdropSaturation.toDouble())
            put("cornerRadiusDp", cfg.cornerRadiusDp.toDouble())
            put("shadowStrength", cfg.shadowStrength.toDouble())
            put("animationSpeed", cfg.animationSpeed.toDouble())
            put("springFlexibility", cfg.springFlexibility.toDouble())
        }
        glassFile.writeText(o.toString(2))
    }

    fun loadProjects(): List<SavedProject> {
        if (!projectsFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(projectsFile.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val upd = o.optLong("updatedAtMillis", System.currentTimeMillis())
                    add(
                        SavedProject(
                            id = o.getString("id"),
                            name = o.getString("name"),
                            photoUriString = o.optString("photoUriString").takeIf { it.isNotBlank() },
                            isVideo = o.optBoolean("isVideo", false),
                            createdAtMillis = o.optLong("createdAtMillis", upd),
                            updatedAtMillis = upd,
                            durationMs = o.optLong("durationMs", 0L),
                            aspectRatio = o.optDouble("aspectRatio", 1.333).toFloat(),
                            grade = gradeFromJson(o.getJSONObject("grade"))
                        )
                    )
                }
            }.sortedByDescending { it.updatedAtMillis }
        }.getOrElse { emptyList() }
    }

    fun saveProject(project: SavedProject) {
        val current = loadProjects().filterNot { it.id == project.id }.toMutableList()
        current.add(0, project)
        writeProjectsList(current.take(60))
    }

    fun deleteProject(projectId: String) {
        writeProjectsList(loadProjects().filterNot { it.id == projectId })
    }

    fun deleteAllProjects() {
        writeProjectsList(emptyList())
    }

    private fun writeProjectsList(list: List<SavedProject>) {
        val arr = JSONArray()
        for (p in list) {
            arr.put(
                JSONObject().apply {
                    put("id", p.id)
                    put("name", p.name)
                    put("photoUriString", p.photoUriString ?: "")
                    put("isVideo", p.isVideo)
                    put("createdAtMillis", p.createdAtMillis)
                    put("updatedAtMillis", p.updatedAtMillis)
                    put("durationMs", p.durationMs)
                    put("aspectRatio", p.aspectRatio.toDouble())
                    put("grade", gradeToJson(p.grade))
                }
            )
        }
        projectsFile.writeText(arr.toString(2))
    }

    fun loadPresets(): List<SavedPreset> {
        val custom = if (!presetsFile.exists()) emptyList() else runCatching {
            val arr = JSONArray(presetsFile.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        SavedPreset(
                            id = o.getString("id"),
                            name = o.getString("name"),
                            grade = gradeFromJson(o.getJSONObject("grade")),
                            isBuiltIn = false
                        )
                    )
                }
            }
        }.getOrElse { emptyList() }
        return builtInPresets() + custom
    }

    fun saveCustomPreset(name: String, grade: ColorGradeParams) {
        val existing = loadPresets().filterNot { it.isBuiltIn }.toMutableList()
        existing.add(
            0,
            SavedPreset(
                id = "preset_${System.currentTimeMillis()}",
                name = name.ifBlank { "Custom Look" },
                grade = grade,
                isBuiltIn = false
            )
        )
        writeCustomPresets(existing)
    }

    fun deletePreset(id: String) {
        writeCustomPresets(loadPresets().filter { !it.isBuiltIn && it.id != id })
    }

    fun renamePreset(id: String, newName: String) {
        writeCustomPresets(loadPresets().filter { !it.isBuiltIn }.map {
            if (it.id == id) it.copy(name = newName.ifBlank { it.name }) else it
        })
    }

    private fun writeCustomPresets(list: List<SavedPreset>) {
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("grade", gradeToJson(p.grade))
            })
        }
        presetsFile.writeText(arr.toString(2))
    }

    private fun builtInPresets(): List<SavedPreset> = listOf(
        SavedPreset(
            id = "builtin_deep_cine",
            name = "Deep Cine",
            grade = ColorGradeParams(
                contrast = 0.18f,
                highlights = -0.15f,
                shadows = -0.08f,
                lutId = "deep_cine",
                lutName = "Deep Cine",
                lutIntensity = 0.90f,
                filmLook = FilmLookParams(blend = 0.30f, stockIndex = 0)
            ),
            isBuiltIn = true
        ),
        SavedPreset(
            id = "builtin_tealer",
            name = "Tealer",
            grade = ColorGradeParams(
                temperature = -0.08f,
                contrast = 0.14f,
                lutId = "tealer",
                lutName = "Tealer",
                lutIntensity = 0.95f,
                filmicSplit = FilmicSplitParams(shadowHue = 195f, shadowSat = 0.25f, highlightHue = 38f, highlightSat = 0.22f)
            ),
            isBuiltIn = true
        ),
        SavedPreset(
            id = "builtin_warm_amber",
            name = "Amber Tide",
            grade = ColorGradeParams(
                temperature = 0.14f,
                vibrance = 0.20f,
                lutId = "amber_tide",
                lutName = "Amber Tide",
                lutIntensity = 0.85f
            ),
            isBuiltIn = true
        ),
        SavedPreset(
            id = "builtin_noir",
            name = "Mono Silver",
            grade = ColorGradeParams(
                contrast = 0.28f,
                channelMixer = ChannelMixerParams(redR = 0.35f, redG = 0.50f, redB = 0.15f, monochrome = true),
                effects = OpticalEffectsParams(grainAmount = 0.28f)
            ),
            isBuiltIn = true
        )
    )

    fun saveCustomLut(lut: Lut3D) {
        val safeName = lut.id.replace(Regex("[^a-zA-Z0-9._-]"), "_") + ".cube"
        File(customLutsDir, safeName).writeText(LutParser.exportCube(lut))
    }

    fun deleteCustomLut(id: String) {
        val safeName = id.replace(Regex("[^a-zA-Z0-9._-]"), "_") + ".cube"
        File(customLutsDir, safeName).delete()
    }

    fun loadCustomLuts(): List<Lut3D> {
        val own = (customLutsDir.listFiles { f -> f.extension.equals("cube", ignoreCase = true) } ?: emptyArray())
            .mapNotNull { file ->
                runCatching {
                    LutParser.parseCube(file.readText(), file.nameWithoutExtension)
                        .copy(id = file.nameWithoutExtension, category = "My LUTs", isBuiltIn = false)
                }.getOrNull()
            }
        val fromFolders = scanLinkedFoldersLuts()
        return (own + fromFolders).distinctBy { it.id }
    }

    fun loadLinkedFolders(): List<LinkedLutFolder> {
        if (!foldersFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(foldersFile.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        LinkedLutFolder(
                            uriString = o.getString("uri"),
                            displayName = o.optString("name", "Linked Folder"),
                            lutCount = o.optInt("count", 0)
                        )
                    )
                }
            }
        }.getOrElse { emptyList() }
    }

    fun addLinkedFolder(treeUri: Uri): List<LinkedLutFolder> {
        val name = treeUri.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/') ?: "LUT Folder"
        val current = loadLinkedFolders().filterNot { it.uriString == treeUri.toString() }.toMutableList()
        val count = countLutsInTree(treeUri)
        current.add(0, LinkedLutFolder(treeUri.toString(), name, count))
        saveLinkedFolders(current)
        return current
    }

    fun removeLinkedFolder(uriString: String): List<LinkedLutFolder> {
        val next = loadLinkedFolders().filterNot { it.uriString == uriString }
        saveLinkedFolders(next)
        return next
    }

    private fun saveLinkedFolders(list: List<LinkedLutFolder>) {
        val arr = JSONArray()
        list.forEach { f ->
            arr.put(JSONObject().apply {
                put("uri", f.uriString)
                put("name", f.displayName)
                put("count", f.lutCount)
            })
        }
        foldersFile.writeText(arr.toString(2))
    }

    private fun countLutsInTree(treeUri: Uri): Int = runCatching {
        val docId = DocumentsContract.getTreeDocumentId(treeUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
        var count = 0
        context.contentResolver.query(
            childrenUri,
            arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
            null,
            null,
            null
        )?.use { c ->
            while (c.moveToNext()) {
                val n = c.getString(0)?.lowercase() ?: continue
                if (n.endsWith(".cube") || n.endsWith(".3dl") || n.endsWith(".look")) count++
            }
        }
        count
    }.getOrDefault(0)

    private fun scanLinkedFoldersLuts(): List<Lut3D> {
        val out = mutableListOf<Lut3D>()
        for (folder in loadLinkedFolders()) {
            runCatching {
                val treeUri = Uri.parse(folder.uriString)
                val docId = DocumentsContract.getTreeDocumentId(treeUri)
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
                context.contentResolver.query(
                    childrenUri,
                    arrayOf(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME
                    ),
                    null,
                    null,
                    null
                )?.use { c ->
                    while (c.moveToNext()) {
                        val childId = c.getString(0) ?: continue
                        val name = c.getString(1) ?: continue
                        val lower = name.lowercase()
                        if (lower.endsWith(".cube") || lower.endsWith(".3dl") || lower.endsWith(".look")) {
                            val fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                            val txt = context.contentResolver.openInputStream(fileUri)?.bufferedReader()?.use { it.readText() }
                            if (txt != null) {
                                runCatching {
                                    LutParser.parseByExtension(name, txt)
                                        .copy(id = "linked_${folder.displayName}_$name", category = folder.displayName, isBuiltIn = false)
                                }.getOrNull()?.let { out.add(it) }
                            }
                        }
                    }
                }
            }
        }
        return out
    }

    fun gradeToJson(g: ColorGradeParams): JSONObject = JSONObject().apply {
        put("exposure", g.exposure.toDouble())
        put("brightness", g.brightness.toDouble())
        put("contrast", g.contrast.toDouble())
        put("highlights", g.highlights.toDouble())
        put("shadows", g.shadows.toDouble())
        put("whites", g.whites.toDouble())
        put("blacks", g.blacks.toDouble())
        put("temperature", g.temperature.toDouble())
        put("tint", g.tint.toDouble())
        put("saturation", g.saturation.toDouble())
        put("vibrance", g.vibrance.toDouble())
        put("fade", g.fade.toDouble())
        put("lumMix", g.lumMix.toDouble())
        put("lutId", g.lutId ?: "")
        put("lutName", g.lutName ?: "")
        put("lutIntensity", g.lutIntensity.toDouble())
        put("lutStackEnabled", g.lutStackEnabled)
        put("lut2Id", g.lut2Id ?: "")
        put("lut2Name", g.lut2Name ?: "")
        put("lut2Intensity", g.lut2Intensity.toDouble())
        put("liftWheel", wheelToJson(g.liftWheel))
        put("gammaWheel", wheelToJson(g.gammaWheel))
        put("gainWheel", wheelToJson(g.gainWheel))
        put("offsetWheel", wheelToJson(g.offsetWheel))
        put("toneWheels", JSONObject().apply {
            put("sh", wheelToJson(g.toneWheels.shadow))
            put("mid", wheelToJson(g.toneWheels.midtone))
            put("hi", wheelToJson(g.toneWheels.highlight))
            put("lowR", g.toneWheels.lowRange.toDouble())
            put("highR", g.toneWheels.highRange.toDouble())
        })
        put("colorGradeTool", JSONObject().apply {
            put("sh", wheelToJson(g.colorGradeTool.shadows))
            put("mid", wheelToJson(g.colorGradeTool.midtones))
            put("hi", wheelToJson(g.colorGradeTool.highlights))
            put("gl", wheelToJson(g.colorGradeTool.global))
            put("shOn", g.colorGradeTool.shadowsEnabled)
            put("midOn", g.colorGradeTool.midtonesEnabled)
            put("hiOn", g.colorGradeTool.highlightsEnabled)
            put("glOn", g.colorGradeTool.globalEnabled)
            put("blend", g.colorGradeTool.blending.toDouble())
            put("bypass", g.colorGradeTool.bypassed)
        })
        put("cst", JSONObject().apply {
            put("in", g.cst.inputSpace.name)
            put("out", g.cst.outputSpace.name)
            put("tm", g.cst.toneMap.name)
        })
        put("details", JSONObject().apply {
            put("sh", g.details.sharpen.toDouble())
            put("cl", g.details.clarity.toDouble())
            put("nr", g.details.noiseReduction.toDouble())
        })
        put("filmLook", JSONObject().apply {
            put("blend", g.filmLook.blend.toDouble())
            put("stock", g.filmLook.stockIndex)
            put("fmt", g.filmLook.formatIndex)
            put("out", g.filmLook.outputIndex)
            put("prt", g.filmLook.printStockIndex)
            put("sl", g.filmLook.sceneLightIndex)
            put("flt", g.filmLook.lensFilterIndex)
        })
        put("super8", JSONObject().apply {
            put("amt", g.super8.amount.toDouble())
            put("em", g.super8.emulsionIndex)
            put("fps", g.super8.cadenceFps)
            put("soft", g.super8.softness.toDouble())
            put("frame", g.super8.frameEnabled)
        })
        put("effects", JSONObject().apply {
            put("grain", g.effects.grainAmount.toDouble())
            put("hal", g.effects.halationAmount.toDouble())
            put("diff", g.effects.diffusionAmount.toDouble())
            put("bloom", g.effects.bloomIntensity.toDouble())
            put("bloomTh", g.effects.bloomThreshold.toDouble())
            put("bloomRd", g.effects.bloomRadius.toDouble())
            put("bloomWm", g.effects.bloomWarmth.toDouble())
            put("weave", g.effects.gateWeaveAmount.toDouble())
            put("frame", g.effects.cinematicFrameMode)
            put("crt", g.effects.crtAmount.toDouble())
            put("ca", g.effects.chromaticAberration.toDouble())
            put("dist", g.effects.lensDistortion.toDouble())
            put("vig", g.effects.vignetteAmount.toDouble())
        })
        put("crop", JSONObject().apply {
            put("aspect", g.crop.aspectPreset.name)
            put("str", g.crop.straightenDeg.toDouble())
            put("r90", g.crop.rotate90Count)
            put("fh", g.crop.flipH)
            put("fv", g.crop.flipV)
            put("l", g.crop.left.toDouble())
            put("t", g.crop.top.toDouble())
            put("r", g.crop.right.toDouble())
            put("b", g.crop.bottom.toDouble())
        })
        put("maskLayers", JSONArray().apply {
            g.maskLayers.forEach { l ->
                put(JSONObject().apply {
                    put("id", l.id)
                    put("type", l.type.name)
                    put("name", l.name)
                    put("on", l.enabled)
                    put("inv", l.invert)
                    put("fth", l.feather.toDouble())
                    put("op", l.opacity.toDouble())
                    put("cx", l.centerX.toDouble())
                    put("cy", l.centerY.toDouble())
                    put("rx", l.radiusX.toDouble())
                    put("ry", l.radiusY.toDouble())
                    put("ang", l.angleDeg.toDouble())
                    put("exp", l.localGrade.exposure.toDouble())
                    put("con", l.localGrade.contrast.toDouble())
                    put("sat", l.localGrade.saturation.toDouble())
                    put("tmp", l.localGrade.temperature.toDouble())
                    put("tnt", l.localGrade.tint.toDouble())
                    put("qual", JSONObject().apply {
                        put("hc", l.qualifier.hueCenter.toDouble())
                        put("hw", l.qualifier.hueWidth.toDouble())
                        put("sMin", l.qualifier.satMin.toDouble())
                        put("sMax", l.qualifier.satMax.toDouble())
                        put("lMin", l.qualifier.lumMin.toDouble())
                        put("lMax", l.qualifier.lumMax.toDouble())
                        put("soft", l.qualifier.softness.toDouble())
                    })
                    put("strokes", JSONArray().apply {
                        l.drawStrokes.forEach { st ->
                            put(JSONObject().apply {
                                put("x", st.x.toDouble())
                                put("y", st.y.toDouble())
                                put("r", st.radius.toDouble())
                                put("e", st.erase)
                                put("n", st.newStroke)
                            })
                        }
                    })
                })
            }
        })
        put("masterCurve", curveToJson(g.masterCurve))
        put("redCurve", curveToJson(g.redCurve))
        put("greenCurve", curveToJson(g.greenCurve))
        put("blueCurve", curveToJson(g.blueCurve))
        put("hslBands", JSONArray().apply {
            g.hslBands.forEach { b ->
                put(JSONObject().apply {
                    put("h", b.hueShift.toDouble())
                    put("s", b.satShift.toDouble())
                    put("l", b.lumShift.toDouble())
                })
            }
        })
        if (g.nodeWorkflow.enabled && g.nodeWorkflow.nodes.isNotEmpty()) {
            put("nodeWorkflow", nodeGraphToJson(g.nodeWorkflow))
        }
    }

    fun gradeFromJson(o: JSONObject): ColorGradeParams {
        val hslArr = o.optJSONArray("hslBands")
        val hsl = List(8) { idx ->
            val item = hslArr?.optJSONObject(idx)
            if (item != null) {
                HslBandAdjustment(
                    hueShift = item.optDouble("h", 0.0).toFloat(),
                    satShift = item.optDouble("s", 0.0).toFloat(),
                    lumShift = item.optDouble("l", 0.0).toFloat()
                )
            } else HslBandAdjustment()
        }
        val twObj = o.optJSONObject("toneWheels")
        val cgObj = o.optJSONObject("colorGradeTool")
        val cstObj = o.optJSONObject("cst")
        val detObj = o.optJSONObject("details")
        val flObj = o.optJSONObject("filmLook")
        val s8Obj = o.optJSONObject("super8")
        val fxObj = o.optJSONObject("effects")
        val crObj = o.optJSONObject("crop")
        val mlArr = o.optJSONArray("maskLayers")
        val layers = buildList {
            if (mlArr != null) {
                for (i in 0 until mlArr.length()) {
                    val m = mlArr.optJSONObject(i) ?: continue
                    val tp = runCatching { MaskShapeType.valueOf(m.optString("type", MaskShapeType.LINEAR.name)) }
                        .getOrDefault(MaskShapeType.LINEAR)
                    val qObj = m.optJSONObject("qual")
                    val stArr = m.optJSONArray("strokes")
                    val strokes = buildList {
                        if (stArr != null) {
                            for (si in 0 until stArr.length()) {
                                val s = stArr.optJSONObject(si) ?: continue
                                add(
                                    MaskStrokePoint(
                                        x = s.optDouble("x", 0.5).toFloat(),
                                        y = s.optDouble("y", 0.5).toFloat(),
                                        radius = s.optDouble("r", 0.06).toFloat(),
                                        erase = s.optBoolean("e", false),
                                        newStroke = s.optBoolean("n", false)
                                    )
                                )
                            }
                        }
                    }
                    add(
                        MaskLayer(
                            id = m.optString("id", "mask_$i"),
                            type = tp,
                            name = m.optString("name", tp.label),
                            enabled = m.optBoolean("on", true),
                            invert = m.optBoolean("inv", false),
                            feather = m.optDouble("fth", 0.25).toFloat(),
                            opacity = m.optDouble("op", 1.0).toFloat(),
                            centerX = m.optDouble("cx", 0.5).toFloat(),
                            centerY = m.optDouble("cy", 0.5).toFloat(),
                            radiusX = m.optDouble("rx", 0.34).toFloat(),
                            radiusY = m.optDouble("ry", 0.34).toFloat(),
                            angleDeg = m.optDouble("ang", 0.0).toFloat(),
                            drawStrokes = strokes,
                            qualifier = if (qObj == null) MaskQualifierParams() else MaskQualifierParams(
                                hueCenter = qObj.optDouble("hc", 0.55).toFloat(),
                                hueWidth = qObj.optDouble("hw", 0.16).toFloat(),
                                satMin = qObj.optDouble("sMin", 0.15).toFloat(),
                                satMax = qObj.optDouble("sMax", 1.0).toFloat(),
                                lumMin = qObj.optDouble("lMin", 0.05).toFloat(),
                                lumMax = qObj.optDouble("lMax", 0.95).toFloat(),
                                softness = qObj.optDouble("soft", 0.25).toFloat()
                            ),
                            localGrade = MaskLocalGrade(
                                exposure = m.optDouble("exp", 0.0).toFloat(),
                                contrast = m.optDouble("con", 0.0).toFloat(),
                                saturation = m.optDouble("sat", 0.0).toFloat(),
                                temperature = m.optDouble("tmp", 0.0).toFloat(),
                                tint = m.optDouble("tnt", 0.0).toFloat()
                            )
                        )
                    )
                }
            }
        }
        return ColorGradeParams(
            exposure = o.optDouble("exposure", 0.0).toFloat(),
            brightness = o.optDouble("brightness", 0.0).toFloat(),
            contrast = o.optDouble("contrast", 0.0).toFloat(),
            highlights = o.optDouble("highlights", 0.0).toFloat(),
            shadows = o.optDouble("shadows", 0.0).toFloat(),
            whites = o.optDouble("whites", 0.0).toFloat(),
            blacks = o.optDouble("blacks", 0.0).toFloat(),
            temperature = o.optDouble("temperature", 0.0).toFloat(),
            tint = o.optDouble("tint", 0.0).toFloat(),
            saturation = o.optDouble("saturation", 0.0).toFloat(),
            vibrance = o.optDouble("vibrance", 0.0).toFloat(),
            fade = o.optDouble("fade", 0.0).toFloat(),
            lumMix = o.optDouble("lumMix", 1.0).toFloat(),
            liftWheel = wheelFromJson(o.optJSONObject("liftWheel")),
            gammaWheel = wheelFromJson(o.optJSONObject("gammaWheel")),
            gainWheel = wheelFromJson(o.optJSONObject("gainWheel")),
            offsetWheel = wheelFromJson(o.optJSONObject("offsetWheel")),
            toneWheels = if (twObj == null) ToneWheelsParams() else ToneWheelsParams(
                shadow = wheelFromJson(twObj.optJSONObject("sh")),
                midtone = wheelFromJson(twObj.optJSONObject("mid")),
                highlight = wheelFromJson(twObj.optJSONObject("hi")),
                lowRange = twObj.optDouble("lowR", 0.333).toFloat(),
                highRange = twObj.optDouble("highR", 0.550).toFloat()
            ),
            colorGradeTool = if (cgObj == null) ColorGradeToolParams() else ColorGradeToolParams(
                shadows = wheelFromJson(cgObj.optJSONObject("sh")),
                midtones = wheelFromJson(cgObj.optJSONObject("mid")),
                highlights = wheelFromJson(cgObj.optJSONObject("hi")),
                global = wheelFromJson(cgObj.optJSONObject("gl")),
                shadowsEnabled = cgObj.optBoolean("shOn", true),
                midtonesEnabled = cgObj.optBoolean("midOn", true),
                highlightsEnabled = cgObj.optBoolean("hiOn", true),
                globalEnabled = cgObj.optBoolean("glOn", true),
                blending = cgObj.optDouble("blend", 0.60).toFloat(),
                bypassed = cgObj.optBoolean("bypass", false)
            ),
            cst = if (cstObj == null) CstParams() else CstParams(
                inputSpace = runCatching { ColorSpaceOption.valueOf(cstObj.optString("in")) }.getOrDefault(ColorSpaceOption.SRGB_709),
                outputSpace = runCatching { OutputColorSpaceOption.valueOf(cstObj.optString("out")) }.getOrDefault(OutputColorSpaceOption.SRGB_709),
                toneMap = runCatching { ToneMapOption.valueOf(cstObj.optString("tm")) }.getOrDefault(ToneMapOption.NONE)
            ),
            details = if (detObj == null) DetailsParams() else DetailsParams(
                sharpen = detObj.optDouble("sh", 0.0).toFloat(),
                clarity = detObj.optDouble("cl", 0.0).toFloat(),
                noiseReduction = detObj.optDouble("nr", 0.0).toFloat()
            ),
            filmLook = if (flObj == null) FilmLookParams() else FilmLookParams(
                blend = flObj.optDouble("blend", 0.0).toFloat(),
                stockIndex = flObj.optInt("stock", 0),
                formatIndex = flObj.optInt("fmt", 2),
                outputIndex = flObj.optInt("out", 0),
                printStockIndex = flObj.optInt("prt", 0),
                sceneLightIndex = flObj.optInt("sl", 0),
                lensFilterIndex = flObj.optInt("flt", 0)
            ),
            super8 = if (s8Obj == null) Super8Params() else Super8Params(
                amount = s8Obj.optDouble("amt", 0.0).toFloat(),
                emulsionIndex = s8Obj.optInt("em", 0),
                cadenceFps = s8Obj.optInt("fps", 24),
                softness = s8Obj.optDouble("soft", 0.30).toFloat(),
                frameEnabled = s8Obj.optBoolean("frame", false)
            ),
            effects = if (fxObj == null) OpticalEffectsParams() else OpticalEffectsParams(
                grainAmount = fxObj.optDouble("grain", 0.0).toFloat(),
                halationAmount = fxObj.optDouble("hal", 0.0).toFloat(),
                diffusionAmount = fxObj.optDouble("diff", 0.0).toFloat(),
                bloomIntensity = fxObj.optDouble("bloom", 0.0).toFloat(),
                bloomThreshold = fxObj.optDouble("bloomTh", 0.5).toFloat(),
                bloomRadius = fxObj.optDouble("bloomRd", 0.5).toFloat(),
                bloomWarmth = fxObj.optDouble("bloomWm", 0.0).toFloat(),
                gateWeaveAmount = fxObj.optDouble("weave", 0.0).toFloat(),
                cinematicFrameMode = fxObj.optInt("frame", 0),
                crtAmount = fxObj.optDouble("crt", 0.0).toFloat(),
                chromaticAberration = fxObj.optDouble("ca", 0.0).toFloat(),
                lensDistortion = fxObj.optDouble("dist", 0.0).toFloat(),
                vignetteAmount = fxObj.optDouble("vig", 0.0).toFloat()
            ),
            crop = if (crObj == null) CropTransformParams() else CropTransformParams(
                aspectPreset = runCatching { CropAspectPreset.valueOf(crObj.optString("aspect")) }.getOrDefault(CropAspectPreset.ORIGINAL),
                straightenDeg = crObj.optDouble("str", 0.0).toFloat(),
                rotate90Count = crObj.optInt("r90", 0),
                flipH = crObj.optBoolean("fh", false),
                flipV = crObj.optBoolean("fv", false),
                left = crObj.optDouble("l", 0.0).toFloat(),
                top = crObj.optDouble("t", 0.0).toFloat(),
                right = crObj.optDouble("r", 1.0).toFloat(),
                bottom = crObj.optDouble("b", 1.0).toFloat()
            ),
            masterCurve = curveFromJson(o.optJSONArray("masterCurve")),
            redCurve = curveFromJson(o.optJSONArray("redCurve")),
            greenCurve = curveFromJson(o.optJSONArray("greenCurve")),
            blueCurve = curveFromJson(o.optJSONArray("blueCurve")),
            hslBands = hsl,
            maskLayers = layers,
            lutId = o.optString("lutId").takeIf { it.isNotBlank() },
            lutName = o.optString("lutName").takeIf { it.isNotBlank() },
            lutIntensity = o.optDouble("lutIntensity", 1.0).toFloat(),
            lutStackEnabled = o.optBoolean("lutStackEnabled", false),
            lut2Id = o.optString("lut2Id").takeIf { it.isNotBlank() },
            lut2Name = o.optString("lut2Name").takeIf { it.isNotBlank() },
            lut2Intensity = o.optDouble("lut2Intensity", 0.65).toFloat(),
            nodeWorkflow = o.optJSONObject("nodeWorkflow")?.let { nodeGraphFromJson(it) } ?: ColorNodeGraph()
        )
    }

    private fun nodeGraphToJson(g: ColorNodeGraph): JSONObject = JSONObject().apply {
        put("enabled", g.enabled)
        put("selected", g.selectedNodeId)
        put("nodes", JSONArray().apply { g.nodes.forEach { put(nodeToJson(it)) } })
        put("links", JSONArray().apply { g.links.forEach { put(linkToJson(it)) } })
    }

    private fun nodeToJson(n: ColorWorkflowNode): JSONObject = JSONObject().apply {
        put("id", n.id)
        put("idx", n.indexNumber)
        put("type", n.type.name)
        put("label", n.label)
        put("x", n.posX.toDouble())
        put("y", n.posY.toDouble())
        put("bypass", n.bypassed)
        put("solo", n.soloHighlight)
        put("op", n.nodeOpacity.toDouble())
        put("kGain", n.keyGain.toDouble())
        put("kOff", n.keyOffset.toDouble())
        put("kInv", n.keyInvert)
        put("blend", n.blendMode.name)
        put("kOp", n.keyMixOp.name)
        put("splCh", n.splitChannel.name)
        put("splYc", n.splitYCbCr)
        put("params", gradeToJson(n.params.copy(nodeWorkflow = ColorNodeGraph())))
        if (n.subNodes.isNotEmpty()) {
            put("subNodes", JSONArray().apply { n.subNodes.forEach { put(nodeToJson(it)) } })
            put("subLinks", JSONArray().apply { n.subLinks.forEach { put(linkToJson(it)) } })
        }
    }

    private fun linkToJson(l: ColorNodeLink): JSONObject = JSONObject().apply {
        put("id", l.id)
        put("from", l.fromNodeId)
        put("to", l.toNodeId)
        put("pin", l.pinType.name)
        put("slot", l.toSlot)
    }

    private fun nodeGraphFromJson(o: JSONObject): ColorNodeGraph {
        val nodesArr = o.optJSONArray("nodes")
        val linksArr = o.optJSONArray("links")
        return ColorNodeGraph(
            enabled = o.optBoolean("enabled", false),
            selectedNodeId = o.optString("selected", "n1"),
            nodes = nodesListFromJson(nodesArr),
            links = linksListFromJson(linksArr)
        )
    }

    private fun nodesListFromJson(arr: JSONArray?): List<ColorWorkflowNode> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val n = arr.optJSONObject(i) ?: continue
                add(
                    ColorWorkflowNode(
                        id = n.optString("id", "n$i"),
                        indexNumber = n.optInt("idx", i),
                        type = runCatching { ColorNodeType.valueOf(n.optString("type")) }.getOrDefault(ColorNodeType.SERIAL),
                        label = n.optString("label", "Node $i"),
                        posX = n.optDouble("x", 0.0).toFloat(),
                        posY = n.optDouble("y", 0.0).toFloat(),
                        bypassed = n.optBoolean("bypass", false),
                        soloHighlight = n.optBoolean("solo", false),
                        nodeOpacity = n.optDouble("op", 1.0).toFloat(),
                        keyGain = n.optDouble("kGain", 1.0).toFloat(),
                        keyOffset = n.optDouble("kOff", 0.0).toFloat(),
                        keyInvert = n.optBoolean("kInv", false),
                        blendMode = runCatching { NodeBlendMode.valueOf(n.optString("blend")) }.getOrDefault(NodeBlendMode.NORMAL),
                        keyMixOp = runCatching { KeyMixOp.valueOf(n.optString("kOp")) }.getOrDefault(KeyMixOp.ADD),
                        splitChannel = runCatching { NodeSplitChannel.valueOf(n.optString("splCh")) }.getOrDefault(NodeSplitChannel.LUMA),
                        splitYCbCr = n.optBoolean("splYc", false),
                        params = n.optJSONObject("params")?.let { gradeFromJson(it) } ?: ColorGradeParams(),
                        subNodes = nodesListFromJson(n.optJSONArray("subNodes")),
                        subLinks = linksListFromJson(n.optJSONArray("subLinks"))
                    )
                )
            }
        }
    }

    private fun linksListFromJson(arr: JSONArray?): List<ColorNodeLink> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val l = arr.optJSONObject(i) ?: continue
                add(
                    ColorNodeLink(
                        id = l.optString("id", "l_$i"),
                        fromNodeId = l.optString("from"),
                        toNodeId = l.optString("to"),
                        pinType = runCatching { NodePinType.valueOf(l.optString("pin")) }.getOrDefault(NodePinType.RGB),
                        toSlot = l.optInt("slot", 0)
                    )
                )
            }
        }
    }

    private fun wheelToJson(w: ColorWheelValue): JSONObject = JSONObject().apply {
        put("r", w.r.toDouble())
        put("g", w.g.toDouble())
        put("b", w.b.toDouble())
        put("l", w.luma.toDouble())
    }

    private fun wheelFromJson(o: JSONObject?): ColorWheelValue {
        if (o == null) return ColorWheelValue()
        return ColorWheelValue(
            r = o.optDouble("r", 0.0).toFloat(),
            g = o.optDouble("g", 0.0).toFloat(),
            b = o.optDouble("b", 0.0).toFloat(),
            luma = o.optDouble("l", 0.0).toFloat()
        )
    }

    private fun curveToJson(pts: List<CurvePoint>): JSONArray = JSONArray().apply {
        pts.forEach { p ->
            put(JSONObject().apply {
                put("x", p.x.toDouble())
                put("y", p.y.toDouble())
            })
        }
    }

    private fun curveFromJson(arr: JSONArray?): List<CurvePoint> {
        if (arr == null || arr.length() < 2) return ColorGradeParams.defaultCurve()
        return buildList {
            for (i in 0 until arr.length()) {
                val p = arr.getJSONObject(i)
                add(CurvePoint(p.getDouble("x").toFloat(), p.getDouble("y").toFloat()))
            }
        }
    }
}
