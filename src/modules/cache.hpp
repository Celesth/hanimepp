#pragma once

#include "../modules/scraper_error.hpp"

#include <chrono>
#include <expected>
#include <filesystem>
#include <string>
#include <string_view>

namespace hanimepp {

// Image cache lives under ~/.config/hanimepp/cache (or $XDG_CONFIG_HOME).
std::filesystem::path image_cache_dir();
std::filesystem::path image_cache_path(std::string_view url);

// Load an image from the disk cache, or fetch it (through the rate-limited
// HTTP client) and save it there before returning the bytes.
std::expected<std::string, ScrapeError> load_or_fetch_image(std::string_view url);

// Ensure a downloadable file (e.g. a subtitle) exists in the cache and return
// its path so external programs like mpv can open it directly.
std::expected<std::filesystem::path, ScrapeError> cache_file(
    std::string_view url,
    std::string_view referer = {}
);

// Cache HTML pages (titles/metadata) under the same config cache directory.
// Stale entries are refreshed after max_age unless force_refresh is set.
std::expected<std::string, ScrapeError> load_or_fetch_html(
    std::string_view url,
    std::chrono::seconds max_age = std::chrono::minutes(10),
    bool force_refresh = false
);

} // namespace hanimepp
