cmake_minimum_required(VERSION 3.22.1)
project(sovereign_vosk LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

find_library(log-lib log)
find_library(android-lib android)

# 2. Sovereign Vosk STT JNI (Offline Speech Recognition)
set(VOSK_DIR "${CMAKE_CURRENT_SOURCE_DIR}/third_party/vosk")
add_library(sovereign_vosk SHARED
    vosk_jni.cpp
)

set(VOSK_HEADER "${VOSK_DIR}/include/vosk_api.h")
set(VOSK_LIB_JNILIBS "${CMAKE_CURRENT_SOURCE_DIR}/../jniLibs/${ANDROID_ABI}/libvosk.so")
set(VOSK_LIB_THIRD_PARTY "${VOSK_DIR}/jni/${ANDROID_ABI}/libvosk.so")

if(EXISTS "${VOSK_LIB_JNILIBS}")
    set(VOSK_LIB "${VOSK_LIB_JNILIBS}")
elseif(EXISTS "${VOSK_LIB_THIRD_PARTY}")
    set(VOSK_LIB "${VOSK_LIB_THIRD_PARTY}")
else()
    set(VOSK_LIB "")
endif()

if(EXISTS "${VOSK_HEADER}" AND NOT "${VOSK_LIB}" STREQUAL "")
    message(STATUS "Sovereign Shell: Linking sovereign_vosk with Vosk STT (${VOSK_LIB}) for ${ANDROID_ABI}")
    add_library(vosk_prebuilt SHARED IMPORTED)
    set_target_properties(vosk_prebuilt PROPERTIES
        IMPORTED_LOCATION "${VOSK_LIB}"
        IMPORTED_NO_SONAME TRUE
    )
    target_compile_definitions(sovereign_vosk PRIVATE SOVEREIGN_HAS_VOSK=1)
    target_include_directories(sovereign_vosk PRIVATE "${VOSK_DIR}/include")
    target_link_libraries(sovereign_vosk PRIVATE
        vosk_prebuilt
        ${log-lib}
        ${android-lib}
    )
else()
    message(STATUS "Sovereign Shell: Vosk header/lib not found (header=${VOSK_HEADER}, lib=${VOSK_LIB}); building sovereign_vosk in fallback mode")
    target_compile_definitions(sovereign_vosk PRIVATE SOVEREIGN_HAS_VOSK=0)
    target_link_libraries(sovereign_vosk PRIVATE
        ${log-lib}
        ${android-lib}
    )
endif()
