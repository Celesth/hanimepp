#include "./parser/html_parser.hpp"
#include "./client/http_client.hpp"
#include "./modules/categories.hpp"
#include "./modules/site.hpp"
#include "./ui/tui.hpp"

#include <cstring>
#include <print>
#include <string_view>
#include <unistd.h>

namespace {

void print_usage(const char* program) {
    std::println("Usage: {} [options] [url]", program);
    std::println("  url          Page to fetch (default: {})", hanimepp::kBaseUrl);
    std::println("  --plain      Print categorized links without the TUI");
    std::println("  -h, --help   Show this help");
}

void print_plain(
    const std::vector<hanimepp::Category>& categories,
    std::string_view url
) {
    std::size_t total = 0;
    for (const auto& category : categories) {
        total += category.urls.size();
    }

    std::println("Found {} unique links on {}:", total, url);
    for (const auto& category : categories) {
        std::println("\n[{}] ({})", category.name, category.urls.size());
        for (const auto& href : category.urls) {
            std::println("  {}", href);
        }
    }
}

} // namespace

int main(int argc, char** argv) {
    bool force_plain = false;
    std::string_view url = hanimepp::kBaseUrl;

    for (int i = 1; i < argc; ++i) {
        const std::string_view arg = argv[i];
        if (arg == "--plain" || arg == "--no-tui") {
            force_plain = true;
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

    auto categories = hanimepp::categorize_links(*links);
    const bool interactive = !force_plain &&
                             isatty(STDIN_FILENO) && isatty(STDOUT_FILENO);

    if (interactive) {
        return hanimepp::run_tui(categories, url);
    }

    print_plain(categories, url);
    return 0;
}
