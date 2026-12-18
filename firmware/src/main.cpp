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
constexpr uint8_t PIN_BUZZER  = 18;  // 无源蜂鸣器 PWM 信号脚（低电平触发）
constexpr uint8_t PIN_MUTE_SW = 19;  // 三引脚拨动开关中间脚（接 GND 侧 = 物理静音）
constexpr uint8_t PIN_BAT_ADC = 34;  // 锂电池分压采样脚 (100kΩ + 100kΩ，位于总开关后端)

constexpr uint8_t OLED_WIDTH  = 128;
constexpr uint8_t OLED_HEIGHT = 64;
constexpr uint8_t OLED_ADDR   = 0x3C;

// ===================== 射箭检测与省电参数 =====================
constexpr float    DEFAULT_THRESHOLD_G    = 6.0f;    // v0.7 推荐默认主峰阈值（短拉距 ~8G，日常干扰 <6G）
constexpr float    MIN_THRESHOLD_G        = 1.0f;
constexpr float    MAX_THRESHOLD_G        = 15.0f;
constexpr uint8_t  ALGO_NVS_VERSION       = 2;       // NVS 算法版本（用于旧默认 2.5G 一次性迁移至 6.0G）
constexpr uint8_t  DEFAULT_GROUP_TARGET   = 6;       // 默认每组 6 箭满组提醒（0 = 关闭）
constexpr uint8_t  MAX_GROUP_TARGET       = 30;
constexpr uint32_t SHOT_COOLDOWN_MS       = 1500;
constexpr uint32_t DISPLAY_INTERVAL_MS    = 100;
constexpr uint32_t SCREEN_TIMEOUT_MS      = 180000;  // 3 分钟无操作自动息屏省电
constexpr float    GRAVITY_MS2            = 9.80665f;

// 200Hz 六轴余振识别参数（主峰后 50~150ms 高频余振功率判据，100% 安装角度无关）
constexpr uint8_t  DET_PEAK_SEARCH_FRAMES = 13;      // 触发后 65ms 内追踪窗口主峰
constexpr uint8_t  DET_RING_START_OFFSET  = 10;      // 主峰后 +50ms 起始帧
constexpr uint8_t  DET_RING_END_OFFSET    = 30;      // 主峰后 +150ms 结束帧（含端共 21 帧）
constexpr uint8_t  DET_BUF_CAPACITY       = DET_PEAK_SEARCH_FRAMES + DET_RING_END_OFFSET + 3; // 46 帧 ≈ 552B
constexpr float    DET_REF_THRESHOLD_G    = 6.0f;    // 余振门限基准阈值（TH < 6G 时温和缩放适配轻磅弓）
constexpr float    DET_BASE_RING_PA       = 5.2f;    // 加速度高频余振功率门限 mean(imp * ||Δa||)
constexpr float    DET_BASE_RING_PG       = 135.0f;  // 陀螺仪高频余振功率门限 mean(imp * ||Δω||)
constexpr float    DET_MIN_PA_NORM        = 0.50f;   // 归一化防重摔底线 ring_pa / peak_g（不随 TH 缩放）
constexpr float    DET_MIN_SCALE          = 0.45f;   // 轻磅弓放宽系数下限

// ===================== 样本录制参数 (200Hz 六轴 RAM 缓冲) =====================
constexpr uint16_t SAMPLE_RATE_HZ       = 200;
constexpr uint32_t SAMPLE_PERIOD_US     = 1000000UL / SAMPLE_RATE_HZ; // 5000us
constexpr uint8_t  DEFAULT_REC_COUNTDOWN = 5;
constexpr uint8_t  MIN_REC_COUNTDOWN     = 0;
constexpr uint8_t  MAX_REC_COUNTDOWN     = 15;
constexpr uint8_t  DEFAULT_REC_DURATION  = 10;
constexpr uint8_t  MIN_REC_DURATION      = 3;
constexpr uint8_t  MAX_REC_DURATION      = 15;
constexpr uint16_t MAX_SAMPLE_FRAMES     = SAMPLE_RATE_HZ * MAX_REC_DURATION; // 3000 帧 ≈ 42KB
constexpr uint32_t UPLOAD_PKT_INTERVAL_MS = 12;

constexpr uint8_t  PKT_TYPE_CTRL         = 0x01;
constexpr uint8_t  PKT_TYPE_DATA         = 0x02;
constexpr uint8_t  CTRL_EVT_COUNTDOWN    = 0x01;
constexpr uint8_t  CTRL_EVT_RECORDING    = 0x02;
constexpr uint8_t  CTRL_EVT_UPLOAD_START = 0x03;
constexpr uint8_t  CTRL_EVT_UPLOAD_DONE  = 0x04;
constexpr uint8_t  CTRL_EVT_ABORTED      = 0x05;

// ===================== 电池电量采样参数 =====================
constexpr float    BAT_DIVIDER_RATIO    = 2.0f;    // 两颗等值电阻 (100kΩ + 100kΩ)
constexpr float    BAT_VALID_MIN_V      = 2.60f;   // 低于此值视为未接电池分压（USB 调试）
constexpr float    BAT_VALID_MAX_V      = 4.45f;
constexpr int8_t   BAT_LOW_WARN_PCT     = 15;
constexpr uint32_t BAT_SAMPLE_MS        = 5000;
constexpr uint32_t BAT_WARN_INTERVAL_MS = 300000;  // 低电提醒最小间隔 5 分钟

// ===================== 按键与开关时序 =====================
constexpr uint32_t BTN_DEBOUNCE_MS     = 25;
constexpr uint32_t BTN_DOUBLE_CLICK_MS = 320;
constexpr uint32_t BTN_LONG_PRESS_MS   = 1500;
constexpr uint32_t SW_DEBOUNCE_MS      = 30;
constexpr uint32_t TOAST_DURATION_MS   = 700;

