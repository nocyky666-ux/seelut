package com.seelut.app.color

import java.util.ArrayDeque
import kotlin.math.max

/**
 * Pure DAG graph engine supporting DaVinci Resolve-style color workflows:
 * - Serial / Before / Outside (Inverted Key) nodes
 * - Parallel Mixer & Layer Mixer (with Blend Modes + Key Matte compositing)
 * - Key Mixer (Add / Subtract / Intersect / Xor)
 * - RGB & YCbCr Splitter -> Combiner branches
 * - Compound Node grouping & recursive topological flattening for execution
 */
object NodeGraphEngine {

    const val NODE_SRC_ID = "src"
    const val NODE_OUT_ID = "out"

    fun ensureInitialized(flatGrade: ColorGradeParams): ColorNodeGraph {
        val current = flatGrade.nodeWorkflow
        if (current.enabled && current.nodes.any { it.id == NODE_SRC_ID } && current.nodes.any { it.id == NODE_OUT_ID }) {
            return current
        }
        val cleanParams = flatGrade.copy(
            crop = CropTransformParams(),
            nodeWorkflow = ColorNodeGraph()
        )
        val n1 = ColorWorkflowNode(
            id = "n1",
            indexNumber = 1,
            type = ColorNodeType.SERIAL,
            label = "Base Grade",
            posX = 240f,
            posY = 140f,
            params = cleanParams
        )
        val src = ColorWorkflowNode(NODE_SRC_ID, 0, ColorNodeType.SOURCE, "Source", posX = 40f, posY = 140f)
        val out = ColorWorkflowNode(NODE_OUT_ID, 99, ColorNodeType.OUTPUT, "Output", posX = 460f, posY = 140f)
        return autoLayout(
            ColorNodeGraph(
                enabled = true,
                selectedNodeId = n1.id,
                nodes = listOf(src, n1, out),
                links = listOf(
                    ColorNodeLink("l_src_n1", NODE_SRC_ID, n1.id, NodePinType.RGB, 0),
                    ColorNodeLink("l_n1_out", n1.id, NODE_OUT_ID, NodePinType.RGB, 0)
                )
            )
        )
    }

    /**
     * Expands any COMPOUND node sub-graphs inline so GPU, VideoEngine, and CPU LUT baker
     * execute every nested branch deterministically as a single flat topological DAG.
     */
    fun flattenCompounds(graph: ColorNodeGraph, depth: Int = 0): ColorNodeGraph {
        if (depth >= 4 || graph.nodes.none { it.type == ColorNodeType.COMPOUND }) return graph
        var nodes = graph.nodes.toMutableList()
        var links = graph.links.toMutableList()

        val compounds = nodes.filter { it.type == ColorNodeType.COMPOUND && it.subNodes.isNotEmpty() }
        for (cmp in compounds) {
            if (cmp.bypassed) continue
            val prefix = "${cmp.id}__"
            val innerSrc = cmp.subNodes.firstOrNull { it.type == ColorNodeType.SOURCE }
            val innerOut = cmp.subNodes.firstOrNull { it.type == ColorNodeType.OUTPUT }
            val innerRealNodes = cmp.subNodes.filter { it.id != innerSrc?.id && it.id != innerOut?.id }
            if (innerRealNodes.isEmpty()) continue

            val renamedNodes = innerRealNodes.map { it.copy(id = prefix + it.id) }
            val entryIds = if (innerSrc != null) {
                cmp.subLinks.filter { it.fromNodeId == innerSrc.id && it.pinType == NodePinType.RGB }
                    .map { prefix + it.toNodeId }
            } else listOf(renamedNodes.first().id)

            val exitId: String = (if (innerOut != null) {
                cmp.subLinks.firstOrNull { it.toNodeId == innerOut.id && it.pinType == NodePinType.RGB }
                    ?.let { prefix + it.fromNodeId }
            } else null) ?: renamedNodes.last().id

            val incomingRgb = links.filter { it.toNodeId == cmp.id && it.pinType == NodePinType.RGB }
            val outgoingRgb = links.filter { it.fromNodeId == cmp.id }

            nodes.removeAll { it.id == cmp.id }
            links.removeAll { it.toNodeId == cmp.id || it.fromNodeId == cmp.id }

            nodes.addAll(renamedNodes)
            cmp.subLinks.filter {
                it.fromNodeId != innerSrc?.id && it.toNodeId != innerOut?.id
            }.forEach { sl ->
                links.add(
                    sl.copy(
                        id = prefix + sl.id,
                        fromNodeId = prefix + sl.fromNodeId,
                        toNodeId = prefix + sl.toNodeId
                    )
                )
            }
            for (inL in incomingRgb) {
                for (targetEntry in entryIds) {
                    links.add(
                        ColorNodeLink(
                            id = "${prefix}in_${inL.fromNodeId}_$targetEntry",
                            fromNodeId = inL.fromNodeId,
                            toNodeId = targetEntry,
                            pinType = NodePinType.RGB,
                            toSlot = 0
                        )
                    )
                }
            }
            for (outL in outgoingRgb) {
                links.add(outL.copy(id = "${prefix}out_${outL.id}", fromNodeId = exitId))
            }
        }
        return flattenCompounds(graph.copy(nodes = nodes, links = links), depth + 1)
    }

