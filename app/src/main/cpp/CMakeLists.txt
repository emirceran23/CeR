cmake_minimum_required(VERSION 3.22.1)

project("cer" VERSION 1.0.0 LANGUAGES C CXX)

set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED true)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED true)

# Path to llama.cpp source
set(LLAMA_DIR ${CMAKE_CURRENT_LIST_DIR}/llama)

# Architecture-specific settings (matching official llama.android)
if(DEFINED ANDROID_ABI)
    message(STATUS "Detected Android ABI: ${ANDROID_ABI}")
    if(ANDROID_ABI STREQUAL "arm64-v8a")
        set(GGML_SYSTEM_ARCH "ARM")
        # Disable KleidiAI to avoid download issues
        set(GGML_CPU_KLEIDIAI OFF CACHE BOOL "" FORCE)
        set(GGML_OPENMP ON CACHE BOOL "" FORCE)
    elseif(ANDROID_ABI STREQUAL "x86_64")
        set(GGML_SYSTEM_ARCH "x86")
        set(GGML_CPU_KLEIDIAI OFF CACHE BOOL "" FORCE)
        set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
    endif()
endif()

# llama.cpp build options
set(LLAMA_BUILD_COMMON ON CACHE BOOL "build common utils library" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "build tests" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "build examples" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "build server example" FORCE)
set(LLAMA_HTTPLIB OFF CACHE BOOL "llama: httplib" FORCE)

# Add llama.cpp as a subdirectory
add_subdirectory(${LLAMA_DIR} llama_build)

# Our native library
add_library(cer SHARED native-lib.cpp)

target_compile_definitions(cer PRIVATE
    GGML_SYSTEM_ARCH=${GGML_SYSTEM_ARCH}
)

target_include_directories(cer PRIVATE
    ${LLAMA_DIR}
    ${LLAMA_DIR}/src
    ${LLAMA_DIR}/include
    ${LLAMA_DIR}/common
    ${LLAMA_DIR}/ggml/include
    ${LLAMA_DIR}/ggml/src
)

target_link_libraries(cer
    llama
    common
    android
    log
)
