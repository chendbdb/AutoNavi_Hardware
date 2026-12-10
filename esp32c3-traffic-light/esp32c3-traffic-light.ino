#include <Arduino.h>
#include <BLEDevice.h>
#include <BLEServer.h>
#include <BLEUtils.h>
#include <Preferences.h>
#include <limits.h>
#include <driver/gpio.h>
#include <freertos/FreeRTOS.h>
#include <freertos/semphr.h>
#include "DiagnosticConsole.h"
#include "DirectDigitDisplay.h"
#include "DualDigitDisplay.h"
#include "TrafficMessage.h"

constexpr uint8_t RED_PIN = 0;
constexpr uint8_t YELLOW_PIN = 1;
constexpr uint8_t GREEN_PIN = 2;
constexpr uint8_t BUZZER_PIN = 3;
constexpr int BUZZER_COUNTDOWN_SECONDS = 5;
constexpr uint8_t BUZZER_RESOLUTION = 8;
constexpr uint8_t MAX_LEVEL = 100;
constexpr uint16_t DEFAULT_LEVELS = (MAX_LEVEL << 8) | MAX_LEVEL;
constexpr uint8_t MAX_BUZZER_DUTY = 52;
constexpr uint8_t BUZZER_ENABLED = 1 << 0;
constexpr uint8_t TEN_SECOND_BEEP = 1 << 1;
constexpr uint8_t MIRROR_DISPLAY = 1 << 2;
constexpr uint8_t COMMON_ANODE = 1 << 3;
constexpr uint8_t DIRECT_DISPLAY = 1 << 4;
constexpr uint8_t LEGACY_OPTIONS = BUZZER_ENABLED | TEN_SECOND_BEEP | MIRROR_DISPLAY | COMMON_ANODE;
constexpr uint8_t VALID_OPTIONS = LEGACY_OPTIONS | DIRECT_DISPLAY;
constexpr uint32_t TIMEOUT_MS = 8000;
constexpr char DEVICE_NAME[] = "AMAP-TRAFFIC-LIGHT";
constexpr char SERVICE_UUID[] = "7d9b0001-9f30-4b51-9d4f-7a1b3e1a0001";
constexpr char COMMAND_UUID[] = "7d9b0002-9f30-4b51-9d4f-7a1b3e1a0001";
constexpr char CRUISE_UUID[] = "7d9b0003-9f30-4b51-9d4f-7a1b3e1a0001";
constexpr char BUZZER_UUID[] = "7d9b0004-9f30-4b51-9d4f-7a1b3e1a0001";
constexpr char OPTIONS_UUID[] = "7d9b0005-9f30-4b51-9d4f-7a1b3e1a0001";
constexpr char DISPLAY_OPTIONS_UUID[] = "7d9b0006-9f30-4b51-9d4f-7a1b3e1a0001";
constexpr char LEVEL_OPTIONS_UUID[] = "7d9b0007-9f30-4b51-9d4f-7a1b3e1a0001";

struct BuzzerNote {
  uint16_t frequencyHz;
  uint16_t durationMs;
};

constexpr BuzzerNote CONNECT_CHIME[] = {{1319, 60}, {0, 30}, {1760, 95}, {0, 0}};
constexpr BuzzerNote DISCONNECT_CHIME[] = {{1568, 70}, {0, 30}, {1047, 100}, {0, 0}};
constexpr uint16_t COUNTDOWN_PITCHES[] = {1175, 1319, 1480, 1661, 1865};
constexpr uint16_t COUNTDOWN_INTERVALS[] = {720, 600, 480, 360, 240};
bool buzzerReady = false;
const BuzzerNote* nextBuzzerNote = nullptr;
uint32_t buzzerStepEndsAt = 0;
Preferences preferences;
bool preferencesReady = false;
uint8_t savedOptions = BUZZER_ENABLED;
uint16_t savedLevels = DEFAULT_LEVELS;
bool buzzerToneActive = false;
uint8_t buzzerVolume = MAX_LEVEL;

