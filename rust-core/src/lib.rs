#![allow(non_snake_case, dead_code)]

pub mod color_core;

use std::ffi::c_void;
use color_core::{
    analyze_color_signature_flat, bake_lut3d_parallel, compute_scopes_flat,
    grade_rgba8_image_parallel, rasterize_draw_mask_rgba, BasicGradeParams,
};

type JniEnv = *const *const *const c_void;
type JObject = *mut c_void;
type JArray = *mut c_void;
type JByteArray = *mut c_void;
type JFloatArray = *mut c_void;
type JInt = i32;
type JSize = i32;

const JNI_ABORT: JInt = 2;

#[repr(C)]
#[derive(Default)]
struct AndroidBitmapInfo {
    width: u32,
    height: u32,
    stride: u32,
    format: i32,
    flags: u32,
}

const ANDROID_BITMAP_RESULT_SUCCESS: i32 = 0;
const ANDROID_BITMAP_FORMAT_RGBA_8888: i32 = 1;

#[cfg(all(target_os = "android", not(test)))]
#[link(name = "jnigraphics")]
extern "C" {
    fn AndroidBitmap_getInfo(env: JniEnv, jbitmap: JObject, info: *mut AndroidBitmapInfo) -> i32;
    fn AndroidBitmap_lockPixels(env: JniEnv, jbitmap: JObject, addr_ptr: *mut *mut c_void) -> i32;
    fn AndroidBitmap_unlockPixels(env: JniEnv, jbitmap: JObject) -> i32;
}

#[cfg(not(all(target_os = "android", not(test))))]
unsafe fn AndroidBitmap_getInfo(_env: JniEnv, _jbitmap: JObject, _info: *mut AndroidBitmapInfo) -> i32 {
    -1
}
#[cfg(not(all(target_os = "android", not(test))))]
unsafe fn AndroidBitmap_lockPixels(_env: JniEnv, _jbitmap: JObject, _addr_ptr: *mut *mut c_void) -> i32 {
    -1
}
#[cfg(not(all(target_os = "android", not(test))))]
unsafe fn AndroidBitmap_unlockPixels(_env: JniEnv, _jbitmap: JObject) -> i32 {
    -1
}

// Verified JNINativeInterface vtable indices (identical across NDK jni.h & OpenJDK jni.h)
const IDX_GET_ARRAY_LENGTH: usize = 171;
const IDX_NEW_BYTE_ARRAY: usize = 176;
const IDX_NEW_FLOAT_ARRAY: usize = 181;
const IDX_GET_BYTE_ARRAY_ELEMENTS: usize = 184;
const IDX_GET_FLOAT_ARRAY_ELEMENTS: usize = 189;
const IDX_RELEASE_BYTE_ARRAY_ELEMENTS: usize = 192;
const IDX_RELEASE_FLOAT_ARRAY_ELEMENTS: usize = 197;
const IDX_SET_BYTE_ARRAY_REGION: usize = 208;
const IDX_SET_FLOAT_ARRAY_REGION: usize = 213;

#[inline]
unsafe fn vtable_fn<F: Copy>(env: JniEnv, idx: usize) -> F {
    let table = *env;
    let ptr = *table.add(idx);
    std::mem::transmute_copy(&ptr)
}

unsafe fn jni_get_array_length(env: JniEnv, arr: JArray) -> JSize {
    let f: unsafe extern "C" fn(JniEnv, JArray) -> JSize = vtable_fn(env, IDX_GET_ARRAY_LENGTH);
    f(env, arr)
}

unsafe fn jni_new_byte_array(env: JniEnv, len: JSize) -> JByteArray {
    let f: unsafe extern "C" fn(JniEnv, JSize) -> JByteArray = vtable_fn(env, IDX_NEW_BYTE_ARRAY);
    f(env, len)
}

unsafe fn jni_new_float_array(env: JniEnv, len: JSize) -> JFloatArray {
    let f: unsafe extern "C" fn(JniEnv, JSize) -> JFloatArray = vtable_fn(env, IDX_NEW_FLOAT_ARRAY);
    f(env, len)
}

unsafe fn jni_get_byte_elements(env: JniEnv, arr: JByteArray) -> *mut i8 {
    let f: unsafe extern "C" fn(JniEnv, JByteArray, *mut u8) -> *mut i8 =
        vtable_fn(env, IDX_GET_BYTE_ARRAY_ELEMENTS);
    f(env, arr, std::ptr::null_mut())
}

