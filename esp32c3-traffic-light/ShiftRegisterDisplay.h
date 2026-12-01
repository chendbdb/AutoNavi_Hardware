#pragma once

#include <Arduino.h>
#include <atomic>
#include <freertos/task.h>
#include "SevenSegment.h"

class ShiftRegisterDisplay {
 public:
  static constexpr uint8_t DATA_PIN = 10;
  static constexpr uint8_t CLOCK_PIN = 8;
  static constexpr uint8_t LATCH_PIN = 7;

  bool begin() {
    pinMode(DATA_PIN, OUTPUT);
    pinMode(CLOCK_PIN, OUTPUT);
    pinMode(LATCH_PIN, OUTPUT);
    digitalWrite(CLOCK_PIN, LOW);
    digitalWrite(LATCH_PIN, LOW);
    writeDigit(0, 0);
    return xTaskCreate(refresh, "7segment", 2048, this, 2, nullptr) == pdPASS;
  }

  void show(int seconds) {
    countdown.store(seconds, std::memory_order_relaxed);
  }

 private:
  std::atomic<int> countdown{SEGMENT_BLANK};

  static void writeDigit(uint8_t pattern, uint8_t digit) {
    digitalWrite(LATCH_PIN, LOW);
    // The digit register is farther from the C3 than the segment register.
    shiftOut(DATA_PIN, CLOCK_PIN, MSBFIRST, pattern ? 1 << digit : 0);
    shiftOut(DATA_PIN, CLOCK_PIN, MSBFIRST, pattern);
    digitalWrite(LATCH_PIN, HIGH);
  }

  static void refresh(void* argument) {
    auto& display = *static_cast<ShiftRegisterDisplay*>(argument);
    uint8_t digits[4] = {};
    uint8_t index = 0;
    const TickType_t delayTicks = pdMS_TO_TICKS(2);
    for (;;) {
      if (index == 0) {
        encodeSeconds(display.countdown.load(std::memory_order_relaxed), digits);
      }
      writeDigit(digits[index], index);
      index = (index + 1) % 4;
      vTaskDelay(delayTicks ? delayTicks : 1);
    }
  }
};
