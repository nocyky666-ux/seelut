#version 300 es
precision highp float;
precision highp sampler3D;

in vec2 vTexCoord;
out vec4 fragColor;

uniform sampler2D uSourceTex;
uniform sampler2D uCurveTex;    // 256x2 RGBA8: y=0.25 RGBM, y=0.75 HueVsHue/Sat/Lum + LumVsSat
uniform sampler3D uLutTex;
uniform sampler3D uLut2Tex;
uniform sampler2D uDrawMaskTex; // 128x128 RGBA8 red channel = draw brush mask weight

uniform vec2 uTexelSize;
uniform float uTimeSec;

uniform float uExposure;
uniform float uBrightness;
uniform float uContrast;
uniform float uHighlights;
uniform float uShadows;
uniform float uWhites;
uniform float uBlacks;
uniform float uTemperature;
uniform float uTint;
uniform float uSaturation;
uniform float uVibrance;
uniform float uFade;

uniform vec4 uWheelLift;
uniform vec4 uWheelGamma;
uniform vec4 uWheelGain;
uniform vec4 uWheelOffset;
uniform float uLumMix;
uniform int uHasWheels;

uniform int uHasLut;
uniform int uLutSize;
uniform float uLutIntensity;
uniform int uHasLut2;
uniform int uLut2Size;
uniform float uLut2Intensity;

uniform float uSplitPos;    // <0 = off
uniform int uSplitAxis;     // 0 = vertical (left=before), 1 = horizontal (top=before)

uniform vec3 uHslShifts[8];
uniform int uHasHsl;

uniform float uExtra[130];
uniform float uEffects[28]; // grain(3), halation(4), diffusion(2), bloom(4), weave(2), frame(2), crt(3), ca(1), dist(1), vig(3), details(3)
uniform float uCrop[8];     // left, top, right, bottom, straightenRad, rotate90, flipH, flipV

// Multi-layer Masks (max 4 active layers)
uniform int uMaskCount;
uniform int uMaskOverlay;
uniform vec4 uMaskMeta[4];      // x=type(0..5), y=feather, z=invert, w=opacity
uniform vec4 uMaskGeo[4];       // x=cx, y=cy, z=rx, w=ry
uniform vec4 uMaskAngle[4];     // x=angleRad, y=aspect, z=unused, w=unused
uniform vec4 uMaskQual[4];      // x=hueCenter, y=hueWidth, z=satMin, w=satMax
uniform vec4 uMaskQual2[4];     // x=lumMin, y=lumMax, z=softness, w=unused
uniform vec4 uMaskLocalA[4];    // exposure, contrast, highlights, shadows
uniform vec4 uMaskLocalB[4];    // temperature, tint, saturation, hasLocalFlag
uniform vec4 uMaskLocalC[4];    // wheelR, wheelG, wheelB, unused

float rec709Luma(vec3 c) {
    return dot(c, vec3(0.2126, 0.7152, 0.0722));
}

float srgbToLinearCh(float c) {
    return (c <= 0.04045) ? (c / 12.92) : pow((c + 0.055) / 1.055, 2.4);
}

vec3 srgbToLinear(vec3 c) {
    return vec3(srgbToLinearCh(c.r), srgbToLinearCh(c.g), srgbToLinearCh(c.b));
}

float linearToSrgbCh(float c) {
    float clamped = clamp(c, 0.0, 1.0);
    return (clamped <= 0.0031308) ? (clamped * 12.92) : (1.055 * pow(clamped, 1.0 / 2.4) - 0.055);
}

vec3 linearToSrgb(vec3 c) {
    return vec3(linearToSrgbCh(c.r), linearToSrgbCh(c.g), linearToSrgbCh(c.b));
}

float logToLinCineon(float v, float toe, float slope) {
    float x = clamp(v, 0.0, 1.0);
    float cut = exp((x - 0.386) / 0.145) - 0.01;
    return max(0.0, cut * 0.18 + toe * x / slope);
}

vec3 inputCst(int space, vec3 c) {
    if (space == 1 || space == 2) {
        float toe = (space == 2) ? 0.08 : 0.10;
        vec3 lin = vec3(logToLinCineon(c.r, toe, 5.2), logToLinCineon(c.g, toe, 5.2), logToLinCineon(c.b, toe, 5.2));
        if (space == 2) {
            return clamp(vec3(
                1.18 * lin.r - 0.12 * lin.g - 0.06 * lin.b,
                -0.04 * lin.r + 1.10 * lin.g - 0.06 * lin.b,
                -0.02 * lin.r - 0.10 * lin.g + 1.12 * lin.b
            ), 0.0, 16.0);
        }
        return lin;
    } else if (space == 3) {
        return pow(clamp(c, 0.0, 1.0), vec3(2.15)) * 1.18;
    } else if (space == 4) {
        vec3 r;
        for (int i = 0; i < 3; i++) {
            float e = c[i];
            r[i] = (e <= 0.5) ? (e * e / 3.0) : ((exp((e - 0.55991073) / 0.17883277) + 0.28466892) / 12.0);
        }
        return max(r, 0.0);
    } else if (space == 5) {
        vec3 r;
        for (int i = 0; i < 3; i++) {
            float p = pow(clamp(c[i], 0.0, 1.0), 1.0 / 78.84375);
            float num = max(p - 0.8359375, 0.0);
            float den = max(18.8515625 - 18.6875 * p, 1e-5);
            r[i] = pow(num / den, 1.0 / 0.15930176) * 12.0;
        }
        return r;
    } else if (space == 6) {
        vec3 r;
        for (int i = 0; i < 3; i++) {
            float v = c[i];
            r[i] = (v <= 0.155251) ? ((v - 0.0729055) / 10.5402) : pow(2.0, v * 17.52 - 9.72);
        }
        return max(r, 0.0);
    } else if (space == 7) {
        return c;
    }
    return srgbToLinear(c);
}

