#include "html_parser.hpp"
#include "../core/url.hpp"

#include <libxml/HTMLparser.h>
#include <libxml/xpath.h>

#include <memory>
#include <unordered_set>

namespace hanimepp {
namespace {

struct XmlDocDeleter {
    void operator()(xmlDoc* doc) const noexcept {
        if (doc) xmlFreeDoc(doc);
    }
};
using UniqueXmlDoc = std::unique_ptr<xmlDoc, XmlDocDeleter>;

struct XmlXPathCtxDeleter {
    void operator()(xmlXPathContext* ctx) const noexcept {
        if (ctx) xmlXPathFreeContext(ctx);
    }
};
using UniqueXmlXPathCtx = std::unique_ptr<xmlXPathContext, XmlXPathCtxDeleter>;

struct XmlXPathObjDeleter {
    void operator()(xmlXPathObject* obj) const noexcept {
        if (obj) xmlXPathFreeObject(obj);
    }
};
using UniqueXmlXPathObj = std::unique_ptr<xmlXPathObject, XmlXPathObjDeleter>;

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

std::string get_attr(xmlNode* node, const char* name) {
    UniqueXmlChar prop{xmlGetProp(node, reinterpret_cast<const xmlChar*>(name))};
    if (!prop) {
        return {};
    }
    return reinterpret_cast<const char*>(prop.get());
}

std::string node_text(xmlNode* node) {
    UniqueXmlChar content{xmlNodeGetContent(node)};
    if (!content) {
        return {};
    }
    std::string text = reinterpret_cast<const char*>(content.get());
    const auto first = text.find_first_not_of(" \t\r\n");
    if (first == std::string::npos) {
        return {};
    }
    const auto last = text.find_last_not_of(" \t\r\n");
    return text.substr(first, last - first + 1);
}

xmlNode* find_descendant(xmlNode* node, const char* tag) {
    for (xmlNode* cur = node; cur != nullptr; cur = cur->next) {
        if (cur->type == XML_ELEMENT_NODE &&
            xmlStrcasecmp(cur->name, reinterpret_cast<const xmlChar*>(tag)) == 0) {
            return cur;
        }
        if (cur->children) {
            if (xmlNode* found = find_descendant(cur->children, tag); found != nullptr) {
                return found;
            }
        }
    }
    return nullptr;
}

bool path_starts_with(std::string_view url, std::string_view prefix) {
    const auto scheme = url.find("://");
    const auto start = (scheme == std::string_view::npos) ? 0 : scheme + 3;
    const auto path_start = url.find('/', start);
    return path_start != std::string_view::npos && url.substr(path_start).starts_with(prefix);
}

} // namespace

std::expected<std::vector<std::string>, ScrapeError> extract_links(
    std::string_view html,
    std::string_view base_url
) {
    static const ParserGuard guard{};

    std::string base_str{base_url};
    UniqueXmlDoc doc{htmlReadMemory(
        html.data(),
        static_cast<int>(html.size()),
        base_str.c_str(),
        nullptr,
        HTML_PARSE_NOERROR | HTML_PARSE_NOWARNING | HTML_PARSE_NONET
    )};
    if (!doc) {
        return std::unexpected(ScrapeError::ParseFailed);
    }

    UniqueXmlXPathCtx ctx{xmlXPathNewContext(doc.get())};
    if (!ctx) {
        return std::unexpected(ScrapeError::XPathInitFailed);
    }

    const auto* expr = reinterpret_cast<const xmlChar*>("//a[@href]/@href");
    UniqueXmlXPathObj result{xmlXPathEvalExpression(expr, ctx.get())};

    std::vector<std::string> links;
    if (!result || !result->nodesetval) {
        return links;
    }

    xmlNodeSet* nodes = result->nodesetval;
    links.reserve(static_cast<size_t>(nodes->nodeNr));

    for (int i = 0; i < nodes->nodeNr; ++i) {
        xmlNode* node = nodes->nodeTab[i];
        UniqueXmlChar value{xmlNodeListGetString(doc.get(), node->children, 1)};
        if (!value || value.get()[0] == '\0') {
            continue;
        }
        links.push_back(resolve_url(
            reinterpret_cast<const char*>(value.get()),
            base_url
        ));
    }

    return links;
}

std::expected<std::vector<VideoCard>, ScrapeError> extract_video_cards(
    std::string_view html,
    std::string_view base_url
) {
    static const ParserGuard guard{};

    std::string base_str{base_url};
    UniqueXmlDoc doc{htmlReadMemory(
        html.data(),
        static_cast<int>(html.size()),
        base_str.c_str(),
        nullptr,
        HTML_PARSE_NOERROR | HTML_PARSE_NOWARNING | HTML_PARSE_NONET
    )};
    if (!doc) {
        return std::unexpected(ScrapeError::ParseFailed);
    }

    UniqueXmlXPathCtx ctx{xmlXPathNewContext(doc.get())};
    if (!ctx) {
        return std::unexpected(ScrapeError::XPathInitFailed);
    }

    const auto* expr = reinterpret_cast<const xmlChar*>("//a[@href]");
    UniqueXmlXPathObj result{xmlXPathEvalExpression(expr, ctx.get())};
    std::vector<VideoCard> cards;
    if (!result || !result->nodesetval) {
        return cards;
    }

    std::unordered_set<std::string> seen;
    xmlNodeSet* nodes = result->nodesetval;
    for (int i = 0; i < nodes->nodeNr; ++i) {
        xmlNode* anchor = nodes->nodeTab[i];
        const std::string href = get_attr(anchor, "href");
        if (href.empty()) {
            continue;
        }
        const std::string url = resolve_url(href, base_url);
        if (!path_starts_with(url, "/videos/")) {
            continue;
        }
        if (!seen.insert(url).second) {
            continue;
        }

        VideoCard card;
        card.url = url;

        if (xmlNode* img = find_descendant(anchor->children, "img"); img != nullptr) {
            const std::string poster = get_attr(img, "src");
            if (!poster.empty()) {
                card.poster_url = resolve_url(poster, base_url);
            }
            card.title = get_attr(img, "alt");
        }
        if (xmlNode* heading = find_descendant(anchor->children, "h3"); heading != nullptr) {
            if (card.title.empty()) {
                card.title = get_attr(heading, "title");
            }
            if (card.title.empty()) {
                card.title = node_text(heading);
            }
        }
        if (card.title.empty()) {
            card.title = get_attr(anchor, "title");
        }
        cards.push_back(std::move(card));
    }

    return cards;
}

} // namespace hanimepp
