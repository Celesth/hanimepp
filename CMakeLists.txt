cmake_minimum_required(VERSION 3.25)
project(hanimepp LANGUAGES CXX)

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

add_executable(hanimepp
    src/main.cpp
    src/client/http_client.cpp
    src/parser/html_parser.cpp
    src/modules/categories.cpp
    src/ui/tui.cpp
)
target_link_libraries(hanimepp PRIVATE cpr::cpr LibXml2::LibXml2)

if(MSVC)
    target_compile_options(hanimepp PRIVATE /W4)
else()
    target_compile_options(hanimepp PRIVATE -Wall -Wextra -Wpedantic)
endif()
