package com.seelut.app.color

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Pure Kotlin / JVM CPU evaluator for complex DaVinci node graphs (Serial, Outside,
 * Parallel Mixer, Layer Mixer, Key Mixer, Splitter/Combiner, CST, LUT, Compound),
 * backing multi-node .cube 3D LUT baking, JVM unit tests, and non-GL fallback renders.
 */
object NodeGraphCpuEvaluator {

    internal data class CompiledPlan(
        val ordered: List<ColorWorkflowNode>,
        val flatLinks: List<ColorNodeLink>,
        val nodeCurves: Map<String, ByteArray>,
        val rgbInputsByDest: Map<String, List<ColorNodeLink>>,
        val keyInputByDest: Map<String, List<ColorNodeLink>>
    )

    internal fun compile(graph: ColorNodeGraph): CompiledPlan {
        val flat = NodeGraphEngine.flattenCompounds(graph)
        val ordered = NodeGraphEngine.topologicalOrder(flat)
        val curves = HashMap<String, ByteArray>()
        ordered.forEach { n ->
            if (n.type.isEditableGrade) {
                curves[n.id] = n.params.buildCurveRgbaBytes()
            }
        }
        return CompiledPlan(
            ordered = ordered,
            flatLinks = flat.links,
            nodeCurves = curves,
            rgbInputsByDest = flat.links.filter { it.pinType == NodePinType.RGB }.groupBy { it.toNodeId },
            keyInputByDest = flat.links.filter { it.pinType == NodePinType.KEY }.groupBy { it.toNodeId }
        )
    }

