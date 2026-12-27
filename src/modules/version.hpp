#pragma once

#include <string_view>

// Keep in sync with the repository root VERSION file. CMake overrides this
// from VERSION when building the Linux binary.
#ifndef HANIMEPP_VERSION
#define HANIMEPP_VERSION "0.3.0"
#endif

namespace hanimepp {

inline constexpr std::string_view kVersion = HANIMEPP_VERSION;
inline constexpr std::string_view kUserAgent =
    "Mozilla/5.0 (compatible; hanimepp/" HANIMEPP_VERSION ")";

} // namespace hanimepp
