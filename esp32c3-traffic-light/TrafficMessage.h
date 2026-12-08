#pragma once

#include <stdint.h>
#include <stddef.h>
#include <stdlib.h>
#include <string.h>
#include <errno.h>
#include <ctype.h>

struct TrafficMessage {
  uint32_t sequence = 0;
  char color = 'O';
  uint16_t seconds = 0;
};

inline bool validLightColor(char color) {
  return color == 'R' || color == 'Y' || color == 'G' || color == 'O';
}

inline bool parseTrafficText(const char* text, TrafficMessage& result) {
  if (strncmp(text, "TL1,", 4) != 0) return false;
  const char* number = text + 4;
  if (!isdigit(static_cast<unsigned char>(*number))) return false;
  char* end;
  errno = 0;
  const unsigned long sequence = strtoul(number, &end, 10);
  if (errno == ERANGE || sequence > UINT32_MAX || *end != ',') return false;
  const char* color = end + 1;
  if (!validLightColor(*color) || color[1] != ',') return false;
  number = color + 2;
  if (!isdigit(static_cast<unsigned char>(*number)) && *number != '-') return false;
  errno = 0;
  const long seconds = strtol(number, &end, 10);
  if (end == number || errno == ERANGE) return false;
  while (isspace(static_cast<unsigned char>(*end))) end++;
  if (*end != '\0') return false;
  result = {static_cast<uint32_t>(sequence), *color,
            static_cast<uint16_t>(seconds > 0 && seconds < 10000 ? seconds : 0)};
  return true;
}

inline bool parseTrafficFrame(const uint8_t* data, size_t size, TrafficMessage& result) {
  if (size != 16) return false;
  for (size_t offset = 4; offset < size; offset += 3) {
    const uint16_t seconds = data[offset + 1] | (static_cast<uint16_t>(data[offset + 2]) << 8);
    if (!validLightColor(data[offset]) || seconds > 9999 ||
        (data[offset] == 'O' && seconds != 0)) return false;
  }
  uint32_t sequence = 0;
  for (size_t i = 0; i < 4; i++) sequence |= static_cast<uint32_t>(data[i]) << (8 * i);
  constexpr size_t representativeOffset = 4;
  constexpr size_t straightOffset = 10;
  const size_t mainOffset = data[straightOffset] == 'O' ? representativeOffset : straightOffset;
  result = {sequence, static_cast<char>(data[mainOffset]),
            static_cast<uint16_t>(data[mainOffset + 1] |
                                  (static_cast<uint16_t>(data[mainOffset + 2]) << 8))};
  return true;
}

struct MessageSequence {
  bool initialized = false;
  uint32_t last = 0;

  bool accept(uint32_t value) {
    const uint32_t advance = value - last;
    if (initialized && (advance == 0 || advance >= 0x80000000UL)) return false;
    last = value;
    initialized = true;
    return true;
  }
};
