#pragma once

#include "../modules/scraper_error.hpp"

#include <expected>
#include <string>
#include <string_view>
#include <vector>

namespace hanimepp {

struct SubtitleTrack {
    std::string language;
    std::string label;
    std::string url;
    bool is_default{false};
};

struct VideoVariant {
    std::string resolution;
    int width{0};
    int height{0};
    int bandwidth{0};
    std::string url;
};

struct VideoStream {
    std::string page_url;
    std::string embed_url;
    std::string stream_url;
    std::string poster_url;
    std::vector<SubtitleTrack> subtitles;
    std::vector<VideoVariant> variants;
};

// Extract the embed/player URL from a hanime.moe video page.
std::expected<std::string, ScrapeError> extract_embed_url(
    std::string_view html,
    std::string_view page_url
);

// Extract the poster image URL from a hanime.moe video page.
std::expected<std::string, ScrapeError> extract_poster_url(
    std::string_view html,
    std::string_view page_url
);

// Extract the direct HLS/media stream URL from an embed player page.
std::expected<std::string, ScrapeError> extract_stream_url(
    std::string_view html,
    std::string_view embed_url
);

// Fetch the video page + embed page (through the rate-limited client)
// and resolve the final stream URL.
std::expected<VideoStream, ScrapeError> resolve_video_stream(std::string_view page_url);

// Launch mpv on the resolved stream and wait for it to exit.
// quality_height is 0 for automatic/best, otherwise a target height such as
// 1080, 720, 480 or 420.
std::expected<void, ScrapeError> play_video(
    const VideoStream& video,
    int quality_height = 0
);

} // namespace hanimepp
