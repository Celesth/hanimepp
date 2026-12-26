#include "html_parser.hpp"
#include "page_data.hpp"

#include <libxml/HTMLparser.h>
#include <libxml/uri.h>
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

std::string resolve_url(std::string_view url, std::string_view base_url) {
    const std::string url_str{url};
    const std::string base_str{base_url};
    UniqueXmlChar resolved{xmlBuildURI(
        reinterpret_cast<const xmlChar*>(url_str.c_str()),
        reinterpret_cast<const xmlChar*>(base_str.c_str())
    )};
    if (!resolved) {
        return url_str;
    }
    return reinterpret_cast<const char*>(resolved.get());
}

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

std::expected<std::vector<VideoCard>, ScrapeError> extract_new_release_cards(
    std::string_view html,
    std::string_view base_url
) {
    std::vector<VideoCard> cards;
    auto data = parse_page_data(html);
    if (!data) {
        return cards;
    }
    const auto props_it = data->find("props");
    if (props_it == data->end() || !props_it->is_object()) {
        return cards;
    }
    const auto releases_it = props_it->find("releases");
    if (releases_it == props_it->end() || !releases_it->is_array()) {
        return cards;
    }

    for (const auto& entry : *releases_it) {
        if (!entry.is_object()) {
            continue;
        }
        std::string url = json_text(entry, "url");
        if (url.empty()) {
            const std::string slug = json_text(entry, "slug");
            if (slug.empty()) {
                continue;
            }
            url = "/series/" + slug;
        }
        url = resolve_url(url, base_url);

        VideoCard card;
        card.url = std::move(url);
        card.title = json_text(entry, "title");
        if (card.title.empty()) {
            card.title = json_text(entry, "name");
        }
        std::string cover = json_text(entry, "cover");
        if (cover.empty()) {
            cover = json_text(entry, "poster");
        }
        if (cover.empty()) {
            cover = json_text(entry, "thumbnail");
        }
        if (!cover.empty()) {
            card.poster_url = resolve_url(cover, base_url);
        }
        cards.push_back(std::move(card));
    }

    return cards;
}

std::expected<SeriesInfo, ScrapeError> extract_series_info(
    std::string_view html,
    std::string_view base_url
) {
    auto data = parse_page_data(html);
    if (!data) {
        return std::unexpected(data.error());
    }
    const auto props_it = data->find("props");
    if (props_it == data->end() || !props_it->is_object()) {
        return std::unexpected(ScrapeError::ParseFailed);
    }
    const auto series_it = props_it->find("series");
    if (series_it == props_it->end() || !series_it->is_object()) {
        return std::unexpected(ScrapeError::ParseFailed);
    }
    const auto& series = *series_it;

    SeriesInfo info;
    info.url = std::string{base_url};
    info.title = json_text(series, "title");
    if (info.title.empty()) {
        return std::unexpected(ScrapeError::ParseFailed);
    }

    const std::string cover = json_text(series, "cover");
    if (!cover.empty()) {
        info.cover_url = resolve_url(cover, base_url);
    }
    info.synopsis = json_text(series, "synopsis");
    info.year = json_text(series, "year");
    info.status = json_text(series, "status");
    info.views = json_text(series, "views_human");

    if (const auto brand_it = series.find("brand");
        brand_it != series.end() && brand_it->is_object()) {
        info.brand = json_text(*brand_it, "name");
    }

    if (const auto tags_it = series.find("tags");
        tags_it != series.end() && tags_it->is_array()) {
        for (const auto& tag : *tags_it) {
            if (!tag.is_object()) {
                continue;
            }
            const std::string name = json_text(tag, "name");
            if (!name.empty()) {
                info.tags.push_back(name);
            }
        }
    }

    if (const auto videos_it = props_it->find("videos");
        videos_it != props_it->end() && videos_it->is_array()) {
        for (const auto& video : *videos_it) {
            if (!video.is_object()) {
                continue;
            }
            std::string url = json_text(video, "url");
            if (url.empty()) {
                const std::string slug = json_text(video, "slug");
                if (slug.empty()) {
                    continue;
                }
                url = "/videos/" + slug;
            }
            url = resolve_url(url, base_url);

            SeriesEpisode episode;
            episode.url = std::move(url);
            episode.title = json_text(video, "title");
            if (episode.title.empty()) {
                episode.title = json_text(video, "name");
            }
            if (const auto number_it = video.find("number");
                number_it != video.end() && number_it->is_number_integer()) {
                episode.number = number_it->get<int>();
            }
            const std::string poster = json_text(video, "poster");
            if (!poster.empty()) {
                episode.poster_url = resolve_url(poster, base_url);
            }
            info.episodes.push_back(std::move(episode));
        }
    }

    return info;
}

} // namespace hanimepp
