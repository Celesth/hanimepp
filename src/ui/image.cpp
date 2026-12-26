#include "image.hpp"

#include <algorithm>
#include <cmath>
#include <csetjmp>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <poll.h>
#include <sixel.h>
#include <sys/ioctl.h>
#include <termios.h>
#include <unistd.h>
#include <vector>

extern "C" {
#include <jpeglib.h>
#include <png.h>
}

namespace hanimepp {
namespace {

struct RgbImage {
    int width{0};
    int height{0};
    std::vector<unsigned char> pixels;
};

struct JpegErrorManager {
    jpeg_error_mgr pub;
    std::jmp_buf jump;
};

void jpeg_error_exit(j_common_ptr cinfo) {
    auto* err = reinterpret_cast<JpegErrorManager*>(cinfo->err);
    std::longjmp(err->jump, 1);
}

std::expected<RgbImage, ScrapeError> decode_jpeg(std::string_view bytes) {
    jpeg_decompress_struct cinfo{};
    JpegErrorManager jerr{};
    cinfo.err = jpeg_std_error(&jerr.pub);
    jerr.pub.error_exit = jpeg_error_exit;
    if (setjmp(jerr.jump) != 0) {
        jpeg_destroy_decompress(&cinfo);
        return std::unexpected(ScrapeError::ImageFailed);
    }

    jpeg_create_decompress(&cinfo);
    jpeg_mem_src(
        &cinfo,
        reinterpret_cast<const unsigned char*>(bytes.data()),
        static_cast<unsigned long>(bytes.size())
    );
    if (jpeg_read_header(&cinfo, TRUE) != JPEG_HEADER_OK) {
        jpeg_destroy_decompress(&cinfo);
        return std::unexpected(ScrapeError::ImageFailed);
    }
    cinfo.out_color_space = JCS_RGB;
    jpeg_start_decompress(&cinfo);

    if (cinfo.output_width == 0 || cinfo.output_height == 0) {
        jpeg_destroy_decompress(&cinfo);
        return std::unexpected(ScrapeError::ImageFailed);
    }

    RgbImage image;
    image.width = static_cast<int>(cinfo.output_width);
    image.height = static_cast<int>(cinfo.output_height);
    const std::size_t stride = static_cast<std::size_t>(image.width) * 3;
    image.pixels.resize(stride * static_cast<std::size_t>(image.height));

    while (cinfo.output_scanline < cinfo.output_height) {
        unsigned char* row = image.pixels.data() +
                             stride * static_cast<std::size_t>(cinfo.output_scanline);
        jpeg_read_scanlines(&cinfo, &row, 1);
    }

    jpeg_finish_decompress(&cinfo);
    jpeg_destroy_decompress(&cinfo);
    return image;
}

std::expected<RgbImage, ScrapeError> decode_png(std::string_view bytes) {
    png_image image{};
    image.version = PNG_IMAGE_VERSION;
    if (!png_image_begin_read_from_memory(
            &image,
            bytes.data(),
            static_cast<png_size_t>(bytes.size()))) {
        return std::unexpected(ScrapeError::ImageFailed);
    }
    image.format = PNG_FORMAT_RGB;

    RgbImage result;
    result.width = static_cast<int>(image.width);
    result.height = static_cast<int>(image.height);
    result.pixels.resize(PNG_IMAGE_SIZE(image));

    if (!png_image_finish_read(&image, nullptr, result.pixels.data(), 0, nullptr)) {
        png_image_free(&image);
        return std::unexpected(ScrapeError::ImageFailed);
    }
    png_image_free(&image);
    return result;
}

std::expected<RgbImage, ScrapeError> decode_image(std::string_view bytes) {
    if (bytes.size() >= 2 &&
        static_cast<unsigned char>(bytes[0]) == 0xFF &&
        static_cast<unsigned char>(bytes[1]) == 0xD8) {
        return decode_jpeg(bytes);
    }
    if (bytes.size() >= 8 &&
        std::memcmp(bytes.data(), "\x89PNG\r\n\x1a\n", 8) == 0) {
        return decode_png(bytes);
    }
    return std::unexpected(ScrapeError::ImageFailed);
}

RgbImage resize_rgb(const RgbImage& src, int dst_w, int dst_h) {
    dst_w = std::max(1, dst_w);
    dst_h = std::max(1, dst_h);
    if (src.width == dst_w && src.height == dst_h) {
        return src;
    }

    RgbImage dst;
    dst.width = dst_w;
    dst.height = dst_h;
    dst.pixels.resize(static_cast<std::size_t>(dst_w) * static_cast<std::size_t>(dst_h) * 3);

    for (int y = 0; y < dst_h; ++y) {
        const double sy = (static_cast<double>(y) + 0.5) * src.height / dst_h - 0.5;
        const int y0 = std::clamp(static_cast<int>(std::floor(sy)), 0, src.height - 1);
        const int y1 = std::min(y0 + 1, src.height - 1);
        const double fy = std::clamp(sy - std::floor(sy), 0.0, 1.0);

        for (int x = 0; x < dst_w; ++x) {
            const double sx = (static_cast<double>(x) + 0.5) * src.width / dst_w - 0.5;
            const int x0 = std::clamp(static_cast<int>(std::floor(sx)), 0, src.width - 1);
            const int x1 = std::min(x0 + 1, src.width - 1);
            const double fx = std::clamp(sx - std::floor(sx), 0.0, 1.0);

            for (int c = 0; c < 3; ++c) {
                auto sample = [&](int px, int py) -> double {
                    const auto index =
                        (static_cast<std::size_t>(py) * src.width + px) * 3 + c;
                    return static_cast<double>(src.pixels[index]);
                };
                const double top = sample(x0, y0) * (1.0 - fx) + sample(x1, y0) * fx;
                const double bottom = sample(x0, y1) * (1.0 - fx) + sample(x1, y1) * fx;
                const double value = top * (1.0 - fy) + bottom * fy;
                dst.pixels[(static_cast<std::size_t>(y) * dst_w + x) * 3 + c] =
                    static_cast<unsigned char>(std::clamp(std::lround(value), 0L, 255L));
            }
        }
    }
    return dst;
}

std::string base64_encode(std::string_view data) {
    static constexpr char kTable[] =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    std::string out;
    out.reserve(((data.size() + 2) / 3) * 4);
    std::size_t i = 0;
    while (i + 2 < data.size()) {
        const unsigned int n =
            (static_cast<unsigned char>(data[i]) << 16) |
            (static_cast<unsigned char>(data[i + 1]) << 8) |
            static_cast<unsigned char>(data[i + 2]);
        out.push_back(kTable[(n >> 18) & 63]);
        out.push_back(kTable[(n >> 12) & 63]);
        out.push_back(kTable[(n >> 6) & 63]);
        out.push_back(kTable[n & 63]);
        i += 3;
    }
    if (i < data.size()) {
        unsigned int n = static_cast<unsigned char>(data[i]) << 16;
        if (i + 1 < data.size()) {
            n |= static_cast<unsigned char>(data[i + 1]) << 8;
        }
        out.push_back(kTable[(n >> 18) & 63]);
        out.push_back(kTable[(n >> 12) & 63]);
        out.push_back(i + 1 < data.size() ? kTable[(n >> 6) & 63] : '=');
        out.push_back('=');
    }
    return out;
}

std::string encode_png(const RgbImage& image) {
    png_image png{};
    png.version = PNG_IMAGE_VERSION;
    png.width = static_cast<png_uint_32>(image.width);
    png.height = static_cast<png_uint_32>(image.height);
    png.format = PNG_FORMAT_RGB;

    png_alloc_size_t size = 0;
    if (!png_image_write_to_memory(&png, nullptr, &size, 0, image.pixels.data(), 0, nullptr) ||
        size == 0) {
        return {};
    }
    std::string out(size, '\0');
    png_alloc_size_t capacity = size;
    if (!png_image_write_to_memory(
            &png,
            out.data(),
            &capacity,
            0,
            image.pixels.data(),
            0,
            nullptr)) {
        return {};
    }
    out.resize(capacity);
    return out;
}

int sixel_write_callback(char* data, int size, void* priv) {
    auto* out = static_cast<std::string*>(priv);
    out->append(data, static_cast<std::size_t>(size));
    return size;
}

std::string encode_sixel(const RgbImage& image) {
    sixel_allocator_t* allocator = nullptr;
    if (SIXEL_FAILED(sixel_allocator_new(&allocator, nullptr, nullptr, nullptr, nullptr))) {
        return {};
    }

    std::string result;
    sixel_output_t* output = nullptr;
    if (SIXEL_FAILED(sixel_output_new(&output, sixel_write_callback, &result, allocator))) {
        sixel_allocator_unref(allocator);
        return {};
    }

    sixel_dither_t* dither = nullptr;
    if (SIXEL_FAILED(sixel_dither_new(&dither, 256, allocator))) {
        sixel_output_unref(output);
        sixel_allocator_unref(allocator);
        return {};
    }

    std::vector<unsigned char> mutable_pixels = image.pixels;
    if (SIXEL_FAILED(sixel_dither_initialize(
            dither,
            mutable_pixels.data(),
            image.width,
            image.height,
            SIXEL_PIXELFORMAT_RGB888,
            SIXEL_LARGE_AUTO,
            SIXEL_REP_AUTO,
            SIXEL_QUALITY_HIGH))) {
        sixel_dither_unref(dither);
        sixel_output_unref(output);
        sixel_allocator_unref(allocator);
        return {};
    }
    sixel_dither_set_diffusion_type(dither, SIXEL_DIFFUSE_FS);

    if (SIXEL_FAILED(sixel_encode(
            mutable_pixels.data(),
            image.width,
            image.height,
            3,
            dither,
            output))) {
        result.clear();
    }

    sixel_dither_unref(dither);
    sixel_output_unref(output);
    sixel_allocator_unref(allocator);
    return result;
}

bool env_contains(const char* name, std::string_view needle) {
    const char* value = std::getenv(name);
    if (value == nullptr) {
        return false;
    }
    return std::string_view{value}.find(needle) != std::string_view::npos;
}

bool env_equals(const char* name, std::string_view expected) {
    const char* value = std::getenv(name);
    return value != nullptr && std::string_view{value} == expected;
}

bool env_present(const char* name) {
    const char* value = std::getenv(name);
    return value != nullptr && value[0] != '\0';
}

bool query_sixel_support() {
    if (!isatty(STDIN_FILENO) || !isatty(STDOUT_FILENO)) {
        return false;
    }
    termios original{};
    if (tcgetattr(STDIN_FILENO, &original) != 0) {
        return false;
    }
    termios temporary = original;
    temporary.c_lflag &= static_cast<tcflag_t>(~(ECHO | ICANON));
    temporary.c_cc[VMIN] = 0;
    temporary.c_cc[VTIME] = 0;
    if (tcsetattr(STDIN_FILENO, TCSANOW, &temporary) != 0) {
        return false;
    }

    constexpr char kQuery[] = "\x1b[c";
    const ssize_t ignored = ::write(STDOUT_FILENO, kQuery, sizeof(kQuery) - 1);
    (void)ignored;

    std::string response;
    for (int i = 0; i < 12; ++i) {
        pollfd pfd{STDIN_FILENO, POLLIN, 0};
        if (poll(&pfd, 1, 25) <= 0) {
            continue;
        }
        char buffer[128];
        const ssize_t n = ::read(STDIN_FILENO, buffer, sizeof(buffer));
        if (n <= 0) {
            break;
        }
        response.append(buffer, static_cast<std::size_t>(n));
        if (response.find('c') != std::string::npos) {
            break;
        }
    }
    tcsetattr(STDIN_FILENO, TCSANOW, &original);

    const auto marker = response.find("\x1b[?");
    if (marker == std::string::npos) {
        return false;
    }
    const auto end = response.find('c', marker);
    if (end == std::string::npos) {
        return false;
    }
    std::string_view params{response.data() + marker + 3, end - marker - 3};
    while (!params.empty()) {
        const auto semi = params.find(';');
        const auto token = params.substr(0, semi);
        if (token == "4") {
            return true;
        }
        if (semi == std::string_view::npos) {
            break;
        }
        params.remove_prefix(semi + 1);
    }
    return false;
}

struct CellPixels {
    int width{10};
    int height{20};
};

CellPixels cell_pixels() {
    winsize ws{};
    if (ioctl(STDOUT_FILENO, TIOCGWINSZ, &ws) == 0 &&
        ws.ws_col > 0 && ws.ws_row > 0 &&
        ws.ws_xpixel > 0 && ws.ws_ypixel > 0) {
        CellPixels cells;
        cells.width = std::clamp(static_cast<int>(ws.ws_xpixel / ws.ws_col), 2, 64);
        cells.height = std::clamp(static_cast<int>(ws.ws_ypixel / ws.ws_row), 2, 128);
        return cells;
    }
    return CellPixels{};
}

struct CellFit {
    int cols{1};
    int rows{1};
};

CellFit fit_cells(int image_w, int image_h, int max_cols, int max_rows) {
    max_cols = std::max(1, max_cols);
    max_rows = std::max(1, max_rows);
    const double aspect = static_cast<double>(image_w) / static_cast<double>(image_h);
    const double area_aspect = static_cast<double>(max_cols) / (static_cast<double>(max_rows) * 2.0);

    CellFit fit;
    if (area_aspect > aspect) {
        fit.rows = max_rows;
        fit.cols = std::clamp(
            static_cast<int>(std::lround(static_cast<double>(fit.rows) * 2.0 * aspect)),
            1,
            max_cols
        );
    } else {
        fit.cols = max_cols;
        fit.rows = std::clamp(
            static_cast<int>(std::lround(static_cast<double>(fit.cols) / aspect / 2.0)),
            1,
            max_rows
        );
    }
    return fit;
}

std::expected<std::string, ScrapeError> render_kitty(const RgbImage& image, const CellFit& fit) {
    const CellPixels cells = cell_pixels();
    const RgbImage scaled = resize_rgb(
        image,
        std::min(fit.cols * cells.width, 1200),
        std::min(fit.rows * cells.height, 1200)
    );
    const std::string png = encode_png(scaled);
    if (png.empty()) {
        return std::unexpected(ScrapeError::ImageFailed);
    }
    const std::string payload = base64_encode(png);

    std::string out;
    constexpr std::size_t kChunk = 4096;
    for (std::size_t offset = 0; offset < payload.size(); offset += kChunk) {
        const std::size_t len = std::min(kChunk, payload.size() - offset);
        const bool more = offset + len < payload.size();
        out += "\x1b_G";
        if (offset == 0) {
            out += "a=T,f=100,t=d,q=2,c=" + std::to_string(fit.cols) +
                   ",r=" + std::to_string(fit.rows) + ",";
        }
        out += more ? "m=1;" : "m=0;";
        out.append(payload, offset, len);
        out += "\x1b\\";
    }
    return out;
}

std::expected<std::string, ScrapeError> render_sixel(const RgbImage& image, const CellFit& fit) {
    const CellPixels cells = cell_pixels();
    const RgbImage scaled = resize_rgb(
        image,
        std::min(fit.cols * cells.width, 1200),
        std::min(fit.rows * cells.height, 1200)
    );
    const std::string sixel = encode_sixel(scaled);
    if (sixel.empty()) {
        return std::unexpected(ScrapeError::ImageFailed);
    }
    return sixel;
}

std::expected<std::string, ScrapeError> render_iterm2(const RgbImage& image, const CellFit& fit) {
    const CellPixels cells = cell_pixels();
    const RgbImage scaled = resize_rgb(
        image,
        std::min(fit.cols * cells.width, 1200),
        std::min(fit.rows * cells.height, 1200)
    );
    const std::string png = encode_png(scaled);
    if (png.empty()) {
        return std::unexpected(ScrapeError::ImageFailed);
    }
    return "\x1b]1337;File=inline=1;width=" + std::to_string(fit.cols) +
           ";height=" + std::to_string(fit.rows) +
           ";preserveAspectRatio=1:" + base64_encode(png) + "\x07";
}

std::expected<std::string, ScrapeError> render_ansi(const RgbImage& image, const CellFit& fit) {
    const RgbImage scaled = resize_rgb(image, fit.cols, fit.rows * 2);
    std::string out;
    for (int row = 0; row < fit.rows; ++row) {
        const int y_top = row * 2;
        const int y_bottom = std::min(y_top + 1, scaled.height - 1);
        for (int x = 0; x < fit.cols; ++x) {
            const auto top_index =
                (static_cast<std::size_t>(y_top) * scaled.width + x) * 3;
            const auto bottom_index =
                (static_cast<std::size_t>(y_bottom) * scaled.width + x) * 3;
            out += "\x1b[38;2;" + std::to_string(scaled.pixels[top_index]) + ";" +
                   std::to_string(scaled.pixels[top_index + 1]) + ";" +
                   std::to_string(scaled.pixels[top_index + 2]) + "m";
            out += "\x1b[48;2;" + std::to_string(scaled.pixels[bottom_index]) + ";" +
                   std::to_string(scaled.pixels[bottom_index + 1]) + ";" +
                   std::to_string(scaled.pixels[bottom_index + 2]) + "m";
            out += "\xe2\x96\x80";
        }
        out += "\x1b[0m";
        if (row + 1 < fit.rows) {
            out += "\r\n";
        }
    }
    return out;
}

} // namespace

std::string_view graphics_protocol_name(GraphicsProtocol protocol) {
    switch (protocol) {
        case GraphicsProtocol::Kitty: return "kitty";
        case GraphicsProtocol::Sixel: return "sixel";
        case GraphicsProtocol::ITerm2: return "iterm2";
        case GraphicsProtocol::Ansi: return "ansi";
    }
    return "ansi";
}

GraphicsProtocol detect_graphics_protocol() {
    static const GraphicsProtocol protocol = [] {
        const bool kitty =
            env_present("KITTY_WINDOW_ID") ||
            env_present("WEZTERM_PANE") ||
            env_present("WEZTERM_EXECUTABLE") ||
            env_present("GHOSTTY_RESOURCES_DIR") ||
            env_contains("TERM", "kitty") ||
            env_contains("TERM", "ghostty") ||
            env_contains("TERM", "wezterm") ||
            env_equals("TERM_PROGRAM", "ghostty") ||
            env_equals("TERM_PROGRAM", "WezTerm");
        if (kitty) {
            return GraphicsProtocol::Kitty;
        }

        const bool sixel_env =
            env_contains("TERM", "sixel") ||
            env_contains("TERM", "mlterm") ||
            env_contains("TERM", "foot") ||
            env_contains("TERM", "yaft") ||
            env_contains("TERM", "contour") ||
            env_equals("TERM_PROGRAM", "mlterm") ||
            env_equals("TERM_PROGRAM", "foot");
        if (sixel_env || query_sixel_support()) {
            return GraphicsProtocol::Sixel;
        }

        const bool iterm2 =
            env_equals("TERM_PROGRAM", "iTerm.app") ||
            env_equals("LC_TERMINAL", "iTerm2") ||
            env_equals("TERM_PROGRAM", "mintty") ||
            env_contains("TERM", "iterm");
        if (iterm2) {
            return GraphicsProtocol::ITerm2;
        }

        return GraphicsProtocol::Ansi;
    }();
    return protocol;
}

std::expected<RenderedImage, ScrapeError> render_image(
    std::string_view bytes,
    int max_cols,
    int max_rows
) {
    auto decoded = decode_image(bytes);
    if (!decoded) {
        return std::unexpected(decoded.error());
    }

    const CellFit fit = fit_cells(decoded->width, decoded->height, max_cols, max_rows);
    const GraphicsProtocol protocol = detect_graphics_protocol();

    std::expected<std::string, ScrapeError> encoded = std::unexpected(ScrapeError::ImageFailed);
    switch (protocol) {
        case GraphicsProtocol::Kitty: encoded = render_kitty(*decoded, fit); break;
        case GraphicsProtocol::Sixel: encoded = render_sixel(*decoded, fit); break;
        case GraphicsProtocol::ITerm2: encoded = render_iterm2(*decoded, fit); break;
        case GraphicsProtocol::Ansi: encoded = render_ansi(*decoded, fit); break;
    }
    if (!encoded) {
        return std::unexpected(encoded.error());
    }
    return RenderedImage{std::move(*encoded), fit.cols, fit.rows};
}

} // namespace hanimepp
