#pragma once

#include <chrono>
#include <string_view>

namespace hanimepp {
inline constexpr std::string_view kBaseUrl = "https://hanime.moe/";

// Keep traffic gentle and predictable: one request at a time, spaced out,
// with a small number of retries and a hard cap on downloaded page size.
inline constexpr std::chrono::milliseconds kMinRequestInterval{1500};
inline constexpr int kMaxRequestAttempts{3};
inline constexpr std::chrono::milliseconds kRequestTimeout{15000};
inline constexpr std::chrono::milliseconds kConnectTimeout{5000};
inline constexpr std::chrono::milliseconds kBaseRetryDelay{2000};
inline constexpr std::chrono::milliseconds kMaxRetryDelay{30000};
inline constexpr std::size_t kMaxResponseBytes{8 * 1024 * 1024};
} // namespace hanimepp