unsafe fn jni_release_byte_elements(env: JniEnv, arr: JByteArray, ptr: *mut i8) {
    let f: unsafe extern "C" fn(JniEnv, JByteArray, *mut i8, JInt) =
        vtable_fn(env, IDX_RELEASE_BYTE_ARRAY_ELEMENTS);
    f(env, arr, ptr, JNI_ABORT);
}

unsafe fn jni_get_float_elements(env: JniEnv, arr: JFloatArray) -> *mut f32 {
    let f: unsafe extern "C" fn(JniEnv, JFloatArray, *mut u8) -> *mut f32 =
        vtable_fn(env, IDX_GET_FLOAT_ARRAY_ELEMENTS);
    f(env, arr, std::ptr::null_mut())
}

unsafe fn jni_release_float_elements(env: JniEnv, arr: JFloatArray, ptr: *mut f32) {
    let f: unsafe extern "C" fn(JniEnv, JFloatArray, *mut f32, JInt) =
        vtable_fn(env, IDX_RELEASE_FLOAT_ARRAY_ELEMENTS);
    f(env, arr, ptr, JNI_ABORT);
}

unsafe fn jni_set_byte_region(env: JniEnv, arr: JByteArray, start: JSize, len: JSize, buf: *const i8) {
    let f: unsafe extern "C" fn(JniEnv, JByteArray, JSize, JSize, *const i8) =
        vtable_fn(env, IDX_SET_BYTE_ARRAY_REGION);
    f(env, arr, start, len, buf);
}

unsafe fn jni_set_float_region(env: JniEnv, arr: JFloatArray, start: JSize, len: JSize, buf: *const f32) {
    let f: unsafe extern "C" fn(JniEnv, JFloatArray, JSize, JSize, *const f32) =
        vtable_fn(env, IDX_SET_FLOAT_ARRAY_REGION);
    f(env, arr, start, len, buf);
}

unsafe fn copy_float_slice<F: FnOnce(&[f32])>(env: JniEnv, arr: JFloatArray, f: F) {
    if arr.is_null() {
        return;
    }
    let len = jni_get_array_length(env, arr).max(0) as usize;
    if len == 0 {
        return;
    }
    let ptr = jni_get_float_elements(env, arr);
    if !ptr.is_null() {
        let slice = std::slice::from_raw_parts(ptr, len);
        f(slice);
        jni_release_float_elements(env, arr, ptr);
    }
}

