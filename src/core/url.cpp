#include "url.hpp"

#include <cctype>
#include <string>
#include <vector>

namespace hanimepp {
namespace {

bool is_scheme_char(char ch, bool first) {
    const bool alpha = (ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z');
    if (first) {
        return alpha;
    }
    return alpha || (ch >= '0' && ch <= '9') || ch == '+' || ch == '-' || ch == '.';
}

bool has_scheme(std::string_view url) {
    if (url.empty() || !is_scheme_char(url.front(), true)) {
        return false;
    }
    for (std::size_t i = 1; i < url.size(); ++i) {
        const char ch = url[i];
        if (ch == ':') {
            return true;
        }
        if (!is_scheme_char(ch, false)) {
            return false;
        }
    }
    return false;
}

std::string normalize_path(std::string_view path) {
    std::vector<std::string_view> segments;
    bool trailing_slash = !path.empty() && path.back() == '/';

    std::size_t offset = 0;
    while (offset <= path.size()) {
        const std::size_t slash = path.find('/', offset);
        const std::string_view segment = path.substr(
            offset,
            slash == std::string_view::npos ? path.size() - offset : slash - offset
        );
        if (segment == "..") {
            if (!segments.empty()) {
                segments.pop_back();
            }
        } else if (!segment.empty() && segment != ".") {
            segments.push_back(segment);
        }
        if (slash == std::string_view::npos) {
            break;
        }
        offset = slash + 1;
    }

    std::string result;
    for (const auto segment : segments) {
        result.push_back('/');
        result.append(segment);
    }
    if (result.empty()) {
        result = "/";
    } else if (trailing_slash) {
        result.push_back('/');
    }
    return result;
}

std::string normalize_url(std::string_view url) {
    const auto scheme_end = url.find("://");
    if (scheme_end == std::string_view::npos) {
        return std::string{url};
    }
    const auto authority_end = url.find_first_of("/?#", scheme_end + 3);
    if (authority_end == std::string_view::npos) {
        return std::string{url};
    }

    const std::string_view prefix = url.substr(0, authority_end);
    const std::string_view rest = url.substr(authority_end);
    const auto suffix_start = rest.find_first_of("?#");
    const std::string_view path = rest.substr(0, suffix_start);
    const std::string_view suffix = suffix_start == std::string_view::npos
        ? std::string_view{}
        : rest.substr(suffix_start);

    std::string result{prefix};
    if (path.empty()) {
        result.push_back('/');
    } else {
        result += normalize_path(path);
    }
    result.append(suffix);
    return result;
}

std::string percent_encode(std::string_view text) {
    static constexpr char kHex[] = "0123456789ABCDEF";
    std::string out;
    out.reserve(text.size());
    for (const unsigned char ch : text) {
        const bool unreserved =
            (ch >= 'A' && ch <= 'Z') || (ch >= 'a' && ch <= 'z') ||
            (ch >= '0' && ch <= '9') || ch == '-' || ch == '_' || ch == '.' || ch == '~';
        if (unreserved) {
            out.push_back(static_cast<char>(ch));
        } else if (ch == ' ') {
            out += "%20";
        } else {
            out.push_back('%');
            out.push_back(kHex[ch >> 4]);
            out.push_back(kHex[ch & 0x0F]);
        }
    }
    return out;
}

} // namespace

std::string resolve_url(std::string_view url, std::string_view base_url) {
    if (url.empty()) {
        return {};
    }

    // Already absolute (including non-web schemes such as data: or mailto:).
    if (has_scheme(url)) {
        return std::string{url};
    }

    // Protocol-relative URL: inherit the base scheme.
    if (url.starts_with("//")) {
        const auto scheme_end = base_url.find(':');
        if (scheme_end == std::string_view::npos) {
            return std::string{url};
        }
        return std::string{base_url.substr(0, scheme_end)} + ":" + std::string{url};
    }

    const auto base_scheme_end = base_url.find("://");
    if (base_scheme_end == std::string_view::npos) {
        return std::string{url};
    }
    const auto authority_start = base_scheme_end + 3;
    const auto authority_end = base_url.find_first_of("/?#", authority_start);
    const std::string_view origin = authority_end == std::string_view::npos
        ? base_url
        : base_url.substr(0, authority_end);

    // Root-relative URL.
    if (url.starts_with("/")) {
        return normalize_url(std::string{origin} + std::string{url});
    }

    // Same-document fragment or query relative to the base.
    if (url.starts_with("#")) {
        const auto fragment = base_url.find('#');
        const std::string_view without_fragment = fragment == std::string_view::npos
            ? base_url
            : base_url.substr(0, fragment);
        return std::string{without_fragment} + std::string{url};
    }
    if (url.starts_with("?")) {
        const auto query = base_url.find_first_of("?#");
        const std::string_view without_query = query == std::string_view::npos
            ? base_url
            : base_url.substr(0, query);
        return std::string{without_query} + std::string{url};
    }

    // Relative URL: replace everything after the last '/' of the base path.
    const auto base_query = base_url.find_first_of("?#");
    const std::string_view base_without_query = base_query == std::string_view::npos
        ? base_url
        : base_url.substr(0, base_query);
    const auto last_slash = base_without_query.rfind('/');
    std::string merged;
    if (last_slash != std::string_view::npos && last_slash >= authority_start) {
        merged.assign(base_without_query.substr(0, last_slash + 1));
    } else {
        merged.assign(origin);
        merged.push_back('/');
    }
    merged.append(url);
    return normalize_url(merged);
}

std::string search_url(std::string_view query, std::string_view base_url) {
    const auto first = query.find_first_not_of(" \t\r\n");
    if (first == std::string_view::npos) {
        return {};
    }
    const auto last = query.find_last_not_of(" \t\r\n");
    const std::string_view trimmed = query.substr(first, last - first + 1);

    // A pasted search URL (e.g. https://hanime.moe/search?q=...) can be used
    // as-is; plain queries are encoded into the site's /search?q= endpoint.
    if ((trimmed.starts_with("http://") || trimmed.starts_with("https://")) &&
        trimmed.find("/search") != std::string_view::npos) {
        return std::string{trimmed};
    }

    std::string base{base_url};
    while (!base.empty() && base.back() == '/') {
        base.pop_back();
    }
    if (base.empty()) {
        base = "https://hanime.moe";
    }
    return base + "/search?q=" + percent_encode(trimmed);
}

} // namespace hanimepp
