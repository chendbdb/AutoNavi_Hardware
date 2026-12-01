#include <Arduino.h>
#include <BLEDevice.h>
#include <BLEServer.h>
#include <BLEUtils.h>
#include <esp_log.h>
#include <freertos/FreeRTOS.h>
#include <freertos/semphr.h>
#include "CruiseExpansion.h"

// ---------- ESP32-C3 引脚 ----------
constexpr uint8_t RED_PIN    = 0;
constexpr uint8_t YELLOW_PIN = 1;
constexpr uint8_t GREEN_PIN  = 2;
#define LED3 3       // 主绿灯时点亮的红灯（对向红灯）
#define LED4 4       // 主红灯时点亮的绿灯（对向绿灯）
#define BUTTON_PIN 21 // 按住时暂停 BLE 灯态并点亮 LED3、LED4
#ifndef AMAP_CRUISE_BUZZER
#define AMAP_CRUISE_BUZZER 0
#endif
#ifndef AMAP_CRUISE_BUZZER_PIN
#define AMAP_CRUISE_BUZZER_PIN 7
#endif
#ifndef AMAP_74HC595_DISPLAY
#define AMAP_74HC595_DISPLAY 1
#endif
constexpr bool ENABLE_CRUISE_BUZZER = AMAP_CRUISE_BUZZER != 0;
constexpr uint8_t BUZZER_PIN = AMAP_CRUISE_BUZZER_PIN;
#if AMAP_74HC595_DISPLAY
#include "ShiftRegisterDisplay.h"
ShiftRegisterDisplay shiftDisplay;
static_assert(!ENABLE_CRUISE_BUZZER ||
    (BUZZER_PIN != shiftDisplay.DATA_PIN && BUZZER_PIN != shiftDisplay.CLOCK_PIN &&
     BUZZER_PIN != shiftDisplay.LATCH_PIN), "Choose another GPIO for the buzzer");
#endif
constexpr bool ACTIVE_HIGH = true;       // 共阳极改为 false
constexpr uint32_t COMMAND_TIMEOUT_MS = 8000;

// 周期是一次完整的“亮 + 灭”，实际每半个周期切换一次输出。
constexpr uint32_t RED_BLINK_PERIOD_MS = 200;
constexpr uint32_t GREEN_BLINK_PERIOD_MS = 500;
constexpr uint32_t YELLOW_BLINK_PERIOD_MS = 1000;
constexpr uint32_t IDLE_CYCLE_STEP_MS = 500;
constexpr uint32_t BUTTON_DEBOUNCE_MS = 30;
constexpr uint32_t ADVERTISING_RESTART_DELAY_MS = 500;
constexpr int BLINK_COUNTDOWN_SECONDS = 3;
constexpr uint32_t BUZZER_PULSE_MS = 100;

constexpr char DEVICE_NAME[] = "AMAP-TRAFFIC-LIGHT";
constexpr char SERVICE_UUID[] = "7d9b0001-9f30-4b51-9d4f-7a1b3e1a0001";
constexpr char COMMAND_UUID[] = "7d9b0002-9f30-4b51-9d4f-7a1b3e1a0001";
constexpr char CRUISE_COMMAND_UUID[] = "7d9b0003-9f30-4b51-9d4f-7a1b3e1a0001";
constexpr size_t CRUISE_FRAME_SIZE = 16;

BLEServer* bleServer = nullptr;
// BLE 回调和 loop 使用同一把锁保护连接、序号、计时和灯态。
StaticSemaphore_t signalMutexStorage;
SemaphoreHandle_t signalMutex;
bool clientConnected = false;
bool advertisingRestartPending = false;
uint32_t disconnectedAt = 0;
bool buttonOverride = false;
uint32_t lastCommandAt = 0;
uint32_t lastSequence = 0;
bool hasSequence = false;
CruiseExpansion cruiseExpansion;
DirectionLight cruiseLights[3] = {};
bool cruiseActive = false;
uint32_t cruiseReceivedAt = 0;
char alertedColor[3] = {};
char currentColor = 'O';
int currentCountdown = 0;
bool blinkVisible = true;
uint32_t lastBlinkAt = 0;
uint8_t idleStep = 0;
bool idleCycleStarted = false;
uint32_t lastIdleStepAt = 0;
bool lastButtonReading = HIGH;
bool stableButtonState = HIGH;
uint32_t lastButtonChangeAt = 0;

void writeLed(uint8_t pin, bool on) {
  digitalWrite(pin, on == ACTIVE_HIGH ? HIGH : LOW);
}

