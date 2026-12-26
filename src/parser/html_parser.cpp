#include "html_parser.hpp"

#include <libxml/HTMLparser.h>
#include <libxml/uri.h>
#include <libxml/xpath.h>

#include <memory>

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

    const xmlChar* base = reinterpret_cast<const xmlChar*>(base_str.c_str());
    for (int i = 0; i < nodes->nodeNr; ++i) {
        xmlNode* node = nodes->nodeTab[i];
        UniqueXmlChar value{xmlNodeListGetString(doc.get(), node->children, 1)};
        if (!value || value.get()[0] == '\0') {
            continue;
        }

        UniqueXmlChar resolved{xmlBuildURI(value.get(), base)};
        const char* href = resolved
            ? reinterpret_cast<const char*>(resolved.get())
            : reinterpret_cast<const char*>(value.get());
        links.emplace_back(href);
    }

    return links;
}

} // namespace hanimepp
