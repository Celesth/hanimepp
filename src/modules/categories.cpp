#include "categories.hpp"

#include "site.hpp"

#include <algorithm>
#include <array>
#include <string_view>
#include <unordered_set>

namespace hanimepp {
namespace {

enum class Bucket {
    Videos,
    Series,
    Discover,
    Trending,
    Upcoming,
    Account,
    Site,
    Legal,
    External,
    Other,
};

constexpr std::array<std::string_view, 10> kBucketOrder{
    "Videos",
    "Series",
    "Browse & Search",
    "Trending",
    "Upcoming",
    "Account",
    "Home & Apps",
    "Info & Legal",
    "External",
    "Other",
};

std::string_view host_of(std::string_view url) {
    const auto scheme = url.find("://");
    if (scheme == std::string_view::npos) {
        return {};
    }
    const auto start = scheme + 3;
    const auto end = url.find_first_of("/?#", start);
    return url.substr(start, end == std::string_view::npos ? end : end - start);
}

std::string_view path_of(std::string_view url) {
    const auto scheme = url.find("://");
    const auto start = (scheme == std::string_view::npos) ? 0 : scheme + 3;
    const auto path_start = url.find_first_of('/', start);
    if (path_start == std::string_view::npos) {
        return "/";
    }
    const auto path_end = url.find_first_of("?#", path_start);
    return url.substr(path_start, path_end == std::string_view::npos ? path_end : path_end - path_start);
}

bool starts_with(std::string_view text, std::string_view prefix) {
    return text.size() >= prefix.size() && text.substr(0, prefix.size()) == prefix;
}

bool is_site_host(std::string_view host) {
    return host == "hanime.moe" || host == "www.hanime.moe";
}

bool is_legal_path(std::string_view path) {
    return path == "/contact" || path == "/terms-of-use" || path == "/privacy" ||
           path == "/dmca" || path == "/2257" || path == "/cookies" || path == "/eula";
}

Bucket classify(std::string_view url) {
    const auto host = host_of(url);
    if (!is_site_host(host)) {
        return Bucket::External;
    }

    const auto path = path_of(url);
    if (starts_with(path, "/videos/")) return Bucket::Videos;
    if (starts_with(path, "/series/")) return Bucket::Series;
    if (path == "/browse" || starts_with(path, "/search") || path == "/random") {
        return Bucket::Discover;
    }
    if (path == "/trending") return Bucket::Trending;
    if (path == "/upcoming") return Bucket::Upcoming;
    if (path == "/login" || path == "/register") return Bucket::Account;
    if (path == "/" || path == "/apps") return Bucket::Site;
    if (is_legal_path(path)) return Bucket::Legal;
    return Bucket::Other;
}

} // namespace

std::vector<Category> categorize_links(const std::vector<std::string>& urls) {
    std::array<std::vector<std::string>, kBucketOrder.size()> buckets;
    std::unordered_set<std::string> seen;
    seen.reserve(urls.size());

    for (const auto& url : urls) {
        if (!seen.insert(url).second) {
            continue;
        }
        const auto bucket = static_cast<std::size_t>(classify(url));
        buckets[bucket].push_back(url);
    }

    std::vector<Category> categories;
    for (std::size_t i = 0; i < kBucketOrder.size(); ++i) {
        if (buckets[i].empty()) {
            continue;
        }
        categories.push_back(Category{
            std::string{kBucketOrder[i]},
            std::move(buckets[i]),
        });
    }
    return categories;
}

} // namespace hanimepp
