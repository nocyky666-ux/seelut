#pragma once

#include <cstdint>

namespace seelut {

struct BasicGradeParams {
    float exposure = 0.0f;
    float brightness = 0.0f;
    float contrast = 0.0f;
    float highlights = 0.0f;
    float shadows = 0.0f;
    float whites = 0.0f;
    float blacks = 0.0f;
    float temperature = 0.0f;
    float tint = 0.0f;
    float saturation = 0.0f;
    float vibrance = 0.0f;
    float fade = 0.0f;
    float lutIntensity = 1.0f;

    // Color wheels: [r, g, b, luma]
    float lift[4] = {};
    float gamma[4] = {};
    float gain[4] = {};
    float offset[4] = {};
    float lumMix = 1.0f;

    // Tone wheels: Shadow, Midtone, Highlight [r, g, b, luma]
    float toneShadow[4] = {};
    float toneMidtone[4] = {};
    float toneHighlight[4] = {};
    float toneLowRange = 0.333f;
    float toneHighRange = 0.550f;

    // Color Grade zones: Shadows, Midtones, Highlights, Global [r, g, b, luma]
    float cgShadow[4] = {};
    float cgMidtone[4] = {};
    float cgHighlight[4] = {};
    float cgGlobal[4] = {};
    int cgShadowOn = 1;
    int cgMidtoneOn = 1;
    int cgHighlightOn = 1;
    int cgGlobalOn = 1;
    float cgBlending = 0.60f;

    // Color Ranges
    float rangeShadowContrast = 0.0f;
    float rangeMidContrast = 0.0f;
    float rangeHighContrast = 0.0f;
    float rangeShadowSat = 0.0f;
    float rangeHighSat = 0.0f;
    float rangePivot = 0.0f;

    // Color Space Transform & Tone Mapping
    int inputColorSpace = 0;   // 0=sRGB/709,1=Log,2=CineLog,3=SoftLog,4=HLG,5=PQ,6=ACEScct,7=Linear
    int outputColorSpace = 0;  // 0=sRGB/709,1=DisplayP3,2=Rec2020,3=ACEScct,4=Print2.4,5=Linear
    int toneMapMode = 0;       // 0=None,1=Reinhard,2=ACESFilmic,3=SoftRolloff

    // Channel Mixer: [R_r,R_g,R_b,R_c, G_r,G_g,G_b,G_c, B_r,B_g,B_b,B_c]
    float channelMix[12] = {
        1.0f, 0.0f, 0.0f, 0.0f,
        0.0f, 1.0f, 0.0f, 0.0f,
        0.0f, 0.0f, 1.0f, 0.0f
    };
    int channelMono = 0;
    int channelPreserveLum = 1;

    // Color Separation
    float sepCyanRed = 0.0f;
    float sepMagentaGreen = 0.0f;
    float sepYellowBlue = 0.0f;
    float sepSpread = 0.0f;

    // 8 bands: Red, Orange, Yellow, Green, Aqua, Blue, Purple, Magenta
    float hslHue[8] = {};
    float hslSat[8] = {};
    float hslLum[8] = {};
    float colorLum[8] = {};  // Subtractive dye density per band

    // Film Emulation tools (non-spatial color science)
    float filmBlend = 0.0f;
    int filmStock = 0;        // 0=500T,1=250D,2=50D,3=Portrait400,4=Slide100,5=BW
    int filmPrint = 0;        // 0=Print2383D65,1=Print2383D55,2=Print2393,3=Direct
    int filmSceneLight = 0;   // 0=Match,1=Daylight,2=Tungsten
    int filmFilter = 0;       // 0=None,1=85BWarm,2=80ACool,3=ProMistColor,4=Yellow8
    float filmRollOff = 0.25f;
    float filmToe = 0.05f;
    float filmWarmth = 0.0f;
    float filmContrast = 0.10f;

    float super8Amount = 0.0f;
    int super8Emulsion = 0;

    float filmDensity = 0.0f;
    float filmDensityDeep = 0.0f;
    float filmDensityRollOff = 0.0f;
    float filmDensityToe = 0.0f;

    float filmSatIntensity = 0.0f;
    float filmSatBlend = 1.0f;
    float filmSatSoftness = 0.5f;
    float filmSatMidpoint = 0.5f;

    float dirStrength = 0.0f;
    float dirColorContrast = 0.0f;
    float dirWarmCool = 0.0f;

    // Tetra Color Mix (R, Y, G, C, B, M)
    float tetraHue[6] = {};
    float tetraSat[6] = {};

    // Filmic Split Toning
    float splitShadowHue = 210.0f;
    float splitShadowSat = 0.0f;
    float splitHighHue = 40.0f;
    float splitHighSat = 0.0f;
    float splitBalance = 0.0f;

    // Bleach Bypass
    float bleachAmount = 0.0f;
    float bleachContrast = 0.35f;
    float bleachDesat = 0.55f;
    float bleachHighlightProtect = 0.4f;

    // Film Density Saturate tool
    float saturateAmount = 0.0f;
    float saturateSkinProtect = 0.5f;
    float saturateShadowSat = 0.0f;

    // 3-Strip Color
    float threeStripStrength = 0.0f;
    float threeStripRedCyan = 0.0f;
    float threeStripGreenMagenta = 0.0f;
    float threeStripWarmth = 0.0f;

    // Foliage
    float foliageShift = 0.0f;
    float foliageRichness = 0.0f;
    float foliageWarmth = 0.0f;
    float foliageLum = 0.0f;

    // Print Simulation
    float printDensity = 0.0f;
    float printBlackPoint = 0.0f;
    float printRollOff = 0.0f;
    float printContrast = 0.0f;

    // Secondary Stacked LUT intensity
    float lut2Intensity = 0.0f;

    // 256-entry RGBA curve LUT (each in [0, 1])
    float curveR[256] = {};
    float curveG[256] = {};
    float curveB[256] = {};
    float curveMaster[256] = {};

    // 256-entry Hue/Luma secondary curves (0.5f = neutral zero delta)
    float curveHueVsHue[256] = {};
    float curveHueVsSat[256] = {};
    float curveHueVsLum[256] = {};
    float curveLumVsSat[256] = {};
};

void initIdentityCurves(BasicGradeParams& params);

void sampleLut3D(
    const float* lutRgb,
    int lutSize,
    float r, float g, float b,
    float& outR, float& outG, float& outB
);

void gradePixel(
    float r, float g, float b,
    const BasicGradeParams& params,
    const float* lutRgb,
    int lutSize,
    float& outR, float& outG, float& outB,
    const float* lut2Rgb = nullptr,
    int lut2Size = 0
);

void gradeRgba8(
    const uint8_t* srcRgba,
    uint8_t* dstRgba,
    int pixelCount,
    const BasicGradeParams& params,
    const float* lutRgb,
    int lutSize,
    const float* lut2Rgb = nullptr,
    int lut2Size = 0
);

void bakeGradeToLut3D(
    const BasicGradeParams& params,
    const float* baseLutRgb,
    int baseLutSize,
    int outLutSize,
    float* outLutRgb,
    const float* lut2Rgb = nullptr,
    int lut2Size = 0
);

}  // namespace seelut