void showLight(char color, bool visible) {
  writeLed(RED_PIN, false);
  writeLed(YELLOW_PIN, false);
  writeLed(GREEN_PIN, false);
  writeLed(LED3, false);
  writeLed(LED4, false);

  switch (color) {
    case 'R':
      // 主红灯闪烁时，对向绿灯仍保持常亮。
      writeLed(LED4, true);
      if (visible) writeLed(RED_PIN, true);
      break;
    case 'Y':
      if (visible) writeLed(YELLOW_PIN, true);
      break;
    case 'G':
      // 主绿灯闪烁时，对向红灯仍保持常亮。
      writeLed(LED3, true);
      if (visible) writeLed(GREEN_PIN, true);
      break;
    default: break;
  }
}

void showButtonOverride() {
  writeLed(RED_PIN, false);
  writeLed(YELLOW_PIN, false);
  writeLed(GREEN_PIN, false);
  writeLed(LED3, true);
  writeLed(LED4, true);
}

void setSignal(char color, int countdown) {
  if (color != 'R' && color != 'Y' && color != 'G') color = 'O';
  currentColor = color;
  currentCountdown = countdown < 0 ? 0 : countdown;
  blinkVisible = true;
  lastBlinkAt = millis();
  if (!buttonOverride) showLight(currentColor, true);
}

void updateButtonOverride() {
  const bool reading = digitalRead(BUTTON_PIN);
  const uint32_t now = millis();

  if (reading != lastButtonReading) {
    lastButtonReading = reading;
    lastButtonChangeAt = now;
  }

  if (reading == stableButtonState || now - lastButtonChangeAt < BUTTON_DEBOUNCE_MS) return;
  stableButtonState = reading;

  if (stableButtonState == LOW) {
    buttonOverride = true;
    showButtonOverride();
    return;
  }

  buttonOverride = false;
  blinkVisible = true;
  lastBlinkAt = now;
  lastCommandAt = now;
  showLight(currentColor, true);
}

uint32_t blinkPeriodForCurrentSignal() {
  if (currentColor == 'Y') return YELLOW_BLINK_PERIOD_MS;

  const bool isFinish = currentCountdown < BLINK_COUNTDOWN_SECONDS;
  if (currentColor == 'R' && isFinish) return RED_BLINK_PERIOD_MS;
  if (currentColor == 'G' && isFinish) return GREEN_BLINK_PERIOD_MS;
  return 0;
}

void updateBlink() {
  const uint32_t period = blinkPeriodForCurrentSignal();
  if (period == 0 || currentColor == 'O') {
    if (!blinkVisible) {
      blinkVisible = true;
      showLight(currentColor, true);
    }
    return;
  }

  const uint32_t now = millis();
  if (now - lastBlinkAt >= period / 2) {
    lastBlinkAt = now;
    blinkVisible = !blinkVisible;
    showLight(currentColor, blinkVisible);
  }
}

void updateDisconnectedCycle() {
  const uint32_t now = millis();
  if (idleCycleStarted && now - lastIdleStepAt < IDLE_CYCLE_STEP_MS) return;

  static constexpr char IDLE_COLORS[] = {'R', 'Y', 'G'};
  showLight(IDLE_COLORS[idleStep], true);
  idleStep = (idleStep + 1) % 3;
  idleCycleStarted = true;
  lastIdleStepAt = now;
}

bool validColor(char color) {
  return color == 'R' || color == 'Y' || color == 'G' || color == 'O';
}

bool acceptSequence(uint32_t sequence) {
  const uint32_t advance = sequence - lastSequence;
  if (hasSequence && (advance == 0 || advance >= 0x80000000UL)) return false;
  hasSequence = true;
  lastSequence = sequence;
  lastCommandAt = millis();
  return true;
}

bool parseAndApply(const char* command) {
  char prefix[4] = {};
  unsigned long sequence = 0;
  char color = '\0';
  int countdown = 0;
  int fields = sscanf(command, "%3[^,],%lu,%c,%d",
                      prefix, &sequence, &color, &countdown);

  if (fields != 4 || strcmp(prefix, "TL1") != 0) {
    Serial.printf("Invalid command: %s\n", command);
    return false;
  }
  if (!validColor(color)) {
    Serial.printf("Invalid color: %c\n", color);
    return false;
  }
  if (!acceptSequence(static_cast<uint32_t>(sequence))) {
    Serial.printf("Stale sequence: %lu <= %lu\n", sequence, lastSequence);
    return false;
  }

  cruiseActive = false;
  setSignal(color, countdown);
  return true;
}

