# HiArcher 智能射箭统计器

基于 **ESP32 + MPU6050 + 0.91" OLED** 打造的弓身挂载式智能射箭统计器，配套 **Android 原生应用（Kotlin + Jetpack Compose）**，通过 BLE 低功耗蓝牙实现实时计数同步、参数远程调节与训练历史管理。

---

## 功能特性

- **硬件端（`firmware/`）**
  - **全向撒放识别**：MPU6050 配置 `±16G` 量程 + 开机零偏校准 + 自适应静态基线跟踪，不挑安装角度。
  - **OLED 实时显示**：0.91" SSD1306（128×32）支持分组/总计双视图、冲击峰值与电量显示，闲置 3 分钟自动息屏省电。
  - **单键三操作**：微动按键支持单击切视图、双击开启下一组、长按 1.5s 全部清零，所有数据写入 ESP32 NVS 掉电保存。
  - **声光与电量管理**：无源蜂鸣器多音调提示（撒放/换组/满组双响/清零/低电）+ 物理静音拨动开关；`100kΩ×2` 电池分压实时监测锂电池电量。
  - **BLE 低功耗通信**：基于 `NimBLE-Arduino`，设备广播名 `HiArcher`。

- **Android 原生端（`android/`）**
  - **极简纯命令行构建**：零 Android Studio 依赖，基于 Kotlin + Jetpack Compose + Material 3。
  - **实时看板**：一键扫描连接 `HiArcher`，实时显示本组箭数、满组进度条、累计总箭数、最近/最高冲击峰值与设备电量。
  - **远程控制与参数同步**：支持下一组（`NEXT`）、清零（`RESET`）、触发阈值滑块（`1.0G ~ 15.0G`）、满组提醒目标（关闭/3/6/12 箭）与静音开关。
  - **训练历史**：本地持久化保存每次训练记录（箭数、组数、最高峰值）并汇总生涯统计。

---

## 目录结构

```text
HiArcher/
├── AGENTS.md                       # 项目硬件配置、里程碑与 Agent 协作记忆档案
├── README.md                       # 本说明文档
├── docs/
│   ├── ble-protocol.md             # ESP32 与 Android 端共用的 BLE 通信协议
│   ├── wiring.md                   # 完整硬件接线图（含电源方案与引脚表）
│   ├── hiarcher-7x9cm.perfboard.json
│   └── hiarcher-schematic-easyeda.json
├── firmware/                       # ESP32 PlatformIO 固件工程
│   ├── platformio.ini
│   └── src/
│       ├── main.cpp                # 主循环、MPU6050 识别、OLED 显示、电量与按键
│       ├── ble_service.h           # NimBLE 服务与指令解析
│       └── buzzer.h                # 非阻塞 PWM 多音调蜂鸣器驱动
└── android/                        # Android 原生客户端（Kotlin + Jetpack Compose）
    ├── gradlew.bat / build.gradle.kts / settings.gradle.kts
    └── app/src/main/
        ├── AndroidManifest.xml
        └── java/com/hiarcher/app/
            ├── MainActivity.kt     # 实时计数看板与训练历史双 Tab UI
            ├── BleManager.kt       # 原生 BLE 扫描、MTU 协商、Notify 与指令下发
            └── SessionStorage.kt   # 本地训练历史持久化
```

---

## 快速构建与部署

### 1. ESP32 固件编译与烧录（PlatformIO）
> ⚠️ 接入锂电池供电方案后，**通过 USB 烧录固件时务必关闭硬件总电源开关**。

```powershell
pio run -d firmware -t upload
```

### 2. Android 原生 APK 编译与真机安装（纯命令行，无需 Android Studio）

前置轻量环境：JDK 17 + Android Command-line Tools（`platform-tools`、`platforms;android-34`、`build-tools;34.0.0`），并在 `android/local.properties` 中配置 `sdk.dir`。

```powershell
# 编译 Debug APK
cd android
.\gradlew.bat assembleDebug

# 手机开启 USB 调试（或无线调试）后一键安装并启动
adb install -r app\build\outputs\apk\debug\app-debug.apk
adb shell am start -n com.hiarcher.app/.MainActivity
```

---

## 相关文档

- [BLE 通信协议文档](docs/ble-protocol.md)
- [硬件接线与电源方案](docs/wiring.md)
- [项目开发档案](AGENTS.md)
