#version 300 es
precision highp float;

in vec2 vStageUv;
out vec4 fragColor;

uniform sampler2D uTexBase;
uniform sampler2D uTexIn0;
uniform sampler2D uTexIn1;
uniform sampler2D uTexIn2;
uniform sampler2D uTexIn3;
uniform sampler2D uKeyTex;

// 0 = FINAL_PRESENT, 1 = PARALLEL_MIXER, 2 = LAYER_MIXER, 3 = KEY_MIXER,
// 4 = SPLITTER, 5 = COMBINER, 6 = KEY_BLEND
uniform int uMode;
uniform int uInputCount;
uniform int uOpMode;
uniform int uHasExternalKey;
uniform int uKeyInvert;
uniform float uKeyGain;
uniform float uKeyOffset;
uniform float uOpacity;
uniform float uSplitPos;
uniform int uSplitAxis;
uniform int uHighlightMode; // 0 = normal, 1 = red mask overlay, 2 = B&W matte highlight

float luma709(vec3 c) {
    return dot(c, vec3(0.2126, 0.7152, 0.0722));
}

vec3 applyBlend(vec3 base, vec3 top, int mode) {
    if (mode == 1) { // Multiply
        return base * top;
    } else if (mode == 2) { // Screen
        return 1.0 - (1.0 - base) * (1.0 - top);
    } else if (mode == 3) { // Overlay
        vec3 lo = 2.0 * base * top;
        vec3 hi = 1.0 - 2.0 * (1.0 - base) * (1.0 - top);
        return mix(lo, hi, step(0.5, base));
    } else if (mode == 4) { // Soft Light
        return mix(
            2.0 * base * top + base * base * (1.0 - 2.0 * top),
            sqrt(max(base, vec3(0.0))) * (2.0 * top - 1.0) + 2.0 * base * (1.0 - top),
            step(0.5, top)
        );
    } else if (mode == 5) { // Hard Light
        vec3 lo = 2.0 * base * top;
        vec3 hi = 1.0 - 2.0 * (1.0 - base) * (1.0 - top);
        return mix(lo, hi, step(0.5, top));
    } else if (mode == 6) { // Add / Linear Dodge
        return clamp(base + top, 0.0, 1.0);
    } else if (mode == 7) { // Color Dodge
        return clamp(base / max(vec3(1.0) - top, vec3(0.005)), 0.0, 1.0);
    } else if (mode == 8) { // Difference
        return abs(base - top);
    }
    return top; // 0 = Normal
}

float evalKey(float fallbackAlpha, vec2 uv) {
    float raw = (uHasExternalKey != 0) ? texture(uKeyTex, uv).a : fallbackAlpha;
    float k = clamp((raw + uKeyOffset) * uKeyGain, 0.0, 1.0);
    if (uKeyInvert != 0) k = 1.0 - k;
    return k;
}

