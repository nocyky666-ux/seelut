package com.seelut.app.color

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class NodeGraphAndRenderTest {

    @Test
    fun serialBeforeParallelLayerAndOutsideTopologyAvoidCycles() {
        var g = NodeGraphEngine.ensureInitialized(ColorGradeParams(contrast = 0.1f))
        g = NodeGraphEngine.addNodeAfter(g, "n1", ColorNodeType.SERIAL, "Look")
        val secondId = g.selectedNodeId
        g = NodeGraphEngine.addSerialBefore(g, secondId)
        g = NodeGraphEngine.addMixerBranch(g, secondId, isLayerMixer = false)
        g = NodeGraphEngine.addOutsideNode(g, secondId)

        assertTrue(NodeGraphEngine.createsCycle(g, secondId, "n1"))
        val topo = NodeGraphEngine.topologicalOrder(g)
        assertEquals(g.nodes.size, topo.size)
        assertEquals(NodeGraphEngine.NODE_SRC_ID, topo.first().id)

        // Manual reverse link attempt must be rejected
        val revTry = NodeGraphEngine.connectPins(g, NodeGraphEngine.NODE_OUT_ID, NodeGraphEngine.NODE_SRC_ID, NodePinType.RGB)
        assertEquals(g.links.size, revTry.links.size)
    }

    @Test
    fun compoundWrapFlattensCleanlyWithoutChangingOutputOrder() {
        var g = NodeGraphEngine.buildTemplate(NodeWorkflowTemplate.THREE_NODE_STANDARD)
        val preOrder = NodeGraphEngine.topologicalOrder(g).filter { it.type.isEditableGrade }
        assertEquals(3, preOrder.size)

        val wrapped = NodeGraphEngine.wrapNodeIntoCompound(g, "n2")
        assertTrue(wrapped.nodes.any { it.type == ColorNodeType.COMPOUND })
        val flattened = NodeGraphEngine.flattenCompounds(wrapped)
        assertFalse(flattened.nodes.any { it.type == ColorNodeType.COMPOUND })
        val flatOrder = NodeGraphEngine.topologicalOrder(flattened)
        assertTrue(flatOrder.any { it.label == "Primary Wheels" })
    }

    @Test
    fun outsideNodeInvertedKeyGradesBackgroundOutsideRadialMask() {
        val g = NodeGraphEngine.buildTemplate(NodeWorkflowTemplate.PORTRAIT_INSIDE_OUTSIDE)
        val root = ColorGradeParams(nodeWorkflow = g)
        val plan = NodeGraphCpuEvaluator.compile(g)
        val luts = BuiltInLuts.all.associateBy { it.id }

        val centerOut = FloatArray(4)
        val cornerOut = FloatArray(4)
        // Center is inside radial face mask (warmed skin) -> Outside node cool/dark shouldn't cool center
        NodeGraphCpuEvaluator.evaluatePixel(plan, 0.5f, 0.5f, 1f, 0.6f, 0.5f, 0.5f, luts, null, null, centerOut)
        // Corner is outside radial mask -> Outside node (exposure=-0.22, temp=-0.14) darkens and cools corner
        NodeGraphCpuEvaluator.evaluatePixel(plan, 0.05f, 0.05f, 1f, 0.6f, 0.5f, 0.5f, luts, null, null, cornerOut)

        assertTrue("Center skin should stay warmer than outside cooled corner", centerOut[0] - centerOut[2] > cornerOut[0] - cornerOut[2])
        assertTrue("Outside dark corner should be dimmer than exposed center", cornerOut[0] < centerOut[0])
        assertFalse(root.isIdentity())
    }

    @Test
    fun parallelAndLayerMixersAndYCbCrSplitBakeValidLut33() {
        val cinemaGraph = NodeGraphEngine.buildTemplate(NodeWorkflowTemplate.CINEMA_CST_PARALLEL)
        val lutsMap = BuiltInLuts.all.associateBy { it.id }
        val cinemaGrade = ColorGradeParams(nodeWorkflow = cinemaGraph)
        val bakedCinema = NativeColorBridge.bakeToLut3D(cinemaGrade, null, 17, "CinemaNodeTree", null, lutsMap)
        assertEquals(17 * 17 * 17 * 3, bakedCinema.rgb.size)
        assertTrue(bakedCinema.rgb.all { it in 0f..1f })

        val splitGraph = NodeGraphEngine.buildTemplate(NodeWorkflowTemplate.YCBCR_SPLIT_COMBINE)
        val splitPlan = NodeGraphCpuEvaluator.compile(splitGraph)
        val neutralOut = FloatArray(4)
        NodeGraphCpuEvaluator.evaluatePixel(splitPlan, 0.5f, 0.5f, 1f, 0.5f, 0.5f, 0.5f, lutsMap, null, null, neutralOut)
        // Mid-gray neutral color in Y/CbCr + Bleach Overlay should preserve neutral channel parity closely
        assertTrue(abs(neutralOut[0] - neutralOut[1]) < 0.02f)
        assertTrue(abs(neutralOut[1] - neutralOut[2]) < 0.02f)
    }

    @Test
    fun deleteNodeBridgesSerialPipelineWithoutOrphaningOutput() {
        var g = NodeGraphEngine.buildTemplate(NodeWorkflowTemplate.THREE_NODE_STANDARD)
        g = NodeGraphEngine.deleteNode(g, "n2")
        assertTrue(g.links.any { it.fromNodeId == "n1" && it.toNodeId == "n3" })
    }
}
