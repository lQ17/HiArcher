#include <Arduino.h>
#include <Wire.h>
#include <Preferences.h>
#include <Adafruit_GFX.h>
#include <Adafruit_SSD1306.h>
#include <Adafruit_MPU6050.h>
#include <Adafruit_Sensor.h>
#include "ble_service.h"
#include "buzzer.h"

// ===================== 硬件引脚与参数 =====================
constexpr uint8_t PIN_I2C_SDA = 21;
constexpr uint8_t PIN_I2C_SCL = 22;
constexpr uint8_t PIN_BTN     = 4;   // 外接微动按键 (GPIO 4 <-> GND)
constexpr uint8_t PIN_BOOT    = 0;   // 板载 BOOT 键备用
constexpr uint8_t PIN_BUZZER  = 18;  // 无源蜂鸣器 PWM 信号脚
constexpr uint8_t PIN_MUTE_SW = 19;  // 三引脚拨动开关中间脚（接 GND 侧 = 物理静音）

constexpr uint8_t OLED_WIDTH  = 128;
constexpr uint8_t OLED_HEIGHT = 32;
constexpr uint8_t OLED_ADDR   = 0x3C;

// ===================== 射箭检测默认参数 =====================
constexpr float    DEFAULT_THRESHOLD_G  = 2.5f;
constexpr float    MIN_THRESHOLD_G      = 1.0f;
constexpr float    MAX_THRESHOLD_G      = 15.0f;
constexpr uint8_t  DEFAULT_GROUP_TARGET = 6;     // 默认每组 6 箭满组提醒（0 = 关闭）
constexpr uint8_t  MAX_GROUP_TARGET     = 30;
constexpr uint32_t SHOT_COOLDOWN_MS     = 1500;
constexpr uint32_t PEAK_CAPTURE_MS      = 120;
constexpr uint32_t DISPLAY_INTERVAL_MS  = 100;
constexpr float    GRAVITY_MS2          = 9.80665f;

// ===================== 按键与开关时序 =====================
constexpr uint32_t BTN_DEBOUNCE_MS     = 25;
constexpr uint32_t BTN_DOUBLE_CLICK_MS = 320;
constexpr uint32_t BTN_LONG_PRESS_MS   = 1500;
constexpr uint32_t SW_DEBOUNCE_MS      = 30;
constexpr uint32_t TOAST_DURATION_MS   = 700;

struct SessionStats {
    uint32_t totalArrows = 0;
    uint32_t groupIndex  = 1;
    uint32_t groupArrows = 0;
    float    lastPeakG   = 0.0f;
    float    thresholdG  = DEFAULT_THRESHOLD_G;
    uint8_t  groupTarget = DEFAULT_GROUP_TARGET;
    bool     softMuted   = false;
};

enum DisplayView : uint8_t {
    VIEW_GROUP = 0,
    VIEW_TOTAL = 1
};

Adafruit_SSD1306 display(OLED_WIDTH, OLED_HEIGHT, &Wire, -1);
Adafruit_MPU6050 mpu;
Preferences prefs;
ArcherBleService bleService;
PassiveBuzzer buzzer;

bool oledReady = false;
bool mpuReady  = false;

SessionStats stats;
DisplayView currentView = VIEW_GROUP;

float baselineG             = 1.0f;
float currentImpactG        = 0.0f;
float currentPeakCandidateG = 0.0f;

uint32_t lastShotMs    = 0;
bool     capturingPeak = false;
uint32_t lastDisplayMs = 0;

char     toastText[24] = "";
uint32_t toastUntilMs  = 0;

// 微动按键状态机
bool     btnRawLast       = false;
bool     btnStableState   = false;
uint32_t btnLastChangeMs  = 0;
uint32_t btnPressStartMs  = 0;
bool     btnLongHandled   = false;
uint8_t  btnClickCount    = 0;
uint32_t btnLastReleaseMs = 0;

// 物理静音拨动开关状态
bool     hwMutedRawLast   = false;
bool     hwMuted          = false;
uint32_t hwMutedChangeMs  = 0;

bool isEffectiveMuted() {
    return hwMuted || stats.softMuted;
}

void applyMuteState() {
    buzzer.setMuted(isEffectiveMuted());
}

