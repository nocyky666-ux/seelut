package com.seelut.app.project

import android.content.Context
import com.seelut.app.color.ColorGradeParams
import com.seelut.app.color.ColorWheelValue
import com.seelut.app.color.CurvePoint
import com.seelut.app.color.HslBandAdjustment
import com.seelut.app.color.Lut3D
import com.seelut.app.color.LutParser
import com.seelut.app.color.MaskParams
import com.seelut.app.color.MaskShapeType
import com.seelut.app.ui.glass.GlassConfig
import com.seelut.app.ui.glass.GlassPreset
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class SavedProject(
    val id: String,
    val name: String,
    val photoUriString: String?,
    val updatedAtMillis: Long,
    val grade: ColorGradeParams
)

class ProjectRepository(context: Context) {

    private val rootDir = File(context.filesDir, "seelut_data").apply { mkdirs() }
    private val customLutsDir = File(rootDir, "luts").apply { mkdirs() }
    private val glassFile = File(rootDir, "glass_config.json")
    private val projectsFile = File(rootDir, "projects.json")

    fun loadGlassConfig(): GlassConfig {
        if (!glassFile.exists()) return GlassConfig.Clear
        return runCatching {
            val o = JSONObject(glassFile.readText())
            GlassConfig(
                preset = GlassPreset.valueOf(o.optString("preset", GlassPreset.CLEAR.name)),
                transparency = o.optDouble("transparency", 0.92).toFloat(),
                blurDp = o.optDouble("blurDp", 2.0).toFloat(),
                refraction = o.optDouble("refraction", 70.0).toFloat(),
                rimWidthDp = o.optDouble("rimWidthDp", 0.8).toFloat(),
                rimShine = o.optDouble("rimShine", 0.75).toFloat(),
                chromaticDispersion = o.optDouble("chromaticDispersion", 0.15).toFloat(),
                tintColorArgb = o.optInt("tintColorArgb", 0xFFFFFFFF.toInt()),
                tintStrength = o.optDouble("tintStrength", 0.08).toFloat(),
                backdropSaturation = o.optDouble("backdropSaturation", 1.25).toFloat(),
                cornerRadiusDp = o.optDouble("cornerRadiusDp", 28.0).toFloat(),
                shadowStrength = o.optDouble("shadowStrength", 0.22).toFloat(),
                animationSpeed = o.optDouble("animationSpeed", 1.0).toFloat(),
                springFlexibility = o.optDouble("springFlexibility", 0.6).toFloat()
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
                    add(
                        SavedProject(
                            id = o.getString("id"),
                            name = o.getString("name"),
                            photoUriString = o.optString("photoUriString").takeIf { it.isNotBlank() },
                            updatedAtMillis = o.optLong("updatedAtMillis"),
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
        val trimmed = current.take(20)
        val arr = JSONArray()
        for (p in trimmed) {
            arr.put(
                JSONObject().apply {
                    put("id", p.id)
                    put("name", p.name)
                    put("photoUriString", p.photoUriString ?: "")
                    put("updatedAtMillis", p.updatedAtMillis)
                    put("grade", gradeToJson(p.grade))
                }
            )
        }
        projectsFile.writeText(arr.toString(2))
    }

    fun saveCustomLut(lut: Lut3D) {
        val safeName = lut.id.replace(Regex("[^a-zA-Z0-9._-]"), "_") + ".cube"
        File(customLutsDir, safeName).writeText(LutParser.exportCube(lut))
    }

    fun loadCustomLuts(): List<Lut3D> {
        val files = customLutsDir.listFiles { f -> f.extension.equals("cube", ignoreCase = true) } ?: return emptyList()
        return files.mapNotNull { file ->
            runCatching {
                LutParser.parseCube(file.readText(), file.nameWithoutExtension)
                    .copy(id = file.nameWithoutExtension, isBuiltIn = false)
            }.getOrNull()
        }
    }

    private fun gradeToJson(g: ColorGradeParams): JSONObject = JSONObject().apply {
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
        put("lutId", g.lutId ?: "")
        put("lutName", g.lutName ?: "")
        put("lutIntensity", g.lutIntensity.toDouble())
        put("liftWheel", wheelToJson(g.liftWheel))
        put("gammaWheel", wheelToJson(g.gammaWheel))
        put("gainWheel", wheelToJson(g.gainWheel))
        put("offsetWheel", wheelToJson(g.offsetWheel))
        put("mask", JSONObject().apply {
            put("type", g.mask.type.name)
            put("cx", g.mask.centerX.toDouble())
            put("cy", g.mask.centerY.toDouble())
            put("rx", g.mask.radiusX.toDouble())
            put("ry", g.mask.radiusY.toDouble())
            put("angle", g.mask.angleDeg.toDouble())
            put("feather", g.mask.feather.toDouble())
            put("invert", g.mask.invert)
            put("overlay", g.mask.showOverlay)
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
    }

    private fun gradeFromJson(o: JSONObject): ColorGradeParams {
        val hslArr = o.optJSONArray("hslBands")
        val hsl = List(8) { idx ->
            val item = hslArr?.optJSONObject(idx)
            if (item != null) {
                HslBandAdjustment(
                    hueShift = item.optDouble("h", 0.0).toFloat(),
                    satShift = item.optDouble("s", 0.0).toFloat(),
                    lumShift = item.optDouble("l", 0.0).toFloat()
                )
            } else {
                HslBandAdjustment()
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
            liftWheel = wheelFromJson(o.optJSONObject("liftWheel")),
            gammaWheel = wheelFromJson(o.optJSONObject("gammaWheel")),
            gainWheel = wheelFromJson(o.optJSONObject("gainWheel")),
            offsetWheel = wheelFromJson(o.optJSONObject("offsetWheel")),
            masterCurve = curveFromJson(o.optJSONArray("masterCurve")),
            redCurve = curveFromJson(o.optJSONArray("redCurve")),
            greenCurve = curveFromJson(o.optJSONArray("greenCurve")),
            blueCurve = curveFromJson(o.optJSONArray("blueCurve")),
            hslBands = hsl,
            mask = maskFromJson(o.optJSONObject("mask")),
            lutId = o.optString("lutId").takeIf { it.isNotBlank() },
            lutName = o.optString("lutName").takeIf { it.isNotBlank() },
            lutIntensity = o.optDouble("lutIntensity", 1.0).toFloat()
        )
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

    private fun maskFromJson(o: JSONObject?): MaskParams {
        if (o == null) return MaskParams()
        val type = runCatching { MaskShapeType.valueOf(o.optString("type", MaskShapeType.NONE.name)) }
            .getOrDefault(MaskShapeType.NONE)
        return MaskParams(
            type = type,
            centerX = o.optDouble("cx", 0.5).toFloat(),
            centerY = o.optDouble("cy", 0.5).toFloat(),
            radiusX = o.optDouble("rx", 0.35).toFloat(),
            radiusY = o.optDouble("ry", 0.35).toFloat(),
            angleDeg = o.optDouble("angle", 0.0).toFloat(),
            feather = o.optDouble("feather", 0.25).toFloat(),
            invert = o.optBoolean("invert", false),
            showOverlay = o.optBoolean("overlay", true)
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