    /** Kahn topological sort guaranteeing every upstream dependency is evaluated before consumers. */
    fun topologicalOrder(graph: ColorNodeGraph): List<ColorWorkflowNode> {
        val nodeMap = graph.nodes.associateBy { it.id }
        val inDegree = LinkedHashMap<String, Int>()
        val adj = LinkedHashMap<String, MutableList<String>>()
        graph.nodes.forEach {
            inDegree[it.id] = 0
            adj[it.id] = mutableListOf()
        }
        for (l in graph.links) {
            if (l.fromNodeId in nodeMap && l.toNodeId in nodeMap && l.fromNodeId != l.toNodeId) {
                if (adj[l.fromNodeId]?.contains(l.toNodeId) == false) {
                    adj[l.fromNodeId]!!.add(l.toNodeId)
                    inDegree[l.toNodeId] = (inDegree[l.toNodeId] ?: 0) + 1
                }
            }
        }
        val q = ArrayDeque<String>()
        inDegree.filterValues { it == 0 }.keys.forEach { q.add(it) }
        val result = ArrayList<ColorWorkflowNode>(graph.nodes.size)
        val visited = HashSet<String>()
        while (q.isNotEmpty()) {
            val id = q.removeFirst()
            if (!visited.add(id)) continue
            nodeMap[id]?.let { result.add(it) }
            for (nxt in adj[id].orEmpty()) {
                val deg = (inDegree[nxt] ?: 1) - 1
                inDegree[nxt] = deg
                if (deg == 0) q.addLast(nxt)
            }
        }
        // Fallback append for any disconnected fragments
        graph.nodes.forEach { if (it.id !in visited) result.add(it) }
        return result
    }

    fun createsCycle(graph: ColorNodeGraph, fromId: String, toId: String): Boolean {
        if (fromId == toId) return true
        val adj = HashMap<String, MutableList<String>>()
        graph.links.forEach { adj.getOrPut(it.fromNodeId) { mutableListOf() }.add(it.toNodeId) }
        val stack = ArrayDeque<String>()
        val seen = HashSet<String>()
        stack.add(toId)
        while (stack.isNotEmpty()) {
            val cur = stack.removeFirst()
            if (cur == fromId) return true
            if (!seen.add(cur)) continue
            adj[cur]?.forEach { stack.addLast(it) }
        }
        return false
    }

    private fun nextNodeIdentity(graph: ColorNodeGraph): Pair<String, Int> {
        val nextNum = (graph.nodes.filter { it.id != NODE_OUT_ID }.maxOfOrNull { it.indexNumber } ?: 0) + 1
        var candidate = "n$nextNum"
        val existing = graph.nodes.map { it.id }.toSet()
        var salt = nextNum
        while (candidate in existing) {
            salt++
            candidate = "n${salt}_${System.nanoTime() and 0xFF}"
        }
        return candidate to nextNum
    }

    private fun linkId(fromId: String, toId: String, pin: NodePinType, slot: Int): String =
        "l_${fromId}_${toId}_${pin.name}_$slot"

    fun addNodeAfter(
        graph: ColorNodeGraph,
        targetId: String,
        type: ColorNodeType,
        label: String? = null,
        params: ColorGradeParams = ColorGradeParams()
    ): ColorNodeGraph {
        val anchorId = if (targetId == NODE_OUT_ID) {
            graph.links.firstOrNull { it.toNodeId == NODE_OUT_ID && it.pinType == NodePinType.RGB }?.fromNodeId ?: NODE_SRC_ID
        } else targetId

        val (newId, idxNum) = nextNodeIdentity(graph)
        val newNode = ColorWorkflowNode(
            id = newId,
            indexNumber = idxNum,
            type = type,
            label = label ?: "${type.label} #$idxNum",
            params = params.copy(crop = CropTransformParams(), nodeWorkflow = ColorNodeGraph())
        )
        val outgoingRgb = graph.links.filter { it.fromNodeId == anchorId && it.pinType == NodePinType.RGB }
        val keptLinks = graph.links.filterNot { it.fromNodeId == anchorId && it.pinType == NodePinType.RGB }
        val newLinks = mutableListOf<ColorNodeLink>()
        newLinks.addAll(keptLinks)
        newLinks.add(ColorNodeLink(linkId(anchorId, newId, NodePinType.RGB, 0), anchorId, newId, NodePinType.RGB, 0))
        if (outgoingRgb.isEmpty()) {
            newLinks.add(ColorNodeLink(linkId(newId, NODE_OUT_ID, NodePinType.RGB, 0), newId, NODE_OUT_ID, NodePinType.RGB, 0))
        } else {
            outgoingRgb.forEach { old ->
                newLinks.add(
                    ColorNodeLink(
                        linkId(newId, old.toNodeId, NodePinType.RGB, old.toSlot),
                        newId,
                        old.toNodeId,
                        NodePinType.RGB,
                        old.toSlot
                    )
                )
            }
        }
        return autoLayout(
            graph.copy(
                selectedNodeId = newId,
                nodes = graph.nodes + newNode,
                links = newLinks
            )
        )
    }

