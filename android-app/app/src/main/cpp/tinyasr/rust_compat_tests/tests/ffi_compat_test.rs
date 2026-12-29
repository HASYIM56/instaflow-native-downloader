use std::ffi::{c_char, CStr};
use std::ptr;
use tinyasr_compat_tests::{
    clamp_timestamps_monotonic, escape_json_string, has_gzip_magic, is_supported_language,
    normalize_pcm_f32, TinyAsrCAbiTable, TinyAsrFile, TinyAsrModels, TinylidModel, LICENSE_SPDX,
    REQUIRED_CHANNELS, REQUIRED_SAMPLE_RATE_HZ, UPSTREAM_COMMIT_SHA,
};

unsafe extern "C" fn stub_version() -> u32 {
    10
}

unsafe extern "C" fn stub_load(
    _model_data: *const u8,
    _model_len: usize,
    _vad_data: *const u8,
    _vad_len: usize,
    _err: *mut c_char,
    _err_len: usize,
) -> *mut TinyAsrModels {
    ptr::null_mut()
}

unsafe extern "C" fn stub_load_file(
    _model_path: *const c_char,
    _vad_path: *const c_char,
    _err: *mut c_char,
    _err_len: usize,
) -> *mut TinyAsrModels {
    ptr::null_mut()
}

unsafe extern "C" fn stub_set_threads(_m: *mut TinyAsrModels, _threads: u32) {}
unsafe extern "C" fn stub_lang_count(_m: *const TinyAsrModels) -> u32 {
    0
}
unsafe extern "C" fn stub_lang(_m: *const TinyAsrModels, _i: u32) -> *const c_char {
    ptr::null()
}
unsafe extern "C" fn stub_chunk_ms(_m: *const TinyAsrModels) -> u32 {
    0
}
unsafe extern "C" fn stub_free(_m: *mut TinyAsrModels) {}

unsafe extern "C" fn stub_file_new(
    _m: *const TinyAsrModels,
    _lang: *const c_char,
    _beam: u32,
    _err: *mut c_char,
    _err_len: usize,
) -> *mut TinyAsrFile {
    ptr::null_mut()
}

unsafe extern "C" fn stub_file_push(_f: *mut TinyAsrFile, _pcm: *const f32, _len: usize) {}
unsafe extern "C" fn stub_file_finish(_f: *mut TinyAsrFile) {}

unsafe extern "C" fn stub_file_next(_f: *mut TinyAsrFile) -> *const c_char {
    const SAMPLE: &[u8] = b"[{\"text\":\"Halo\",\"start\":0.0,\"end\":0.5}]\0";
    SAMPLE.as_ptr().cast()
}

unsafe extern "C" fn stub_file_progress(_f: *const TinyAsrFile) -> f32 {
    -1.0
}

unsafe extern "C" fn stub_file_free(_f: *mut TinyAsrFile) {}

unsafe extern "C" fn stub_lid_load(_model: *const u8, _len: usize) -> *mut TinylidModel {
    ptr::null_mut()
}
unsafe extern "C" fn stub_lid_set_vad(_m: *mut TinylidModel, _vad: *const u8, _len: usize) -> i32 {
    -1
}
unsafe extern "C" fn stub_lid_set_threads(_m: *mut TinylidModel, _threads: u32) {}
unsafe extern "C" fn stub_lid_detect(
    _m: *const TinylidModel,
    _audio: *const f32,
    _n: usize,
    _candidates: *const c_char,
    _lang_out: *mut c_char,
    _lang_len: usize,
    _p_out: *mut f32,
) -> i32 {
    0
}
unsafe extern "C" fn stub_lid_free(_m: *mut TinylidModel) {}

#[test]
fn c_abi_table_matches_header_contract_and_handles_null_safely() {
    let abi = TinyAsrCAbiTable {
        version: stub_version,
        load: stub_load,
        load_file: stub_load_file,
        set_threads: stub_set_threads,
        lang_count: stub_lang_count,
        lang: stub_lang,
        chunk_ms: stub_chunk_ms,
        free: stub_free,
        file_new: stub_file_new,
        file_push: stub_file_push,
        file_finish: stub_file_finish,
        file_next: stub_file_next,
        file_progress: stub_file_progress,
        file_free: stub_file_free,
        lid_load: stub_lid_load,
        lid_set_vad: stub_lid_set_vad,
        lid_set_threads: stub_lid_set_threads,
        lid_detect: stub_lid_detect,
        lid_free: stub_lid_free,
    };

    unsafe {
        assert_eq!((abi.version)(), 10);
        assert!((abi.load_file)(ptr::null(), ptr::null(), ptr::null_mut(), 0).is_null());
        assert_eq!((abi.lang_count)(ptr::null()), 0);
        assert!((abi.lang)(ptr::null(), 0).is_null());
        assert_eq!((abi.chunk_ms)(ptr::null()), 0);
        assert_eq!((abi.file_progress)(ptr::null()), -1.0);
        (abi.free)(ptr::null_mut());
        (abi.file_free)(ptr::null_mut());
        (abi.lid_free)(ptr::null_mut());
        let ptr_json = (abi.file_next)(ptr::null_mut());
        let json = CStr::from_ptr(ptr_json).to_str().expect("valid utf-8");
        assert!(json.contains("\"text\":\"Halo\""));
    }
}

#[test]
fn audio_format_and_normalization_match_tinyasr_requirements() {
    assert_eq!(REQUIRED_SAMPLE_RATE_HZ, 16_000);
    assert_eq!(REQUIRED_CHANNELS, 1);

    let normalized = normalize_pcm_f32(&[f32::NAN, f32::INFINITY, f32::NEG_INFINITY, 1.8, -2.4, 0.3]);
    assert_eq!(normalized, vec![0.0, 0.0, 0.0, 1.0, -1.0, 0.3]);
}

#[test]
fn language_support_and_license_metadata_are_consistent() {
    assert!(is_supported_language("id"));
    assert!(is_supported_language("ID"));
    assert!(is_supported_language("en"));
    assert!(!is_supported_language("ja"));
    assert_eq!(LICENSE_SPDX, "Apache-2.0");
    assert_eq!(UPSTREAM_COMMIT_SHA, "c2e03f26442ab2e4b9e14c3919a85eede2f86d84");
}

#[test]
fn gzip_magic_and_monotonic_timestamp_clamping_work() {
    assert!(has_gzip_magic(&[0x1F, 0x8B, 0x08]));
    assert!(!has_gzip_magic(&[0x50, 0x4B, 0x03]));
    assert!(!has_gzip_magic(&[0x1F]));

    let clamped = clamp_timestamps_monotonic(&[(-100, 600), (500, 1200), (1100, 5000)], 2000);
    assert_eq!(clamped, vec![(0, 600), (600, 1200), (1200, 2000)]);
}

#[test]
fn json_error_escaping_matches_jni_wrapper() {
    assert_eq!(
        escape_json_string("path \"a\\b\"\nline2\r"),
        "path \\\"a\\\\b\\\"\\nline2\\r"
    );
}