    internal fun evaluatePixel(
        plan: CompiledPlan,
        u: Float,
        v: Float,
        aspect: Float,
        srcR: Float,
        srcG: Float,
        srcB: Float,
        lutsMap: Map<String, Lut3D>,
        fallbackLut1: Lut3D?,
        fallbackLut2: Lut3D?,
        outRgba: FloatArray,
        spatialDrawMaps: Map<String, FloatArray> = emptyMap(),
        drawSize: Int = 256
    ) {
        // nodeOutputs holds [R, G, B, AlphaMatte]
        val nodeOuts = HashMap<String, FloatArray>(plan.ordered.size + 2)
        val srcVal = floatArrayOf(srcR, srcG, srcB, 1f)
        nodeOuts[NodeGraphEngine.NODE_SRC_ID] = srcVal
        val tmpRgb = FloatArray(3)

        for (node in plan.ordered) {
            if (node.id == NodeGraphEngine.NODE_SRC_ID || node.id == NodeGraphEngine.NODE_OUT_ID) continue
            val inRgbLinks = plan.rgbInputsByDest[node.id].orEmpty().sortedBy { it.toSlot }
            val primaryIn = inRgbLinks.firstOrNull()?.let { nodeOuts[it.fromNodeId] } ?: srcVal
            val inKeyLinks = plan.keyInputByDest[node.id].orEmpty()
            val externalKey = inKeyLinks.firstOrNull()?.let { nodeOuts[it.fromNodeId] }

            if (node.bypassed) {
                nodeOuts[node.id] = primaryIn
                continue
            }

            val result: FloatArray = when (node.type) {
                ColorNodeType.PARALLEL -> {
                    val inputs = inRgbLinks.mapNotNull { nodeOuts[it.fromNodeId] }.take(4)
                    val base = findCommonBase(node.id, inRgbLinks.map { it.fromNodeId }, plan.flatLinks, nodeOuts)
                        ?: primaryIn
                    var r = base[0]
                    var g = base[1]
                    var b = base[2]
                    var maxA = 0f
                    for (inp in inputs) {
                        r += (inp[0] - base[0])
                        g += (inp[1] - base[1])
                        b += (inp[2] - base[2])
                        maxA = max(maxA, inp[3])
                    }
                    floatArrayOf(r.coerceIn(0f, 1f), g.coerceIn(0f, 1f), b.coerceIn(0f, 1f), maxA.coerceIn(0f, 1f))
                }

                ColorNodeType.LAYER -> {
                    val inputs = inRgbLinks.mapNotNull { nodeOuts[it.fromNodeId] }
                    val bot = inputs.getOrNull(0) ?: primaryIn
                    val top = inputs.getOrNull(1) ?: bot
                    val rawK = externalKey?.get(3) ?: top[3]
                    var k = ((rawK + node.keyOffset) * node.keyGain).coerceIn(0f, 1f)
                    if (node.keyInvert) k = 1f - k
                    val w = (k * node.nodeOpacity).coerceIn(0f, 1f)
                    val br = applyBlendCh(bot[0], top[0], node.blendMode)
                    val bg = applyBlendCh(bot[1], top[1], node.blendMode)
                    val bb = applyBlendCh(bot[2], top[2], node.blendMode)
                    floatArrayOf(
                        (bot[0] + (br - bot[0]) * w).coerceIn(0f, 1f),
                        (bot[1] + (bg - bot[1]) * w).coerceIn(0f, 1f),
                        (bot[2] + (bb - bot[2]) * w).coerceIn(0f, 1f),
                        max(bot[3], k).coerceIn(0f, 1f)
                    )
                }

                ColorNodeType.KEY_MIXER -> {
                    val inputs = (inKeyLinks + inRgbLinks).sortedBy { it.toSlot }
                        .mapNotNull { nodeOuts[it.fromNodeId] }
                        .take(4)
                    var res = inputs.firstOrNull()?.get(3) ?: 0f
                    when (node.keyMixOp) {
                        KeyMixOp.SUBTRACT -> for (i in 1 until inputs.size) res = (res - inputs[i][3]).coerceIn(0f, 1f)
                        KeyMixOp.INTERSECT -> for (i in 1 until inputs.size) res = min(res, inputs[i][3])
                        KeyMixOp.XOR -> if (inputs.size >= 2) res = abs(res - inputs[1][3])
                        KeyMixOp.ADD -> for (i in 1 until inputs.size) res = max(res, inputs[i][3])
                    }
                    res = ((res + node.keyOffset) * node.keyGain).coerceIn(0f, 1f)
                    if (node.keyInvert) res = 1f - res
                    floatArrayOf(res, res, res, res)
                }

                ColorNodeType.SPLITTER -> primaryIn

                ColorNodeType.COMBINER -> {
                    val inputs = inRgbLinks.mapNotNull { nodeOuts[it.fromNodeId] }.take(3)
                    val c0 = inputs.getOrNull(0) ?: primaryIn
                    val c1 = inputs.getOrNull(1) ?: c0
                    val c2 = inputs.getOrNull(2) ?: c1
                    if (node.splitYCbCr) {
                        val y = 0.2126f * c0[0] + 0.7152f * c0[1] + 0.0722f * c0[2]
                        val yCh = 0.2126f * c1[0] + 0.7152f * c1[1] + 0.0722f * c1[2]
                        floatArrayOf(
                            (y + (c1[0] - yCh)).coerceIn(0f, 1f),
                            (y + (c1[1] - yCh)).coerceIn(0f, 1f),
                            (y + (c1[2] - yCh)).coerceIn(0f, 1f),
                            max(c0[3], c1[3])
                        )
                    } else {
                        floatArrayOf(
                            c0[0].coerceIn(0f, 1f),
                            c1[1].coerceIn(0f, 1f),
                            c2[2].coerceIn(0f, 1f),
                            max(c0[3], max(c1[3], c2[3]))
                        )
                    }
                }

                else -> {
                    val p = node.params
                    val l1 = p.lutId?.let { lutsMap[it] ?: if (fallbackLut1?.id == it) fallbackLut1 else null }
                    val l2 = if (p.lutStackEnabled) {
                        p.lut2Id?.let { lutsMap[it] ?: if (fallbackLut2?.id == it) fallbackLut2 else null }
                    } else null
                    val curves = plan.nodeCurves[node.id] ?: p.buildCurveRgbaBytes()

                    NativeColorBridge.gradePixelKotlin(primaryIn[0], primaryIn[1], primaryIn[2], p, curves, l1, tmpRgb, l2)
                    var fr = tmpRgb[0]
                    var fg = tmpRgb[1]
                    var fb = tmpRgb[2]

                    val layers = p.effectiveMaskLayers()
                    var ownMatte = 1f
                    if (layers.isNotEmpty()) {
                        var maxW = 0f
                        var hasLocal = false
                        val drawMap = spatialDrawMaps[node.id]
                        for (layer in layers) {
                            val w = NativeColorBridge.computeMaskLayerWeight(
                                u, v, aspect, primaryIn[0], primaryIn[1], primaryIn[2],
                                layer, drawMap, drawSize, drawSize
                            )
                            maxW = max(maxW, w)
                            if (w > 1e-4f && !layer.localGrade.isIdentity()) {
                                hasLocal = true
                                val loc = NativeColorBridge.applyLocalMaskGrade(fr, fg, fb, layer.localGrade)
                                fr += (loc[0] - fr) * w
                                fg += (loc[1] - fg) * w
                                fb += (loc[2] - fb) * w
                            }
                        }
                        if (!hasLocal) {
                            fr = primaryIn[0] + (fr - primaryIn[0]) * maxW
                            fg = primaryIn[1] + (fg - primaryIn[1]) * maxW
                            fb = primaryIn[2] + (fb - primaryIn[2]) * maxW
                        }
                        ownMatte = maxW.coerceIn(0f, 1f)
                    }

                    val hasExt = externalKey != null || node.keyInvert || node.nodeOpacity < 0.999f ||
                        abs(node.keyGain - 1f) > 1e-3f || abs(node.keyOffset) > 1e-3f
                    if (hasExt) {
                        val rawK = externalKey?.get(3) ?: ownMatte
                        var k = ((rawK + node.keyOffset) * node.keyGain).coerceIn(0f, 1f)
                        if (node.keyInvert) k = 1f - k
                        val mixW = (k * node.nodeOpacity).coerceIn(0f, 1f)
                        floatArrayOf(
                            primaryIn[0] + (fr - primaryIn[0]) * mixW,
                            primaryIn[1] + (fg - primaryIn[1]) * mixW,
                            primaryIn[2] + (fb - primaryIn[2]) * mixW,
                            k
                        )
                    } else {
                        floatArrayOf(fr, fg, fb, ownMatte)
                    }
                }
            }
            nodeOuts[node.id] = result
        }

        val finalPx = plan.rgbInputsByDest[NodeGraphEngine.NODE_OUT_ID]
            .orEmpty().firstOrNull()?.let { nodeOuts[it.fromNodeId] }
            ?: plan.ordered.lastOrNull { it.id != NodeGraphEngine.NODE_SRC_ID && it.id != NodeGraphEngine.NODE_OUT_ID }
                ?.let { nodeOuts[it.id] }
            ?: srcVal
        outRgba[0] = finalPx[0].coerceIn(0f, 1f)
        outRgba[1] = finalPx[1].coerceIn(0f, 1f)
        outRgba[2] = finalPx[2].coerceIn(0f, 1f)
        outRgba[3] = finalPx[3].coerceIn(0f, 1f)
    }

