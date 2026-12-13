#include "color_core.h"

#include <algorithm>
#include <cmath>

namespace seelut {

namespace {

constexpr float kBandCenters[8] = {
    0.0f / 360.0f,
    30.0f / 360.0f,
    60.0f / 360.0f,
    120.0f / 360.0f,
    180.0f / 360.0f,
    240.0f / 360.0f,
    275.0f / 360.0f,
    320.0f / 360.0f,
};

constexpr float kBandWidths[8] = {
    35.0f / 360.0f,
    30.0f / 360.0f,
    40.0f / 360.0f,
    55.0f / 360.0f,
    55.0f / 360.0f,
    45.0f / 360.0f,
    40.0f / 360.0f,
    40.0f / 360.0f,
};

inline float clamp01(float x) {
    return x < 0.0f ? 0.0f : (x > 1.0f ? 1.0f : x);
}

inline float smoothstep(float edge0, float edge1, float x) {
    float t = clamp01((x - edge0) / (edge1 - edge0));
    return t * t * (3.0f - 2.0f * t);
}

inline float srgbToLinear(float c) {
    if (c <= 0.04045f) return c / 12.92f;
    return std::pow((c + 0.055f) / 1.055f, 2.4f);
}

inline float linearToSrgb(float c) {
    c = std::max(0.0f, c);
    if (c <= 0.0031308f) return c * 12.92f;
    return 1.055f * std::pow(c, 1.0f / 2.4f) - 0.055f;
}

inline float rec709Luma(float r, float g, float b) {
    return 0.2126f * r + 0.7152f * g + 0.0722f * b;
}

inline void rgbToHsl(float r, float g, float b, float& h, float& s, float& l) {
    float maxC = std::max({r, g, b});
    float minC = std::min({r, g, b});
    l = 0.5f * (maxC + minC);
    float d = maxC - minC;
    if (d <= 1e-6f) {
        h = 0.0f;
        s = 0.0f;
        return;
    }
    s = l > 0.5f ? d / (2.0f - maxC - minC) : d / (maxC + minC);
    if (maxC == r) {
        h = (g - b) / d + (g < b ? 6.0f : 0.0f);
    } else if (maxC == g) {
        h = (b - r) / d + 2.0f;
    } else {
        h = (r - g) / d + 4.0f;
    }
    h /= 6.0f;
}

inline float hueToRgb(float p, float q, float t) {
    if (t < 0.0f) t += 1.0f;
    if (t > 1.0f) t -= 1.0f;
    if (t < 1.0f / 6.0f) return p + (q - p) * 6.0f * t;
    if (t < 0.5f) return q;
    if (t < 2.0f / 3.0f) return p + (q - p) * (2.0f / 3.0f - t) * 6.0f;
    return p;
}

inline void hslToRgb(float h, float s, float l, float& r, float& g, float& b) {
    if (s <= 1e-6f) {
        r = g = b = l;
        return;
    }
    float q = l < 0.5f ? l * (1.0f + s) : l + s - l * s;
    float p = 2.0f * l - q;
    r = hueToRgb(p, q, h + 1.0f / 3.0f);
    g = hueToRgb(p, q, h);
    b = hueToRgb(p, q, h - 1.0f / 3.0f);
}

inline float sampleCurve(const float* curve256, float x) {
    float pos = clamp01(x) * 255.0f;
    int i0 = static_cast<int>(pos);
    int i1 = std::min(i0 + 1, 255);
    float f = pos - static_cast<float>(i0);
    return curve256[i0] * (1.0f - f) + curve256[i1] * f;
}

}  // namespace

void initIdentityCurves(BasicGradeParams& params) {
    for (int i = 0; i < 256; ++i) {
        float v = static_cast<float>(i) / 255.0f;
        params.curveR[i] = v;
        params.curveG[i] = v;
        params.curveB[i] = v;
        params.curveMaster[i] = v;
    }
}

void sampleLut3D(
    const float* lutRgb,
    int lutSize,
    float r, float g, float b,
    float& outR, float& outG, float& outB
) {
    if (!lutRgb || lutSize < 2) {
        outR = r;
        outG = g;
        outB = b;
        return;
    }
    const float scale = static_cast<float>(lutSize - 1);
    const float fr = clamp01(r) * scale;
    const float fg = clamp01(g) * scale;
    const float fb = clamp01(b) * scale;

    const int r0 = std::min(static_cast<int>(fr), lutSize - 2);
    const int g0 = std::min(static_cast<int>(fg), lutSize - 2);
    const int b0 = std::min(static_cast<int>(fb), lutSize - 2);
    const float dr = fr - static_cast<float>(r0);
    const float dg = fg - static_cast<float>(g0);
    const float db = fb - static_cast<float>(b0);

    auto at = [&](int ir, int ig, int ib, int c) -> float {
        int idx = ((ib * lutSize + ig) * lutSize + ir) * 3 + c;
        return lutRgb[idx];
    };

    for (int c = 0; c < 3; ++c) {
        float c000 = at(r0, g0, b0, c);
        float c100 = at(r0 + 1, g0, b0, c);
        float c010 = at(r0, g0 + 1, b0, c);
        float c110 = at(r0 + 1, g0 + 1, b0, c);
        float c001 = at(r0, g0, b0 + 1, c);
        float c101 = at(r0 + 1, g0, b0 + 1, c);
        float c011 = at(r0, g0 + 1, b0 + 1, c);
        float c111 = at(r0 + 1, g0 + 1, b0 + 1, c);

        float c00 = c000 + (c100 - c000) * dr;
        float c10 = c010 + (c110 - c010) * dr;
        float c01 = c001 + (c101 - c001) * dr;
        float c11 = c011 + (c111 - c011) * dr;

        float c0 = c00 + (c10 - c00) * dg;
        float c1 = c01 + (c11 - c01) * dg;
        float res = c0 + (c1 - c0) * db;
        if (c == 0) outR = res;
        else if (c == 1) outG = res;
        else outB = res;
    }
}

void gradePixel(
    float r, float g, float b,
    const BasicGradeParams& params,
    const float* lutRgb,
    int lutSize,
    float& outR, float& outG, float& outB
) {
    // 1. Convert sRGB to linear working space
    float lr = srgbToLinear(clamp01(r));
    float lg = srgbToLinear(clamp01(g));
    float lb = srgbToLinear(clamp01(b));

    // 2. Exposure (linear stops) + White Balance (Temperature & Tint)
    if (params.exposure != 0.0f) {
        float gain = std::exp2(params.exposure);
        lr *= gain;
        lg *= gain;
        lb *= gain;
    }
    if (params.temperature != 0.0f || params.tint != 0.0f) {
        float tWarm = params.temperature * 0.22f;
        float tMagenta = params.tint * 0.16f;
        lr *= std::max(0.2f, 1.0f + tWarm + tMagenta * 0.45f);
        lg *= std::max(0.2f, 1.0f - tMagenta);
        lb *= std::max(0.2f, 1.0f - tWarm + tMagenta * 0.45f);
    }

    // C1-smooth highlight roll-off only when linear values exceed 1.0
    auto softCap = [](float x) -> float {
        if (x <= 0.85f) return std::max(0.0f, x);
        float t = x - 0.85f;
        return 0.85f + (0.15f * t) / (0.15f + t);
    };
    if (lr > 1.0f || lg > 1.0f || lb > 1.0f) {
        lr = clamp01(softCap(lr));
        lg = clamp01(softCap(lg));
        lb = clamp01(softCap(lb));
    }

    // 3. Perceptual sRGB tone shaping
    float sr = linearToSrgb(lr);
    float sg = linearToSrgb(lg);
    float sb = linearToSrgb(lb);

    sr = clamp01(sr + params.brightness * 0.25f);
    sg = clamp01(sg + params.brightness * 0.25f);
    sb = clamp01(sb + params.brightness * 0.25f);

    if (params.contrast != 0.0f) {
        float c = 1.0f + params.contrast * 0.85f;
        sr = clamp01((sr - 0.5f) * c + 0.5f);
        sg = clamp01((sg - 0.5f) * c + 0.5f);
        sb = clamp01((sb - 0.5f) * c + 0.5f);
    }

    if (params.highlights != 0.0f || params.shadows != 0.0f || params.whites != 0.0f || params.blacks != 0.0f) {
        float luma = rec709Luma(sr, sg, sb);
        float shadowMask = 1.0f - smoothstep(0.0f, 0.55f, luma);
        float highMask = smoothstep(0.45f, 1.0f, luma);
        float blackMask = 1.0f - smoothstep(0.0f, 0.25f, luma);
        float whiteMask = smoothstep(0.75f, 1.0f, luma);

        float delta =
            params.shadows * 0.35f * shadowMask +
            params.highlights * 0.35f * highMask +
            params.blacks * 0.25f * blackMask +
            params.whites * 0.25f * whiteMask;

        sr = clamp01(sr + delta);
        sg = clamp01(sg + delta);
        sb = clamp01(sb + delta);
    }

    if (params.fade > 0.0f) {
        float lift = params.fade * 0.16f;
        sr = lift + sr * (1.0f - lift);
        sg = lift + sg * (1.0f - lift);
        sb = lift + sb * (1.0f - lift);
    }

    // 3b. Color Wheels: Gain, Lift, Gamma, Offset
    auto hasWheel = [](const float w[4]) {
        return w[0] != 0.0f || w[1] != 0.0f || w[2] != 0.0f || w[3] != 0.0f;
    };
    if (hasWheel(params.gain) || hasWheel(params.lift) || hasWheel(params.gamma) || hasWheel(params.offset)) {
        float gR = std::max(0.05f, 1.0f + (params.gain[0] + params.gain[3]) * 0.65f);
        float gG = std::max(0.05f, 1.0f + (params.gain[1] + params.gain[3]) * 0.65f);
        float gB = std::max(0.05f, 1.0f + (params.gain[2] + params.gain[3]) * 0.65f);
        sr = clamp01(sr * gR);
        sg = clamp01(sg * gG);
        sb = clamp01(sb * gB);

        float lR = (params.lift[0] + params.lift[3]) * 0.28f;
        float lG = (params.lift[1] + params.lift[3]) * 0.28f;
        float lB = (params.lift[2] + params.lift[3]) * 0.28f;
        sr = clamp01(sr + lR * (1.0f - sr));
        sg = clamp01(sg + lG * (1.0f - sg));
        sb = clamp01(sb + lB * (1.0f - sb));

        if (hasWheel(params.gamma)) {
            float gmR = 1.0f / std::clamp(1.0f + (params.gamma[0] + params.gamma[3]) * 0.85f, 0.2f, 4.0f);
            float gmG = 1.0f / std::clamp(1.0f + (params.gamma[1] + params.gamma[3]) * 0.85f, 0.2f, 4.0f);
            float gmB = 1.0f / std::clamp(1.0f + (params.gamma[2] + params.gamma[3]) * 0.85f, 0.2f, 4.0f);
            sr = clamp01(std::pow(sr, gmR));
            sg = clamp01(std::pow(sg, gmG));
            sb = clamp01(std::pow(sb, gmB));
        }

        sr = clamp01(sr + (params.offset[0] + params.offset[3]) * 0.25f);
        sg = clamp01(sg + (params.offset[1] + params.offset[3]) * 0.25f);
        sb = clamp01(sb + (params.offset[2] + params.offset[3]) * 0.25f);
    }

    // 4. Saturation & Vibrance
    if (params.saturation != 0.0f || params.vibrance != 0.0f) {
        float luma = rec709Luma(sr, sg, sb);
        float maxC = std::max({sr, sg, sb});
        float minC = std::min({sr, sg, sb});
        float chroma = maxC - minC;
        float vibWeight = 1.0f - clamp01(chroma);
        float satFactor = std::max(0.0f, 1.0f + params.saturation + params.vibrance * vibWeight * 0.85f);
        sr = clamp01(luma + (sr - luma) * satFactor);
        sg = clamp01(luma + (sg - luma) * satFactor);
        sb = clamp01(luma + (sb - luma) * satFactor);
    }

    // 5. 8-Band HSL Mixer
    bool hasHsl = false;
    for (int i = 0; i < 8; ++i) {
        if (params.hslHue[i] != 0.0f || params.hslSat[i] != 0.0f || params.hslLum[i] != 0.0f) {
            hasHsl = true;
            break;
        }
    }
    if (hasHsl) {
        float h = 0.0f, s = 0.0f, l = 0.0f;
        rgbToHsl(sr, sg, sb, h, s, l);
        if (s > 1e-4f) {
            float dHue = 0.0f;
            float dSat = 0.0f;
            float dLum = 0.0f;
            for (int i = 0; i < 8; ++i) {
                float dist = std::fabs(h - kBandCenters[i]);
                dist = std::min(dist, 1.0f - dist);
                float w = 1.0f - smoothstep(0.0f, kBandWidths[i], dist);
                dHue += w * params.hslHue[i];
                dSat += w * params.hslSat[i];
                dLum += w * params.hslLum[i];
            }
            float satMask = smoothstep(0.02f, 0.14f, s);
            h = std::fmod(h + dHue * (30.0f / 360.0f) * satMask + 1.0f, 1.0f);
            s = clamp01(s * std::max(0.0f, 1.0f + dSat * satMask));
            l = clamp01(l + dLum * 0.28f * satMask);
            hslToRgb(h, s, l, sr, sg, sb);
        }
    }

    // 6. RGB & Master Curves
    sr = sampleCurve(params.curveR, sr);
    sg = sampleCurve(params.curveG, sg);
    sb = sampleCurve(params.curveB, sb);
    sr = sampleCurve(params.curveMaster, sr);
    sg = sampleCurve(params.curveMaster, sg);
    sb = sampleCurve(params.curveMaster, sb);

    // 7. 3D LUT with intensity blend
    if (lutRgb != nullptr && lutSize >= 2 && params.lutIntensity > 0.0f) {
        float lrOut = 0.0f, lgOut = 0.0f, lbOut = 0.0f;
        sampleLut3D(lutRgb, lutSize, sr, sg, sb, lrOut, lgOut, lbOut);
        float alpha = clamp01(params.lutIntensity);
        sr = clamp01(sr * (1.0f - alpha) + lrOut * alpha);
        sg = clamp01(sg * (1.0f - alpha) + lgOut * alpha);
        sb = clamp01(sb * (1.0f - alpha) + lbOut * alpha);
    }

    outR = clamp01(sr);
    outG = clamp01(sg);
    outB = clamp01(sb);
}

void gradeRgba8(
    const uint8_t* srcRgba,
    uint8_t* dstRgba,
    int pixelCount,
    const BasicGradeParams& params,
    const float* lutRgb,
    int lutSize
) {
    if (!srcRgba || !dstRgba || pixelCount <= 0) return;
    for (int i = 0; i < pixelCount; ++i) {
        const int idx = i * 4;
        float r = static_cast<float>(srcRgba[idx]) / 255.0f;
        float g = static_cast<float>(srcRgba[idx + 1]) / 255.0f;
        float b = static_cast<float>(srcRgba[idx + 2]) / 255.0f;
        float oR = 0.0f, oG = 0.0f, oB = 0.0f;
        gradePixel(r, g, b, params, lutRgb, lutSize, oR, oG, oB);
        dstRgba[idx] = static_cast<uint8_t>(std::lround(oR * 255.0f));
        dstRgba[idx + 1] = static_cast<uint8_t>(std::lround(oG * 255.0f));
        dstRgba[idx + 2] = static_cast<uint8_t>(std::lround(oB * 255.0f));
        dstRgba[idx + 3] = srcRgba[idx + 3];
    }
}

void bakeGradeToLut3D(
    const BasicGradeParams& params,
    const float* baseLutRgb,
    int baseLutSize,
    int outLutSize,
    float* outLutRgb
) {
    if (!outLutRgb || outLutSize < 2) return;
    const float denom = static_cast<float>(outLutSize - 1);
    for (int ib = 0; ib < outLutSize; ++ib) {
        float b = static_cast<float>(ib) / denom;
        for (int ig = 0; ig < outLutSize; ++ig) {
            float g = static_cast<float>(ig) / denom;
            for (int ir = 0; ir < outLutSize; ++ir) {
                float r = static_cast<float>(ir) / denom;
                float oR = 0.0f, oG = 0.0f, oB = 0.0f;
                gradePixel(r, g, b, params, baseLutRgb, baseLutSize, oR, oG, oB);
                int idx = ((ib * outLutSize + ig) * outLutSize + ir) * 3;
                outLutRgb[idx] = oR;
                outLutRgb[idx + 1] = oG;
                outLutRgb[idx + 2] = oB;
            }
        }
    }
}

}  // namespace seelut