DiagnosticConsole console;
DualDigitDisplay shiftDisplay;
DirectDigitDisplay directDisplay;
bool useDirectDisplay = false;
BLEServer* server = nullptr;
StaticSemaphore_t mutexStorage;
SemaphoreHandle_t signalMutex;

struct SignalState {
  bool connected = false;
  bool active = false;
  bool restartAdvertising = false;
  uint8_t options = BUZZER_ENABLED;
  uint8_t volume = MAX_LEVEL;
  uint8_t brightness = MAX_LEVEL;
  uint32_t linkRevision = 0;
  uint32_t connectedAt = 0;
  uint32_t disconnectedAt = 0;
  uint32_t receivedAt = 0;
  uint32_t revision = 0;
  TrafficMessage message;
} state;

MessageSequence bleSequence;
MessageSequence serialSequence;

void applyMessage(const TrafficMessage& message) {
  state.message = message;
  state.receivedAt = millis();
  state.active = true;
  state.revision++;
}

class ServerCallbacks final : public BLEServerCallbacks {
  void onConnect(BLEServer*) override {
    xSemaphoreTake(signalMutex, portMAX_DELAY);
    state.connected = true;
    state.connectedAt = millis();
    state.linkRevision++;
    state.active = false;
    state.restartAdvertising = false;
    bleSequence = {};
    state.revision++;
    xSemaphoreGive(signalMutex);
  }

  void onDisconnect(BLEServer*) override {
    xSemaphoreTake(signalMutex, portMAX_DELAY);
    state.connected = false;
    state.linkRevision++;
    state.active = false;
    state.restartAdvertising = true;
    state.disconnectedAt = millis();
    state.revision++;
    xSemaphoreGive(signalMutex);
  }
};

class BuzzerCallbacks final : public BLECharacteristicCallbacks {
  void onWrite(BLECharacteristic* characteristic) override {
    const auto value = characteristic->getValue();
    if (value.length() != 1 || (value[0] != 0 && value[0] != 1)) return;
    xSemaphoreTake(signalMutex, portMAX_DELAY);
    if (state.connected) state.options = (state.options & ~BUZZER_ENABLED) | value[0];
    xSemaphoreGive(signalMutex);
  }
};

class OptionsCallbacks final : public BLECharacteristicCallbacks {
 public:
  explicit OptionsCallbacks(uint8_t writableOptions, bool includesLevels = false)
      : writableOptions(writableOptions), includesLevels(includesLevels) {}

  void onWrite(BLECharacteristic* characteristic) override {
    const auto value = characteristic->getValue();
    if (value.length() != (includesLevels ? 3 : 1)) return;
    const uint8_t options = static_cast<uint8_t>(value[0]);
    if (options & ~writableOptions) return;
    const uint8_t volume = includesLevels ? static_cast<uint8_t>(value[1]) : MAX_LEVEL;
    const uint8_t brightness = includesLevels ? static_cast<uint8_t>(value[2]) : MAX_LEVEL;
    if (volume > MAX_LEVEL || brightness > MAX_LEVEL) return;
    xSemaphoreTake(signalMutex, portMAX_DELAY);
    if (state.connected) {
      state.options = (state.options & ~writableOptions) | options;
      if (includesLevels) {
        state.volume = volume;
        state.brightness = brightness;
      }
    }
    xSemaphoreGive(signalMutex);
  }

 private:
  const uint8_t writableOptions;
  const bool includesLevels;
};

class CommandCallbacks final : public BLECharacteristicCallbacks {
 public:
  explicit CommandCallbacks(bool binary) : binary(binary) {}

  void onWrite(BLECharacteristic* characteristic) override {
    const auto value = characteristic->getValue();
    TrafficMessage message;
    if (binary) {
      if (!parseTrafficFrame(reinterpret_cast<const uint8_t*>(value.c_str()),
                             value.length(), message)) return;
    } else {
      if (value.length() == 0 || value.length() > 63 ||
          memchr(value.c_str(), 0, value.length()) != nullptr ||
          !parseTrafficText(value.c_str(), message)) return;
    }
    xSemaphoreTake(signalMutex, portMAX_DELAY);
    if (state.connected && bleSequence.accept(message.sequence)) applyMessage(message);
    xSemaphoreGive(signalMutex);
  }

