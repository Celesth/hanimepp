#include "html_parser.hpp"
#include "page_data.hpp"

#include "../core/url.hpp"

#include <nlohmann/json.hpp>

#include <algorithm>

namespace hanimepp {
namespace {

int json_int(const nlohmann::json& object, const char* key) {
    const auto it = object.find(key);
    if (it == object.end() || !it->is_number()) {
        return 0;
    }
    return it->get<int>();
}

std::string brand_name(const nlohmann::json& entry) {
    const auto it = entry.find("brand");
    if (it == entry.end() || !it->is_object()) {
        return {};
    }
    return json_text(*it, "name");
}

std::string slugify(std::string_view text) {
    std::string out;
    out.reserve(text.size());
    bool last_dash = true;
    for (const char raw : text) {
        const unsigned char ch = static_cast<unsigned char>(raw);
        if ((ch >= 'a' && ch <= 'z') || (ch >= '0' && ch <= '9')) {
            out.push_back(static_cast<char>(ch));
            last_dash = false;
        } else if (ch >= 'A' && ch <= 'Z') {
            out.push_back(static_cast<char>(ch - 'A' + 'a'));
            last_dash = false;
        } else if (!last_dash) {
            out.push_back('-');
            last_dash = true;
        }
    }
    while (!out.empty() && out.back() == '-') {
        out.pop_back();
    }
    return out;
}

VideoCard parse_card(const nlohmann::json& entry, std::string_view base_url, bool series) {
    VideoCard card;
    card.is_series = series;
    card.slug = json_text(entry, "slug");

    std::string url = json_text(entry, "url");
    if (url.empty()) {
        // Upcoming episode entries point at their parent series so the details
        // screen can show every sibling episode and the selected one.
        if (const auto series_it = entry.find("series");
            series_it != entry.end() && series_it->is_object()) {
            const std::string series_slug = json_text(*series_it, "slug");
            if (!series_slug.empty()) {
                url = "/series/" + series_slug;
                card.series_title = json_text(*series_it, "title");
            }
        }
        if (url.empty()) {
            if (card.slug.empty()) {
                return {};
            }
            url = (series ? "/series/" : "/videos/") + card.slug;
        }
    }
    card.url = resolve_url(url, base_url);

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

    const std::string thumbnail = json_text(entry, "thumbnail");
    if (!thumbnail.empty()) {
        card.thumbnail_url = resolve_url(thumbnail, base_url);
    }

    std::string released = json_text(entry, "released_at");
    if (released.empty()) {
        released = json_text(entry, "published_at");
    }
    if (released.empty()) {
        released = json_text(entry, "release_date");
    }
    if (released.size() >= 10) {
        card.release_date = released.substr(0, 10);
    } else {
        card.release_date = released;
    }

    card.episode_number = json_int(entry, "number");
    card.brand = brand_name(entry);
    card.views = json_text(entry, "views_human");
    card.year = json_text(entry, "year");
    card.episodes = json_int(entry, "videos_count");
    card.duration = json_int(entry, "duration");
    return card;
}

} // namespace

std::expected<std::vector<VideoCard>, ScrapeError> extract_new_release_cards(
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
    const auto releases_it = props_it->find("releases");
    if (releases_it == props_it->end() || !releases_it->is_array()) {
        return std::unexpected(ScrapeError::ParseFailed);
    }

    std::vector<VideoCard> cards;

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

    const nlohmann::json* series = nullptr;
    if (const auto series_it = props_it->find("series");
        series_it != props_it->end() && series_it->is_object()) {
        series = &*series_it;
    }

    const nlohmann::json* video = nullptr;
    if (const auto video_it = props_it->find("video");
        video_it != props_it->end() && video_it->is_object()) {
        video = &*video_it;
    }

    if (series == nullptr && video == nullptr) {
        return std::unexpected(ScrapeError::ParseFailed);
    }

    SeriesInfo info;
    info.url = std::string{base_url};

    if (series != nullptr) {
        const std::string series_slug = json_text(*series, "slug");
        if (!series_slug.empty()) {
            info.url = resolve_url("/series/" + series_slug, base_url);
        }
        info.title = json_text(*series, "title");
        const std::string cover = json_text(*series, "cover");
        if (cover.empty()) {
            const std::string poster = json_text(*series, "poster");
            if (!poster.empty()) {
                info.cover_url = resolve_url(poster, base_url);
            }
        } else {
            info.cover_url = resolve_url(cover, base_url);
        }
        info.synopsis = json_text(*series, "synopsis");
        info.year = json_text(*series, "year");
        info.status = json_text(*series, "status");
        info.views = json_text(*series, "views_human");

        if (const auto brand_it = series->find("brand");
            brand_it != series->end() && brand_it->is_object()) {
            info.brand = json_text(*brand_it, "name");
        }

        if (const auto tags_it = series->find("tags");
            tags_it != series->end() && tags_it->is_array()) {
            for (const auto& tag : *tags_it) {
                if (!tag.is_object()) {
                    continue;
                }
                const std::string name = json_text(tag, "name");
                if (name.empty()) {
                    continue;
                }
                std::string slug = json_text(tag, "slug");
                if (slug.empty()) {
                    slug = slugify(name);
                }
                info.tags.push_back(SeriesTag{name, std::move(slug)});
            }
        }
    }

    if (video != nullptr) {
        if (info.title.empty()) {
            info.title = json_text(*video, "title");
        }
        if (info.cover_url.empty()) {
            std::string poster = json_text(*video, "poster");
            if (poster.empty()) {
                poster = json_text(*video, "thumbnail");
            }
            if (!poster.empty()) {
                info.cover_url = resolve_url(poster, base_url);
            }
        }
        if (const auto brand_it = video->find("brand");
            info.brand.empty() && brand_it != video->end() && brand_it->is_object()) {
            info.brand = json_text(*brand_it, "name");
        }
        if (info.views.empty()) {
            info.views = json_text(*video, "views_human");
        }
    }

    if (info.title.empty()) {
        return std::unexpected(ScrapeError::ParseFailed);
    }

    const std::string requested_url = resolve_url(base_url, base_url);
    auto same_url = [](std::string_view a, std::string_view b) {
        while (!a.empty() && a.back() == '/') {
            a.remove_suffix(1);
        }
        while (!b.empty() && b.back() == '/') {
            b.remove_suffix(1);
        }
        return a == b;
    };

    auto append_episode = [&](const nlohmann::json& item, int fallback_number, bool poster_field) {
        std::string url = json_text(item, "url");
        if (url.empty()) {
            const std::string slug = json_text(item, "slug");
            if (slug.empty()) {
                return;
            }
            url = "/videos/" + slug;
        }
        url = resolve_url(url, base_url);

        SeriesEpisode episode;
        episode.url = std::move(url);
        episode.title = json_text(item, "title");
        if (episode.title.empty()) {
            episode.title = json_text(item, "name");
        }
        episode.number = fallback_number;
        if (const auto number_it = item.find("number");
            number_it != item.end() && number_it->is_number_integer()) {
            const int number = number_it->get<int>();
            if (number > 0) {
                episode.number = number;
            }
        }
        const std::string poster = poster_field
            ? json_text(item, "poster")
            : std::string{};
        if (!poster.empty()) {
            episode.poster_url = resolve_url(poster, base_url);
        }
        const std::string thumbnail = json_text(item, "thumbnail");
        if (!thumbnail.empty()) {
            episode.thumbnail_url = resolve_url(thumbnail, base_url);
        }
        if (episode.poster_url.empty()) {
            episode.poster_url = episode.thumbnail_url;
        }
        if (episode.thumbnail_url.empty()) {
            episode.thumbnail_url = episode.poster_url;
        }
        if (same_url(episode.url, requested_url)) {
            info.selected_episode_url = episode.url;
        }
        info.episodes.push_back(std::move(episode));
    };

    const auto videos_it = props_it->find("videos");
    if (series != nullptr && videos_it != props_it->end() && videos_it->is_array()) {
        int index = 0;
        for (const auto& item : *videos_it) {
            if (!item.is_object()) {
                continue;
            }
            append_episode(item, index + 1, true);
            ++index;
        }
    } else if (video != nullptr) {
        const auto siblings_it = props_it->find("siblings");
        if (siblings_it != props_it->end() && siblings_it->is_array() &&
            !siblings_it->empty()) {
            int index = 0;
            for (const auto& item : *siblings_it) {
                if (!item.is_object()) {
                    continue;
                }
                append_episode(item, index + 1, true);
                ++index;
            }
        } else {
            append_episode(*video, 1, true);
            if (info.episodes.empty()) {
                SeriesEpisode episode;
                episode.url = info.url;
                episode.title = info.title;
                episode.poster_url = info.cover_url;
                episode.thumbnail_url = info.cover_url;
                episode.number = 1;
                info.episodes.push_back(std::move(episode));
            }
        }
        if (info.selected_episode_url.empty() && !info.episodes.empty()) {
            info.selected_episode_url = info.episodes.front().url;
        }
    }

    return info;
}

std::expected<std::vector<HomeSection>, ScrapeError> extract_home_sections(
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
    const auto& props = *props_it;

    struct SectionSpec {
        const char* key;
        const char* id;
        const char* title;
        bool series;
    };
    static constexpr SectionSpec kSpecs[] = {
        {"releases", "releases", "New Releases", true},
        {"trending", "trending", "Trending Now", false},
        {"recent", "recent", "Recently Added", false},
        {"upcoming", "upcoming", "Upcoming Releases", true},
    };

    std::vector<HomeSection> sections;
    for (const auto& spec : kSpecs) {
        const auto items_it = props.find(spec.key);
        if (items_it == props.end() || !items_it->is_array()) {
            continue;
        }
        HomeSection section;
        section.id = spec.id;
        section.title = spec.title;
        section.is_series = spec.series;
        for (const auto& entry : *items_it) {
            if (!entry.is_object()) {
                continue;
            }
            auto card = parse_card(entry, base_url, spec.series);
            if (card.url.empty() || card.title.empty()) {
                continue;
            }
            section.items.push_back(std::move(card));
        }
        if (!section.items.empty()) {
            sections.push_back(std::move(section));
        }
    }
    return sections;
}

std::expected<std::vector<BrowseTag>, ScrapeError> extract_home_tags(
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
    const auto& props = *props_it;

    const nlohmann::json* tags = nullptr;
    for (const char* key : {"tags", "navTags"}) {
        const auto it = props.find(key);
        if (it != props.end() && it->is_array()) {
            tags = &*it;
            break;
        }
    }
    if (tags == nullptr) {
        return std::unexpected(ScrapeError::ParseFailed);
    }

    std::vector<BrowseTag> result;
    for (const auto& item : *tags) {
        if (!item.is_object()) {
            continue;
        }
        BrowseTag tag;
        tag.name = json_text(item, "name");
        tag.slug = json_text(item, "slug");
        if (tag.name.empty() || tag.slug.empty()) {
            continue;
        }
        tag.description = json_text(item, "description");
        tag.videos_count = json_int(item, "videos_count");
        const std::string image = json_text(item, "image");
        if (!image.empty()) {
            tag.image_url = resolve_url(image, base_url);
        }
        result.push_back(std::move(tag));
    }
    if (result.empty()) {
        return std::unexpected(ScrapeError::ParseFailed);
    }
    return result;
}

std::expected<std::vector<VideoCard>, ScrapeError> extract_search_cards(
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
    const auto videos_it = props_it->find("videos");
    if (videos_it == props_it->end() || !videos_it->is_array()) {
        return std::unexpected(ScrapeError::ParseFailed);
    }

    std::vector<VideoCard> cards;
    for (const auto& entry : *videos_it) {
        if (!entry.is_object()) {
            continue;
        }
        auto card = parse_card(entry, base_url, false);
        if (card.url.empty() || card.title.empty()) {
            continue;
        }
        cards.push_back(std::move(card));
    }
    return cards;
}

std::expected<BrowseFilters, ScrapeError> extract_browse_filters(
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
    const auto& props = *props_it;

    BrowseFilters filters;

    if (const auto tags_it = props.find("tags");
        tags_it != props.end() && tags_it->is_array()) {
        for (const auto& item : *tags_it) {
            if (!item.is_object()) {
                continue;
            }
            BrowseTag tag;
            tag.name = json_text(item, "name");
            tag.slug = json_text(item, "slug");
            if (tag.name.empty() || tag.slug.empty()) {
                continue;
            }
            tag.description = json_text(item, "description");
            tag.videos_count = json_int(item, "videos_count");
            const std::string image = json_text(item, "image");
            if (!image.empty()) {
                tag.image_url = resolve_url(image, base_url);
            }
            filters.tags.push_back(std::move(tag));
        }
    }

    if (const auto brands_it = props.find("brands");
        brands_it != props.end() && brands_it->is_array()) {
        for (const auto& item : *brands_it) {
            if (!item.is_object()) {
                continue;
            }
            BrowseBrand brand;
            brand.name = json_text(item, "name");
            brand.slug = json_text(item, "slug");
            if (brand.name.empty() || brand.slug.empty()) {
                continue;
            }
            brand.videos_count = json_int(item, "videos_count");
            const std::string logo = json_text(item, "logo");
            if (!logo.empty()) {
                brand.logo_url = resolve_url(logo, base_url);
            }
            filters.brands.push_back(std::move(brand));
        }
    }

    if (const auto years_it = props.find("years");
        years_it != props.end() && years_it->is_array()) {
        for (const auto& item : *years_it) {
            if (!item.is_object()) {
                continue;
            }
            const int year = json_int(item, "year");
            if (year > 0) {
                filters.years.push_back(year);
            }
        }
    }

    if (filters.tags.empty() && filters.brands.empty() && filters.years.empty()) {
        return std::unexpected(ScrapeError::ParseFailed);
    }
    return filters;
}

std::expected<BrowsePage, ScrapeError> extract_browse_page(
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
    const auto& props = *props_it;

    BrowsePage page;
    page.heading = json_text(props, "heading");
    const auto videos_it = props.find("videos");
    if (videos_it == props.end() || !videos_it->is_array()) {
        return std::unexpected(ScrapeError::ParseFailed);
    }
    for (const auto& entry : *videos_it) {
        if (!entry.is_object()) {
            continue;
        }
        auto card = parse_card(entry, base_url, false);
        if (card.url.empty() || card.title.empty()) {
            continue;
        }
        page.videos.push_back(std::move(card));
    }
    if (const auto meta_it = props.find("meta");
        meta_it != props.end() && meta_it->is_object()) {
        page.page = std::max(1, json_int(*meta_it, "current_page"));
        page.last_page = std::max(1, json_int(*meta_it, "last_page"));
        page.total = std::max(0, json_int(*meta_it, "total"));
        page.next_url = json_text(*meta_it, "next");
    }
    return page;
}

} // namespace hanimepp
