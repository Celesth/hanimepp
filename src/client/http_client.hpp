#pragma once

#include "../modules/scraper_error.hpp"

#include <expected>
#include <string>
#include <string_view>

namespace hanimepp {
  std::expected<std::string, ScrapeError> fetch_html(std::string_view url);
  std::expected<std::string, ScrapeError> fetch_bytes(std::string_view url);
  std::expected<std::string, ScrapeError> fetch_bytes(
      std::string_view url,
      std::string_view referer
  );
  std::expected<std::string, ScrapeError> fetch_text(
      std::string_view url,
      std::string_view referer = {}
  );
}// declare the code, function exists, as a blueprint