// ===================== NVS 掉电保存 =====================
void loadStats() {
    prefs.begin("hiarcher", true);
    stats.totalArrows = prefs.getUInt("total", 0);
    stats.groupIndex  = prefs.getUInt("grpIdx", 1);
    stats.groupArrows = prefs.getUInt("grpCnt", 0);
    stats.thresholdG  = prefs.getFloat("thresh", DEFAULT_THRESHOLD_G);
    stats.groupTarget = prefs.getUChar("grpTgt", DEFAULT_GROUP_TARGET);
    stats.softMuted   = prefs.getBool("mute", false);
    prefs.end();

    if (stats.groupIndex == 0) stats.groupIndex = 1;
    if (stats.thresholdG < MIN_THRESHOLD_G || stats.thresholdG > MAX_THRESHOLD_G) {
        stats.thresholdG = DEFAULT_THRESHOLD_G;
    }
    if (stats.groupTarget > MAX_GROUP_TARGET) {
        stats.groupTarget = DEFAULT_GROUP_TARGET;
    }

    Serial.printf("[NVS] 已恢复: 总计=%lu, 第%lu组=%lu箭, 阈值=%.1fG, 满组=%u, 软静音=%d\n",
                  stats.totalArrows, stats.groupIndex, stats.groupArrows,
                  stats.thresholdG, stats.groupTarget, stats.softMuted ? 1 : 0);
}

void saveStats() {
    prefs.begin("hiarcher", false);
    prefs.putUInt("total",   stats.totalArrows);
    prefs.putUInt("grpIdx",  stats.groupIndex);
    prefs.putUInt("grpCnt",  stats.groupArrows);
    prefs.putFloat("thresh", stats.thresholdG);
    prefs.putUChar("grpTgt", stats.groupTarget);
    prefs.putBool("mute",    stats.softMuted);
    prefs.end();
}

void syncBleStatus() {
    bleService.publishStatus(
        stats.totalArrows,
        stats.groupIndex,
        stats.groupArrows,
        stats.lastPeakG,
        stats.thresholdG,
        stats.groupTarget,
        isEffectiveMuted()
    );
}

// ===================== 屏幕显示 =====================
void showToast(const char* msg) {
    strncpy(toastText, msg, sizeof(toastText) - 1);
    toastText[sizeof(toastText) - 1] = '\0';
    toastUntilMs = millis() + TOAST_DURATION_MS;
}

void drawSimpleMessage(const char* line1, const char* line2 = nullptr) {
    if (!oledReady) return;
    display.clearDisplay();
    display.setTextColor(SSD1306_WHITE);
    if (line2 == nullptr) {
        display.setTextSize(2);
        display.setCursor(8, 8);
        display.println(line1);
    } else {
        display.setTextSize(1);
        display.setCursor(0, 4);
        display.println(line1);
        display.setCursor(0, 18);
        display.println(line2);
    }
    display.display();
}

void updateDisplay(bool inCooldown) {
    if (!oledReady) return;

    if (millis() < toastUntilMs) {
        drawSimpleMessage(toastText);
        return;
    }

    display.clearDisplay();
    display.setTextColor(SSD1306_WHITE);

    uint32_t mainNumber = (currentView == VIEW_GROUP) ? stats.groupArrows : stats.totalArrows;

    if (mainNumber >= 1000) {
        display.setTextSize(2);
        display.setCursor(0, 8);
    } else {
        display.setTextSize(3);
        display.setCursor(0, 5);
    }
    display.print(mainNumber);

    // 右侧信息栏
    display.setTextSize(1);
    if (currentView == VIEW_GROUP) {
        display.setCursor(56, 0);
        if (inCooldown) {
            display.printf("G%lu SHOT", stats.groupIndex);
        } else if (stats.groupTarget > 0 && stats.groupArrows >= stats.groupTarget) {
            display.printf("G%lu FULL", stats.groupIndex);
        } else {
            display.printf("G%lu RDY", stats.groupIndex);
        }
        display.setCursor(56, 12);
        display.printf("Tot:%lu", stats.totalArrows);
        display.setCursor(56, 23);
        display.printf("Pk:%.1fG", stats.lastPeakG);
    } else {
        display.setCursor(56, 0);
        display.print(inCooldown ? F("SHOT!") : F("TOTAL"));
        display.setCursor(56, 12);
        display.printf("Grp:%lu", stats.groupIndex);
        display.setCursor(56, 23);
        display.printf("Nw:%.1fG", currentImpactG);
    }

    // 右上角蓝牙连接状态徽章
    if (bleService.isConnected()) {
        display.fillRect(113, 0, 15, 9, SSD1306_WHITE);
        display.setTextColor(SSD1306_BLACK);
        display.setCursor(115, 1);
        display.print(F("BT"));
    }

    // 右下角静音标识 "M"
    if (isEffectiveMuted()) {
        display.fillRect(118, 22, 10, 10, SSD1306_WHITE);
        display.setTextColor(SSD1306_BLACK);
        display.setCursor(120, 23);
        display.print(F("M"));
    }

    display.display();
}

