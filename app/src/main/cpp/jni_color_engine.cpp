#include <jni.h>
#include <android/bitmap.h>
#include <vector>

#include "color_core.h"

namespace {

void populateParams(
    JNIEnv* env,
    jfloatArray basicArray,
    jfloatArray wheelsArray,
    jfloatArray hslArray,
    jfloatArray extraArray,
    jbyteArray curveRgbaBytes,
    seelut::BasicGradeParams& params
) {
    seelut::initIdentityCurves(params);
    if (basicArray != nullptr) {
        jsize len = env->GetArrayLength(basicArray);
        jfloat* ptr = env->GetFloatArrayElements(basicArray, nullptr);
        if (ptr != nullptr) {
            if (len >= 13) {
                params.exposure = ptr[0];
                params.brightness = ptr[1];
                params.contrast = ptr[2];
                params.highlights = ptr[3];
                params.shadows = ptr[4];
                params.whites = ptr[5];
                params.blacks = ptr[6];
                params.temperature = ptr[7];
                params.tint = ptr[8];
                params.saturation = ptr[9];
                params.vibrance = ptr[10];
                params.fade = ptr[11];
                params.lutIntensity = ptr[12];
            }
            env->ReleaseFloatArrayElements(basicArray, ptr, JNI_ABORT);
        }
    }
    if (wheelsArray != nullptr) {
        jsize len = env->GetArrayLength(wheelsArray);
        jfloat* ptr = env->GetFloatArrayElements(wheelsArray, nullptr);
        if (ptr != nullptr) {
            if (len >= 16) {
                for (int i = 0; i < 4; ++i) {
                    params.lift[i] = ptr[i];
                    params.gamma[i] = ptr[4 + i];
                    params.gain[i] = ptr[8 + i];
                    params.offset[i] = ptr[12 + i];
                }
            }
            env->ReleaseFloatArrayElements(wheelsArray, ptr, JNI_ABORT);
        }
    }
    if (hslArray != nullptr) {
        jsize len = env->GetArrayLength(hslArray);
        jfloat* ptr = env->GetFloatArrayElements(hslArray, nullptr);
        if (ptr != nullptr) {
            if (len >= 24) {
                for (int i = 0; i < 8; ++i) {
                    params.hslHue[i] = ptr[i * 3 + 0];
                    params.hslSat[i] = ptr[i * 3 + 1];
                    params.hslLum[i] = ptr[i * 3 + 2];
                }
            }
            env->ReleaseFloatArrayElements(hslArray, ptr, JNI_ABORT);
        }
    }
    if (extraArray != nullptr) {
        jsize len = env->GetArrayLength(extraArray);
        jfloat* p = env->GetFloatArrayElements(extraArray, nullptr);
        if (p != nullptr) {
            if (len >= 130) {
                params.inputColorSpace = static_cast<int>(p[0]);
                params.outputColorSpace = static_cast<int>(p[1]);
                params.toneMapMode = static_cast<int>(p[2]);
                params.lumMix = p[3];
                for (int i = 0; i < 4; ++i) {
                    params.toneShadow[i] = p[4 + i];
                    params.toneMidtone[i] = p[8 + i];
                    params.toneHighlight[i] = p[12 + i];
                }
                params.toneLowRange = p[16];
                params.toneHighRange = p[17];
                for (int i = 0; i < 4; ++i) {
                    params.cgShadow[i] = p[18 + i];
                    params.cgMidtone[i] = p[22 + i];
                    params.cgHighlight[i] = p[26 + i];
                    params.cgGlobal[i] = p[30 + i];
                }
                params.cgShadowOn = static_cast<int>(p[34]);
                params.cgMidtoneOn = static_cast<int>(p[35]);
                params.cgHighlightOn = static_cast<int>(p[36]);
                params.cgGlobalOn = static_cast<int>(p[37]);
                params.cgBlending = p[38];

                params.rangeShadowContrast = p[39];
                params.rangeMidContrast = p[40];
                params.rangeHighContrast = p[41];
                params.rangeShadowSat = p[42];
                params.rangeHighSat = p[43];
                params.rangePivot = p[44];

                for (int i = 0; i < 12; ++i) params.channelMix[i] = p[45 + i];
                params.channelMono = static_cast<int>(p[57]);
                params.channelPreserveLum = static_cast<int>(p[58]);

                params.sepCyanRed = p[59];
                params.sepMagentaGreen = p[60];
                params.sepYellowBlue = p[61];
                params.sepSpread = p[62];

                for (int i = 0; i < 8; ++i) params.colorLum[i] = p[63 + i];

                params.filmBlend = p[71];
                params.filmStock = static_cast<int>(p[72]);
                params.filmPrint = static_cast<int>(p[73]);
                params.filmSceneLight = static_cast<int>(p[74]);
                params.filmFilter = static_cast<int>(p[75]);
                params.filmRollOff = p[76];
                params.filmToe = p[77];
                params.filmWarmth = p[78];
                params.filmContrast = p[79];

                params.super8Amount = p[80];
                params.super8Emulsion = static_cast<int>(p[81]);

                params.filmDensity = p[82];
                params.filmDensityDeep = p[83];
                params.filmDensityRollOff = p[84];
                params.filmDensityToe = p[85];

                params.filmSatIntensity = p[86];
                params.filmSatBlend = p[87];
                params.filmSatSoftness = p[88];
                params.filmSatMidpoint = p[89];

                params.dirStrength = p[90];
                params.dirColorContrast = p[91];
                params.dirWarmCool = p[92];

                for (int i = 0; i < 6; ++i) {
                    params.tetraHue[i] = p[93 + i];
                    params.tetraSat[i] = p[99 + i];
                }

                params.splitShadowHue = p[105];
                params.splitShadowSat = p[106];
                params.splitHighHue = p[107];
                params.splitHighSat = p[108];
                params.splitBalance = p[109];

                params.bleachAmount = p[110];
                params.bleachContrast = p[111];
                params.bleachDesat = p[112];
                params.bleachHighlightProtect = p[113];

                params.saturateAmount = p[114];
                params.saturateSkinProtect = p[115];
                params.saturateShadowSat = p[116];

                params.threeStripStrength = p[117];
                params.threeStripRedCyan = p[118];
                params.threeStripGreenMagenta = p[119];
                params.threeStripWarmth = p[120];

                params.foliageShift = p[121];
                params.foliageRichness = p[122];
                params.foliageWarmth = p[123];
                params.foliageLum = p[124];

                params.printDensity = p[125];
                params.printBlackPoint = p[126];
                params.printRollOff = p[127];
                params.printContrast = p[128];

                params.lut2Intensity = p[129];
            }
            env->ReleaseFloatArrayElements(extraArray, p, JNI_ABORT);
        }
    }
    if (curveRgbaBytes != nullptr) {
        jsize len = env->GetArrayLength(curveRgbaBytes);
        jbyte* ptr = env->GetByteArrayElements(curveRgbaBytes, nullptr);
        if (ptr != nullptr) {
            const auto* uptr = reinterpret_cast<const uint8_t*>(ptr);
            if (len >= 256 * 4) {
                for (int i = 0; i < 256; ++i) {
                    params.curveR[i] = static_cast<float>(uptr[i * 4 + 0]) / 255.0f;
                    params.curveG[i] = static_cast<float>(uptr[i * 4 + 1]) / 255.0f;
                    params.curveB[i] = static_cast<float>(uptr[i * 4 + 2]) / 255.0f;
                    params.curveMaster[i] = static_cast<float>(uptr[i * 4 + 3]) / 255.0f;
                }
            }
            if (len >= 256 * 8) {
                const int off = 256 * 4;
                for (int i = 0; i < 256; ++i) {
                    params.curveHueVsHue[i] = static_cast<float>(uptr[off + i * 4 + 0]) / 255.0f;
                    params.curveHueVsSat[i] = static_cast<float>(uptr[off + i * 4 + 1]) / 255.0f;
                    params.curveHueVsLum[i] = static_cast<float>(uptr[off + i * 4 + 2]) / 255.0f;
                    params.curveLumVsSat[i] = static_cast<float>(uptr[off + i * 4 + 3]) / 255.0f;
                }
            }
            env->ReleaseByteArrayElements(curveRgbaBytes, ptr, JNI_ABORT);
        }
    }
}

}  // namespace