vec3 toneMapLinear(int mode, vec3 c) {
    if (mode == 0) {
        vec3 over = max(c - 0.85, 0.0);
        vec3 rolled = 0.85 + (0.15 * over) / (0.15 + over);
        return clamp(mix(max(c, 0.0), rolled, step(0.85, c)), 0.0, 1.0);
    } else if (mode == 1) {
        return c / (vec3(1.0) + max(c, 0.0));
    } else if (mode == 2) {
        vec3 x = max(c, 0.0);
        return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0);
    }
    float l = rec709Luma(c);
    if (l > 0.72) {
        float newL = 0.72 + (0.28 * (l - 0.72)) / (0.28 + (l - 0.72) * 0.9);
        return clamp(c * (newL / max(l, 1e-5)), 0.0, 1.0);
    }
    return clamp(c, 0.0, 1.0);
}

vec3 outputCst(int space, vec3 c) {
    if (space == 1) {
        vec3 p = clamp(vec3(
            0.8225 * c.r + 0.1774 * c.g + 0.0001 * c.b,
            0.0332 * c.r + 0.9669 * c.g - 0.0001 * c.b,
            0.0171 * c.r + 0.0724 * c.g + 0.9105 * c.b
        ), 0.0, 1.0);
        return linearToSrgb(p);
    } else if (space == 2) {
        vec3 r2 = clamp(vec3(
            0.6274 * c.r + 0.3293 * c.g + 0.0433 * c.b,
            0.0691 * c.r + 0.9195 * c.g + 0.0114 * c.b,
            0.0164 * c.r + 0.0880 * c.g + 0.8956 * c.b
        ), 0.0, 1.0);
        return linearToSrgb(r2);
    } else if (space == 3) {
        vec3 r;
        for (int i = 0; i < 3; i++) {
            float x = max(c[i], 0.0);
            r[i] = (x <= 0.0078125) ? (10.5402 * x + 0.0729055) : ((log(max(x, 1e-5)) / log(2.0) + 9.72) / 17.52);
        }
        return clamp(r, 0.0, 1.0);
    } else if (space == 4) {
        return pow(clamp(c, 0.0, 1.0), vec3(1.0 / 2.4));
    } else if (space == 5) {
        return clamp(c, 0.0, 1.0);
    }
    return linearToSrgb(c);
}

vec3 rgbToHsl(vec3 c) {
    float maxC = max(max(c.r, c.g), c.b);
    float minC = min(min(c.r, c.g), c.b);
    float l = 0.5 * (maxC + minC);
    float d = maxC - minC;
    if (d <= 1e-6) return vec3(0.0, 0.0, l);
    float s = (l > 0.5) ? (d / (2.0 - maxC - minC)) : (d / (maxC + minC));
    float h = 0.0;
    if (maxC == c.r) h = (c.g - c.b) / d + (c.g < c.b ? 6.0 : 0.0);
    else if (maxC == c.g) h = (c.b - c.r) / d + 2.0;
    else h = (c.r - c.g) / d + 4.0;
    return vec3(h / 6.0, s, l);
}

float hue2rgb(float p, float q, float t) {
    float tt = fract(t);
    if (tt < 1.0 / 6.0) return p + (q - p) * 6.0 * tt;
    if (tt < 0.5) return q;
    if (tt < 2.0 / 3.0) return p + (q - p) * (2.0 / 3.0 - tt) * 6.0;
    return p;
}

vec3 hslToRgb(vec3 hsl) {
    if (hsl.y <= 1e-6) return vec3(hsl.z);
    float q = (hsl.z < 0.5) ? (hsl.z * (1.0 + hsl.y)) : (hsl.z + hsl.y - hsl.z * hsl.y);
    float p = 2.0 * hsl.z - q;
    return vec3(hue2rgb(p, q, hsl.x + 1.0 / 3.0), hue2rgb(p, q, hsl.x), hue2rgb(p, q, hsl.x - 1.0 / 3.0));
}

float wrapHueDist(float a, float b) {
    float d = abs(a - b);
    return min(d, 1.0 - d);
}

vec3 lumMixDelta(vec4 w) {
    float avg = (w.r + w.g + w.b) / 3.0;
    float mixW = 1.0 - clamp(uLumMix, 0.0, 1.0);
    return (w.rgb - vec3(avg * mixW)) + vec3(w.a);
}

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

vec2 transformSampleUv(vec2 uv, out bool outOfBounds) {
    outOfBounds = false;
    vec2 p = uv;

    // Gate Weave offset
    float weave = uEffects[13];
    if (weave > 1e-4) {
        float t = uTimeSec * (3.0 + uEffects[14] * 14.0);
        p.x += sin(t * 1.7) * weave * 0.008;
        p.y += cos(t * 2.3) * weave * 0.008;
    }

    // Crop rect mapping [left, top, right, bottom]
    p = vec2(mix(uCrop[0], uCrop[2], p.x), mix(uCrop[1], uCrop[3], p.y));

    // Flip H/V
    if (uCrop[6] > 0.5) p.x = 1.0 - p.x;
    if (uCrop[7] > 0.5) p.y = 1.0 - p.y;

    // Rotate 90deg steps (0..3)
    int r90 = int(uCrop[5] + 0.5) % 4;
    if (r90 == 1) p = vec2(p.y, 1.0 - p.x);
    else if (r90 == 2) p = vec2(1.0 - p.x, 1.0 - p.y);
    else if (r90 == 3) p = vec2(1.0 - p.y, p.x);

    // Straighten angle around center
    float ang = uCrop[4];
    if (abs(ang) > 1e-4) {
        vec2 c = p - 0.5;
        float ca = cos(ang), sa = sin(ang);
        float scale = abs(ca) + abs(sa);
        p = vec2(c.x * ca + c.y * sa, -c.x * sa + c.y * ca) / scale + 0.5;
    }

    // Lens distortion + CRT curvature
    float kDist = uEffects[21] * 0.35 + uEffects[17] * uEffects[19] * 0.16;
    if (abs(kDist) > 1e-4) {
        vec2 d = (p - 0.5) * 2.0;
        float r2 = dot(d, d);
        p = d * (1.0 + kDist * r2) * 0.5 + 0.5;
    }

    if (p.x < 0.0 || p.x > 1.0 || p.y < 0.0 || p.y > 1.0) {
        outOfBounds = true;
    }
    return clamp(p, 0.0, 1.0);
}