// ===================== 业务操作 =====================
void toggleView() {
    currentView = (currentView == VIEW_GROUP) ? VIEW_TOTAL : VIEW_GROUP;
    Serial.printf("[BTN] 单击 -> 切换视图: %s\n",
                  currentView == VIEW_GROUP ? "分组视图" : "总计视图");
    updateDisplay(false);
}

void startNextGroup() {
    stats.groupIndex++;
    stats.groupArrows = 0;
    currentView = VIEW_GROUP;
    saveStats();
    syncBleStatus();
    buzzer.playNextGroup();

    char buf[24];
    snprintf(buf, sizeof(buf), "GROUP %lu", stats.groupIndex);
    showToast(buf);
    Serial.printf("[ACT] 开启新一组: 第%lu组 (总计=%lu)\n",
                  stats.groupIndex, stats.totalArrows);
    updateDisplay(false);
}

void resetAllStats() {
    stats.totalArrows = 0;
    stats.groupIndex  = 1;
    stats.groupArrows = 0;
    stats.lastPeakG   = 0.0f;
    currentView       = VIEW_GROUP;
    saveStats();
    syncBleStatus();
    buzzer.playReset();

    showToast("RESET OK");
    Serial.println(F("[ACT] 全部数据已清零"));
    updateDisplay(false);
}

void updateThreshold(float newTh) {
    if (newTh < MIN_THRESHOLD_G || newTh > MAX_THRESHOLD_G) return;
    stats.thresholdG = newTh;
    saveStats();
    syncBleStatus();

    char buf[24];
    snprintf(buf, sizeof(buf), "TH %.1fG", stats.thresholdG);
    showToast(buf);
    Serial.printf("[BLE] 阈值已更新为: %.1fG\n", stats.thresholdG);
    updateDisplay(false);
}

void updateGroupTarget(int newTarget) {
    if (newTarget < 0 || newTarget > MAX_GROUP_TARGET) return;
    stats.groupTarget = static_cast<uint8_t>(newTarget);
    saveStats();
    syncBleStatus();

    char buf[24];
    if (stats.groupTarget == 0) {
        snprintf(buf, sizeof(buf), "TGT OFF");
    } else {
        snprintf(buf, sizeof(buf), "TGT %u", stats.groupTarget);
    }
    showToast(buf);
    Serial.printf("[BLE] 满组目标已更新为: %u\n", stats.groupTarget);
    updateDisplay(false);
}

void updateSoftMute(bool mute) {
    stats.softMuted = mute;
    applyMuteState();
    saveStats();
    syncBleStatus();

    showToast(isEffectiveMuted() ? "MUTE ON" : "SOUND ON");
    Serial.printf("[BLE] 软件静音=%d (物理静音=%d)\n",
                  stats.softMuted ? 1 : 0, hwMuted ? 1 : 0);
    updateDisplay(false);
}

// ===================== BLE 指令与连接事件 =====================
void handleBleEvents() {
    if (bleService.popJustConnected()) {
        buzzer.playBleConnect();
        updateDisplay(false);
    }

    String cmd;
    if (!bleService.popCommand(cmd)) return;

    Serial.printf("[BLE] 收到指令: %s\n", cmd.c_str());
    String upper = cmd;
    upper.toUpperCase();

    if (upper == "SYNC") {
        syncBleStatus();
    } else if (upper == "NEXT") {
        startNextGroup();
    } else if (upper == "RESET") {
        resetAllStats();
    } else if (upper.startsWith("TH:")) {
        updateThreshold(upper.substring(3).toFloat());
    } else if (upper.startsWith("GT:")) {
        updateGroupTarget(upper.substring(3).toInt());
    } else if (upper.startsWith("MUTE:")) {
        updateSoftMute(upper.substring(5).toInt() != 0);
    } else {
        Serial.printf("[BLE] 未知指令: %s\n", cmd.c_str());
    }
}

