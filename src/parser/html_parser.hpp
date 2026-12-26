#pragma once

#include "../modules/scraper_error.hpp"

#include <expected>
#include <string>
#include <string_view>
#include <vector>

namespace hanimepp {
  std::expected<std::vector<std::string>, ScrapeError> extract_links(
      std::string_view html,
      std::string_view base_url
  );
} // namespace ends here
