#pragma once

#include "../modules/scraper_error.hpp"

#include <expected>
#include <string>
#include <string_view>
#include <vector>

namespace hanimepp {

struct VideoCard {
    std::string url;
    std::string slug;
    std::string title;
    std::string poster_url;
    std::string thumbnail_url;
    std::string brand;
    std::string views;
    std::string year;
    std::string release_date;
    std::string series_title;
    int episode_number{0};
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

struct BrowseTag {
    std::string name;
    std::string slug;
    std::string image_url;
    std::string description;
    int videos_count{0};
};

struct BrowseBrand {
    std::string name;
    std::string slug;
    std::string logo_url;
    int videos_count{0};
};

struct BrowseFilters {
    std::vector<BrowseTag> tags;
    std::vector<BrowseBrand> brands;
    std::vector<int> years;
};

struct BrowsePage {
    std::string heading;
    std::string next_url;
    int page{1};
    int last_page{1};
    int total{0};
    std::vector<VideoCard> videos;
};

struct SeriesTag {
    std::string name;
    std::string slug;
};

struct SeriesEpisode {
    std::string url;
    std::string title;
    std::string poster_url;
    std::string thumbnail_url;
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
    std::vector<SeriesTag> tags;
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

// Homepage tag shortcuts embedded in / page data.
std::expected<std::vector<BrowseTag>, ScrapeError> extract_home_tags(
    std::string_view html,
    std::string_view base_url
);

// Search results (video cards) embedded in /search page data.
std::expected<std::vector<VideoCard>, ScrapeError> extract_search_cards(
    std::string_view html,
    std::string_view base_url
);

// Browse landing page filters embedded in /browse page data.
std::expected<BrowseFilters, ScrapeError> extract_browse_filters(
    std::string_view html,
    std::string_view base_url
);

// Browse result listing embedded in /browse/videos page data.
std::expected<BrowsePage, ScrapeError> extract_browse_page(
    std::string_view html,
    std::string_view base_url
);

} // namespace hanimepp
