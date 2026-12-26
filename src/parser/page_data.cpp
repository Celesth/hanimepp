#include "page_data.hpp"

#include <cctype>
#include <string>
#include <string_view>

namespace hanimepp {
namespace {

void append_utf8(std::string& out, unsigned long codepoint) {
    if (codepoint <= 0x7F) {
        out.push_back(static_cast<char>(codepoint));
    } else if (codepoint <= 0x7FF) {
        out.push_back(static_cast<char>(0xC0 | (codepoint >> 6)));
        out.push_back(static_cast<char>(0x80 | (codepoint & 0x3F)));
    } else if (codepoint <= 0xFFFF) {
        out.push_back(static_cast<char>(0xE0 | (codepoint >> 12)));
        out.push_back(static_cast<char>(0x80 | ((codepoint >> 6) & 0x3F)));
        out.push_back(static_cast<char>(0x80 | (codepoint & 0x3F)));
    } else if (codepoint <= 0x10FFFF) {
        out.push_back(static_cast<char>(0xF0 | (codepoint >> 18)));
        out.push_back(static_cast<char>(0x80 | ((codepoint >> 12) & 0x3F)));
        out.push_back(static_cast<char>(0x80 | ((codepoint >> 6) & 0x3F)));
        out.push_back(static_cast<char>(0x80 | (codepoint & 0x3F)));
    }
}

std::string decode_html_entities(std::string_view raw) {
    std::string out;
    out.reserve(raw.size());

    std::size_t i = 0;
    while (i < raw.size()) {
        if (raw[i] != '&') {
            out.push_back(raw[i]);
            ++i;
            continue;
        }
        const auto semi = raw.find(';', i + 1);
        if (semi == std::string_view::npos || semi - i > 24) {
            out.push_back(raw[i]);
            ++i;
            continue;
        }
        const std::string_view entity = raw.substr(i + 1, semi - i - 1);
        if (entity == "quot") {
            out.push_back('"');
        } else if (entity == "apos") {
            out.push_back('\'');
        } else if (entity == "amp") {
            out.push_back('&');
        } else if (entity == "lt") {
            out.push_back('<');
        } else if (entity == "gt") {
            out.push_back('>');
        } else if (!entity.empty() && entity.front() == '#') {
            bool ok = false;
            unsigned long codepoint = 0;
            if (entity.size() > 2 && (entity[1] == 'x' || entity[1] == 'X')) {
                ok = true;
                for (std::size_t j = 2; j < entity.size(); ++j) {
                    const char ch = entity[j];
                    if (ch >= '0' && ch <= '9') {
                        codepoint = codepoint * 16 + static_cast<unsigned long>(ch - '0');
                    } else if (ch >= 'a' && ch <= 'f') {
                        codepoint = codepoint * 16 + static_cast<unsigned long>(ch - 'a' + 10);
                    } else if (ch >= 'A' && ch <= 'F') {
                        codepoint = codepoint * 16 + static_cast<unsigned long>(ch - 'A' + 10);
                    } else {
                        ok = false;
                        break;
                    }
                    if (codepoint > 0x10FFFF) {
                        ok = false;
                        break;
                    }
                }
            } else if (entity.size() > 1) {
                ok = true;
                for (std::size_t j = 1; j < entity.size(); ++j) {
                    const char ch = entity[j];
                    if (ch < '0' || ch > '9') {
                        ok = false;
                        break;
                    }
                    codepoint = codepoint * 10 + static_cast<unsigned long>(ch - '0');
                    if (codepoint > 0x10FFFF) {
                        ok = false;
                        break;
                    }
                }
            }
            if (ok) {
                append_utf8(out, codepoint);
            } else {
                out.append(raw.substr(i, semi - i + 1));
            }
        } else {
            out.append(raw.substr(i, semi - i + 1));
        }
        i = semi + 1;
    }
    return out;
}

bool is_attr_boundary(char ch) {
    return !(std::isalnum(static_cast<unsigned char>(ch)) || ch == '-' || ch == '_' || ch == ':');
}

} // namespace

std::expected<nlohmann::json, ScrapeError> parse_page_data(std::string_view html) {
    static constexpr std::string_view key = "data-page";

    std::size_t search_from = 0;
    while (search_from < html.size()) {
        const auto pos = html.find(key, search_from);
        if (pos == std::string_view::npos) {
            break;
        }
        search_from = pos + key.size();
        if (pos > 0 && !is_attr_boundary(html[pos - 1])) {
            continue;
        }

        std::size_t i = pos + key.size();
        while (i < html.size() && std::isspace(static_cast<unsigned char>(html[i]))) {
            ++i;
        }
        if (i >= html.size() || html[i] != '=') {
            continue;
        }
        ++i;
        while (i < html.size() && std::isspace(static_cast<unsigned char>(html[i]))) {
            ++i;
        }
        if (i >= html.size()) {
            break;
        }

        std::string_view raw;
        const char quote = html[i];
        if (quote == '"' || quote == '\'') {
            ++i;
            const auto end = html.find(quote, i);
            if (end == std::string_view::npos) {
                break;
            }
            raw = html.substr(i, end - i);
            search_from = end + 1;
        } else {
            const auto start = i;
            while (i < html.size() &&
                   !std::isspace(static_cast<unsigned char>(html[i])) &&
                   html[i] != '>') {
                ++i;
            }
            raw = html.substr(start, i - start);
            search_from = i;
        }

        if (raw.empty()) {
            continue;
        }
        const std::string decoded = decode_html_entities(raw);
        if (decoded.empty() || decoded.front() != '{') {
            continue;
        }
        try {
            auto parsed = nlohmann::json::parse(decoded);
            if (parsed.is_object()) {
                return parsed;
            }
        } catch (const nlohmann::json::exception&) {
            // Try the next data-page attribute if this one wasn't valid JSON.
        }
    }

    return std::unexpected(ScrapeError::ParseFailed);
}

std::string json_text(const nlohmann::json& object, const char* key) {
    if (!object.is_object()) {
        return {};
    }
    const auto it = object.find(key);
    if (it == object.end() || it->is_null()) {
        return {};
    }
    if (it->is_string()) {
        return it->get<std::string>();
    }
    if (it->is_boolean()) {
        return it->get<bool>() ? "true" : "false";
    }
    if (it->is_number_integer()) {
        return std::to_string(it->get<long long>());
    }
    if (it->is_number_unsigned()) {
        return std::to_string(it->get<unsigned long long>());
    }
    return {};
}

} // namespace hanimepp