 private:
  bool binary;
};

void writeLights(char color, bool visible, bool activeHigh) {
  digitalWrite(RED_PIN, (color == 'R' && visible) == activeHigh ? HIGH : LOW);
  digitalWrite(YELLOW_PIN, (color == 'Y' && visible) == activeHigh ? HIGH : LOW);
  digitalWrite(GREEN_PIN, (color == 'G' && visible) == activeHigh ? HIGH : LOW);
}

void readSerialMessages() {
  static char line[64];
  static size_t length = 0;
  static bool overflow = false;
  while (console.available()) {
    const int value = console.read();
    if (value < 0) break;
    if (value == '\r') continue;
    if (value == '\n') {
      line[length] = 0;
      TrafficMessage message;
      if (!overflow && length && parseTrafficText(line, message) &&
          serialSequence.accept(message.sequence)) {
        xSemaphoreTake(signalMutex, portMAX_DELAY);
        applyMessage(message);
        xSemaphoreGive(signalMutex);
        console.println("Serial message accepted");
      } else if (length || overflow) {
        console.println("Invalid message or stale sequence. Use TL1,1,R,18 and newline.");
      }
      length = 0;
      overflow = false;
    } else if (length < sizeof(line) - 1 && !overflow) {
      line[length++] = static_cast<char>(value);
    } else {
      overflow = true;
    }
  }
}

uint8_t buzzerDuty() {
  return (MAX_BUZZER_DUTY * buzzerVolume + 50) / MAX_LEVEL;
}

void setBuzzerPitch(uint16_t frequencyHz) {
  ledcWrite(BUZZER_PIN, 0);
  buzzerToneActive = frequencyHz && ledcChangeFrequency(BUZZER_PIN, frequencyHz, BUZZER_RESOLUTION);
  if (buzzerToneActive) ledcWrite(BUZZER_PIN, buzzerDuty());
}

void updateBuzzer(const SignalState& snapshot, char color, int seconds, uint32_t now) {
  static uint32_t playedLinkRevision = 0;
  static bool countdownPlaying = false;
  static bool wasCountingDown = false;
  static uint32_t nextPulseAt = 0;
  static char previousColor = 'O';
  static int previousSeconds = -1;
  static int lastReminderSeconds = INT_MAX;

  if (color != previousColor || seconds <= 0 || seconds > previousSeconds + 2)
    lastReminderSeconds = INT_MAX;
  previousColor = color;
  previousSeconds = seconds;
  if (!buzzerReady) return;
  if (!(snapshot.options & BUZZER_ENABLED)) {
    if (buzzerToneActive) setBuzzerPitch(0);
    nextBuzzerNote = nullptr;
    if (!snapshot.connected || now - snapshot.connectedAt >= 400) {
      playedLinkRevision = snapshot.linkRevision;
    }
    countdownPlaying = wasCountingDown = false;
    return;
  }

  if (buzzerVolume != snapshot.volume) {
    buzzerVolume = snapshot.volume;
    if (buzzerToneActive) ledcWrite(BUZZER_PIN, buzzerDuty());
  }

  // Let the app synchronize its saved mute setting before the connection sound.
  if (playedLinkRevision != snapshot.linkRevision &&
      (!snapshot.connected || now - snapshot.connectedAt >= 400)) {
    playedLinkRevision = snapshot.linkRevision;
    nextBuzzerNote = snapshot.connected ? CONNECT_CHIME : DISCONNECT_CHIME;
    buzzerStepEndsAt = now;
    countdownPlaying = wasCountingDown = false;
  }
  if (nextBuzzerNote) {
    if (static_cast<int32_t>(now - buzzerStepEndsAt) >= 0) {
      const BuzzerNote note = *nextBuzzerNote++;
      setBuzzerPitch(note.frequencyHz);
      buzzerStepEndsAt = now + note.durationMs;
      if (!note.durationMs) nextBuzzerNote = nullptr;
    }
    return;
  }

  const bool countingDown = (color == 'R' || color == 'G') &&
      seconds > 0 && seconds <= BUZZER_COUNTDOWN_SECONDS;
  const bool hasReminder = (snapshot.options & TEN_SECOND_BEEP) && seconds >= 10 && color != 'O';
  if (countdownPlaying && ((countingDown != wasCountingDown) ||
      (!countingDown && !hasReminder) || static_cast<int32_t>(now - buzzerStepEndsAt) >= 0)) {
    setBuzzerPitch(0);
    countdownPlaying = false;
  }
  if (countingDown && (!wasCountingDown || static_cast<int32_t>(now - nextPulseAt) >= 0)) {
    const int step = BUZZER_COUNTDOWN_SECONDS - seconds;
    setBuzzerPitch(COUNTDOWN_PITCHES[step]);
    buzzerStepEndsAt = now + 45;
    nextPulseAt = now + COUNTDOWN_INTERVALS[step];
    countdownPlaying = true;
  }
  if (hasReminder && seconds % 10 == 0 && seconds < lastReminderSeconds) {
    lastReminderSeconds = seconds;
    setBuzzerPitch(1568);
    buzzerStepEndsAt = now + 65;
    countdownPlaying = true;
  }
  wasCountingDown = countingDown;
}

