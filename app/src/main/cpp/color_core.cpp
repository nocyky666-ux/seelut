#include "color_core.h"

#include <algorithm>
#include <cmath>

namespace seelut {

namespace {

inline float clampf(float v, float lo, float hi) {
    return std::max(lo, std::min(hi, v));
}

inline float smoothstepf(float e0, float e1, float x) {
    float t = clampf((x - e0) / (e1 - e0), 0.0f, 1.0f);
    return t * t * (3.0f - 2.0f * t);
}

inline float rec709Luma(float r, float g, float b) {
    return 0.2126f * r + 0.7152f * g + 0.0722f * b;
}

inline float srgbToLinear(float c) {
    return (c <= 0.04045f) ? (c / 12.92f) : std::pow((c + 0.055f) / 1.055f, 2.4f);
}

inline float linearToSrgb(float c) {
    if (c <= 0.0f) return 0.0f;
    if (c >= 1.0f) return 1.0f;
    return (c <= 0.0031308f) ? (c * 12.92f) : (1.055f * std::pow(c, 1.0f / 2.4f) - 0.055f);
}

inline float sampleCurve(const float table[256], float v) {
    float scaled = clampf(v, 0.0f, 1.0f) * 255.0f;
    int i0 = static_cast<int>(scaled);
    int i1 = std::min(255, i0 + 1);
    float frac = scaled - static_cast<float>(i0);
    return table[i0] + (table[i1] - table[i0]) * frac;
}

void rgbToHsl(float r, float g, float b, float& outH, float& outS, float& outL) {
    float maxC = std::max(r, std::max(g, b));
    float minC = std::min(r, std::min(g, b));
    outL = 0.5f * (maxC + minC);
    float d = maxC - minC;
    if (d <= 1e-6f) {
        outH = 0.0f;
        outS = 0.0f;
        return;
    }
    outS = (outL > 0.5f) ? (d / (2.0f - maxC - minC)) : (d / (maxC + minC));
    if (maxC == r) {
        outH = (g - b) / d + (g < b ? 6.0f : 0.0f);
    } else if (maxC == g) {
        outH = (b - r) / d + 2.0f;
    } else {
        outH = (r - g) / d + 4.0f;
    }
    outH /= 6.0f;
}

inline float hue2rgb(float p, float q, float t) {
    if (t < 0.0f) t += 1.0f;
    if (t > 1.0f) t -= 1.0f;
    if (t < 1.0f / 6.0f) return p + (q - p) * 6.0f * t;
    if (t < 0.5f) return q;
    if (t < 2.0f / 3.0f) return p + (q - p) * (2.0f / 3.0f - t) * 6.0f;
    return p;
}

void hslToRgb(float h, float s, float l, float& outR, float& outG, float& outB) {
    if (s <= 1e-6f) {
        outR = outG = outB = l;
        return;
    }
    float q = (l < 0.5f) ? (l * (1.0f + s)) : (l + s - l * s);
    float p = 2.0f * l - q;
    outR = hue2rgb(p, q, h + 1.0f / 3.0f);
    outG = hue2rgb(p, q, h);
    outB = hue2rgb(p, q, h - 1.0f / 3.0f);
}

inline float wrapHueDiff(float a, float b) {
    float d = std::fabs(a - b);
    return std::min(d, 1.0f - d);
}

inline float logToLinCineon(float v, float toe = 0.095f, float slope = 5.5f) {
    float x = clampf(v, 0.0f, 1.0f);
    float cut = std::exp((x - 0.386f) / 0.145f) - 0.01f;
    return std::max(0.0f, cut * 0.18f + toe * x * (1.0f / slope));
}

void inputCstToLinearRec709(int space, float& r, float& g, float& b) {
    switch (space) {
        case 1:  // Generic Log
        case 2: {  // CineLog
            float lr = logToLinCineon(r, space == 2 ? 0.08f : 0.10f, 5.2f);
            float lg = logToLinCineon(g, space == 2 ? 0.08f : 0.10f, 5.2f);
            float lb = logToLinCineon(b, space == 2 ? 0.08f : 0.10f, 5.2f);
            if (space == 2) {
                r = clampf(1.18f * lr - 0.12f * lg - 0.06f * lb, 0.0f, 16.0f);
                g = clampf(-0.04f * lr + 1.10f * lg - 0.06f * lb, 0.0f, 16.0f);
                b = clampf(-0.02f * lr - 0.10f * lg + 1.12f * lb, 0.0f, 16.0f);
            } else {
                r = lr; g = lg; b = lb;
            }
            break;
        }
        case 3: {  // SoftLog
            auto fn = [](float v) { return std::pow(clampf(v, 0.0f, 1.0f), 2.15f) * 1.18f; };
            r = fn(r); g = fn(g); b = fn(b);
            break;
        }
        case 4: {  // HLG OETF^-1
            auto invHlg = [](float e) {
                constexpr float a = 0.17883277f, bC = 0.28466892f, c = 0.55991073f;
                return (e <= 0.5f) ? (e * e / 3.0f) : ((std::exp((e - c) / a) + bC) / 12.0f);
            };
            r = invHlg(r); g = invHlg(g); b = invHlg(b);
            break;
        }
        case 5: {  // PQ (ST 2084 scaled to SDR diffuse peak)
            auto invPq = [](float n) {
                constexpr float m1 = 0.1593017578125f, m2 = 78.84375f;
                constexpr float c1 = 0.8359375f, c2 = 18.8515625f, c3 = 18.6875f;
                float p = std::pow(clampf(n, 0.0f, 1.0f), 1.0f / m2);
                float num = std::max(p - c1, 0.0f);
                float den = std::max(c2 - c3 * p, 1e-5f);
                return std::pow(num / den, 1.0f / m1) * 12.0f;
            };
            r = invPq(r); g = invPq(g); b = invPq(b);
            break;
        }
        case 6: {  // ACEScct-like
            auto invAcct = [](float v) {
                return (v <= 0.155251f) ? ((v - 0.0729055f) / 10.5402f) : std::exp2(v * 17.52f - 9.72f);
            };
            r = std::max(0.0f, invAcct(r));
            g = std::max(0.0f, invAcct(g));
            b = std::max(0.0f, invAcct(b));
            break;
        }
        case 7:  // Already linear
            break;
        default:
            r = srgbToLinear(r);
            g = srgbToLinear(g);
            b = srgbToLinear(b);
            break;
    }
}

void applyToneMapLinear(int mode, float& r, float& g, float& b) {
    if (mode == 0) {
        if (r > 1.0f || g > 1.0f || b > 1.0f) {
            auto roll = [](float v) {
                if (v <= 0.85f) return std::max(v, 0.0f);
                float over = v - 0.85f;
                return 0.85f + (0.15f * over) / (0.15f + over);
            };
            r = clampf(roll(r), 0.0f, 1.0f);
            g = clampf(roll(g), 0.0f, 1.0f);
            b = clampf(roll(b), 0.0f, 1.0f);
        }
        return;
    }
    if (mode == 1) {  // Reinhard
        r = r / (1.0f + r);
        g = g / (1.0f + g);
        b = b / (1.0f + b);
        return;
    }
    if (mode == 2) {  // ACES Filmic curve
        auto aces = [](float x) {
            x = std::max(0.0f, x);
            return clampf((x * (2.51f * x + 0.03f)) / (x * (2.43f * x + 0.59f) + 0.14f), 0.0f, 1.0f);
        };
        r = aces(r); g = aces(g); b = aces(b);
        return;
    }
    // 3 = Luminance soft rolloff
    float l = rec709Luma(r, g, b);
    if (l > 0.72f) {
        float newL = 0.72f + (0.28f * (l - 0.72f)) / (0.28f + (l - 0.72f) * 0.9f);
        float scale = newL / std::max(l, 1e-5f);
        r = clampf(r * scale, 0.0f, 1.0f);
        g = clampf(g * scale, 0.0f, 1.0f);
        b = clampf(b * scale, 0.0f, 1.0f);
    }
}

void outputCstFromLinearRec709(int space, float& r, float& g, float& b) {
    switch (space) {
        case 1: {  // Display P3 approximation matrix
            float pr = clampf(0.8225f * r + 0.1774f * g + 0.0001f * b, 0.0f, 1.0f);
            float pg = clampf(0.0332f * r + 0.9669f * g - 0.0001f * b, 0.0f, 1.0f);
            float pb = clampf(0.0171f * r + 0.0724f * g + 0.9105f * b, 0.0f, 1.0f);
            r = linearToSrgb(pr); g = linearToSrgb(pg); b = linearToSrgb(pb);
            break;
        }
        case 2: {  // Rec.2020 gamut compression + 2.4 OETF
            float rr = clampf(0.6274f * r + 0.3293f * g + 0.0433f * b, 0.0f, 1.0f);
            float gg = clampf(0.0691f * r + 0.9195f * g + 0.0114f * b, 0.0f, 1.0f);
            float bb = clampf(0.0164f * r + 0.0880f * g + 0.8956f * b, 0.0f, 1.0f);
            r = linearToSrgb(rr); g = linearToSrgb(gg); b = linearToSrgb(bb);
            break;
        }
        case 3: {  // ACEScct out
            auto acct = [](float x) {
                return (x <= 0.0078125f) ? (10.5402f * x + 0.0729055f) : ((std::log2(std::max(x, 1e-5f)) + 9.72f) / 17.52f);
            };
            r = clampf(acct(r), 0.0f, 1.0f);
            g = clampf(acct(g), 0.0f, 1.0f);
            b = clampf(acct(b), 0.0f, 1.0f);
            break;
        }
        case 4:  // Print 2.4 gamma
            r = std::pow(clampf(r, 0.0f, 1.0f), 1.0f / 2.4f);
            g = std::pow(clampf(g, 0.0f, 1.0f), 1.0f / 2.4f);
            b = std::pow(clampf(b, 0.0f, 1.0f), 1.0f / 2.4f);
            break;
        case 5:  // Linear out
            r = clampf(r, 0.0f, 1.0f);
            g = clampf(g, 0.0f, 1.0f);
            b = clampf(b, 0.0f, 1.0f);
            break;
        default:
            r = linearToSrgb(r);
            g = linearToSrgb(g);
            b = linearToSrgb(b);
            break;
    }
}

void applyLumMixRgb(const float wheel[4], float lumMix, float& dr, float& dg, float& db) {
    float avg = (wheel[0] + wheel[1] + wheel[2]) / 3.0f;
    float mixWeight = 1.0f - clampf(lumMix, 0.0f, 1.0f);
    dr = (wheel[0] - avg * mixWeight) + wheel[3];
    dg = (wheel[1] - avg * mixWeight) + wheel[3];
    db = (wheel[2] - avg * mixWeight) + wheel[3];
}

void applyFilmLookStage(const BasicGradeParams& p, float& colR, float& colG, float& colB) {
    if (p.filmBlend <= 1e-5f) return;
    float br = colR, bg = colG, bb = colB;

    // Scene light + lens filter shifts
    if (p.filmSceneLight == 1) { br *= 1.03f; bb *= 0.96f; }
    else if (p.filmSceneLight == 2) { br *= 0.94f; bb *= 1.07f; }

    if (p.filmFilter == 1) { br *= 1.06f; bg *= 1.01f; bb *= 0.91f; }
    else if (p.filmFilter == 2) { br *= 0.93f; bb *= 1.08f; }
    else if (p.filmFilter == 3) {
        float l = rec709Luma(br, bg, bb);
        float mist = smoothstepf(0.55f, 1.0f, l) * 0.06f;
        br += mist; bg += mist * 0.95f; bb += mist * 0.88f;
    } else if (p.filmFilter == 4) {
        bb *= 0.85f; br *= 1.02f;
    }

    // Film stock signature matrix & curve
    float warm = p.filmWarmth * 0.08f;
    switch (p.filmStock) {
        case 0:  // 500T Tungsten rich shadow teal
            br = clampf(br * 0.98f + 0.01f * (1.0f - br), 0.0f, 1.0f);
            bg = clampf(bg * 1.00f + 0.015f * (1.0f - bg), 0.0f, 1.0f);
            bb = clampf(bb * 1.02f + 0.028f * (1.0f - bb), 0.0f, 1.0f);
            break;
        case 1:  // 250D Daylight neutral-warm gold
            br = clampf(br * 1.03f + 0.015f, 0.0f, 1.0f);
            bg = clampf(bg * 1.01f + 0.008f, 0.0f, 1.0f);
            bb = clampf(bb * 0.97f, 0.0f, 1.0f);
            break;
        case 2: {  // 50D Fine crisp saturation
            float l = rec709Luma(br, bg, bb);
            br = clampf(l + (br - l) * 1.14f, 0.0f, 1.0f);
            bg = clampf(l + (bg - l) * 1.12f, 0.0f, 1.0f);
            bb = clampf(l + (bb - l) * 1.10f, 0.0f, 1.0f);
            break;
        }
        case 3:  // Portrait 400 soft pastels & warm skin
            br = clampf(br * 1.02f + 0.018f * (1.0f - br), 0.0f, 1.0f);
            bg = clampf(bg * 1.01f + 0.012f * (1.0f - bg), 0.0f, 1.0f);
            bb = clampf(bb * 0.98f + 0.014f * (1.0f - bb), 0.0f, 1.0f);
            break;
        case 4: {  // Slide Reversal 100
            auto sCurve = [](float x, float str) {
                return clampf(x + str * (x - 0.5f) * x * (1.0f - x) * 4.0f, 0.0f, 1.0f);
            };
            br = sCurve(br, 0.24f); bg = sCurve(bg, 0.24f); bb = sCurve(bb, 0.22f);
            break;
        }
        default: {  // 5 = B&W Double-X
            float mono = clampf(0.28f * br + 0.58f * bg + 0.14f * bb, 0.0f, 1.0f);
            br = bg = bb = mono;
            break;
        }
    }

    // Print Stock (Print 2383 D65 / D55 / 2393)
    if (p.filmPrint != 3) {
        float cStr = 0.14f + p.filmContrast * 0.30f;
        auto printSCurve = [&](float x) {
            float toe = p.filmToe * 0.12f;
            float l = x * (1.0f - p.filmRollOff * 0.08f);
            float sc = l + cStr * (l - 0.5f) * l * (1.0f - l) * 3.8f;
            return clampf(toe + sc * (1.0f - toe), 0.0f, 1.0f);
        };
        br = printSCurve(clampf(br + warm, 0.0f, 1.0f));
        bg = printSCurve(bg);
        bb = printSCurve(clampf(bb - warm * 0.9f, 0.0f, 1.0f));
        if (p.filmPrint == 1) { br *= 1.02f; bb *= 0.96f; }  // D55 warmer white
        else if (p.filmPrint == 2) { bb *= 1.03f; bg *= 0.99f; }  // 2393 cool cyan highlights
    }

    float blend = clampf(p.filmBlend, 0.0f, 1.0f);
    colR = clampf(colR + (br - colR) * blend, 0.0f, 1.0f);
    colG = clampf(colG + (bg - colG) * blend, 0.0f, 1.0f);
    colB = clampf(colB + (bb - colB) * blend, 0.0f, 1.0f);
}

}  // namespace

void initIdentityCurves(BasicGradeParams& params) {
    for (int i = 0; i < 256; ++i) {
        float v = static_cast<float>(i) / 255.0f;
        params.curveR[i] = v;
        params.curveG[i] = v;
        params.curveB[i] = v;
        params.curveMaster[i] = v;
        params.curveHueVsHue[i] = 0.5f;
        params.curveHueVsSat[i] = 0.5f;
        params.curveHueVsLum[i] = 0.5f;
        params.curveLumVsSat[i] = 0.5f;
    }
}

void sampleLut3D(
    const float* lutRgb,
    int lutSize,
    float r, float g, float b,
    float& outR, float& outG, float& outB
) {
    if (lutRgb == nullptr || lutSize < 2) {
        outR = r;
        outG = g;
        outB = b;
        return;
    }

    const float scale = static_cast<float>(lutSize - 1);
    const float fr = clampf(r, 0.0f, 1.0f) * scale;
    const float fg = clampf(g, 0.0f, 1.0f) * scale;
    const float fb = clampf(b, 0.0f, 1.0f) * scale;

    const int r0 = std::min(lutSize - 2, static_cast<int>(fr));
    const int g0 = std::min(lutSize - 2, static_cast<int>(fg));
    const int b0 = std::min(lutSize - 2, static_cast<int>(fb));
    const int r1 = r0 + 1;
    const int g1 = g0 + 1;
    const int b1 = b0 + 1;

    const float dr = fr - static_cast<float>(r0);
    const float dg = fg - static_cast<float>(g0);
    const float db = fb - static_cast<float>(b0);

    auto fetch = [&](int ri, int gi, int bi, int ch) -> float {
        return lutRgb[((bi * lutSize + gi) * lutSize + ri) * 3 + ch];
    };

    for (int ch = 0; ch < 3; ++ch) {
        float c000 = fetch(r0, g0, b0, ch);
        float c100 = fetch(r1, g0, b0, ch);
        float c010 = fetch(r0, g1, b0, ch);
        float c110 = fetch(r1, g1, b0, ch);
        float c001 = fetch(r0, g0, b1, ch);
        float c101 = fetch(r1, g0, b1, ch);
        float c011 = fetch(r0, g1, b1, ch);
        float c111 = fetch(r1, g1, b1, ch);

        float c00 = c000 + (c100 - c000) * dr;
        float c10 = c010 + (c110 - c010) * dr;
        float c01 = c001 + (c101 - c001) * dr;
        float c11 = c011 + (c111 - c011) * dr;

        float c0 = c00 + (c10 - c00) * dg;
        float c1 = c01 + (c11 - c01) * dg;

        float val = c0 + (c1 - c0) * db;
        if (ch == 0) outR = val;
        else if (ch == 1) outG = val;
        else outB = val;
    }
}

void gradePixel(
    float r, float g, float b,
    const BasicGradeParams& p,
    const float* lutRgb,
    int lutSize,
    float& outR, float& outG, float& outB,
    const float* lut2Rgb,
    int lut2Size
) {
    float lr = r, lg = g, lb = b;
    bool cstUsed = (p.inputColorSpace != 0 || p.outputColorSpace != 0 || p.toneMapMode != 0);
    bool linModified = (p.exposure != 0.0f || p.temperature != 0.0f || p.tint != 0.0f || cstUsed);

    float colR, colG, colB;
    if (linModified) {
        inputCstToLinearRec709(p.inputColorSpace, lr, lg, lb);

        if (p.exposure != 0.0f) {
            float evScale = std::exp2(p.exposure);
            lr *= evScale;
            lg *= evScale;
            lb *= evScale;
        }
        if (p.temperature != 0.0f || p.tint != 0.0f) {
            float tWarm = p.temperature * 0.22f;
            float tMagenta = p.tint * 0.16f;
            lr *= std::max(0.2f, 1.0f + tWarm + tMagenta * 0.45f);
            lg *= std::max(0.2f, 1.0f - tMagenta);
            lb *= std::max(0.2f, 1.0f - tWarm + tMagenta * 0.45f);
        }

        applyToneMapLinear(p.toneMapMode, lr, lg, lb);
        outputCstFromLinearRec709(p.outputColorSpace, lr, lg, lb);
        colR = clampf(lr, 0.0f, 1.0f);
        colG = clampf(lg, 0.0f, 1.0f);
        colB = clampf(lb, 0.0f, 1.0f);
    } else {
        colR = clampf(r, 0.0f, 1.0f);
        colG = clampf(g, 0.0f, 1.0f);
        colB = clampf(b, 0.0f, 1.0f);
    }

    // Light: Brightness, Contrast, Highlights/Shadows/Whites/Blacks, Fade
    if (p.brightness != 0.0f) {
        float bShift = p.brightness * 0.25f;
        colR = clampf(colR + bShift, 0.0f, 1.0f);
        colG = clampf(colG + bShift, 0.0f, 1.0f);
        colB = clampf(colB + bShift, 0.0f, 1.0f);
    }
    if (p.contrast != 0.0f) {
        float cFactor = 1.0f + p.contrast * 0.85f;
        colR = clampf((colR - 0.5f) * cFactor + 0.5f, 0.0f, 1.0f);
        colG = clampf((colG - 0.5f) * cFactor + 0.5f, 0.0f, 1.0f);
        colB = clampf((colB - 0.5f) * cFactor + 0.5f, 0.0f, 1.0f);
    }
    if (p.highlights != 0.0f || p.shadows != 0.0f || p.whites != 0.0f || p.blacks != 0.0f) {
        float luma = rec709Luma(colR, colG, colB);
        float shadowMask = 1.0f - smoothstepf(0.0f, 0.55f, luma);
        float highMask = smoothstepf(0.45f, 1.0f, luma);
        float blackMask = 1.0f - smoothstepf(0.0f, 0.25f, luma);
        float whiteMask = smoothstepf(0.75f, 1.0f, luma);
        float delta =
            p.shadows * 0.35f * shadowMask +
            p.highlights * 0.35f * highMask +
            p.blacks * 0.25f * blackMask +
            p.whites * 0.25f * whiteMask;
        colR = clampf(colR + delta, 0.0f, 1.0f);
        colG = clampf(colG + delta, 0.0f, 1.0f);
        colB = clampf(colB + delta, 0.0f, 1.0f);
    }
    if (p.fade > 0.0f) {
        float lift = p.fade * 0.16f;
        colR = lift + colR * (1.0f - lift);
        colG = lift + colG * (1.0f - lift);
        colB = lift + colB * (1.0f - lift);
    }

    // Color Wheels (Lift / Gamma / Gain / Offset + Lum Mix)
    if (p.gain[0] != 0.0f || p.gain[1] != 0.0f || p.gain[2] != 0.0f || p.gain[3] != 0.0f) {
        float dr, dg, db;
        applyLumMixRgb(p.gain, p.lumMix, dr, dg, db);
        colR = clampf(colR * std::max(0.05f, 1.0f + dr * 0.65f), 0.0f, 1.0f);
        colG = clampf(colG * std::max(0.05f, 1.0f + dg * 0.65f), 0.0f, 1.0f);
        colB = clampf(colB * std::max(0.05f, 1.0f + db * 0.65f), 0.0f, 1.0f);
    }
    if (p.lift[0] != 0.0f || p.lift[1] != 0.0f || p.lift[2] != 0.0f || p.lift[3] != 0.0f) {
        float dr, dg, db;
        applyLumMixRgb(p.lift, p.lumMix, dr, dg, db);
        colR = clampf(colR + dr * 0.28f * (1.0f - colR), 0.0f, 1.0f);
        colG = clampf(colG + dg * 0.28f * (1.0f - colG), 0.0f, 1.0f);
        colB = clampf(colB + db * 0.28f * (1.0f - colB), 0.0f, 1.0f);
    }
    if (p.gamma[0] != 0.0f || p.gamma[1] != 0.0f || p.gamma[2] != 0.0f || p.gamma[3] != 0.0f) {
        float dr, dg, db;
        applyLumMixRgb(p.gamma, p.lumMix, dr, dg, db);
        colR = clampf(std::pow(colR, 1.0f / clampf(1.0f + dr * 0.85f, 0.2f, 4.0f)), 0.0f, 1.0f);
        colG = clampf(std::pow(colG, 1.0f / clampf(1.0f + dg * 0.85f, 0.2f, 4.0f)), 0.0f, 1.0f);
        colB = clampf(std::pow(colB, 1.0f / clampf(1.0f + db * 0.85f, 0.2f, 4.0f)), 0.0f, 1.0f);
    }
    if (p.offset[0] != 0.0f || p.offset[1] != 0.0f || p.offset[2] != 0.0f || p.offset[3] != 0.0f) {
        float dr, dg, db;
        applyLumMixRgb(p.offset, p.lumMix, dr, dg, db);
        colR = clampf(colR + dr * 0.25f, 0.0f, 1.0f);
        colG = clampf(colG + dg * 0.25f, 0.0f, 1.0f);
        colB = clampf(colB + db * 0.25f, 0.0f, 1.0f);
    }

    // Tone Wheels (Shadow / Midtone / Highlight with Low/High smoothstep zones)
    if (p.toneShadow[0] != 0.0f || p.toneShadow[1] != 0.0f || p.toneShadow[2] != 0.0f || p.toneShadow[3] != 0.0f ||
        p.toneMidtone[0] != 0.0f || p.toneMidtone[1] != 0.0f || p.toneMidtone[2] != 0.0f || p.toneMidtone[3] != 0.0f ||
        p.toneHighlight[0] != 0.0f || p.toneHighlight[1] != 0.0f || p.toneHighlight[2] != 0.0f || p.toneHighlight[3] != 0.0f) {
        float y = rec709Luma(colR, colG, colB);
        float lowE = clampf(p.toneLowRange, 0.05f, 0.70f);
        float highE = clampf(p.toneHighRange, lowE + 0.05f, 0.95f);
        float wSh = 1.0f - smoothstepf(0.0f, lowE + 0.15f, y);
        float wHi = smoothstepf(highE - 0.15f, 1.0f, y);
        float wMid = clampf(1.0f - wSh - wHi, 0.0f, 1.0f);
        float dR = (p.toneShadow[0] + p.toneShadow[3]) * wSh +
                   (p.toneMidtone[0] + p.toneMidtone[3]) * wMid +
                   (p.toneHighlight[0] + p.toneHighlight[3]) * wHi;
        float dG = (p.toneShadow[1] + p.toneShadow[3]) * wSh +
                   (p.toneMidtone[1] + p.toneMidtone[3]) * wMid +
                   (p.toneHighlight[1] + p.toneHighlight[3]) * wHi;
        float dB = (p.toneShadow[2] + p.toneShadow[3]) * wSh +
                   (p.toneMidtone[2] + p.toneMidtone[3]) * wMid +
                   (p.toneHighlight[2] + p.toneHighlight[3]) * wHi;
        colR = clampf(colR + dR * 0.25f, 0.0f, 1.0f);
        colG = clampf(colG + dG * 0.25f, 0.0f, 1.0f);
        colB = clampf(colB + dB * 0.25f, 0.0f, 1.0f);
    }

    // Color Grade (Shadows / Midtones / Highlights / Global + Blending)
    {
        float y = rec709Luma(colR, colG, colB);
        float overlap = 0.15f + p.cgBlending * 0.35f;
        float wSh = (p.cgShadowOn != 0) ? (1.0f - smoothstepf(0.15f, 0.50f + overlap * 0.5f, y)) : 0.0f;
        float wHi = (p.cgHighlightOn != 0) ? smoothstepf(0.50f - overlap * 0.5f, 0.85f, y) : 0.0f;
        float wMid = (p.cgMidtoneOn != 0) ? smoothstepf(0.0f, overlap, y) * (1.0f - smoothstepf(1.0f - overlap, 1.0f, y)) : 0.0f;
        float wGl = (p.cgGlobalOn != 0) ? 1.0f : 0.0f;
        float dR = p.cgShadow[0] * wSh + p.cgMidtone[0] * wMid + p.cgHighlight[0] * wHi + p.cgGlobal[0] * wGl;
        float dG = p.cgShadow[1] * wSh + p.cgMidtone[1] * wMid + p.cgHighlight[1] * wHi + p.cgGlobal[1] * wGl;
        float dB = p.cgShadow[2] * wSh + p.cgMidtone[2] * wMid + p.cgHighlight[2] * wHi + p.cgGlobal[2] * wGl;
        if (dR != 0.0f || dG != 0.0f || dB != 0.0f) {
            colR = clampf(colR + dR * 0.24f, 0.0f, 1.0f);
            colG = clampf(colG + dG * 0.24f, 0.0f, 1.0f);
            colB = clampf(colB + dB * 0.24f, 0.0f, 1.0f);
        }
    }

    // Color Ranges (Shadow/Mid/High contrast & saturation)
    if (p.rangeShadowContrast != 0.0f || p.rangeMidContrast != 0.0f || p.rangeHighContrast != 0.0f ||
        p.rangeShadowSat != 0.0f || p.rangeHighSat != 0.0f) {
        float y = rec709Luma(colR, colG, colB);
        float piv = clampf(0.5f + p.rangePivot * 0.25f, 0.2f, 0.8f);
        float wSh = 1.0f - smoothstepf(0.0f, piv, y);
        float wHi = smoothstepf(piv, 1.0f, y);
        float wMid = clampf(1.0f - wSh - wHi, 0.0f, 1.0f);
        float cMul = 1.0f + wSh * p.rangeShadowContrast * 0.6f + wMid * p.rangeMidContrast * 0.6f + wHi * p.rangeHighContrast * 0.6f;
        colR = clampf((colR - y) * 1.0f + piv + (y - piv) * cMul, 0.0f, 1.0f);
        colG = clampf((colG - y) * 1.0f + piv + (y - piv) * cMul, 0.0f, 1.0f);
        colB = clampf((colB - y) * 1.0f + piv + (y - piv) * cMul, 0.0f, 1.0f);
        float ny = rec709Luma(colR, colG, colB);
        float sMul = std::max(0.0f, 1.0f + wSh * p.rangeShadowSat + wHi * p.rangeHighSat);
        colR = clampf(ny + (colR - ny) * sMul, 0.0f, 1.0f);
        colG = clampf(ny + (colG - ny) * sMul, 0.0f, 1.0f);
        colB = clampf(ny + (colB - ny) * sMul, 0.0f, 1.0f);
    }

    // Channel Mixer
    {
        bool activeMix = p.channelMono != 0;
        if (!activeMix) {
            const float idMix[12] = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0};
            for (int i = 0; i < 12; ++i) {
                if (std::fabs(p.channelMix[i] - idMix[i]) > 1e-4f) {
                    activeMix = true;
                    break;
                }
            }
        }
        if (activeMix) {
            if (p.channelMono != 0) {
                float wR = p.channelMix[0], wG = p.channelMix[1], wB = p.channelMix[2];
                float sum = wR + wG + wB;
                if (p.channelPreserveLum != 0 && std::fabs(sum) > 1e-4f) {
                    wR /= sum; wG /= sum; wB /= sum;
                }
                float m = clampf(colR * wR + colG * wG + colB * wB + p.channelMix[3], 0.0f, 1.0f);
                colR = colG = colB = m;
            } else {
                float nr = p.channelMix[0] * colR + p.channelMix[1] * colG + p.channelMix[2] * colB + p.channelMix[3];
                float ng = p.channelMix[4] * colR + p.channelMix[5] * colG + p.channelMix[6] * colB + p.channelMix[7];
                float nb = p.channelMix[8] * colR + p.channelMix[9] * colG + p.channelMix[10] * colB + p.channelMix[11];
                if (p.channelPreserveLum != 0) {
                    float oldY = rec709Luma(colR, colG, colB);
                    float newY = rec709Luma(nr, ng, nb);
                    float deltaY = oldY - newY;
                    nr += deltaY; ng += deltaY; nb += deltaY;
                }
                colR = clampf(nr, 0.0f, 1.0f);
                colG = clampf(ng, 0.0f, 1.0f);
                colB = clampf(nb, 0.0f, 1.0f);
            }
        }
    }

