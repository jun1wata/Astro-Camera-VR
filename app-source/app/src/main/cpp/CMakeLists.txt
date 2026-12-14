cmake_minimum_required(VERSION 3.22.1)
project(AstroCameraNative LANGUAGES C CXX)

add_library(asi_avr SHARED "../../../../camera-adapter/zwo/asi_serial.c")
target_include_directories(asi_avr SYSTEM PRIVATE "${ASTRO_ASI_SDK}/include")
target_link_libraries(asi_avr PRIVATE dl)

if(NOT ANDROID OR NOT ANDROID_ABI STREQUAL "arm64-v8a")
    message(FATAL_ERROR "Astro Camera VR camera adapter targets Android arm64-v8a")
endif()

# Compile with the selected NDK's headers and link its verified shared runtime.
set(ASTRO_STANDARD_HEADERS "${CMAKE_SYSROOT}/usr/include/c++/v1")
set(ASTRO_QHY_ARM "${ASTRO_QHY_SDK}/arm64-v8a")
function(astro_vendor_input target kind filename)
    add_library(${target} ${kind} IMPORTED)
    set_property(TARGET ${target} PROPERTY IMPORTED_LOCATION "${ASTRO_QHY_ARM}/${filename}")
endfunction()

astro_vendor_input(qhy_archive STATIC libqhyccd.a)
add_library(android_libusb SHARED IMPORTED)
set_property(TARGET android_libusb PROPERTY IMPORTED_LOCATION "${ASTRO_ANDROID_LIBUSB}")
add_library(android_cxx SHARED IMPORTED)
set_property(TARGET android_cxx PROPERTY IMPORTED_LOCATION "${ASTRO_ANDROID_LIBCXX}")

set(adapter "${CMAKE_CURRENT_LIST_DIR}/../../../../camera-adapter/qhy")
add_library(qhycamera SHARED "${adapter}/camera.cpp" "${adapter}/camera_jni.cpp")
target_include_directories(qhycamera SYSTEM PRIVATE "${ASTRO_QHY_SDK}/include")
target_link_libraries(qhycamera PRIVATE qhy_archive android_libusb android_cxx log android)

# Keep the camera adapter's existing code generation in the release variant.
target_compile_options(qhycamera PRIVATE $<$<CONFIG:Release,RelWithDebInfo>:-O0>)

add_library(qhypreview SHARED preview_pipeline.cpp preview_pipeline_jni.cpp
    preview_color.cpp raw_histogram.cpp raw_histogram_jni.cpp)
target_compile_options(qhypreview PRIVATE -O3)
target_link_libraries(qhypreview PRIVATE android_cxx)

foreach(target qhycamera qhypreview)
    target_compile_features(${target} PRIVATE cxx_std_17)
    target_include_directories(${target} SYSTEM PRIVATE "${ASTRO_STANDARD_HEADERS}")
    target_compile_options(${target} PRIVATE -Wall -Wextra $<$<CONFIG:Release,RelWithDebInfo>:-UNDEBUG>)
    # RelWithDebInfo and Release discard unused sections by default. Preserve the
    # reviewed native payload, including embedded QHY firmware.
    target_link_options(${target} PRIVATE -Wl,--no-undefined
        $<$<CONFIG:Release,RelWithDebInfo>:-Wl,--no-gc-sections>)
endforeach()
