#pragma once

#include "../modules/scraper_error.hpp"

#include <expected>
#include <nlohmann/json.hpp>
#include <string_view>

namespace hanimepp {

// Decode the `data-page` JSON embedded on hanime.moe pages.
std::expected<nlohmann::json, ScrapeError> parse_page_data(std::string_view html);

// Read a string/number field from a JSON object, returning empty if absent.
std::string json_text(const nlohmann::json& object, const char* key);

} // namespace hanimepp