    // Color Separation (opponent CMY dye density axes)
    if (p.sepCyanRed != 0.0f || p.sepMagentaGreen != 0.0f || p.sepYellowBlue != 0.0f) {
        float cr = p.sepCyanRed * 0.25f;
        float mg = p.sepMagentaGreen * 0.25f;
        float yb = p.sepYellowBlue * 0.25f;
        float nr = colR + cr * (colR - 0.5f * (colG + colB));
        float ng = colG + mg * (colG - 0.5f * (colR + colB));
        float nb = colB + yb * (colB - 0.5f * (colR + colG));
        colR = clampf(nr, 0.0f, 1.0f);
        colG = clampf(ng, 0.0f, 1.0f);
        colB = clampf(nb, 0.0f, 1.0f);
    }

    // Saturation & Vibrance
    if (p.saturation != 0.0f || p.vibrance != 0.0f) {
        float luma = rec709Luma(colR, colG, colB);
        float maxC = std::max(colR, std::max(colG, colB));
        float minC = std::min(colR, std::min(colG, colB));
        float vibWeight = 1.0f - clampf(maxC - minC, 0.0f, 1.0f);
        float satFactor = std::max(0.0f, 1.0f + p.saturation + p.vibrance * vibWeight * 0.85f);
        colR = clampf(luma + (colR - luma) * satFactor, 0.0f, 1.0f);
        colG = clampf(luma + (colG - luma) * satFactor, 0.0f, 1.0f);
        colB = clampf(luma + (colB - luma) * satFactor, 0.0f, 1.0f);
    }

