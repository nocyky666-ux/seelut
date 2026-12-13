cmake_minimum_required(VERSION 3.22.1)
project("seelut_color" LANGUAGES CXX)

add_library(
    seelut_color
    SHARED
    color_core.cpp
    jni_color_engine.cpp
)

target_include_directories(seelut_color PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})

find_library(log-lib log)
find_library(jnigraphics-lib jnigraphics)

target_link_libraries(
    seelut_color
    ${log-lib}
    ${jnigraphics-lib}
)
