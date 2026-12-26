#include "video.hpp"

#include "../client/http_client.hpp"
#include "../modules/cache.hpp"
#include "../modules/version.hpp"
#include "../parser/page_data.hpp"

#include <algorithm>
#include <cerrno>
#include <cstdio>
#include <cstdlib>
#include <libxml/uri.h>
#include <libxml/xmlmemory.h>
#include <memory>
#include <string>
#include <sys/types.h>
#include <sys/wait.h>
#include <unistd.h>
#include <vector>

namespace hanimepp {
namespace {

struct XmlCharDeleter {
    void operator()(xmlChar* ptr) const noexcept {
        if (ptr) xmlFree(ptr);
    }
};
using UniqueXmlChar = std::unique_ptr<xmlChar, XmlCharDeleter>;

std::string resolve_url(std::string_view url, std::string_view base) {
    if (url.empty()) {
        return {};
    }
    const std::string url_str{url};
    const std::string base_str{base};
    UniqueXmlChar resolved{xmlBuildURI(
        reinterpret_cast<const xmlChar*>(url_str.c_str()),
        reinterpret_cast<const xmlChar*>(base_str.c_str())
    )};
    if (!resolved) {
        return url_str;
    }
    return reinterpret_cast<const char*>(resolved.get());
}

std::string_view path_of(std::string_view url) {
    const auto scheme = url.find("://");
    const auto start = (scheme == std::string_view::npos) ? 0 : scheme + 3;
    const auto path_start = url.find_first_of('/', start);
    if (path_start == std::string_view::npos) {
        return "/";
    }
    const auto path_end = url.find_first_of("?#", path_start);
    return url.substr(path_start, path_end == std::string_view::npos ? path_end : path_end - path_start);
}

const nlohmann::json* page_props(const nlohmann::json& root) {
    if (!root.is_object()) {
        return nullptr;
    }
    const auto props = root.find("props");
    if (props == root.end() || !props->is_object()) {
        return nullptr;
    }
    return &*props;
}

const nlohmann::json* video_object(const nlohmann::json& root) {
    const auto* props = page_props(root);
    if (!props) {
        return nullptr;
    }
    const auto video = props->find("video");
    if (video == props->end() || !video->is_object()) {
        return nullptr;
    }
    return &*video;
}

std::vector<SubtitleTrack> extract_subtitles(
    std::string_view html,
    std::string_view embed_url
) {
    auto data = parse_page_data(html);
    if (!data) {
        return {};
    }
    const auto* video = video_object(*data);
    if (!video) {
        return {};
    }
    const auto subtitles = video->find("subtitles");
    if (subtitles == video->end() || !subtitles->is_array()) {
        return {};
    }

    std::vector<SubtitleTrack> tracks;
    for (const auto& entry : *subtitles) {
        if (!entry.is_object()) {
            continue;
        }
        std::string url = json_text(entry, "url");
        if (url.empty()) {
            url = json_text(entry, "ass_url");
        }
        if (url.empty()) {
            continue;
        }

        SubtitleTrack track;
        track.language = json_text(entry, "language");
        track.label = json_text(entry, "label");
        track.url = resolve_url(url, embed_url);
        if (const auto def = entry.find("default");
            def != entry.end() && def->is_boolean()) {
            track.is_default = def->get<bool>();
        }
        tracks.push_back(std::move(track));
    }

    auto priority = [](const SubtitleTrack& track) {
        if (track.is_default) {
            return 0;
        }
        if (track.language == "en" || track.language == "eng") {
            return 1;
        }
        return 2;
    };
    std::stable_sort(tracks.begin(), tracks.end(), [&](const auto& a, const auto& b) {
        return priority(a) < priority(b);
    });
    return tracks;
}

std::string_view trim_view(std::string_view text) {
    while (!text.empty() &&
           (text.front() == ' ' || text.front() == '\t' || text.front() == '\r' ||
            text.front() == '\n')) {
        text.remove_prefix(1);
    }
    while (!text.empty() &&
           (text.back() == ' ' || text.back() == '\t' || text.back() == '\r' ||
            text.back() == '\n')) {
        text.remove_suffix(1);
    }
    return text;
}

int parse_int(std::string_view text) {
    int value = 0;
    bool any = false;
    for (const char ch : text) {
        if (ch < '0' || ch > '9') {
            break;
        }
        any = true;
        value = value * 10 + (ch - '0');
        if (value > 100000000) {
            value = 100000000;
            break;
        }
    }
    return any ? value : 0;
}

std::vector<VideoVariant> parse_master_playlist(
    std::string_view body,
    std::string_view master_url
) {
    std::vector<VideoVariant> variants;

    bool pending = false;
    int pending_width = 0;
    int pending_height = 0;
    int pending_bandwidth = 0;

    auto add_variant = [&](std::string_view uri) {
        if (!pending || pending_height <= 0 || uri.empty()) {
            pending = false;
            return;
        }
        VideoVariant variant;
        variant.width = pending_width;
        variant.height = pending_height;
        variant.bandwidth = pending_bandwidth;
        variant.resolution = std::to_string(pending_height) + "p";
        variant.url = resolve_url(trim_view(uri), master_url);
        pending = false;

        auto existing = std::find_if(
            variants.begin(),
            variants.end(),
            [&](const VideoVariant& item) {
                return item.height == variant.height;
            }
        );
        if (existing == variants.end()) {
            variants.push_back(std::move(variant));
        } else if (variant.bandwidth > existing->bandwidth) {
            *existing = std::move(variant);
        }
    };

    std::size_t offset = 0;
    while (offset <= body.size()) {
        const std::size_t end = body.find('\n', offset);
        const std::string_view line = trim_view(
            body.substr(offset, end == std::string_view::npos ? body.size() - offset
                                                              : end - offset)
        );
        if (end == std::string_view::npos) {
            // process final line then exit loop
            offset = body.size() + 1;
        } else {
            offset = end + 1;
        }

        if (line.starts_with("#EXT-X-STREAM-INF:")) {
            pending = true;
            pending_width = 0;
            pending_height = 0;
            pending_bandwidth = 0;
            const std::string_view attrs = line.substr(std::string_view{"#EXT-X-STREAM-INF:"}.size());
            if (const auto pos = attrs.find("BANDWIDTH=");
                pos != std::string_view::npos) {
                pending_bandwidth = parse_int(attrs.substr(pos + 10));
            }
            if (const auto pos = attrs.find("RESOLUTION=");
                pos != std::string_view::npos) {
                const std::string_view value = attrs.substr(pos + 11);
                const auto comma = value.find(',');
                const std::string_view res = value.substr(0, comma);
                const auto x = res.find_first_of("xX");
                if (x != std::string_view::npos) {
                    pending_width = parse_int(res.substr(0, x));
                    pending_height = parse_int(res.substr(x + 1));
                }
            }
            continue;
        }
        if (line.empty() || line.starts_with("#")) {
            continue;
        }
        add_variant(line);
    }

    std::sort(variants.begin(), variants.end(), [](const VideoVariant& a, const VideoVariant& b) {
        if (a.height != b.height) {
            return a.height < b.height;
        }
        return a.bandwidth < b.bandwidth;
    });
    return variants;
}

struct VariantChoice {
    const VideoVariant* variant{nullptr};
    bool downscale{false};
};

VariantChoice choose_variant(
    const std::vector<VideoVariant>& variants,
    int target_height
) {
    VariantChoice choice;
    if (target_height <= 0 || variants.empty()) {
        return choice;
    }

    for (const auto& variant : variants) {
        if (variant.height == target_height) {
            if (!choice.variant || variant.bandwidth > choice.variant->bandwidth) {
                choice.variant = &variant;
            }
        }
    }
    if (choice.variant) {
        return choice;
    }

    // No exact server variant (e.g. 420p): select the next larger server
    // variant and downscale it so the requested output height is honored.
    for (const auto& variant : variants) {
        if (variant.height > target_height) {
            if (!choice.variant ||
                variant.height < choice.variant->height ||
                (variant.height == choice.variant->height &&
                 variant.bandwidth > choice.variant->bandwidth)) {
                choice.variant = &variant;
                choice.downscale = true;
            }
        }
    }
    if (choice.variant) {
        return choice;
    }

    // Requested height is above the server maximum: use the best available.
    for (const auto& variant : variants) {
        if (!choice.variant ||
            variant.height > choice.variant->height ||
            (variant.height == choice.variant->height &&
             variant.bandwidth > choice.variant->bandwidth)) {
            choice.variant = &variant;
        }
    }
    choice.downscale = false;
    return choice;
}

} // namespace

std::expected<std::string, ScrapeError> extract_embed_url(
    std::string_view html,
    std::string_view page_url
) {
    auto data = parse_page_data(html);
    if (!data) {
        return std::unexpected(data.error());
    }

    auto source_url_from = [&](const nlohmann::json* sources) -> std::string {
        if (!sources || !sources->is_array()) {
            return {};
        }
        for (const auto& source : *sources) {
            if (!source.is_object()) {
                continue;
            }
            const std::string url = json_text(source, "url");
            if (!url.empty()) {
                return resolve_url(url, page_url);
            }
        }
        return {};
    };

    if (const auto* video = video_object(*data)) {
        const auto sources = video->find("sources");
        if (sources != video->end()) {
            if (auto url = source_url_from(&*sources); !url.empty()) {
                return url;
            }
        }
    }
    if (const auto* props = page_props(*data)) {
        const auto sources = props->find("sources");
        if (sources != props->end()) {
            if (auto url = source_url_from(&*sources); !url.empty()) {
                return url;
            }
        }
    }
    return std::unexpected(ScrapeError::ParseFailed);
}

std::expected<std::string, ScrapeError> extract_poster_url(
    std::string_view html,
    std::string_view page_url
) {
    auto data = parse_page_data(html);
    if (!data) {
        return std::unexpected(data.error());
    }

    std::string poster;
    if (const auto* video = video_object(*data)) {
        poster = json_text(*video, "poster");
        if (poster.empty()) {
            poster = json_text(*video, "thumbnail");
        }
    }
    if (poster.empty()) {
        if (const auto* props = page_props(*data)) {
            const auto seo = props->find("seo");
            if (seo != props->end() && seo->is_object()) {
                poster = json_text(*seo, "image");
            }
        }
    }
    if (poster.empty()) {
        return std::unexpected(ScrapeError::ParseFailed);
    }
    return resolve_url(poster, page_url);
}

std::expected<std::string, ScrapeError> extract_stream_url(
    std::string_view html,
    std::string_view embed_url
) {
    auto data = parse_page_data(html);
    if (!data) {
        return std::unexpected(data.error());
    }
    const auto* video = video_object(*data);
    if (!video) {
        return std::unexpected(ScrapeError::ParseFailed);
    }
    const std::string stream_url = json_text(*video, "stream_url");
    if (stream_url.empty()) {
        return std::unexpected(ScrapeError::ParseFailed);
    }
    return resolve_url(stream_url, embed_url);
}

std::expected<VideoStream, ScrapeError> resolve_video_stream(std::string_view page_url) {
    if (!path_of(page_url).starts_with("/videos/")) {
        return std::unexpected(ScrapeError::ParseFailed);
    }

    auto page_html = fetch_html(page_url);
    if (!page_html) {
        return std::unexpected(page_html.error());
    }

    auto embed_url = extract_embed_url(*page_html, page_url);
    if (!embed_url) {
        return std::unexpected(embed_url.error());
    }

    auto poster_url = extract_poster_url(*page_html, page_url);

    auto embed_html = fetch_html(*embed_url);
    if (!embed_html) {
        return std::unexpected(embed_html.error());
    }

    auto stream_url = extract_stream_url(*embed_html, *embed_url);
    if (!stream_url) {
        return std::unexpected(stream_url.error());
    }

    std::vector<VideoVariant> variants;
    if (auto master = fetch_text(*stream_url, *embed_url)) {
        variants = parse_master_playlist(*master, *stream_url);
    }

    return VideoStream{
        std::string{page_url},
        *embed_url,
        *stream_url,
        poster_url ? *poster_url : std::string{},
        extract_subtitles(*embed_html, *embed_url),
        std::move(variants),
    };
}

std::expected<void, ScrapeError> play_video(
    const VideoStream& video,
    int quality_height
) {
    const std::string referer = "--referrer=" + video.embed_url;
    const std::string user_agent = "--user-agent=" + std::string{kUserAgent};

    std::vector<std::string> args{
        "mpv",
        referer,
        user_agent,
    };

    for (const auto& track : video.subtitles) {
        auto path = cache_file(track.url, video.embed_url);
        if (!path) {
            std::fprintf(
                stderr,
                "Subtitle download failed (%s): %s\n",
                track.label.empty() ? track.language.c_str() : track.label.c_str(),
                scrape_error_name(path.error())
            );
            continue;
        }
        args.push_back("--sub-file=" + path->string());
    }

    std::string stream_to_play = video.stream_url;
    if (quality_height > 0) {
        const VariantChoice choice = choose_variant(video.variants, quality_height);
        if (choice.variant) {
            stream_to_play = choice.variant->url;
            if (choice.downscale) {
                args.push_back("--vf=scale=-2:" + std::to_string(quality_height));
            }
        } else {
            // Could not read the master playlist; still honor a downscaled
            // output size where possible.
            args.push_back("--vf=scale=-2:" + std::to_string(quality_height));
        }
    }

    args.push_back("--");
    args.push_back(stream_to_play);

    std::vector<char*> argv;
    argv.reserve(args.size() + 1);
    for (auto& arg : args) {
        argv.push_back(arg.data());
    }
    argv.push_back(nullptr);

    const pid_t pid = fork();
    if (pid < 0) {
        return std::unexpected(ScrapeError::PlaybackFailed);
    }
    if (pid == 0) {
        execvp("mpv", argv.data());
        _exit(127);
    }

    int status = 0;
    while (waitpid(pid, &status, 0) < 0) {
        if (errno != EINTR) {
            return std::unexpected(ScrapeError::PlaybackFailed);
        }
    }
    if (!WIFEXITED(status) || WEXITSTATUS(status) != 0) {
        return std::unexpected(ScrapeError::PlaybackFailed);
    }
    return {};
}

} // namespace hanimepp
