#pragma once

#include <Arduino.h>
#include <Wire.h>

struct DirectionLight {
  char color = 'O';
  uint16_t seconds = 0;

  DirectionLight after(uint32_t elapsedSeconds) const {
    if (seconds == 0) return *this;
    if (seconds <= elapsedSeconds) return {};
    return {color, static_cast<uint16_t>(seconds - elapsedSeconds)};
  }
};

class CruiseExpansion {
 public:
  void begin() {
    if (!Wire.begin(5, 6, 100000)) return;
    Wire.setTimeOut(10);
    if (probe(LED_ADDRESS)) {
      // Clear the latch before enabling GPA0–GPA6 as outputs.
      hasSideLights = command(LED_ADDRESS, 0x14, 0) &&
                      command(LED_ADDRESS, 0x00, 0x80);
    }
    if (!hasSideLights) Wire.end();
  }

  void render(const DirectionLight (&directions)[3], bool showCruise,
              bool buzzerOn, uint32_t now) {
    if (!hasSideLights) return;
    const uint8_t output = showCruise
        ? lampMask(directions[0], now) | (lampMask(directions[2], now) << 3) |
          (buzzerOn ? 0x40 : 0) : 0;
    if (output != lastSideOutput && command(LED_ADDRESS, 0x14, output)) {
      lastSideOutput = output;
    }
  }

 private:
  static constexpr uint8_t LED_ADDRESS = 0x20;
  bool hasSideLights = false;
  uint8_t lastSideOutput = 0;

  static bool probe(uint8_t address) {
    Wire.beginTransmission(address);
    return Wire.endTransmission() == 0;
  }

  static bool command(uint8_t address, uint8_t commandByte, uint8_t value) {
    Wire.beginTransmission(address);
    Wire.write(commandByte);
    Wire.write(value);
    return Wire.endTransmission() == 0;
  }

  static uint8_t lampMask(DirectionLight light, uint32_t now) {
    switch (light.color) {
      case 'R': return light.seconds == 0 || light.seconds >= 3 || now % 200 < 100 ? 1 : 0;
      case 'Y': return now % 1000 < 500 ? 2 : 0;
      case 'G': return light.seconds == 0 || light.seconds >= 3 || now % 500 < 250 ? 4 : 0;
      default: return 0;
    }
  }

};
