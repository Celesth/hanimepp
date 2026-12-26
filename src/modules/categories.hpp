#pragma once

#include <string>
#include <string_view>
#include <vector>

namespace hanimepp {

struct Category {
    std::string name;
    std::vector<std::string> urls;
};

// Group scraped links into stable, human-friendly categories.
// Duplicate URLs are removed while preserving their first-seen order.
std::vector<Category> categorize_links(const std::vector<std::string>& urls);

} // namespace hanimepp