void applyCruiseFrame(const uint8_t* frame, size_t size) {
  if (size != CRUISE_FRAME_SIZE) return;
  DirectionLight lights[4];
  for (size_t i = 0; i < 4; i++) {
    const uint8_t* item = frame + 4 + 3 * i;
    const char color = item[0];
    const uint16_t seconds = item[1] | (static_cast<uint16_t>(item[2]) << 8);
    if (!validColor(color) || seconds > 9999 || (color == 'O' && seconds != 0)) return;
    lights[i] = {color, seconds};
  }

  uint32_t sequence = 0;
  for (size_t i = 0; i < 4; i++) sequence |= static_cast<uint32_t>(frame[i]) << (8 * i);
  if (!acceptSequence(sequence)) return;

  memcpy(cruiseLights, lights + 1, sizeof(cruiseLights));
  cruiseActive = true;
  cruiseReceivedAt = lastCommandAt;
  // The original LEDs always use the same representative light as TL1.
  setSignal(lights[0].color, lights[0].seconds);
}

class ServerCallbacks final : public BLEServerCallbacks {
  void onConnect(BLEServer*) override {
    xSemaphoreTake(signalMutex, portMAX_DELAY);
    clientConnected = true;
    advertisingRestartPending = false;
    hasSequence = false;
    cruiseActive = false;
    lastCommandAt = millis();
    idleCycleStarted = false;
    setSignal('O', 0);
    xSemaphoreGive(signalMutex);
    Serial.println("BLE client connected");
  }

  void onDisconnect(BLEServer*) override {
    xSemaphoreTake(signalMutex, portMAX_DELAY);
    clientConnected = false;
    advertisingRestartPending = true;
    disconnectedAt = millis();
    idleStep = 0;
    idleCycleStarted = false;
    cruiseActive = false;
    setSignal('O', 0);
    xSemaphoreGive(signalMutex);
    Serial.println("BLE client disconnected");
  }
};

class CommandCallbacks final : public BLECharacteristicCallbacks {
  void onWrite(BLECharacteristic* characteristic) override {
    const auto value = characteristic->getValue();
    if (value.length() == 0) return;
    String command(value.c_str());
    command.trim();

    xSemaphoreTake(signalMutex, portMAX_DELAY);
    if (clientConnected && !buttonOverride) parseAndApply(command.c_str());
    xSemaphoreGive(signalMutex);
  }
};

class CruiseCommandCallbacks final : public BLECharacteristicCallbacks {
  void onWrite(BLECharacteristic* characteristic) override {
    const auto value = characteristic->getValue();
    xSemaphoreTake(signalMutex, portMAX_DELAY);
    if (clientConnected && !buttonOverride) {
      applyCruiseFrame(reinterpret_cast<const uint8_t*>(value.c_str()), value.length());
    }
    xSemaphoreGive(signalMutex);
  }
};

void setup() {
  Serial.begin(115200);
  esp_log_level_set("*", ESP_LOG_ERROR);
  signalMutex = xSemaphoreCreateMutexStatic(&signalMutexStorage);

  pinMode(RED_PIN, OUTPUT);
  pinMode(YELLOW_PIN, OUTPUT);
  pinMode(GREEN_PIN, OUTPUT);
  pinMode(LED3, OUTPUT);
  pinMode(LED4, OUTPUT);
  pinMode(BUTTON_PIN, INPUT_PULLUP); // 按下接 GND，松开由内部上拉恢复 HIGH
  setSignal('O', 0);
  cruiseExpansion.begin();
#if AMAP_74HC595_DISPLAY
  if (!shiftDisplay.begin()) Serial.println("74HC595 display task failed");
#endif
  if (ENABLE_CRUISE_BUZZER) pinMode(BUZZER_PIN, OUTPUT);

  BLEDevice::init(DEVICE_NAME);
  bleServer = BLEDevice::createServer();
  bleServer->setCallbacks(new ServerCallbacks());

  BLEService* service = bleServer->createService(SERVICE_UUID);
  BLECharacteristic* cmdChar = service->createCharacteristic(
      COMMAND_UUID,
      BLECharacteristic::PROPERTY_WRITE | BLECharacteristic::PROPERTY_WRITE_NR
  );
  cmdChar->setCallbacks(new CommandCallbacks());
  BLECharacteristic* cruiseChar = service->createCharacteristic(
      CRUISE_COMMAND_UUID, BLECharacteristic::PROPERTY_WRITE);
  cruiseChar->setCallbacks(new CruiseCommandCallbacks());
  service->start();

  BLEAdvertising* adv = BLEDevice::getAdvertising();
  adv->addServiceUUID(SERVICE_UUID);
  adv->setScanResponse(true);
  adv->setMinPreferred(0x06);
  adv->setMaxPreferred(0x12);
  adv->start();

  Serial.printf("BLE广播开启 设备名：%s\n", DEVICE_NAME);
  Serial.printf("引脚：主红=%d 主黄=%d 主绿=%d 对向红LED3=%d 对向绿LED4=%d 按钮=%d\n",
                RED_PIN, YELLOW_PIN, GREEN_PIN, LED3, LED4, BUTTON_PIN);
}

