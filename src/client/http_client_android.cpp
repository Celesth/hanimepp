#include "http_client.hpp"

#include "../modules/site.hpp"

#include <jni.h>
#include <string>
#include <string_view>

namespace hanimepp {
namespace {

JavaVM* g_vm = nullptr;

std::expected<std::string, ScrapeError> fetch_via_kotlin(
    std::string_view url,
    std::string_view accept,
    std::string_view referer
) {
    if (!g_vm) {
        return std::unexpected(ScrapeError::FetchFailed);
    }

    JNIEnv* env = nullptr;
    if (g_vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK || !env) {
        return std::unexpected(ScrapeError::FetchFailed);
    }

    jclass bridge_class = env->FindClass("moe/hanimepp/NativeBridge");
    if (!bridge_class) {
        env->ExceptionClear();
        return std::unexpected(ScrapeError::FetchFailed);
    }
    jmethodID method = env->GetStaticMethodID(
        bridge_class,
        "httpGet",
        "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)[B"
    );
    if (!method) {
        env->ExceptionClear();
        env->DeleteLocalRef(bridge_class);
        return std::unexpected(ScrapeError::FetchFailed);
    }

    const std::string url_str{url};
    const std::string accept_str{accept};
    const std::string referer_str{referer};
    jstring jurl = env->NewStringUTF(url_str.c_str());
    jstring jaccept = env->NewStringUTF(accept_str.c_str());
    jstring jreferer = env->NewStringUTF(referer_str.c_str());

    auto result = static_cast<jbyteArray>(
        env->CallStaticObjectMethod(bridge_class, method, jurl, jaccept, jreferer)
    );

    env->DeleteLocalRef(jurl);
    env->DeleteLocalRef(jaccept);
    env->DeleteLocalRef(jreferer);
    env->DeleteLocalRef(bridge_class);

    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        if (result) {
            env->DeleteLocalRef(result);
        }
        return std::unexpected(ScrapeError::FetchFailed);
    }
    if (!result) {
        return std::unexpected(ScrapeError::FetchFailed);
    }

    const jsize size = env->GetArrayLength(result);
    if (size < 0 || static_cast<std::size_t>(size) > kMaxResponseBytes) {
        env->DeleteLocalRef(result);
        return std::unexpected(ScrapeError::ResponseTooLarge);
    }

    std::string body(static_cast<std::size_t>(size), '\0');
    if (size > 0) {
        env->GetByteArrayRegion(
            result,
            0,
            size,
            reinterpret_cast<jbyte*>(body.data())
        );
    }
    env->DeleteLocalRef(result);

    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return std::unexpected(ScrapeError::FetchFailed);
    }
    return body;
}

} // namespace

std::expected<std::string, ScrapeError> fetch_html(std::string_view url) {
    return fetch_via_kotlin(url, "text/html,application/xhtml+xml", {});
}

std::expected<std::string, ScrapeError> fetch_bytes(std::string_view url) {
    return fetch_via_kotlin(
        url,
        "image/avif,image/webp,image/png,image/jpeg,image/*;q=0.8,*/*;q=0.5",
        {}
    );
}

std::expected<std::string, ScrapeError> fetch_bytes(
    std::string_view url,
    std::string_view referer
) {
    return fetch_via_kotlin(
        url,
        "image/avif,image/webp,image/png,image/jpeg,image/*;q=0.8,*/*;q=0.5",
        referer
    );
}

std::expected<std::string, ScrapeError> fetch_text(
    std::string_view url,
    std::string_view referer
) {
    return fetch_via_kotlin(
        url,
        "application/vnd.apple.mpegurl,application/x-mpegURL,text/plain,*/*;q=0.8",
        referer
    );
}

} // namespace hanimepp

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void* /*reserved*/) {
    hanimepp::g_vm = vm;
    return JNI_VERSION_1_6;
}
