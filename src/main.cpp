#include "./parser/html_parser.hpp"
#include "./client/http_client.hpp"
#include "./modules/cache.hpp"
#include "./modules/categories.hpp"
#include "./modules/site.hpp"
#include "./modules/version.hpp"
#include "./ui/image.hpp"
#include "./ui/tui.hpp"
#include "./video/video.hpp"

#include <algorithm>
#include <cctype>
#include <cstdio>
#include <cstdlib>
#include <locale.h>
#include <print>
#include <string_view>
#include <sys/ioctl.h>
#include <unistd.h>
#include <unordered_map>

namespace {

void print_usage(const char* program) {
    std::println("Usage: {} [options] [url]", program);
    std::println("  url                  Page to fetch (default: {})", hanimepp::kBaseUrl);
    std::println("  --play URL           Resolve a video page and play its stream in mpv");
    std::println("  --thumbnail URL      Fetch and render a video's poster in the terminal");
    std::println("  --quality RES        Playback resolution: auto, 1080p, 720p, 480p, 420p, ...");
    std::println("  --plain              Print categorized links without the TUI");
    std::println("  -V, --version        Show the version");
    std::println("  -h, --help           Show this help");
}

int parse_quality(std::string_view value) {
    std::string text;
    text.reserve(value.size());
    for (const char ch : value) {
        if (ch != ' ' && ch != '\t') {
            text.push_back(static_cast<char>(std::tolower(static_cast<unsigned char>(ch))));
        }
    }
    if (text.empty() || text == "auto" || text == "best" || text == "max") {
        return 0;
    }
    if (!text.empty() && text.back() == 'p') {
        text.pop_back();
    }
    if (text.empty()) {
        return -1;
    }
    for (const char ch : text) {
        if (ch < '0' || ch > '9') {
            return -1;
        }
    }
    const long height = std::strtol(text.c_str(), nullptr, 10);
    if (height <= 0 || height > 10000) {
        return -1;
    }
    return static_cast<int>(height);
}

std::string quality_name(int height) {
    return height <= 0 ? "auto" : std::to_string(height) + "p";
}

std::string plain_title(
    const std::string& url,
    const std::unordered_map<std::string, hanimepp::VideoCard>& video_cards
) {
    if (auto it = video_cards.find(url);
        it != video_cards.end() && !it->second.title.empty()) {
        return it->second.title;
    }
    const auto slash = url.rfind('/');
    std::string slug = slash == std::string::npos ? url : url.substr(slash + 1);
    bool start_of_word = true;
    for (char& ch : slug) {
        if (ch == '-' || ch == '_') {
            ch = ' ';
            start_of_word = true;
        } else if (start_of_word) {
            ch = static_cast<char>(std::toupper(static_cast<unsigned char>(ch)));
            start_of_word = false;
        }
    }
    return slug;
}

void print_plain(
    const std::vector<hanimepp::Category>& categories,
    std::string_view url,
    const std::unordered_map<std::string, hanimepp::VideoCard>& video_cards
) {
    std::size_t total = 0;
    for (const auto& category : categories) {
        total += category.urls.size();
    }

    std::println("Found {} unique links on {}:", total, url);
    for (const auto& category : categories) {
        const bool videos = category.name == "Videos";
        std::println("\n[{}] ({})", category.name, category.urls.size());
        for (const auto& href : category.urls) {
            if (videos) {
                std::println("  {}", plain_title(href, video_cards));
            } else {
                std::println("  {}", href);
            }
        }
    }
}

int thumbnail_mode(std::string_view url) {
    auto page_html = hanimepp::fetch_html(url);
    if (!page_html) {
        std::println(stderr, "Page fetch failed (error {})", scrape_error_name(page_html.error()));
        return 1;
    }
    auto poster_url = hanimepp::extract_poster_url(*page_html, url);
    if (!poster_url) {
        std::println(
            stderr,
            "Poster extraction failed (error {})",
            scrape_error_name(poster_url.error())
        );
        return 1;
    }

    auto image_bytes = hanimepp::load_or_fetch_image(*poster_url);
    if (!image_bytes) {
        std::println(
            stderr,
            "Poster download failed (error {})",
            scrape_error_name(image_bytes.error())
        );
        return 1;
    }

    winsize ws{};
    int cols = 80;
    int rows = 24;
    if (ioctl(STDOUT_FILENO, TIOCGWINSZ, &ws) == 0 && ws.ws_col > 0 && ws.ws_row > 0) {
        cols = ws.ws_col;
        rows = ws.ws_row;
    }

    hanimepp::GraphicsProtocol protocol = hanimepp::detect_graphics_protocol();
    auto rendered = hanimepp::render_image(
        *image_bytes,
        std::max(1, cols - 2),
        std::max(1, rows - 2)
    );
    if (!rendered) {
        std::println(
            stderr,
            "Poster render failed (error {})",
            scrape_error_name(rendered.error())
        );
        return 1;
    }

    std::println(
        "Poster: {} (graphics: {}, cache: {})",
        *poster_url,
        hanimepp::graphics_protocol_name(protocol),
        hanimepp::image_cache_path(*poster_url).string()
    );
    std::fflush(stdout);
    std::fwrite(rendered->data.data(), 1, rendered->data.size(), stdout);
    std::fputc('\n', stdout);
    std::fflush(stdout);
    return 0;
}

int play_mode(std::string_view url, int quality_height) {
    auto resolved = hanimepp::resolve_video_stream(url);
    if (!resolved) {
        std::println(stderr, "Stream resolve failed (error {})", scrape_error_name(resolved.error()));
        return 1;
    }

    std::println(
        "Playing {} (quality: {}, embed: {})",
        resolved->stream_url,
        quality_name(quality_height),
        resolved->embed_url
    );
    if (!resolved->variants.empty()) {
        std::print("Server resolutions:");
        for (const auto& variant : resolved->variants) {
            std::print(" {}", variant.resolution);
        }
        std::println("");
    }
    std::fflush(stdout);

    auto played = hanimepp::play_video(*resolved, quality_height);
    if (!played) {
        std::println(stderr, "mpv playback failed (error {})", scrape_error_name(played.error()));
        return 1;
    }
    return 0;
}

} // namespace