struct SessionStats {
    uint32_t totalArrows     = 0;
    uint32_t groupIndex      = 1;
    uint32_t groupArrows     = 0;
    float    lastPeakG       = 0.0f;
    float    thresholdG      = DEFAULT_THRESHOLD_G;
    uint8_t  groupTarget     = DEFAULT_GROUP_TARGET;
    bool     softMuted       = false;
    uint8_t  recCountdownSec = DEFAULT_REC_COUNTDOWN;
    uint8_t  recDurationSec  = DEFAULT_REC_DURATION;
};

#pragma pack(push, 1)
struct ImuSampleFrame {
    uint16_t dtMs;
    int16_t  axMg;
    int16_t  ayMg;
    int16_t  azMg;
    int16_t  gxD10;
    int16_t  gyD10;
    int16_t  gzD10;
};
#pragma pack(pop)
static_assert(sizeof(ImuSampleFrame) == 14, "ImuSampleFrame must be 14 bytes");

enum RecState : uint8_t {
    REC_IDLE = 0,
    REC_COUNTDOWN,
    REC_RECORDING,
    REC_UPLOADING
};

enum DetectState : uint8_t {
    DET_IDLE = 0,
    DET_CAPTURING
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

// 200Hz 六轴余振检测状态机（仅占 ~580 字节 RAM）
DetectState detState          = DET_IDLE;
uint32_t    detNextSampleUs   = 0;
bool        detPrevValid      = false;
float       detPrevAx         = 0.0f;
float       detPrevAy         = 0.0f;
float       detPrevAz         = 0.0f;
float       detPrevGx         = 0.0f;
float       detPrevGy         = 0.0f;
float       detPrevGz         = 0.0f;
float       detBufImp[DET_BUF_CAPACITY];
float       detBufDa[DET_BUF_CAPACITY];
float       detBufDg[DET_BUF_CAPACITY];
uint8_t     detBufLen         = 0;
uint8_t     detPeakIdx        = 0;
float       detPeakG          = 0.0f;

uint32_t lastShotMs     = 0;
uint32_t lastDisplayMs  = 0;
uint32_t lastActivityMs = 0;
bool     screenSleeping = false;

char     toastText[24] = "";
uint32_t toastUntilMs  = 0;

// 电池状态
float    batteryVolts     = 0.0f;
int8_t   batteryPct       = -1;  // -1 表示未检测到电池分压（USB 供电）
uint32_t lastBatSampleMs  = 0;
uint32_t lastLowBatWarnMs = 0;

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

// 样本录制状态与静态 RAM 缓冲 (42KB)
ImuSampleFrame sampleBuffer[MAX_SAMPLE_FRAMES];
RecState recState             = REC_IDLE;
uint8_t  recActiveCountdown   = DEFAULT_REC_COUNTDOWN;
uint8_t  recActiveDuration    = DEFAULT_REC_DURATION;
uint8_t  recCountdownRem      = 0;
uint32_t recCountdownLastMs   = 0;
uint32_t recStartMs           = 0;
uint32_t recNextSampleUs      = 0;
uint16_t recTargetFrames      = 0;
uint16_t recCapturedFrames    = 0;
float    recWindowPeakG       = 0.0f;
uint16_t recUploadCursor      = 0;
uint32_t recLastUploadMs      = 0;
uint8_t  recUploadRetries     = 0;
uint8_t  recLastShownPct      = 255;

bool isEffectiveMuted() {
    return hwMuted || stats.softMuted;
}

void applyMuteState() {
    buzzer.setMuted(isEffectiveMuted());
}

void wakeScreen(uint32_t now) {
    lastActivityMs = now;
    if (screenSleeping && oledReady) {
        display.ssd1306_command(SSD1306_DISPLAYON);
        screenSleeping = false;
        Serial.println(F("[PWR] 屏幕已唤醒"));
    }
}

void checkScreenSleep(uint32_t now) {
    if (!oledReady || screenSleeping) return;
    if (now - lastActivityMs >= SCREEN_TIMEOUT_MS) {
        display.ssd1306_command(SSD1306_DISPLAYOFF);
        screenSleeping = true;
        Serial.println(F("[PWR] 3 分钟无操作，OLED 自动息屏省电"));
    }
}

// ===================== 锂电池电量估算（3.7V 聚合物非线性查表） =====================
int8_t voltageToPercent(float v) {
    struct Point { float v; int8_t pct; };
    static constexpr Point curve[] = {
        {4.18f, 100},
        {4.05f, 85},
        {3.90f, 65},
        {3.78f, 45},
        {3.70f, 25},
        {3.55f, 10},
        {3.30f, 0}
    };
    if (v >= curve[0].v) return 100;
    constexpr size_t n = sizeof(curve) / sizeof(curve[0]);
    if (v <= curve[n - 1].v) return 0;
    for (size_t i = 0; i < n - 1; i++) {
        if (v <= curve[i].v && v >= curve[i + 1].v) {
            float ratio = (v - curve[i + 1].v) / (curve[i].v - curve[i + 1].v);
            return static_cast<int8_t>(curve[i + 1].pct + ratio * (curve[i].pct - curve[i + 1].pct) + 0.5f);
        }
    }
    return 0;
}

void sampleBattery(uint32_t now, bool initial = false) {
    uint32_t sumMv = 0;
    constexpr int samples = 16;
    for (int i = 0; i < samples; i++) {
        sumMv += analogReadMilliVolts(PIN_BAT_ADC);
    }
    float measuredV = (sumMv / static_cast<float>(samples)) / 1000.0f * BAT_DIVIDER_RATIO;

    if (measuredV < BAT_VALID_MIN_V || measuredV > BAT_VALID_MAX_V) {
        batteryVolts = 0.0f;
        batteryPct = -1;
        return;
    }

    if (initial || batteryVolts <= 0.1f) {
        batteryVolts = measuredV;
    } else {
        batteryVolts = batteryVolts * 0.8f + measuredV * 0.2f;
    }

    int8_t newPct = voltageToPercent(batteryVolts);
    bool changed = (newPct != batteryPct);
    batteryPct = newPct;

    if (batteryPct <= BAT_LOW_WARN_PCT) {
        if (lastLowBatWarnMs == 0 || (now - lastLowBatWarnMs >= BAT_WARN_INTERVAL_MS)) {
            lastLowBatWarnMs = now;
            buzzer.playLowBattery();
            Serial.printf("[BAT] 低电量提醒: %.2fV (%d%%)\n", batteryVolts, batteryPct);
        }
    }

    if (changed && !initial) {
        bleService.publishStatus(
            stats.totalArrows, stats.groupIndex, stats.groupArrows,
            stats.lastPeakG, stats.thresholdG, stats.groupTarget,
            isEffectiveMuted(), batteryPct,
            stats.recCountdownSec, stats.recDurationSec
        );
    }
}

// ===================== NVS 掉电保存 =====================
void saveStats();

void loadStats() {
    prefs.begin("hiarcher", true);
    uint8_t algoVer       = prefs.getUChar("algoVer", 1);
    stats.totalArrows     = prefs.getUInt("total", 0);
    stats.groupIndex      = prefs.getUInt("grpIdx", 1);
    stats.groupArrows     = prefs.getUInt("grpCnt", 0);
    stats.thresholdG      = prefs.getFloat("thresh", DEFAULT_THRESHOLD_G);
    stats.groupTarget     = prefs.getUChar("grpTgt", DEFAULT_GROUP_TARGET);
    stats.softMuted       = prefs.getBool("mute", false);
    stats.recCountdownSec = prefs.getUChar("recCd", DEFAULT_REC_COUNTDOWN);
    stats.recDurationSec  = prefs.getUChar("recDur", DEFAULT_REC_DURATION);
    prefs.end();

    if (stats.groupIndex == 0) stats.groupIndex = 1;
    if (stats.thresholdG < MIN_THRESHOLD_G || stats.thresholdG > MAX_THRESHOLD_G) {
        stats.thresholdG = DEFAULT_THRESHOLD_G;
    }
    if (stats.groupTarget > MAX_GROUP_TARGET) {
        stats.groupTarget = DEFAULT_GROUP_TARGET;
    }
    if (stats.recCountdownSec > MAX_REC_COUNTDOWN) {
        stats.recCountdownSec = DEFAULT_REC_COUNTDOWN;
    }
    if (stats.recDurationSec < MIN_REC_DURATION || stats.recDurationSec > MAX_REC_DURATION) {
        stats.recDurationSec = DEFAULT_REC_DURATION;
    }

    // 旧版固件一次性平滑迁移：旧默认阈值 (<5.0G) 自动升至 6.0G，之后尊重用户手动设定
    if (algoVer < ALGO_NVS_VERSION) {
        if (stats.thresholdG < 5.0f) {
            float oldTh = stats.thresholdG;
            stats.thresholdG = DEFAULT_THRESHOLD_G;
            Serial.printf("[NVS] 算法升级 v%u->v%u: 旧阈值 %.1fG 自动迁移至 %.1fG\n",
                          algoVer, ALGO_NVS_VERSION, oldTh, stats.thresholdG);
        }
        saveStats();
    }

    Serial.printf("[NVS] 已恢复: 总计=%lu, 第%lu组=%lu箭, 阈值=%.1fG, 满组=%u, 软静音=%d, 录制=%us/%us\n",
                  stats.totalArrows, stats.groupIndex, stats.groupArrows,
                  stats.thresholdG, stats.groupTarget, stats.softMuted ? 1 : 0,
                  stats.recCountdownSec, stats.recDurationSec);
}

void saveStats() {
    prefs.begin("hiarcher", false);
    prefs.putUChar("algoVer", ALGO_NVS_VERSION);
    prefs.putUInt("total",   stats.totalArrows);
    prefs.putUInt("grpIdx",  stats.groupIndex);
    prefs.putUInt("grpCnt",  stats.groupArrows);
    prefs.putFloat("thresh", stats.thresholdG);
    prefs.putUChar("grpTgt", stats.groupTarget);
    prefs.putBool("mute",    stats.softMuted);
    prefs.putUChar("recCd",  stats.recCountdownSec);
    prefs.putUChar("recDur", stats.recDurationSec);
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
        isEffectiveMuted(),
        batteryPct,
        stats.recCountdownSec,
        stats.recDurationSec
    );
}