    // 8-band HSL + Color Luminance + Hue Curves + Tetra + Foliage
    {
        bool hasHsl = false;
        for (int i = 0; i < 8; ++i) {
            if (p.hslHue[i] != 0.0f || p.hslSat[i] != 0.0f || p.hslLum[i] != 0.0f || p.colorLum[i] != 0.0f) {
                hasHsl = true;
                break;
            }
        }
        bool hasTetra = false;
        for (int i = 0; i < 6; ++i) {
            if (p.tetraHue[i] != 0.0f || p.tetraSat[i] != 0.0f) {
                hasTetra = true;
                break;
            }
        }
        bool hasFoliage = (p.foliageShift != 0.0f || p.foliageRichness != 0.0f || p.foliageWarmth != 0.0f || p.foliageLum != 0.0f);
        bool hasSecCurve = false;
        for (int i = 0; i < 256; i += 4) {
            if (std::fabs(p.curveHueVsHue[i] - 0.5f) > 0.005f ||
                std::fabs(p.curveHueVsSat[i] - 0.5f) > 0.005f ||
                std::fabs(p.curveHueVsLum[i] - 0.5f) > 0.005f ||
                std::fabs(p.curveLumVsSat[i] - 0.5f) > 0.005f) {
                hasSecCurve = true;
                break;
            }
        }

        if (hasHsl || hasTetra || hasFoliage || hasSecCurve) {
            float h, s, l;
            rgbToHsl(colR, colG, colB, h, s, l);
            if (s > 1e-4f) {
                static constexpr float kCenters[8] = {
                    0.0f / 360.0f, 30.0f / 360.0f, 60.0f / 360.0f, 120.0f / 360.0f,
                    180.0f / 360.0f, 240.0f / 360.0f, 275.0f / 360.0f, 320.0f / 360.0f
                };
                static constexpr float kWidths[8] = {
                    35.0f / 360.0f, 30.0f / 360.0f, 40.0f / 360.0f, 55.0f / 360.0f,
                    55.0f / 360.0f, 45.0f / 360.0f, 40.0f / 360.0f, 40.0f / 360.0f
                };
                float dH = 0.0f, dS = 0.0f, dL = 0.0f;
                for (int i = 0; i < 8; ++i) {
                    float dist = wrapHueDiff(h, kCenters[i]);
                    float w = 1.0f - smoothstepf(0.0f, kWidths[i], dist);
                    dH += w * p.hslHue[i];
                    dS += w * p.hslSat[i];
                    dL += w * (p.hslLum[i] - p.colorLum[i] * 0.45f);
                }

                // Tetra 6 vertices (R, Y, G, C, B, M every 60 deg)
                if (hasTetra) {
                    for (int i = 0; i < 6; ++i) {
                        float center = static_cast<float>(i) / 6.0f;
                        float dist = wrapHueDiff(h, center);
                        float w = 1.0f - smoothstepf(0.0f, 60.0f / 360.0f, dist);
                        dH += w * p.tetraHue[i] * 0.6f;
                        dS += w * p.tetraSat[i] * 0.6f;
                    }
                }

                // Foliage (centered on green 95 deg..155 deg)
                if (hasFoliage) {
                    float distF = wrapHueDiff(h, 118.0f / 360.0f);
                    float wF = 1.0f - smoothstepf(0.0f, 58.0f / 360.0f, distF);
                    dH += wF * (p.foliageShift * 0.8f - p.foliageWarmth * 0.55f);
                    dS += wF * p.foliageRichness;
                    dL += wF * p.foliageLum * 0.65f;
                }

                if (hasSecCurve) {
                    dH += (sampleCurve(p.curveHueVsHue, h) - 0.5f) * 1.2f;
                    dS += (sampleCurve(p.curveHueVsSat, h) - 0.5f) * 1.6f;
                    dL += (sampleCurve(p.curveHueVsLum, h) - 0.5f) * 0.8f;
                }

                float satMask = smoothstepf(0.02f, 0.14f, s);
                h = std::fmod(h + dH * (30.0f / 360.0f) * satMask + 2.0f, 1.0f);
                s = clampf(s * std::max(0.0f, 1.0f + dS * satMask), 0.0f, 1.0f);
                l = clampf(l + dL * 0.28f * satMask, 0.0f, 1.0f);
            }
            if (hasSecCurve) {
                float lumSatDelta = (sampleCurve(p.curveLumVsSat, l) - 0.5f) * 1.6f;
                s = clampf(s * std::max(0.0f, 1.0f + lumSatDelta), 0.0f, 1.0f);
            }
            hslToRgb(h, s, l, colR, colG, colB);
        }
    }

