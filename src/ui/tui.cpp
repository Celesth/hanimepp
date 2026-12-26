#include "tui.hpp"

#include <algorithm>
#include <cctype>
#include <cstdio>
#include <poll.h>
#include <string>
#include <sys/ioctl.h>
#include <termios.h>
#include <unistd.h>

namespace hanimepp {
namespace {

class RawTerminal {
  public:
    RawTerminal() {
        if (tcgetattr(STDIN_FILENO, &original_) != 0) {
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

    ~RawTerminal() {
        if (active_) {
            write_all("\x1b[?25h\x1b[?1049l");
            tcsetattr(STDIN_FILENO, TCSAFLUSH, &original_);
        }
    }

    RawTerminal(const RawTerminal&) = delete;
    RawTerminal& operator=(const RawTerminal&) = delete;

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
        if (std::isprint(ch) && ch != '\t') {
            out.push_back(static_cast<char>(ch));
        } else if (ch == '\t') {
            out.push_back(' ');
        }
    }
    return out;
}

std::string fit(std::string text, int width) {
    if (width <= 0) {
        return {};
    }
    if (static_cast<int>(text.size()) > width) {
        if (width <= 3) {
            text.resize(static_cast<std::size_t>(width));
            return text;
        }
        text.resize(static_cast<std::size_t>(width - 3));
        text += "...";
    }
    return text;
}

} // namespace

int run_tui(const std::vector<Category>& categories, std::string_view source_url) {
    if (categories.empty()) {
        std::fputs("No links to display.\n", stderr);
        return 0;
    }

    RawTerminal terminal;

    bool in_category = false;
    std::size_t selected_category = 0;
    std::size_t selected_link = 0;
    std::size_t scroll = 0;

    while (true) {
        const Size size = terminal_size();
        const int list_height = std::max(1, size.height - 3);

        if (!in_category) {
            const auto count = categories.size();
            if (selected_category >= count) {
                selected_category = count - 1;
            }
            if (selected_category < scroll) {
                scroll = selected_category;
            }
            if (selected_category >= scroll + static_cast<std::size_t>(list_height)) {
                scroll = selected_category - static_cast<std::size_t>(list_height) + 1;
            }

            std::string frame = "\x1b[H\x1b[2J";
            frame += fit("hanimepp | " + sanitize(source_url), size.width) + "\r\n";
            frame += fit("Categories (" + std::to_string(categories.size()) + ")", size.width) + "\r\n";

            for (int row = 0; row < list_height; ++row) {
                const auto index = scroll + static_cast<std::size_t>(row);
                std::string line;
                if (index < categories.size()) {
                    line = (index == selected_category ? "> " : "  ") +
                           sanitize(categories[index].name) + " (" +
                           std::to_string(categories[index].urls.size()) + ")";
                }
                line = fit(std::move(line), size.width);
                if (index == selected_category) {
                    frame += "\x1b[7m" + line + "\x1b[0m";
                } else {
                    frame += line;
                }
                frame += "\r\n";
            }
            frame += fit("j/k or arrows: move | Enter: open | q: quit", size.width);
            RawTerminal::write_all(frame);
        } else {
            const auto& category = categories[selected_category];
            const auto count = category.urls.size();
            if (selected_link >= count) {
                selected_link = count - 1;
            }
            if (selected_link < scroll) {
                scroll = selected_link;
            }
            if (selected_link >= scroll + static_cast<std::size_t>(list_height)) {
                scroll = selected_link - static_cast<std::size_t>(list_height) + 1;
            }

            std::string frame = "\x1b[H\x1b[2J";
            frame += fit("hanimepp | " + sanitize(source_url), size.width) + "\r\n";
            frame += fit(
                "Category: " + sanitize(category.name) + " (" + std::to_string(count) + ")",
                size.width
            ) + "\r\n";

            for (int row = 0; row < list_height; ++row) {
                const auto index = scroll + static_cast<std::size_t>(row);
                std::string line;
                if (index < count) {
                    line = (index == selected_link ? "> " : "  ") + sanitize(category.urls[index]);
                }
                line = fit(std::move(line), size.width);
                if (index == selected_link) {
                    frame += "\x1b[7m" + line + "\x1b[0m";
                } else {
                    frame += line;
                }
                frame += "\r\n";
            }
            frame += fit("j/k or arrows: move | h/Backspace: back | q: quit", size.width);
            RawTerminal::write_all(frame);
        }

        const Key key = read_key();
        if (key == Key::Quit) {
            break;
        }

        if (!in_category) {
            if (key == Key::Up && selected_category > 0) {
                --selected_category;
            } else if (key == Key::Down && selected_category + 1 < categories.size()) {
                ++selected_category;
            } else if (key == Key::Enter || key == Key::Right) {
                in_category = true;
                selected_link = 0;
                scroll = 0;
            }
        } else {
            const auto count = categories[selected_category].urls.size();
            if (key == Key::Up && selected_link > 0) {
                --selected_link;
            } else if (key == Key::Down && selected_link + 1 < count) {
                ++selected_link;
            } else if (key == Key::Back || key == Key::Left) {
                in_category = false;
                scroll = selected_category;
            }
        }
    }

    return 0;
}

} // namespace hanimepp