    private fun findCommonBase(
        mixerId: String,
        branchIds: List<String>,
        links: List<ColorNodeLink>,
        outputs: Map<String, FloatArray>
    ): FloatArray? {
        if (branchIds.isEmpty()) return null
        val p0 = links.firstOrNull { it.toNodeId == branchIds.first() && it.pinType == NodePinType.RGB && it.fromNodeId != mixerId }?.fromNodeId
        if (p0 != null && branchIds.all { bid -> links.any { it.fromNodeId == p0 && it.toNodeId == bid && it.pinType == NodePinType.RGB } }) {
            return outputs[p0]
        }
        return outputs[p0]
    }

    private fun applyBlendCh(base: Float, top: Float, mode: NodeBlendMode): Float = when (mode) {
        NodeBlendMode.NORMAL -> top
        NodeBlendMode.MULTIPLY -> base * top
        NodeBlendMode.SCREEN -> 1f - (1f - base) * (1f - top)
        NodeBlendMode.OVERLAY -> if (base < 0.5f) 2f * base * top else 1f - 2f * (1f - base) * (1f - top)
        NodeBlendMode.SOFT_LIGHT -> if (top < 0.5f) {
            2f * base * top + base * base * (1f - 2f * top)
        } else {
            sqrt(max(0f, base)) * (2f * top - 1f) + 2f * base * (1f - top)
        }
        NodeBlendMode.HARD_LIGHT -> if (top < 0.5f) 2f * base * top else 1f - 2f * (1f - base) * (1f - top)
        NodeBlendMode.ADD -> (base + top).coerceIn(0f, 1f)
        NodeBlendMode.COLOR_DODGE -> (base / max(0.005f, 1f - top)).coerceIn(0f, 1f)
        NodeBlendMode.DIFFERENCE -> abs(base - top)
    }
}
