#pragma once

#include "../modules/categories.hpp"

#include <string_view>
#include <vector>

namespace hanimepp {

// Interactive terminal UI. Returns process exit code (0 on normal quit).
int run_tui(const std::vector<Category>& categories, std::string_view source_url);

} // namespace hanimepp