float evalMaskLayerWeight(int idx, vec2 uv, vec3 origRgb) {
    int mType = int(uMaskMeta[idx].x + 0.5);
    if (mType == 0) return 0.0;
    float f = max(uMaskMeta[idx].y, 0.005);
    bool inv = uMaskMeta[idx].z > 0.5;
    float opacity = uMaskMeta[idx].w;
    float raw = 0.0;

    if (mType == 4) {
        raw = texture(uDrawMaskTex, uv).r;
    } else if (mType == 5) {
        vec3 hsl = rgbToHsl(origRgb);
        float qhC = uMaskQual[idx].x;
        float qhW = uMaskQual[idx].y * 0.5;
        float qsMin = uMaskQual[idx].z;
        float qsMax = uMaskQual[idx].w;
        float qlMin = uMaskQual2[idx].x;
        float qlMax = uMaskQual2[idx].y;
        float qSoft = max(0.02, uMaskQual2[idx].z * 0.25);
        float hd = wrapHueDist(hsl.x, qhC);
        float hw = 1.0 - smoothstep(qhW, qhW + qSoft, hd);
        float sw = smoothstep(qsMin - qSoft, qsMin, hsl.y) * (1.0 - smoothstep(qsMax, qsMax + qSoft, hsl.y));
        float lw = smoothstep(qlMin - qSoft, qlMin, hsl.z) * (1.0 - smoothstep(qlMax, qlMax + qSoft, hsl.z));
        raw = clamp(hw * sw * lw, 0.0, 1.0);
    } else {
        float aspect = uMaskAngle[idx].y;
        vec2 d = uv - uMaskGeo[idx].xy;
        d.x *= aspect;
        float ang = uMaskAngle[idx].x;
        float ca = cos(ang), sa = sin(ang);
        vec2 rot = vec2(d.x * ca + d.y * sa, -d.x * sa + d.y * ca);
        if (mType == 1) {
            vec2 rad = max(uMaskGeo[idx].zw * vec2(aspect, 1.0), vec2(0.01));
            float dist = length(rot / rad);
            raw = 1.0 - smoothstep(max(0.0, 1.0 - f), 1.0 + f, dist);
        } else if (mType == 2) {
            raw = smoothstep(-f, f, rot.y);
        } else {
            vec2 halfSz = max(uMaskGeo[idx].zw * vec2(aspect, 1.0), vec2(0.01));
            vec2 q = abs(rot) - halfSz;
            float sdf = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0);
            raw = 1.0 - smoothstep(-f * 0.5, f * 0.5, sdf);
        }
    }
    float w = inv ? (1.0 - raw) : raw;
    return clamp(w * opacity, 0.0, 1.0);
}

vec3 applyLocalMaskGrade(vec3 c, int idx) {
    float expV = uMaskLocalA[idx].x;
    float conV = uMaskLocalA[idx].y;
    float hiV  = uMaskLocalA[idx].z;
    float shV  = uMaskLocalA[idx].w;
    float tmpV = uMaskLocalB[idx].x;
    float tntV = uMaskLocalB[idx].y;
    float satV = uMaskLocalB[idx].z;
    vec3 wTint = uMaskLocalC[idx].xyz;

    if (expV != 0.0) c = clamp(c * pow(2.0, expV), 0.0, 1.0);
    if (tmpV != 0.0 || tntV != 0.0) {
        float tw = tmpV * 0.20, tm = tntV * 0.14;
        c.r *= max(0.2, 1.0 + tw + tm * 0.4);
        c.g *= max(0.2, 1.0 - tm);
        c.b *= max(0.2, 1.0 - tw + tm * 0.4);
        c = clamp(c, 0.0, 1.0);
    }
    if (conV != 0.0) c = clamp((c - 0.5) * (1.0 + conV * 0.75) + 0.5, 0.0, 1.0);
    if (hiV != 0.0 || shV != 0.0) {
        float y = rec709Luma(c);
        c = clamp(c + shV * 0.32 * (1.0 - smoothstep(0.0, 0.55, y)) + hiV * 0.32 * smoothstep(0.45, 1.0, y), 0.0, 1.0);
    }
    c = clamp(c + wTint * 0.28, 0.0, 1.0);
    if (satV != 0.0) {
        float y = rec709Luma(c);
        c = clamp(vec3(y) + (c - vec3(y)) * max(0.0, 1.0 + satV), 0.0, 1.0);
    }
    return c;
}

