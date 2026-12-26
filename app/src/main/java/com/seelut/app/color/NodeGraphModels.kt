package com.seelut.app.color

enum class ColorNodeType(
    val shortCode: String,
    val label: String,
    val isEditableGrade: Boolean
) {
    SOURCE("IN", "Media Source", false),
    OUTPUT("OUT", "Final Output", false),
    SERIAL("SER", "Serial Node", true),
    OUTSIDE("OUTS", "Outside Node", true),
    PARALLEL("PAR", "Parallel Mixer", false),
    LAYER("LYR", "Layer Mixer", false),
    KEY_MIXER("KEY", "Key Mixer", false),
    SPLITTER("SPL", "Channel Splitter", false),
    COMBINER("CMB", "Channel Combiner", false),
    CST("CST", "CST Transform", true),
    LUT("LUT", "3D LUT Node", true),
    FILM_FX("FX", "Film & Optical FX", true),
    COMPOUND("GRP", "Compound Node", false)
}

enum class NodePinType {
    RGB,
    KEY
}

enum class NodeBlendMode(val id: Int, val label: String) {
    NORMAL(0, "Normal"),
    MULTIPLY(1, "Multiply"),
    SCREEN(2, "Screen"),
    OVERLAY(3, "Overlay"),
    SOFT_LIGHT(4, "Soft Light"),
    HARD_LIGHT(5, "Hard Light"),
    ADD(6, "Add / Linear Dodge"),
    COLOR_DODGE(7, "Color Dodge"),
    DIFFERENCE(8, "Difference")
}

enum class KeyMixOp(val id: Int, val label: String) {
    ADD(0, "Add (Union)"),
    SUBTRACT(1, "Subtract"),
    INTERSECT(2, "Intersect (AND)"),
    XOR(3, "Exclusive OR")
}

enum class NodeSplitChannel(val id: Int, val label: String) {
    LUMA(0, "Y (Luma)"),
    CHROMA(1, "CbCr (Chroma)"),
    RED(2, "Red Channel"),
    GREEN(3, "Green Channel"),
    BLUE(4, "Blue Channel")
}

enum class NodeWorkflowTemplate(val title: String, val subtitle: String) {
    THREE_NODE_STANDARD("Standard 3-Node", "CST / Balance -> Primaries -> Look LUT"),
    CINEMA_CST_PARALLEL("Cinema CST + Parallel", "Log-C -> Primaries -> Dual Parallel Look -> 2383 Halation -> Rec.709"),
    PORTRAIT_INSIDE_OUTSIDE("Portrait Inside / Outside", "Skin Radial Key -> Inverted Outside BG Grade -> Soft Diffusion Layer"),
    YCBCR_SPLIT_COMBINE("Y/CbCr Split + Bleach Layer", "Separate Luma & Chroma branches + Combiner + Overlay Bleach"),
    RGB_CHANNEL_SPLIT("RGB Channel Split", "3-way R/G/B isolated Curves/Grain -> Combiner")
}

data class ColorWorkflowNode(
    val id: String,
    val indexNumber: Int,
    val type: ColorNodeType,
    val label: String,
    val posX: Float = 0f,
    val posY: Float = 0f,
    val bypassed: Boolean = false,
    val soloHighlight: Boolean = false,
    val nodeOpacity: Float = 1f,
    val keyGain: Float = 1f,
    val keyOffset: Float = 0f,
    val keyInvert: Boolean = false,
    val blendMode: NodeBlendMode = NodeBlendMode.NORMAL,
    val keyMixOp: KeyMixOp = KeyMixOp.ADD,
    val splitChannel: NodeSplitChannel = NodeSplitChannel.LUMA,
    val splitYCbCr: Boolean = false,
    val params: ColorGradeParams = ColorGradeParams(),
    val subNodes: List<ColorWorkflowNode> = emptyList(),
    val subLinks: List<ColorNodeLink> = emptyList()
)

data class ColorNodeLink(
    val id: String,
    val fromNodeId: String,
    val toNodeId: String,
    val pinType: NodePinType = NodePinType.RGB,
    val toSlot: Int = 0
)

data class ColorNodeGraph(
    val enabled: Boolean = false,
    val selectedNodeId: String = "n1",
    val nodes: List<ColorWorkflowNode> = emptyList(),
    val links: List<ColorNodeLink> = emptyList()
) {
    fun isEffectivelyEmpty(): Boolean = !enabled || nodes.isEmpty()

    fun findNode(id: String): ColorWorkflowNode? = nodes.firstOrNull { it.id == id }

    fun activeEditableNode(): ColorWorkflowNode? {
        val sel = findNode(selectedNodeId)
        if (sel != null && sel.type.isEditableGrade) return sel
        return nodes.firstOrNull { it.type.isEditableGrade }
    }

    fun structuralSignature(): Int {
        var h = enabled.hashCode()
        for (n in nodes) {
            h = 31 * h + n.id.hashCode()
            h = 31 * h + n.type.ordinal
            h = 31 * h + n.bypassed.hashCode()
            h = 31 * h + n.blendMode.ordinal
            h = 31 * h + n.keyMixOp.ordinal
            h = 31 * h + n.splitChannel.ordinal
            h = 31 * h + n.keyInvert.hashCode()
            h = 31 * h + n.nodeOpacity.hashCode()
            h = 31 * h + n.keyGain.hashCode()
            h = 31 * h + n.params.hashCode()
            h = 31 * h + n.subNodes.size
        }
        for (l in links) {
            h = 31 * h + l.fromNodeId.hashCode()
            h = 31 * h + l.toNodeId.hashCode()
            h = 31 * h + l.pinType.ordinal
            h = 31 * h + l.toSlot
        }
        return h
    }
}
