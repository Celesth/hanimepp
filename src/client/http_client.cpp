#include "http_client.hpp"

#include "../modules/site.hpp"
#include "../modules/version.hpp"

#include <algorithm>
#include <chrono>
#include <cpr/cpr.h>
#include <cstdlib>
#include <mutex>
#include <string>
#include <thread>

namespace hanimepp {
namespace {

std::mutex g_rate_mutex;
std::chrono::steady_clock::time_point g_next_request{};

// Reserve the next request slot so calls are spaced by at least
// kMinRequestInterval even if fetch_html/fetch_bytes are called repeatedly.
void wait_for_request_slot() {
    std::unique_lock lock(g_rate_mutex);
    auto now = std::chrono::steady_clock::now();
    if (now < g_next_request) {
        const auto delay = g_next_request - now;
        lock.unlock();
        std::this_thread::sleep_for(delay);
        lock.lock();
        now = std::chrono::steady_clock::now();
    }
    g_next_request = now + kMinRequestInterval;
}

std::chrono::milliseconds retry_after_delay(const cpr::Response& res) {
    auto it = res.header.find("Retry-After");
    if (it == res.header.end()) {
        return std::chrono::milliseconds{0};
    }

    char* end = nullptr;
    const long seconds = std::strtol(it->second.c_str(), &end, 10);
    if (end == it->second.c_str() || seconds <= 0) {
        return std::chrono::milliseconds{0};
    }
    const auto requested = std::chrono::seconds{seconds};
    const auto capped = std::min(
        std::chrono::duration_cast<std::chrono::milliseconds>(requested),
        kMaxRetryDelay
    );
    return std::max(capped, std::chrono::milliseconds{0});
}

bool is_retryable_status(long status) {
    return status == 408 || status == 425 || status == 429 ||
           (status >= 500 && status <= 599);
}

std::expected<std::string, ScrapeError> fetch_impl(
    std::string_view url,
    std::string_view accept,
    std::string_view referer
) {
    cpr::Header headers{
        {"User-Agent", std::string{kUserAgent}},
        {"Accept", std::string{accept}},
    };
    if (!referer.empty()) {
        headers["Referer"] = std::string{referer};
    }

    for (int attempt = 0; attempt < kMaxRequestAttempts; ++attempt) {
        wait_for_request_slot();

        cpr::Response res = cpr::Get(
            cpr::Url{std::string{url}},
            headers,
            cpr::Timeout{kRequestTimeout},
            cpr::ConnectTimeout{kConnectTimeout}
        );

        const bool transport_error = static_cast<bool>(res.error);
        const bool retryable_status = !transport_error && is_retryable_status(res.status_code);
        const bool last_attempt = attempt + 1 >= kMaxRequestAttempts;

        if (!transport_error && !retryable_status) {
            if (res.status_code < 200 || res.status_code >= 300) {
                return std::unexpected(ScrapeError::HttpStatus);
            }
            if (res.text.size() > kMaxResponseBytes) {
                return std::unexpected(ScrapeError::ResponseTooLarge);
            }
            return res.text;
        }

        if (last_attempt) {
            return std::unexpected(
                transport_error ? ScrapeError::FetchFailed : ScrapeError::HttpStatus
            );
        }

        auto delay = retry_after_delay(res);
        if (delay.count() == 0) {
            delay = kBaseRetryDelay * (1 << attempt);
            delay = std::min(delay, kMaxRetryDelay);
        }
        std::this_thread::sleep_for(delay);
    }

    return std::unexpected(ScrapeError::FetchFailed);
}

} // namespace

std::expected<std::string, ScrapeError> fetch_html(std::string_view url) {
    return fetch_impl(url, "text/html,application/xhtml+xml", {});
}

std::expected<std::string, ScrapeError> fetch_bytes(std::string_view url) {
    return fetch_impl(url, "image/avif,image/webp,image/png,image/jpeg,image/*;q=0.8,*/*;q=0.5", {});
}

std::expected<std::string, ScrapeError> fetch_bytes(
    std::string_view url,
    std::string_view referer
) {
    return fetch_impl(url, "image/avif,image/webp,image/png,image/jpeg,image/*;q=0.8,*/*;q=0.5", referer);
}

std::expected<std::string, ScrapeError> fetch_text(
    std::string_view url,
    std::string_view referer
) {
    return fetch_impl(
        url,
        "application/vnd.apple.mpegurl,application/x-mpegURL,text/plain,*/*;q=0.8",
        referer
    );
}

} // namespace hanimepp
