cmake_minimum_required(VERSION 3.22.1)

get_filename_component(HANIMEPP_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/../../../../.." ABSOLUTE)
file(READ "${HANIMEPP_ROOT}/VERSION" HANIMEPP_VERSION)
string(STRIP "${HANIMEPP_VERSION}" HANIMEPP_VERSION)

project(hanimepp_native VERSION ${HANIMEPP_VERSION} LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 23)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

include(FetchContent)
set(JSON_BuildTests OFF CACHE BOOL "" FORCE)
set(JSON_Install OFF CACHE BOOL "" FORCE)
FetchContent_Declare(
    nlohmann_json
    GIT_REPOSITORY https://github.com/nlohmann/json.git
    GIT_TAG v3.11.3
    GIT_SHALLOW TRUE
)
FetchContent_MakeAvailable(nlohmann_json)

add_library(hanimepp_native SHARED
    ${HANIMEPP_ROOT}/src/client/http_client_android.cpp
    ${HANIMEPP_ROOT}/src/core/url.cpp
    ${HANIMEPP_ROOT}/src/parser/page_data.cpp
    ${HANIMEPP_ROOT}/src/parser/series_parser.cpp
    ${HANIMEPP_ROOT}/src/platform/android_bridge.cpp
    ${HANIMEPP_ROOT}/src/video/video.cpp
)

target_include_directories(hanimepp_native PRIVATE
    ${HANIMEPP_ROOT}/src
)

target_compile_definitions(hanimepp_native PRIVATE
    HANIMEPP_ANDROID
    HANIMEPP_VERSION="${HANIMEPP_VERSION}"
)

target_compile_options(hanimepp_native PRIVATE
    -Wall
    -Wextra
    -Wpedantic
    -fexceptions
    -frtti
)

target_link_libraries(hanimepp_native PRIVATE
    nlohmann_json::nlohmann_json
    log
)
