cmake_minimum_required(VERSION 3.22.1)
project(instaflow_whisper LANGUAGES C CXX ASM)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

set(WHISPER_DIR "${CMAKE_CURRENT_SOURCE_DIR}/whisper.cpp")

if(NOT EXISTS "${WHISPER_DIR}/include/whisper.h")
    message(FATAL_ERROR
        "whisper.cpp source not found at ${WHISPER_DIR}. "
        "Run: git submodule update --init --recursive (pinned to ggml-org/whisper.cpp v1.9.6)"
    )
endif()

# Extract whisper.cpp version cleanly from upstream v1.9.6 CMakeLists.txt
file(READ "${WHISPER_DIR}/CMakeLists.txt" MAIN_CMAKE_CONTENT)
string(REGEX MATCH "set\\(WHISPER_VERSION_MAJOR ([0-9]+)\\)" _VER_MAJ "${MAIN_CMAKE_CONTENT}")
set(VER_MAJ "${CMAKE_MATCH_1}")
string(REGEX MATCH "set\\(WHISPER_VERSION_MINOR ([0-9]+)\\)" _VER_MIN "${MAIN_CMAKE_CONTENT}")
set(VER_MIN "${CMAKE_MATCH_1}")
string(REGEX MATCH "set\\(WHISPER_VERSION_PATCH ([0-9]+)\\)" _VER_PAT "${MAIN_CMAKE_CONTENT}")
set(VER_PAT "${CMAKE_MATCH_1}")
if(VER_MAJ AND DEFINED VER_MIN AND DEFINED VER_PAT)
    set(WHISPER_VERSION "${VER_MAJ}.${VER_MIN}.${VER_PAT}")
else()
    set(WHISPER_VERSION "1.9.6")
endif()
message(STATUS "InstaFlow Whisper.cpp native build version: ${WHISPER_VERSION} (ABI=${ANDROID_ABI})")

# Build ggml statically into the JNI shared library so runtime loading needs no separate .so chain
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_CCACHE OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_RPC OFF CACHE BOOL "" FORCE)
set(GGML_VULKAN OFF CACHE BOOL "" FORCE)
set(GGML_CUDA OFF CACHE BOOL "" FORCE)
set(GGML_METAL OFF CACHE BOOL "" FORCE)
set(GGML_BLAS OFF CACHE BOOL "" FORCE)
if(ANDROID_ABI STREQUAL "armeabi-v7a")
    # ggml v1.9.6 arm/quants.c calls AArch64-only NEON intrinsics when __ARM_NEON is defined;
    # force scalar FP (vfpv3-d16) on 32-bit armeabi-v7a matching upstream whisper.cpp CI.
    set(GGML_CPU_ARM_ARCH "armv7-a+fp" CACHE STRING "" FORCE)
endif()

include(FetchContent)
FetchContent_Declare(ggml SOURCE_DIR "${WHISPER_DIR}/ggml")
FetchContent_MakeAvailable(ggml)

foreach(ggml_tgt ggml ggml-base ggml-cpu)
    if(TARGET ${ggml_tgt})
        target_compile_options(${ggml_tgt} PRIVATE -O3)
        if(ANDROID_ABI STREQUAL "armeabi-v7a")
            target_compile_options(${ggml_tgt} PRIVATE -mfpu=vfpv3-d16)
        endif()
    endif()
endforeach()

find_library(LOG_LIB log)
find_library(ANDROID_LIB android)

set(WHISPER_JNI_SOURCES
    "${WHISPER_DIR}/src/whisper.cpp"
    "${WHISPER_DIR}/src/aneforge/whisper-aneforge.cpp"
    "${CMAKE_CURRENT_SOURCE_DIR}/whisper_jni.cpp"
)

