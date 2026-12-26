package com.seelut.app.color

import android.content.Context
import android.opengl.GLES11Ext
import android.opengl.GLES30
import com.seelut.app.R
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pooled multi-pass OpenGL ES 3.0 DAG executor for DaVinci-style complex color node workflows.
 * Shared identically across live 60fps Video/Photo TextureView stage, offscreen still export,
 * node thumbnail generation, and hardware H.264 MediaCodec video export.
 */
internal class NodeGraphGlExecutor(private val context: Context) {

    private class FboSlot(val fboId: Int, val texId: Int, var inUse: Boolean = false)

    private var initialized = false
    private var fboVao = 0
    private var fboVbo = 0
    private var mixerProgram = 0

    // Mixer shader uniforms
    private var uTexBase = -1
    private var uTexIn0 = -1
    private var uTexIn1 = -1
    private var uTexIn2 = -1
    private var uTexIn3 = -1
    private var uKeyTex = -1
    private var uMode = -1
    private var uInputCount = -1
    private var uOpMode = -1
    private var uHasExternalKey = -1
    private var uKeyInvert = -1
    private var uKeyGain = -1
    private var uKeyOffset = -1
    private var uOpacity = -1
    private var uSplitPos = -1
    private var uSplitAxis = -1
    private var uHighlightMode = -1

    // Shared auxiliary grading textures for node passes
    private var nodeCurveTex = 0
    private var nodeLut1Tex = 0
    private var nodeLut2Tex = 0
    private var nodeDrawTex = 0
    private var cachedLut1Key: String? = null
    private var cachedLut2Key: String? = null
    private var cachedCurveBytes: ByteArray? = null
    private var cachedDrawSig = Int.MIN_VALUE

    private val fboPool = mutableListOf<FboSlot>()
    private var poolW = 0
    private var poolH = 0

    private fun ensureInitialized() {
        if (initialized) return
        // Standard FBO orientation quad: vStageUv=(0,0) maps to gl_Position=(-1,-1) = FBO row t=0
        val quad = floatArrayOf(
            -1f, -1f, 0f, 0f,
             1f, -1f, 1f, 0f,
            -1f,  1f, 0f, 1f,
             1f,  1f, 1f, 1f
        )
        val fb = ByteBuffer.allocateDirect(quad.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(quad)
        fb.position(0)
        val ids = IntArray(1)
        GLES30.glGenVertexArrays(1, ids, 0); fboVao = ids[0]
        GLES30.glGenBuffers(1, ids, 0); fboVbo = ids[0]
        GLES30.glBindVertexArray(fboVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, fboVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, quad.size * 4, fb, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0); GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 16, 0)
        GLES30.glEnableVertexAttribArray(1); GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 16, 8)
        GLES30.glBindVertexArray(0)

        mixerProgram = GlShaderHelpers.buildRawProgram(context, R.raw.node_mixer)
        uTexBase = GLES30.glGetUniformLocation(mixerProgram, "uTexBase")
        uTexIn0 = GLES30.glGetUniformLocation(mixerProgram, "uTexIn0")
        uTexIn1 = GLES30.glGetUniformLocation(mixerProgram, "uTexIn1")
        uTexIn2 = GLES30.glGetUniformLocation(mixerProgram, "uTexIn2")
        uTexIn3 = GLES30.glGetUniformLocation(mixerProgram, "uTexIn3")
        uKeyTex = GLES30.glGetUniformLocation(mixerProgram, "uKeyTex")
        uMode = GLES30.glGetUniformLocation(mixerProgram, "uMode")
        uInputCount = GLES30.glGetUniformLocation(mixerProgram, "uInputCount")
        uOpMode = GLES30.glGetUniformLocation(mixerProgram, "uOpMode")
        uHasExternalKey = GLES30.glGetUniformLocation(mixerProgram, "uHasExternalKey")
        uKeyInvert = GLES30.glGetUniformLocation(mixerProgram, "uKeyInvert")
        uKeyGain = GLES30.glGetUniformLocation(mixerProgram, "uKeyGain")
        uKeyOffset = GLES30.glGetUniformLocation(mixerProgram, "uKeyOffset")
        uOpacity = GLES30.glGetUniformLocation(mixerProgram, "uOpacity")
        uSplitPos = GLES30.glGetUniformLocation(mixerProgram, "uSplitPos")
        uSplitAxis = GLES30.glGetUniformLocation(mixerProgram, "uSplitAxis")
        uHighlightMode = GLES30.glGetUniformLocation(mixerProgram, "uHighlightMode")

