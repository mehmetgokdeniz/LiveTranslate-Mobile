cmake_minimum_required(VERSION 3.22.1)
project("livetranslate_opus" LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_library(
    livetranslate_opus
    SHARED
    opus_encoder_jni.cpp
)

# Link vendored Xiph libopus when placed in third_party/opus/ (production release build)
set(OPUS_VENDOR_DIR "${CMAKE_CURRENT_SOURCE_DIR}/third_party/opus")
if(EXISTS "${OPUS_VENDOR_DIR}/CMakeLists.txt")
    set(OPUS_BUILD_SHARED_LIBRARY OFF CACHE BOOL "" FORCE)
    set(OPUS_BUILD_PROGRAMS OFF CACHE BOOL "" FORCE)
    set(OPUS_BUILD_TESTING OFF CACHE BOOL "" FORCE)
    add_subdirectory("${OPUS_VENDOR_DIR}" opus_build EXCLUDE_FROM_ALL)
    target_compile_definitions(livetranslate_opus PRIVATE HAVE_LIBOPUS=1)
    target_link_libraries(livetranslate_opus PRIVATE opus)
endif()

find_library(log-lib log)
target_link_libraries(livetranslate_opus PRIVATE ${log-lib})
