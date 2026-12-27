cmake_minimum_required(VERSION 3.25)

file(READ "${CMAKE_CURRENT_SOURCE_DIR}/VERSION" HANIMEPP_VERSION)
string(STRIP "${HANIMEPP_VERSION}" HANIMEPP_VERSION)

project(hanimepp VERSION ${HANIMEPP_VERSION} LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 23)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)
set(CMAKE_EXPORT_COMPILE_COMMANDS ON)

include(FetchContent)

option(CPR_USE_SYSTEM_CURL "Use system curl" ON)
option(CPR_BUILD_TESTS "Build cpr tests" OFF)

FetchContent_Declare(
    cpr
    GIT_REPOSITORY https://github.com/libcpr/cpr.git
    GIT_TAG 1.15.1
    GIT_SHALLOW TRUE
)
FetchContent_MakeAvailable(cpr)

find_package(LibXml2 REQUIRED)
find_package(JPEG REQUIRED)
find_package(PNG REQUIRED)
find_package(nlohmann_json REQUIRED)
find_package(PkgConfig REQUIRED)
pkg_check_modules(SIXEL REQUIRED IMPORTED_TARGET libsixel)

add_executable(hanimepp
    src/main.cpp
    src/client/http_client.cpp
    src/core/url.cpp
    src/parser/html_parser.cpp
    src/parser/page_data.cpp
    src/parser/series_parser.cpp
    src/modules/cache.cpp
    src/modules/categories.cpp
    src/modules/feed.cpp
    src/ui/image.cpp
    src/ui/tui.cpp
    src/video/video.cpp
)
target_link_libraries(hanimepp PRIVATE
    cpr::cpr
    LibXml2::LibXml2
    JPEG::JPEG
    PNG::PNG
    nlohmann_json::nlohmann_json
    PkgConfig::SIXEL
)
target_compile_definitions(hanimepp PRIVATE HANIMEPP_VERSION="${HANIMEPP_VERSION}")

if(MSVC)
    target_compile_options(hanimepp PRIVATE /W4)
else()
    target_compile_options(hanimepp PRIVATE -Wall -Wextra -Wpedantic)
endif()
