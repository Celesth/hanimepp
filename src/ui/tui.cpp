#include "tui.hpp"

#include "../client/http_client.hpp"
#include "../core/url.hpp"
#include "../modules/cache.hpp"
#include "../modules/feed.hpp"
#include "../video/video.hpp"
#include "image.hpp"

#include <algorithm>
#include <cctype>
#include <cstdio>
#include <poll.h>
#include <string>
#include <sys/ioctl.h>
#include <termios.h>
#include <unistd.h>
#include <unordered_map>
#include <unordered_set>
#include <utility>
#include <vector>

namespace hanimepp {
namespace {

class RawTerminal {
  public:
    RawTerminal() {
        if (tcgetattr(STDIN_FILENO, &original_) == 0) {
            have_original_ = true;
            resume();
        }
    }

    ~RawTerminal() {
        suspend();
    }

    RawTerminal(const RawTerminal&) = delete;
    RawTerminal& operator=(const RawTerminal&) = delete;

    void suspend() {
        if (!active_) {
            return;
        }
        write_all("\x1b[?25h\x1b[?1049l");
        tcsetattr(STDIN_FILENO, TCSAFLUSH, &original_);
        active_ = false;
    }

    void resume() {
        if (active_ || !have_original_) {
            return;
        }
        termios raw = original_;
        raw.c_lflag &= static_cast<tcflag_t>(~(ECHO | ICANON | ISIG | IEXTEN));
        raw.c_iflag &= static_cast<tcflag_t>(~(IXON | ICRNL));
        raw.c_cc[VMIN] = 1;
        raw.c_cc[VTIME] = 0;
        if (tcsetattr(STDIN_FILENO, TCSAFLUSH, &raw) != 0) {
            return;
        }
        active_ = true;
        write_all("\x1b[?1049h\x1b[?25l");
    }

    static void write_all(const std::string& text) {
        std::size_t offset = 0;
        while (offset < text.size()) {
            const ssize_t written = ::write(STDOUT_FILENO, text.data() + offset, text.size() - offset);
            if (written <= 0) {
                break;
            }
            offset += static_cast<std::size_t>(written);
        }
    }

