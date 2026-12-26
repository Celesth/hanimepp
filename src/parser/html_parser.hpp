#pragma once

#include "../modules/scraper_error.hpp"

#include <expected>
#include <string>
#include <string_view>
#include <vector>

namespace hanimepp {

struct VideoCard {
    std::string url;
    std::string title;
    std::string poster_url;
};

struct SeriesEpisode {
    std::string url;
    std::string title;
    std::string poster_url;
    int number{0};
};

struct SeriesInfo {
    std::string url;
    std::string title;
    std::string cover_url;
    std::string synopsis;
    std::string year;
    std::string status;
    std::string brand;
    std::string views;
    std::vector<std::string> tags;
    std::vector<SeriesEpisode> episodes;
};

std::expected<std::vector<std::string>, ScrapeError> extract_links(
    std::string_view html,
    std::string_view base_url
);

std::expected<std::vector<VideoCard>, ScrapeError> extract_video_cards(
    std::string_view html,
    std::string_view base_url
);

// Homepage "New Releases" series cards (from embedded page data).
std::expected<std::vector<VideoCard>, ScrapeError> extract_new_release_cards(
    std::string_view html,
    std::string_view base_url
);

// Overall series information plus its playable episodes.
std::expected<SeriesInfo, ScrapeError> extract_series_info(
    std::string_view html,
    std::string_view base_url
);

} // namespace hanimepp