unsafe fn populate_params(
    env: JniEnv,
    basic_arr: JFloatArray,
    wheels_arr: JFloatArray,
    hsl_arr: JFloatArray,
    extra_arr: JFloatArray,
    curve_arr: JByteArray,
) -> BasicGradeParams {
    let mut params = BasicGradeParams::default();

    copy_float_slice(env, basic_arr, |p| {
        if p.len() >= 13 {
            params.exposure = p[0];
            params.brightness = p[1];
            params.contrast = p[2];
            params.highlights = p[3];
            params.shadows = p[4];
            params.whites = p[5];
            params.blacks = p[6];
            params.temperature = p[7];
            params.tint = p[8];
            params.saturation = p[9];
            params.vibrance = p[10];
            params.fade = p[11];
            params.lut_intensity = p[12];
        }
    });

    copy_float_slice(env, wheels_arr, |p| {
        if p.len() >= 16 {
            for i in 0..4 {
                params.lift[i] = p[i];
                params.gamma[i] = p[4 + i];
                params.gain[i] = p[8 + i];
                params.offset[i] = p[12 + i];
            }
        }
    });

    copy_float_slice(env, hsl_arr, |p| {
        if p.len() >= 24 {
            for i in 0..8 {
                params.hsl_hue[i] = p[i * 3];
                params.hsl_sat[i] = p[i * 3 + 1];
                params.hsl_lum[i] = p[i * 3 + 2];
            }
        }
    });

    copy_float_slice(env, extra_arr, |p| {
        if p.len() >= 130 {
            params.input_color_space = p[0] as i32;
            params.output_color_space = p[1] as i32;
            params.tone_map_mode = p[2] as i32;
            params.lum_mix = p[3];
            for i in 0..4 {
                params.tone_shadow[i] = p[4 + i];
                params.tone_midtone[i] = p[8 + i];
                params.tone_highlight[i] = p[12 + i];
                params.cg_shadow[i] = p[18 + i];
                params.cg_midtone[i] = p[22 + i];
                params.cg_highlight[i] = p[26 + i];
                params.cg_global[i] = p[30 + i];
            }
            params.tone_low_range = p[16];
            params.tone_high_range = p[17];
            params.cg_shadow_on = p[34] as i32;
            params.cg_midtone_on = p[35] as i32;
            params.cg_highlight_on = p[36] as i32;
            params.cg_global_on = p[37] as i32;
            params.cg_blending = p[38];

            params.range_shadow_contrast = p[39];
            params.range_mid_contrast = p[40];
            params.range_high_contrast = p[41];
            params.range_shadow_sat = p[42];
            params.range_high_sat = p[43];
            params.range_pivot = p[44];

            params.channel_mix.copy_from_slice(&p[45..57]);
            params.channel_mono = p[57] as i32;
            params.channel_preserve_lum = p[58] as i32;

            params.sep_cyan_red = p[59];
            params.sep_magenta_green = p[60];
            params.sep_yellow_blue = p[61];
            params.sep_spread = p[62];

            params.color_lum.copy_from_slice(&p[63..71]);

            params.film_blend = p[71];
            params.film_stock = p[72] as i32;
            params.film_print = p[73] as i32;
            params.film_scene_light = p[74] as i32;
            params.film_filter = p[75] as i32;
            params.film_roll_off = p[76];
            params.film_toe = p[77];
            params.film_warmth = p[78];
            params.film_contrast = p[79];

            params.super8_amount = p[80];
            params.super8_emulsion = p[81] as i32;

            params.film_density = p[82];
            params.film_density_deep = p[83];
            params.film_density_roll_off = p[84];
            params.film_density_toe = p[85];

            params.film_sat_intensity = p[86];
            params.film_sat_blend = p[87];
            params.film_sat_softness = p[88];
            params.film_sat_midpoint = p[89];

            params.dir_strength = p[90];
            params.dir_color_contrast = p[91];
            params.dir_warm_cool = p[92];

            for i in 0..6 {
                params.tetra_hue[i] = p[93 + i];
                params.tetra_sat[i] = p[99 + i];
            }

            params.split_shadow_hue = p[105];
            params.split_shadow_sat = p[106];
            params.split_high_hue = p[107];
            params.split_high_sat = p[108];
            params.split_balance = p[109];

            params.bleach_amount = p[110];
            params.bleach_contrast = p[111];
            params.bleach_desat = p[112];
            params.bleach_highlight_protect = p[113];

            params.saturate_amount = p[114];
            params.saturate_skin_protect = p[115];
            params.saturate_shadow_sat = p[116];

            params.three_strip_strength = p[117];
            params.three_strip_red_cyan = p[118];
            params.three_strip_green_magenta = p[119];
            params.three_strip_warmth = p[120];

            params.foliage_shift = p[121];
            params.foliage_richness = p[122];
            params.foliage_warmth = p[123];
            params.foliage_lum = p[124];

            params.print_density = p[125];
            params.print_black_point = p[126];
            params.print_roll_off = p[127];
            params.print_contrast = p[128];

            params.lut2_intensity = p[129];
        }
    });

    if !curve_arr.is_null() {
        let len = jni_get_array_length(env, curve_arr).max(0) as usize;
        let ptr = jni_get_byte_elements(env, curve_arr);
        if !ptr.is_null() {
            let bytes = std::slice::from_raw_parts(ptr as *const u8, len);
            if len >= 256 * 4 {
                for i in 0..256 {
                    params.curve_r[i] = bytes[i * 4] as f32 / 255.0;
                    params.curve_g[i] = bytes[i * 4 + 1] as f32 / 255.0;
                    params.curve_b[i] = bytes[i * 4 + 2] as f32 / 255.0;
                    params.curve_master[i] = bytes[i * 4 + 3] as f32 / 255.0;
                }
            }
            if len >= 256 * 8 {
                let off = 256 * 4;
                for i in 0..256 {
                    params.curve_hue_vs_hue[i] = bytes[off + i * 4] as f32 / 255.0;
                    params.curve_hue_vs_sat[i] = bytes[off + i * 4 + 1] as f32 / 255.0;
                    params.curve_hue_vs_lum[i] = bytes[off + i * 4 + 2] as f32 / 255.0;
                    params.curve_lum_vs_sat[i] = bytes[off + i * 4 + 3] as f32 / 255.0;
                }
            }
            jni_release_byte_elements(env, curve_arr, ptr);
        }
    }

    params
}

unsafe fn lock_lut(env: JniEnv, arr: JFloatArray, size: i32) -> Option<(*mut f32, usize)> {
    if arr.is_null() || size < 2 {
        return None;
    }
    let sz = size as usize;
    let needed = sz.checked_mul(sz)?.checked_mul(sz)?.checked_mul(3)?;
    let len = jni_get_array_length(env, arr).max(0) as usize;
    if len < needed {
        return None;
    }
    let ptr = jni_get_float_elements(env, arr);
    if ptr.is_null() {
        None
    } else {
        Some((ptr, needed))
    }
}

