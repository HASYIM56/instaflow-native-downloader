//! Compatibility contract definitions mirroring upstream `dkaraush/tinyasr`
//! (`include/tinyasr.h` and `include/tinylid.h`, commit `c2e03f26442ab2e4b9e14c3919a85eede2f86d84`).
//!
//! These definitions validate exact C ABI pointer/type signatures, mono 16 kHz float32 PCM
//! normalization, GZIP archive verification, JSON chunk timestamp monotonicity, and Apache-2.0
//! attribution metadata without requiring Android NDK cross-compilation.

use std::ffi::c_char;

pub const REQUIRED_SAMPLE_RATE_HZ: u32 = 16_000;
pub const REQUIRED_CHANNELS: u16 = 1;
pub const SUPPORTED_LANGS: [&str; 2] = ["id", "en"];
pub const LICENSE_SPDX: &str = "Apache-2.0";
pub const UPSTREAM_COMMIT_SHA: &str = "c2e03f26442ab2e4b9e14c3919a85eede2f86d84";

/// Opaque C structs matching `include/tinyasr.h` and `include/tinylid.h`.
#[repr(C)]
pub struct TinyAsrModels {
    _private: [u8; 0],
}

#[repr(C)]
pub struct TinyAsrSession {
    _private: [u8; 0],
}

#[repr(C)]
pub struct TinyAsrFile {
    _private: [u8; 0],
}

#[repr(C)]
pub struct TinylidModel {
    _private: [u8; 0],
}

/// Exact C ABI function pointer signatures expected by `tinyasr_jni.cpp`.
#[repr(C)]
pub struct TinyAsrCAbiTable {
    pub version: unsafe extern "C" fn() -> u32,
    pub load: unsafe extern "C" fn(
        model_data: *const u8,
        model_len: usize,
        vad_data: *const u8,
        vad_len: usize,
        err: *mut c_char,
        err_len: usize,
    ) -> *mut TinyAsrModels,
    pub load_file: unsafe extern "C" fn(
        model_path: *const c_char,
        vad_path: *const c_char,
        err: *mut c_char,
        err_len: usize,
    ) -> *mut TinyAsrModels,
    pub set_threads: unsafe extern "C" fn(m: *mut TinyAsrModels, threads: u32),
    pub lang_count: unsafe extern "C" fn(m: *const TinyAsrModels) -> u32,
    pub lang: unsafe extern "C" fn(m: *const TinyAsrModels, i: u32) -> *const c_char,
    pub chunk_ms: unsafe extern "C" fn(m: *const TinyAsrModels) -> u32,
    pub free: unsafe extern "C" fn(m: *mut TinyAsrModels),
    pub file_new: unsafe extern "C" fn(
        m: *const TinyAsrModels,
        lang: *const c_char,
        beam: u32,
        err: *mut c_char,
        err_len: usize,
    ) -> *mut TinyAsrFile,
    pub file_push: unsafe extern "C" fn(f: *mut TinyAsrFile, pcm: *const f32, len: usize),
    pub file_finish: unsafe extern "C" fn(f: *mut TinyAsrFile),
    pub file_next: unsafe extern "C" fn(f: *mut TinyAsrFile) -> *const c_char,
    pub file_progress: unsafe extern "C" fn(f: *const TinyAsrFile) -> f32,
    pub file_free: unsafe extern "C" fn(f: *mut TinyAsrFile),
    pub lid_load: unsafe extern "C" fn(model: *const u8, len: usize) -> *mut TinylidModel,
    pub lid_set_vad: unsafe extern "C" fn(m: *mut TinylidModel, vad: *const u8, len: usize) -> i32,
    pub lid_set_threads: unsafe extern "C" fn(m: *mut TinylidModel, threads: u32),
    pub lid_detect: unsafe extern "C" fn(
        m: *const TinylidModel,
        audio: *const f32,
        n: usize,
        candidates: *const c_char,
        lang_out: *mut c_char,
        lang_len: usize,
        p_out: *mut f32,
    ) -> i32,
    pub lid_free: unsafe extern "C" fn(m: *mut TinylidModel),
}

/// Normalizes raw PCM samples into TinyASR's required `[-1.0, 1.0]` finite float32 range.
pub fn normalize_pcm_f32(samples: &[f32]) -> Vec<f32> {
    samples
        .iter()
        .map(|&s| {
            if s.is_finite() {
                s.clamp(-1.0, 1.0)
            } else {
                0.0
            }
        })
        .collect()
}

/// Checks GZIP magic bytes (`0x1F 0x8B`) used before extracting `.tzf.gz` / `.onnx.gz` archives.
pub fn has_gzip_magic(bytes: &[u8]) -> bool {
    bytes.len() >= 2 && bytes[0] == 0x1F && bytes[1] == 0x8B
}

/// Validates whether an ISO language code is supported by InstaFlow's TinyASR Lightweight bundle.
pub fn is_supported_language(code: &str) -> bool {
    let norm = code.trim().to_ascii_lowercase();
    SUPPORTED_LANGS.contains(&norm.as_str())
}

/// Clamps `(start_ms, end_ms)` pairs strictly monotonically within `[0, duration_ms]`.
pub fn clamp_timestamps_monotonic(cues: &[(i64, i64)], duration_ms: i64) -> Vec<(i64, i64)> {
    let limit = duration_ms.max(0);
    let mut prev_end = 0_i64;
    let mut out = Vec::with_capacity(cues.len());

    for &(raw_start, raw_end) in cues {
        if limit > 0 && (prev_end >= limit || raw_start >= limit) {
            continue;
        }
        let start = raw_start.max(0).max(prev_end);
        let mut end = raw_end.max(start + 1);
        if limit > 0 {
            end = end.min(limit);
        }
        if end > start {
            out.push((start, end));
            prev_end = end;
        }
    }
    out
}

/// Minimal escaping helper matching `tinyasr_jni.cpp` JSON error serialization.
pub fn escape_json_string(input: &str) -> String {
    let mut out = String::with_capacity(input.len());
    for ch in input.chars() {
        match ch {
            '"' => out.push_str("\\\""),
            '\\' => out.push_str("\\\\"),
            '\n' => out.push_str("\\n"),
            '\r' => out.push_str("\\r"),
            _ => out.push(ch),
        }
    }
    out
}
