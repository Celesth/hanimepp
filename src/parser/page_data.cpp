#include "page_data.hpp"

#include <libxml/HTMLparser.h>
#include <libxml/tree.h>
#include <memory>

namespace hanimepp {
namespace {

struct XmlDocDeleter {
    void operator()(xmlDoc* doc) const noexcept {
        if (doc) xmlFreeDoc(doc);
    }
};
using UniqueXmlDoc = std::unique_ptr<xmlDoc, XmlDocDeleter>;

struct XmlCharDeleter {
    void operator()(xmlChar* ptr) const noexcept {
        if (ptr) xmlFree(ptr);
    }
};
using UniqueXmlChar = std::unique_ptr<xmlChar, XmlCharDeleter>;

struct ParserGuard {
    ParserGuard() { xmlInitParser(); }
    ~ParserGuard() { xmlCleanupParser(); }
    ParserGuard(const ParserGuard&) = delete;
    ParserGuard& operator=(const ParserGuard&) = delete;
};

std::string find_data_page(xmlNode* node) {
    for (xmlNode* cur = node; cur != nullptr; cur = cur->next) {
        if (cur->type == XML_ELEMENT_NODE) {
            UniqueXmlChar prop{xmlGetProp(
                cur,
                reinterpret_cast<const xmlChar*>("data-page")
            )};
            if (prop && prop.get()[0] != '\0') {
                return reinterpret_cast<const char*>(prop.get());
            }
        }
        if (cur->children) {
            if (auto found = find_data_page(cur->children); !found.empty()) {
                return found;
            }
        }
    }
    return {};
}

} // namespace

std::expected<nlohmann::json, ScrapeError> parse_page_data(std::string_view html) {
    static const ParserGuard guard{};

    UniqueXmlDoc doc{htmlReadMemory(
        html.data(),
        static_cast<int>(html.size()),
        "page.html",
        nullptr,
        HTML_PARSE_NOERROR | HTML_PARSE_NOWARNING | HTML_PARSE_NONET
    )};
    if (!doc) {
        return std::unexpected(ScrapeError::ParseFailed);
    }

    xmlNode* root = xmlDocGetRootElement(doc.get());
    if (!root) {
        return std::unexpected(ScrapeError::ParseFailed);
    }

    const std::string data = find_data_page(root);
    if (data.empty()) {
        return std::unexpected(ScrapeError::ParseFailed);
    }

    try {
        return nlohmann::json::parse(data);
    } catch (const nlohmann::json::exception&) {
        return std::unexpected(ScrapeError::ParseFailed);
    }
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
