package com.seelut.app.ai

import com.seelut.app.color.*
import com.seelut.app.project.SavedProject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalAiAndMcpTest {

    @Test
    fun colorSignatureCapturesWarmDarkVsCoolBrightDistinction() {
        val w = 32
        val h = 32
        val targetRgba = ByteArray(w * h * 4)
        val refRgba = ByteArray(w * h * 4)
        for (i in 0 until w * h) {
            // Neutral flat mid-gray target
            targetRgba[i * 4 + 0] = 128.toByte()
            targetRgba[i * 4 + 1] = 128.toByte()
            targetRgba[i * 4 + 2] = 128.toByte()
            targetRgba[i * 4 + 3] = 255.toByte()

            // Warm golden amber reference with slightly elevated black fade & highlights
            refRgba[i * 4 + 0] = 195.toByte()
            refRgba[i * 4 + 1] = 148.toByte()
            refRgba[i * 4 + 2] = 88.toByte()
            refRgba[i * 4 + 3] = 255.toByte()
        }

        val tgtSig = NativeColorBridge.analyzeColorSignatureKotlin(targetRgba, w, h)
        val refSig = NativeColorBridge.analyzeColorSignatureKotlin(refRgba, w, h)
        assertEquals(68, tgtSig.size)
        assertEquals(68, refSig.size)

        val refTree = NodeGraphEngine.buildTemplate(NodeWorkflowTemplate.CINEMA_CST_PARALLEL)
        val refProject = SavedProject(
            id = "ref_1",
            name = "Sunset Film Ref",
            photoUriString = null,
            grade = ColorGradeParams(
                lutId = "amber_tide",
                lutName = "Amber Tide",
                lutIntensity = 0.8f,
                nodeWorkflow = refTree
            )
        )

        val match = LocalColorMatchAi.matchFromSignatures(
            tgtSig = tgtSig,
            refSig = refSig,
            referenceLabel = refProject.name,
            luts = BuiltInLuts.all,
            referenceProject = refProject,
            options = AiColorMatchOptions()
        )

        assertTrue("Matched temperature should warm neutral target: ${match.matchedGrade.temperature}", match.matchedGrade.temperature > 0.1f)
        assertTrue("Matched LUT should inherit Reference Project LUT", match.matchedGrade.lutId == "amber_tide")
        assertTrue("Generated DaVinci workflow must be enabled", match.matchedGrade.nodeWorkflow.enabled)
        assertTrue(
            "Generated node graph should inherit Ref Tree Compound Node",
            match.matchedGrade.nodeWorkflow.nodes.any { it.type == ColorNodeType.COMPOUND && it.subNodes.isNotEmpty() }
        )
        assertTrue(match.summaryLines.isNotEmpty())
    }
}