    // Film Emulation non-spatial suite
    applyFilmLookStage(p, colR, colG, colB);

    if (p.super8Amount > 1e-4f) {
        float sr = colR, sg = colG, sb = colB;
        switch (p.super8Emulsion) {
            case 0: sr *= 1.05f; sg *= 1.01f; sb *= 0.92f; break;
            case 1: sb *= 1.06f; sr *= 0.98f; break;
            case 2: sr += 0.02f; sb -= 0.02f; break;
            case 3: sb += 0.03f; sg += 0.01f; break;
            default: {
                float y = rec709Luma(sr, sg, sb);
                sr = y + (sr - y) * 0.82f; sg = y + (sg - y) * 0.82f; sb = y + (sb - y) * 0.88f;
                break;
            }
        }
        float amt = clampf(p.super8Amount, 0.0f, 1.0f);
        colR = clampf(colR + (sr - colR) * amt, 0.0f, 1.0f);
        colG = clampf(colG + (sg - colG) * amt, 0.0f, 1.0f);
        colB = clampf(colB + (sb - colB) * amt, 0.0f, 1.0f);
    }

    if (p.filmDensity != 0.0f || p.filmDensityDeep != 0.0f || p.filmDensityToe != 0.0f) {
        float y = rec709Luma(colR, colG, colB);
        float maxC = std::max(colR, std::max(colG, colB));
        float minC = std::min(colR, std::min(colG, colB));
        float chroma = maxC - minC;
        float darkWeight = chroma * (p.filmDensity * 0.35f + p.filmDensityDeep * 0.25f);
        colR = clampf(colR * (1.0f - darkWeight) + p.filmDensityToe * 0.12f * (1.0f - y), 0.0f, 1.0f);
        colG = clampf(colG * (1.0f - darkWeight) + p.filmDensityToe * 0.12f * (1.0f - y), 0.0f, 1.0f);
        colB = clampf(colB * (1.0f - darkWeight) + p.filmDensityToe * 0.12f * (1.0f - y), 0.0f, 1.0f);
    }

