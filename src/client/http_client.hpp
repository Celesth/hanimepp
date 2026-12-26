#pragma once // avoid redefinition

#include "../modules/scraper_error.hpp" // bring our error enum

#include <expected>
#include <string>
#include <string_view>

// wrap hanimepp in its own scope. prevent naming conflicts
namespace hanimepp {
  std::expected<std::string, ScrapeError> fetch_html(std::string_view url);
} // declare the code, function exists, as a blueprint
