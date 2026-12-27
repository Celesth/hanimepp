#pragma once

#include "categories.hpp"
#include "../parser/html_parser.hpp"

#include <expected>
#include <string>
#include <string_view>
#include <unordered_map>
#include <vector>

namespace hanimepp {

struct FeedPage {
    std::string source_url;
    std::vector<Category> categories;
    std::unordered_map<std::string, VideoCard> video_cards;
};

// Fetch (through the HTML cache) and parse a page into TUI/CLI-friendly
// categories and titled video cards. Supports the homepage sections and
// /search?q=... result pages.
std::expected<FeedPage, ScrapeError> load_feed_page(
    std::string_view url,
    bool force_refresh = false
);

} // namespace hanimepp
