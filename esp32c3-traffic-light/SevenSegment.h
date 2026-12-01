#pragma once

#include <stdint.h>

constexpr int SEGMENT_BLANK = -2;
constexpr int SEGMENT_UNKNOWN = -1;

// Each byte uses bits 0–6 for segments a–g and bit 7 for the decimal point.
inline void encodeSeconds(int seconds, uint8_t (&segments)[4]) {
  constexpr uint8_t digits[] = {0x3F, 0x06, 0x5B, 0x4F, 0x66,
                               0x6D, 0x7D, 0x07, 0x7F, 0x6F};
  for (uint8_t& digit : segments) digit = 0;
  if (seconds == SEGMENT_BLANK) return;
  if (seconds < 0 || seconds > 9999) {
    segments[3] = 0x40;
    return;
  }
  for (int i = 3; i >= 0; i--) {
    segments[i] = digits[seconds % 10];
    seconds /= 10;
    if (seconds == 0) break;
  }
}
