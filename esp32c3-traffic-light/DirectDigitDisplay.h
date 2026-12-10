#pragma once

#include <Arduino.h>
#include <driver/gpio.h>

// The module lights one segment at a time with two driven pins.
class DirectDigitDisplay {
 public:
  void releasePins() {
    for (uint8_t pin : pins) pinMode(pin, INPUT);
  }

  // One refresh pass. -2 blanks the display; -1 and values above 199 show "--".
  void scan(int seconds, uint8_t brightness) {
    if (seconds == -2 || brightness == 0) return;
    const uint16_t onUs = segmentPeriodUs * brightness / 100;
    if (seconds < 0 || seconds > 199) {
      pulse(tens[6], onUs);
      pulse(units[6], onUs);
      return;
    }
    if (seconds >= 100) {
      pulse(hundreds[0], onUs);
      pulse(hundreds[1], onUs);
    }
    scanDigit(tens, (seconds / 10) % 10, onUs);
    scanDigit(units, seconds % 10, onUs);
  }

 private:
  struct Segment {
    uint8_t high;
    uint8_t low;
  };

  static constexpr uint16_t segmentPeriodUs = 900;
  static constexpr uint8_t pins[] = {5, 6, 7, 8, 9};
  static constexpr Segment hundreds[] = {{7, 8}, {6, 8}};
  static constexpr Segment tens[] = {{6, 7}, {7, 6}, {8, 7}, {8, 6}, {9, 6}, {9, 7}, {9, 8}};
  static constexpr Segment units[] = {{5, 6}, {6, 5}, {5, 7}, {7, 5}, {5, 8}, {8, 5}, {9, 5}};
  // Bits 6 through 0 correspond to the segments listed above, from a to g.
  static constexpr uint8_t glyphs[] = {
      0b1111110, 0b0110000, 0b1101101, 0b1111001, 0b0110011,
      0b1011011, 0b1011111, 0b1110000, 0b1111111, 0b1111011};

  static void pulse(Segment segment, uint16_t onUs) {
    // Set the output latches while both pins are still high impedance.
    gpio_set_level(static_cast<gpio_num_t>(segment.high), 1);
    gpio_set_level(static_cast<gpio_num_t>(segment.low), 0);
    pinMode(segment.low, OUTPUT);
    pinMode(segment.high, OUTPUT);
    delayMicroseconds(onUs);
    pinMode(segment.high, INPUT);
    pinMode(segment.low, INPUT);
    if (onUs < segmentPeriodUs) delayMicroseconds(segmentPeriodUs - onUs);
  }

  static void scanDigit(const Segment (&segments)[7], uint8_t digit, uint16_t onUs) {
    const uint8_t lit = glyphs[digit];
    for (uint8_t i = 0; i < 7; i++) {
      if (lit & (1 << (6 - i))) pulse(segments[i], onUs);
    }
  }
};