// ===================== 按键与物理静音开关 =====================
void handleMuteSwitch(uint32_t now) {
    bool rawMuted = (digitalRead(PIN_MUTE_SW) == LOW);
    if (rawMuted != hwMutedRawLast) {
        hwMutedRawLast = rawMuted;
        hwMutedChangeMs = now;
    }
    if (now - hwMutedChangeMs >= SW_DEBOUNCE_MS && hwMuted != hwMutedRawLast) {
        hwMuted = hwMutedRawLast;
        applyMuteState();
        syncBleStatus();
        showToast(isEffectiveMuted() ? "MUTE ON" : "SOUND ON");
        Serial.printf("[SW] 物理静音开关切换: %s\n", hwMuted ? "静音" : "发声");
        if (!isEffectiveMuted()) {
            buzzer.playShot(); // 取消静音时轻响一声确认
        }
        updateDisplay(false);
    }
}

void handleButton(uint32_t now) {
    bool rawPressed = (digitalRead(PIN_BTN) == LOW) || (digitalRead(PIN_BOOT) == LOW);

    if (rawPressed != btnRawLast) {
        btnRawLast = rawPressed;
        btnLastChangeMs = now;
    }

    if (now - btnLastChangeMs >= BTN_DEBOUNCE_MS) {
        if (btnStableState != btnRawLast) {
            btnStableState = btnRawLast;
            if (btnStableState) {
                btnPressStartMs = now;
                btnLongHandled = false;
            } else if (!btnLongHandled) {
                btnClickCount++;
                btnLastReleaseMs = now;
                if (btnClickCount == 2) {
                    btnClickCount = 0;
                    startNextGroup();
                }
            }
        }
    }

    if (btnStableState && !btnLongHandled && (now - btnPressStartMs >= BTN_LONG_PRESS_MS)) {
        btnLongHandled = true;
        btnClickCount = 0;
        resetAllStats();
    }

    if (btnClickCount == 1 && !btnStableState && (now - btnLastReleaseMs >= BTN_DOUBLE_CLICK_MS)) {
        btnClickCount = 0;
        toggleView();
    }
}

// ===================== 传感器与自检 =====================
void scanI2C() {
    Serial.println(F("\n[I2C] 开始扫描总线..."));
    for (uint8_t addr = 1; addr < 127; addr++) {
        Wire.beginTransmission(addr);
        if (Wire.endTransmission() == 0) {
            Serial.printf("[I2C] 发现设备: 0x%02X", addr);
            if (addr == 0x3C || addr == 0x3D) Serial.print(F(" (OLED)"));
            if (addr == 0x68 || addr == 0x69) Serial.print(F(" (MPU6050)"));
            Serial.println();
        }
    }
}

void calibrateBaseline() {
    if (!mpuReady) return;
    drawSimpleMessage("Calibrating...", "Keep still");
    float sumG = 0.0f;
    constexpr int samples = 100;
    for (int i = 0; i < samples; i++) {
        sensors_event_t a, g, temp;
        mpu.getEvent(&a, &g, &temp);
        float ax = a.acceleration.x / GRAVITY_MS2;
        float ay = a.acceleration.y / GRAVITY_MS2;
        float az = a.acceleration.z / GRAVITY_MS2;
        sumG += sqrtf(ax * ax + ay * ay + az * az);
        delay(5);
    }
    baselineG = sumG / samples;
    Serial.printf("[CAL] 静态基准校准完成: baselineG = %.3fG\n", baselineG);
}

