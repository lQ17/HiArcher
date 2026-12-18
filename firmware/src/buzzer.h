#pragma once

#include <Arduino.h>

struct ToneStep {
    uint16_t freq;
    uint16_t durationMs;
};

class PassiveBuzzer {
public:
    void begin(uint8_t pin, bool activeLow = true) {
        pin_ = pin;
        activeLow_ = activeLow;
        ready_ = true;
        setIdleOutput();
    }

    void setMuted(bool muted) {
        muted_ = muted;
        if (muted_) {
            stop();
        }
    }

    bool isMuted() const {
        return muted_;
    }

    void stop() {
        stepCount_ = 0;
        stepIndex_ = 0;
        playing_ = false;
        if (ready_) {
            setIdleOutput();
        }
    }

    void update(uint32_t now) {
        if (!ready_ || !playing_) return;
        if (now - stepStartMs_ >= steps_[stepIndex_].durationMs) {
            stepIndex_++;
            if (stepIndex_ >= stepCount_) {
                stop();
            } else {
                stepStartMs_ = now;
                applyFreq(steps_[stepIndex_].freq);
            }
        }
    }

    // 每射一箭：清脆单短鸣
    void playShot() {
        const ToneStep seq[] = {{2700, 60}};
        playSequence(seq, 1);
    }

    // 满组最后一箭：上升双音
    void playGroupFull() {
        const ToneStep seq[] = {{2400, 70}, {0, 45}, {3200, 120}};
        playSequence(seq, 3);
    }

    // 开启下一组：轻快双短音
    void playNextGroup() {
        const ToneStep seq[] = {{2000, 45}, {0, 35}, {2600, 55}};
        playSequence(seq, 3);
    }

    // 清零完成：低沉确认长鸣
    void playReset() {
        const ToneStep seq[] = {{1500, 220}};
        playSequence(seq, 1);
    }

    // 蓝牙连接成功：悦耳提示音
    void playBleConnect() {
        const ToneStep seq[] = {{2200, 50}, {0, 35}, {3000, 75}};
        playSequence(seq, 3);
    }

    // 低电量提醒：三连短鸣
    void playLowBattery() {
        const ToneStep seq[] = {{1800, 60}, {0, 60}, {1800, 60}, {0, 60}};
        playSequence(seq, 4);
    }

    // 录制倒计时滴声
    void playCountdownTick() {
        const ToneStep seq[] = {{2200, 35}};
        playSequence(seq, 1);
    }

    // 开始录制：高音上升双鸣
    void playRecStart() {
        const ToneStep seq[] = {{2800, 50}, {0, 30}, {3400, 90}};
        playSequence(seq, 3);
    }

    // 录制完成：清脆长鸣
    void playRecDone() {
        const ToneStep seq[] = {{3000, 240}};
        playSequence(seq, 1);
    }

    // 错误/未连蓝牙：低沉双音
    void playError() {
        const ToneStep seq[] = {{900, 80}, {0, 40}, {700, 120}};
        playSequence(seq, 3);
    }

private:
    void setIdleOutput() {
        if (pwmAttached_) {
            ledcDetach(pin_);
            pwmAttached_ = false;
        }
        pinMode(pin_, OUTPUT);
        // 低电平触发模块空闲时输出 HIGH 彻底关断；高电平触发输出 LOW
        digitalWrite(pin_, activeLow_ ? HIGH : LOW);
    }

    void applyFreq(uint16_t freq) {
        if (freq == 0) {
            setIdleOutput();
            return;
        }
        if (!pwmAttached_) {
            ledcAttach(pin_, freq, 8);
            pwmAttached_ = true;
        }
        ledcWriteTone(pin_, freq);
    }

    void playSequence(const ToneStep* seq, uint8_t count) {
        if (!ready_ || muted_ || count == 0 || count > MAX_STEPS) return;
        for (uint8_t i = 0; i < count; i++) {
            steps_[i] = seq[i];
        }
        stepCount_ = count;
        stepIndex_ = 0;
        stepStartMs_ = millis();
        playing_ = true;
        applyFreq(steps_[0].freq);
    }

    static constexpr uint8_t MAX_STEPS = 4;

    uint8_t  pin_         = 18;
    bool     activeLow_   = true;
    bool     ready_       = false;
    bool     pwmAttached_ = false;
    bool     muted_       = false;
    bool     playing_     = false;
    ToneStep steps_[MAX_STEPS] = {};
    uint8_t  stepCount_   = 0;
    uint8_t  stepIndex_   = 0;
    uint32_t stepStartMs_ = 0;
};
