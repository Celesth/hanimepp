#pragma once

#include "../modules/feed.hpp"

#include <functional>
#include <string_view>

namespace hanimepp {

// Interactive terminal UI. Returns process exit code (0 on normal quit).
int run_tui(
    FeedPage initial_page,
    std::function<std::expected<FeedPage, ScrapeError>(std::string_view)> load_page,
    int initial_quality_height = 0
);

} // namespace hanimepp