    fun addSerialBefore(graph: ColorNodeGraph, targetId: String): ColorNodeGraph {
        val target = if (targetId == NODE_SRC_ID) {
            graph.links.firstOrNull { it.fromNodeId == NODE_SRC_ID && it.pinType == NodePinType.RGB }?.toNodeId ?: NODE_OUT_ID
        } else targetId
        val (newId, idxNum) = nextNodeIdentity(graph)
        val newNode = ColorWorkflowNode(id = newId, indexNumber = idxNum, type = ColorNodeType.SERIAL, label = "Corrector #$idxNum")
        val incoming = graph.links.filter { it.toNodeId == target && it.pinType == NodePinType.RGB && it.toSlot == 0 }
        val kept = graph.links.filterNot { it.toNodeId == target && it.pinType == NodePinType.RGB && it.toSlot == 0 }
        val newLinks = kept.toMutableList()
        if (incoming.isEmpty()) {
            newLinks.add(ColorNodeLink(linkId(NODE_SRC_ID, newId, NodePinType.RGB, 0), NODE_SRC_ID, newId, NodePinType.RGB, 0))
        } else {
            incoming.forEach { old ->
                newLinks.add(ColorNodeLink(linkId(old.fromNodeId, newId, NodePinType.RGB, 0), old.fromNodeId, newId, NodePinType.RGB, 0))
            }
        }
        newLinks.add(ColorNodeLink(linkId(newId, target, NodePinType.RGB, 0), newId, target, NodePinType.RGB, 0))
        return autoLayout(graph.copy(selectedNodeId = newId, nodes = graph.nodes + newNode, links = newLinks))
    }

    /** Adds a Parallel or Layer branch using authentic DaVinci mixer fan-out + fan-in topology. */
    fun addMixerBranch(
        graph: ColorNodeGraph,
        targetId: String,
        isLayerMixer: Boolean,
        blendMode: NodeBlendMode = NodeBlendMode.OVERLAY
    ): ColorNodeGraph {
        val anchorId = if (targetId == NODE_SRC_ID || targetId == NODE_OUT_ID) {
            graph.nodes.firstOrNull { it.id != NODE_SRC_ID && it.id != NODE_OUT_ID }?.id
                ?: return addNodeAfter(graph, NODE_SRC_ID, ColorNodeType.SERIAL)
        } else targetId

        val upstreamId = graph.links.firstOrNull { it.toNodeId == anchorId && it.pinType == NodePinType.RGB }?.fromNodeId
            ?: NODE_SRC_ID
        val outgoingRgb = graph.links.filter { it.fromNodeId == anchorId && it.pinType == NodePinType.RGB }

        // If anchor already feeds a Parallel/Layer mixer with a free slot (<4), just add a sibling branch into that mixer
        val existingMixer = outgoingRgb.mapNotNull { graph.findNode(it.toNodeId) }
            .firstOrNull { it.type == ColorNodeType.PARALLEL || it.type == ColorNodeType.LAYER }
        if (existingMixer != null && !isLayerMixer && existingMixer.type == ColorNodeType.PARALLEL) {
            val usedSlots = graph.links.filter { it.toNodeId == existingMixer.id && it.pinType == NodePinType.RGB }.map { it.toSlot }
            val nextSlot = (0..3).firstOrNull { it !in usedSlots }
            if (nextSlot != null) {
                val (branchId, branchNum) = nextNodeIdentity(graph)
                val branchNode = ColorWorkflowNode(branchId, branchNum, ColorNodeType.SERIAL, "Parallel #$branchNum")
                val newLinks = graph.links + listOf(
                    ColorNodeLink(linkId(upstreamId, branchId, NodePinType.RGB, 0), upstreamId, branchId, NodePinType.RGB, 0),
                    ColorNodeLink(linkId(branchId, existingMixer.id, NodePinType.RGB, nextSlot), branchId, existingMixer.id, NodePinType.RGB, nextSlot)
                )
                return autoLayout(graph.copy(selectedNodeId = branchId, nodes = graph.nodes + branchNode, links = newLinks))
            }
        }

        val g1 = graph
        val (branchId, branchNum) = nextNodeIdentity(g1)
        val branchLabel = if (isLayerMixer) "Layer Top #$branchNum" else "Parallel #$branchNum"
        val branchNode = ColorWorkflowNode(branchId, branchNum, ColorNodeType.SERIAL, branchLabel)

        val g2 = g1.copy(nodes = g1.nodes + branchNode)
        val (mixerId, mixerNum) = nextNodeIdentity(g2)
        val mixerType = if (isLayerMixer) ColorNodeType.LAYER else ColorNodeType.PARALLEL
        val mixerNode = ColorWorkflowNode(
            id = mixerId,
            indexNumber = mixerNum,
            type = mixerType,
            label = if (isLayerMixer) "Layer (${blendMode.label})" else "Parallel Mixer",
            blendMode = blendMode,
            nodeOpacity = if (isLayerMixer) 0.55f else 1f
        )

        val keptLinks = g1.links.filterNot { it.fromNodeId == anchorId && it.pinType == NodePinType.RGB }.toMutableList()
        keptLinks.add(ColorNodeLink(linkId(upstreamId, branchId, NodePinType.RGB, 0), upstreamId, branchId, NodePinType.RGB, 0))
        keptLinks.add(ColorNodeLink(linkId(anchorId, mixerId, NodePinType.RGB, 0), anchorId, mixerId, NodePinType.RGB, 0))
        keptLinks.add(ColorNodeLink(linkId(branchId, mixerId, NodePinType.RGB, 1), branchId, mixerId, NodePinType.RGB, 1))
        if (outgoingRgb.isEmpty()) {
            keptLinks.add(ColorNodeLink(linkId(mixerId, NODE_OUT_ID, NodePinType.RGB, 0), mixerId, NODE_OUT_ID, NodePinType.RGB, 0))
        } else {
            outgoingRgb.forEach { old ->
                keptLinks.add(ColorNodeLink(linkId(mixerId, old.toNodeId, NodePinType.RGB, old.toSlot), mixerId, old.toNodeId, NodePinType.RGB, old.toSlot))
            }
        }
        return autoLayout(g2.copy(selectedNodeId = branchId, nodes = g2.nodes + mixerNode, links = keptLinks))
    }

