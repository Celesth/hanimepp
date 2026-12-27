#include "html_parser.hpp"
#include "page_data.hpp"

#include "../core/url.hpp"

#include <nlohmann/json.hpp>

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

VideoCard parse_card(const nlohmann::json& entry, std::string_view base_url, bool series) {
    VideoCard card;
    card.is_series = series;

    std::string url = json_text(entry, "url");
    if (url.empty()) {
        const std::string slug = json_text(entry, "slug");
        if (slug.empty()) {
            return {};
        }
        url = (series ? "/series/" : "/videos/") + slug;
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
                if (!name.empty()) {
                    info.tags.push_back(name);
                }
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
        } else {
            const std::string thumbnail = json_text(item, "thumbnail");
            if (!thumbnail.empty()) {
                episode.poster_url = resolve_url(thumbnail, base_url);
            }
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
        {"upcoming", "upcoming", "Upcoming", false},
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

} // namespace hanimepp
