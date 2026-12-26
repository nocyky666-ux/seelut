//! High-performance multi-core Rust color grading, 3D LUT baking, smooth capsule-SDF
//! draw-mask rasterizer, and scopes computation engine for See LUT.

use std::thread;

pub const BAND_CENTERS: [f32; 8] = [
    0.0 / 360.0,
    30.0 / 360.0,
    60.0 / 360.0,
    120.0 / 360.0,
    180.0 / 360.0,
    240.0 / 360.0,
    275.0 / 360.0,
    320.0 / 360.0,
];

pub const BAND_WIDTHS: [f32; 8] = [
    35.0 / 360.0,
    30.0 / 360.0,
    40.0 / 360.0,
    55.0 / 360.0,
    55.0 / 360.0,
    45.0 / 360.0,
    40.0 / 360.0,
    40.0 / 360.0,
];

#[derive(Clone)]
pub struct BasicGradeParams {
    pub exposure: f32,
    pub brightness: f32,
    pub contrast: f32,
    pub highlights: f32,
    pub shadows: f32,
    pub whites: f32,
    pub blacks: f32,
    pub temperature: f32,
    pub tint: f32,
    pub saturation: f32,
    pub vibrance: f32,
    pub fade: f32,
    pub lut_intensity: f32,

    pub lift: [f32; 4],
    pub gamma: [f32; 4],
    pub gain: [f32; 4],
    pub offset: [f32; 4],
    pub lum_mix: f32,

    pub tone_shadow: [f32; 4],
    pub tone_midtone: [f32; 4],
    pub tone_highlight: [f32; 4],
    pub tone_low_range: f32,
    pub tone_high_range: f32,

    pub cg_shadow: [f32; 4],
    pub cg_midtone: [f32; 4],
    pub cg_highlight: [f32; 4],
    pub cg_global: [f32; 4],
    pub cg_shadow_on: i32,
    pub cg_midtone_on: i32,
    pub cg_highlight_on: i32,
    pub cg_global_on: i32,
    pub cg_blending: f32,

    pub range_shadow_contrast: f32,
    pub range_mid_contrast: f32,
    pub range_high_contrast: f32,
    pub range_shadow_sat: f32,
    pub range_high_sat: f32,
    pub range_pivot: f32,

    pub input_color_space: i32,
    pub output_color_space: i32,
    pub tone_map_mode: i32,

    pub channel_mix: [f32; 12],
    pub channel_mono: i32,
    pub channel_preserve_lum: i32,

    pub sep_cyan_red: f32,
    pub sep_magenta_green: f32,
    pub sep_yellow_blue: f32,
    pub sep_spread: f32,

    pub hsl_hue: [f32; 8],
    pub hsl_sat: [f32; 8],
    pub hsl_lum: [f32; 8],
    pub color_lum: [f32; 8],

    pub film_blend: f32,
    pub film_stock: i32,
    pub film_print: i32,
    pub film_scene_light: i32,
    pub film_filter: i32,
    pub film_roll_off: f32,
    pub film_toe: f32,
    pub film_warmth: f32,
    pub film_contrast: f32,

    pub super8_amount: f32,
    pub super8_emulsion: i32,

    pub film_density: f32,
    pub film_density_deep: f32,
    pub film_density_roll_off: f32,
    pub film_density_toe: f32,

    pub film_sat_intensity: f32,
    pub film_sat_blend: f32,
    pub film_sat_softness: f32,
    pub film_sat_midpoint: f32,

    pub dir_strength: f32,
    pub dir_color_contrast: f32,
    pub dir_warm_cool: f32,

    pub tetra_hue: [f32; 6],
    pub tetra_sat: [f32; 6],

    pub split_shadow_hue: f32,
    pub split_shadow_sat: f32,
    pub split_high_hue: f32,
    pub split_high_sat: f32,
    pub split_balance: f32,

    pub bleach_amount: f32,
    pub bleach_contrast: f32,
    pub bleach_desat: f32,
    pub bleach_highlight_protect: f32,

    pub saturate_amount: f32,
    pub saturate_skin_protect: f32,
    pub saturate_shadow_sat: f32,

    pub three_strip_strength: f32,
    pub three_strip_red_cyan: f32,
    pub three_strip_green_magenta: f32,
    pub three_strip_warmth: f32,

    pub foliage_shift: f32,
    pub foliage_richness: f32,
    pub foliage_warmth: f32,
    pub foliage_lum: f32,

    pub print_density: f32,
    pub print_black_point: f32,
    pub print_roll_off: f32,
    pub print_contrast: f32,

    pub lut2_intensity: f32,

    pub curve_r: [f32; 256],
    pub curve_g: [f32; 256],
    pub curve_b: [f32; 256],
    pub curve_master: [f32; 256],

    pub curve_hue_vs_hue: [f32; 256],
    pub curve_hue_vs_sat: [f32; 256],
    pub curve_hue_vs_lum: [f32; 256],
    pub curve_lum_vs_sat: [f32; 256],
}

impl Default for BasicGradeParams {
    fn default() -> Self {
        let mut curve_id = [0.0f32; 256];
        for (i, slot) in curve_id.iter_mut().enumerate() {
            *slot = i as f32 / 255.0;
        }
        Self {
            exposure: 0.0,
            brightness: 0.0,
            contrast: 0.0,
            highlights: 0.0,
            shadows: 0.0,
            whites: 0.0,
            blacks: 0.0,
            temperature: 0.0,
            tint: 0.0,
            saturation: 0.0,
            vibrance: 0.0,
            fade: 0.0,
            lut_intensity: 1.0,
            lift: [0.0; 4],
            gamma: [0.0; 4],
            gain: [0.0; 4],
            offset: [0.0; 4],
            lum_mix: 1.0,
            tone_shadow: [0.0; 4],
            tone_midtone: [0.0; 4],
            tone_highlight: [0.0; 4],
            tone_low_range: 0.333,
            tone_high_range: 0.550,
            cg_shadow: [0.0; 4],
            cg_midtone: [0.0; 4],
            cg_highlight: [0.0; 4],
            cg_global: [0.0; 4],
            cg_shadow_on: 1,
            cg_midtone_on: 1,
            cg_highlight_on: 1,
            cg_global_on: 1,
            cg_blending: 0.60,
            range_shadow_contrast: 0.0,
            range_mid_contrast: 0.0,
            range_high_contrast: 0.0,
            range_shadow_sat: 0.0,
            range_high_sat: 0.0,
            range_pivot: 0.0,
            input_color_space: 0,
            output_color_space: 0,
            tone_map_mode: 0,
            channel_mix: [
                1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0,
            ],
            channel_mono: 0,
            channel_preserve_lum: 1,
            sep_cyan_red: 0.0,
            sep_magenta_green: 0.0,
            sep_yellow_blue: 0.0,
            sep_spread: 0.0,
            hsl_hue: [0.0; 8],
            hsl_sat: [0.0; 8],
            hsl_lum: [0.0; 8],
            color_lum: [0.0; 8],
            film_blend: 0.0,
            film_stock: 0,
            film_print: 0,
            film_scene_light: 0,
            film_filter: 0,
            film_roll_off: 0.25,
            film_toe: 0.05,
            film_warmth: 0.0,
            film_contrast: 0.10,
            super8_amount: 0.0,
            super8_emulsion: 0,
            film_density: 0.0,
            film_density_deep: 0.0,
            film_density_roll_off: 0.0,
            film_density_toe: 0.0,
            film_sat_intensity: 0.0,
            film_sat_blend: 1.0,
            film_sat_softness: 0.5,
            film_sat_midpoint: 0.5,
            dir_strength: 0.0,
            dir_color_contrast: 0.0,
            dir_warm_cool: 0.0,
            tetra_hue: [0.0; 6],
            tetra_sat: [0.0; 6],
            split_shadow_hue: 210.0,
            split_shadow_sat: 0.0,
            split_high_hue: 40.0,
            split_high_sat: 0.0,
            split_balance: 0.0,
            bleach_amount: 0.0,
            bleach_contrast: 0.35,
            bleach_desat: 0.55,
            bleach_highlight_protect: 0.4,
            saturate_amount: 0.0,
            saturate_skin_protect: 0.5,
            saturate_shadow_sat: 0.0,
            three_strip_strength: 0.0,
            three_strip_red_cyan: 0.0,
            three_strip_green_magenta: 0.0,
            three_strip_warmth: 0.0,
            foliage_shift: 0.0,
            foliage_richness: 0.0,
            foliage_warmth: 0.0,
            foliage_lum: 0.0,
            print_density: 0.0,
            print_black_point: 0.0,
            print_roll_off: 0.0,
            print_contrast: 0.0,
            lut2_intensity: 0.0,
            curve_r: curve_id,
            curve_g: curve_id,
            curve_b: curve_id,
            curve_master: curve_id,
            curve_hue_vs_hue: [0.5; 256],
            curve_hue_vs_sat: [0.5; 256],
            curve_hue_vs_lum: [0.5; 256],
            curve_lum_vs_sat: [0.5; 256],
        }
    }
}

#[inline(always)]
fn clampf(v: f32, lo: f32, hi: f32) -> f32 {
    v.clamp(lo, hi)
}

#[inline(always)]
fn smoothstepf(e0: f32, e1: f32, x: f32) -> f32 {
    let denom = e1 - e0;
    if denom.abs() < 1e-7 {
        return if x >= e1 { 1.0 } else { 0.0 };
    }
    let t = clampf((x - e0) / denom, 0.0, 1.0);
    t * t * (3.0 - 2.0 * t)
}

