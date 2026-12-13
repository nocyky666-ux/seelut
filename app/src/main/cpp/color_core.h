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
    // 8 bands: Red, Orange, Yellow, Green, Aqua, Blue, Purple, Magenta
    float hslHue[8] = {};
    float hslSat[8] = {};
    float hslLum[8] = {};
    // 256-entry RGBA curve LUT (each in [0, 1])
    float curveR[256] = {};
    float curveG[256] = {};
    float curveB[256] = {};
    float curveMaster[256] = {};
};

void initIdentityCurves(BasicGradeParams& params);

// Trilinear 3D LUT sample with exact texel-center alignment (input [0, 1]^3).
void sampleLut3D(
    const float* lutRgb,
    int lutSize,
    float r, float g, float b,
    float& outR, float& outG, float& outB
);

// Evaluate full color pipeline on a single sRGB [0, 1] pixel.
void gradePixel(
    float r, float g, float b,
    const BasicGradeParams& params,
    const float* lutRgb,
    int lutSize,
    float& outR, float& outG, float& outB
);

// Grade packed RGBA8888 buffer in place or to output buffer.
void gradeRgba8(
    const uint8_t* srcRgba,
    uint8_t* dstRgba,
    int pixelCount,
    const BasicGradeParams& params,
    const float* lutRgb,
    int lutSize
);

// Bake current grade parameters (excluding spatial/blur effects) into an N^3 RGB float LUT.
void bakeGradeToLut3D(
    const BasicGradeParams& params,
    const float* baseLutRgb,
    int baseLutSize,
    int outLutSize,
    float* outLutRgb
);

}  // namespace seelut
