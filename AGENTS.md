# HiArcher 项目 Agent 记忆档案

> 本文件用于跨会话持久化记录 HiArcher 射箭统计器项目的硬件配置、工程结构、核心设计决策、当前进度与待办事项。每次完成重要里程碑后请同步更新。

---

## 1. 项目目标
基于 ESP32 制作一个**安装在弓身预留螺丝孔上**的智能射箭统计器：
- 通过 **MPU6050 加速度计**自动识别撒放震动计数；
- 通过 **0.91" OLED** 实时显示本组/总计箭数与峰值；
- 通过**单个微动按键**完成切视图、换组、清零；
- 通过 **BLE 低功耗蓝牙**与 **Android 原生应用**连接，同步射箭数据并支持手机远程调节识别阈值；
- 最终接入锂电池与充电模块，焊接到洞洞板并固定在弓身上。

---

## 2. 硬件清单与接线表（面包板验证阶段）

- **主控板**：ESP32-CP2102（ESP32-WROOM-32 DevKit，`board = esp32dev`）
- **显示屏**：0.96 英寸 OLED（SSD1306，128×64，I2C 地址 `0x3C`）
- **传感器**：MPU6050 六轴模块（I2C 地址 `0x68`，量程配置为 `±16G`、滤波 `94Hz`）
- **按键**：1 个微动按键（预留兼容板载 `BOOT` 键 `GPIO 0`）
- **蜂鸣器与静音开关**：1 个无源蜂鸣器（低电平触发，PWM 驱动多音调音效）+ 1 个三引脚拨动开关（物理静音）
- **电源方案**：聚合物锂电池 3.7V 1000mAh（503450）+ TP4056（1A 带保护，Type-C）+ 总电源拨动开关 + DC-DC 自动升降压 3.3V（S08）+ `100kΩ×2` 电量分压电阻
- **待成品化**：焊接至洞洞板并固定到弓身预留螺丝孔

| ESP32 引脚 | 连接外设 | 说明 |
| :--- | :--- | :--- |
| `3V3` | S08 `OUT+` + OLED/MPU6050/蜂鸣器 `VCC` | 统一 3.3V 供电（插 USB 烧录时务必关闭总电源开关） |
| `GND` | S08 `OUT-` + 外设/按键/开关/分压电阻下端 | 共地 |
| `GPIO 21` (`D21`) | OLED `SDA` + MPU6050 `SDA` | I2C 数据线（400kHz） |
| `GPIO 22` (`D22`) | OLED `SCL` + MPU6050 `SCL` | I2C 时钟线（400kHz） |
| `GPIO 4` (`D4`) | 微动按键另一脚 | 内部上拉 `INPUT_PULLUP`，低电平触发 |
| `GPIO 18` (`D18`) | 无源蜂鸣器信号脚 (`I/O`) | 低电平触发，LEDC PWM 驱动，空闲拉高关断 |
| `GPIO 19` (`D19`) | 静音拨动开关中间脚 (`COM`) | 内部上拉，拨至 GND 侧为物理静音 |
| `GPIO 34` (`D34`) | `100kΩ×2` 电池分压中点 | ADC 采样（位于总开关后端），实时换算 0~100% 电量 |

---

## 3. 开发环境信息
- **操作系统**：Windows
- **PlatformIO Core**：6.2.0，路径 `C:\Users\yqx\.platformio\penv\Scripts\pio.exe`
- **当前串口**：`COM6`（Silicon Labs CP210x USB to UART Bridge）
- **固件编译烧录命令**：`& "$env:USERPROFILE\.platformio\penv\Scripts\pio.exe" run -d d:\HiArcher\firmware -t upload`
- **Android 轻量命令行环境（零 Android Studio）**：
  - `JAVA_HOME`：`C:\Program Files\Microsoft\jdk-17.0.21.103-hotspot`
  - `ANDROID_HOME`：`D:\Android\Sdk`（仅含 `cmdline-tools`、`platform-tools`、`platforms;android-34`、`build-tools;34.0.0`）
  - `GRADLE_USER_HOME`：`D:\Android\gradle`
  - **APK 编译命令**：`cd d:\HiArcher\android; .\gradlew.bat assembleDebug`
  - **真机安装启动命令**：`adb install -r d:\HiArcher\android\app\build\outputs\apk\debug\app-debug.apk && adb shell am start -n com.hiarcher.app/.MainActivity`

---