// ===================== 屏幕显示 =====================
void showToast(const char* msg) {
    strncpy(toastText, msg, sizeof(toastText) - 1);
    toastText[sizeof(toastText) - 1] = '\0';
    toastUntilMs = millis() + TOAST_DURATION_MS;
}

void drawSimpleMessage(const char* line1, const char* line2 = nullptr) {
    if (!oledReady || screenSleeping) return;
    display.clearDisplay();
    display.setTextColor(SSD1306_WHITE);
    display.drawRoundRect(0, 16, OLED_WIDTH, 48, 4, SSD1306_WHITE);
    if (line2 == nullptr) {
        display.setTextSize(2);
        int16_t x = (OLED_WIDTH - static_cast<int16_t>(strlen(line1)) * 12) / 2;
        if (x < 4) x = 4;
        display.setCursor(x, 32);
        display.println(line1);
    } else {
        display.setTextSize(1);
        display.setCursor(8, 26);
        display.println(line1);
        display.setCursor(8, 42);
        display.println(line2);
    }
    display.display();
}

void updateDisplay(bool inCooldown) {
    if (!oledReady || screenSleeping) return;

    if (millis() < toastUntilMs) {
        drawSimpleMessage(toastText);
        return;
    }

    display.clearDisplay();
    display.setTextColor(SSD1306_WHITE);

    // 顶部状态栏 (Y = 0..15，完美兼容 0.96" 黄蓝双色屏顶部黄色区与单色屏)
    display.setTextSize(1);
    display.setCursor(0, 2);
    if (currentView == VIEW_GROUP) {
        if (inCooldown) {
            display.printf("G%lu SHOT!", stats.groupIndex);
        } else if (stats.groupTarget > 0 && stats.groupArrows >= stats.groupTarget) {
            display.printf("G%lu FULL!", stats.groupIndex);
        } else {
            display.printf("G%lu RDY", stats.groupIndex);
        }
    } else {
        display.print(inCooldown ? F("SHOT!") : F("TOTAL"));
    }

    // 顶部中栏：电池电量百分比（接入电池分压后自动显示）
    if (batteryPct >= 0) {
        display.setCursor(60, 2);
        display.printf("%3d%%", batteryPct);
    }

    // 顶部右侧：静音标识 "M" 与蓝牙连接徽章 "BT"
    if (isEffectiveMuted()) {
        display.fillRect(98, 1, 11, 10, SSD1306_WHITE);
        display.setTextColor(SSD1306_BLACK);
        display.setCursor(101, 2);
        display.print(F("M"));
        display.setTextColor(SSD1306_WHITE);
    }

    if (bleService.isConnected()) {
        display.fillRect(112, 1, 16, 10, SSD1306_WHITE);
        display.setTextColor(SSD1306_BLACK);
        display.setCursor(114, 2);
        display.print(F("BT"));
        display.setTextColor(SSD1306_WHITE);
    }

    display.drawFastHLine(0, 14, OLED_WIDTH, SSD1306_WHITE);

    // 主显示区左侧：超大号箭数 (Y = 16..63)
    uint32_t mainNumber = (currentView == VIEW_GROUP) ? stats.groupArrows : stats.totalArrows;
    if (mainNumber >= 1000) {
        display.setTextSize(2);
        display.setCursor(0, 32);
    } else if (mainNumber >= 100) {
        display.setTextSize(3);
        display.setCursor(0, 28);
    } else {
        display.setTextSize(4);
        display.setCursor(2, 24);
    }
    display.print(mainNumber);

    // 主显示区右侧：三行详细指标
    display.setTextSize(1);
    if (currentView == VIEW_GROUP) {
        display.setCursor(58, 21);
        display.printf("Tot:%lu", stats.totalArrows);
        display.setCursor(58, 36);
        display.printf("Pk :%.1fG", stats.lastPeakG);
        display.setCursor(58, 51);
        display.printf("Th :%.1fG", stats.thresholdG);
    } else {
        display.setCursor(58, 21);
        display.printf("Grp:#%lu(%lu)", stats.groupIndex, stats.groupArrows);
        display.setCursor(58, 36);
        display.printf("Pk :%.1fG", stats.lastPeakG);
        display.setCursor(58, 51);
        display.printf("Nw :%.1fG", currentImpactG);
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

// ===================== 样本录制与 BLE 批量回传 =====================
int16_t clampInt16(float v) {
    if (v > 32767.0f) return 32767;
    if (v < -32767.0f) return -32767;
    return static_cast<int16_t>(lroundf(v));
}

void drawRecScreen(const char* title, const char* bigText, const char* footer = nullptr) {
    if (!oledReady || screenSleeping) return;
    display.clearDisplay();
    display.setTextColor(SSD1306_WHITE);

    display.setTextSize(1);
    display.setCursor(0, 2);
    display.print(title);
    display.drawFastHLine(0, 14, OLED_WIDTH, SSD1306_WHITE);

    display.setTextSize(3);
    int16_t x = (OLED_WIDTH - static_cast<int16_t>(strlen(bigText)) * 18) / 2;
    if (x < 2) x = 2;
    display.setCursor(x, 22);
    display.print(bigText);

    if (footer != nullptr) {
        display.setTextSize(1);
        int16_t fx = (OLED_WIDTH - static_cast<int16_t>(strlen(footer)) * 6) / 2;
        if (fx < 2) fx = 2;
        display.setCursor(fx, 53);
        display.print(footer);
    }
    display.display();
}

void sendCtrlCountdown(uint8_t remSec, uint8_t durSec) {
    uint8_t pkt[4] = { PKT_TYPE_CTRL, CTRL_EVT_COUNTDOWN, remSec, durSec };
    bleService.notifySampleBytes(pkt, sizeof(pkt));
}

void sendCtrlRecording(uint8_t durSec) {
    uint8_t pkt[3] = { PKT_TYPE_CTRL, CTRL_EVT_RECORDING, durSec };
    bleService.notifySampleBytes(pkt, sizeof(pkt));
}

void sendCtrlUploadStart(uint16_t totalFrames, uint16_t rateHz, uint16_t baseMg) {
    uint8_t pkt[8];
    pkt[0] = PKT_TYPE_CTRL;
    pkt[1] = CTRL_EVT_UPLOAD_START;
    pkt[2] = static_cast<uint8_t>(totalFrames & 0xFF);
    pkt[3] = static_cast<uint8_t>((totalFrames >> 8) & 0xFF);
    pkt[4] = static_cast<uint8_t>(rateHz & 0xFF);
    pkt[5] = static_cast<uint8_t>((rateHz >> 8) & 0xFF);
    pkt[6] = static_cast<uint8_t>(baseMg & 0xFF);
    pkt[7] = static_cast<uint8_t>((baseMg >> 8) & 0xFF);
    bleService.notifySampleBytes(pkt, sizeof(pkt));
}

void sendCtrlUploadDone(uint16_t totalFrames, uint16_t peakMg) {
    uint8_t pkt[6];
    pkt[0] = PKT_TYPE_CTRL;
    pkt[1] = CTRL_EVT_UPLOAD_DONE;
    pkt[2] = static_cast<uint8_t>(totalFrames & 0xFF);
    pkt[3] = static_cast<uint8_t>((totalFrames >> 8) & 0xFF);
    pkt[4] = static_cast<uint8_t>(peakMg & 0xFF);
    pkt[5] = static_cast<uint8_t>((peakMg >> 8) & 0xFF);
    bleService.notifySampleBytes(pkt, sizeof(pkt));
}

void sendCtrlAborted(uint8_t reason) {
    uint8_t pkt[3] = { PKT_TYPE_CTRL, CTRL_EVT_ABORTED, reason };
    bleService.notifySampleBytes(pkt, sizeof(pkt));
}

void updateRecConfig(int countdownSec, int durationSec, bool showFeedback = true) {
    if (countdownSec < MIN_REC_COUNTDOWN) countdownSec = MIN_REC_COUNTDOWN;
    if (countdownSec > MAX_REC_COUNTDOWN) countdownSec = MAX_REC_COUNTDOWN;
    if (durationSec < MIN_REC_DURATION) durationSec = MIN_REC_DURATION;
    if (durationSec > MAX_REC_DURATION) durationSec = MAX_REC_DURATION;

    stats.recCountdownSec = static_cast<uint8_t>(countdownSec);
    stats.recDurationSec  = static_cast<uint8_t>(durationSec);
    saveStats();
    syncBleStatus();

    Serial.printf("[REC] 录制参数更新: 倒计时=%us, 时长=%us\n",
                  stats.recCountdownSec, stats.recDurationSec);
    if (showFeedback && recState == REC_IDLE) {
        char buf[24];
        snprintf(buf, sizeof(buf), "REC %us/%us", stats.recCountdownSec, stats.recDurationSec);
        showToast(buf);
        updateDisplay(false);
    }
}

void enterRecordingPhase(uint32_t now) {
    recState = REC_RECORDING;
    recTargetFrames = static_cast<uint16_t>(recActiveDuration) * SAMPLE_RATE_HZ;
    if (recTargetFrames > MAX_SAMPLE_FRAMES) recTargetFrames = MAX_SAMPLE_FRAMES;
    recCapturedFrames = 0;
    recWindowPeakG = 0.0f;

    char big[16];
    snprintf(big, sizeof(big), "%us", recActiveDuration);
    drawRecScreen("RECORDING 200Hz", big, "Keep shooting...");
    buzzer.playRecStart();
    sendCtrlRecording(recActiveDuration);

    recStartMs = millis();
    recNextSampleUs = micros();
    Serial.printf("[REC] 开始 200Hz 六轴录制: 目标 %u 帧 (%us)\n",
                  recTargetFrames, recActiveDuration);
}

void startSampleRecording(uint8_t countdownSec, uint8_t durationSec) {
    if (recState != REC_IDLE) {
        Serial.println(F("[REC] 当前已在录制/回传中，忽略重复触发"));
        return;
    }
    if (!mpuReady) {
        buzzer.playError();
        showToast("NO MPU6050");
        updateDisplay(false);
        return;
    }
    if (!bleService.isConnected()) {
        buzzer.playError();
        showToast("NEED BLE!");
        updateDisplay(false);
        Serial.println(F("[REC] 拒绝录制：必须先连接手机蓝牙"));
        return;
    }

    if (countdownSec > MAX_REC_COUNTDOWN) countdownSec = MAX_REC_COUNTDOWN;
    if (durationSec < MIN_REC_DURATION) durationSec = MIN_REC_DURATION;
    if (durationSec > MAX_REC_DURATION) durationSec = MAX_REC_DURATION;

    recActiveCountdown = countdownSec;
    recActiveDuration  = durationSec;

    uint32_t now = millis();
    wakeScreen(now);

    if (recActiveCountdown == 0) {
        enterRecordingPhase(now);
    } else {
        recState = REC_COUNTDOWN;
        recCountdownRem = recActiveCountdown;

        char big[16];
        snprintf(big, sizeof(big), "%u", recCountdownRem);
        char foot[24];
        snprintf(foot, sizeof(foot), "Rec %us (Click=Stop)", recActiveDuration);
        drawRecScreen("READY COUNTDOWN", big, foot);
        buzzer.playCountdownTick();
        sendCtrlCountdown(recCountdownRem, recActiveDuration);
        // 必须在耗时的 OLED 刷新与 BLE 发送之后再记录基准时刻
        recCountdownLastMs = millis();
        Serial.printf("[REC] 开始倒计时: %us (录制 %us)\n", recCountdownRem, recActiveDuration);
    }
}

void resetShotDetector() {
    detState        = DET_IDLE;
    detBufLen       = 0;
    detPeakIdx      = 0;
    detPeakG        = 0.0f;
    detPrevValid    = false;
    detNextSampleUs = micros();
}

void abortSampleRecording(uint8_t reason) {
    if (recState == REC_IDLE) return;
    Serial.printf("[REC] 录制中止 (reason=%u)\n", reason);
    recState = REC_IDLE;
    resetShotDetector();
    if (bleService.isConnected()) {
        sendCtrlAborted(reason);
    }
    buzzer.playError();
    showToast(reason == 1 ? "BLE LOST" : "REC CANCEL");
    updateDisplay(false);
}

void updateSampleRecorder(uint32_t now) {
    if (recState == REC_IDLE) return;

    // 录制/上传全流程要求蓝牙在线
    if (!bleService.isConnected()) {
        abortSampleRecording(1);
        return;
    }

    if (recState == REC_COUNTDOWN) {
        // 使用有符号差值，防止 now < recCountdownLastMs 时 uint32_t 下溢导致倒计时瞬间走完
        if (static_cast<int32_t>(now - recCountdownLastMs) >= 1000) {
            recCountdownLastMs = now;
            if (recCountdownRem > 1) {
                recCountdownRem--;
                char big[16];
                snprintf(big, sizeof(big), "%u", recCountdownRem);
                char foot[24];
                snprintf(foot, sizeof(foot), "Rec %us (Click=Stop)", recActiveDuration);
                drawRecScreen("READY COUNTDOWN", big, foot);
                buzzer.playCountdownTick();
                sendCtrlCountdown(recCountdownRem, recActiveDuration);
            } else {
                enterRecordingPhase(now);
            }
        }
        return;
    }

    if (recState == REC_RECORDING) {
        uint32_t nowUs = micros();
        if (static_cast<int32_t>(nowUs - recNextSampleUs) >= 0) {
            recNextSampleUs += SAMPLE_PERIOD_US;
            // 若严重滞后则追平，避免连续补采失真
            if (static_cast<int32_t>(nowUs - recNextSampleUs) > static_cast<int32_t>(SAMPLE_PERIOD_US * 4)) {
                recNextSampleUs = nowUs + SAMPLE_PERIOD_US;
            }

            sensors_event_t a, g, temp;
            mpu.getEvent(&a, &g, &temp);

            float axG = a.acceleration.x / GRAVITY_MS2;
            float ayG = a.acceleration.y / GRAVITY_MS2;
            float azG = a.acceleration.z / GRAVITY_MS2;
            float totalG = sqrtf(axG * axG + ayG * ayG + azG * azG);
            float impactG = fabsf(totalG - baselineG);
            if (impactG > recWindowPeakG) {
                recWindowPeakG = impactG;
            }

            ImuSampleFrame& f = sampleBuffer[recCapturedFrames];
            uint32_t dt = millis() - recStartMs;
            f.dtMs  = (dt > 65535UL) ? 65535 : static_cast<uint16_t>(dt);
            f.axMg  = clampInt16(axG * 1000.0f);
            f.ayMg  = clampInt16(ayG * 1000.0f);
            f.azMg  = clampInt16(azG * 1000.0f);
            f.gxD10 = clampInt16(g.gyro.x * RAD_TO_DEG * 10.0f);
            f.gyD10 = clampInt16(g.gyro.y * RAD_TO_DEG * 10.0f);
            f.gzD10 = clampInt16(g.gyro.z * RAD_TO_DEG * 10.0f);
            recCapturedFrames++;

            if (recCapturedFrames >= recTargetFrames) {
                buzzer.playRecDone();
                recState = REC_UPLOADING;
                recUploadCursor = 0;
                recUploadRetries = 0;
                recLastShownPct = 255;
                recLastUploadMs = millis() + 25; // 留 25ms 给 App 处理 UPLOAD_START

                uint16_t baseMg = static_cast<uint16_t>(lroundf(baselineG * 1000.0f));
                sendCtrlUploadStart(recCapturedFrames, SAMPLE_RATE_HZ, baseMg);
                drawRecScreen("SENDING TO APP", "0%", "Do not disconnect");
                Serial.printf("[REC] 录制完成: %u 帧, 峰值 %.2fG, 开始 BLE 回传 (MTU=%u)\n",
                              recCapturedFrames, recWindowPeakG, bleService.getNegotiatedMtu());
            }
        }
        return;
    }

    if (recState == REC_UPLOADING) {
        if (static_cast<int32_t>(now - recLastUploadMs) < 0) return;

        if (recUploadCursor >= recCapturedFrames) {
            uint16_t peakMg = static_cast<uint16_t>(lroundf(recWindowPeakG * 1000.0f));
            sendCtrlUploadDone(recCapturedFrames, peakMg);
            recState = REC_IDLE;
            resetShotDetector();
            showToast("UPLOAD OK");
            updateDisplay(false);
            Serial.printf("[REC] BLE 回传完成: 共 %u 帧\n", recCapturedFrames);
            return;
        }

        uint16_t mtu = bleService.getNegotiatedMtu();
        uint16_t maxPayload = (mtu > 23) ? (mtu - 3) : 20;
        if (maxPayload > 240) maxPayload = 240;
        uint8_t framesPerPkt = static_cast<uint8_t>((maxPayload - 4) / sizeof(ImuSampleFrame));
        if (framesPerPkt < 1) framesPerPkt = 1;
        if (framesPerPkt > 14) framesPerPkt = 14;

        uint16_t remaining = recCapturedFrames - recUploadCursor;
        uint8_t count = (remaining < framesPerPkt) ? static_cast<uint8_t>(remaining) : framesPerPkt;

        uint8_t pkt[4 + 14 * sizeof(ImuSampleFrame)];
        pkt[0] = PKT_TYPE_DATA;
        pkt[1] = static_cast<uint8_t>(recUploadCursor & 0xFF);
        pkt[2] = static_cast<uint8_t>((recUploadCursor >> 8) & 0xFF);
        pkt[3] = count;
        memcpy(&pkt[4], &sampleBuffer[recUploadCursor], count * sizeof(ImuSampleFrame));

        size_t pktLen = 4 + count * sizeof(ImuSampleFrame);
        if (bleService.notifySampleBytes(pkt, pktLen)) {
            recUploadCursor += count;
            recUploadRetries = 0;
            recLastUploadMs = now + UPLOAD_PKT_INTERVAL_MS;

            uint8_t pct = static_cast<uint8_t>((static_cast<uint32_t>(recUploadCursor) * 100UL) / recCapturedFrames);
            if (recLastShownPct == 255 || pct >= recLastShownPct + 10 || pct == 100) {
                recLastShownPct = pct;
                char big[16];
                snprintf(big, sizeof(big), "%u%%", pct);
                drawRecScreen("SENDING TO APP", big, "BLE Transfer...");
            }
        } else {
            recUploadRetries++;
            recLastUploadMs = now + 20;
            if (recUploadRetries >= 15) {
                abortSampleRecording(1);
            }
        }
    }
}

// ===================== BLE 指令与连接事件 =====================
void handleBleEvents(uint32_t now) {
    if (bleService.popJustConnected()) {
        wakeScreen(now);
        buzzer.playBleConnect();
        updateDisplay(false);
    }

    String cmd;
    if (!bleService.popCommand(cmd)) return;

    wakeScreen(now);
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
    } else if (upper.startsWith("RECCFG:")) {
        String arg = upper.substring(7);
        int comma = arg.indexOf(',');
        if (comma > 0) {
            int cd = arg.substring(0, comma).toInt();
            int dur = arg.substring(comma + 1).toInt();
            updateRecConfig(cd, dur, true);
        }
    } else if (upper == "REC") {
        startSampleRecording(stats.recCountdownSec, stats.recDurationSec);
    } else if (upper.startsWith("REC:")) {
        String arg = upper.substring(4);
        int comma = arg.indexOf(',');
        if (comma > 0) {
            int cd = arg.substring(0, comma).toInt();
            int dur = arg.substring(comma + 1).toInt();
            updateRecConfig(cd, dur, false);
            startSampleRecording(stats.recCountdownSec, stats.recDurationSec);
        }
    } else if (upper == "RECSTOP") {
        abortSampleRecording(2);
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
        wakeScreen(now);
        applyMuteState();
        syncBleStatus();
        showToast(isEffectiveMuted() ? "MUTE ON" : "SOUND ON");
        Serial.printf("[SW] 物理静音开关切换: %s\n", hwMuted ? "静音" : "发声");
        if (!isEffectiveMuted()) {
            buzzer.playShot();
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
                // 息屏状态下首次按下仅唤醒屏幕，不误触发切视图
                if (screenSleeping) {
                    wakeScreen(now);
                    updateDisplay(false);
                    btnLongHandled = true; // 忽略本次松开产生的点击
                    return;
                }
                wakeScreen(now);
                btnPressStartMs = now;
                btnLongHandled = false;
            } else if (!btnLongHandled) {
                // 录制倒计时或录制过程中按一下即可取消
                if (recState == REC_COUNTDOWN || recState == REC_RECORDING) {
                    btnClickCount = 0;
                    abortSampleRecording(2);
                    return;
                }
                btnClickCount++;
                btnLastReleaseMs = now;
                if (btnClickCount >= 3) {
                    btnClickCount = 0;
                    startSampleRecording(stats.recCountdownSec, stats.recDurationSec);
                }
            }
        }
    }

    if (recState != REC_IDLE) return;

    if (btnStableState && !btnLongHandled && (now - btnPressStartMs >= BTN_LONG_PRESS_MS)) {
        btnLongHandled = true;
        btnClickCount = 0;
        resetAllStats();
    }

    if (btnClickCount > 0 && !btnStableState && (now - btnLastReleaseMs >= BTN_DOUBLE_CLICK_MS)) {
        uint8_t clicks = btnClickCount;
        btnClickCount = 0;
        if (clicks == 1) {
            toggleView();
        } else if (clicks == 2) {
            startNextGroup();
        }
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
    Serial.println(F("\n=== HiArcher 射箭统计器 v0.7 (200Hz六轴余振防摔识别+样本录制) ==="));

    pinMode(PIN_BTN, INPUT_PULLUP);
    pinMode(PIN_BOOT, INPUT_PULLUP);
    pinMode(PIN_MUTE_SW, INPUT_PULLUP);

    analogReadResolution(12);
    analogSetPinAttenuation(PIN_BAT_ADC, ADC_11db);

    hwMuted = (digitalRead(PIN_MUTE_SW) == LOW);
    hwMutedRawLast = hwMuted;

    Wire.begin(PIN_I2C_SDA, PIN_I2C_SCL);
    Wire.setClock(400000);

    scanI2C();
    loadStats();

    buzzer.begin(PIN_BUZZER, true); // 3 脚低电平触发无源蜂鸣器
    applyMuteState();
    Serial.printf("[OK] 无源蜂鸣器已就绪 (GPIO %u, 当前状态: %s)\n",
                  PIN_BUZZER, isEffectiveMuted() ? "静音" : "发声");

    sampleBattery(millis(), true);
    if (batteryPct >= 0) {
        Serial.printf("[BAT] 锂电池已接入: %.2fV (%d%%)\n", batteryVolts, batteryPct);
    } else {
        Serial.println(F("[BAT] 未检测到电池分压电路（当前为 USB 供电模式）"));
    }

    if (display.begin(SSD1306_SWITCHCAPVCC, OLED_ADDR)) {
        oledReady = true;
        Serial.println(F("[OK] OLED 0.96\" (128x64) 初始化成功"));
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
    lastActivityMs = millis();

    if (mpuReady) {
        resetShotDetector();
        Serial.printf("[CFG] 阈值: %.1fG | 满组目标: %u箭 | 息屏: %lu秒 | 检测: 200Hz六轴余振\n",
                      stats.thresholdG, stats.groupTarget, SCREEN_TIMEOUT_MS / 1000);
        updateDisplay(false);
    }
}

// ===================== 200Hz 六轴高频余振撒放识别 =====================
void confirmShot(uint32_t now, float peakG, float ringPa, float ringPg, float paNorm) {
    wakeScreen(now);
    stats.groupArrows++;
    stats.totalArrows++;
    stats.lastPeakG = peakG;
    lastShotMs = now;

    saveStats();
    syncBleStatus();

    if (stats.groupTarget > 0 && stats.groupArrows == stats.groupTarget) {
        buzzer.playGroupFull();
        Serial.printf("[SHOT] 第%lu组已满(%lu/%u箭)! 总计:%lu | pk=%.2fG pa=%.2f pg=%.0f norm=%.2f\n",
                      stats.groupIndex, stats.groupArrows, stats.groupTarget,
                      stats.totalArrows, peakG, ringPa, ringPg, paNorm);
    } else {
        buzzer.playShot();
        Serial.printf("[SHOT] 第%lu组第%lu箭 (总计:%lu) | pk=%.2fG pa=%.2f pg=%.0f norm=%.2f\n",
                      stats.groupIndex, stats.groupArrows, stats.totalArrows,
                      peakG, ringPa, ringPg, paNorm);
    }

    updateDisplay(true);
    lastDisplayMs = now;
}

void stepShotDetector(uint32_t now) {
    uint32_t nowUs = micros();
    if (static_cast<int32_t>(nowUs - detNextSampleUs) < 0) {
        return;
    }
    detNextSampleUs += SAMPLE_PERIOD_US;
    // 若因 OLED 刷新等导致节拍滞后超过 2 帧，则追平避免连续背靠背采样失真
    if (static_cast<int32_t>(nowUs - detNextSampleUs) > static_cast<int32_t>(SAMPLE_PERIOD_US * 2)) {
        detNextSampleUs = nowUs + SAMPLE_PERIOD_US;
    }

    sensors_event_t a, g, temp;
    mpu.getEvent(&a, &g, &temp);

    float ax = a.acceleration.x / GRAVITY_MS2;
    float ay = a.acceleration.y / GRAVITY_MS2;
    float az = a.acceleration.z / GRAVITY_MS2;
    float gx = g.gyro.x * RAD_TO_DEG;
    float gy = g.gyro.y * RAD_TO_DEG;
    float gz = g.gyro.z * RAD_TO_DEG;

    float totalG = sqrtf(ax * ax + ay * ay + az * az);
    float imp = fabsf(totalG - baselineG);
    currentImpactG = imp;

    float da = 0.0f;
    float dg = 0.0f;
    if (detPrevValid) {
        float dax = ax - detPrevAx;
        float day = ay - detPrevAy;
        float daz = az - detPrevAz;
        da = sqrtf(dax * dax + day * day + daz * daz);

        float dgx = gx - detPrevGx;
        float dgy = gy - detPrevGy;
        float dgz = gz - detPrevGz;
        dg = sqrtf(dgx * dgx + dgy * dgy + dgz * dgz);
    } else {
        detPrevValid = true;
    }
    detPrevAx = ax; detPrevAy = ay; detPrevAz = az;
    detPrevGx = gx; detPrevGy = gy; detPrevGz = gz;

    bool inCooldown = (lastShotMs != 0) && (now - lastShotMs < SHOT_COOLDOWN_MS);
    if (inCooldown) {
        detState = DET_IDLE;
        detBufLen = 0;
        return;
    }

    // 进入捕获门槛：默认 3.5G，随 TH 下调自动放宽（最低 1.5G）
    float entryTh = stats.thresholdG * 0.6f;
    if (entryTh > 3.5f) entryTh = 3.5f;
    if (entryTh < 1.5f) entryTh = 1.5f;

    if (detState == DET_IDLE) {
        if (imp >= entryTh) {
            detState = DET_CAPTURING;
            detBufImp[0] = imp;
            detBufDa[0]  = da;
            detBufDg[0]  = dg;
            detBufLen    = 1;
            detPeakIdx   = 0;
            detPeakG     = imp;
        } else if (imp < 0.35f) {
            baselineG = baselineG * 0.98f + totalG * 0.02f;
        }
        return;
    }

    // DET_CAPTURING：记录主峰后 150ms 余振窗口（期间暂缓 OLED 刷新保证 200Hz 零丢帧）
    uint8_t curIdx = detBufLen;
    if (curIdx < DET_BUF_CAPACITY) {
        detBufImp[curIdx] = imp;
        detBufDa[curIdx]  = da;
        detBufDg[curIdx]  = dg;
        detBufLen++;
    }

    if (curIdx <= DET_PEAK_SEARCH_FRAMES && imp > detPeakG) {
        detPeakG   = imp;
        detPeakIdx = curIdx;
    }

    if (curIdx >= static_cast<uint8_t>(detPeakIdx + DET_RING_END_OFFSET) || detBufLen >= DET_BUF_CAPACITY) {
        uint8_t s0 = detPeakIdx + DET_RING_START_OFFSET;
        uint8_t s1 = detPeakIdx + DET_RING_END_OFFSET + 1;
        if (s1 > detBufLen) s1 = detBufLen;

        float sumPa = 0.0f;
        float sumPg = 0.0f;
        uint8_t count = (s1 > s0) ? static_cast<uint8_t>(s1 - s0) : 0;
        for (uint8_t k = s0; k < s1; k++) {
            sumPa += detBufImp[k] * detBufDa[k];
            sumPg += detBufImp[k] * detBufDg[k];
        }
        float ringPa = (count > 0) ? (sumPa / count) : 0.0f;
        float ringPg = (count > 0) ? (sumPg / count) : 0.0f;
        float paNorm = ringPa / (detPeakG > 0.1f ? detPeakG : 0.1f);

        // App 阈值联动缩放：TH >= 6G 时保持 1.0 强抗摔；TH < 6G 时线性温和放宽适配轻磅弓
        float sc = stats.thresholdG / DET_REF_THRESHOLD_G;
        if (sc > 1.0f) sc = 1.0f;
        if (sc < DET_MIN_SCALE) sc = DET_MIN_SCALE;

        float thPa = DET_BASE_RING_PA * sc;
        float thPg = DET_BASE_RING_PG * sc;

        bool passed = (detPeakG >= stats.thresholdG) &&
                      (ringPa   >= thPa) &&
                      (ringPg   >= thPg) &&
                      (paNorm   >= DET_MIN_PA_NORM);

        float finalPeak = detPeakG;
        detState  = DET_IDLE;
        detBufLen = 0;

        if (passed) {
            confirmShot(now, finalPeak, ringPa, ringPg, paNorm);
        } else {
            // 干扰拦截：不锁冷却，防止搭箭轻碰误吃紧随其后的真撒放
            Serial.printf("[DROP] 干扰已过滤 | pk=%.2fG(>=%.1f) pa=%.2f(>=%.2f) pg=%.0f(>=%.0f) norm=%.2f(>=%.2f)\n",
                          finalPeak, stats.thresholdG, ringPa, thPa, ringPg, thPg, paNorm, DET_MIN_PA_NORM);
        }
    }
}

void loop() {
    uint32_t now = millis();

    buzzer.update(now);
    handleBleEvents(now);
    handleButton(now);

    if (recState != REC_IDLE) {
        updateSampleRecorder(millis());
        // 录制阶段 200Hz 紧循环不加 delay，避免采样抖动；其余阶段轻微让步
        if (recState != REC_RECORDING) {
            delay(2);
        }
        return;
    }

    if (Serial.available()) {
        char c = Serial.read();
        wakeScreen(now);
        if (c == 'r' || c == 'R') resetAllStats();
        else if (c == 'n' || c == 'N') startNextGroup();
        else if (c == 'v' || c == 'V') toggleView();
    }

    handleMuteSwitch(now);
    checkScreenSleep(now);

    if (!mpuReady) {
        if (now - lastBatSampleMs >= BAT_SAMPLE_MS) {
            lastBatSampleMs = now;
            sampleBattery(now, false);
        }
        delay(20);
        return;
    }

    stepShotDetector(now);

    // 捕获余振窗口（155~200ms）期间暂缓耗时的 OLED 刷新与 ADC 采样，确保 200Hz 零丢帧
    if (detState == DET_CAPTURING) {
        return;
    }

    if (now - lastBatSampleMs >= BAT_SAMPLE_MS) {
        lastBatSampleMs = now;
        sampleBattery(now, false);
    }

    if (now - lastDisplayMs >= DISPLAY_INTERVAL_MS) {
        lastDisplayMs = now;
        bool inCooldown = (lastShotMs != 0) && (now - lastShotMs < SHOT_COOLDOWN_MS);
        updateDisplay(inCooldown);
    }

    delay(1);
}
