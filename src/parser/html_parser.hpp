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
    std::string thumbnail_url;
    std::string brand;
    std::string views;
    std::string year;
    int episodes{0};
    int duration{0};
    bool is_series{false};
};

struct HomeSection {
    std::string id;
    std::string title;
    bool is_series{false};
    std::vector<VideoCard> items;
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
    std::string selected_episode_url;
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

// Homepage content sections embedded in the page data: New Releases, Trending,
// Recent and Upcoming.
std::expected<std::vector<HomeSection>, ScrapeError> extract_home_sections(
    std::string_view html,
    std::string_view base_url
);

// Search results (video cards) embedded in /search page data.
std::expected<std::vector<VideoCard>, ScrapeError> extract_search_cards(
    std::string_view html,
    std::string_view base_url
);

} // namespace hanimepp