    /** Creates an Outside Node fed by target RGB AND linked to target's inverted Key Matte (1 - matte). */
    fun addOutsideNode(graph: ColorNodeGraph, targetId: String): ColorNodeGraph {
        val anchorId = if (targetId == NODE_OUT_ID || targetId == NODE_SRC_ID) {
            graph.nodes.lastOrNull { it.type.isEditableGrade }?.id
                ?: return addNodeAfter(graph, NODE_SRC_ID, ColorNodeType.OUTSIDE, "Outside BG")
        } else targetId

        val (outNodeId, idxNum) = nextNodeIdentity(graph)
        val outsideNode = ColorWorkflowNode(
            id = outNodeId,
            indexNumber = idxNum,
            type = ColorNodeType.OUTSIDE,
            label = "Outside #$idxNum",
            keyInvert = true
        )
        val outgoingRgb = graph.links.filter { it.fromNodeId == anchorId && it.pinType == NodePinType.RGB }
        val keptLinks = graph.links.filterNot { it.fromNodeId == anchorId && it.pinType == NodePinType.RGB }.toMutableList()
        keptLinks.add(ColorNodeLink(linkId(anchorId, outNodeId, NodePinType.RGB, 0), anchorId, outNodeId, NodePinType.RGB, 0))
        keptLinks.add(ColorNodeLink(linkId(anchorId, outNodeId, NodePinType.KEY, 0), anchorId, outNodeId, NodePinType.KEY, 0))
        if (outgoingRgb.isEmpty()) {
            keptLinks.add(ColorNodeLink(linkId(outNodeId, NODE_OUT_ID, NodePinType.RGB, 0), outNodeId, NODE_OUT_ID, NodePinType.RGB, 0))
        } else {
            outgoingRgb.forEach { old ->
                keptLinks.add(ColorNodeLink(linkId(outNodeId, old.toNodeId, NodePinType.RGB, old.toSlot), outNodeId, old.toNodeId, NodePinType.RGB, old.toSlot))
            }
        }
        return autoLayout(graph.copy(selectedNodeId = outNodeId, nodes = graph.nodes + outsideNode, links = keptLinks))
    }