int main(int argc, char** argv) {
    std::setlocale(LC_CTYPE, "");

    bool force_plain = false;
    bool force_play = false;
    bool force_thumbnail = false;
    int quality_height = 0;
    std::string_view url = hanimepp::kBaseUrl;

    for (int i = 1; i < argc; ++i) {
        const std::string_view arg = argv[i];
        if (arg == "--plain" || arg == "--no-tui") {
            force_plain = true;
        } else if (arg == "--play") {
            force_play = true;
        } else if (arg == "--thumbnail") {
            force_thumbnail = true;
        } else if (arg == "--quality" || arg == "--resolution") {
            if (i + 1 >= argc) {
                std::println(stderr, "Missing value for {}", arg);
                return 2;
            }
            const int parsed = parse_quality(argv[++i]);
            if (parsed < 0) {
                std::println(stderr, "Invalid resolution: {}", argv[i]);
                return 2;
            }
            quality_height = parsed;
        } else if (arg.starts_with("--quality=") || arg.starts_with("--resolution=")) {
            const std::string_view value = arg.substr(arg.find('=') + 1);
            const int parsed = parse_quality(value);
            if (parsed < 0) {
                std::println(stderr, "Invalid resolution: {}", value);
                return 2;
            }
            quality_height = parsed;
        } else if (arg == "-V" || arg == "--version") {
            std::println("hanimepp {}", hanimepp::kVersion);
            return 0;
        } else if (arg == "-h" || arg == "--help") {
            print_usage(argv[0]);
            return 0;
        } else if (arg.starts_with("--")) {
            std::println(stderr, "Unknown option: {}", arg);
            print_usage(argv[0]);
            return 2;
        } else {
            url = arg;
        }
    }

    if (force_play) {
        return play_mode(url, quality_height);
    }
    if (force_thumbnail) {
        return thumbnail_mode(url);
    }

    auto html = hanimepp::fetch_html(url);
    if (!html) {
        std::println(stderr, "Fetch failed (error {})", scrape_error_name(html.error()));
        return 1;
    }

    auto links = hanimepp::extract_links(*html, url);
    if (!links) {
        std::println(stderr, "Parse failed (error {})", scrape_error_name(links.error()));
        return 1;
    }

    auto cards = hanimepp::extract_video_cards(*html, url);
    if (!cards) {
        std::println(stderr, "Parse failed (error {})", scrape_error_name(cards.error()));
        return 1;
    }
    auto release_cards = hanimepp::extract_new_release_cards(*html, url);
    if (!release_cards) {
        std::println(stderr, "Parse failed (error {})", scrape_error_name(release_cards.error()));
        return 1;
    }

    std::unordered_map<std::string, hanimepp::VideoCard> video_cards;
    video_cards.reserve(cards->size() + release_cards->size());
    for (auto& card : *cards) {
        const std::string key = card.url;
        video_cards.emplace(key, std::move(card));
    }

    auto categories = hanimepp::categorize_links(*links);
    if (!release_cards->empty()) {
        // The Videos section lists New Releases (series), replacing both the
        // old Recent Uploads episode feed and the separate Series category.
        std::erase_if(categories, [](const hanimepp::Category& category) {
            return category.name == "Videos" || category.name == "Series";
        });
        hanimepp::Category videos{"Videos", {}};
        videos.urls.reserve(release_cards->size());
        for (auto& card : *release_cards) {
            videos.urls.push_back(card.url);
            video_cards.insert_or_assign(card.url, std::move(card));
        }
        categories.insert(categories.begin(), std::move(videos));
    }

    const bool interactive = !force_plain &&
                             isatty(STDIN_FILENO) && isatty(STDOUT_FILENO);

    if (interactive) {
        return hanimepp::run_tui(categories, url, video_cards, quality_height);
    }

    print_plain(categories, url, video_cards);
    return 0;
}
