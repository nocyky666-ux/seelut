#version 300 es
precision highp float;
precision highp sampler3D;

in vec2 vTexCoord;
out vec4 fragColor;

uniform sampler2D uSourceTex;
uniform sampler2D uCurveTex;
uniform sampler3D uLutTex;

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
uniform int uHasWheels;

uniform int uHasLut;
uniform int uLutSize;
uniform float uLutIntensity;
uniform float uSplitBeforeX;

uniform vec3 uHslShifts[8];
uniform int uHasHsl;

uniform int uMaskType; // 0=none, 1=circle, 2=linear, 3=rect
uniform vec2 uMaskCenter;
uniform vec2 uMaskRadius;
uniform float uMaskAngleRad;
uniform float uMaskFeather;
uniform int uMaskInvert;
uniform float uMaskAspect;
uniform int uMaskOverlay;

float srgbToLinearCh(float c) {
    return (c <= 0.04045) ? (c / 12.92) : pow((c + 0.055) / 1.055, 2.4);
}

vec3 srgbToLinear(vec3 c) {
    return vec3(srgbToLinearCh(c.r), srgbToLinearCh(c.g), srgbToLinearCh(c.b));
}

float linearToSrgbCh(float c) {
    float clamped = max(c, 0.0);
    return (clamped <= 0.0031308) ? (clamped * 12.92) : (1.055 * pow(clamped, 1.0 / 2.4) - 0.055);
}

vec3 linearToSrgb(vec3 c) {
    return vec3(linearToSrgbCh(c.r), linearToSrgbCh(c.g), linearToSrgbCh(c.b));
}

float rec709Luma(vec3 c) {
    return dot(c, vec3(0.2126, 0.7152, 0.0722));
}

vec3 rgbToHsl(vec3 c) {
    float maxC = max(max(c.r, c.g), c.b);
    float minC = min(min(c.r, c.g), c.b);
    float l = 0.5 * (maxC + minC);
    float d = maxC - minC;
    if (d <= 1e-6) {
        return vec3(0.0, 0.0, l);
    }
    float s = (l > 0.5) ? (d / (2.0 - maxC - minC)) : (d / (maxC + minC));
    float h = 0.0;
    if (maxC == c.r) {
        h = (c.g - c.b) / d + (c.g < c.b ? 6.0 : 0.0);
    } else if (maxC == c.g) {
        h = (c.b - c.r) / d + 2.0;
    } else {
        h = (c.r - c.g) / d + 4.0;
    }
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
    if (hsl.y <= 1e-6) {
        return vec3(hsl.z);
    }
    float q = (hsl.z < 0.5) ? (hsl.z * (1.0 + hsl.y)) : (hsl.z + hsl.y - hsl.z * hsl.y);
    float p = 2.0 * hsl.z - q;
    return vec3(
        hue2rgb(p, q, hsl.x + 1.0 / 3.0),
        hue2rgb(p, q, hsl.x),
        hue2rgb(p, q, hsl.x - 1.0 / 3.0)
    );
}

float computeMaskWeight(vec2 uv) {
    if (uMaskType == 0) return 1.0;
    vec2 d = uv - uMaskCenter;
    d.x *= uMaskAspect;
    float ca = cos(uMaskAngleRad);
    float sa = sin(uMaskAngleRad);
    vec2 rot = vec2(d.x * ca + d.y * sa, -d.x * sa + d.y * ca);
    float f = max(uMaskFeather, 0.005);
    float m = 1.0;
    if (uMaskType == 1) {
        vec2 rad = max(uMaskRadius * vec2(uMaskAspect, 1.0), vec2(0.01));
        float dist = length(rot / rad);
        m = 1.0 - smoothstep(max(0.0, 1.0 - f), 1.0 + f, dist);
    } else if (uMaskType == 2) {
        m = smoothstep(-f, f, rot.y);
    } else if (uMaskType == 3) {
        vec2 halfSize = max(uMaskRadius * vec2(uMaskAspect, 1.0), vec2(0.01));
        vec2 q = abs(rot) - halfSize;
        float sdf = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0);
        m = 1.0 - smoothstep(-f * 0.5, f * 0.5, sdf);
    }
    return (uMaskInvert != 0) ? (1.0 - m) : m;
}