extern "C" {

JNIEXPORT jint JNICALL
Java_com_seelut_app_color_NativeColorBridge_nativeGradeBitmap(
    JNIEnv* env,
    jobject /* thiz */,
    jobject srcBitmap,
    jobject dstBitmap,
    jfloatArray basicArray,
    jfloatArray wheelsArray,
    jfloatArray hslArray,
    jfloatArray extraArray,
    jbyteArray curveRgbaBytes,
    jfloatArray lutRgbArray,
    jint lutSize,
    jfloatArray lut2RgbArray,
    jint lut2Size
) {
    if (srcBitmap == nullptr || dstBitmap == nullptr) return -1;

    AndroidBitmapInfo srcInfo{};
    AndroidBitmapInfo dstInfo{};
    if (AndroidBitmap_getInfo(env, srcBitmap, &srcInfo) != ANDROID_BITMAP_RESULT_SUCCESS) return -2;
    if (AndroidBitmap_getInfo(env, dstBitmap, &dstInfo) != ANDROID_BITMAP_RESULT_SUCCESS) return -3;
    if (srcInfo.format != ANDROID_BITMAP_FORMAT_RGBA_8888 ||
        dstInfo.format != ANDROID_BITMAP_FORMAT_RGBA_8888 ||
        srcInfo.width != dstInfo.width ||
        srcInfo.height != dstInfo.height) {
        return -4;
    }

    void* srcPixels = nullptr;
    void* dstPixels = nullptr;
    if (AndroidBitmap_lockPixels(env, srcBitmap, &srcPixels) != ANDROID_BITMAP_RESULT_SUCCESS) return -5;
    if (AndroidBitmap_lockPixels(env, dstBitmap, &dstPixels) != ANDROID_BITMAP_RESULT_SUCCESS) {
        AndroidBitmap_unlockPixels(env, srcBitmap);
        return -6;
    }

    seelut::BasicGradeParams params{};
    populateParams(env, basicArray, wheelsArray, hslArray, extraArray, curveRgbaBytes, params);

    const float* lutPtr = nullptr;
    jfloat* lockedLut = nullptr;
    if (lutRgbArray != nullptr && lutSize >= 2) {
        jsize len = env->GetArrayLength(lutRgbArray);
        if (len >= lutSize * lutSize * lutSize * 3) {
            lockedLut = env->GetFloatArrayElements(lutRgbArray, nullptr);
            lutPtr = lockedLut;
        }
    }

    const float* lut2Ptr = nullptr;
    jfloat* lockedLut2 = nullptr;
    if (lut2RgbArray != nullptr && lut2Size >= 2) {
        jsize len = env->GetArrayLength(lut2RgbArray);
        if (len >= lut2Size * lut2Size * lut2Size * 3) {
            lockedLut2 = env->GetFloatArrayElements(lut2RgbArray, nullptr);
            lut2Ptr = lockedLut2;
        }
    }

    const int rowCount = static_cast<int>(srcInfo.height);
    const int colCount = static_cast<int>(srcInfo.width);
    const auto* srcBase = static_cast<const uint8_t*>(srcPixels);
    auto* dstBase = static_cast<uint8_t*>(dstPixels);
    for (int y = 0; y < rowCount; ++y) {
        seelut::gradeRgba8(
            srcBase + static_cast<size_t>(y) * srcInfo.stride,
            dstBase + static_cast<size_t>(y) * dstInfo.stride,
            colCount,
            params,
            lutPtr,
            lutSize,
            lut2Ptr,
            lut2Size
        );
    }

    if (lockedLut2 != nullptr) env->ReleaseFloatArrayElements(lut2RgbArray, lockedLut2, JNI_ABORT);
    if (lockedLut != nullptr) env->ReleaseFloatArrayElements(lutRgbArray, lockedLut, JNI_ABORT);
    AndroidBitmap_unlockPixels(env, dstBitmap);
    AndroidBitmap_unlockPixels(env, srcBitmap);
    return 0;
}

JNIEXPORT jfloatArray JNICALL
Java_com_seelut_app_color_NativeColorBridge_nativeBakeLut3D(
    JNIEnv* env,
    jobject /* thiz */,
    jfloatArray basicArray,
    jfloatArray wheelsArray,
    jfloatArray hslArray,
    jfloatArray extraArray,
    jbyteArray curveRgbaBytes,
    jfloatArray baseLutRgbArray,
    jint baseLutSize,
    jfloatArray lut2RgbArray,
    jint lut2Size,
    jint outLutSize
) {
    if (outLutSize < 2 || outLutSize > 65) return nullptr;

    seelut::BasicGradeParams params{};
    populateParams(env, basicArray, wheelsArray, hslArray, extraArray, curveRgbaBytes, params);

    const float* basePtr = nullptr;
    jfloat* lockedBase = nullptr;
    if (baseLutRgbArray != nullptr && baseLutSize >= 2) {
        jsize len = env->GetArrayLength(baseLutRgbArray);
        if (len >= baseLutSize * baseLutSize * baseLutSize * 3) {
            lockedBase = env->GetFloatArrayElements(baseLutRgbArray, nullptr);
            basePtr = lockedBase;
        }
    }

    const float* lut2Ptr = nullptr;
    jfloat* lockedLut2 = nullptr;
    if (lut2RgbArray != nullptr && lut2Size >= 2) {
        jsize len = env->GetArrayLength(lut2RgbArray);
        if (len >= lut2Size * lut2Size * lut2Size * 3) {
            lockedLut2 = env->GetFloatArrayElements(lut2RgbArray, nullptr);
            lut2Ptr = lockedLut2;
        }
    }

    const int outCount = outLutSize * outLutSize * outLutSize * 3;
    std::vector<float> baked(static_cast<size_t>(outCount), 0.0f);
    seelut::bakeGradeToLut3D(params, basePtr, baseLutSize, outLutSize, baked.data(), lut2Ptr, lut2Size);

    if (lockedLut2 != nullptr) env->ReleaseFloatArrayElements(lut2RgbArray, lockedLut2, JNI_ABORT);
    if (lockedBase != nullptr) env->ReleaseFloatArrayElements(baseLutRgbArray, lockedBase, JNI_ABORT);

    jfloatArray result = env->NewFloatArray(outCount);
    if (result != nullptr) {
        env->SetFloatArrayRegion(result, 0, outCount, baked.data());
    }
    return result;
}

}  // extern "C"