#[no_mangle]
pub unsafe extern "C" fn Java_com_seelut_app_color_NativeColorBridge_nativeGradeBitmap(
    env: JniEnv,
    _thiz: JObject,
    src_bitmap: JObject,
    dst_bitmap: JObject,
    basic_array: JFloatArray,
    wheels_array: JFloatArray,
    hsl_array: JFloatArray,
    extra_array: JFloatArray,
    curve_rgba_bytes: JByteArray,
    lut_rgb_array: JFloatArray,
    lut_size: JInt,
    lut2_rgb_array: JFloatArray,
    lut2_size: JInt,
) -> JInt {
    if env.is_null() || src_bitmap.is_null() || dst_bitmap.is_null() {
        return -1;
    }
    let mut src_info = AndroidBitmapInfo::default();
    let mut dst_info = AndroidBitmapInfo::default();
    if AndroidBitmap_getInfo(env, src_bitmap, &mut src_info) != ANDROID_BITMAP_RESULT_SUCCESS {
        return -2;
    }
    if AndroidBitmap_getInfo(env, dst_bitmap, &mut dst_info) != ANDROID_BITMAP_RESULT_SUCCESS {
        return -3;
    }
    if src_info.format != ANDROID_BITMAP_FORMAT_RGBA_8888
        || dst_info.format != ANDROID_BITMAP_FORMAT_RGBA_8888
        || src_info.width != dst_info.width
        || src_info.height != dst_info.height
        || src_info.width == 0
        || src_info.height == 0
    {
        return -4;
    }

    let mut src_pixels: *mut c_void = std::ptr::null_mut();
    let mut dst_pixels: *mut c_void = std::ptr::null_mut();
    if AndroidBitmap_lockPixels(env, src_bitmap, &mut src_pixels) != ANDROID_BITMAP_RESULT_SUCCESS || src_pixels.is_null() {
        return -5;
    }
    if AndroidBitmap_lockPixels(env, dst_bitmap, &mut dst_pixels) != ANDROID_BITMAP_RESULT_SUCCESS || dst_pixels.is_null() {
        AndroidBitmap_unlockPixels(env, src_bitmap);
        return -6;
    }

    let params = populate_params(env, basic_array, wheels_array, hsl_array, extra_array, curve_rgba_bytes);
    let lut1 = lock_lut(env, lut_rgb_array, lut_size);
    let lut2 = lock_lut(env, lut2_rgb_array, lut2_size);

    let l1_slice = lut1.map(|(p, n)| std::slice::from_raw_parts(p, n));
    let l2_slice = lut2.map(|(p, n)| std::slice::from_raw_parts(p, n));

    let src_len = src_info.height as usize * src_info.stride as usize;
    let dst_len = dst_info.height as usize * dst_info.stride as usize;
    let src_bytes = std::slice::from_raw_parts(src_pixels as *const u8, src_len);
    let dst_bytes = std::slice::from_raw_parts_mut(dst_pixels as *mut u8, dst_len);

    grade_rgba8_image_parallel(
        src_bytes,
        dst_bytes,
        src_info.width as usize,
        src_info.height as usize,
        src_info.stride as usize,
        dst_info.stride as usize,
        &params,
        l1_slice,
        lut_size.max(0) as usize,
        l2_slice,
        lut2_size.max(0) as usize,
    );

    if let Some((p, _)) = lut2 {
        jni_release_float_elements(env, lut2_rgb_array, p);
    }
    if let Some((p, _)) = lut1 {
        jni_release_float_elements(env, lut_rgb_array, p);
    }
    AndroidBitmap_unlockPixels(env, dst_bitmap);
    AndroidBitmap_unlockPixels(env, src_bitmap);
    0
}