    if (p.filmSatIntensity != 0.0f) {
        float luma = rec709Luma(colR, colG, colB);
        float zone = smoothstepf(clampf(p.filmSatMidpoint - p.filmSatSoftness * 0.5f, 0.0f, 0.9f),
                                 clampf(p.filmSatMidpoint + p.filmSatSoftness * 0.5f + 0.1f, 0.1f, 1.0f),
                                 luma);
        float factor = std::max(0.0f, 1.0f + p.filmSatIntensity * p.filmSatBlend * (0.5f + 0.5f * zone));
        colR = clampf(luma + (colR - luma) * factor, 0.0f, 1.0f);
        colG = clampf(luma + (colG - luma) * factor, 0.0f, 1.0f);
        colB = clampf(luma + (colB - luma) * factor, 0.0f, 1.0f);
    }

    if (p.dirStrength > 1e-4f) {
        float k = p.dirStrength * (0.28f + p.dirColorContrast * 0.22f);
        float nr = clampf(colR * (1.0f + k) - (colG + colB) * (0.45f * k) + p.dirWarmCool * 0.05f * p.dirStrength, 0.0f, 1.0f);
        float ng = clampf(colG * (1.0f + k) - (colR + colB) * (0.40f * k), 0.0f, 1.0f);
        float nb = clampf(colB * (1.0f + k) - (colR + colG) * (0.42f * k) - p.dirWarmCool * 0.05f * p.dirStrength, 0.0f, 1.0f);
        colR = nr; colG = ng; colB = nb;
    }

