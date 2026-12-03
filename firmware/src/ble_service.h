#pragma once

#include <Arduino.h>
#include <NimBLEDevice.h>

// 与 docs/ble-protocol.md 保持严格一致
constexpr const char* BLE_DEVICE_NAME  = "HiArcher";
constexpr const char* BLE_SERVICE_UUID = "4fafc201-1fb5-459e-8fcc-c5c9c331914b";
constexpr const char* BLE_STATUS_UUID  = "beb5483e-36e1-4688-b7f5-ea07361b26a8";
constexpr const char* BLE_CMD_UUID     = "1c95d5e3-d8f7-413a-bf3d-7a2e5d7be87e";

class ArcherBleService {
public:
    void begin() {
        NimBLEDevice::init(BLE_DEVICE_NAME);
        NimBLEDevice::setMTU(128);
        NimBLEDevice::setPower(ESP_PWR_LVL_P6);

        pServer_ = NimBLEDevice::createServer();
        pServer_->setCallbacks(&serverCb_);

        NimBLEService* pService = pServer_->createService(BLE_SERVICE_UUID);

        pStatusChar_ = pService->createCharacteristic(
            BLE_STATUS_UUID,
            NIMBLE_PROPERTY::READ | NIMBLE_PROPERTY::NOTIFY
        );
        pStatusChar_->setValue("0,1,0,0.0,2.5,6,0,-1");

        pCmdChar_ = pService->createCharacteristic(
            BLE_CMD_UUID,
            NIMBLE_PROPERTY::WRITE | NIMBLE_PROPERTY::WRITE_NR
        );
        pCmdChar_->setCallbacks(&cmdCb_);

        pServer_->start();

        NimBLEAdvertising* pAdv = NimBLEDevice::getAdvertising();
        pAdv->setName(BLE_DEVICE_NAME);
        pAdv->addServiceUUID(BLE_SERVICE_UUID);
        pAdv->enableScanResponse(true);
        pAdv->start();

        Serial.printf("[BLE] 广播已启动: %s (UUID: %s)\n", BLE_DEVICE_NAME, BLE_SERVICE_UUID);
    }

    bool isConnected() const {
        return connected_;
    }

    // 主循环安全消费“刚刚连上蓝牙”的事件，用于播放提示音
    bool popJustConnected() {
        if (!justConnected_) return false;
        justConnected_ = false;
        return true;
    }

    void publishStatus(uint32_t total, uint32_t groupIdx, uint32_t groupArrows,
                       float lastPeakG, float thresholdG,
                       uint8_t groupTarget, bool muted, int8_t batteryPct) {
        if (!pStatusChar_) return;
        // 紧凑格式 "t,g,ga,pk,th,gt,m,b" (b=-1 表示 USB 供电未接电池分压)
        char payload[48];
        snprintf(payload, sizeof(payload),
                 "%lu,%lu,%lu,%.1f,%.1f,%u,%u,%d",
                 total, groupIdx, groupArrows, lastPeakG, thresholdG,
                 groupTarget, muted ? 1 : 0, batteryPct);
        pStatusChar_->setValue(payload);
        if (connected_) {
            pStatusChar_->notify();
        }
    }

    bool popCommand(String& outCmd) {
        if (!hasPendingCmd_) return false;
        noInterrupts();
        outCmd = pendingCmd_;
        pendingCmd_ = "";
        hasPendingCmd_ = false;
        interrupts();
        outCmd.trim();
        return outCmd.length() > 0;
    }

private:
    class ServerCallbacks : public NimBLEServerCallbacks {
    public:
        explicit ServerCallbacks(ArcherBleService& owner) : owner_(owner) {}
        void onConnect(NimBLEServer* pServer, NimBLEConnInfo& connInfo) override {
            owner_.connected_ = true;
            owner_.justConnected_ = true;
            Serial.printf("[BLE] 设备已连接: %s\n", connInfo.getAddress().toString().c_str());
        }
        void onDisconnect(NimBLEServer* pServer, NimBLEConnInfo& connInfo, int reason) override {
            owner_.connected_ = false;
            Serial.printf("[BLE] 设备已断开 (reason=%d)，重新开始广播\n", reason);
            NimBLEDevice::startAdvertising();
        }
    private:
        ArcherBleService& owner_;
    };

    class CmdCallbacks : public NimBLECharacteristicCallbacks {
    public:
        explicit CmdCallbacks(ArcherBleService& owner) : owner_(owner) {}
        void onWrite(NimBLECharacteristic* pCharacteristic, NimBLEConnInfo& connInfo) override {
            std::string val = pCharacteristic->getValue();
            if (!val.empty()) {
                owner_.pendingCmd_ = String(val.c_str());
                owner_.hasPendingCmd_ = true;
            }
        }
    private:
        ArcherBleService& owner_;
    };

    NimBLEServer*         pServer_     = nullptr;
    NimBLECharacteristic* pStatusChar_ = nullptr;
    NimBLECharacteristic* pCmdChar_    = nullptr;

    volatile bool connected_     = false;
    volatile bool justConnected_ = false;
    volatile bool hasPendingCmd_ = false;
    String        pendingCmd_    = "";

    ServerCallbacks serverCb_{*this};
    CmdCallbacks    cmdCb_{*this};
};