void setup() {
    Serial.begin(115200);
    delay(300);
    Serial.println(F("\n=== HiArcher 射箭统计器 v0.4 (无源蜂鸣器+物理静音+满组提醒) ==="));

    pinMode(PIN_BTN, INPUT_PULLUP);
    pinMode(PIN_BOOT, INPUT_PULLUP);
    pinMode(PIN_MUTE_SW, INPUT_PULLUP);

    hwMuted = (digitalRead(PIN_MUTE_SW) == LOW);
    hwMutedRawLast = hwMuted;

    Wire.begin(PIN_I2C_SDA, PIN_I2C_SCL);
    Wire.setClock(400000);

    scanI2C();
    loadStats();

    buzzer.begin(PIN_BUZZER);
    applyMuteState();
    Serial.printf("[OK] 无源蜂鸣器已就绪 (GPIO %u, 当前状态: %s)\n",
                  PIN_BUZZER, isEffectiveMuted() ? "静音" : "发声");

    if (display.begin(SSD1306_SWITCHCAPVCC, OLED_ADDR)) {
        oledReady = true;
        Serial.println(F("[OK] OLED 0.91\" 初始化成功"));
        drawSimpleMessage("HiArcher");
        delay(500);
    } else {
        Serial.println(F("[ERR] OLED 初始化失败 (0x3C)"));
    }

    if (mpu.begin(0x68, &Wire)) {
        mpuReady = true;
        mpu.setAccelerometerRange(MPU6050_RANGE_16_G);
        mpu.setGyroRange(MPU6050_RANGE_500_DEG);
        mpu.setFilterBandwidth(MPU6050_BAND_94_HZ);
        Serial.println(F("[OK] MPU6050 初始化成功 (量程: ±16G, 滤波: 94Hz)"));
        calibrateBaseline();
    } else {
        Serial.println(F("[ERR] MPU6050 初始化失败 (0x68)"));
        drawSimpleMessage("MPU6050 ERROR!", "Check SDA21/SCL22");
    }

    bleService.begin();
    syncBleStatus();

    if (mpuReady) {
        Serial.printf("[CFG] 阈值: %.1fG | 满组目标: %u箭 | 冷却: %lu ms\n",
                      stats.thresholdG, stats.groupTarget, SHOT_COOLDOWN_MS);
        updateDisplay(false);
    }
}

void loop() {
    uint32_t now = millis();

    buzzer.update(now);

    if (Serial.available()) {
        char c = Serial.read();
        if (c == 'r' || c == 'R') resetAllStats();
        else if (c == 'n' || c == 'N') startNextGroup();
        else if (c == 'v' || c == 'V') toggleView();
    }

    handleBleEvents();
    handleMuteSwitch(now);
    handleButton(now);

    if (!mpuReady) {
        delay(20);
        return;
    }

    sensors_event_t a, g, temp;
    mpu.getEvent(&a, &g, &temp);

    float ax = a.acceleration.x / GRAVITY_MS2;
    float ay = a.acceleration.y / GRAVITY_MS2;
    float az = a.acceleration.z / GRAVITY_MS2;

    float totalG = sqrtf(ax * ax + ay * ay + az * az);
    currentImpactG = fabsf(totalG - baselineG);

    bool inCooldown = (lastShotMs != 0) && (now - lastShotMs < SHOT_COOLDOWN_MS);

    if (!inCooldown && currentImpactG >= stats.thresholdG) {
        stats.groupArrows++;
        stats.totalArrows++;
        lastShotMs = now;
        capturingPeak = true;
        currentPeakCandidateG = currentImpactG;
        stats.lastPeakG = currentImpactG;
        inCooldown = true;

        saveStats();
        syncBleStatus();

        // 满组最后一箭播放上升双音，其余单短鸣
        if (stats.groupTarget > 0 && stats.groupArrows == stats.groupTarget) {
            buzzer.playGroupFull();
            Serial.printf("[SHOT] 第%lu组已满(%lu/%u箭)! 总计:%lu | 瞬时: %.2fG\n",
                          stats.groupIndex, stats.groupArrows, stats.groupTarget,
                          stats.totalArrows, currentImpactG);
        } else {
            buzzer.playShot();
            Serial.printf("[SHOT] 第%lu组第%lu箭 (总计:%lu) | 瞬时: %.2fG\n",
                          stats.groupIndex, stats.groupArrows, stats.totalArrows, currentImpactG);
        }

        updateDisplay(true);
        lastDisplayMs = now;
    } else if (!inCooldown && currentImpactG < 0.35f) {
        baselineG = baselineG * 0.98f + totalG * 0.02f;
    }

    if (capturingPeak) {
        if (currentImpactG > currentPeakCandidateG) {
            currentPeakCandidateG = currentImpactG;
            stats.lastPeakG = currentPeakCandidateG;
        }
        if (now - lastShotMs >= PEAK_CAPTURE_MS) {
            capturingPeak = false;
            syncBleStatus();
            Serial.printf("   └─ 本次最高峰值: %.2fG\n", stats.lastPeakG);
        }
    }

    if (now - lastDisplayMs >= DISPLAY_INTERVAL_MS) {
        lastDisplayMs = now;
        updateDisplay(inCooldown);
    }

    delay(4);
}
