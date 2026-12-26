#include "../client/http_client.hpp"
#include "../modules/site.hpp"
#include "../parser/html_parser.hpp"
#include "../video/video.hpp"

#include <jni.h>
#include <nlohmann/json.hpp>
#include <string>

namespace {

std::string jstring_to_utf8(JNIEnv* env, jstring value) {
    if (!value) {
        return {};
    }
    const char* chars = env->GetStringUTFChars(value, nullptr);
    if (!chars) {
        return {};
    }
    std::string out{chars};
    env->ReleaseStringUTFChars(value, chars);
    return out;
}

jbyteArray respond_json(JNIEnv* env, const nlohmann::json& payload) {
    const std::string body = payload.dump();
    jbyteArray array = env->NewByteArray(static_cast<jsize>(body.size()));
    if (!array) {
        return nullptr;
    }
    if (!body.empty()) {
        env->SetByteArrayRegion(
            array,
            0,
            static_cast<jsize>(body.size()),
            reinterpret_cast<const jbyte*>(body.data())
        );
    }
    return array;
}

nlohmann::json error_payload(ScrapeError error) {
    return {
        {"ok", false},
        {"error", scrape_error_name(error)},
    };
}

nlohmann::json card_json(const hanimepp::VideoCard& card) {
    return {
        {"url", card.url},
        {"title", card.title},
        {"poster_url", card.poster_url},
    };
}

nlohmann::json series_json(const hanimepp::SeriesInfo& info) {
    nlohmann::json tags = nlohmann::json::array();
    for (const auto& tag : info.tags) {
        tags.push_back(tag);
    }

    nlohmann::json episodes = nlohmann::json::array();
    for (const auto& episode : info.episodes) {
        episodes.push_back({
            {"url", episode.url},
            {"title", episode.title},
            {"poster_url", episode.poster_url},
            {"number", episode.number},
        });
    }

    return {
        {"url", info.url},
        {"title", info.title},
        {"cover_url", info.cover_url},
        {"synopsis", info.synopsis},
        {"year", info.year},
        {"status", info.status},
        {"brand", info.brand},
        {"views", info.views},
        {"tags", std::move(tags)},
        {"episodes", std::move(episodes)},
    };
}

nlohmann::json stream_json(const hanimepp::VideoStream& stream) {
    nlohmann::json subtitles = nlohmann::json::array();
    for (const auto& track : stream.subtitles) {
        subtitles.push_back({
            {"language", track.language},
            {"label", track.label},
            {"url", track.url},
            {"is_default", track.is_default},
        });
    }

    nlohmann::json variants = nlohmann::json::array();
    for (const auto& variant : stream.variants) {
        variants.push_back({
            {"resolution", variant.resolution},
            {"width", variant.width},
            {"height", variant.height},
            {"bandwidth", variant.bandwidth},
            {"url", variant.url},
        });
    }

    return {
        {"page_url", stream.page_url},
        {"embed_url", stream.embed_url},
        {"stream_url", stream.stream_url},
        {"poster_url", stream.poster_url},
        {"subtitles", std::move(subtitles)},
        {"variants", std::move(variants)},
    };
}

} // namespace

extern "C" JNIEXPORT jbyteArray JNICALL
Java_moe_hanimepp_NativeBridge_getHomeJson(JNIEnv* env, jobject /*thiz*/) {
    auto html = hanimepp::fetch_html(hanimepp::kBaseUrl);
    if (!html) {
        return respond_json(env, error_payload(html.error()));
    }

    auto cards = hanimepp::extract_new_release_cards(*html, hanimepp::kBaseUrl);
    if (!cards) {
        return respond_json(env, error_payload(cards.error()));
    }

    nlohmann::json items = nlohmann::json::array();
    for (const auto& card : *cards) {
        items.push_back(card_json(card));
    }
    return respond_json(env, {
        {"ok", true},
        {"items", std::move(items)},
    });
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_moe_hanimepp_NativeBridge_getSeriesJson(
    JNIEnv* env,
    jobject /*thiz*/,
    jstring jurl
) {
    const std::string url = jstring_to_utf8(env, jurl);
    if (url.empty()) {
        return respond_json(env, error_payload(ScrapeError::ParseFailed));
    }

    auto html = hanimepp::fetch_html(url);
    if (!html) {
        return respond_json(env, error_payload(html.error()));
    }

    auto info = hanimepp::extract_series_info(*html, url);
    if (!info) {
        return respond_json(env, error_payload(info.error()));
    }

    return respond_json(env, {
        {"ok", true},
        {"series", series_json(*info)},
    });
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_moe_hanimepp_NativeBridge_resolveStreamJson(
    JNIEnv* env,
    jobject /*thiz*/,
    jstring jurl
) {
    const std::string url = jstring_to_utf8(env, jurl);
    if (url.empty()) {
        return respond_json(env, error_payload(ScrapeError::ParseFailed));
    }

    auto stream = hanimepp::resolve_video_stream(url);
    if (!stream) {
        return respond_json(env, error_payload(stream.error()));
    }

    return respond_json(env, {
        {"ok", true},
        {"stream", stream_json(*stream)},
    });
}
