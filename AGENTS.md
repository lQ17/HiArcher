# HiArcher 项目 Agent 记忆档案

> 本文件用于跨会话持久化记录 HiArcher 射箭统计器项目的硬件配置、工程结构、核心设计决策、当前进度与待办事项。每次完成重要里程碑后请同步更新。

---

## 1. 项目目标
基于 ESP32 制作一个**安装在弓身预留螺丝孔上**的智能射箭统计器：
- 通过 **MPU6050 加速度计**自动识别撒放震动计数；
- 通过 **0.91" OLED** 实时显示本组/总计箭数与峰值；
- 通过**单个微动按键**完成切视图、换组、清零；
- 通过 **BLE 低功耗蓝牙**与**微信小程序**连接，同步射箭数据并支持手机远程调节识别阈值；
- 最终接入锂电池与充电模块，焊接到洞洞板并固定在弓身上。

---

## 2. 硬件清单与接线表（面包板验证阶段）

- **主控板**：ESP32-CP2102（ESP32-WROOM-32 DevKit，`board = esp32dev`）
- **显示屏**：0.91 英寸 OLED（SSD1306，128×32，I2C 地址 `0x3C`）
- **传感器**：MPU6050 六轴模块（I2C 地址 `0x68`，量程配置为 `±16G`、滤波 `94Hz`）
- **按键**：1 个微动按键（预留兼容板载 `BOOT` 键 `GPIO 0`）
- **蜂鸣器与静音开关**：1 个无源蜂鸣器（PWM 驱动多音调音效）+ 1 个三引脚拨动开关（物理静音）
- **待接入硬件（后期成品化）**：锂电池、充电模块、洞洞板

| ESP32 引脚 | 连接外设 | 说明 |
| :--- | :--- | :--- |
| `3V3` | OLED `VCC` + MPU6050 `VCC` | 统一 3.3V 供电，电平安全匹配 |
| `GND` | OLED/MPU6050/按键/蜂鸣器/拨动开关一侧 | 共地 |
| `GPIO 21` (`D21`) | OLED `SDA` + MPU6050 `SDA` | I2C 数据线（400kHz） |
| `GPIO 22` (`D22`) | OLED `SCL` + MPU6050 `SCL` | I2C 时钟线（400kHz） |
| `GPIO 4` (`D4`) | 微动按键另一脚 | 内部上拉 `INPUT_PULLUP`，低电平触发 |
| `GPIO 18` (`D18`) | 无源蜂鸣器信号脚 (`+`) | LEDC PWM 驱动，非阻塞多音调提示 |
| `GPIO 19` (`D19`) | 三引脚拨动开关中间脚 (COM) | 内部上拉，拨至 GND 侧为物理静音 |

---

## 3. 开发环境信息
- **操作系统**：Windows
- **PlatformIO Core**：6.2.0，路径 `C:\Users\yqx\.platformio\penv\Scripts\pio.exe`
- **当前串口**：`COM6`（Silicon Labs CP210x USB to UART Bridge）
- **编译烧录命令**：`& "$env:USERPROFILE\.platformio\penv\Scripts\pio.exe" run -d d:\HiArcher\firmware -t upload`

---

## 4. 目录结构
```text
d:\HiArcher\
├── AGENTS.md               # 本文件（项目记忆档案）
├── docs\
│   ├── ble-protocol.md     # ESP32 与微信小程序共用的 BLE 通信协议
│   └── wiring.md           # 完整硬件接线图（Mermaid连线图 + 引脚表 + 注意事项）
├── firmware\               # ESP32 PlatformIO 固件工程
│   ├── platformio.ini
│   └── src\
│       ├── main.cpp
│       └── ble_service.h
└── miniprogram\            # 原生微信小程序项目（微信开发者工具直接打开此目录）
    ├── project.config.json
    ├── app.json / app.js / app.wxss
    ├── utils\
    │   ├── ble.js          # 微信 BLE 状态机封装（兼容 iOS/Android）
    │   └── storage.js      # 本地训练历史持久化
    └── pages\
        ├── index\          # 实时计数看板、下一组/清零/保存、远程调阈值
        └── history\        # 训练历史记录与生涯累计统计
```

---

## 5. 关键设计与已解决的问题
1. **±16G 量程与全向检测**：弓身撒放瞬时冲击大，MPU6050 必须设为 `±16G`；采用三轴合成加速度减静态基线 `|sqrt(ax²+ay²+az²) - baselineG|`，不挑安装角度。
2. **静止 0.1G 零偏消除**：实测该块 MPU6050 在 ±16G 下静止合加速度约 `0.92G~0.93G`。通过「开机 0.5s 采样校准 + 非触发状态缓慢滑动平均跟踪基线」彻底消除静止及换角度后的残差。
3. **单按键三操作**：单击切视图（分组/总计）、双击开启下一组、长按 1.5s 全部清零。
4. **NVS 掉电保存**：使用 ESP32 `Preferences`（命名空间 `"hiarcher"`）持久化 `total`、`grpIdx`、`grpCnt`、`thresh`。
5. **BLE 选型**：使用 `NimBLE-Arduino` 替代 Bluedroid 以大幅节省内存与功耗；协议见 `docs/ble-protocol.md`。

---

## 6. 当前进度与下一步计划
- [x] 阶段 1：PlatformIO 工程搭建，OLED + MPU6050 面包板联调通过
- [x] 阶段 2：开机零偏校准 + 自适应基线跟踪，静止 `Nw` 归零
- [x] 阶段 3：微动按键（单击/双击/长按）+ 分组/总计双视图 + NVS 掉电保存
- [x] 阶段 4：Monorepo 目录重构 + 协议文档 + Agent 记忆档案 + ESP32 BLE 蓝牙服务
- [x] 阶段 5：微信小程序端 MVP 搭建完成（扫描连接 `HiArcher`、实时同步、历史记录、远程调阈值）
- [x] 阶段 5.5：接入无源蜂鸣器（非阻塞多音调）、三引脚拨动开关物理静音、满组双响提醒与小程序联动
- [ ] 阶段 6：真弓实测标定撒放阈值与防误触算法调优
- [ ] 阶段 7：锂电池 + 充电模块供电接入与洞洞板焊接成品化
