#pragma once

#include <string>
#include <string_view>

namespace hanimepp {

// Resolve an absolute or relative URL against a base URL. This is a portable
// replacement for libxml2's xmlBuildURI so the same core can run on Android.
std::string resolve_url(std::string_view url, std::string_view base_url);

} // namespace hanimepp
