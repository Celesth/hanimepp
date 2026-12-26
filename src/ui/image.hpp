#pragma once

#include "../modules/scraper_error.hpp"

#include <expected>
#include <string>
#include <string_view>

namespace hanimepp {

enum class GraphicsProtocol {
    Kitty,
    Sixel,
    ITerm2,
    Ansi,
};

GraphicsProtocol detect_graphics_protocol();
std::string_view graphics_protocol_name(GraphicsProtocol protocol);

struct RenderedImage {
    std::string data;
    int cols{0};
    int rows{0};
};

// Decode (JPEG/PNG), scale, and encode an image for the best available
// terminal graphics protocol. The returned data is meant to be written at
// the current cursor position.
std::expected<RenderedImage, ScrapeError> render_image(
    std::string_view bytes,
    int max_cols,
    int max_rows
);

} // namespace hanimepp