/// C2-continuous quintic Hermite falloff for ultra-smooth mask transitions with zero banding.
#[inline(always)]
pub fn smootherstepf(e0: f32, e1: f32, x: f32) -> f32 {
    let denom = e1 - e0;
    if denom.abs() < 1e-7 {
        return if x >= e1 { 1.0 } else { 0.0 };
    }
    let t = clampf((x - e0) / denom, 0.0, 1.0);
    t * t * t * (t * (t * 6.0 - 15.0) + 10.0)
}

#[inline(always)]
fn rec709_luma(r: f32, g: f32, b: f32) -> f32 {
    0.2126 * r + 0.7152 * g + 0.0722 * b
}

#[inline(always)]
fn srgb_to_linear(c: f32) -> f32 {
    if c <= 0.04045 {
        c / 12.92
    } else {
        ((c + 0.055) / 1.055).powf(2.4)
    }
}

#[inline(always)]
fn linear_to_srgb(c: f32) -> f32 {
    if c <= 0.0 {
        return 0.0;
    }
    if c >= 1.0 {
        return 1.0;
    }
    if c <= 0.0031308 {
        c * 12.92
    } else {
        1.055 * c.powf(1.0 / 2.4) - 0.055
    }
}

#[inline(always)]
fn sample_curve(table: &[f32; 256], v: f32) -> f32 {
    let scaled = clampf(v, 0.0, 1.0) * 255.0;
    let i0 = (scaled as usize).min(255);
    let i1 = (i0 + 1).min(255);
    let frac = scaled - i0 as f32;
    table[i0] + (table[i1] - table[i0]) * frac
}

#[inline(always)]
fn rgb_to_hsl(r: f32, g: f32, b: f32) -> (f32, f32, f32) {
    let max_c = r.max(g.max(b));
    let min_c = r.min(g.min(b));
    let l = 0.5 * (max_c + min_c);
    let d = max_c - min_c;
    if d <= 1e-6 {
        return (0.0, 0.0, l);
    }
    let s = if l > 0.5 {
        d / (2.0 - max_c - min_c)
    } else {
        d / (max_c + min_c)
    };
    let h = if (max_c - r).abs() < 1e-7 {
        (g - b) / d + if g < b { 6.0 } else { 0.0 }
    } else if (max_c - g).abs() < 1e-7 {
        (b - r) / d + 2.0
    } else {
        (r - g) / d + 4.0
    };
    (h / 6.0, s, l)
}

#[inline(always)]
fn hue2rgb(p: f32, q: f32, mut t: f32) -> f32 {
    if t < 0.0 {
        t += 1.0;
    }
    if t > 1.0 {
        t -= 1.0;
    }
    if t < 1.0 / 6.0 {
        p + (q - p) * 6.0 * t
    } else if t < 0.5 {
        q
    } else if t < 2.0 / 3.0 {
        p + (q - p) * (2.0 / 3.0 - t) * 6.0
    } else {
        p
    }
}

#[inline(always)]
fn hsl_to_rgb(h: f32, s: f32, l: f32) -> (f32, f32, f32) {
    if s <= 1e-6 {
        return (l, l, l);
    }
    let q = if l < 0.5 {
        l * (1.0 + s)
    } else {
        l + s - l * s
    };
    let p = 2.0 * l - q;
    (
        hue2rgb(p, q, h + 1.0 / 3.0),
        hue2rgb(p, q, h),
        hue2rgb(p, q, h - 1.0 / 3.0),
    )
}

#[inline(always)]
fn wrap_hue_diff(a: f32, b: f32) -> f32 {
    let d = (a - b).abs();
    d.min(1.0 - d)
}

#[inline(always)]
fn log_to_lin_cineon(v: f32, toe: f32, slope: f32) -> f32 {
    let x = clampf(v, 0.0, 1.0);
    let cut = ((x - 0.386) / 0.145).exp() - 0.01;
    (cut * 0.18 + toe * x / slope).max(0.0)
}

fn input_cst_to_linear_rec709(space: i32, r: &mut f32, g: &mut f32, b: &mut f32) {
    match space {
        1 => {
            *r = log_to_lin_cineon(*r, 0.10, 5.2);
            *g = log_to_lin_cineon(*g, 0.10, 5.2);
            *b = log_to_lin_cineon(*b, 0.10, 5.2);
        }
        2 => {
            let lr = log_to_lin_cineon(*r, 0.08, 5.2);
            let lg = log_to_lin_cineon(*g, 0.08, 5.2);
            let lb = log_to_lin_cineon(*b, 0.08, 5.2);
            *r = clampf(1.18 * lr - 0.12 * lg - 0.06 * lb, 0.0, 16.0);
            *g = clampf(-0.04 * lr + 1.10 * lg - 0.06 * lb, 0.0, 16.0);
            *b = clampf(-0.02 * lr - 0.10 * lg + 1.12 * lb, 0.0, 16.0);
        }
        3 => {
            *r = clampf(*r, 0.0, 1.0).powf(2.15) * 1.18;
            *g = clampf(*g, 0.0, 1.0).powf(2.15) * 1.18;
            *b = clampf(*b, 0.0, 1.0).powf(2.15) * 1.18;
        }
        4 => {
            let inv_hlg = |e: f32| {
                const A: f32 = 0.17883277;
                const B_C: f32 = 0.28466892;
                const C: f32 = 0.55991073;
                if e <= 0.5 {
                    e * e / 3.0
                } else {
                    (((e - C) / A).exp() + B_C) / 12.0
                }
            };
            *r = inv_hlg(*r);
            *g = inv_hlg(*g);
            *b = inv_hlg(*b);
        }
        5 => {
            let inv_pq = |n: f32| {
                const M1: f32 = 0.1593017578125;
                const M2: f32 = 78.84375;
                const C1: f32 = 0.8359375;
                const C2: f32 = 18.8515625;
                const C3: f32 = 18.6875;
                let p = clampf(n, 0.0, 1.0).powf(1.0 / M2);
                let num = (p - C1).max(0.0);
                let den = (C2 - C3 * p).max(1e-5);
                (num / den).powf(1.0 / M1) * 12.0
            };
            *r = inv_pq(*r);
            *g = inv_pq(*g);
            *b = inv_pq(*b);
        }
        6 => {
            let inv_acct = |v: f32| {
                if v <= 0.155251 {
                    (v - 0.0729055) / 10.5402
                } else {
                    (v * 17.52 - 9.72).exp2()
                }
            };
            *r = inv_acct(*r).max(0.0);
            *g = inv_acct(*g).max(0.0);
            *b = inv_acct(*b).max(0.0);
        }
        7 => {}
        _ => {
            *r = srgb_to_linear(*r);
            *g = srgb_to_linear(*g);
            *b = srgb_to_linear(*b);
        }
    }
}

