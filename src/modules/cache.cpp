#include "cache.hpp"

#include "../client/http_client.hpp"

#include <cstdint>
#include <cstdlib>
#include <fstream>
#include <iomanip>
#include <sstream>
#include <system_error>
#include <unistd.h>

namespace hanimepp {
namespace {

std::uint64_t fnv1a64(std::string_view text) {
    std::uint64_t hash = 1469598103934665603ULL;
    for (const unsigned char ch : text) {
        hash ^= ch;
        hash *= 1099511628211ULL;
    }
    return hash;
}

std::string extension_for_url(std::string_view url) {
    const auto query = url.find_first_of("?#");
    const auto path = url.substr(0, query);
    const auto dot = path.find_last_of('.');
    if (dot == std::string_view::npos) {
        return ".img";
    }
    const auto ext = path.substr(dot + 1);
    if (ext.empty() || ext.size() > 5) {
        return ".img";
    }
    for (const char ch : ext) {
        if (!((ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z') ||
              (ch >= '0' && ch <= '9'))) {
            return ".img";
        }
    }
    return "." + std::string{ext};
}

std::filesystem::path config_base() {
    if (const char* xdg = std::getenv("XDG_CONFIG_HOME"); xdg != nullptr && xdg[0] != '\0') {
        return std::filesystem::path{xdg};
    }
    if (const char* home = std::getenv("HOME"); home != nullptr && home[0] != '\0') {
        return std::filesystem::path{home} / ".config";
    }
    return std::filesystem::temp_directory_path();
}

std::expected<std::string, ScrapeError> read_nonempty_file(const std::filesystem::path& path) {
    std::error_code ec;
    if (!std::filesystem::exists(path, ec) || ec) {
        return std::unexpected(ScrapeError::FetchFailed);
    }
    std::ifstream input(path, std::ios::binary);
    if (!input) {
        return std::unexpected(ScrapeError::FetchFailed);
    }
    std::string data{
        std::istreambuf_iterator<char>(input),
        std::istreambuf_iterator<char>()
    };
    if (data.empty()) {
        return std::unexpected(ScrapeError::FetchFailed);
    }
    return data;
}

bool write_file(const std::filesystem::path& path, std::string_view data) {
    std::ofstream output(path, std::ios::binary | std::ios::trunc);
    if (!output) {
        return false;
    }
    output.write(data.data(), static_cast<std::streamsize>(data.size()));
    output.close();
    return static_cast<bool>(output);
}

std::filesystem::path store_file(
    const std::filesystem::path& cache_path,
    std::string_view data
) {
    std::error_code ec;
    std::filesystem::create_directories(cache_path.parent_path(), ec);
    if (!ec) {
        const auto temp = cache_path.string() + ".tmp." + std::to_string(getpid());
        if (write_file(temp, data)) {
            std::filesystem::rename(temp, cache_path, ec);
            if (!ec) {
                return cache_path;
            }
        }
        std::filesystem::remove(temp, ec);
    }

    // Fallback for a read-only config directory: keep the file somewhere mpv
    // can still read for this run.
    const auto fallback = std::filesystem::temp_directory_path() /
                          ("hanimepp-" + cache_path.filename().string());
    if (write_file(fallback, data)) {
        return fallback;
    }
    return {};
}

} // namespace

std::filesystem::path image_cache_dir() {
    return config_base() / "hanimepp" / "cache";
}

std::filesystem::path image_cache_path(std::string_view url) {
    std::ostringstream name;
    name << std::hex << std::setfill('0') << std::setw(16) << fnv1a64(url)
         << extension_for_url(url);
    return image_cache_dir() / name.str();
}

namespace {
std::filesystem::path page_cache_path(std::string_view url) {
    std::ostringstream name;
    name << std::hex << std::setfill('0') << std::setw(16) << fnv1a64(url) << ".html";
    return image_cache_dir() / name.str();
}

bool is_fresh(const std::filesystem::path& path, std::chrono::seconds max_age) {
    std::error_code ec;
    const auto modified = std::filesystem::last_write_time(path, ec);
    if (ec) {
        return false;
    }
    const auto age = std::chrono::duration_cast<std::chrono::seconds>(
        std::filesystem::file_time_type::clock::now() - modified
    );
    return age <= max_age;
}
} // namespace

std::expected<std::string, ScrapeError> load_or_fetch_image(std::string_view url) {
    const auto path = image_cache_path(url);
    if (auto cached = read_nonempty_file(path)) {
        return cached;
    }

    auto fetched = fetch_bytes(url);
    if (!fetched) {
        return std::unexpected(fetched.error());
    }
    (void)store_file(path, *fetched);
    return *fetched;
}

std::expected<std::string, ScrapeError> load_or_fetch_html(
    std::string_view url,
    std::chrono::seconds max_age,
    bool force_refresh
) {
    const auto path = page_cache_path(url);
    auto cached = read_nonempty_file(path);
    if (!force_refresh && cached && is_fresh(path, max_age)) {
        return cached;
    }

    auto fetched = fetch_html(url);
    if (!fetched) {
        // Keep serving stale cached pages when the network is unavailable.
        if (cached) {
            return cached;
        }
        return std::unexpected(fetched.error());
    }
    (void)store_file(path, *fetched);
    return fetched;
}

std::expected<std::filesystem::path, ScrapeError> cache_file(
    std::string_view url,
    std::string_view referer
) {
    const auto path = image_cache_path(url);
    if (auto cached = read_nonempty_file(path)) {
        return path;
    }

    auto fetched = fetch_bytes(url, referer);
    if (!fetched) {
        return std::unexpected(fetched.error());
    }
    const auto stored = store_file(path, *fetched);
    if (stored.empty()) {
        return std::unexpected(ScrapeError::FetchFailed);
    }
    return stored;
}

} // namespace hanimepp
