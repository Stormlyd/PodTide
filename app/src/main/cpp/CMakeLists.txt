cmake_minimum_required(VERSION 3.22.1)

project("podtide_bt_hook")
set(CMAKE_CXX_STANDARD 20)
set(CMAKE_C_STANDARD 11)

add_library(podtide_bt_hook SHARED
        podtide_l2cap_hook.cpp

        xz/xz_crc32.c
        xz/xz_crc64.c
        xz/xz_sha256.c
        xz/xz_dec_stream.c
        xz/xz_dec_lzma2.c
        xz/xz_dec_bcj.c
)

target_include_directories(podtide_bt_hook PRIVATE
        ${CMAKE_CURRENT_SOURCE_DIR}
        ${CMAKE_CURRENT_SOURCE_DIR}/xz
)

target_compile_definitions(podtide_bt_hook PRIVATE
        XZ_DEC_X86
        XZ_DEC_ARM
        XZ_DEC_ARMTHUMB
        XZ_DEC_ARM64
        XZ_DEC_ANY_CHECK
        XZ_USE_CRC64
        XZ_USE_SHA256
        XZ_DEC_CONCATENATED
)

target_compile_options(podtide_bt_hook PRIVATE
        -O2
        -fvisibility=hidden
        -ffunction-sections
        -fdata-sections
)

target_link_options(podtide_bt_hook PRIVATE
        -Wl,--gc-sections
        -Wl,-z,max-page-size=16384
)

target_link_libraries(podtide_bt_hook
        android
        log
)