    if (p.splitShadowSat > 1e-4f || p.splitHighSat > 1e-4f) {
        float y = rec709Luma(colR, colG, colB);
        float bal = clampf(0.5f + p.splitBalance * 0.35f, 0.1f, 0.9f);
        float wSh = 1.0f - smoothstepf(0.0f, bal, y);
        float wHi = smoothstepf(bal, 1.0f, y);
        float sr, sg, sb, hr, hg, hb;
        hslToRgb(p.splitShadowHue / 360.0f, 0.9f, 0.5f, sr, sg, sb);
        hslToRgb(p.splitHighHue / 360.0f, 0.9f, 0.5f, hr, hg, hb);
        colR = clampf(colR + (sr - 0.5f) * p.splitShadowSat * wSh * 0.38f + (hr - 0.5f) * p.splitHighSat * wHi * 0.38f, 0.0f, 1.0f);
        colG = clampf(colG + (sg - 0.5f) * p.splitShadowSat * wSh * 0.38f + (hg - 0.5f) * p.splitHighSat * wHi * 0.38f, 0.0f, 1.0f);
        colB = clampf(colB + (sb - 0.5f) * p.splitShadowSat * wSh * 0.38f + (hb - 0.5f) * p.splitHighSat * wHi * 0.38f, 0.0f, 1.0f);
    }

