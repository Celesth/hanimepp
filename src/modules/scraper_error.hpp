#pragma once

// Error codes returned by hanimepp operations.
enum class ScrapeError {
  FetchFailed,
  HttpStatus,
  ParseFailed,
  XPathInitFailed,
  ResponseTooLarge,
};

inline const char* scrape_error_name(ScrapeError error) {
  switch (error) {
    case ScrapeError::FetchFailed: return "FetchFailed";
    case ScrapeError::HttpStatus: return "HttpStatus";
    case ScrapeError::ParseFailed: return "ParseFailed";
    case ScrapeError::XPathInitFailed: return "XPathInitFailed";
    case ScrapeError::ResponseTooLarge: return "ResponseTooLarge";
  }
  return "Unknown";
}