void configureDisplay(bool direct) {
  directDisplay.releasePins();
  if (!direct) shiftDisplay.begin();
  useDirectDisplay = direct;
}

void setup() {
  console.begin();
  signalMutex = xSemaphoreCreateMutexStatic(&mutexStorage);
  preferencesReady = preferences.begin("buzzer", false);
  if (preferencesReady) {
    const uint8_t fallback = preferences.getBool("enabled", true) ? BUZZER_ENABLED : 0;
    savedOptions = preferences.getUChar("options", fallback) & VALID_OPTIONS;
    savedLevels = preferences.getUShort("levels", DEFAULT_LEVELS);
  }
  state.volume = min(static_cast<uint8_t>(savedLevels), MAX_LEVEL);
  state.brightness = min(static_cast<uint8_t>(savedLevels >> 8), MAX_LEVEL);
  state.options = savedOptions;
  for (uint8_t pin : {RED_PIN, YELLOW_PIN, GREEN_PIN}) {
    gpio_set_level(static_cast<gpio_num_t>(pin), (savedOptions & COMMON_ANODE) != 0);
    pinMode(pin, OUTPUT);
  }
  pinMode(BUZZER_PIN, OUTPUT);
  digitalWrite(BUZZER_PIN, LOW);
  buzzerReady = ledcAttach(BUZZER_PIN, 1319, BUZZER_RESOLUTION);
  configureDisplay(savedOptions & DIRECT_DISPLAY);
  BLEDevice::init(DEVICE_NAME);
  server = BLEDevice::createServer();
  server->setCallbacks(new ServerCallbacks());
  BLEService* service = server->createService(SERVICE_UUID);
  BLECharacteristic* command = service->createCharacteristic(
      COMMAND_UUID, BLECharacteristic::PROPERTY_WRITE | BLECharacteristic::PROPERTY_WRITE_NR);
  command->setCallbacks(new CommandCallbacks(false));
  BLECharacteristic* cruise = service->createCharacteristic(
      CRUISE_UUID, BLECharacteristic::PROPERTY_WRITE);
  cruise->setCallbacks(new CommandCallbacks(true));
  BLECharacteristic* buzzer = service->createCharacteristic(
      BUZZER_UUID, BLECharacteristic::PROPERTY_WRITE);
  buzzer->setCallbacks(new BuzzerCallbacks());
  BLECharacteristic* options = service->createCharacteristic(
      OPTIONS_UUID, BLECharacteristic::PROPERTY_WRITE);
  options->setCallbacks(new OptionsCallbacks(LEGACY_OPTIONS));
  BLECharacteristic* displayOptions = service->createCharacteristic(
      DISPLAY_OPTIONS_UUID, BLECharacteristic::PROPERTY_WRITE);
  displayOptions->setCallbacks(new OptionsCallbacks(VALID_OPTIONS));
  BLECharacteristic* levelOptions = service->createCharacteristic(
      LEVEL_OPTIONS_UUID, BLECharacteristic::PROPERTY_WRITE);
  levelOptions->setCallbacks(new OptionsCallbacks(VALID_OPTIONS, true));
  service->start();
  BLEAdvertising* advertising = BLEDevice::getAdvertising();
  advertising->addServiceUUID(SERVICE_UUID);
  advertising->setScanResponse(true);
  advertising->setMinPreferred(0x06);
  advertising->setMaxPreferred(0x12);
  advertising->start();
  console.println("BLE ready: AMAP-TRAFFIC-LIGHT; LEDs R=0 Y=1 G=2; 74HC595=7/8/9; direct display=5/6/7/8/9; BUZZER=3");
  console.println("Serial test at 115200 baud: TL1,1,R,18 followed by newline.");
}