## 4. 目录结构
```text
d:\HiArcher\
├── AGENTS.md               # 本文件（项目记忆档案）
├── README.md               # 项目总览与构建部署说明
├── docs\
│   ├── ble-protocol.md     # ESP32 与 Android 端共用的 BLE 通信协议
│   └── wiring.md           # 完整硬件接线图（Mermaid连线图 + 引脚表 + 注意事项）
├── firmware\               # ESP32 PlatformIO 固件工程
│   ├── platformio.ini
│   └── src\
│       ├── main.cpp
│       ├── ble_service.h
│       └── buzzer.h
├── tools\                  # 离线数据分析与算法评测脚本
│   └── analyze_samples.py  # 200Hz 六轴样本解析与固件 v0.7 1:1 离线流式回放评测
└── android\                # 安卓原生应用（Kotlin + Jetpack Compose，纯命令行 Gradle 构建）
    ├── gradlew.bat / build.gradle.kts / settings.gradle.kts
    └── app\src\main\java\com\hiarcher\app\
        ├── MainActivity.kt     # Material 3 实时计数看板、六轴样本采集打标与训练历史三 Tab UI
        ├── BleManager.kt       # 原生 BLE 扫描、MTU 247 协商、状态 Notify、指令下发与六轴二进制样本接收
        ├── SessionStorage.kt   # SharedPreferences 本地训练历史持久化
        └── SampleStorage.kt    # 六轴样本 CSV 持久化存储、正/负样本索引管理与一键打包 ZIP 导出
```

---

## 5. 关键设计与已解决的问题
1. **±16G 量程与全向检测**：弓身撒放瞬时冲击大，MPU6050 必须设为 `±16G`；采用三轴合成加速度减静态基线 `|sqrt(ax²+ay²+az²) - baselineG|`，不挑安装角度。
2. **静止 0.1G 零偏消除**：实测该块 MPU6050 在 ±16G 下静止合加速度约 `0.92G~0.93G`。通过「开机 0.5s 采样校准 + 非触发状态缓慢滑动平均跟踪基线」彻底消除静止及换角度后的残差。
3. **单按键四操作**：单击切视图（分组/总计）、双击开启下一组、三击触发六轴样本录制（需已连接蓝牙；录制中单击可取消）、长按 1.5s 全部清零。
4. **NVS 掉电保存**：使用 ESP32 `Preferences`（命名空间 `"hiarcher"`）持久化 `algoVer`、`total`、`grpIdx`、`grpCnt`、`thresh`、`grpTgt`、`mute`、`recCd`、`recDur`；v0.7 升级时自动将旧默认 `2.5G` 一次性迁移至 `6.0G`。
5. **BLE 选型**：使用 `NimBLE-Arduino` 替代 Bluedroid 以大幅节省内存与功耗；MTU 协商至 `247` 支持 200Hz 六轴样本批量回传；协议见 `docs/ble-protocol.md`。
6. **v0.7 200Hz 六轴高频余振识别算法**：基于 54 条真弓实测样本（30 正 + 24 负）标定，正常监测改为 `micros()` 固定 200Hz 节拍，结合主峰冲击（默认 `6.0G`）+ 主峰后 50~150ms 加速度/陀螺仪高频余振功率（`ring_pa ≥ 5.2`、`ring_pg ≥ 135`）+ 归一化防重摔底线（`ring_pa/peak_g ≥ 0.50`），100% 安装角度无关，离线流式回放 30/30 零漏报、0/24 零误报（完全拦截 10~15G 摔弓）。

---

## 6. 当前进度与下一步计划
- [x] 阶段 1：PlatformIO 工程搭建，OLED + MPU6050 面包板联调通过
- [x] 阶段 2：开机零偏校准 + 自适应基线跟踪，静止 `Nw` 归零
- [x] 阶段 3：微动按键（单击/双击/长按）+ 分组/总计双视图 + NVS 掉电保存
- [x] 阶段 4：Monorepo 目录重构 + 协议文档 + Agent 记忆档案 + ESP32 BLE 蓝牙服务
- [x] 阶段 5：微信小程序端 MVP 搭建完成（扫描连接 `HiArcher`、实时同步、历史记录、远程调阈值）
- [x] 阶段 5.5：接入无源蜂鸣器（低电平触发、非阻塞多音调）、三引脚拨动开关物理静音、满组双响提醒与小程序联动
- [x] 阶段 5.8：电源方案定型（TP4056 + 1000mAh + 总开关 + S08 3.3V），固件 v0.5 新增 100kΩ×2 电量检测、低电提醒与 3 分钟自动息屏省电
- [x] 阶段 5.9：搭建零 Android Studio 的纯命令行 Android 原生环境（JDK 17 + cmdline-tools + Gradle 8.7，总计 1.47GB 全在 D 盘），完成 Kotlin + Jetpack Compose 原生版 MVP 并通过 ADB 真机安装启动
- [x] 阶段 5.10：固件 v0.6 + Android App 新增「200Hz 六轴样本采集」功能（按键三击 / App 触发、可调倒计时与录制时长、RAM 缓冲录完直传 BLE、现场打标正/负样本与备注、一键导出 CSV/ZIP）
- [x] 阶段 5.11：基于 54 条真弓六轴样本完成特征分析与算法标定，固件升级至 v0.7（200Hz 六轴高频余振识别 + 防摔弓 + 旧阈值自动迁升 6.0G，离线流式回放双 100%，编译通过待烧录实测），归档 `tools/analyze_samples.py`
- [ ] 阶段 6：烧录 v0.7 固件真弓复测 + 洞洞板焊接与最终固定装弓
