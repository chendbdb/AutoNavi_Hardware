#pragma once

#include <Arduino.h>
#include <HWCDC.h>

#if ARDUINO_USB_MODE && ARDUINO_USB_CDC_ON_BOOT
HWCDC& diagnosticUsb = HWCDCSerial;
#else
HWCDC diagnosticUsb;
#endif

class DiagnosticConsole : public Print {
 public:
  using Print::write;

  void begin() {
    Serial0.begin(115200, SERIAL_8N1, 20, 21);
    diagnosticUsb.begin();
  }

  size_t write(uint8_t value) override { return write(&value, 1); }

  size_t write(const uint8_t* data, size_t size) override {
    Serial0.write(data, size);
    if (diagnosticUsb) diagnosticUsb.write(data, size);
    return size;
  }

  int available() { return diagnosticUsb.available() + Serial0.available(); }
  int read() { return diagnosticUsb.available() ? diagnosticUsb.read() : Serial0.read(); }
};