        val texIds = IntArray(4)
        GLES30.glGenTextures(4, texIds, 0)
        nodeCurveTex = texIds[0]; nodeLut1Tex = texIds[1]; nodeLut2Tex = texIds[2]; nodeDrawTex = texIds[3]
        GlShaderHelpers.configureStandard2DTex(nodeCurveTex)
        GlShaderHelpers.configureStandard2DTex(nodeDrawTex)
        GlShaderHelpers.configureStandard3DLutTex(nodeLut1Tex)
        GlShaderHelpers.configureStandard3DLutTex(nodeLut2Tex)
        initialized = true
    }

    private fun ensureFboDimensions(width: Int, height: Int) {
        if (poolW == width && poolH == height) return
        poolW = width
        poolH = height
        for (slot in fboPool) {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, slot.texId)
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, width, height, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
        }
    }

    private fun acquireSlot(): FboSlot {
        fboPool.firstOrNull { !it.inUse }?.let {
            it.inUse = true
            return it
        }
        val tIds = IntArray(1); GLES30.glGenTextures(1, tIds, 0)
        GlShaderHelpers.configureStandard2DTex(tIds[0])
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, poolW, poolH, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
        val fIds = IntArray(1); GLES30.glGenFramebuffers(1, fIds, 0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fIds[0])
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, tIds[0], 0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        val created = FboSlot(fIds[0], tIds[0], inUse = true)
        fboPool.add(created)
        return created
    }

    private fun releaseAllSlots() {
        fboPool.forEach { it.inUse = false }
    }

    fun renderGraph(
        pipeline2d: GlPipelineProgram,
        targetVao: Int,
        isOesSource: Boolean,
        sourceProgram: GlPipelineProgram,
        sourceTexId: Int,
        texMatrix: FloatArray,
        targetFbo: Int,
        width: Int,
        height: Int,
        rootParams: ColorGradeParams,
        lutsMap: Map<String, Lut3D>,
        fallbackLut1: Lut3D?,
        fallbackLut2: Lut3D?,
        splitPos: Float,
        splitAxis: Int,
        includeMaskOverlay: Boolean,
        highlightMatteBw: Boolean,
        timeSec: Float,
        captureThumbnailFboCallback: ((nodeId: String, fboId: Int) -> Unit)? = null
    ) {
        ensureInitialized()
        ensureFboDimensions(width, height)
        releaseAllSlots()

        val rawGraph = rootParams.nodeWorkflow
        val flatGraph = NodeGraphEngine.flattenCompounds(rawGraph)
        val ordered = NodeGraphEngine.topologicalOrder(flatGraph)

        val rgbLinksByDest = flatGraph.links.filter { it.pinType == NodePinType.RGB }.groupBy { it.toNodeId }
        val keyLinksByDest = flatGraph.links.filter { it.pinType == NodePinType.KEY }.groupBy { it.toNodeId }

        val nodeOutputs = HashMap<String, FboSlot>()
        val activeSelectedId = rawGraph.selectedNodeId

        // Pass 0: Blit/Crop/Distort initial camera/image source into pooled FBO_SRC (t=0 at top)
        val srcSlot = acquireSlot()
        val cropAndLensOnly = ColorGradeParams(
            crop = rootParams.crop,
            effects = OpticalEffectsParams(
                lensDistortion = rootParams.effects.lensDistortion,
                chromaticAberration = rootParams.effects.chromaticAberration,
                gateWeaveAmount = rootParams.effects.gateWeaveAmount,
                gateWeaveFreq = rootParams.effects.gateWeaveFreq
            )
        )
        runGradingShaderPass(
            prog = sourceProgram,
            targetFbo = srcSlot.fboId,
            width = width,
            height = height,
            sourceTexId = sourceTexId,
            sourceTexTarget = if (isOesSource) GLES11Ext.GL_TEXTURE_EXTERNAL_OES else GLES30.GL_TEXTURE_2D,
            texMatrix = texMatrix,
            params = cropAndLensOnly,
            lut1 = null,
            lut2 = null,
            alphaMode = 1,
            timeSec = timeSec
        )
        nodeOutputs[NodeGraphEngine.NODE_SRC_ID] = srcSlot
        captureThumbnailFboCallback?.invoke(NodeGraphEngine.NODE_SRC_ID, srcSlot.fboId)

        var selectedSlot: FboSlot = srcSlot

        for (node in ordered) {
            if (node.id == NodeGraphEngine.NODE_SRC_ID || node.id == NodeGraphEngine.NODE_OUT_ID) continue

            val inRgbLinks = rgbLinksByDest[node.id].orEmpty().sortedBy { it.toSlot }
            val primaryInSlot = inRgbLinks.firstOrNull()?.let { nodeOutputs[it.fromNodeId] } ?: srcSlot
            val inKeyLink = keyLinksByDest[node.id].orEmpty().firstOrNull()
            val externalKeySlot = inKeyLink?.let { nodeOutputs[it.fromNodeId] }

            val outSlot: FboSlot = if (node.bypassed) {
                primaryInSlot
            } else {
                when (node.type) {
                    ColorNodeType.PARALLEL -> {
                        val slot = acquireSlot()
                        val inputSlots = inRgbLinks.mapNotNull { nodeOutputs[it.fromNodeId] }.take(4)
                        val commonBase = findNearestCommonAncestorSlot(node.id, inRgbLinks.map { it.fromNodeId }, flatGraph.links, nodeOutputs)
                            ?: srcSlot
                        drawMixerPass(
                            mode = 1,
                            targetFbo = slot.fboId,
                            vao = fboVao,
                            width = width,
                            height = height,
                            baseTex = commonBase.texId,
                            inTexs = inputSlots.map { it.texId },
                            keyTex = 0,
                            opMode = 0,
                            keyInvert = false,
                            keyGain = 1f,
                            keyOffset = 0f,
                            opacity = 1f
                        )
                        slot
                    }

                    ColorNodeType.LAYER -> {
                        val slot = acquireSlot()
                        val inputSlots = inRgbLinks.mapNotNull { nodeOutputs[it.fromNodeId] }
                        val bottomTex = inputSlots.getOrNull(0)?.texId ?: primaryInSlot.texId
                        val topTex = inputSlots.getOrNull(1)?.texId ?: bottomTex
                        drawMixerPass(
                            mode = 2,
                            targetFbo = slot.fboId,
                            vao = fboVao,
                            width = width,
                            height = height,
                            baseTex = bottomTex,
                            inTexs = listOf(bottomTex, topTex),
                            keyTex = externalKeySlot?.texId ?: 0,
                            opMode = node.blendMode.id,
                            keyInvert = node.keyInvert,
                            keyGain = node.keyGain,
                            keyOffset = node.keyOffset,
                            opacity = node.nodeOpacity
                        )
                        slot
                    }

                    ColorNodeType.KEY_MIXER -> {
                        val slot = acquireSlot()
                        val keyInputs = (keyLinksByDest[node.id].orEmpty() + inRgbLinks)
                            .sortedBy { it.toSlot }
                            .mapNotNull { nodeOutputs[it.fromNodeId] }
                            .take(4)
                        drawMixerPass(
                            mode = 3,
                            targetFbo = slot.fboId,
                            vao = fboVao,
                            width = width,
                            height = height,
                            baseTex = primaryInSlot.texId,
                            inTexs = keyInputs.map { it.texId },
                            keyTex = 0,
                            opMode = node.keyMixOp.id,
                            keyInvert = node.keyInvert,
                            keyGain = node.keyGain,
                            keyOffset = node.keyOffset,
                            opacity = 1f
                        )
                        slot
                    }

                    ColorNodeType.SPLITTER -> {
                        // Splitter preserves image data safely while tagged branches recombine downstream;
                        // if explicitly viewing a single channel node without combiner, extract cleanly
                        primaryInSlot
                    }

                    ColorNodeType.COMBINER -> {
                        val slot = acquireSlot()
                        val inputSlots = inRgbLinks.mapNotNull { nodeOutputs[it.fromNodeId] }.take(3)
                        drawMixerPass(
                            mode = 5,
                            targetFbo = slot.fboId,
                            vao = fboVao,
                            width = width,
                            height = height,
                            baseTex = primaryInSlot.texId,
                            inTexs = inputSlots.map { it.texId },
                            keyTex = 0,
                            opMode = if (node.splitYCbCr) 1 else 0,
                            keyInvert = false,
                            keyGain = 1f,
                            keyOffset = 0f,
                            opacity = 1f
                        )
                        slot
                    }

                    else -> {
                        // SERIAL / OUTSIDE / CST / LUT / FILM_FX
                        val nodeParams = node.params.copy(crop = CropTransformParams(), nodeWorkflow = ColorNodeGraph())
                        val needsKeyCompositing = externalKeySlot != null ||
                            node.keyInvert ||
                            node.nodeOpacity < 0.999f ||
                            kotlin.math.abs(node.keyGain - 1f) > 1e-3f ||
                            kotlin.math.abs(node.keyOffset) > 1e-3f

                        val gradedSlot = acquireSlot()
                        val nodeLut1 = nodeParams.lutId?.let { lutsMap[it] ?: if (fallbackLut1?.id == it) fallbackLut1 else null }
                        val nodeLut2 = if (nodeParams.lutStackEnabled) {
                            nodeParams.lut2Id?.let { lutsMap[it] ?: if (fallbackLut2?.id == it) fallbackLut2 else null }
                        } else null

                        runGradingShaderPass(
                            prog = pipeline2d,
                            targetFbo = gradedSlot.fboId,
                            width = width,
                            height = height,
                            sourceTexId = primaryInSlot.texId,
                            sourceTexTarget = GLES30.GL_TEXTURE_2D,
                            texMatrix = GlShaderHelpers.IDENTITY_MATRIX,
                            params = nodeParams,
                            lut1 = nodeLut1,
                            lut2 = nodeLut2,
                            alphaMode = 1,
                            timeSec = timeSec
                        )

                        if (needsKeyCompositing) {
                            val blendedSlot = acquireSlot()
                            drawMixerPass(
                                mode = 6,
                                targetFbo = blendedSlot.fboId,
                                vao = fboVao,
                                width = width,
                                height = height,
                                baseTex = primaryInSlot.texId,
                                inTexs = listOf(gradedSlot.texId),
                                keyTex = externalKeySlot?.texId ?: 0,
                                opMode = 0,
                                keyInvert = node.keyInvert,
                                keyGain = node.keyGain,
                                keyOffset = node.keyOffset,
                                opacity = node.nodeOpacity
                            )
                            gradedSlot.inUse = false
                            blendedSlot
                        } else {
                            gradedSlot
                        }
                    }
                }
            }

            nodeOutputs[node.id] = outSlot
            if (node.id == activeSelectedId) selectedSlot = outSlot
            captureThumbnailFboCallback?.invoke(node.id, outSlot.fboId)
        }

        val finalOutSlot = rgbLinksByDest[NodeGraphEngine.NODE_OUT_ID]
            .orEmpty()
            .firstOrNull()
            ?.let { nodeOutputs[it.fromNodeId] }
            ?: ordered.lastOrNull { it.id != NodeGraphEngine.NODE_SRC_ID && it.id != NodeGraphEngine.NODE_OUT_ID }
                ?.let { nodeOutputs[it.id] }
            ?: srcSlot

        val activeNode = flatGraph.findNode(activeSelectedId)
        val hasSelectedMask = activeNode?.params?.effectiveMaskLayers()?.isNotEmpty() == true ||
            activeNode?.type == ColorNodeType.KEY_MIXER ||
            activeNode?.type == ColorNodeType.OUTSIDE
        val highlightMode = when {
            highlightMatteBw && activeNode?.soloHighlight == true -> 2
            includeMaskOverlay && hasSelectedMask -> 1
            else -> 0
        }

        // Final present to target surface/FBO (screenQuad when targetFbo==0, fboVao when offscreen FBO)
        drawMixerPass(
            mode = 0,
            targetFbo = targetFbo,
            vao = if (targetFbo == 0) targetVao else fboVao,
            width = width,
            height = height,
            baseTex = srcSlot.texId,
            inTexs = listOf(finalOutSlot.texId),
            keyTex = selectedSlot.texId,
            opMode = 0,
            keyInvert = false,
            keyGain = 1f,
            keyOffset = 0f,
            opacity = 1f,
            splitPos = splitPos,
            splitAxis = splitAxis,
            highlightMode = highlightMode
        )

        captureThumbnailFboCallback?.invoke(NodeGraphEngine.NODE_OUT_ID, finalOutSlot.fboId)
        releaseAllSlots()
    }

    private fun findNearestCommonAncestorSlot(
        mixerId: String,
        branchIds: List<String>,
        links: List<ColorNodeLink>,
        outputs: Map<String, FboSlot>
    ): FboSlot? {
        if (branchIds.isEmpty()) return null
        var cur = branchIds.first()
        repeat(6) {
            val parent = links.firstOrNull { it.toNodeId == cur && it.pinType == NodePinType.RGB && it.fromNodeId != mixerId }?.fromNodeId
                ?: return@repeat
            if (outputs.containsKey(parent)) {
                val otherBranchesShareParent = branchIds.size > 1 && branchIds.all { bid ->
                    val p2 = links.firstOrNull { it.toNodeId == bid && it.pinType == NodePinType.RGB }?.fromNodeId
                    p2 == parent
                }
                if (otherBranchesShareParent) return outputs[parent]
            }
            cur = parent
        }
        return outputs[links.firstOrNull { it.toNodeId == branchIds.first() && it.pinType == NodePinType.RGB }?.fromNodeId]
    }

    private fun runGradingShaderPass(
        prog: GlPipelineProgram,
        targetFbo: Int,
        width: Int,
        height: Int,
        sourceTexId: Int,
        sourceTexTarget: Int,
        texMatrix: FloatArray,
        params: ColorGradeParams,
        lut1: Lut3D?,
        lut2: Lut3D?,
        alphaMode: Int,
        timeSec: Float
    ) {
        val curveBytes = params.buildCurveRgbaBytes()
        if (cachedCurveBytes == null || !cachedCurveBytes!!.contentEquals(curveBytes)) {
            GlShaderHelpers.uploadCurveTexture(nodeCurveTex, curveBytes)
            cachedCurveBytes = curveBytes
        }
        lut1?.let { l ->
            val k = "${l.id}_${l.size}_${l.rgb.size}"
            if (k != cachedLut1Key) {
                GlShaderHelpers.uploadLut3DTexture(nodeLut1Tex, l)
                cachedLut1Key = k
            }
        }
        lut2?.let { l ->
            val k = "${l.id}_${l.size}_${l.rgb.size}"
            if (k != cachedLut2Key) {
                GlShaderHelpers.uploadLut3DTexture(nodeLut2Tex, l)
                cachedLut2Key = k
            }
        }
        val drawLayer = params.effectiveMaskLayers().firstOrNull { it.type == MaskShapeType.DRAW }
        val drawSig = drawLayer?.let { it.drawStrokes.hashCode() xor it.feather.hashCode() } ?: 0
        if (drawSig != cachedDrawSig) {
            GlShaderHelpers.uploadDrawMaskTexture(nodeDrawTex, drawLayer)
            cachedDrawSig = drawSig
        }

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, targetFbo)
        GLES30.glViewport(0, 0, width, height)
        GLES30.glUseProgram(prog.program)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(sourceTexTarget, sourceTexId)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, nodeCurveTex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE2); GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, nodeLut1Tex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE3); GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, nodeLut2Tex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE4); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, nodeDrawTex)

        prog.bindUniforms(
            width = width,
            height = height,
            texMatrix = texMatrix,
            params = params,
            lut = lut1,
            lut2 = lut2,
            splitPos = -1f,
            splitAxis = 0,
            includeMaskOverlay = false,
            timeSec = timeSec,
            alphaMode = alphaMode
        )

        GLES30.glBindVertexArray(fboVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glBindVertexArray(0)
    }

    private fun drawMixerPass(
        mode: Int,
        targetFbo: Int,
        vao: Int,
        width: Int,
        height: Int,
        baseTex: Int,
        inTexs: List<Int>,
        keyTex: Int,
        opMode: Int,
        keyInvert: Boolean,
        keyGain: Float,
        keyOffset: Float,
        opacity: Float,
        splitPos: Float = -1f,
        splitAxis: Int = 0,
        highlightMode: Int = 0
    ) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, targetFbo)
        GLES30.glViewport(0, 0, width, height)
        GLES30.glUseProgram(mixerProgram)

        val fallback = baseTex.takeIf { it != 0 } ?: (inTexs.firstOrNull() ?: 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, baseTex.takeIf { it != 0 } ?: fallback)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, inTexs.getOrElse(0) { fallback })
        GLES30.glActiveTexture(GLES30.GL_TEXTURE2); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, inTexs.getOrElse(1) { fallback })
        GLES30.glActiveTexture(GLES30.GL_TEXTURE3); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, inTexs.getOrElse(2) { fallback })
        GLES30.glActiveTexture(GLES30.GL_TEXTURE4); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, inTexs.getOrElse(3) { fallback })
        GLES30.glActiveTexture(GLES30.GL_TEXTURE5); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, if (keyTex != 0) keyTex else fallback)

        GLES30.glUniform1i(uTexBase, 0)
        GLES30.glUniform1i(uTexIn0, 1)
        GLES30.glUniform1i(uTexIn1, 2)
        GLES30.glUniform1i(uTexIn2, 3)
        GLES30.glUniform1i(uTexIn3, 4)
        GLES30.glUniform1i(uKeyTex, 5)
        GLES30.glUniform1i(uMode, mode)
        GLES30.glUniform1i(uInputCount, inTexs.size.coerceIn(1, 4))
        GLES30.glUniform1i(uOpMode, opMode)
        GLES30.glUniform1i(uHasExternalKey, if (keyTex != 0) 1 else 0)
        GLES30.glUniform1i(uKeyInvert, if (keyInvert) 1 else 0)
        GLES30.glUniform1f(uKeyGain, keyGain)
        GLES30.glUniform1f(uKeyOffset, keyOffset)
        GLES30.glUniform1f(uOpacity, opacity)
        GLES30.glUniform1f(uSplitPos, splitPos)
        GLES30.glUniform1i(uSplitAxis, splitAxis)
        GLES30.glUniform1i(uHighlightMode, highlightMode)

        GLES30.glBindVertexArray(vao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glBindVertexArray(0)
    }

    fun release() {
        if (!initialized) return
        if (fboPool.isNotEmpty()) {
            val fbos = fboPool.map { it.fboId }.toIntArray()
            val texs = fboPool.map { it.texId }.toIntArray()
            GLES30.glDeleteFramebuffers(fbos.size, fbos, 0)
            GLES30.glDeleteTextures(texs.size, texs, 0)
            fboPool.clear()
        }
        GLES30.glDeleteTextures(4, intArrayOf(nodeCurveTex, nodeLut1Tex, nodeLut2Tex, nodeDrawTex), 0)
        GLES30.glDeleteBuffers(1, intArrayOf(fboVbo), 0)
        GLES30.glDeleteVertexArrays(1, intArrayOf(fboVao), 0)
        if (mixerProgram != 0) GLES30.glDeleteProgram(mixerProgram)
        initialized = false
    }
}
