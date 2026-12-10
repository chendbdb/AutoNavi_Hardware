#pragma once

#include <Arduino.h>

// Verified on the user's finished module: active-low segments, reversed digits.
class DualDigitDisplay {
 public:
  static constexpr uint8_t SDI = 7;
  static constexpr uint8_t SCLK = 8;
  static constexpr uint8_t LOAD = 9;

  void begin() {
    digitalWrite(LOAD, HIGH);
    digitalWrite(SCLK, LOW);
    digitalWrite(SDI, LOW);
    pinMode(SDI, OUTPUT);
    pinMode(SCLK, OUTPUT);
    pinMode(LOAD, OUTPUT);
    lastValue = -3;
    show(-2);
  }

  // The module exposes no OE pin. Latch an all-off frame for the off interval.
  void refresh(int seconds, bool mirrored, uint8_t brightness) {
    if (brightness == 0 || seconds == -2) {
      show(-2);
    } else if (brightness >= 100) {
      show(seconds, mirrored);
    } else {
      constexpr uint16_t periodUs = 6000;
      const uint16_t onUs = periodUs * brightness / 100;
      show(seconds, mirrored);
      delayMicroseconds(onUs);
      show(-2);
      delayMicroseconds(periodUs - onUs);
    }
  }

 private:
  // -2 blanks both digits; -1 and values over 99 show two dashes.
  void show(int seconds, bool mirrored = false) {
    if (seconds == lastValue && mirrored == lastMirrored) return;
    lastValue = seconds;
    lastMirrored = mirrored;
    uint8_t left = 0;
    uint8_t right = 0;
    if (seconds >= 0 && seconds <= 99) {
      constexpr uint8_t digits[] = {
          0x3F, 0x06, 0x5B, 0x4F, 0x66, 0x6D, 0x7D, 0x07, 0x7F, 0x6F};
      left = digits[seconds / 10];
      right = digits[seconds % 10];
    } else if (seconds != -2) {
      left = right = 0x40;
    }
    if (mirrored) {
      const uint8_t originalLeft = left;
      left = mirrorSegments(right);
      right = mirrorSegments(originalLeft);
    }
    digitalWrite(LOAD, LOW);
    delayMicroseconds(5);
    sendByte(static_cast<uint8_t>(~right));
    sendByte(static_cast<uint8_t>(~left));
    delayMicroseconds(5);
    digitalWrite(LOAD, HIGH);
    delayMicroseconds(5);
  }

  int lastValue = -3;
  bool lastMirrored = false;

  static uint8_t mirrorSegments(uint8_t segments) {
    // Keep a, d and g; swap b with f and c with e.
    return (segments & 0x49) | ((segments & 0x02) << 4) |
        ((segments & 0x20) >> 4) | ((segments & 0x04) << 2) | ((segments & 0x10) >> 2);
  }

  static void sendByte(uint8_t value) {
    for (int bit = 7; bit >= 0; bit--) {
      digitalWrite(SCLK, LOW);
      digitalWrite(SDI, (value >> bit) & 1);
      delayMicroseconds(5);
      digitalWrite(SCLK, HIGH);
      delayMicroseconds(5);
      digitalWrite(SCLK, LOW);
    }
  }
};