void main() {
    vec2 uv = clamp(vStageUv, 0.0, 1.0);

    if (uMode == 0) {
        // FINAL_PRESENT: Split compare + Selected Node Matte Highlight / Red Overlay
        vec3 rawCol = texture(uTexBase, uv).rgb;
        vec3 outCol = texture(uTexIn0, uv).rgb;

        if (uSplitPos >= 0.0) {
            bool isBefore = (uSplitAxis == 0) ? (uv.x < uSplitPos) : (uv.y < uSplitPos);
            if (isBefore) {
                fragColor = vec4(rawCol, 1.0);
                return;
            }
        }

        if (uHighlightMode == 2) {
            float matte = clamp(texture(uKeyTex, uv).a, 0.0, 1.0);
            fragColor = vec4(vec3(matte), 1.0);
            return;
        } else if (uHighlightMode == 1) {
            float matte = clamp(texture(uKeyTex, uv).a, 0.0, 1.0);
            float tint = smoothstep(0.02, 0.98, matte) * 0.32;
            outCol = mix(outCol, vec3(0.96, 0.24, 0.28), tint);
        }

        fragColor = vec4(clamp(outCol, 0.0, 1.0), 1.0);
        return;
    }

    if (uMode == 1) {
        // PARALLEL_MIXER: DaVinci additive delta mix from common upstream base
        vec4 basePx = texture(uTexBase, uv);
        vec4 c0 = texture(uTexIn0, uv);
        vec4 c1 = (uInputCount >= 2) ? texture(uTexIn1, uv) : basePx;
        vec4 c2 = (uInputCount >= 3) ? texture(uTexIn2, uv) : basePx;
        vec4 c3 = (uInputCount >= 4) ? texture(uTexIn3, uv) : basePx;

        vec3 sumDelta = (c0.rgb - basePx.rgb);
        if (uInputCount >= 2) sumDelta += (c1.rgb - basePx.rgb);
        if (uInputCount >= 3) sumDelta += (c2.rgb - basePx.rgb);
        if (uInputCount >= 4) sumDelta += (c3.rgb - basePx.rgb);

        float maxA = c0.a;
        if (uInputCount >= 2) maxA = max(maxA, c1.a);
        if (uInputCount >= 3) maxA = max(maxA, c2.a);
        if (uInputCount >= 4) maxA = max(maxA, c3.a);

        fragColor = vec4(clamp(basePx.rgb + sumDelta, 0.0, 1.0), clamp(maxA, 0.0, 1.0));
        return;
    }

    if (uMode == 2) {
        // LAYER_MIXER: Base (In0) + Top (In1) blended with key matte & opacity
        vec4 bottom = texture(uTexIn0, uv);
        vec4 top = texture(uTexIn1, uv);
        float k = evalKey(top.a, uv);
        float w = clamp(k * uOpacity, 0.0, 1.0);
        vec3 blended = applyBlend(bottom.rgb, top.rgb, uOpMode);
        fragColor = vec4(clamp(mix(bottom.rgb, blended, w), 0.0, 1.0), clamp(max(bottom.a, k), 0.0, 1.0));
        return;
    }

    if (uMode == 3) {
        // KEY_MIXER: Composite alpha mattes across inputs
        float k0 = texture(uTexIn0, uv).a;
        float k1 = (uInputCount >= 2) ? texture(uTexIn1, uv).a : 0.0;
        float k2 = (uInputCount >= 3) ? texture(uTexIn2, uv).a : 0.0;
        float k3 = (uInputCount >= 4) ? texture(uTexIn3, uv).a : 0.0;
        float res = k0;
        if (uOpMode == 1) { // Subtract
            if (uInputCount >= 2) res = clamp(k0 - k1, 0.0, 1.0);
            if (uInputCount >= 3) res = clamp(res - k2, 0.0, 1.0);
        } else if (uOpMode == 2) { // Intersect
            if (uInputCount >= 2) res = min(res, k1);
            if (uInputCount >= 3) res = min(res, k2);
            if (uInputCount >= 4) res = min(res, k3);
        } else if (uOpMode == 3) { // XOR
            if (uInputCount >= 2) res = abs(k0 - k1);
        } else { // Add / Union
            if (uInputCount >= 2) res = max(res, k1);
            if (uInputCount >= 3) res = max(res, k2);
            if (uInputCount >= 4) res = max(res, k3);
        }
        res = clamp((res + uKeyOffset) * uKeyGain, 0.0, 1.0);
        if (uKeyInvert != 0) res = 1.0 - res;
        fragColor = vec4(vec3(res), res);
        return;
    }

    if (uMode == 4) {
        // SPLITTER: Extract visual/isolated representation cleanly
        vec4 src = texture(uTexIn0, uv);
        if (uOpMode == 0) { // Luma
            float y = luma709(src.rgb);
            fragColor = vec4(vec3(y), src.a);
        } else if (uOpMode == 1) { // Chroma (0.5 midpoint centered)
            float y = luma709(src.rgb);
            fragColor = vec4(clamp(src.rgb - vec3(y) + vec3(0.5), 0.0, 1.0), src.a);
        } else if (uOpMode == 2) {
            fragColor = vec4(vec3(src.r), src.a);
        } else if (uOpMode == 3) {
            fragColor = vec4(vec3(src.g), src.a);
        } else if (uOpMode == 4) {
            fragColor = vec4(vec3(src.b), src.a);
        } else {
            fragColor = src;
        }
        return;
    }

    if (uMode == 5) {
        // COMBINER: Recombine Y + Chroma (uOpMode == 1) or R + G + B (uOpMode == 0)
        vec4 c0 = texture(uTexIn0, uv);
        vec4 c1 = (uInputCount >= 2) ? texture(uTexIn1, uv) : c0;
        vec4 c2 = (uInputCount >= 3) ? texture(uTexIn2, uv) : c1;
        if (uOpMode == 1) {
            float y = luma709(c0.rgb);
            float yCh = luma709(c1.rgb);
            vec3 chromaDiff = c1.rgb - vec3(yCh);
            fragColor = vec4(clamp(vec3(y) + chromaDiff, 0.0, 1.0), max(c0.a, c1.a));
        } else {
            fragColor = vec4(clamp(vec3(c0.r, c1.g, c2.b), 0.0, 1.0), max(c0.a, max(c1.a, c2.a)));
        }
        return;
    }

    // MODE 6: KEY_BLEND (Blend Base -> Graded using external/self Key Matte + Invert/Gain/Opacity)
    vec4 base = texture(uTexBase, uv);
    vec4 graded = texture(uTexIn0, uv);
    float k = evalKey(graded.a, uv);
    float w = clamp(k * uOpacity, 0.0, 1.0);
    fragColor = vec4(mix(base.rgb, graded.rgb, w), k);
}