  private:
    termios original_{};
    bool have_original_{false};
    bool active_{false};
};

struct Size {
    int width{80};
    int height{24};
};

Size terminal_size() {
    winsize ws{};
    if (ioctl(STDOUT_FILENO, TIOCGWINSZ, &ws) == 0 && ws.ws_col > 0 && ws.ws_row > 0) {
        return Size{ws.ws_col, ws.ws_row};
    }
    return Size{};
}

enum class Key {
    Up,
    Down,
    Left,
    Right,
    Enter,
    Back,
    Preview,
    Quality,
    Search,
    Quit,
    None,
};

Key read_key() {
    unsigned char c = 0;
    const ssize_t n = ::read(STDIN_FILENO, &c, 1);
    if (n <= 0) {
        return Key::Quit;
    }

    if (c == 27) {
        pollfd pfd{STDIN_FILENO, POLLIN, 0};
        if (poll(&pfd, 1, 30) <= 0) {
            return Key::Back;
        }
        unsigned char seq[2] = {0, 0};
        if (::read(STDIN_FILENO, &seq[0], 1) != 1) {
            return Key::Back;
        }
        if (seq[0] == '[' && ::read(STDIN_FILENO, &seq[1], 1) == 1) {
            switch (seq[1]) {
                case 'A': return Key::Up;
                case 'B': return Key::Down;
                case 'C': return Key::Right;
                case 'D': return Key::Left;
                default: return Key::None;
            }
        }
        return Key::None;
    }

    switch (c) {
        case 'k': return Key::Up;
        case 'j': return Key::Down;
        case 'h': return Key::Left;
        case 'l': return Key::Right;
        case '\r':
        case '\n': return Key::Enter;
        case 127:
        case 8: return Key::Back;
        case 'p':
        case 'P':
        case 'v':
        case 'V': return Key::Preview;
        case 'r':
        case 'R': return Key::Quality;
        case '/': return Key::Search;
        case 'q':
        case 'Q':
        case 3: return Key::Quit;
        default: return Key::None;
    }
}

std::string sanitize(std::string_view text) {
    std::string out;
    out.reserve(text.size());
    for (const unsigned char ch : text) {
        if (ch == '\t') {
            out.push_back(' ');
        } else if (ch >= 0x20 && ch != 0x7F) {
            out.push_back(static_cast<char>(ch));
        }
    }
    return out;
}

int display_width(std::string_view text) {
    int width = 0;
    for (const unsigned char ch : text) {
        if ((ch & 0xC0) != 0x80) {
            ++width;
        }
    }
    return width;
}

std::string prefix_cols(std::string_view text, int cols) {
    if (cols <= 0) {
        return {};
    }
    std::string out;
    int count = 0;
    for (const unsigned char ch : text) {
        if ((ch & 0xC0) != 0x80) {
            if (count >= cols) {
                break;
            }
            ++count;
        }
        out.push_back(static_cast<char>(ch));
    }
    return out;
}

std::string fit(std::string text, int width) {
    if (width <= 0) {
        return {};
    }
    if (display_width(text) <= width) {
        return text;
    }
    if (width <= 3) {
        return prefix_cols(text, width);
    }
    return prefix_cols(text, width - 3) + "...";
}

std::string pad_right(std::string text, int width) {
    const int current = display_width(text);
    if (current < width) {
        text.append(static_cast<std::size_t>(width - current), ' ');
    }
    return text;
}

std::string center_text(std::string_view text, int width) {
    const int current = display_width(text);
    if (current >= width) {
        return fit(std::string{text}, width);
    }
    const int left = (width - current) / 2;
    return std::string(static_cast<std::size_t>(left), ' ') + std::string{text};
}

std::string panel_line(std::string content, int inner_width, bool selected = false) {
    content = pad_right(fit(std::move(content), inner_width), inner_width);
    if (selected) {
        return "| \x1b[7m" + content + "\x1b[0m |";
    }
    return "| " + content + " |";
}

std::string horizontal_border(int panel_width) {
    return "+" + std::string(static_cast<std::size_t>(std::max(0, panel_width - 2)), '-') + "+";
}

struct PanelLayout {
    int panel_width{};
    int panel_height{};
    int left{};
    int top{};
    int inner_width{};
    int list_height{};
};

PanelLayout make_layout(const Size& size, int desired_rows, bool fill_height) {
    PanelLayout layout;
    layout.panel_width = std::min(96, std::max(1, size.width - 4));
    if (layout.panel_width < 20) {
        layout.panel_width = std::max(1, size.width - 2);
    }
    const int max_height = std::max(1, size.height - 2);
    if (fill_height) {
        layout.panel_height = std::min(max_height, std::max(9, size.height - 4));
    } else {
        layout.panel_height = std::clamp(desired_rows, 9, max_height);
    }
    layout.panel_height = std::max(1, std::min(layout.panel_height, size.height));
    layout.left = std::max(0, (size.width - layout.panel_width) / 2);
    layout.top = std::max(0, (size.height - layout.panel_height) / 2);
    layout.inner_width = std::max(1, layout.panel_width - 4);
    layout.list_height = std::max(1, layout.panel_height - 6);
    return layout;
}

void draw_panel(const PanelLayout& layout, const std::vector<std::string>& lines) {
    std::string frame = "\x1b[H\x1b[2J";
    for (int row = 0; row < layout.panel_height; ++row) {
        frame += "\x1b[" + std::to_string(layout.top + row + 1) + ";" +
                 std::to_string(layout.left + 1) + "H";
        frame += lines[static_cast<std::size_t>(row)];
    }
    RawTerminal::write_all(frame);
}

bool path_starts_with(std::string_view url, std::string_view prefix) {
    const auto scheme = url.find("://");
    const auto start = (scheme == std::string_view::npos) ? 0 : scheme + 3;
    const auto path_start = url.find('/', start);
    return path_start != std::string_view::npos &&
           url.substr(path_start).starts_with(prefix);
}

bool is_video_page_url(std::string_view url) {
    return path_starts_with(url, "/videos/");
}

bool is_series_page_url(std::string_view url) {
    return path_starts_with(url, "/series/");
}

std::string fallback_title_from_url(std::string_view url) {
    const auto slash = url.rfind('/');
    std::string slug = slash == std::string_view::npos ? std::string{url}
                                                       : std::string{url.substr(slash + 1)};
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

void draw_centered_message(const Size& size, const std::string& line1, const std::string& line2) {
    const std::string text1 = fit(sanitize(line1), std::max(1, size.width - 2));
    const std::string text2 = fit(sanitize(line2), std::max(1, size.width - 2));
    const int row1 = std::max(1, size.height / 2 - (text2.empty() ? 0 : 1));
    const int row2 = row1 + 1;
    const int col1 = std::max(1, (size.width - display_width(text1)) / 2 + 1);
    const int col2 = std::max(1, (size.width - display_width(text2)) / 2 + 1);

    std::string frame = "\x1b[H\x1b[2J";
    frame += "\x1b[" + std::to_string(row1) + ";" + std::to_string(col1) + "H" + text1;
    if (!text2.empty()) {
        frame += "\x1b[" + std::to_string(row2) + ";" + std::to_string(col2) + "H" + text2;
    }
    RawTerminal::write_all(frame);
}

void wait_for_enter() {
    std::fputs("Press Enter to return to hanimepp...", stdout);
    std::fflush(stdout);
    int ch = 0;
    while ((ch = std::getchar()) != EOF && ch != '\n') {
    }
}

std::string prompt_search(RawTerminal& terminal) {
    terminal.suspend();
    const std::string prompt = "Search hanime.moe: ";
    RawTerminal::write_all(prompt);
    std::string query;
    char ch = 0;
    while (::read(STDIN_FILENO, &ch, 1) == 1) {
        if (ch == '\n' || ch == '\r') {
            break;
        }
        if ((ch == 127 || ch == 8) && !query.empty()) {
            query.pop_back();
            RawTerminal::write_all("\b \b");
        } else if (static_cast<unsigned char>(ch) >= 0x20 && ch != 127) {
            query.push_back(ch);
        }
    }
    RawTerminal::write_all("\n");
    terminal.resume();
    const auto first = query.find_first_not_of(" \t");
    if (first == std::string::npos) {
        return {};
    }
    const auto last = query.find_last_not_of(" \t");
    return query.substr(first, last - first + 1);
}

std::string link_label(
    const std::string& url,
    const std::unordered_map<std::string, VideoCard>& video_cards
) {
    if (auto it = video_cards.find(url);
        it != video_cards.end() && !it->second.title.empty()) {
        return it->second.title;
    }
    if (is_video_page_url(url) || is_series_page_url(url)) {
        return fallback_title_from_url(url);
    }
    return url;
}

std::vector<std::string> wrap_text(std::string_view text, int width) {
    if (width <= 0) {
        return {};
    }

    std::string normalized;
    normalized.reserve(text.size());
    for (const unsigned char ch : text) {
        if (ch == '\n' || ch == '\r' || ch == '\t' || ch == ' ') {
            normalized.push_back(' ');
        } else if (ch >= 0x20 && ch != 0x7F) {
            normalized.push_back(static_cast<char>(ch));
        }
    }

    std::vector<std::string> lines;
    std::string current;
    std::size_t i = 0;
    while (i < normalized.size()) {
        while (i < normalized.size() && normalized[i] == ' ') {
            ++i;
        }
        if (i >= normalized.size()) {
            break;
        }
        std::size_t j = i;
        while (j < normalized.size() && normalized[j] != ' ') {
            ++j;
        }
        std::string word = normalized.substr(i, j - i);
        i = j;

        if (display_width(word) > width) {
            if (!current.empty()) {
                lines.push_back(current);
                current.clear();
            }
            while (display_width(word) > width) {
                std::string chunk = prefix_cols(word, width);
                if (chunk.empty()) {
                    break;
                }
                lines.push_back(chunk);
                word.erase(0, chunk.size());
            }
            current = std::move(word);
        } else if (current.empty()) {
            current = std::move(word);
        } else if (display_width(current) + 1 + display_width(word) <= width) {
            current.push_back(' ');
            current += word;
        } else {
            lines.push_back(current);
            current = std::move(word);
        }
    }
    if (!current.empty()) {
        lines.push_back(current);
    }
    return lines;
}

std::string episode_label(const SeriesEpisode& episode, std::size_t index) {
    std::string label;
    if (episode.number > 0) {
        label = "Episode " + std::to_string(episode.number);
        if (!episode.title.empty()) {
            label += ": " + episode.title;
        }
    } else if (!episode.title.empty()) {
        label = episode.title;
    } else {
        label = "Episode " + std::to_string(index + 1);
    }
    return label;
}

std::string quality_label(int height) {
    return height <= 0 ? "auto" : std::to_string(height) + "p";
}

int next_quality(int current) {
    static constexpr int kChoices[] = {0, 1080, 720, 480, 420};
    for (std::size_t i = 0; i < std::size(kChoices); ++i) {
        if (kChoices[i] == current) {
            return kChoices[(i + 1) % std::size(kChoices)];
        }
    }
    return 0;
}

void draw_series_detail(
    const Size& size,
    const SeriesInfo& info,
    const RenderedImage* poster,
    bool poster_failed,
    std::size_t selected_episode,
    std::size_t& episode_scroll,
    std::string_view quality
) {
    const int width = size.width;
    const int height = size.height;
    std::string frame = "\x1b[H\x1b[2J";

    auto put = [&](int y, int col, const std::string& text) {
        if (y < 0 || y >= height || col < 0 || col >= width || text.empty()) {
            return;
        }
        frame += "\x1b[" + std::to_string(y + 1) + ";" + std::to_string(col + 1) + "H";
        frame += text;
    };

    const std::string title = fit(sanitize(info.title), std::max(1, width - 2));
    put(0, std::max(0, (width - display_width(title)) / 2), title);

    int poster_top = 2;
    int poster_rows = 0;
    if (poster && poster->rows > 0) {
        poster_rows = poster->rows;
        const int region = std::max(2, std::min(height * 42 / 100, std::max(2, height - 8)));
        poster_top = 2 + std::max(0, (region - poster_rows) / 2);
        if (poster_top + poster_rows > height - 5) {
            poster_top = std::max(2, height - 5 - poster_rows);
        }
        const int left = std::max(0, (width - poster->cols) / 2);
        put(poster_top, left, poster->data);
    } else {
        poster_rows = std::max(2, height / 8);
        poster_top = 2 + poster_rows / 3;
        const std::string message = poster_failed ? "Poster unavailable" : "Loading poster...";
        const std::string fitted = fit(message, std::max(1, width - 2));
        put(
            poster_top + poster_rows / 2,
            std::max(0, (width - display_width(fitted)) / 2),
            fitted
        );
    }

    const int footer_y = std::max(0, height - 1);
    const int info_start = std::min(footer_y, poster_top + poster_rows + 1);
    const int available = std::max(0, footer_y - info_start);
    const int info_width = std::max(1, std::min(width - 2, 88));

    struct InfoLine {
        std::string text;
        bool selected{false};
    };
    std::vector<InfoLine> display;

    std::string meta_line;
    auto append_meta = [&](const std::string& part) {
        if (part.empty()) {
            return;
        }
        if (!meta_line.empty()) {
            meta_line += " | ";
        }
        meta_line += part;
    };
    append_meta(info.year);
    append_meta(info.status);
    append_meta(info.brand);
    if (!info.views.empty()) {
        append_meta(info.views + " views");
    }
    if (!info.episodes.empty()) {
        append_meta(std::to_string(info.episodes.size()) + " episodes");
    }

    std::vector<std::string> lead_lines;
    for (const auto& line : wrap_text(meta_line, info_width)) {
        lead_lines.push_back(line);
    }
    if (!info.tags.empty()) {
        std::string tags = "Tags: ";
        for (std::size_t i = 0; i < info.tags.size(); ++i) {
            if (i > 0) {
                tags += ", ";
            }
            tags += info.tags[i].name;
        }
        for (const auto& line : wrap_text(tags, info_width)) {
            lead_lines.push_back(line);
        }
    }

    const int max_lead = std::max(0, available - 2);
    for (const auto& line : lead_lines) {
        if (static_cast<int>(display.size()) >= max_lead) {
            break;
        }
        display.push_back(InfoLine{line, false});
    }

    const auto syn_lines = wrap_text(info.synopsis, info_width);
    const int room_for_syn =
        available - static_cast<int>(display.size()) - 3; // blank + header + episode
    if (!syn_lines.empty() && room_for_syn > 0) {
        const int take = std::min(static_cast<int>(syn_lines.size()), room_for_syn);
        for (int i = 0; i < take; ++i) {
            std::string line = syn_lines[static_cast<std::size_t>(i)];
            if (i + 1 == take && take < static_cast<int>(syn_lines.size())) {
                line = fit(line + "...", info_width);
            }
            display.push_back(InfoLine{line, false});
        }
        if (static_cast<int>(display.size()) + 2 <= available) {
            display.push_back(InfoLine{"", false});
        }
    }

    const int max_body = available >= 2 ? available - 2 : std::max(0, available - 1);
    if (static_cast<int>(display.size()) > max_body) {
        display.resize(static_cast<std::size_t>(max_body));
    }

    if (static_cast<int>(display.size()) < available) {
        display.push_back(InfoLine{
            "Episodes (" + std::to_string(info.episodes.size()) + ")",
            false,
        });
    }

    const int episode_capacity = std::max(0, available - static_cast<int>(display.size()));
    if (info.episodes.empty()) {
        if (episode_capacity > 0) {
            display.push_back(InfoLine{"No episodes available.", false});
        }
    } else if (episode_capacity > 0) {
        std::size_t selected = selected_episode;
        if (selected >= info.episodes.size()) {
            selected = info.episodes.size() - 1;
        }
        if (selected < episode_scroll) {
            episode_scroll = selected;
        }
        if (selected >= episode_scroll + static_cast<std::size_t>(episode_capacity)) {
            episode_scroll = selected - static_cast<std::size_t>(episode_capacity) + 1;
        }
        if (episode_scroll + static_cast<std::size_t>(episode_capacity) > info.episodes.size()) {
            const std::size_t max_scroll =
                info.episodes.size() - static_cast<std::size_t>(episode_capacity);
            episode_scroll = std::min(episode_scroll, max_scroll);
        }

        for (int row = 0; row < episode_capacity; ++row) {
            const std::size_t index = episode_scroll + static_cast<std::size_t>(row);
            if (index >= info.episodes.size()) {
                break;
            }
            const bool is_selected = index == selected;
            std::string label = (is_selected ? "> " : "  ") +
                                episode_label(info.episodes[index], index);
            display.push_back(InfoLine{fit(std::move(label), info_width), is_selected});
        }
    }

    const int line_count = std::min(available, static_cast<int>(display.size()));
    for (int i = 0; i < line_count; ++i) {
        const auto& item = display[static_cast<std::size_t>(i)];
        std::string text = fit(item.text, info_width);
        const int col = std::max(0, (width - display_width(text)) / 2);
        if (item.selected) {
            put(info_start + i, col, "\x1b[7m" + text + "\x1b[0m");
        } else {
            put(info_start + i, col, text);
        }
    }

    const std::string footer = info.episodes.empty()
        ? "r: quality " + std::string{quality} + " | /: search | h/back: return | q: quit"
        : "j/k: episode | Enter: play | r: quality " + std::string{quality} +
              " | /: search | h/back: return | q: quit";
    const std::string fitted_footer = fit(footer, std::max(1, width - 2));
    put(
        footer_y,
        std::max(0, (width - display_width(fitted_footer)) / 2),
        fitted_footer
    );

    RawTerminal::write_all(frame);
}

} // namespace

int run_tui(
    FeedPage initial_page,
    std::function<std::expected<FeedPage, ScrapeError>(std::string_view)> load_page,
    int initial_quality_height
) {
    std::vector<Category> categories = std::move(initial_page.categories);
    std::unordered_map<std::string, VideoCard> video_cards = std::move(initial_page.video_cards);
    std::string source_url = std::move(initial_page.source_url);
    if (categories.empty()) {
        std::fputs("No links to display.\n", stderr);
        return 0;
    }

    const GraphicsProtocol graphics = detect_graphics_protocol();
    RawTerminal terminal;

    enum class View {
        Categories,
        Links,
        Series,
    };

    View view = View::Categories;
    std::size_t selected_category = 0;
    std::size_t selected_link = 0;
    std::size_t selected_episode = 0;
    std::size_t episode_scroll = 0;
    std::size_t scroll = 0;
    int quality_height = initial_quality_height;
    std::string status;
    std::unordered_map<std::string, std::string> poster_url_cache;
    std::unordered_map<std::string, SeriesInfo> series_cache;
    std::unordered_map<std::string, std::string> image_bytes_cache;
    std::unordered_set<std::string> failed_posters;

    auto get_series_info = [&](const std::string& url)
        -> std::expected<const SeriesInfo*, ScrapeError> {
        if (auto it = series_cache.find(url); it != series_cache.end()) {
            return &it->second;
        }
        auto page_html = load_or_fetch_html(url, std::chrono::minutes(60));
        if (!page_html) {
            return std::unexpected(page_html.error());
        }
        auto info = extract_series_info(*page_html, url);
        if (!info) {
            return std::unexpected(info.error());
        }
        auto [it, inserted] = series_cache.emplace(url, std::move(*info));
        (void)inserted;
        return &it->second;
    };

    auto load_image_bytes = [&](const std::string& url)
        -> std::expected<std::string, ScrapeError> {
        if (auto it = image_bytes_cache.find(url); it != image_bytes_cache.end()) {
            return it->second;
        }
        if (failed_posters.contains(url)) {
            return std::unexpected(ScrapeError::ImageFailed);
        }
        auto bytes = load_or_fetch_image(url);
        if (!bytes) {
            failed_posters.insert(url);
            return std::unexpected(bytes.error());
        }
        image_bytes_cache.emplace(url, *bytes);
        return *bytes;
    };

    auto play_url = [&](const std::string& url) {
        terminal.suspend();
        std::printf("Resolving stream for %s...\n", url.c_str());
        std::fflush(stdout);

        auto resolved = resolve_video_stream(url);
        if (!resolved) {
            std::printf(
                "Failed to resolve stream: %s\n",
                scrape_error_name(resolved.error())
            );
            wait_for_enter();
            status = std::string{"Playback failed: "} + scrape_error_name(resolved.error());
            terminal.resume();
            return;
        }
        if (!resolved->poster_url.empty()) {
            poster_url_cache[url] = resolved->poster_url;
        }

        std::printf(
            "Playing (%s): %s\n",
            quality_label(quality_height).c_str(),
            resolved->stream_url.c_str()
        );
        if (!resolved->subtitles.empty()) {
            std::printf(
                "Subtitles: %zu track(s)\n",
                resolved->subtitles.size()
            );
        }
        if (!resolved->variants.empty()) {
            std::printf("Server resolutions:");
            for (const auto& variant : resolved->variants) {
                std::printf(" %s", variant.resolution.c_str());
            }
            std::printf("\n");
        }
        std::fflush(stdout);

        auto played = play_video(*resolved, quality_height);
        if (!played) {
            std::printf("mpv failed to play the stream.\n");
            wait_for_enter();
            status = "mpv playback failed";
        }
        terminal.resume();
    };

    while (true) {
        if (graphics == GraphicsProtocol::Kitty) {
            RawTerminal::write_all("\x1b_Ga=d,d=A,q=2\x1b\\");
        }
        const Size size = terminal_size();
        const View current_view = view;

        if (current_view == View::Categories) {
            const auto count = categories.size();
            if (selected_category >= count) {
                selected_category = count - 1;
            }

            PanelLayout layout = make_layout(
                size,
                static_cast<int>(categories.size()) + 6,
                false
            );
            const int list_height = layout.list_height;
            if (selected_category < scroll) {
                scroll = selected_category;
            }
            if (selected_category >= scroll + static_cast<std::size_t>(list_height)) {
                scroll = selected_category - static_cast<std::size_t>(list_height) + 1;
            }

            std::vector<std::string> lines;
            lines.push_back(horizontal_border(layout.panel_width));
            lines.push_back(panel_line(
                center_text(fit("hanimepp | " + sanitize(source_url), layout.inner_width), layout.inner_width),
                layout.inner_width
            ));
            std::string subtitle = "Categories (" + std::to_string(categories.size()) + ")";
            if (!status.empty()) {
                subtitle += " | " + status;
            }
            lines.push_back(panel_line(
                center_text(fit(subtitle, layout.inner_width), layout.inner_width),
                layout.inner_width
            ));
            lines.push_back(horizontal_border(layout.panel_width));

            for (int row = 0; row < list_height; ++row) {
                const auto index = scroll + static_cast<std::size_t>(row);
                std::string line;
                if (index < categories.size()) {
                    line = (index == selected_category ? "> " : "  ") +
                           sanitize(categories[index].name) + " (" +
                           std::to_string(categories[index].urls.size()) + ")";
                }
                lines.push_back(panel_line(std::move(line), layout.inner_width, index == selected_category));
            }

            lines.push_back(panel_line(
                center_text("j/k or arrows: move | Enter: open | /: search | q: quit", layout.inner_width),
                layout.inner_width
            ));
            lines.push_back(horizontal_border(layout.panel_width));
            draw_panel(layout, lines);
        } else if (current_view == View::Links) {
            const auto& category = categories[selected_category];
            const auto count = category.urls.size();
            if (selected_link >= count && count > 0) {
                selected_link = count - 1;
            }

            PanelLayout layout = make_layout(size, 0, true);
            const int list_height = layout.list_height;
            if (selected_link < scroll) {
                scroll = selected_link;
            }
            if (selected_link >= scroll + static_cast<std::size_t>(list_height)) {
                scroll = selected_link - static_cast<std::size_t>(list_height) + 1;
            }

            std::vector<std::string> lines;
            lines.push_back(horizontal_border(layout.panel_width));
            lines.push_back(panel_line(
                center_text(fit("hanimepp | " + sanitize(source_url), layout.inner_width), layout.inner_width),
                layout.inner_width
            ));
            std::string subtitle =
                "Category: " + sanitize(category.name) + " (" + std::to_string(count) + ")";
            if (!status.empty()) {
                subtitle += " | " + status;
            }
            lines.push_back(panel_line(
                center_text(fit(subtitle, layout.inner_width), layout.inner_width),
                layout.inner_width
            ));
            lines.push_back(horizontal_border(layout.panel_width));

            for (int row = 0; row < list_height; ++row) {
                const auto index = scroll + static_cast<std::size_t>(row);
                std::string line;
                if (index < count) {
                    const std::string& url = category.urls[index];
                    const std::string label = link_label(url, video_cards);
                    line = (index == selected_link ? "> " : "  ") + sanitize(label);
                }
                lines.push_back(panel_line(std::move(line), layout.inner_width, index == selected_link));
            }

            lines.push_back(panel_line(
                center_text(
                    "j/k move | Enter open | p poster | r quality: " +
                        quality_label(quality_height) + " | / search | h back | q quit",
                    layout.inner_width
                ),
                layout.inner_width
            ));
            lines.push_back(horizontal_border(layout.panel_width));
            draw_panel(layout, lines);
        } else {
            const auto& category = categories[selected_category];
            if (selected_link >= category.urls.size()) {
                view = View::Links;
                continue;
            }
            const std::string& series_url = category.urls[selected_link];
            auto info_it = series_cache.find(series_url);
            if (info_it == series_cache.end()) {
                view = View::Links;
                continue;
            }
            const SeriesInfo& info = info_it->second;
            if (selected_episode >= info.episodes.size() && !info.episodes.empty()) {
                selected_episode = info.episodes.size() - 1;
            }

            std::expected<RenderedImage, ScrapeError> rendered =
                std::unexpected(ScrapeError::ImageFailed);
            const RenderedImage* poster = nullptr;
            bool poster_failed = info.cover_url.empty();
            if (!info.cover_url.empty()) {
                auto bytes = load_image_bytes(info.cover_url);
                if (bytes) {
                    const int max_cols = std::max(
                        1,
                        std::min(std::max(1, size.width - 4), 60)
                    );
                    const int max_rows = std::max(
                        3,
                        std::min(24, size.height * 42 / 100)
                    );
                    rendered = render_image(*bytes, max_cols, max_rows);
                    if (rendered) {
                        poster = &*rendered;
                    } else {
                        poster_failed = true;
                        status = std::string{"Poster render failed: "} +
                                 scrape_error_name(rendered.error());
                    }
                } else {
                    poster_failed = true;
                    status = std::string{"Poster download failed: "} +
                             scrape_error_name(bytes.error());
                }
            }

            draw_series_detail(
                size,
                info,
                poster,
                poster_failed,
                selected_episode,
                episode_scroll,
                quality_label(quality_height)
            );
        }

        const Key key = read_key();
        if (key == Key::Quit) {
            break;
        }
        if (key != Key::None && !status.empty()) {
            status.clear();
        }
        if (key == Key::Quality) {
            quality_height = next_quality(quality_height);
            continue;
        }
        if (key == Key::Search) {
            const std::string query = prompt_search(terminal);
            if (query.empty()) {
                status = "Search cancelled";
                continue;
            }
            draw_centered_message(
                terminal_size(),
                "Searching for " + sanitize(query) + "...",
                ""
            );
            auto result = load_page(search_url(query));
            if (!result) {
                status = std::string{"Search failed: "} +
                         scrape_error_name(result.error());
                continue;
            }
            if (result->categories.empty()) {
                status = "No search results for " + query;
                continue;
            }
            categories = std::move(result->categories);
            video_cards = std::move(result->video_cards);
            source_url = std::move(result->source_url);
            selected_category = 0;
            selected_link = 0;
            selected_episode = 0;
            episode_scroll = 0;
            scroll = 0;
            series_cache.clear();
            poster_url_cache.clear();
            image_bytes_cache.clear();
            failed_posters.clear();
            status = "Search: " + query;
            view = View::Links;
            continue;
        }

        if (current_view == View::Categories) {
            if (key == Key::Up && selected_category > 0) {
                --selected_category;
            } else if (key == Key::Down && selected_category + 1 < categories.size()) {
                ++selected_category;
            } else if (key == Key::Enter || key == Key::Right) {
                view = View::Links;
                selected_link = 0;
                scroll = 0;
            }
        } else if (current_view == View::Links) {
            const auto& category = categories[selected_category];
            const auto count = category.urls.size();
            if (key == Key::Up && selected_link > 0) {
                --selected_link;
            } else if (key == Key::Down && selected_link + 1 < count) {
                ++selected_link;
            } else if (key == Key::Back || key == Key::Left) {
                view = View::Categories;
                scroll = selected_category;
            } else if (key == Key::Preview && count > 0) {
                const std::string& url = category.urls[selected_link];
                if (!is_video_page_url(url) && !is_series_page_url(url)) {
                    status = "Not a video or series page";
                    continue;
                }

                const Size screen = terminal_size();
                auto preview_message = [&](const std::string& message) {
                    draw_centered_message(screen, message, "Press any key to return...");
                    (void)read_key();
                    status = message;
                };

                draw_centered_message(screen, "Resolving poster for " + sanitize(url) + "...", "");

                std::string poster_url;
                if (auto it = poster_url_cache.find(url);
                    it != poster_url_cache.end()) {
                    poster_url = it->second;
                } else if (auto meta = video_cards.find(url);
                           meta != video_cards.end() && !meta->second.poster_url.empty()) {
                    poster_url = meta->second.poster_url;
                    poster_url_cache[url] = poster_url;
                } else if (is_series_page_url(url)) {
                    auto info = get_series_info(url);
                    if (!info) {
                        preview_message(
                            std::string{"Series fetch failed: "} +
                            scrape_error_name(info.error())
                        );
                        continue;
                    }
                    poster_url = (*info)->cover_url;
                    if (!poster_url.empty()) {
                        poster_url_cache[url] = poster_url;
                    }
                } else {
                    auto page_html = load_or_fetch_html(url, std::chrono::minutes(60));
                    if (!page_html) {
                        preview_message(
                            std::string{"Poster page fetch failed: "} +
                            scrape_error_name(page_html.error())
                        );
                        continue;
                    }
                    auto extracted = extract_poster_url(*page_html, url);
                    if (!extracted) {
                        preview_message(
                            std::string{"Poster link extraction failed: "} +
                            scrape_error_name(extracted.error())
                        );
                        continue;
                    }
                    poster_url = *extracted;
                    poster_url_cache[url] = poster_url;
                }

                if (poster_url.empty()) {
                    preview_message("No poster found for this item");
                    continue;
                }

                draw_centered_message(
                    screen,
                    "Downloading/caching poster " + sanitize(poster_url) + "...",
                    ""
                );
                auto image_bytes = load_image_bytes(poster_url);
                if (!image_bytes) {
                    preview_message(
                        std::string{"Poster download failed: "} +
                        scrape_error_name(image_bytes.error())
                    );
                    continue;
                }

                const Size preview_size = terminal_size();
                auto rendered = render_image(
                    *image_bytes,
                    std::max(1, preview_size.width - 2),
                    std::max(1, preview_size.height - 4)
                );
                if (!rendered) {
                    preview_message(
                        std::string{"Poster render failed: "} +
                        scrape_error_name(rendered.error())
                    );
                    continue;
                }

                const int block_height = rendered->rows + 2;
                const int block_top = std::max(
                    0,
                    (preview_size.height - block_height) / 2
                );
                const int title_row = block_top + 1;
                const int image_row = block_top + 2;
                const int footer_row = std::min(
                    preview_size.height,
                    image_row + rendered->rows
                );
                const int image_left = std::max(
                    0,
                    (preview_size.width - rendered->cols) / 2
                );

                const std::string title_text = fit(
                    "Poster: " + sanitize(poster_url),
                    std::max(1, preview_size.width - 2)
                );
                const int title_col = std::max(
                    0,
                    (preview_size.width - display_width(title_text)) / 2
                );
                const std::string footer_text = fit(
                    "Graphics: " + std::string{graphics_protocol_name(graphics)} +
                        " | Press any key to return",
                    std::max(1, preview_size.width - 2)
                );
                const int footer_col = std::max(
                    0,
                    (preview_size.width - display_width(footer_text)) / 2
                );

                std::string frame = "\x1b[H\x1b[2J";
                frame += "\x1b[" + std::to_string(title_row) + ";" +
                         std::to_string(title_col + 1) + "H" + title_text;
                frame += "\x1b[" + std::to_string(image_row) + ";" +
                         std::to_string(image_left + 1) + "H";
                frame += rendered->data;
                frame += "\x1b[" + std::to_string(footer_row) + ";" +
                         std::to_string(footer_col + 1) + "H" + footer_text;
                RawTerminal::write_all(frame);

                (void)read_key();
                if (graphics == GraphicsProtocol::Kitty) {
                    RawTerminal::write_all("\x1b_Ga=d,d=A,q=2\x1b\\");
                }
            } else if (key == Key::Enter && count > 0) {
                const std::string& url = category.urls[selected_link];
                if (is_series_page_url(url)) {
                    draw_centered_message(
                        size,
                        "Loading series " + sanitize(url) + "...",
                        "Please wait..."
                    );
                    auto info = get_series_info(url);
                    if (!info) {
                        status = std::string{"Series load failed: "} +
                                 scrape_error_name(info.error());
                        continue;
                    }
                    if (!(*info)->cover_url.empty()) {
                        poster_url_cache[url] = (*info)->cover_url;
                    }
                    view = View::Series;
                    selected_episode = 0;
                    episode_scroll = 0;
                } else if (is_video_page_url(url)) {
                    play_url(url);
                } else {
                    status = "Not a video or series page";
                }
            }
        } else {
            const auto& category = categories[selected_category];
            if (selected_link < category.urls.size()) {
                const std::string& series_url = category.urls[selected_link];
                auto info_it = series_cache.find(series_url);
                if (info_it != series_cache.end()) {
                    const SeriesInfo& info = info_it->second;
                    const auto episode_count = info.episodes.size();
                    if (key == Key::Up && selected_episode > 0) {
                        --selected_episode;
                    } else if (key == Key::Down &&
                               selected_episode + 1 < episode_count) {
                        ++selected_episode;
                    } else if (key == Key::Back || key == Key::Left) {
                        view = View::Links;
                    } else if (key == Key::Enter && episode_count > 0) {
                        play_url(info.episodes[selected_episode].url);
                    }
                } else {
                    view = View::Links;
                }
            } else {
                view = View::Links;
            }
        }
    }

    if (graphics == GraphicsProtocol::Kitty) {
        RawTerminal::write_all("\x1b_Ga=d,d=A,q=2\x1b\\");
    }
    return 0;
}

} // namespace hanimepp