void main() {
    vec4 src = texture(uSourceTex, vTexCoord);
    if (uSplitBeforeX >= 0.0 && vTexCoord.x < uSplitBeforeX) {
        fragColor = src;
        return;
    }

    vec3 lin = srgbToLinear(clamp(src.rgb, 0.0, 1.0));

    if (uExposure != 0.0) {
        lin *= exp2(uExposure);
    }
    if (uTemperature != 0.0 || uTint != 0.0) {
        float tWarm = uTemperature * 0.22;
        float tMagenta = uTint * 0.16;
        lin.r *= max(0.2, 1.0 + tWarm + tMagenta * 0.45);
        lin.g *= max(0.2, 1.0 - tMagenta);
        lin.b *= max(0.2, 1.0 - tWarm + tMagenta * 0.45);
    }
    if (lin.r > 1.0 || lin.g > 1.0 || lin.b > 1.0) {
        vec3 over = max(lin - 0.85, 0.0);
        vec3 rolled = 0.85 + (0.15 * over) / (0.15 + over);
        lin = clamp(mix(max(lin, 0.0), rolled, step(0.85, lin)), 0.0, 1.0);
    }

    vec3 col = linearToSrgb(lin);

    col = clamp(col + uBrightness * 0.25, 0.0, 1.0);
    if (uContrast != 0.0) {
        float c = 1.0 + uContrast * 0.85;
        col = clamp((col - 0.5) * c + 0.5, 0.0, 1.0);
    }

    if (uHighlights != 0.0 || uShadows != 0.0 || uWhites != 0.0 || uBlacks != 0.0) {
        float luma = rec709Luma(col);
        float shadowMask = 1.0 - smoothstep(0.0, 0.55, luma);
        float highMask = smoothstep(0.45, 1.0, luma);
        float blackMask = 1.0 - smoothstep(0.0, 0.25, luma);
        float whiteMask = smoothstep(0.75, 1.0, luma);
        float delta =
            uShadows * 0.35 * shadowMask +
            uHighlights * 0.35 * highMask +
            uBlacks * 0.25 * blackMask +
            uWhites * 0.25 * whiteMask;
        col = clamp(col + delta, 0.0, 1.0);
    }

    if (uFade > 0.0) {
        float lift = uFade * 0.16;
        col = lift + col * (1.0 - lift);
    }

    if (uHasWheels != 0) {
        vec3 gainRgb = max(vec3(0.05), vec3(1.0) + (uWheelGain.rgb + uWheelGain.a) * 0.65);
        col = clamp(col * gainRgb, 0.0, 1.0);
        vec3 liftRgb = (uWheelLift.rgb + uWheelLift.a) * 0.28;
        col = clamp(col + liftRgb * (vec3(1.0) - col), 0.0, 1.0);
        vec3 gammaExp = 1.0 / clamp(vec3(1.0) + (uWheelGamma.rgb + uWheelGamma.a) * 0.85, 0.2, 4.0);
        col = clamp(pow(max(col, vec3(0.0)), gammaExp), 0.0, 1.0);
        col = clamp(col + (uWheelOffset.rgb + uWheelOffset.a) * 0.25, 0.0, 1.0);
    }

    if (uSaturation != 0.0 || uVibrance != 0.0) {
        float luma = rec709Luma(col);
        float maxC = max(max(col.r, col.g), col.b);
        float minC = min(min(col.r, col.g), col.b);
        float vibWeight = 1.0 - clamp(maxC - minC, 0.0, 1.0);
        float satFactor = max(0.0, 1.0 + uSaturation + uVibrance * vibWeight * 0.85);
        col = clamp(vec3(luma) + (col - vec3(luma)) * satFactor, 0.0, 1.0);
    }

    if (uHasHsl != 0) {
        vec3 hsl = rgbToHsl(col);
        if (hsl.y > 1e-4) {
            float centers[8] = float[8](
                0.0 / 360.0, 30.0 / 360.0, 60.0 / 360.0, 120.0 / 360.0,
                180.0 / 360.0, 240.0 / 360.0, 275.0 / 360.0, 320.0 / 360.0
            );
            float widths[8] = float[8](
                35.0 / 360.0, 30.0 / 360.0, 40.0 / 360.0, 55.0 / 360.0,
                55.0 / 360.0, 45.0 / 360.0, 40.0 / 360.0, 40.0 / 360.0
            );
            float dH = 0.0;
            float dS = 0.0;
            float dL = 0.0;
            for (int i = 0; i < 8; i++) {
                float dist = abs(hsl.x - centers[i]);
                dist = min(dist, 1.0 - dist);
                float w = 1.0 - smoothstep(0.0, widths[i], dist);
                dH += w * uHslShifts[i].x;
                dS += w * uHslShifts[i].y;
                dL += w * uHslShifts[i].z;
            }
            float satMask = smoothstep(0.02, 0.14, hsl.y);
            hsl.x = fract(hsl.x + dH * (30.0 / 360.0) * satMask + 1.0);
            hsl.y = clamp(hsl.y * max(0.0, 1.0 + dS * satMask), 0.0, 1.0);
            hsl.z = clamp(hsl.z + dL * 0.28 * satMask, 0.0, 1.0);
            col = hslToRgb(hsl);
        }
    }

    float uR = (0.5 + col.r * 255.0) / 256.0;
    float uG = (0.5 + col.g * 255.0) / 256.0;
    float uB = (0.5 + col.b * 255.0) / 256.0;
    col.r = texture(uCurveTex, vec2(uR, 0.5)).r;
    col.g = texture(uCurveTex, vec2(uG, 0.5)).g;
    col.b = texture(uCurveTex, vec2(uB, 0.5)).b;

    col.r = texture(uCurveTex, vec2((0.5 + col.r * 255.0) / 256.0, 0.5)).a;
    col.g = texture(uCurveTex, vec2((0.5 + col.g * 255.0) / 256.0, 0.5)).a;
    col.b = texture(uCurveTex, vec2((0.5 + col.b * 255.0) / 256.0, 0.5)).a;

    if (uHasLut != 0 && uLutSize >= 2 && uLutIntensity > 0.0) {
        vec3 lutCoord = (vec3(0.5) + clamp(col, 0.0, 1.0) * float(uLutSize - 1)) / float(uLutSize);
        vec3 lutCol = texture(uLutTex, lutCoord).rgb;
        col = clamp(mix(col, lutCol, clamp(uLutIntensity, 0.0, 1.0)), 0.0, 1.0);
    }

    float maskW = computeMaskWeight(vTexCoord);
    vec3 finalCol = mix(clamp(src.rgb, 0.0, 1.0), clamp(col, 0.0, 1.0), maskW);
    if (uMaskOverlay != 0 && uMaskType != 0) {
        finalCol = mix(finalCol, vec3(0.88, 0.16, 0.22), (1.0 - maskW) * 0.35);
    }

    fragColor = vec4(clamp(finalCol, 0.0, 1.0), src.a);
}
