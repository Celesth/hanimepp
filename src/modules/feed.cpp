#include "feed.hpp"

#include "../core/url.hpp"
#include "cache.hpp"

#include <chrono>
#include <utility>

namespace hanimepp {
namespace {

bool is_search_page(std::string_view url) {
    const auto scheme = url.find("://");
    const auto start = (scheme == std::string_view::npos) ? 0 : scheme + 3;
    const auto path_start = url.find('/', start);
    return path_start != std::string_view::npos &&
           url.substr(path_start).starts_with("/search");
}

} // namespace

std::expected<FeedPage, ScrapeError> load_feed_page(
    std::string_view url,
    bool force_refresh
) {
    const bool search = is_search_page(url);
    const auto max_age = search ? std::chrono::minutes(10) : std::chrono::minutes(15);
    auto html = load_or_fetch_html(url, max_age, force_refresh);
    if (!html) {
        return std::unexpected(html.error());
    }

    auto links = extract_links(*html, url);
    if (!links) {
        return std::unexpected(links.error());
    }

    FeedPage page;
    page.source_url = std::string{url};

    auto add_card = [&](VideoCard card) {
        if (card.url.empty()) {
            return;
        }
        const std::string key = card.url;
        page.video_cards.insert_or_assign(key, std::move(card));
    };

    auto append_links_categories = [&](bool skip_home_sections) {
        auto categorized = categorize_links(*links);
        for (auto& category : categorized) {
            if (skip_home_sections &&
                (category.name == "Videos" || category.name == "Series" ||
                 category.name == "Trending" || category.name == "Upcoming")) {
                continue;
            }
            page.categories.push_back(std::move(category));
        }
    };

    if (search) {
        auto results = extract_search_cards(*html, url);
        if (results && !results->empty()) {
            Category category{"Search Results", {}};
            category.urls.reserve(results->size());
            for (auto& card : *results) {
                category.urls.push_back(card.url);
                add_card(std::move(card));
            }
            page.categories.push_back(std::move(category));
            return page;
        }
    } else {
        auto sections = extract_home_sections(*html, url);
        if (sections && !sections->empty()) {
            for (auto& section : *sections) {
                Category category{std::move(section.title), {}};
                category.urls.reserve(section.items.size());
                for (auto& card : section.items) {
                    category.urls.push_back(card.url);
                    add_card(std::move(card));
                }
                page.categories.push_back(std::move(category));
            }
            append_links_categories(true);
            return page;
        }
    }

    // Generic fallback for non-home/non-search pages and partial layouts.
    if (auto anchor_cards = extract_video_cards(*html, url)) {
        for (auto& card : *anchor_cards) {
            add_card(std::move(card));
        }
    }

    if (search) {
        auto categorized = categorize_links(*links);
        for (auto& category : categorized) {
            if (category.name == "Videos" && !category.urls.empty()) {
                category.name = "Search Results";
            }
            page.categories.push_back(std::move(category));
        }
        return page;
    }

    auto release_cards = extract_new_release_cards(*html, url);
    if (release_cards && !release_cards->empty()) {
        Category videos{"Videos", {}};
        videos.urls.reserve(release_cards->size());
        for (auto& card : *release_cards) {
            videos.urls.push_back(card.url);
            add_card(std::move(card));
        }
        auto categorized = categorize_links(*links);
        std::erase_if(categorized, [](const Category& category) {
            return category.name == "Videos" || category.name == "Series";
        });
        categorized.insert(categorized.begin(), std::move(videos));
        page.categories = std::move(categorized);
        return page;
    }

    append_links_categories(false);
    return page;
}

} // namespace hanimepp