#[no_mangle]
pub unsafe extern "C" fn Java_com_seelut_app_color_NativeColorBridge_nativeBakeLut3D(
    env: JniEnv,
    _thiz: JObject,
    basic_array: JFloatArray,
    wheels_array: JFloatArray,
    hsl_array: JFloatArray,
    extra_array: JFloatArray,
    curve_rgba_bytes: JByteArray,
    base_lut_rgb_array: JFloatArray,
    base_lut_size: JInt,
    lut2_rgb_array: JFloatArray,
    lut2_size: JInt,
    out_lut_size: JInt,
) -> JFloatArray {
    if env.is_null() || out_lut_size < 2 || out_lut_size > 65 {
        return std::ptr::null_mut();
    }
    let params = populate_params(env, basic_array, wheels_array, hsl_array, extra_array, curve_rgba_bytes);
    let base_lut = lock_lut(env, base_lut_rgb_array, base_lut_size);
    let lut2 = lock_lut(env, lut2_rgb_array, lut2_size);

    let out_sz = out_lut_size as usize;
    let out_count = out_sz * out_sz * out_sz * 3;
    let mut baked = vec![0.0f32; out_count];
    bake_lut3d_parallel(
        &params,
        base_lut.map(|(p, n)| std::slice::from_raw_parts(p, n)),
        base_lut_size.max(0) as usize,
        out_sz,
        &mut baked,
        lut2.map(|(p, n)| std::slice::from_raw_parts(p, n)),
        lut2_size.max(0) as usize,
    );

    if let Some((p, _)) = lut2 {
        jni_release_float_elements(env, lut2_rgb_array, p);
    }
    if let Some((p, _)) = base_lut {
        jni_release_float_elements(env, base_lut_rgb_array, p);
    }

    let res = jni_new_float_array(env, out_count as JSize);
    if !res.is_null() {
        jni_set_float_region(env, res, 0, out_count as JSize, baked.as_ptr());
    }
    res
}

#[no_mangle]
pub unsafe extern "C" fn Java_com_seelut_app_color_NativeColorBridge_nativeRasterizeDrawMask(
    env: JniEnv,
    _thiz: JObject,
    stroke_flat: JFloatArray,
    feather: f32,
    width: JInt,
    height: JInt,
) -> JByteArray {
    if env.is_null() || width <= 0 || height <= 0 {
        return std::ptr::null_mut();
    }
    let w = width as usize;
    let h = height as usize;
    let mut rgba = Vec::new();
    if !stroke_flat.is_null() {
        copy_float_slice(env, stroke_flat, |pts| {
            rgba = rasterize_draw_mask_rgba(pts, feather, w, h);
        });
    }
    if rgba.is_empty() {
        rgba = vec![0u8; w * h * 4];
    }
    let out = jni_new_byte_array(env, rgba.len() as JSize);
    if !out.is_null() {
        jni_set_byte_region(env, out, 0, rgba.len() as JSize, rgba.as_ptr() as *const i8);
    }
    out
}

#[no_mangle]
pub unsafe extern "C" fn Java_com_seelut_app_color_NativeColorBridge_nativeComputeScopes(
    env: JniEnv,
    _thiz: JObject,
    rgba_bytes: JByteArray,
    width: JInt,
    height: JInt,
) -> JFloatArray {
    if env.is_null() || rgba_bytes.is_null() || width <= 0 || height <= 0 {
        return std::ptr::null_mut();
    }
    let len = jni_get_array_length(env, rgba_bytes).max(0) as usize;
    let ptr = jni_get_byte_elements(env, rgba_bytes);
    if ptr.is_null() {
        return std::ptr::null_mut();
    }
    let slice = std::slice::from_raw_parts(ptr as *const u8, len);
    let scopes = compute_scopes_flat(slice, width as usize, height as usize);
    jni_release_byte_elements(env, rgba_bytes, ptr);

    let out = jni_new_float_array(env, scopes.len() as JSize);
    if !out.is_null() {
        jni_set_float_region(env, out, 0, scopes.len() as JSize, scopes.as_ptr());
    }
    out
}

#[no_mangle]
pub unsafe extern "C" fn Java_com_seelut_app_color_NativeColorBridge_nativeAnalyzeColorSignature(
    env: JniEnv,
    _thiz: JObject,
    rgba_bytes: JByteArray,
    width: JInt,
    height: JInt,
) -> JFloatArray {
    if env.is_null() || rgba_bytes.is_null() || width <= 0 || height <= 0 {
        return std::ptr::null_mut();
    }
    let len = jni_get_array_length(env, rgba_bytes).max(0) as usize;
    let ptr = jni_get_byte_elements(env, rgba_bytes);
    if ptr.is_null() {
        return std::ptr::null_mut();
    }
    let slice = std::slice::from_raw_parts(ptr as *const u8, len);
    let sig = analyze_color_signature_flat(slice, width as usize, height as usize);
    jni_release_byte_elements(env, rgba_bytes, ptr);

    let out = jni_new_float_array(env, sig.len() as JSize);
    if !out.is_null() {
        jni_set_float_region(env, out, 0, sig.len() as JSize, sig.as_ptr());
    }
    out
}