    /** Inserts a full RGB or Y/CbCr Splitter -> parallel branch correctors -> Combiner group. */
    fun addSplitterCombinerAfter(graph: ColorNodeGraph, targetId: String, yCbCrMode: Boolean): ColorNodeGraph {
        val anchorId = if (targetId == NODE_OUT_ID) {
            graph.links.firstOrNull { it.toNodeId == NODE_OUT_ID && it.pinType == NodePinType.RGB }?.fromNodeId ?: NODE_SRC_ID
        } else targetId
        val outgoingRgb = graph.links.filter { it.fromNodeId == anchorId && it.pinType == NodePinType.RGB }

        var g = graph
        val (splId, splNum) = nextNodeIdentity(g)
        val splitter = ColorWorkflowNode(
            id = splId,
            indexNumber = splNum,
            type = ColorNodeType.SPLITTER,
            label = if (yCbCrMode) "Y/CbCr Splitter" else "RGB Splitter",
            splitYCbCr = yCbCrMode
        )
        g = g.copy(nodes = g.nodes + splitter)

        val branchDefs = if (yCbCrMode) {
            listOf(
                NodeSplitChannel.LUMA to "Y Luma",
                NodeSplitChannel.CHROMA to "CbCr Chroma"
            )
        } else {
            listOf(
                NodeSplitChannel.RED to "Red Ch",
                NodeSplitChannel.GREEN to "Green Ch",
                NodeSplitChannel.BLUE to "Blue Ch"
            )
        }
        val branchNodes = mutableListOf<ColorWorkflowNode>()
        for ((ch, lbl) in branchDefs) {
            val (bid, bnum) = nextNodeIdentity(g)
            val bn = ColorWorkflowNode(bid, bnum, ColorNodeType.SERIAL, lbl, splitChannel = ch)
            branchNodes.add(bn)
            g = g.copy(nodes = g.nodes + bn)
        }

        val (cmbId, cmbNum) = nextNodeIdentity(g)
        val combiner = ColorWorkflowNode(
            id = cmbId,
            indexNumber = cmbNum,
            type = ColorNodeType.COMBINER,
            label = if (yCbCrMode) "Y/CbCr Combiner" else "RGB Combiner",
            splitYCbCr = yCbCrMode
        )
        g = g.copy(nodes = g.nodes + combiner)

        val links = graph.links.filterNot { it.fromNodeId == anchorId && it.pinType == NodePinType.RGB }.toMutableList()
        links.add(ColorNodeLink(linkId(anchorId, splId, NodePinType.RGB, 0), anchorId, splId, NodePinType.RGB, 0))
        branchNodes.forEachIndexed { slotIdx, bn ->
            links.add(ColorNodeLink(linkId(splId, bn.id, NodePinType.RGB, slotIdx), splId, bn.id, NodePinType.RGB, 0))
            links.add(ColorNodeLink(linkId(bn.id, cmbId, NodePinType.RGB, slotIdx), bn.id, cmbId, NodePinType.RGB, slotIdx))
        }
        if (outgoingRgb.isEmpty()) {
            links.add(ColorNodeLink(linkId(cmbId, NODE_OUT_ID, NodePinType.RGB, 0), cmbId, NODE_OUT_ID, NodePinType.RGB, 0))
        } else {
            outgoingRgb.forEach { old ->
                links.add(ColorNodeLink(linkId(cmbId, old.toNodeId, NodePinType.RGB, old.toSlot), cmbId, old.toNodeId, NodePinType.RGB, old.toSlot))
            }
        }
        return autoLayout(g.copy(selectedNodeId = branchNodes.first().id, links = links))
    }

    /** Adds a Key Mixer blending selected node's matte with its nearest upstream key/node. */
    fun addKeyMixer(graph: ColorNodeGraph, targetId: String): ColorNodeGraph {
        val anchorId = if (targetId == NODE_SRC_ID || targetId == NODE_OUT_ID) {
            graph.nodes.lastOrNull { it.type.isEditableGrade }?.id ?: NODE_SRC_ID
        } else targetId
        val (kmId, kmNum) = nextNodeIdentity(graph)
        val keyNode = ColorWorkflowNode(kmId, kmNum, ColorNodeType.KEY_MIXER, "Key Mixer #$kmNum", keyMixOp = KeyMixOp.ADD)
        val prevKeySource = graph.nodes.lastOrNull { it.id != anchorId && it.id != NODE_SRC_ID && it.id != NODE_OUT_ID && it.type.isEditableGrade }?.id
        val links = graph.links.toMutableList()
        links.add(ColorNodeLink(linkId(anchorId, kmId, NodePinType.KEY, 0), anchorId, kmId, NodePinType.KEY, 0))
        if (prevKeySource != null) {
            links.add(ColorNodeLink(linkId(prevKeySource, kmId, NodePinType.KEY, 1), prevKeySource, kmId, NodePinType.KEY, 1))
        }
        return autoLayout(graph.copy(selectedNodeId = kmId, nodes = graph.nodes + keyNode, links = links))
    }

    /** Wraps the target linear segment into a Compound Group Node. */
    fun wrapNodeIntoCompound(graph: ColorNodeGraph, targetId: String): ColorNodeGraph {
        val target = graph.findNode(targetId) ?: return graph
        if (target.id == NODE_SRC_ID || target.id == NODE_OUT_ID || target.type == ColorNodeType.COMPOUND) return graph

        val innerSrc = ColorWorkflowNode(NODE_SRC_ID, 0, ColorNodeType.SOURCE, "Group In")
        val innerNode = target.copy(id = "sub1", indexNumber = 1)
        val innerOut = ColorWorkflowNode(NODE_OUT_ID, 99, ColorNodeType.OUTPUT, "Group Out")
        val subLinks = listOf(
            ColorNodeLink("sub_l1", NODE_SRC_ID, innerNode.id, NodePinType.RGB, 0),
            ColorNodeLink("sub_l2", innerNode.id, NODE_OUT_ID, NodePinType.RGB, 0)
        )
        val compound = ColorWorkflowNode(
            id = target.id,
            indexNumber = target.indexNumber,
            type = ColorNodeType.COMPOUND,
            label = "Compound (${target.label})",
            subNodes = listOf(innerSrc, innerNode, innerOut),
            subLinks = subLinks
        )
        return autoLayout(graph.copy(nodes = graph.nodes.map { if (it.id == target.id) compound else it }))
    }