fn apply_tone_map_linear(mode: i32, r: &mut f32, g: &mut f32, b: &mut f32) {
    match mode {
        0 => {
            if *r > 1.0 || *g > 1.0 || *b > 1.0 {
                let roll = |v: f32| {
                    if v <= 0.85 {
                        v.max(0.0)
                    } else {
                        let over = v - 0.85;
                        0.85 + (0.15 * over) / (0.15 + over)
                    }
                };
                *r = clampf(roll(*r), 0.0, 1.0);
                *g = clampf(roll(*g), 0.0, 1.0);
                *b = clampf(roll(*b), 0.0, 1.0);
            }
        }
        1 => {
            *r /= 1.0 + *r;
            *g /= 1.0 + *g;
            *b /= 1.0 + *b;
        }
        2 => {
            let aces = |x: f32| {
                let x = x.max(0.0);
                clampf((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0)
            };
            *r = aces(*r);
            *g = aces(*g);
            *b = aces(*b);
        }
        _ => {
            let l = rec709_luma(*r, *g, *b);
            if l > 0.72 {
                let new_l = 0.72 + (0.28 * (l - 0.72)) / (0.28 + (l - 0.72) * 0.9);
                let scale = new_l / l.max(1e-5);
                *r = clampf(*r * scale, 0.0, 1.0);
                *g = clampf(*g * scale, 0.0, 1.0);
                *b = clampf(*b * scale, 0.0, 1.0);
            }
        }
    }
}

fn output_cst_from_linear_rec709(space: i32, r: &mut f32, g: &mut f32, b: &mut f32) {
    match space {
        1 => {
            let pr = clampf(0.8225 * *r + 0.1774 * *g + 0.0001 * *b, 0.0, 1.0);
            let pg = clampf(0.0332 * *r + 0.9669 * *g - 0.0001 * *b, 0.0, 1.0);
            let pb = clampf(0.0171 * *r + 0.0724 * *g + 0.9105 * *b, 0.0, 1.0);
            *r = linear_to_srgb(pr);
            *g = linear_to_srgb(pg);
            *b = linear_to_srgb(pb);
        }
        2 => {
            let rr = clampf(0.6274 * *r + 0.3293 * *g + 0.0433 * *b, 0.0, 1.0);
            let gg = clampf(0.0691 * *r + 0.9195 * *g + 0.0114 * *b, 0.0, 1.0);
            let bb = clampf(0.0164 * *r + 0.0880 * *g + 0.8956 * *b, 0.0, 1.0);
            *r = linear_to_srgb(rr);
            *g = linear_to_srgb(gg);
            *b = linear_to_srgb(bb);
        }
        3 => {
            let acct = |x: f32| {
                if x <= 0.0078125 {
                    10.5402 * x + 0.0729055
                } else {
                    (x.max(1e-5).log2() + 9.72) / 17.52
                }
            };
            *r = clampf(acct(*r), 0.0, 1.0);
            *g = clampf(acct(*g), 0.0, 1.0);
            *b = clampf(acct(*b), 0.0, 1.0);
        }
        4 => {
            *r = clampf(*r, 0.0, 1.0).powf(1.0 / 2.4);
            *g = clampf(*g, 0.0, 1.0).powf(1.0 / 2.4);
            *b = clampf(*b, 0.0, 1.0).powf(1.0 / 2.4);
        }
        5 => {
            *r = clampf(*r, 0.0, 1.0);
            *g = clampf(*g, 0.0, 1.0);
            *b = clampf(*b, 0.0, 1.0);
        }
        _ => {
            *r = linear_to_srgb(*r);
            *g = linear_to_srgb(*g);
            *b = linear_to_srgb(*b);
        }
    }
}

#[inline(always)]
fn lum_mix_rgb(wheel: [f32; 4], lum_mix: f32) -> (f32, f32, f32) {
    let avg = (wheel[0] + wheel[1] + wheel[2]) / 3.0;
    let mix_weight = 1.0 - clampf(lum_mix, 0.0, 1.0);
    (
        (wheel[0] - avg * mix_weight) + wheel[3],
        (wheel[1] - avg * mix_weight) + wheel[3],
        (wheel[2] - avg * mix_weight) + wheel[3],
    )
}

fn apply_film_look_stage(p: &BasicGradeParams, col_r: &mut f32, col_g: &mut f32, col_b: &mut f32) {
    if p.film_blend <= 1e-5 {
        return;
    }
    let (mut br, mut bg, mut bb) = (*col_r, *col_g, *col_b);
    if p.film_scene_light == 1 {
        br *= 1.03;
        bb *= 0.96;
    } else if p.film_scene_light == 2 {
        br *= 0.94;
        bb *= 1.07;
    }

    match p.film_filter {
        1 => {
            br *= 1.06;
            bg *= 1.01;
            bb *= 0.91;
        }
        2 => {
            br *= 0.93;
            bb *= 1.08;
        }
        3 => {
            let l = rec709_luma(br, bg, bb);
            let mist = smoothstepf(0.55, 1.0, l) * 0.06;
            br += mist;
            bg += mist * 0.95;
            bb += mist * 0.88;
        }
        4 => {
            bb *= 0.85;
            br *= 1.02;
        }
        _ => {}
    }

    let warm = p.film_warmth * 0.08;
    match p.film_stock {
        0 => {
            br = clampf(br * 0.98 + 0.01 * (1.0 - br), 0.0, 1.0);
            bg = clampf(bg + 0.015 * (1.0 - bg), 0.0, 1.0);
            bb = clampf(bb * 1.02 + 0.028 * (1.0 - bb), 0.0, 1.0);
        }
        1 => {
            br = clampf(br * 1.03 + 0.015, 0.0, 1.0);
            bg = clampf(bg * 1.01 + 0.008, 0.0, 1.0);
            bb = clampf(bb * 0.97, 0.0, 1.0);
        }
        2 => {
            let l = rec709_luma(br, bg, bb);
            br = clampf(l + (br - l) * 1.14, 0.0, 1.0);
            bg = clampf(l + (bg - l) * 1.12, 0.0, 1.0);
            bb = clampf(l + (bb - l) * 1.10, 0.0, 1.0);
        }
        3 => {
            br = clampf(br * 1.02 + 0.018 * (1.0 - br), 0.0, 1.0);
            bg = clampf(bg * 1.01 + 0.012 * (1.0 - bg), 0.0, 1.0);
            bb = clampf(bb * 0.98 + 0.014 * (1.0 - bb), 0.0, 1.0);
        }
        4 => {
            let s_curve = |x: f32, str_v: f32| clampf(x + str_v * (x - 0.5) * x * (1.0 - x) * 4.0, 0.0, 1.0);
            br = s_curve(br, 0.24);
            bg = s_curve(bg, 0.24);
            bb = s_curve(bb, 0.22);
        }
        _ => {
            let m = clampf(0.28 * br + 0.58 * bg + 0.14 * bb, 0.0, 1.0);
            br = m;
            bg = m;
            bb = m;
        }
    }

    if p.film_print != 3 {
        let c_str = 0.14 + p.film_contrast * 0.30;
        let print_s = |x: f32| {
            let toe = p.film_toe * 0.12;
            let l = x * (1.0 - p.film_roll_off * 0.08);
            let sc = l + c_str * (l - 0.5) * l * (1.0 - l) * 3.8;
            clampf(toe + sc * (1.0 - toe), 0.0, 1.0)
        };
        br = print_s(clampf(br + warm, 0.0, 1.0));
        bg = print_s(bg);
        bb = print_s(clampf(bb - warm * 0.9, 0.0, 1.0));
        if p.film_print == 1 {
            br *= 1.02;
            bb *= 0.96;
        } else if p.film_print == 2 {
            bb *= 1.03;
            bg *= 0.99;
        }
    }

    let blend = clampf(p.film_blend, 0.0, 1.0);
    *col_r = clampf(*col_r + (br - *col_r) * blend, 0.0, 1.0);
    *col_g = clampf(*col_g + (bg - *col_g) * blend, 0.0, 1.0);
    *col_b = clampf(*col_b + (bb - *col_b) * blend, 0.0, 1.0);
}

#[inline]
pub fn sample_lut_3d(lut_rgb: &[f32], lut_size: usize, r: f32, g: f32, b: f32) -> (f32, f32, f32) {
    if lut_size < 2 || lut_rgb.len() < lut_size * lut_size * lut_size * 3 {
        return (r, g, b);
    }
    let scale = (lut_size - 1) as f32;
    let fr = clampf(r, 0.0, 1.0) * scale;
    let fg = clampf(g, 0.0, 1.0) * scale;
    let fb = clampf(b, 0.0, 1.0) * scale;

    let r0 = (fr as usize).min(lut_size - 2);
    let g0 = (fg as usize).min(lut_size - 2);
    let b0 = (fb as usize).min(lut_size - 2);
    let dr = fr - r0 as f32;
    let dg = fg - g0 as f32;
    let db = fb - b0 as f32;

    let n = lut_size;
    let fetch = |ri: usize, gi: usize, bi: usize, ch: usize| -> f32 {
        lut_rgb[((bi * n + gi) * n + ri) * 3 + ch]
    };

    let mut out = [0.0f32; 3];
    for ch in 0..3 {
        let c000 = fetch(r0, g0, b0, ch);
        let c100 = fetch(r0 + 1, g0, b0, ch);
        let c010 = fetch(r0, g0 + 1, b0, ch);
        let c110 = fetch(r0 + 1, g0 + 1, b0, ch);
        let c001 = fetch(r0, g0, b0 + 1, ch);
        let c101 = fetch(r0 + 1, g0, b0 + 1, ch);
        let c011 = fetch(r0, g0 + 1, b0 + 1, ch);
        let c111 = fetch(r0 + 1, g0 + 1, b0 + 1, ch);

        let c00 = c000 + (c100 - c000) * dr;
        let c10 = c010 + (c110 - c010) * dr;
        let c01 = c001 + (c101 - c001) * dr;
        let c11 = c011 + (c111 - c011) * dr;

        let c0 = c00 + (c10 - c00) * dg;
        let c1 = c01 + (c11 - c01) * dg;
        out[ch] = c0 + (c1 - c0) * db;
    }
    (out[0], out[1], out[2])
}

pub fn grade_pixel(
    r: f32,
    g: f32,
    b: f32,
    p: &BasicGradeParams,
    lut_rgb: Option<&[f32]>,
    lut_size: usize,
    lut2_rgb: Option<&[f32]>,
    lut2_size: usize,
) -> (f32, f32, f32) {
    let mut lr = r;
    let mut lg = g;
    let mut lb = b;
    let cst_used = p.input_color_space != 0 || p.output_color_space != 0 || p.tone_map_mode != 0;
    let lin_mod = p.exposure != 0.0 || p.temperature != 0.0 || p.tint != 0.0 || cst_used;

    let (mut col_r, mut col_g, mut col_b) = if lin_mod {
        input_cst_to_linear_rec709(p.input_color_space, &mut lr, &mut lg, &mut lb);
        if p.exposure != 0.0 {
            let ev_scale = p.exposure.exp2();
            lr *= ev_scale;
            lg *= ev_scale;
            lb *= ev_scale;
        }
        if p.temperature != 0.0 || p.tint != 0.0 {
            let t_warm = p.temperature * 0.22;
            let t_mag = p.tint * 0.16;
            lr *= (1.0 + t_warm + t_mag * 0.45).max(0.2);
            lg *= (1.0 - t_mag).max(0.2);
            lb *= (1.0 - t_warm + t_mag * 0.45).max(0.2);
        }
        apply_tone_map_linear(p.tone_map_mode, &mut lr, &mut lg, &mut lb);
        output_cst_from_linear_rec709(p.output_color_space, &mut lr, &mut lg, &mut lb);
        (clampf(lr, 0.0, 1.0), clampf(lg, 0.0, 1.0), clampf(lb, 0.0, 1.0))
    } else {
        (clampf(r, 0.0, 1.0), clampf(g, 0.0, 1.0), clampf(b, 0.0, 1.0))
    };

    if p.brightness != 0.0 {
        let bs = p.brightness * 0.25;
        col_r = clampf(col_r + bs, 0.0, 1.0);
        col_g = clampf(col_g + bs, 0.0, 1.0);
        col_b = clampf(col_b + bs, 0.0, 1.0);
    }
    if p.contrast != 0.0 {
        let cf = 1.0 + p.contrast * 0.85;
        col_r = clampf((col_r - 0.5) * cf + 0.5, 0.0, 1.0);
        col_g = clampf((col_g - 0.5) * cf + 0.5, 0.0, 1.0);
        col_b = clampf((col_b - 0.5) * cf + 0.5, 0.0, 1.0);
    }
    if p.highlights != 0.0 || p.shadows != 0.0 || p.whites != 0.0 || p.blacks != 0.0 {
        let luma = rec709_luma(col_r, col_g, col_b);
        let delta = p.shadows * 0.35 * (1.0 - smoothstepf(0.0, 0.55, luma))
            + p.highlights * 0.35 * smoothstepf(0.45, 1.0, luma)
            + p.blacks * 0.25 * (1.0 - smoothstepf(0.0, 0.25, luma))
            + p.whites * 0.25 * smoothstepf(0.75, 1.0, luma);
        col_r = clampf(col_r + delta, 0.0, 1.0);
        col_g = clampf(col_g + delta, 0.0, 1.0);
        col_b = clampf(col_b + delta, 0.0, 1.0);
    }
    if p.fade > 0.0 {
        let lift = p.fade * 0.16;
        col_r = lift + col_r * (1.0 - lift);
        col_g = lift + col_g * (1.0 - lift);
        col_b = lift + col_b * (1.0 - lift);
    }

    if p.gain.iter().any(|&v| v != 0.0) {
        let (dr, dg, db) = lum_mix_rgb(p.gain, p.lum_mix);
        col_r = clampf(col_r * (1.0 + dr * 0.65).max(0.05), 0.0, 1.0);
        col_g = clampf(col_g * (1.0 + dg * 0.65).max(0.05), 0.0, 1.0);
        col_b = clampf(col_b * (1.0 + db * 0.65).max(0.05), 0.0, 1.0);
    }
    if p.lift.iter().any(|&v| v != 0.0) {
        let (dr, dg, db) = lum_mix_rgb(p.lift, p.lum_mix);
        col_r = clampf(col_r + dr * 0.28 * (1.0 - col_r), 0.0, 1.0);
        col_g = clampf(col_g + dg * 0.28 * (1.0 - col_g), 0.0, 1.0);
        col_b = clampf(col_b + db * 0.28 * (1.0 - col_b), 0.0, 1.0);
    }
    if p.gamma.iter().any(|&v| v != 0.0) {
        let (dr, dg, db) = lum_mix_rgb(p.gamma, p.lum_mix);
        col_r = clampf(col_r.powf(1.0 / clampf(1.0 + dr * 0.85, 0.2, 4.0)), 0.0, 1.0);
        col_g = clampf(col_g.powf(1.0 / clampf(1.0 + dg * 0.85, 0.2, 4.0)), 0.0, 1.0);
        col_b = clampf(col_b.powf(1.0 / clampf(1.0 + db * 0.85, 0.2, 4.0)), 0.0, 1.0);
    }
    if p.offset.iter().any(|&v| v != 0.0) {
        let (dr, dg, db) = lum_mix_rgb(p.offset, p.lum_mix);
        col_r = clampf(col_r + dr * 0.25, 0.0, 1.0);
        col_g = clampf(col_g + dg * 0.25, 0.0, 1.0);
        col_b = clampf(col_b + db * 0.25, 0.0, 1.0);
    }

    if p.tone_shadow.iter().any(|&v| v != 0.0)
        || p.tone_midtone.iter().any(|&v| v != 0.0)
        || p.tone_highlight.iter().any(|&v| v != 0.0)
    {
        let y = rec709_luma(col_r, col_g, col_b);
        let low_e = clampf(p.tone_low_range, 0.05, 0.70);
        let high_e = clampf(p.tone_high_range, low_e + 0.05, 0.95);
        let w_sh = 1.0 - smoothstepf(0.0, low_e + 0.15, y);
        let w_hi = smoothstepf(high_e - 0.15, 1.0, y);
        let w_mid = clampf(1.0 - w_sh - w_hi, 0.0, 1.0);
        let d_r = (p.tone_shadow[0] + p.tone_shadow[3]) * w_sh
            + (p.tone_midtone[0] + p.tone_midtone[3]) * w_mid
            + (p.tone_highlight[0] + p.tone_highlight[3]) * w_hi;
        let d_g = (p.tone_shadow[1] + p.tone_shadow[3]) * w_sh
            + (p.tone_midtone[1] + p.tone_midtone[3]) * w_mid
            + (p.tone_highlight[1] + p.tone_highlight[3]) * w_hi;
        let d_b = (p.tone_shadow[2] + p.tone_shadow[3]) * w_sh
            + (p.tone_midtone[2] + p.tone_midtone[3]) * w_mid
            + (p.tone_highlight[2] + p.tone_highlight[3]) * w_hi;
        col_r = clampf(col_r + d_r * 0.25, 0.0, 1.0);
        col_g = clampf(col_g + d_g * 0.25, 0.0, 1.0);
        col_b = clampf(col_b + d_b * 0.25, 0.0, 1.0);
    }

    {
        let y = rec709_luma(col_r, col_g, col_b);
        let overlap = 0.15 + p.cg_blending * 0.35;
        let w_sh = if p.cg_shadow_on != 0 {
            1.0 - smoothstepf(0.15, 0.50 + overlap * 0.5, y)
        } else {
            0.0
        };
        let w_hi = if p.cg_highlight_on != 0 {
            smoothstepf(0.50 - overlap * 0.5, 0.85, y)
        } else {
            0.0
        };
        let w_mid = if p.cg_midtone_on != 0 {
            smoothstepf(0.0, overlap, y) * (1.0 - smoothstepf(1.0 - overlap, 1.0, y))
        } else {
            0.0
        };
        let w_gl = if p.cg_global_on != 0 { 1.0 } else { 0.0 };
        let d_r = p.cg_shadow[0] * w_sh
            + p.cg_midtone[0] * w_mid
            + p.cg_highlight[0] * w_hi
            + p.cg_global[0] * w_gl;
        let d_g = p.cg_shadow[1] * w_sh
            + p.cg_midtone[1] * w_mid
            + p.cg_highlight[1] * w_hi
            + p.cg_global[1] * w_gl;
        let d_b = p.cg_shadow[2] * w_sh
            + p.cg_midtone[2] * w_mid
            + p.cg_highlight[2] * w_hi
            + p.cg_global[2] * w_gl;
        if d_r != 0.0 || d_g != 0.0 || d_b != 0.0 {
            col_r = clampf(col_r + d_r * 0.24, 0.0, 1.0);
            col_g = clampf(col_g + d_g * 0.24, 0.0, 1.0);
            col_b = clampf(col_b + d_b * 0.24, 0.0, 1.0);
        }
    }

    if p.range_shadow_contrast != 0.0
        || p.range_mid_contrast != 0.0
        || p.range_high_contrast != 0.0
        || p.range_shadow_sat != 0.0
        || p.range_high_sat != 0.0
    {
        let y = rec709_luma(col_r, col_g, col_b);
        let piv = clampf(0.5 + p.range_pivot * 0.25, 0.2, 0.8);
        let w_sh = 1.0 - smoothstepf(0.0, piv, y);
        let w_hi = smoothstepf(piv, 1.0, y);
        let w_mid = clampf(1.0 - w_sh - w_hi, 0.0, 1.0);
        let c_mul = 1.0
            + w_sh * p.range_shadow_contrast * 0.6
            + w_mid * p.range_mid_contrast * 0.6
            + w_hi * p.range_high_contrast * 0.6;
        col_r = clampf((col_r - y) + piv + (y - piv) * c_mul, 0.0, 1.0);
        col_g = clampf((col_g - y) + piv + (y - piv) * c_mul, 0.0, 1.0);
        col_b = clampf((col_b - y) + piv + (y - piv) * c_mul, 0.0, 1.0);
        let ny = rec709_luma(col_r, col_g, col_b);
        let s_mul = (1.0 + w_sh * p.range_shadow_sat + w_hi * p.range_high_sat).max(0.0);
        col_r = clampf(ny + (col_r - ny) * s_mul, 0.0, 1.0);
        col_g = clampf(ny + (col_g - ny) * s_mul, 0.0, 1.0);
        col_b = clampf(ny + (col_b - ny) * s_mul, 0.0, 1.0);
    }

    {
        const ID_MIX: [f32; 12] = [1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0];
        let active_mix = p.channel_mono != 0
            || p.channel_mix
                .iter()
                .zip(ID_MIX.iter())
                .any(|(a, b)| (a - b).abs() > 1e-4);
        if active_mix {
            if p.channel_mono != 0 {
                let (mut wr, mut wg, mut wb) = (p.channel_mix[0], p.channel_mix[1], p.channel_mix[2]);
                let sum = wr + wg + wb;
                if p.channel_preserve_lum != 0 && sum.abs() > 1e-4 {
                    wr /= sum;
                    wg /= sum;
                    wb /= sum;
                }
                let m = clampf(col_r * wr + col_g * wg + col_b * wb + p.channel_mix[3], 0.0, 1.0);
                col_r = m;
                col_g = m;
                col_b = m;
            } else {
                let mut nr = p.channel_mix[0] * col_r
                    + p.channel_mix[1] * col_g
                    + p.channel_mix[2] * col_b
                    + p.channel_mix[3];
                let mut ng = p.channel_mix[4] * col_r
                    + p.channel_mix[5] * col_g
                    + p.channel_mix[6] * col_b
                    + p.channel_mix[7];
                let mut nb = p.channel_mix[8] * col_r
                    + p.channel_mix[9] * col_g
                    + p.channel_mix[10] * col_b
                    + p.channel_mix[11];
                if p.channel_preserve_lum != 0 {
                    let dy = rec709_luma(col_r, col_g, col_b) - rec709_luma(nr, ng, nb);
                    nr += dy;
                    ng += dy;
                    nb += dy;
                }
                col_r = clampf(nr, 0.0, 1.0);
                col_g = clampf(ng, 0.0, 1.0);
                col_b = clampf(nb, 0.0, 1.0);
            }
        }
    }

    if p.sep_cyan_red != 0.0 || p.sep_magenta_green != 0.0 || p.sep_yellow_blue != 0.0 {
        let cr = p.sep_cyan_red * 0.25;
        let mg = p.sep_magenta_green * 0.25;
        let yb = p.sep_yellow_blue * 0.25;
        let nr = col_r + cr * (col_r - 0.5 * (col_g + col_b));
        let ng = col_g + mg * (col_g - 0.5 * (col_r + col_b));
        let nb = col_b + yb * (col_b - 0.5 * (col_r + col_g));
        col_r = clampf(nr, 0.0, 1.0);
        col_g = clampf(ng, 0.0, 1.0);
        col_b = clampf(nb, 0.0, 1.0);
    }

    if p.saturation != 0.0 || p.vibrance != 0.0 {
        let luma = rec709_luma(col_r, col_g, col_b);
        let max_c = col_r.max(col_g.max(col_b));
        let min_c = col_r.min(col_g.min(col_b));
        let vib_w = 1.0 - clampf(max_c - min_c, 0.0, 1.0);
        let sat_f = (1.0 + p.saturation + p.vibrance * vib_w * 0.85).max(0.0);
        col_r = clampf(luma + (col_r - luma) * sat_f, 0.0, 1.0);
        col_g = clampf(luma + (col_g - luma) * sat_f, 0.0, 1.0);
        col_b = clampf(luma + (col_b - luma) * sat_f, 0.0, 1.0);
    }

    {
        let has_hsl = (0..8).any(|i| {
            p.hsl_hue[i] != 0.0 || p.hsl_sat[i] != 0.0 || p.hsl_lum[i] != 0.0 || p.color_lum[i] != 0.0
        });
        let has_tetra = (0..6).any(|i| p.tetra_hue[i] != 0.0 || p.tetra_sat[i] != 0.0);
        let has_foliage = p.foliage_shift != 0.0
            || p.foliage_richness != 0.0
            || p.foliage_warmth != 0.0
            || p.foliage_lum != 0.0;
        let has_sec = (0..256).step_by(4).any(|i| {
            (p.curve_hue_vs_hue[i] - 0.5).abs() > 0.005
                || (p.curve_hue_vs_sat[i] - 0.5).abs() > 0.005
                || (p.curve_hue_vs_lum[i] - 0.5).abs() > 0.005
                || (p.curve_lum_vs_sat[i] - 0.5).abs() > 0.005
        });

        if has_hsl || has_tetra || has_foliage || has_sec {
            let (mut h, mut s, mut l) = rgb_to_hsl(col_r, col_g, col_b);
            if s > 1e-4 {
                let mut dh = 0.0f32;
                let mut ds = 0.0f32;
                let mut dl = 0.0f32;
                for i in 0..8 {
                    let dist = wrap_hue_diff(h, BAND_CENTERS[i]);
                    let w = 1.0 - smoothstepf(0.0, BAND_WIDTHS[i], dist);
                    dh += w * p.hsl_hue[i];
                    ds += w * p.hsl_sat[i];
                    dl += w * (p.hsl_lum[i] - p.color_lum[i] * 0.45);
                }
                if has_tetra {
                    for i in 0..6 {
                        let dist = wrap_hue_diff(h, i as f32 / 6.0);
                        let w = 1.0 - smoothstepf(0.0, 60.0 / 360.0, dist);
                        dh += w * p.tetra_hue[i] * 0.6;
                        ds += w * p.tetra_sat[i] * 0.6;
                    }
                }
                if has_foliage {
                    let dist_f = wrap_hue_diff(h, 118.0 / 360.0);
                    let w_f = 1.0 - smoothstepf(0.0, 58.0 / 360.0, dist_f);
                    dh += w_f * (p.foliage_shift * 0.8 - p.foliage_warmth * 0.55);
                    ds += w_f * p.foliage_richness;
                    dl += w_f * p.foliage_lum * 0.65;
                }
                if has_sec {
                    dh += (sample_curve(&p.curve_hue_vs_hue, h) - 0.5) * 1.2;
                    ds += (sample_curve(&p.curve_hue_vs_sat, h) - 0.5) * 1.6;
                    dl += (sample_curve(&p.curve_hue_vs_lum, h) - 0.5) * 0.8;
                }
                let sat_mask = smoothstepf(0.02, 0.14, s);
                h = (h + dh * (30.0 / 360.0) * sat_mask + 2.0).rem_euclid(1.0);
                s = clampf(s * (1.0 + ds * sat_mask).max(0.0), 0.0, 1.0);
                l = clampf(l + dl * 0.28 * sat_mask, 0.0, 1.0);
            }
            if has_sec {
                let lum_sat_d = (sample_curve(&p.curve_lum_vs_sat, l) - 0.5) * 1.6;
                s = clampf(s * (1.0 + lum_sat_d).max(0.0), 0.0, 1.0);
            }
            let (nr, ng, nb) = hsl_to_rgb(h, s, l);
            col_r = nr;
            col_g = ng;
            col_b = nb;
        }
    }

    apply_film_look_stage(p, &mut col_r, &mut col_g, &mut col_b);

    if p.super8_amount > 1e-4 {
        let (mut sr, mut sg, mut sb) = (col_r, col_g, col_b);
        match p.super8_emulsion {
            0 => {
                sr *= 1.05;
                sg *= 1.01;
                sb *= 0.92;
            }
            1 => {
                sb *= 1.06;
                sr *= 0.98;
            }
            2 => {
                sr += 0.02;
                sb -= 0.02;
            }
            3 => {
                sb += 0.03;
                sg += 0.01;
            }
            _ => {
                let y = rec709_luma(sr, sg, sb);
                sr = y + (sr - y) * 0.82;
                sg = y + (sg - y) * 0.82;
                sb = y + (sb - y) * 0.88;
            }
        }
        let amt = clampf(p.super8_amount, 0.0, 1.0);
        col_r = clampf(col_r + (sr - col_r) * amt, 0.0, 1.0);
        col_g = clampf(col_g + (sg - col_g) * amt, 0.0, 1.0);
        col_b = clampf(col_b + (sb - col_b) * amt, 0.0, 1.0);
    }

    if p.film_density != 0.0 || p.film_density_deep != 0.0 || p.film_density_toe != 0.0 {
        let y = rec709_luma(col_r, col_g, col_b);
        let chroma = col_r.max(col_g.max(col_b)) - col_r.min(col_g.min(col_b));
        let dw = chroma * (p.film_density * 0.35 + p.film_density_deep * 0.25);
        col_r = clampf(col_r * (1.0 - dw) + p.film_density_toe * 0.12 * (1.0 - y), 0.0, 1.0);
        col_g = clampf(col_g * (1.0 - dw) + p.film_density_toe * 0.12 * (1.0 - y), 0.0, 1.0);
        col_b = clampf(col_b * (1.0 - dw) + p.film_density_toe * 0.12 * (1.0 - y), 0.0, 1.0);
    }

    if p.film_sat_intensity != 0.0 {
        let luma = rec709_luma(col_r, col_g, col_b);
        let zone = smoothstepf(
            clampf(p.film_sat_midpoint - p.film_sat_softness * 0.5, 0.0, 0.9),
            clampf(p.film_sat_midpoint + p.film_sat_softness * 0.5 + 0.1, 0.1, 1.0),
            luma,
        );
        let factor = (1.0 + p.film_sat_intensity * p.film_sat_blend * (0.5 + 0.5 * zone)).max(0.0);
        col_r = clampf(luma + (col_r - luma) * factor, 0.0, 1.0);
        col_g = clampf(luma + (col_g - luma) * factor, 0.0, 1.0);
        col_b = clampf(luma + (col_b - luma) * factor, 0.0, 1.0);
    }

    if p.dir_strength > 1e-4 {
        let k = p.dir_strength * (0.28 + p.dir_color_contrast * 0.22);
        let nr = clampf(col_r * (1.0 + k) - (col_g + col_b) * (0.45 * k) + p.dir_warm_cool * 0.05 * p.dir_strength, 0.0, 1.0);
        let ng = clampf(col_g * (1.0 + k) - (col_r + col_b) * (0.40 * k), 0.0, 1.0);
        let nb = clampf(col_b * (1.0 + k) - (col_r + col_g) * (0.42 * k) - p.dir_warm_cool * 0.05 * p.dir_strength, 0.0, 1.0);
        col_r = nr;
        col_g = ng;
        col_b = nb;
    }

    if p.split_shadow_sat > 1e-4 || p.split_high_sat > 1e-4 {
        let y = rec709_luma(col_r, col_g, col_b);
        let bal = clampf(0.5 + p.split_balance * 0.35, 0.1, 0.9);
        let w_sh = 1.0 - smoothstepf(0.0, bal, y);
        let w_hi = smoothstepf(bal, 1.0, y);
        let (sr, sg, sb) = hsl_to_rgb(p.split_shadow_hue / 360.0, 0.9, 0.5);
        let (hr, hg, hb) = hsl_to_rgb(p.split_high_hue / 360.0, 0.9, 0.5);
        col_r = clampf(col_r + (sr - 0.5) * p.split_shadow_sat * w_sh * 0.38 + (hr - 0.5) * p.split_high_sat * w_hi * 0.38, 0.0, 1.0);
        col_g = clampf(col_g + (sg - 0.5) * p.split_shadow_sat * w_sh * 0.38 + (hg - 0.5) * p.split_high_sat * w_hi * 0.38, 0.0, 1.0);
        col_b = clampf(col_b + (sb - 0.5) * p.split_shadow_sat * w_sh * 0.38 + (hb - 0.5) * p.split_high_sat * w_hi * 0.38, 0.0, 1.0);
    }

    if p.bleach_amount > 1e-4 {
        let luma = rec709_luma(col_r, col_g, col_b);
        let protect = 1.0 - smoothstepf(0.65, 1.0, luma) * p.bleach_highlight_protect * 0.65;
        let cf = 1.0 + p.bleach_contrast * 0.85 * protect;
        let br = clampf(((col_r + (luma - col_r) * p.bleach_desat) - 0.5) * cf + 0.5, 0.0, 1.0);
        let bg = clampf(((col_g + (luma - col_g) * p.bleach_desat) - 0.5) * cf + 0.5, 0.0, 1.0);
        let bb = clampf(((col_b + (luma - col_b) * p.bleach_desat) - 0.5) * cf + 0.5, 0.0, 1.0);
        let amt = clampf(p.bleach_amount, 0.0, 1.0);
        col_r += (br - col_r) * amt;
        col_g += (bg - col_g) * amt;
        col_b += (bb - col_b) * amt;
    }

    if p.saturate_amount != 0.0 {
        let luma = rec709_luma(col_r, col_g, col_b);
        let (h, _, _) = rgb_to_hsl(col_r, col_g, col_b);
        let skin = (1.0 - smoothstepf(0.0, 38.0 / 360.0, wrap_hue_diff(h, 22.0 / 360.0))) * p.saturate_skin_protect;
        let sh_b = (1.0 - smoothstepf(0.0, 0.45, luma)) * p.saturate_shadow_sat;
        let factor = (1.0 + p.saturate_amount * (1.0 - skin * 0.65) + sh_b).max(0.0);
        col_r = clampf(luma + (col_r - luma) * factor, 0.0, 1.0);
        col_g = clampf(luma + (col_g - luma) * factor, 0.0, 1.0);
        col_b = clampf(luma + (col_b - luma) * factor, 0.0, 1.0);
    }

    if p.three_strip_strength > 1e-4 {
        let tr = clampf(col_r * 1.18 - col_g * 0.14 - col_b * 0.04 + p.three_strip_red_cyan * 0.14 + p.three_strip_warmth * 0.05, 0.0, 1.0);
        let tg = clampf(-col_r * 0.08 + col_g * 1.16 - col_b * 0.08 + p.three_strip_green_magenta * 0.14, 0.0, 1.0);
        let tb = clampf(-col_r * 0.06 - col_g * 0.12 + col_b * 1.18 - p.three_strip_warmth * 0.04, 0.0, 1.0);
        let a = clampf(p.three_strip_strength, 0.0, 1.0);
        col_r += (tr - col_r) * a;
        col_g += (tg - col_g) * a;
        col_b += (tb - col_b) * a;
    }

    if p.print_density != 0.0 || p.print_black_point != 0.0 || p.print_roll_off != 0.0 || p.print_contrast != 0.0 {
        let d_mul = (1.0 - p.print_density * 0.25).max(0.35);
        let c_mul = (1.0 + p.print_contrast * 0.55).max(0.4);
        let pr = |x: f32| {
            let bp = p.print_black_point * 0.10;
            let lifted = bp + clampf(x * d_mul, 0.0, 1.0) * (1.0 - bp);
            let con = clampf((lifted - 0.5) * c_mul + 0.5, 0.0, 1.0);
            clampf(con - p.print_roll_off * 0.12 * smoothstepf(0.65, 1.0, con), 0.0, 1.0)
        };
        col_r = pr(col_r);
        col_g = pr(col_g);
        col_b = pr(col_b);
    }

    col_r = sample_curve(&p.curve_r, col_r);
    col_g = sample_curve(&p.curve_g, col_g);
    col_b = sample_curve(&p.curve_b, col_b);

    col_r = sample_curve(&p.curve_master, col_r);
    col_g = sample_curve(&p.curve_master, col_g);
    col_b = sample_curve(&p.curve_master, col_b);

    if let Some(lut) = lut_rgb {
        if lut_size >= 2 && p.lut_intensity > 0.0 {
            let (lr1, lg1, lb1) = sample_lut_3d(lut, lut_size, col_r, col_g, col_b);
            let amt = clampf(p.lut_intensity, 0.0, 1.0);
            col_r = clampf(col_r + (lr1 - col_r) * amt, 0.0, 1.0);
            col_g = clampf(col_g + (lg1 - col_g) * amt, 0.0, 1.0);
            col_b = clampf(col_b + (lb1 - col_b) * amt, 0.0, 1.0);
        }
    }

    if let Some(lut2) = lut2_rgb {
        if lut2_size >= 2 && p.lut2_intensity > 0.0 {
            let (lr2, lg2, lb2) = sample_lut_3d(lut2, lut2_size, col_r, col_g, col_b);
            let amt2 = clampf(p.lut2_intensity, 0.0, 1.0);
            col_r = clampf(col_r + (lr2 - col_r) * amt2, 0.0, 1.0);
            col_g = clampf(col_g + (lg2 - col_g) * amt2, 0.0, 1.0);
            col_b = clampf(col_b + (lb2 - col_b) * amt2, 0.0, 1.0);
        }
    }

    (col_r, col_g, col_b)
}

#[inline]
pub fn grade_rgba8_row(
    src_row: &[u8],
    dst_row: &mut [u8],
    pixel_count: usize,
    params: &BasicGradeParams,
    lut_rgb: Option<&[f32]>,
    lut_size: usize,
    lut2_rgb: Option<&[f32]>,
    lut2_size: usize,
) {
    let n = pixel_count.min(src_row.len() / 4).min(dst_row.len() / 4);
    for i in 0..n {
        let idx = i * 4;
        let r = src_row[idx] as f32 / 255.0;
        let g = src_row[idx + 1] as f32 / 255.0;
        let b = src_row[idx + 2] as f32 / 255.0;
        let (or, og, ob) = grade_pixel(r, g, b, params, lut_rgb, lut_size, lut2_rgb, lut2_size);
        dst_row[idx] = clampf((or * 255.0).round(), 0.0, 255.0) as u8;
        dst_row[idx + 1] = clampf((og * 255.0).round(), 0.0, 255.0) as u8;
        dst_row[idx + 2] = clampf((ob * 255.0).round(), 0.0, 255.0) as u8;
        dst_row[idx + 3] = src_row[idx + 3];
    }
}

/// Multi-core bitmap grading across CPU cores for smooth interactive thumbnails & export.
pub fn grade_rgba8_image_parallel(
    src_bytes: &[u8],
    dst_bytes: &mut [u8],
    width: usize,
    height: usize,
    src_stride: usize,
    dst_stride: usize,
    params: &BasicGradeParams,
    lut_rgb: Option<&[f32]>,
    lut_size: usize,
    lut2_rgb: Option<&[f32]>,
    lut2_size: usize,
) {
    let workers = thread::available_parallelism()
        .map(|n| n.get().min(8))
        .unwrap_or(4);
    if height < 48 || workers <= 1 {
        for y in 0..height {
            let s0 = y * src_stride;
            let d0 = y * dst_stride;
            grade_rgba8_row(
                &src_bytes[s0..s0 + width * 4],
                &mut dst_bytes[d0..d0 + width * 4],
                width,
                params,
                lut_rgb,
                lut_size,
                lut2_rgb,
                lut2_size,
            );
        }
        return;
    }

    let rows_per_chunk = (height + workers - 1) / workers;
    let dst_chunk_bytes = rows_per_chunk * dst_stride;

    thread::scope(|scope| {
        for (chunk_idx, dst_chunk) in dst_bytes.chunks_mut(dst_chunk_bytes).enumerate() {
            let y_start = chunk_idx * rows_per_chunk;
            if y_start >= height {
                break;
            }
            let chunk_rows = (dst_chunk.len() / dst_stride).min(height - y_start);
            scope.spawn(move || {
                for dy in 0..chunk_rows {
                    let y = y_start + dy;
                    let s0 = y * src_stride;
                    let d0 = dy * dst_stride;
                    grade_rgba8_row(
                        &src_bytes[s0..s0 + width * 4],
                        &mut dst_chunk[d0..d0 + width * 4],
                        width,
                        params,
                        lut_rgb,
                        lut_size,
                        lut2_rgb,
                        lut2_size,
                    );
                }
            });
        }
    });
}

/// Parallel 3D LUT cube baking across blue slices.
pub fn bake_lut3d_parallel(
    params: &BasicGradeParams,
    base_lut: Option<&[f32]>,
    base_size: usize,
    out_size: usize,
    out_rgb: &mut [f32],
    lut2: Option<&[f32]>,
    lut2_size: usize,
) {
    if out_size < 2 || out_rgb.len() < out_size * out_size * out_size * 3 {
        return;
    }
    let denom = (out_size - 1) as f32;
    let slice_floats = out_size * out_size * 3;
    let workers = thread::available_parallelism()
        .map(|n| n.get().min(8))
        .unwrap_or(4);

    if out_size < 16 || workers <= 1 {
        for (b, slice) in out_rgb.chunks_mut(slice_floats).enumerate().take(out_size) {
            let fb = b as f32 / denom;
            for g in 0..out_size {
                let fg = g as f32 / denom;
                for r in 0..out_size {
                    let fr = r as f32 / denom;
                    let (or, og, ob) = grade_pixel(fr, fg, fb, params, base_lut, base_size, lut2, lut2_size);
                    let idx = (g * out_size + r) * 3;
                    slice[idx] = or;
                    slice[idx + 1] = og;
                    slice[idx + 2] = ob;
                }
            }
        }
        return;
    }

    let slices_per_worker = (out_size + workers - 1) / workers;
    let chunk_floats = slices_per_worker * slice_floats;

    thread::scope(|scope| {
        for (c_idx, chunk) in out_rgb.chunks_mut(chunk_floats).enumerate() {
            let b_start = c_idx * slices_per_worker;
            if b_start >= out_size {
                break;
            }
            scope.spawn(move || {
                for (db, slice) in chunk.chunks_mut(slice_floats).enumerate() {
                    let b = b_start + db;
                    if b >= out_size {
                        break;
                    }
                    let fb = b as f32 / denom;
                    for g in 0..out_size {
                        let fg = g as f32 / denom;
                        for r in 0..out_size {
                            let fr = r as f32 / denom;
                            let (or, og, ob) = grade_pixel(fr, fg, fb, params, base_lut, base_size, lut2, lut2_size);
                            let idx = (g * out_size + r) * 3;
                            slice[idx] = or;
                            slice[idx + 1] = og;
                            slice[idx + 2] = ob;
                        }
                    }
                }
            });
        }
    });
}

/// High-smoothness capsule segment distance field draw-mask rasterizer (`5` floats per point:
/// `x, y, radius, erase_flag (0/1), new_stroke_flag (0/1)`).
pub fn rasterize_draw_mask_rgba(
    stroke_flat: &[f32],
    feather: f32,
    w: usize,
    h: usize,
) -> Vec<u8> {
    let mut alpha = vec![0.0f32; w * h];
    let soft = feather.max(0.12).min(0.95);
    let count = stroke_flat.len() / 5;
    if count == 0 || w == 0 || h == 0 {
        return vec![0u8; w * h * 4];
    }

    for idx in 0..count {
        let base = idx * 5;
        let x1 = stroke_flat[base];
        let y1 = stroke_flat[base + 1];
        let rad = stroke_flat[base + 2].max(0.015);
        let erase = stroke_flat[base + 3] > 0.5;
        let new_stroke = stroke_flat[base + 4] > 0.5;

        let (x0, y0) = if idx > 0 && !new_stroke {
            let pb = (idx - 1) * 5;
            if (stroke_flat[pb + 3] > 0.5) == erase {
                (stroke_flat[pb], stroke_flat[pb + 1])
            } else {
                (x1, y1)
            }
        } else {
            (x1, y1)
        };

        let min_x = (((x0.min(x1) - rad) * w as f32).floor() as isize).clamp(0, w as isize - 1) as usize;
        let max_x = (((x0.max(x1) + rad) * w as f32).ceil() as isize).clamp(0, w as isize - 1) as usize;
        let min_y = (((y0.min(y1) - rad) * h as f32).floor() as isize).clamp(0, h as isize - 1) as usize;
        let max_y = (((y0.max(y1) + rad) * h as f32).ceil() as isize).clamp(0, h as isize - 1) as usize;

        let vx_seg = x1 - x0;
        let vy_seg = y1 - y0;
        let seg_len_sq = vx_seg * vx_seg + vy_seg * vy_seg;

        for py in min_y..=max_y {
            let vy = (py as f32 + 0.5) / h as f32;
            for px in min_x..=max_x {
                let vx = (px as f32 + 0.5) / w as f32;
                let t = if seg_len_sq > 1e-8 {
                    (((vx - x0) * vx_seg + (vy - y0) * vy_seg) / seg_len_sq).clamp(0.0, 1.0)
                } else {
                    0.0
                };
                let cx = x0 + vx_seg * t;
                let cy = y0 + vy_seg * t;
                let dist = ((vx - cx) * (vx - cx) + (vy - cy) * (vy - cy)).sqrt() / rad;
                if dist <= 1.0 {
                    let falloff = 1.0 - smootherstepf((1.0 - soft).max(0.0), 1.0, dist);
                    let cell = py * w + px;
                    if erase {
                        alpha[cell] = (alpha[cell] * (1.0 - falloff)).clamp(0.0, 1.0);
                    } else if falloff > alpha[cell] {
                        alpha[cell] = falloff;
                    }
                }
            }
        }
    }

    let mut rgba = Vec::with_capacity(w * h * 4);
    for a in alpha {
        let b = clampf((a * 255.0).round(), 0.0, 255.0) as u8;
        rgba.push(b);
        rgba.push(b);
        rgba.push(b);
        rgba.push(255);
    }
    rgba
}

/// Fast single-pass Rust video/photo scopes aggregation packed into a flat float array:
/// `[histLuma(64), histRed(64), histGreen(64), histBlue(64), waveLuma(1536), paradeR(768), paradeG(768), paradeB(768), vec(2304)]`
/// Total = 6400 floats.
pub fn compute_scopes_flat(rgba: &[u8], w: usize, h: usize) -> Vec<f32> {
    let total_floats = 64 * 4 + 48 * 32 + 24 * 32 * 3 + 48 * 48;
    let mut out = vec![0.0f32; total_floats];
    if w == 0 || h == 0 || rgba.len() < w * h * 4 {
        return out;
    }

    let mut l_raw = [0u32; 64];
    let mut r_raw = [0u32; 64];
    let mut g_raw = [0u32; 64];
    let mut b_raw = [0u32; 64];
    let mut wave_raw = [0u32; 48 * 32];
    let mut par_r = [0u32; 24 * 32];
    let mut par_g = [0u32; 24 * 32];
    let mut par_b = [0u32; 24 * 32];
    let mut vec_raw = [0u32; 48 * 48];

    let wf = w as f32;
    for y in 0..h {
        let row_off = y * w * 4;
        for x in 0..w {
            let p = row_off + x * 4;
            let r = rgba[p] as f32;
            let g = rgba[p + 1] as f32;
            let b = rgba[p + 2] as f32;
            let yl = (0.2126 * r + 0.7152 * g + 0.0722 * b).round().clamp(0.0, 255.0) as usize;

            let ru = rgba[p] as usize;
            let gu = rgba[p + 1] as usize;
            let bu = rgba[p + 2] as usize;

            l_raw[(yl >> 2).min(63)] += 1;
            r_raw[(ru >> 2).min(63)] += 1;
            g_raw[(gu >> 2).min(63)] += 1;
            b_raw[(bu >> 2).min(63)] += 1;

            let xf = x as f32 / wf;
            let col48 = ((xf * 48.0) as usize).min(47);
            wave_raw[col48 * 32 + (yl >> 3).min(31)] += 1;

            let col24 = ((xf * 24.0) as usize).min(23);
            par_r[col24 * 32 + (ru >> 3).min(31)] += 1;
            par_g[col24 * 32 + (gu >> 3).min(31)] += 1;
            par_b[col24 * 32 + (bu >> 3).min(31)] += 1;

            let rf = r / 255.0;
            let gf = g / 255.0;
            let bf = b / 255.0;
            let yf = 0.2126 * rf + 0.7152 * gf + 0.0722 * bf;
            let cb = (bf - yf) / 1.8556;
            let cr = (rf - yf) / 1.5748;
            let vx = ((cb + 0.5) * 47.0).round().clamp(0.0, 47.0) as usize;
            let vy = ((0.5 - cr) * 47.0).round().clamp(0.0, 47.0) as usize;
            vec_raw[vy * 48 + vx] += 1;
        }
    }

    let max_hist = l_raw
        .iter()
        .chain(r_raw.iter())
        .chain(g_raw.iter())
        .chain(b_raw.iter())
        .copied()
        .max()
        .unwrap_or(1)
        .max(1) as f32;

    let mut off = 0;
    for arr in [&l_raw, &r_raw, &g_raw, &b_raw] {
        for &v in arr {
            out[off] = v as f32 / max_hist;
            off += 1;
        }
    }
    for grid in [wave_raw.as_slice(), par_r.as_slice(), par_g.as_slice(), par_b.as_slice(), vec_raw.as_slice()] {
        let m = grid.iter().copied().max().unwrap_or(1).max(1) as f32;
        for &v in grid {
            out[off] = ((v as f32 / m) * 2.4).clamp(0.0, 1.0);
            off += 1;
        }
    }
    out
}

/// Extracts a 68-float photographic color, tone, 3-zone LGG, 8-band HSL, texture, and vignette
/// fingerprint in a single pass for Local Reference AI Color Matching.
pub fn analyze_color_signature_flat(rgba: &[u8], w: usize, h: usize) -> Vec<f32> {
    let mut out = vec![0.0f32; 68];
    if w < 2 || h < 2 || rgba.len() < w * h * 4 {
        return out;
    }

    let mut luma_hist = [0u32; 256];
    let mut sat_hist = [0u32; 128];
    let mut luma_sum = 0.0f64;
    let mut luma_sq_sum = 0.0f64;
    let mut log_luma_sum = 0.0f64;

    let mut sh_sum = [0.0f64; 3];
    let mut sh_cnt = 0u64;
    let mut mid_sum = [0.0f64; 3];
    let mut mid_cnt = 0u64;
    let mut hi_sum = [0.0f64; 3];
    let mut hi_cnt = 0u64;

    let mut g_sum = [0.0f64; 3];
    let mut sat_sum = 0.0f64;

    let mut band_w_sum = [0.0f64; 8];
    let mut band_hoff_sum = [0.0f64; 8];
    let mut band_sat_sum = [0.0f64; 8];
    let mut band_lum_sum = [0.0f64; 8];

    let mut center_luma = 0.0f64;
    let mut center_cnt = 0u64;
    let mut corner_luma = 0.0f64;
    let mut corner_cnt = 0u64;
    let mut grad_sum = 0.0f64;
    let mut lap_sum = 0.0f64;

    let n = (w * h) as f64;
    for y in 0..h {
        let ny = y as f32 / h as f32;
        for x in 0..w {
            let nx = x as f32 / w as f32;
            let p = (y * w + x) * 4;
            let r = rgba[p] as f32 / 255.0;
            let g = rgba[p + 1] as f32 / 255.0;
            let b = rgba[p + 2] as f32 / 255.0;
            let y_val = 0.2126 * r + 0.7152 * g + 0.0722 * b;

            let y_bin = ((y_val * 255.0).round() as isize).clamp(0, 255) as usize;
            luma_hist[y_bin] += 1;

            let yf = y_val as f64;
            luma_sum += yf;
            luma_sq_sum += yf * yf;
            log_luma_sum += (yf.max(0.005)).ln();

            g_sum[0] += r as f64;
            g_sum[1] += g as f64;
            g_sum[2] += b as f64;

            if y_val < 0.30 {
                sh_sum[0] += r as f64;
                sh_sum[1] += g as f64;
                sh_sum[2] += b as f64;
                sh_cnt += 1;
            } else if y_val <= 0.70 {
                mid_sum[0] += r as f64;
                mid_sum[1] += g as f64;
                mid_sum[2] += b as f64;
                mid_cnt += 1;
            } else {
                hi_sum[0] += r as f64;
                hi_sum[1] += g as f64;
                hi_sum[2] += b as f64;
                hi_cnt += 1;
            }

            let (hue, sat, lum) = rgb_to_hsl(r, g, b);
            sat_sum += sat as f64;
            let s_bin = ((sat * 127.0).round() as isize).clamp(0, 127) as usize;
            sat_hist[s_bin] += 1;

            if sat > 0.08 {
                for bi in 0..8 {
                    let bw = BAND_WIDTHS[bi];
                    let mut diff = hue - BAND_CENTERS[bi];
                    if diff > 0.5 {
                        diff -= 1.0;
                    } else if diff < -0.5 {
                        diff += 1.0;
                    }
                    let d = diff.abs();
                    if d < bw {
                        let w_b = (1.0 - smootherstepf(0.0, bw, d)) * sat.clamp(0.1, 1.0);
                        band_w_sum[bi] += w_b as f64;
                        band_hoff_sum[bi] += (diff * w_b) as f64;
                        band_sat_sum[bi] += (sat * w_b) as f64;
                        band_lum_sum[bi] += (lum * w_b) as f64;
                    }
                }
            }

            let dist_c = ((nx - 0.5) * (nx - 0.5) + (ny - 0.5) * (ny - 0.5)).sqrt() * 1.4142;
            if dist_c < 0.35 {
                center_luma += yf;
                center_cnt += 1;
            } else if dist_c > 0.78 {
                corner_luma += yf;
                corner_cnt += 1;
            }

            if x > 0 && y > 0 && x + 1 < w && y + 1 < h {
                let pr = ((y * w + x + 1) * 4) as usize;
                let pb = (((y + 1) * w + x) * 4) as usize;
                let pl = ((y * w + x - 1) * 4) as usize;
                let pt = (((y - 1) * w + x) * 4) as usize;
                let yr = (0.2126 * rgba[pr] as f32 + 0.7152 * rgba[pr + 1] as f32 + 0.0722 * rgba[pr + 2] as f32) / 255.0;
                let yb = (0.2126 * rgba[pb] as f32 + 0.7152 * rgba[pb + 1] as f32 + 0.0722 * rgba[pb + 2] as f32) / 255.0;
                let yl = (0.2126 * rgba[pl] as f32 + 0.7152 * rgba[pl + 1] as f32 + 0.0722 * rgba[pl + 2] as f32) / 255.0;
                let yt = (0.2126 * rgba[pt] as f32 + 0.7152 * rgba[pt + 1] as f32 + 0.0722 * rgba[pt + 2] as f32) / 255.0;
                grad_sum += ((yr - yl).abs() + (yb - yt).abs()) as f64 * 0.5;
                let lap = (y_val - 0.25 * (yr + yb + yl + yt)).abs();
                lap_sum += lap as f64;
            }
        }
    }

    let pct = |target: f64| -> f32 {
        let goal = (n * target).max(1.0);
        let mut acc = 0.0f64;
        for (i, &c) in luma_hist.iter().enumerate() {
            acc += c as f64;
            if acc >= goal {
                return i as f32 / 255.0;
            }
        }
        1.0
    };

    let targets = [0.02, 0.05, 0.10, 0.20, 0.25, 0.35, 0.50, 0.65, 0.75, 0.80, 0.90, 0.95, 0.98];
    for (i, &t) in targets.iter().enumerate() {
        out[i] = pct(t);
    }
    let mean_y = luma_sum / n;
    let var_y = (luma_sq_sum / n - mean_y * mean_y).max(0.0);
    out[13] = mean_y as f32;
    out[14] = var_y.sqrt() as f32;
    out[15] = (log_luma_sum / n) as f32;

    if sh_cnt > 0 {
        let d = sh_cnt as f64;
        out[16] = (sh_sum[0] / d) as f32;
        out[17] = (sh_sum[1] / d) as f32;
        out[18] = (sh_sum[2] / d) as f32;
        out[19] = (d / n) as f32;
    }
    if mid_cnt > 0 {
        let d = mid_cnt as f64;
        out[20] = (mid_sum[0] / d) as f32;
        out[21] = (mid_sum[1] / d) as f32;
        out[22] = (mid_sum[2] / d) as f32;
        out[23] = (d / n) as f32;
    }
    if hi_cnt > 0 {
        let d = hi_cnt as f64;
        out[24] = (hi_sum[0] / d) as f32;
        out[25] = (hi_sum[1] / d) as f32;
        out[26] = (hi_sum[2] / d) as f32;
        out[27] = (d / n) as f32;
    }

    for bi in 0..8 {
        let base = 28 + bi * 4;
        let ws = band_w_sum[bi];
        out[base] = (ws / n) as f32;
        if ws > 1e-4 {
            out[base + 1] = (band_hoff_sum[bi] / ws) as f32;
            out[base + 2] = (band_sat_sum[bi] / ws) as f32;
            out[base + 3] = (band_lum_sum[bi] / ws) as f32;
        }
    }

    out[60] = (g_sum[0] / n) as f32;
    out[61] = (g_sum[1] / n) as f32;
    out[62] = (g_sum[2] / n) as f32;
    out[63] = (sat_sum / n) as f32;

    let mut sacc = 0.0f64;
    let mut p90_sat = out[63];
    for (i, &c) in sat_hist.iter().enumerate() {
        sacc += c as f64;
        if sacc >= n * 0.90 {
            p90_sat = i as f32 / 127.0;
            break;
        }
    }
    out[64] = p90_sat;
    out[65] = ((grad_sum / n) as f32).clamp(0.0, 1.0);
    out[66] = ((lap_sum / n) as f32).clamp(0.0, 1.0);
    let c_avg = if center_cnt > 0 { center_luma / center_cnt as f64 } else { mean_y };
    let k_avg = if corner_cnt > 0 { corner_luma / corner_cnt as f64 } else { mean_y };
    out[67] = ((k_avg / c_avg.max(0.03)) as f32).clamp(0.1, 1.5);
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn identity_lut_is_lossless() {
        let params = BasicGradeParams::default();
        const N: usize = 33;
        let mut lut = vec![0.0f32; N * N * N * 3];
        for b in 0..N {
            for g in 0..N {
                for r in 0..N {
                    let idx = ((b * N + g) * N + r) * 3;
                    lut[idx] = r as f32 / (N - 1) as f32;
                    lut[idx + 1] = g as f32 / (N - 1) as f32;
                    lut[idx + 2] = b as f32 / (N - 1) as f32;
                }
            }
        }
        let mut max_delta = 0i32;
        for r in (0..=255).step_by(5) {
            for g in (0..=255).step_by(5) {
                for b in (0..=255).step_by(5) {
                    let src = [r as u8, g as u8, b as u8, 255];
                    let mut dst = [0u8; 4];
                    grade_rgba8_row(&src, &mut dst, 1, &params, Some(&lut), N, None, 0);
                    max_delta = max_delta
                        .max((dst[0] as i32 - r).abs())
                        .max((dst[1] as i32 - g).abs())
                        .max((dst[2] as i32 - b).abs());
                }
            }
        }
        assert!(max_delta <= 1, "Identity LUT max delta too high: {max_delta}");
    }

    #[test]
    fn continuous_draw_stroke_segment_has_no_gaps() {
        // Two distant points on one stroke must connect seamlessly in the midpoint
        let strokes = [
            0.2f32, 0.5, 0.08, 0.0, 1.0,
            0.8f32, 0.5, 0.08, 0.0, 0.0,
        ];
        let rgba = rasterize_draw_mask_rgba(&strokes, 0.25, 128, 128);
        let mid_alpha = rgba[(64 * 128 + 64) * 4];
        let far_alpha = rgba[(10 * 128 + 64) * 4];
        assert!(mid_alpha > 230, "Midpoint on capsule stroke should be opaque, was {mid_alpha}");
        assert!(far_alpha < 10, "Outside stroke must remain ~0, was {far_alpha}");
    }

    #[test]
    fn parallel_bake_and_scopes_work() {
        let mut params = BasicGradeParams::default();
        params.gain = [0.3, 0.0, -0.2, 0.0];
        let mut out = vec![0.0f32; 33 * 33 * 33 * 3];
        bake_lut3d_parallel(&params, None, 0, 33, &mut out, None, 0);
        assert!(out.iter().all(|v| (0.0..=1.0).contains(v)));

        let mut red_img = vec![0u8; 8 * 8 * 4];
        for px in red_img.chunks_exact_mut(4) {
            px[0] = 240;
            px[1] = 20;
            px[2] = 20;
            px[3] = 255;
        }
        let scopes = compute_scopes_flat(&red_img, 8, 8);
        assert_eq!(scopes.len(), 6400);
        assert!(scopes[64 + 55..64 + 64].iter().copied().fold(0.0f32, f32::max) > 0.9);

        let sig = analyze_color_signature_flat(&red_img, 8, 8);
        assert_eq!(sig.len(), 68);
        assert!(sig[60] > 0.9 && sig[62] < 0.1, "Red image signature should match red channel dominance");
    }
}