function(build_instaflow_whisper target_name enable_fp16)
    add_library(${target_name} SHARED ${WHISPER_JNI_SOURCES})

    target_include_directories(${target_name} PRIVATE
        "${WHISPER_DIR}"
        "${WHISPER_DIR}/include"
        "${WHISPER_DIR}/src"
        "${WHISPER_DIR}/ggml/include"
        "${WHISPER_DIR}/ggml/src"
        "${WHISPER_DIR}/ggml/src/ggml-cpu"
    )

    target_compile_definitions(${target_name} PUBLIC GGML_USE_CPU)
    target_compile_definitions(${target_name} PRIVATE WHISPER_VERSION="${WHISPER_VERSION}")

    # Always optimize Whisper/GGML inference kernels (-O3) even in Debug builds so CPU inference does not stall.
    target_compile_options(${target_name} PRIVATE -O3)
    target_link_options(${target_name} PRIVATE "-Wl,-z,max-page-size=16384")

    if(enable_fp16 AND ANDROID_ABI STREQUAL "arm64-v8a")
        target_compile_options(${target_name} PRIVATE -march=armv8.2-a+fp16)
    elseif(ANDROID_ABI STREQUAL "armeabi-v7a")
        target_compile_options(${target_name} PRIVATE -mfpu=vfpv3-d16)
    endif()

    if(NOT CMAKE_BUILD_TYPE STREQUAL "Debug")
        target_compile_options(${target_name} PRIVATE
            -fvisibility=hidden
            -fvisibility-inlines-hidden
            -ffunction-sections
            -fdata-sections
        )
        target_link_options(${target_name} PRIVATE
            -Wl,--gc-sections
            -Wl,--exclude-libs,ALL
        )
    endif()

    target_link_libraries(${target_name} PRIVATE
        ggml
        ${LOG_LIB}
        ${ANDROID_LIB}
    )
endfunction()

if(ANDROID_ABI STREQUAL "arm64-v8a")
    build_instaflow_whisper("instaflow_whisper_v8fp16" TRUE)
endif()
build_instaflow_whisper("instaflow_whisper" FALSE)

# TinyASR Lightweight JNI target (upstream dkaraush/tinyasr, Apache-2.0).
# Links prebuilt libtinyasr.a (compiled via `tools/build_tinyasr_android.sh`, which runs
# `cargo build --release --features c-api --target <triple>`) together with tinyasr_jni.cpp
# into libinstaflow_tinyasr.so. Pass -DREQUIRE_TINYASR=ON in CI to fail loudly if missing.
# Existing whisper.cpp native targets above remain completely unaffected.
option(REQUIRE_TINYASR "Fail CMake configure if TinyASR prebuilt libtinyasr.a is missing" OFF)
set(TINYASR_PREBUILT_LIB "${CMAKE_CURRENT_SOURCE_DIR}/tinyasr/prebuilt/${ANDROID_ABI}/libtinyasr.a")
set(TINYASR_HEADER "${CMAKE_CURRENT_SOURCE_DIR}/tinyasr/include/tinyasr.h")
set(TINYLID_HEADER "${CMAKE_CURRENT_SOURCE_DIR}/tinyasr/include/tinylid.h")
if(EXISTS "${TINYASR_PREBUILT_LIB}" AND EXISTS "${TINYASR_HEADER}" AND EXISTS "${TINYLID_HEADER}")
    message(STATUS "Building TinyASR JNI bridge (libinstaflow_tinyasr.so) for ABI=${ANDROID_ABI}")
    add_library(tinyasr_prebuilt STATIC IMPORTED)
    set_target_properties(tinyasr_prebuilt PROPERTIES IMPORTED_LOCATION "${TINYASR_PREBUILT_LIB}")

    add_library(instaflow_tinyasr SHARED "${CMAKE_CURRENT_SOURCE_DIR}/tinyasr_jni.cpp")
    target_include_directories(instaflow_tinyasr PRIVATE "${CMAKE_CURRENT_SOURCE_DIR}")
    target_compile_options(instaflow_tinyasr PRIVATE -O3)
    target_link_options(instaflow_tinyasr PRIVATE "-Wl,-z,max-page-size=16384")
    if(NOT CMAKE_BUILD_TYPE STREQUAL "Debug")
        target_compile_options(instaflow_tinyasr PRIVATE
            -fvisibility=hidden
            -fvisibility-inlines-hidden
            -ffunction-sections
            -fdata-sections
        )
        target_link_options(instaflow_tinyasr PRIVATE
            -Wl,--gc-sections
            -Wl,--exclude-libs,ALL
        )
    endif()
    target_link_libraries(instaflow_tinyasr PRIVATE
        tinyasr_prebuilt
        ${LOG_LIB}
        ${ANDROID_LIB}
        m
        dl
    )
elseif(REQUIRE_TINYASR)
    message(FATAL_ERROR
        "REQUIRE_TINYASR=ON but TinyASR prebuilt library or headers are missing for ABI=${ANDROID_ABI}: "
        "${TINYASR_PREBUILT_LIB}. Run: bash tools/build_tinyasr_android.sh"
    )
else()
    message(STATUS "Optional TinyASR prebuilt not found for ABI=${ANDROID_ABI} (${TINYASR_PREBUILT_LIB}); skipping libinstaflow_tinyasr.so")
endif()