bool updateCruiseBuzzer(const DirectionLight (&lights)[3], bool active, uint32_t now) {
  static bool wasActive = false;
  static bool pulsing = false;
  static uint32_t pulseStartedAt = 0;
  if (!active) {
    if (wasActive) {
      memset(alertedColor, 0, sizeof(alertedColor));
      if (ENABLE_CRUISE_BUZZER) noTone(BUZZER_PIN);
    }
    wasActive = false;
    pulsing = false;
    return false;
  }
  wasActive = true;
  bool alert = false;
  for (size_t i = 0; i < 3; i++) {
    const DirectionLight& light = lights[i];
    if (light.color == 'O' || light.seconds == 0 || light.seconds > BLINK_COUNTDOWN_SECONDS) {
      alertedColor[i] = 0;
    } else if (alertedColor[i] != light.color) {
      alertedColor[i] = light.color;
      alert = true;
    }
  }
  if (alert) {
    pulsing = true;
    pulseStartedAt = now;
    if (ENABLE_CRUISE_BUZZER) tone(BUZZER_PIN, 2400, BUZZER_PULSE_MS);
  }
  if (pulsing && now - pulseStartedAt >= BUZZER_PULSE_MS) pulsing = false;
  return pulsing;
}

void loop() {
  DirectionLight displayedLights[3];
  xSemaphoreTake(signalMutex, portMAX_DELAY);
  updateButtonOverride();
  const uint32_t now = millis();
  const bool restartAdvertising = advertisingRestartPending &&
      now - disconnectedAt >= ADVERTISING_RESTART_DELAY_MS;
  if (restartAdvertising) advertisingRestartPending = false;
  const uint32_t cruiseAge = now - cruiseReceivedAt;
  if (cruiseActive && cruiseAge > COMMAND_TIMEOUT_MS) cruiseActive = false;
  const uint32_t commandAge = now - lastCommandAt;

  if (!buttonOverride) {
    if (clientConnected) {
      if (currentColor != 'O' && commandAge > COMMAND_TIMEOUT_MS) {
        Serial.println("指令超时，全部关灯");
        setSignal('O', 0);
      }
      updateBlink();
    } else {
      updateDisconnectedCycle();
    }
  }
  const bool showCruise = cruiseActive && !buttonOverride;
  for (size_t i = 0; i < 3; i++) displayedLights[i] = cruiseLights[i].after(cruiseAge / 1000);
#if AMAP_74HC595_DISPLAY
  const bool showLegacy = !cruiseActive && clientConnected && !buttonOverride &&
      currentColor != 'O' && commandAge <= COMMAND_TIMEOUT_MS;
  const DirectionLight legacy = DirectionLight{
      currentColor, static_cast<uint16_t>(currentCountdown <= 9999 ? currentCountdown : 0)
  }.after(commandAge / 1000);
#endif
  xSemaphoreGive(signalMutex);

  const bool buzzerOn = updateCruiseBuzzer(displayedLights, showCruise, now);
  cruiseExpansion.render(displayedLights, showCruise, buzzerOn, now);
#if AMAP_74HC595_DISPLAY
  int seconds = SEGMENT_BLANK;
  if (showCruise) {
    seconds = displayedLights[1].seconds ? displayedLights[1].seconds : SEGMENT_UNKNOWN;
  } else if (showLegacy) {
    seconds = legacy.seconds ? legacy.seconds : SEGMENT_UNKNOWN;
  }
  shiftDisplay.show(seconds);
#endif
  // 调用 BLE 栈时释放锁，避免和 BLE 回调互相等待。
  if (restartAdvertising) bleServer->startAdvertising();
  delay(10);
}
