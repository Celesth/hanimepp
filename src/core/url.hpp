#pragma once

#include <string>
#include <string_view>

namespace hanimepp {

// Resolve an absolute or relative URL against a base URL. This is a portable
// replacement for libxml2's xmlBuildURI so the same core can run on Android.
std::string resolve_url(std::string_view url, std::string_view base_url);

// Build a search URL for the site query endpoint.
std::string search_url(
    std::string_view query,
    std::string_view base_url = "https://hanime.moe/"
);

} // namespace hanimepp