void loop() {
  readSerialMessages();
  xSemaphoreTake(signalMutex, portMAX_DELAY);
  const uint32_t now = millis();
  const bool restart = state.restartAdvertising && now - state.disconnectedAt >= 500;
  if (restart) state.restartAdvertising = false;
  SignalState snapshot = state;
  xSemaphoreGive(signalMutex);

  const uint32_t age = now - snapshot.receivedAt;
  const bool valid = snapshot.active && age < TIMEOUT_MS;
  int seconds = -2;
  char color = 'O';
  bool visible = true;
  if (valid && snapshot.message.color != 'O') {
    color = snapshot.message.color;
    seconds = snapshot.message.seconds == 0 ? -1
        : static_cast<int>(snapshot.message.seconds) - static_cast<int>(age / 1000);
    if (snapshot.message.seconds != 0 && seconds < 0) seconds = 0;
    uint32_t period = color == 'Y' ? 1000 : 0;
    if (seconds >= 0 && seconds < 3 && color != 'Y') period = color == 'R' ? 200 : 500;
    if (period) visible = (age % period) < period / 2;
  } else if (!valid && !snapshot.connected) {
    constexpr char idle[] = {'R', 'Y', 'G'};
    color = idle[(now / 500) % 3];
  }
  if (snapshot.options != savedOptions) {
    if (preferencesReady) preferences.putUChar("options", snapshot.options);
    savedOptions = snapshot.options;
  }
  const uint16_t levels = (static_cast<uint16_t>(snapshot.brightness) << 8) | snapshot.volume;
  if (levels != savedLevels) {
    if (preferencesReady) preferences.putUShort("levels", levels);
    savedLevels = levels;
  }
  updateBuzzer(snapshot, color, seconds, now);
  writeLights(color, visible, !(snapshot.options & COMMON_ANODE));
  const bool direct = snapshot.options & DIRECT_DISPLAY;
  if (direct != useDirectDisplay) configureDisplay(direct);
  if (direct) directDisplay.scan(seconds, snapshot.brightness);
  else shiftDisplay.refresh(seconds, snapshot.options & MIRROR_DISPLAY, snapshot.brightness);

  static uint32_t loggedRevision = UINT32_MAX;
  static uint32_t lastLogAt = 0;
  if (snapshot.revision != loggedRevision || now - lastLogAt >= 1000) {
    loggedRevision = snapshot.revision;
    lastLogAt = now;
    console.printf("RUN BLE=%u valid=%u seq=%lu color=%c seconds=%d age=%lu\n",
        snapshot.connected, valid, static_cast<unsigned long>(snapshot.message.sequence),
        color, seconds, static_cast<unsigned long>(age));
  }
  if (restart) server->startAdvertising();
  const bool dimming = seconds != -2 && snapshot.brightness > 0 && snapshot.brightness < MAX_LEVEL;
  delay(direct || dimming ? 1 : 10);
}
