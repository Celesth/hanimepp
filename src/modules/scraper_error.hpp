#pragma once

// Error codes returned by hanimepp operations.
enum class ScrapeError {
  FetchFailed,
  HttpStatus,
  ParseFailed,
  XPathInitFailed,
  ResponseTooLarge,
  PlaybackFailed,
  ImageFailed,
};

inline const char* scrape_error_name(ScrapeError error) {
  switch (error) {
    case ScrapeError::FetchFailed: return "FetchFailed";
    case ScrapeError::HttpStatus: return "HttpStatus";
    case ScrapeError::ParseFailed: return "ParseFailed";
    case ScrapeError::XPathInitFailed: return "XPathInitFailed";
    case ScrapeError::ResponseTooLarge: return "ResponseTooLarge";
    case ScrapeError::PlaybackFailed: return "PlaybackFailed";
    case ScrapeError::ImageFailed: return "ImageFailed";
  }
  return "Unknown";
}