    if (p.bleachAmount > 1e-4f) {
        float luma = rec709Luma(colR, colG, colB);
        float protect = 1.0f - smoothstepf(0.65f, 1.0f, luma) * p.bleachHighlightProtect * 0.65f;
        float desR = colR + (luma - colR) * p.bleachDesat;
        float desG = colG + (luma - colG) * p.bleachDesat;
        float desB = colB + (luma - colB) * p.bleachDesat;
        float cf = 1.0f + p.bleachContrast * 0.85f * protect;
        float bR = clampf((desR - 0.5f) * cf + 0.5f, 0.0f, 1.0f);
        float bG = clampf((desG - 0.5f) * cf + 0.5f, 0.0f, 1.0f);
        float bB = clampf((desB - 0.5f) * cf + 0.5f, 0.0f, 1.0f);
        float amt = clampf(p.bleachAmount, 0.0f, 1.0f);
        colR += (bR - colR) * amt;
        colG += (bG - colG) * amt;
        colB += (bB - colB) * amt;
    }

    if (p.saturateAmount != 0.0f) {
        float luma = rec709Luma(colR, colG, colB);
        float h, s, l;
        rgbToHsl(colR, colG, colB, h, s, l);
        float skinMask = (1.0f - smoothstepf(0.0f, 38.0f / 360.0f, wrapHueDiff(h, 22.0f / 360.0f))) * p.saturateSkinProtect;
        float shadowBoost = (1.0f - smoothstepf(0.0f, 0.45f, luma)) * p.saturateShadowSat;
        float factor = std::max(0.0f, 1.0f + p.saturateAmount * (1.0f - skinMask * 0.65f) + shadowBoost);
        colR = clampf(luma + (colR - luma) * factor, 0.0f, 1.0f);
        colG = clampf(luma + (colG - luma) * factor, 0.0f, 1.0f);
        colB = clampf(luma + (colB - luma) * factor, 0.0f, 1.0f);
    }

