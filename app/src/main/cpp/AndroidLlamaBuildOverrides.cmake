# Applied after the nested llama.cpp project() call, before ggml is configured.
# The upstream Android sample enables KleidiAI for arm64-v8a unconditionally.
# Its optional release archive is not required for the generic ARM/NEON backend
# and can be blocked by CI or restricted networks. Keep it opt-in.
if(PROJECT_NAME STREQUAL "llama.cpp" AND ANDROID_ABI STREQUAL "arm64-v8a")
    if(NOT MISS_MINUTES_ENABLE_KLEIDIAI)
        message(STATUS "Miss Minutes: KleidiAI disabled; using built-in ARM64/NEON CPU kernels.")
        set(GGML_CPU_KLEIDIAI OFF)
    else()
        message(STATUS "Miss Minutes: KleidiAI enabled by Gradle property.")
    endif()
endif()