    fun unpackCompoundNode(graph: ColorNodeGraph, compoundId: String): ColorNodeGraph {
        val cmp = graph.findNode(compoundId) ?: return graph
        if (cmp.type != ColorNodeType.COMPOUND || cmp.subNodes.isEmpty()) return graph
        val flattened = flattenCompounds(graph, depth = 3)
        val firstReal = flattened.nodes.firstOrNull { it.id.startsWith("${compoundId}__") }?.id ?: flattened.selectedNodeId
        return autoLayout(flattened.copy(selectedNodeId = firstReal))
    }

    fun connectPins(
        graph: ColorNodeGraph,
        fromId: String,
        toId: String,
        pinType: NodePinType,
        toSlot: Int = 0
    ): ColorNodeGraph {
        if (fromId == toId || toId == NODE_SRC_ID || fromId == NODE_OUT_ID) return graph
        val testLink = ColorNodeLink(linkId(fromId, toId, pinType, toSlot), fromId, toId, pinType, toSlot)
        if (createsCycle(graph, fromId, toId)) return graph
        val filtered = graph.links.filterNot { it.toNodeId == toId && it.pinType == pinType && it.toSlot == toSlot }
        return graph.copy(links = filtered + testLink)
    }

    fun removeLink(graph: ColorNodeGraph, linkIdToRemove: String): ColorNodeGraph {
        return graph.copy(links = graph.links.filterNot { it.id == linkIdToRemove })
    }

    fun deleteNode(graph: ColorNodeGraph, nodeId: String): ColorNodeGraph {
        if (nodeId == NODE_SRC_ID || nodeId == NODE_OUT_ID) return graph
        val remainingNodes = graph.nodes.filterNot { it.id == nodeId }
        if (remainingNodes.count { it.id != NODE_SRC_ID && it.id != NODE_OUT_ID } == 0) {
            return ensureInitialized(ColorGradeParams())
        }
        val inRgb = graph.links.firstOrNull { it.toNodeId == nodeId && it.pinType == NodePinType.RGB }?.fromNodeId
        val outRgbLinks = graph.links.filter { it.fromNodeId == nodeId && it.pinType == NodePinType.RGB }
        val kept = graph.links.filterNot { it.fromNodeId == nodeId || it.toNodeId == nodeId }.toMutableList()
        if (inRgb != null) {
            outRgbLinks.forEach { ol ->
                if (!createsCycle(graph.copy(links = kept), inRgb, ol.toNodeId)) {
                    kept.add(ColorNodeLink(linkId(inRgb, ol.toNodeId, NodePinType.RGB, ol.toSlot), inRgb, ol.toNodeId, NodePinType.RGB, ol.toSlot))
                }
            }
        }
        val nextSel = if (graph.selectedNodeId == nodeId) {
            remainingNodes.firstOrNull { it.type.isEditableGrade }?.id ?: NODE_SRC_ID
        } else graph.selectedNodeId
        return autoLayout(graph.copy(selectedNodeId = nextSel, nodes = remainingNodes, links = kept))
    }

    /** Assigns clean DaVinci left-to-right column & vertical lane coordinates via longest-path depth. */
    fun autoLayout(graph: ColorNodeGraph): ColorNodeGraph {
        val topo = topologicalOrder(graph)
        val depthMap = LinkedHashMap<String, Int>()
        graph.nodes.forEach { depthMap[it.id] = 0 }
        for (node in topo) {
            val d = depthMap[node.id] ?: 0
            for (l in graph.links) {
                if (l.fromNodeId == node.id) {
                    depthMap[l.toNodeId] = max(depthMap[l.toNodeId] ?: 0, d + 1)
                }
            }
        }
        val outDepth = (depthMap.filterKeys { it != NODE_OUT_ID }.values.maxOrNull() ?: 1) + 1
        depthMap[NODE_OUT_ID] = outDepth

        val byCol = topo.groupBy { depthMap[it.id] ?: 0 }
        val colSpacing = 195f
        val rowSpacing = 128f
        val baseY = 140f

        val positioned = graph.nodes.map { node ->
            val col = depthMap[node.id] ?: 0
            val colList = byCol[col].orEmpty()
            val rowIdx = colList.indexOfFirst { it.id == node.id }.coerceAtLeast(0)
            val totalRows = colList.size.coerceAtLeast(1)
            val yOffset = (rowIdx - (totalRows - 1) * 0.5f) * rowSpacing
            node.copy(
                posX = 40f + col * colSpacing,
                posY = baseY + yOffset
            )
        }
        return graph.copy(nodes = positioned)
    }