    if (p.threeStripStrength > 1e-4f) {
        float tR = clampf(colR * 1.18f - colG * 0.14f - colB * 0.04f + p.threeStripRedCyan * 0.14f + p.threeStripWarmth * 0.05f, 0.0f, 1.0f);
        float tG = clampf(-colR * 0.08f + colG * 1.16f - colB * 0.08f + p.threeStripGreenMagenta * 0.14f, 0.0f, 1.0f);
        float tB = clampf(-colR * 0.06f - colG * 0.12f + colB * 1.18f - p.threeStripWarmth * 0.04f, 0.0f, 1.0f);
        float a = clampf(p.threeStripStrength, 0.0f, 1.0f);
        colR += (tR - colR) * a;
        colG += (tG - colG) * a;
        colB += (tB - colB) * a;
    }

    if (p.printDensity != 0.0f || p.printBlackPoint != 0.0f || p.printRollOff != 0.0f || p.printContrast != 0.0f) {
        float dMul = std::max(0.35f, 1.0f - p.printDensity * 0.25f);
        float cMul = std::max(0.4f, 1.0f + p.printContrast * 0.55f);
        auto pr = [&](float x) {
            float lifted = p.printBlackPoint * 0.10f + clampf(x * dMul, 0.0f, 1.0f) * (1.0f - p.printBlackPoint * 0.10f);
            float con = clampf((lifted - 0.5f) * cMul + 0.5f, 0.0f, 1.0f);
            float roll = con - p.printRollOff * 0.12f * smoothstepf(0.65f, 1.0f, con);
            return clampf(roll, 0.0f, 1.0f);
        };
        colR = pr(colR); colG = pr(colG); colB = pr(colB);
    }

    // Per-channel RGB curves then Master curve
    colR = sampleCurve(p.curveR, colR);
    colG = sampleCurve(p.curveG, colG);
    colB = sampleCurve(p.curveB, colB);

    colR = sampleCurve(p.curveMaster, colR);
    colG = sampleCurve(p.curveMaster, colG);
    colB = sampleCurve(p.curveMaster, colB);

    // Primary 3D LUT + intensity blend
    if (lutRgb != nullptr && lutSize >= 2 && p.lutIntensity > 0.0f) {
        float lr1, lg1, lb1;
        sampleLut3D(lutRgb, lutSize, colR, colG, colB, lr1, lg1, lb1);
        float amt = clampf(p.lutIntensity, 0.0f, 1.0f);
        colR = clampf(colR + (lr1 - colR) * amt, 0.0f, 1.0f);
        colG = clampf(colG + (lg1 - colG) * amt, 0.0f, 1.0f);
        colB = clampf(colB + (lb1 - colB) * amt, 0.0f, 1.0f);
    }

    // Secondary Stacked 3D LUT + intensity blend
    if (lut2Rgb != nullptr && lut2Size >= 2 && p.lut2Intensity > 0.0f) {
        float lr2, lg2, lb2;
        sampleLut3D(lut2Rgb, lut2Size, colR, colG, colB, lr2, lg2, lb2);
        float amt2 = clampf(p.lut2Intensity, 0.0f, 1.0f);
        colR = clampf(colR + (lr2 - colR) * amt2, 0.0f, 1.0f);
        colG = clampf(colG + (lg2 - colG) * amt2, 0.0f, 1.0f);
        colB = clampf(colB + (lb2 - colB) * amt2, 0.0f, 1.0f);
    }

    outR = colR;
    outG = colG;
    outB = colB;
}

void gradeRgba8(
    const uint8_t* srcRgba,
    uint8_t* dstRgba,
    int pixelCount,
    const BasicGradeParams& params,
    const float* lutRgb,
    int lutSize,
    const float* lut2Rgb,
    int lut2Size
) {
    if (srcRgba == nullptr || dstRgba == nullptr || pixelCount <= 0) return;

    for (int i = 0; i < pixelCount; ++i) {
        const int idx = i * 4;
        float r = static_cast<float>(srcRgba[idx + 0]) / 255.0f;
        float g = static_cast<float>(srcRgba[idx + 1]) / 255.0f;
        float b = static_cast<float>(srcRgba[idx + 2]) / 255.0f;
        float or_, og, ob;
        gradePixel(r, g, b, params, lutRgb, lutSize, or_, og, ob, lut2Rgb, lut2Size);
        dstRgba[idx + 0] = static_cast<uint8_t>(clampf(std::round(or_ * 255.0f), 0.0f, 255.0f));
        dstRgba[idx + 1] = static_cast<uint8_t>(clampf(std::round(og * 255.0f), 0.0f, 255.0f));
        dstRgba[idx + 2] = static_cast<uint8_t>(clampf(std::round(ob * 255.0f), 0.0f, 255.0f));
        dstRgba[idx + 3] = srcRgba[idx + 3];
    }
}

void bakeGradeToLut3D(
    const BasicGradeParams& params,
    const float* baseLutRgb,
    int baseLutSize,
    int outLutSize,
    float* outLutRgb,
    const float* lut2Rgb,
    int lut2Size
) {
    if (outLutRgb == nullptr || outLutSize < 2) return;
    const float denom = static_cast<float>(outLutSize - 1);
    for (int b = 0; b < outLutSize; ++b) {
        float fb = static_cast<float>(b) / denom;
        for (int g = 0; g < outLutSize; ++g) {
            float fg = static_cast<float>(g) / denom;
            for (int r = 0; r < outLutSize; ++r) {
                float fr = static_cast<float>(r) / denom;
                float or_, og, ob;
                gradePixel(fr, fg, fb, params, baseLutRgb, baseLutSize, or_, og, ob, lut2Rgb, lut2Size);
                const int idx = ((b * outLutSize + g) * outLutSize + r) * 3;
                outLutRgb[idx + 0] = or_;
                outLutRgb[idx + 1] = og;
                outLutRgb[idx + 2] = ob;
            }
        }
    }
}

}  // namespace seelut