void main() {
    // Cinematic Frame / Letterbox check before everything
    int frameMode = int(uEffects[15] + 0.5);
    float aspect = (uTexelSize.y > 0.0) ? (uTexelSize.y / max(uTexelSize.x, 1e-6)) : 1.0;
    if (frameMode > 0) {
        float border = uEffects[16];
        if (frameMode == 5) {
            if (vTexCoord.x < border || vTexCoord.x > 1.0 - border || vTexCoord.y < border * aspect || vTexCoord.y > 1.0 - border * aspect) {
                fragColor = vec4(0.95, 0.94, 0.92, 1.0);
                return;
            }
        } else {
            float targetRatio = 2.39;
            if (frameMode == 2) targetRatio = 1.85;
            else if (frameMode == 3) targetRatio = 1.3333;
            else if (frameMode == 4) targetRatio = 1.0;
            if (aspect < targetRatio) {
                float bar = 0.5 * (1.0 - aspect / targetRatio);
                if (vTexCoord.y < bar || vTexCoord.y > 1.0 - bar) {
                    fragColor = vec4(0.0, 0.0, 0.0, 1.0);
                    return;
                }
            } else {
                float bar = 0.5 * (1.0 - targetRatio / aspect);
                if (vTexCoord.x < bar || vTexCoord.x > 1.0 - bar) {
                    fragColor = vec4(0.0, 0.0, 0.0, 1.0);
                    return;
                }
            }
        }
    }

    bool oob = false;
    vec2 sampleUv = transformSampleUv(vTexCoord, oob);
    if (oob) {
        fragColor = vec4(0.0, 0.0, 0.0, 1.0);
        return;
    }

    vec4 src = texture(uSourceTex, sampleUv);

    // Chromatic Aberration (sampling shifted R/B)
    float ca = uEffects[20];
    if (ca > 1e-4) {
        vec2 dir = (sampleUv - 0.5) * ca * 0.015;
        src.r = texture(uSourceTex, clamp(sampleUv + dir, 0.0, 1.0)).r;
        src.b = texture(uSourceTex, clamp(sampleUv - dir, 0.0, 1.0)).b;
    }

    // Split Compare Before branch
    if (uSplitPos >= 0.0) {
        bool isBefore = (uSplitAxis == 0) ? (vTexCoord.x < uSplitPos) : (vTexCoord.y < uSplitPos);
        if (isBefore) {
            fragColor = src;
            return;
        }
    }

    vec3 baseCol = clamp(src.rgb, 0.0, 1.0);

    // Spatial Details: Noise Reduction, Clarity, Sharpening
    float sharpenAmt = uEffects[25];
    float clarityAmt = uEffects[26];
    float denoiseAmt = uEffects[27];
    if (sharpenAmt > 1e-4 || clarityAmt != 0.0 || denoiseAmt > 1e-4) {
        vec3 n1 = texture(uSourceTex, clamp(sampleUv + vec2(uTexelSize.x, 0.0), 0.0, 1.0)).rgb;
        vec3 n2 = texture(uSourceTex, clamp(sampleUv - vec2(uTexelSize.x, 0.0), 0.0, 1.0)).rgb;
        vec3 n3 = texture(uSourceTex, clamp(sampleUv + vec2(0.0, uTexelSize.y), 0.0, 1.0)).rgb;
        vec3 n4 = texture(uSourceTex, clamp(sampleUv - vec2(0.0, uTexelSize.y), 0.0, 1.0)).rgb;
        vec3 avg = 0.25 * (n1 + n2 + n3 + n4);
        if (denoiseAmt > 1e-4) {
            float edge = 1.0 - smoothstep(0.02, 0.14, length(baseCol - avg));
            baseCol = mix(baseCol, avg, denoiseAmt * 0.75 * edge);
        }
        if (sharpenAmt > 1e-4) {
            baseCol = clamp(baseCol + (baseCol - avg) * sharpenAmt * 1.45, 0.0, 1.0);
        }
        if (clarityAmt != 0.0) {
            vec3 b1 = texture(uSourceTex, clamp(sampleUv + vec2(uTexelSize.x * 4.0, 0.0), 0.0, 1.0)).rgb;
            vec3 b2 = texture(uSourceTex, clamp(sampleUv - vec2(uTexelSize.x * 4.0, 0.0), 0.0, 1.0)).rgb;
            vec3 b3 = texture(uSourceTex, clamp(sampleUv + vec2(0.0, uTexelSize.y * 4.0), 0.0, 1.0)).rgb;
            vec3 b4 = texture(uSourceTex, clamp(sampleUv - vec2(0.0, uTexelSize.y * 4.0), 0.0, 1.0)).rgb;
            vec3 blurBroad = 0.25 * (b1 + b2 + b3 + b4);
            float l = rec709Luma(baseCol);
            float midW = 1.0 - abs(l - 0.5) * 1.8;
            baseCol = clamp(baseCol + (baseCol - blurBroad) * clarityAmt * 0.75 * max(midW, 0.15), 0.0, 1.0);
        }
    }

    int inSpace = int(uExtra[0] + 0.5);
    int outSpace = int(uExtra[1] + 0.5);
    int tmMode = int(uExtra[2] + 0.5);
    bool cstUsed = (inSpace != 0 || outSpace != 0 || tmMode != 0);
    bool linMod = (uExposure != 0.0 || uTemperature != 0.0 || uTint != 0.0 || cstUsed);

    vec3 col;
    if (linMod) {
        vec3 lin = inputCst(inSpace, baseCol);
        if (uExposure != 0.0) lin *= pow(2.0, uExposure);
        if (uTemperature != 0.0 || uTint != 0.0) {
            float tWarm = uTemperature * 0.22;
            float tMag = uTint * 0.16;
            lin.r *= max(0.2, 1.0 + tWarm + tMag * 0.45);
            lin.g *= max(0.2, 1.0 - tMag);
            lin.b *= max(0.2, 1.0 - tWarm + tMag * 0.45);
        }
        lin = toneMapLinear(tmMode, lin);
        col = clamp(outputCst(outSpace, lin), 0.0, 1.0);
    } else {
        col = baseCol;
    }

    col = clamp(col + uBrightness * 0.25, 0.0, 1.0);
    if (uContrast != 0.0) {
        col = clamp((col - 0.5) * (1.0 + uContrast * 0.85) + 0.5, 0.0, 1.0);
    }

    if (uHighlights != 0.0 || uShadows != 0.0 || uWhites != 0.0 || uBlacks != 0.0) {
        float luma = rec709Luma(col);
        float delta =
            uShadows * 0.35 * (1.0 - smoothstep(0.0, 0.55, luma)) +
            uHighlights * 0.35 * smoothstep(0.45, 1.0, luma) +
            uBlacks * 0.25 * (1.0 - smoothstep(0.0, 0.25, luma)) +
            uWhites * 0.25 * smoothstep(0.75, 1.0, luma);
        col = clamp(col + delta, 0.0, 1.0);
    }

    if (uFade > 0.0) {
        float lift = uFade * 0.16;
        col = lift + col * (1.0 - lift);
    }

    // Color Wheels + Lum Mix
    if (uHasWheels != 0) {
        vec3 dGain = lumMixDelta(uWheelGain);
        col = clamp(col * max(vec3(0.05), vec3(1.0) + dGain * 0.65), 0.0, 1.0);
        vec3 dLift = lumMixDelta(uWheelLift);
        col = clamp(col + dLift * 0.28 * (vec3(1.0) - col), 0.0, 1.0);
        vec3 dGamma = lumMixDelta(uWheelGamma);
        col = clamp(pow(max(col, vec3(0.0)), 1.0 / clamp(vec3(1.0) + dGamma * 0.85, 0.2, 4.0)), 0.0, 1.0);
        vec3 dOff = lumMixDelta(uWheelOffset);
        col = clamp(col + dOff * 0.25, 0.0, 1.0);
    }

    // Tone Wheels
    {
        float y = rec709Luma(col);
        float lowE = clamp(uExtra[16], 0.05, 0.70);
        float highE = clamp(uExtra[17], lowE + 0.05, 0.95);
        float wSh = 1.0 - smoothstep(0.0, lowE + 0.15, y);
        float wHi = smoothstep(highE - 0.15, 1.0, y);
        float wMid = clamp(1.0 - wSh - wHi, 0.0, 1.0);
        vec3 twSh = vec3(uExtra[4], uExtra[5], uExtra[6]) + vec3(uExtra[7]);
        vec3 twMid = vec3(uExtra[8], uExtra[9], uExtra[10]) + vec3(uExtra[11]);
        vec3 twHi = vec3(uExtra[12], uExtra[13], uExtra[14]) + vec3(uExtra[15]);
        col = clamp(col + (twSh * wSh + twMid * wMid + twHi * wHi) * 0.25, 0.0, 1.0);
    }

    // Color Grade Zones
    {
        float y = rec709Luma(col);
        float overlap = 0.15 + uExtra[38] * 0.35;
        float wSh = (uExtra[34] > 0.5) ? (1.0 - smoothstep(0.15, 0.50 + overlap * 0.5, y)) : 0.0;
        float wMid = (uExtra[35] > 0.5) ? (smoothstep(0.0, overlap, y) * (1.0 - smoothstep(1.0 - overlap, 1.0, y))) : 0.0;
        float wHi = (uExtra[36] > 0.5) ? smoothstep(0.50 - overlap * 0.5, 0.85, y) : 0.0;
        float wGl = (uExtra[37] > 0.5) ? 1.0 : 0.0;
        vec3 d = vec3(uExtra[18], uExtra[19], uExtra[20]) * wSh +
                 vec3(uExtra[22], uExtra[23], uExtra[24]) * wMid +
                 vec3(uExtra[26], uExtra[27], uExtra[28]) * wHi +
                 vec3(uExtra[30], uExtra[31], uExtra[32]) * wGl;
        col = clamp(col + d * 0.24, 0.0, 1.0);
    }

    // Color Ranges
    if (uExtra[39] != 0.0 || uExtra[40] != 0.0 || uExtra[41] != 0.0 || uExtra[42] != 0.0 || uExtra[43] != 0.0) {
        float y = rec709Luma(col);
        float piv = clamp(0.5 + uExtra[44] * 0.25, 0.2, 0.8);
        float wSh = 1.0 - smoothstep(0.0, piv, y);
        float wHi = smoothstep(piv, 1.0, y);
        float wMid = clamp(1.0 - wSh - wHi, 0.0, 1.0);
        float cMul = 1.0 + wSh * uExtra[39] * 0.6 + wMid * uExtra[40] * 0.6 + wHi * uExtra[41] * 0.6;
        col = clamp((col - y) + piv + (y - piv) * cMul, 0.0, 1.0);
        float ny = rec709Luma(col);
        float sMul = max(0.0, 1.0 + wSh * uExtra[42] + wHi * uExtra[43]);
        col = clamp(vec3(ny) + (col - vec3(ny)) * sMul, 0.0, 1.0);
    }

    // Channel Mixer
    if (uExtra[57] > 0.5) {
        float wR = uExtra[45], wG = uExtra[46], wB = uExtra[47];
        float sum = wR + wG + wB;
        if (uExtra[58] > 0.5 && abs(sum) > 1e-4) {
            wR /= sum; wG /= sum; wB /= sum;
        }
        col = vec3(clamp(col.r * wR + col.g * wG + col.b * wB + uExtra[48], 0.0, 1.0));
    } else if (uExtra[45] != 1.0 || uExtra[46] != 0.0 || uExtra[50] != 1.0 || uExtra[55] != 1.0 ||
               uExtra[48] != 0.0 || uExtra[52] != 0.0 || uExtra[56] != 0.0) {
        vec3 nr = vec3(
            uExtra[45] * col.r + uExtra[46] * col.g + uExtra[47] * col.b + uExtra[48],
            uExtra[49] * col.r + uExtra[50] * col.g + uExtra[51] * col.b + uExtra[52],
            uExtra[53] * col.r + uExtra[54] * col.g + uExtra[55] * col.b + uExtra[56]
        );
        if (uExtra[58] > 0.5) nr += vec3(rec709Luma(col) - rec709Luma(nr));
        col = clamp(nr, 0.0, 1.0);
    }

    // Color Separation
    if (uExtra[59] != 0.0 || uExtra[60] != 0.0 || uExtra[61] != 0.0) {
        col = clamp(vec3(
            col.r + uExtra[59] * 0.25 * (col.r - 0.5 * (col.g + col.b)),
            col.g + uExtra[60] * 0.25 * (col.g - 0.5 * (col.r + col.b)),
            col.b + uExtra[61] * 0.25 * (col.b - 0.5 * (col.r + col.g))
        ), 0.0, 1.0);
    }

    if (uSaturation != 0.0 || uVibrance != 0.0) {
        float luma = rec709Luma(col);
        float maxC = max(max(col.r, col.g), col.b);
        float minC = min(min(col.r, col.g), col.b);
        float vibWeight = 1.0 - clamp(maxC - minC, 0.0, 1.0);
        float satFactor = max(0.0, 1.0 + uSaturation + uVibrance * vibWeight * 0.85);
        col = clamp(vec3(luma) + (col - vec3(luma)) * satFactor, 0.0, 1.0);
    }

    // HSL + Color Luminance + Tetra + Foliage + Secondary Hue/Lum Curves (Row 1 of uCurveTex: y = 0.75)
    {
        vec3 hsl = rgbToHsl(col);
        vec4 secSampleH = texture(uCurveTex, vec2((0.5 + hsl.x * 255.0) / 256.0, 0.75));
        vec4 secSampleL = texture(uCurveTex, vec2((0.5 + hsl.z * 255.0) / 256.0, 0.75));
        if (hsl.y > 1e-4) {
            float centers[8] = float[8](0.0, 0.08333, 0.16667, 0.33333, 0.5, 0.66667, 0.76389, 0.88889);
            float widths[8] = float[8](0.09722, 0.08333, 0.11111, 0.15278, 0.15278, 0.125, 0.11111, 0.11111);
            float dH = 0.0, dS = 0.0, dL = 0.0;
            for (int i = 0; i < 8; i++) {
                float w = 1.0 - smoothstep(0.0, widths[i], wrapHueDist(hsl.x, centers[i]));
                dH += w * uHslShifts[i].x;
                dS += w * uHslShifts[i].y;
                dL += w * (uHslShifts[i].z - uExtra[63 + i] * 0.45);
            }
            for (int i = 0; i < 6; i++) {
                float wT = 1.0 - smoothstep(0.0, 0.16667, wrapHueDist(hsl.x, float(i) / 6.0));
                dH += wT * uExtra[93 + i] * 0.6;
                dS += wT * uExtra[99 + i] * 0.6;
            }
            float wFol = 1.0 - smoothstep(0.0, 58.0 / 360.0, wrapHueDist(hsl.x, 118.0 / 360.0));
            dH += wFol * (uExtra[121] * 0.8 - uExtra[123] * 0.55);
            dS += wFol * uExtra[122];
            dL += wFol * uExtra[124] * 0.65;

            dH += (secSampleH.r - 0.5) * 1.2;
            dS += (secSampleH.g - 0.5) * 1.6;
            dL += (secSampleH.b - 0.5) * 0.8;

            float satMask = smoothstep(0.02, 0.14, hsl.y);
            hsl.x = fract(hsl.x + dH * (30.0 / 360.0) * satMask + 1.0);
            hsl.y = clamp(hsl.y * max(0.0, 1.0 + dS * satMask), 0.0, 1.0);
            hsl.z = clamp(hsl.z + dL * 0.28 * satMask, 0.0, 1.0);
        }
        hsl.y = clamp(hsl.y * max(0.0, 1.0 + (secSampleL.a - 0.5) * 1.6), 0.0, 1.0);
        col = hslToRgb(hsl);
    }

    // Film Look + Film Emulation Stack
    if (uExtra[71] > 1e-4) {
        int stock = int(uExtra[72] + 0.5);
        int prt = int(uExtra[73] + 0.5);
        int sl = int(uExtra[74] + 0.5);
        int filt = int(uExtra[75] + 0.5);
        vec3 b = col;
        if (sl == 1) { b.r *= 1.03; b.b *= 0.96; }
        else if (sl == 2) { b.r *= 0.94; b.b *= 1.07; }
        if (filt == 1) { b.r *= 1.06; b.g *= 1.01; b.b *= 0.91; }
        else if (filt == 2) { b.r *= 0.93; b.b *= 1.08; }
        else if (filt == 3) { b += smoothstep(0.55, 1.0, rec709Luma(b)) * vec3(0.06, 0.057, 0.052); }
        else if (filt == 4) { b.b *= 0.85; b.r *= 1.02; }

        if (stock == 0) b = clamp(vec3(b.r * 0.98 + 0.01 * (1.0 - b.r), b.g + 0.015 * (1.0 - b.g), b.b * 1.02 + 0.028 * (1.0 - b.b)), 0.0, 1.0);
        else if (stock == 1) b = clamp(vec3(b.r * 1.03 + 0.015, b.g * 1.01 + 0.008, b.b * 0.97), 0.0, 1.0);
        else if (stock == 2) { float y = rec709Luma(b); b = clamp(vec3(y) + (b - y) * vec3(1.14, 1.12, 1.10), 0.0, 1.0); }
        else if (stock == 3) b = clamp(b * vec3(1.02, 1.01, 0.98) + (1.0 - b) * vec3(0.018, 0.012, 0.014), 0.0, 1.0);
        else if (stock == 4) b = clamp(b + vec3(0.24, 0.24, 0.22) * (b - 0.5) * b * (1.0 - b) * 4.0, 0.0, 1.0);
        else b = vec3(clamp(dot(b, vec3(0.28, 0.58, 0.14)), 0.0, 1.0));

        if (prt != 3) {
            float cStr = 0.14 + uExtra[79] * 0.30;
            float toe = uExtra[77] * 0.12;
            vec3 wl = clamp(b + vec3(uExtra[78] * 0.08, 0.0, -uExtra[78] * 0.072), 0.0, 1.0);
            vec3 ll = wl * (1.0 - uExtra[76] * 0.08);
            vec3 sc = ll + cStr * (ll - 0.5) * ll * (1.0 - ll) * 3.8;
            b = clamp(toe + sc * (1.0 - toe), 0.0, 1.0);
            if (prt == 1) { b.r *= 1.02; b.b *= 0.96; }
            else if (prt == 2) { b.b *= 1.03; b.g *= 0.99; }
        }
        col = mix(col, b, clamp(uExtra[71], 0.0, 1.0));
    }

    if (uExtra[80] > 1e-4) {
        int s8 = int(uExtra[81] + 0.5);
        vec3 s = col;
        if (s8 == 0) s *= vec3(1.05, 1.01, 0.92);
        else if (s8 == 1) { s.b *= 1.06; s.r *= 0.98; }
        else if (s8 == 2) { s.r += 0.02; s.b -= 0.02; }
        else if (s8 == 3) { s.b += 0.03; s.g += 0.01; }
        else { float y = rec709Luma(s); s = mix(vec3(y), s, vec3(0.82, 0.82, 0.88)); }
        col = mix(col, clamp(s, 0.0, 1.0), clamp(uExtra[80], 0.0, 1.0));
    }

    if (uExtra[82] != 0.0 || uExtra[83] != 0.0 || uExtra[85] != 0.0) {
        float y = rec709Luma(col);
        float chroma = max(max(col.r, col.g), col.b) - min(min(col.r, col.g), col.b);
        float dw = chroma * (uExtra[82] * 0.35 + uExtra[83] * 0.25);
        col = clamp(col * (1.0 - dw) + uExtra[85] * 0.12 * (1.0 - y), 0.0, 1.0);
    }

    if (uExtra[86] != 0.0) {
        float y = rec709Luma(col);
        float zone = smoothstep(clamp(uExtra[89] - uExtra[88] * 0.5, 0.0, 0.9),
                                clamp(uExtra[89] + uExtra[88] * 0.5 + 0.1, 0.1, 1.0), y);
        float f = max(0.0, 1.0 + uExtra[86] * uExtra[87] * (0.5 + 0.5 * zone));
        col = clamp(vec3(y) + (col - y) * f, 0.0, 1.0);
    }

    if (uExtra[90] > 1e-4) {
        float k = uExtra[90] * (0.28 + uExtra[91] * 0.22);
        col = clamp(vec3(
            col.r * (1.0 + k) - (col.g + col.b) * (0.45 * k) + uExtra[92] * 0.05 * uExtra[90],
            col.g * (1.0 + k) - (col.r + col.b) * (0.40 * k),
            col.b * (1.0 + k) - (col.r + col.g) * (0.42 * k) - uExtra[92] * 0.05 * uExtra[90]
        ), 0.0, 1.0);
    }

    if (uExtra[106] > 1e-4 || uExtra[108] > 1e-4) {
        float y = rec709Luma(col);
        float bal = clamp(0.5 + uExtra[109] * 0.35, 0.1, 0.9);
        float wSh = 1.0 - smoothstep(0.0, bal, y);
        float wHi = smoothstep(bal, 1.0, y);
        vec3 st = hslToRgb(vec3(uExtra[105] / 360.0, 0.9, 0.5)) - 0.5;
        vec3 ht = hslToRgb(vec3(uExtra[107] / 360.0, 0.9, 0.5)) - 0.5;
        col = clamp(col + st * uExtra[106] * wSh * 0.38 + ht * uExtra[108] * wHi * 0.38, 0.0, 1.0);
    }

    if (uExtra[110] > 1e-4) {
        float y = rec709Luma(col);
        float protect = 1.0 - smoothstep(0.65, 1.0, y) * uExtra[113] * 0.65;
        vec3 des = mix(col, vec3(y), uExtra[112]);
        vec3 b = clamp((des - 0.5) * (1.0 + uExtra[111] * 0.85 * protect) + 0.5, 0.0, 1.0);
        col = mix(col, b, clamp(uExtra[110], 0.0, 1.0));
    }

    if (uExtra[114] != 0.0) {
        float y = rec709Luma(col);
        vec3 hsl = rgbToHsl(col);
        float skin = (1.0 - smoothstep(0.0, 38.0 / 360.0, wrapHueDist(hsl.x, 22.0 / 360.0))) * uExtra[115];
        float shB = (1.0 - smoothstep(0.0, 0.45, y)) * uExtra[116];
        float f = max(0.0, 1.0 + uExtra[114] * (1.0 - skin * 0.65) + shB);
        col = clamp(vec3(y) + (col - y) * f, 0.0, 1.0);
    }

    if (uExtra[117] > 1e-4) {
        vec3 t = clamp(vec3(
            col.r * 1.18 - col.g * 0.14 - col.b * 0.04 + uExtra[118] * 0.14 + uExtra[120] * 0.05,
            -col.r * 0.08 + col.g * 1.16 - col.b * 0.08 + uExtra[119] * 0.14,
            -col.r * 0.06 - col.g * 0.12 + col.b * 1.18 - uExtra[120] * 0.04
        ), 0.0, 1.0);
        col = mix(col, t, clamp(uExtra[117], 0.0, 1.0));
    }

    if (uExtra[125] != 0.0 || uExtra[126] != 0.0 || uExtra[127] != 0.0 || uExtra[128] != 0.0) {
        float dMul = max(0.35, 1.0 - uExtra[125] * 0.25);
        float cMul = max(0.4, 1.0 + uExtra[128] * 0.55);
        float bp = uExtra[126] * 0.10;
        vec3 lft = bp + clamp(col * dMul, 0.0, 1.0) * (1.0 - bp);
        vec3 con = clamp((lft - 0.5) * cMul + 0.5, 0.0, 1.0);
        col = clamp(con - uExtra[127] * 0.12 * smoothstep(0.65, 1.0, con), 0.0, 1.0);
    }

    // Custom Curves (Row 0 of uCurveTex: y = 0.25)
    col.r = texture(uCurveTex, vec2((0.5 + col.r * 255.0) / 256.0, 0.25)).r;
    col.g = texture(uCurveTex, vec2((0.5 + col.g * 255.0) / 256.0, 0.25)).g;
    col.b = texture(uCurveTex, vec2((0.5 + col.b * 255.0) / 256.0, 0.25)).b;
    col.r = texture(uCurveTex, vec2((0.5 + col.r * 255.0) / 256.0, 0.25)).a;
    col.g = texture(uCurveTex, vec2((0.5 + col.g * 255.0) / 256.0, 0.25)).a;
    col.b = texture(uCurveTex, vec2((0.5 + col.b * 255.0) / 256.0, 0.25)).a;

    // Dual Stacked 3D LUTs
    if (uHasLut != 0 && uLutSize >= 2 && uLutIntensity > 0.0) {
        vec3 lc = (vec3(0.5) + clamp(col, 0.0, 1.0) * float(uLutSize - 1)) / float(uLutSize);
        col = clamp(mix(col, texture(uLutTex, lc).rgb, clamp(uLutIntensity, 0.0, 1.0)), 0.0, 1.0);
    }
    if (uHasLut2 != 0 && uLut2Size >= 2 && uLut2Intensity > 0.0) {
        vec3 lc2 = (vec3(0.5) + clamp(col, 0.0, 1.0) * float(uLut2Size - 1)) / float(uLut2Size);
        col = clamp(mix(col, texture(uLut2Tex, lc2).rgb, clamp(uLut2Intensity, 0.0, 1.0)), 0.0, 1.0);
    }

    // Optical FX: Halation, Diffusion, Bloom
    float halAmt = uEffects[3];
    float diffAmt = uEffects[7];
    float bloomAmt = uEffects[9];
    if (halAmt > 1e-4 || diffAmt > 1e-4 || bloomAmt > 1e-4) {
        float spread = 2.0 + max(uEffects[5], max(uEffects[8], uEffects[11])) * 8.0;
        vec2 o = uTexelSize * spread;
        vec3 g1 = texture(uSourceTex, clamp(sampleUv + vec2(o.x, o.y), 0.0, 1.0)).rgb;
        vec3 g2 = texture(uSourceTex, clamp(sampleUv + vec2(-o.x, o.y), 0.0, 1.0)).rgb;
        vec3 g3 = texture(uSourceTex, clamp(sampleUv + vec2(o.x, -o.y), 0.0, 1.0)).rgb;
        vec3 g4 = texture(uSourceTex, clamp(sampleUv + vec2(-o.x, -o.y), 0.0, 1.0)).rgb;
        vec3 glowAvg = 0.25 * (g1 + g2 + g3 + g4);
        float gl = rec709Luma(glowAvg);
        if (halAmt > 1e-4) {
            float hw = smoothstep(uEffects[4], 1.0, gl);
            col += vec3(1.0, 0.28 + (1.0 - uEffects[6]) * 0.25, 0.06) * hw * halAmt * 0.45;
        }
        if (diffAmt > 1e-4) {
            col = mix(col, max(col, glowAvg), diffAmt * 0.48);
        }
        if (bloomAmt > 1e-4) {
            float bw = smoothstep(uEffects[10], 1.0, gl);
            vec3 warmTint = mix(vec3(1.0), vec3(1.0, 0.85, 0.68), uEffects[12]);
            col += glowAvg * warmTint * bw * bloomAmt * 0.65;
        }
        col = clamp(col, 0.0, 1.0);
    }

    // Film Grain
    if (uEffects[0] > 1e-4) {
        float gScale = 1.0 + (1.0 - uEffects[1]) * 3.0;
        vec2 gCoord = floor(sampleUv / max(uTexelSize, vec2(1e-5)) / gScale) + vec2(uTimeSec * 19.3, uTimeSec * 7.1);
        float n = (hash12(gCoord) - 0.5) * 2.0;
        float y = rec709Luma(col);
        float midMask = 1.0 - abs(y - 0.48) * 1.1;
        col = clamp(col + n * uEffects[0] * (0.04 + 0.08 * uEffects[2]) * max(midMask, 0.35), 0.0, 1.0);
    }

    // CRT Emulation
    if (uEffects[17] > 1e-4) {
        float scan = 0.5 + 0.5 * sin(vTexCoord.y / max(uTexelSize.y, 1e-4) * 1.5);
        float grille = 0.88 + 0.12 * sin(vTexCoord.x / max(uTexelSize.x, 1e-4) * 2.2);
        col *= mix(1.0, (1.0 - uEffects[18] * 0.45 * scan) * grille, uEffects[17]);
    }

    // Vignette
    if (uEffects[22] != 0.0) {
        float dist = length(vTexCoord - 0.5) * 1.414;
        float edge = smoothstep(uEffects[23], uEffects[23] + max(0.08, uEffects[24] * 0.7), dist);
        col = clamp(col * (1.0 - uEffects[22] * edge * 0.85), 0.0, 1.5);
    }

    // Multi-Layer Masks (up to 4)
    vec3 finalCol = col;
    if (uMaskCount > 0) {
        float maxW = 0.0;
        bool hasAnyLocal = false;
        for (int i = 0; i < 4; i++) {
            if (i >= uMaskCount) break;
            if (uMaskLocalB[i].w > 0.5) hasAnyLocal = true;
            float mw = evalMaskLayerWeight(i, sampleUv, baseCol);
            maxW = max(maxW, mw);
            if (mw > 1e-4 && uMaskLocalB[i].w > 0.5) {
                vec3 localCol = applyLocalMaskGrade(finalCol, i);
                finalCol = mix(finalCol, localCol, mw);
            }
        }
        if (!hasAnyLocal) {
            finalCol = mix(baseCol, col, maxW);
        }
        if (uMaskOverlay != 0) {
            finalCol = mix(finalCol, vec3(0.92, 0.22, 0.24), maxW * 0.36);
        }
    }

    fragColor = vec4(clamp(finalCol, 0.0, 1.0), src.a);
}