    fun buildTemplate(template: NodeWorkflowTemplate, currentCrop: CropTransformParams = CropTransformParams()): ColorNodeGraph {
        val src = ColorWorkflowNode(NODE_SRC_ID, 0, ColorNodeType.SOURCE, "Media In")
        val out = ColorWorkflowNode(NODE_OUT_ID, 99, ColorNodeType.OUTPUT, "Timeline Out")
        val g = when (template) {
            NodeWorkflowTemplate.THREE_NODE_STANDARD -> {
                val n1 = ColorWorkflowNode("n1", 1, ColorNodeType.SERIAL, "Exposure / WB", params = ColorGradeParams(contrast = 0.08f))
                val n2 = ColorWorkflowNode("n2", 2, ColorNodeType.SERIAL, "Primary Wheels", params = ColorGradeParams(gammaWheel = ColorWheelValue(r = 0.03f, b = -0.02f)))
                val n3 = ColorWorkflowNode("n3", 3, ColorNodeType.LUT, "Look 3D LUT", params = ColorGradeParams(lutId = "deep_cine", lutName = "Deep Cine", lutIntensity = 0.78f))
                ColorNodeGraph(
                    enabled = true,
                    selectedNodeId = "n2",
                    nodes = listOf(src, n1, n2, n3, out),
                    links = listOf(
                        ColorNodeLink("l1", NODE_SRC_ID, "n1"),
                        ColorNodeLink("l2", "n1", "n2"),
                        ColorNodeLink("l3", "n2", "n3"),
                        ColorNodeLink("l4", "n3", NODE_OUT_ID)
                    )
                )
            }

            NodeWorkflowTemplate.CINEMA_CST_PARALLEL -> {
                val n1 = ColorWorkflowNode("n1", 1, ColorNodeType.CST, "CST CineLog->Linear", params = ColorGradeParams(cst = CstParams(ColorSpaceOption.CINE_LOG, OutputColorSpaceOption.SRGB_709, ToneMapOption.ACES_FILMIC)))
                val n2 = ColorWorkflowNode("n2", 2, ColorNodeType.SERIAL, "Balanced Base", params = ColorGradeParams(contrast = 0.12f, shadows = -0.06f))
                val n3 = ColorWorkflowNode("n3", 3, ColorNodeType.SERIAL, "Warm Highlight", params = ColorGradeParams(gainWheel = ColorWheelValue(r = 0.12f, g = 0.04f, b = -0.08f)))
                val n4 = ColorWorkflowNode("n4", 4, ColorNodeType.SERIAL, "Teal Shadows", params = ColorGradeParams(liftWheel = ColorWheelValue(r = -0.08f, g = 0.02f, b = 0.11f)))
                val n5 = ColorWorkflowNode("n5", 5, ColorNodeType.PARALLEL, "Parallel Look")
                val n6 = ColorWorkflowNode("n6", 6, ColorNodeType.FILM_FX, "2383 + Halation", params = ColorGradeParams(filmLook = FilmLookParams(blend = 0.42f, stockIndex = 0), effects = OpticalEffectsParams(halationAmount = 0.28f, grainAmount = 0.16f)))
                ColorNodeGraph(
                    enabled = true,
                    selectedNodeId = "n3",
                    nodes = listOf(src, n1, n2, n3, n4, n5, n6, out),
                    links = listOf(
                        ColorNodeLink("l1", NODE_SRC_ID, "n1"),
                        ColorNodeLink("l2", "n1", "n2"),
                        ColorNodeLink("l3", "n2", "n3"),
                        ColorNodeLink("l4", "n2", "n4"),
                        ColorNodeLink("l5", "n3", "n5", NodePinType.RGB, 0),
                        ColorNodeLink("l6", "n4", "n5", NodePinType.RGB, 1),
                        ColorNodeLink("l7", "n5", "n6"),
                        ColorNodeLink("l8", "n6", NODE_OUT_ID)
                    )
                )
            }

            NodeWorkflowTemplate.PORTRAIT_INSIDE_OUTSIDE -> {
                val n1 = ColorWorkflowNode("n1", 1, ColorNodeType.SERIAL, "Base Exposure", params = ColorGradeParams(exposure = 0.10f, contrast = 0.08f))
                val n2 = ColorWorkflowNode(
                    "n2", 2, ColorNodeType.SERIAL, "Skin Window Key",
                    params = ColorGradeParams(
                        temperature = 0.10f,
                        maskLayers = listOf(MaskLayer("skin_w", MaskShapeType.CIRCLE, "Face Oval", radiusX = 0.28f, radiusY = 0.34f, feather = 0.35f))
                    )
                )
                val n3 = ColorWorkflowNode(
                    "n3", 3, ColorNodeType.OUTSIDE, "Outside BG Cool",
                    keyInvert = true,
                    params = ColorGradeParams(exposure = -0.22f, temperature = -0.14f, saturation = -0.12f)
                )
                val n4 = ColorWorkflowNode(
                    "n4", 4, ColorNodeType.FILM_FX, "Pro-Mist Bloom",
                    params = ColorGradeParams(effects = OpticalEffectsParams(diffusionAmount = 0.30f, bloomIntensity = 0.25f))
                )
                ColorNodeGraph(
                    enabled = true,
                    selectedNodeId = "n2",
                    nodes = listOf(src, n1, n2, n3, n4, out),
                    links = listOf(
                        ColorNodeLink("l1", NODE_SRC_ID, "n1"),
                        ColorNodeLink("l2", "n1", "n2"),
                        ColorNodeLink("l3", "n2", "n3", NodePinType.RGB, 0),
                        ColorNodeLink("l3k", "n2", "n3", NodePinType.KEY, 0),
                        ColorNodeLink("l4", "n3", "n4"),
                        ColorNodeLink("l5", "n4", NODE_OUT_ID)
                    )
                )
            }

            NodeWorkflowTemplate.YCBCR_SPLIT_COMBINE -> {
                val n1 = ColorWorkflowNode("n1", 1, ColorNodeType.SPLITTER, "Y/CbCr Split", splitYCbCr = true)
                val n2 = ColorWorkflowNode("n2", 2, ColorNodeType.SERIAL, "Y Luma Detail", splitChannel = NodeSplitChannel.LUMA, params = ColorGradeParams(contrast = 0.16f, details = DetailsParams(sharpen = 0.32f, clarity = 0.20f)))
                val n3 = ColorWorkflowNode("n3", 3, ColorNodeType.SERIAL, "CbCr Richness", splitChannel = NodeSplitChannel.CHROMA, params = ColorGradeParams(vibrance = 0.25f, filmSat = FilmSatParams(intensity = 0.22f)))
                val n4 = ColorWorkflowNode("n4", 4, ColorNodeType.COMBINER, "Y/CbCr Combiner", splitYCbCr = true)
                val n5 = ColorWorkflowNode("n5", 5, ColorNodeType.SERIAL, "Bleach Overlay", params = ColorGradeParams(bleachBypass = BleachBypassParams(amount = 0.45f)))
                val n6 = ColorWorkflowNode("n6", 6, ColorNodeType.LAYER, "Layer (Overlay)", blendMode = NodeBlendMode.OVERLAY, nodeOpacity = 0.35f)
                ColorNodeGraph(
                    enabled = true,
                    selectedNodeId = "n2",
                    nodes = listOf(src, n1, n2, n3, n4, n5, n6, out),
                    links = listOf(
                        ColorNodeLink("l1", NODE_SRC_ID, "n1"),
                        ColorNodeLink("l2", "n1", "n2", NodePinType.RGB, 0),
                        ColorNodeLink("l3", "n1", "n3", NodePinType.RGB, 0),
                        ColorNodeLink("l4", "n2", "n4", NodePinType.RGB, 0),
                        ColorNodeLink("l5", "n3", "n4", NodePinType.RGB, 1),
                        ColorNodeLink("l6", "n4", "n5"),
                        ColorNodeLink("l7", "n4", "n6", NodePinType.RGB, 0),
                        ColorNodeLink("l8", "n5", "n6", NodePinType.RGB, 1),
                        ColorNodeLink("l9", "n6", NODE_OUT_ID)
                    )
                )
            }

            NodeWorkflowTemplate.RGB_CHANNEL_SPLIT -> {
                val n1 = ColorWorkflowNode("n1", 1, ColorNodeType.SPLITTER, "RGB Splitter", splitYCbCr = false)
                val n2 = ColorWorkflowNode("n2", 2, ColorNodeType.SERIAL, "Red Emulsion", splitChannel = NodeSplitChannel.RED, params = ColorGradeParams(contrast = 0.14f, highlights = 0.10f))
                val n3 = ColorWorkflowNode("n3", 3, ColorNodeType.SERIAL, "Green Midtones", splitChannel = NodeSplitChannel.GREEN, params = ColorGradeParams(gammaWheel = ColorWheelValue(luma = 0.04f)))
                val n4 = ColorWorkflowNode("n4", 4, ColorNodeType.SERIAL, "Blue Toe Cool", splitChannel = NodeSplitChannel.BLUE, params = ColorGradeParams(shadows = -0.10f, fade = 0.12f))
                val n5 = ColorWorkflowNode("n5", 5, ColorNodeType.COMBINER, "RGB Combiner", splitYCbCr = false)
                val n6 = ColorWorkflowNode("n6", 6, ColorNodeType.FILM_FX, "Print Finish", params = ColorGradeParams(printSim = PrintSimParams(density = 0.18f, contrast = 0.15f)))
                ColorNodeGraph(
                    enabled = true,
                    selectedNodeId = "n2",
                    nodes = listOf(src, n1, n2, n3, n4, n5, n6, out),
                    links = listOf(
                        ColorNodeLink("l1", NODE_SRC_ID, "n1"),
                        ColorNodeLink("l2", "n1", "n2"),
                        ColorNodeLink("l3", "n1", "n3"),
                        ColorNodeLink("l4", "n1", "n4"),
                        ColorNodeLink("l5", "n2", "n5", NodePinType.RGB, 0),
                        ColorNodeLink("l6", "n3", "n5", NodePinType.RGB, 1),
                        ColorNodeLink("l7", "n4", "n5", NodePinType.RGB, 2),
                        ColorNodeLink("l8", "n5", "n6"),
                        ColorNodeLink("l9", "n6", NODE_OUT_ID)
                    )
                )
            }
        }
        return autoLayout(g)
    }
}
