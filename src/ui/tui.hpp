#pragma once

#include "../modules/categories.hpp"
#include "../parser/html_parser.hpp"

#include <string_view>
#include <unordered_map>
#include <vector>

namespace hanimepp {

// Interactive terminal UI. Returns process exit code (0 on normal quit).
int run_tui(
    const std::vector<Category>& categories,
    std::string_view source_url,
    const std::unordered_map<std::string, VideoCard>& video_cards,
    int initial_quality_height = 0
);

} // namespace hanimepp
