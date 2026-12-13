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
    if (curveRgbaBytes != nullptr) {
        jsize len = env->GetArrayLength(curveRgbaBytes);
        jbyte* ptr = env->GetByteArrayElements(curveRgbaBytes, nullptr);
        if (ptr != nullptr) {
            if (len >= 256 * 4) {
                const auto* uptr = reinterpret_cast<const uint8_t*>(ptr);
                for (int i = 0; i < 256; ++i) {
                    params.curveR[i] = static_cast<float>(uptr[i * 4 + 0]) / 255.0f;
                    params.curveG[i] = static_cast<float>(uptr[i * 4 + 1]) / 255.0f;
                    params.curveB[i] = static_cast<float>(uptr[i * 4 + 2]) / 255.0f;
                    params.curveMaster[i] = static_cast<float>(uptr[i * 4 + 3]) / 255.0f;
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
    jbyteArray curveRgbaBytes,
    jfloatArray lutRgbArray,
    jint lutSize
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
    populateParams(env, basicArray, wheelsArray, hslArray, curveRgbaBytes, params);

    const float* lutPtr = nullptr;
    jfloat* lockedLut = nullptr;
    if (lutRgbArray != nullptr && lutSize >= 2) {
        jsize len = env->GetArrayLength(lutRgbArray);
        if (len >= lutSize * lutSize * lutSize * 3) {
            lockedLut = env->GetFloatArrayElements(lutRgbArray, nullptr);
            lutPtr = lockedLut;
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
            lutSize
        );
    }

    if (lockedLut != nullptr) {
        env->ReleaseFloatArrayElements(lutRgbArray, lockedLut, JNI_ABORT);
    }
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
    jbyteArray curveRgbaBytes,
    jfloatArray baseLutRgbArray,
    jint baseLutSize,
    jint outLutSize
) {
    if (outLutSize < 2 || outLutSize > 65) return nullptr;

    seelut::BasicGradeParams params{};
    populateParams(env, basicArray, wheelsArray, hslArray, curveRgbaBytes, params);

    const float* basePtr = nullptr;
    jfloat* lockedBase = nullptr;
    if (baseLutRgbArray != nullptr && baseLutSize >= 2) {
        jsize len = env->GetArrayLength(baseLutRgbArray);
        if (len >= baseLutSize * baseLutSize * baseLutSize * 3) {
            lockedBase = env->GetFloatArrayElements(baseLutRgbArray, nullptr);
            basePtr = lockedBase;
        }
    }

    const int outCount = outLutSize * outLutSize * outLutSize * 3;
    std::vector<float> baked(static_cast<size_t>(outCount), 0.0f);
    seelut::bakeGradeToLut3D(params, basePtr, baseLutSize, outLutSize, baked.data());

    if (lockedBase != nullptr) {
        env->ReleaseFloatArrayElements(baseLutRgbArray, lockedBase, JNI_ABORT);
    }

    jfloatArray result = env->NewFloatArray(outCount);
    if (result != nullptr) {
        env->SetFloatArrayRegion(result, 0, outCount, baked.data());
    }
    return result;
}

}  // extern "C"
