# HiArcher 硬件接线图（面包板验证版 v0.4）

> 本文档记录当前已实测通过的全部硬件接线，供日常排查与后续移植焊接洞洞板对照使用。

---

## 1. 整体连线示意

```mermaid
flowchart LR
    subgraph ESP32["ESP32-CP2102 (DevKit)"]
        P3V3["3V3"]
        PGND["GND"]
        P21["GPIO 21 (SDA)"]
        P22["GPIO 22 (SCL)"]
        P4["GPIO 4 (D4)"]
        P18["GPIO 18 (D18)"]
        P19["GPIO 19 (D19)"]
    end

    subgraph OLED["0.91 OLED (SSD1306 0x3C)"]
        O_VCC["VCC"]
        O_GND["GND"]
        O_SDA["SDA"]
        O_SCL["SCL"]
    end

    subgraph MPU["MPU6050 (0x68)"]
        M_VCC["VCC"]
        M_GND["GND"]
        M_SDA["SDA"]
        M_SCL["SCL"]
    end

    subgraph BTN["微动按键"]
        B1["引脚 1"]
        B2["引脚 2"]
    end

    subgraph BUZ["无源蜂鸣器模块 (低电平触发)"]
        Z_VCC["VCC"]
        Z_GND["GND"]
        Z_IO["I/O"]
    end

    subgraph SW["三引脚拨动开关 (物理静音)"]
        S_COM["中间脚 COM"]
        S_L["一侧脚 (静音侧)"]
        S_R["另一侧脚 (悬空)"]
    end

    P3V3 --> O_VCC
    P3V3 --> M_VCC
    P3V3 --> Z_VCC

    PGND --> O_GND
    PGND --> M_GND
    PGND --> B2
    PGND --> Z_GND
    PGND --> S_L

    P21 --> O_SDA
    P21 --> M_SDA
    P22 --> O_SCL
    P22 --> M_SCL

    P4 --> B1
    P18 --> Z_IO
    P19 --> S_COM
```

---

## 2. ESP32 引脚速查表

| ESP32-CP2102 引脚 | 连接目标 | 软件配置 / 说明 |
| :--- | :--- | :--- |
| **3V3** | OLED `VCC` + MPU6050 `VCC` + 蜂鸣器模块 `VCC` | 统一 3.3V 供电，I2C 与 IO 电平安全匹配 |
| **GND** | OLED `GND` + MPU6050 `GND` + 蜂鸣器 `GND` + 微动按键一脚 + 拨动开关一侧脚 | 全系统共地 |
| **GPIO 21** (`D21`) | OLED `SDA` + MPU6050 `SDA` | I2C 数据线（400kHz，两外设并联共用） |
| **GPIO 22** (`D22`) | OLED `SCL` + MPU6050 `SCL` | I2C 时钟线（400kHz，两外设并联共用） |
| **GPIO 4** (`D4`) | 微动按键另一脚 | `INPUT_PULLUP`，按下拉低（单击切视图 / 双击下一组 / 长按 1.5s 清零） |
| **GPIO 18** (`D18`) | 无源蜂鸣器模块 `I/O` | 低电平触发，LEDC PWM 驱动，空闲拉高 `HIGH` 关断 |
| **GPIO 19** (`D19`) | 三引脚拨动开关中间脚 (`COM`) | `INPUT_PULLUP`，拨至接 GND 一侧 = 物理静音，另一侧悬空 = 发声 |

---

## 3. 各模块接线注意点

1. **0.91 寸 OLED（SSD1306，128×32）**
   - I2C 地址：`0x3C`。
   - 与 MPU6050 共用 `GPIO 21 (SDA)` / `GPIO 22 (SCL)`，无需额外上拉电阻（模块自带上拉）。
2. **MPU6050 六轴模块**
   - I2C 地址：`0x68`。
   - `XDA`、`XCL`、`AD0`、`INT` 四个引脚全部**悬空不接**。
   - 后续固定到洞洞板和弓身时，**不限制朝向**（固件已做三轴合成全向检测 + 开机自动零偏校准），只要与弓身刚性紧固即可。
3. **微动按键**
   - 四脚微动按键只需接**对角两脚**（或按下导通的一组两脚），分别接 `GPIO 4` 和 `GND`。
   - 板载 `BOOT` 键（`GPIO 0`）在代码里保留为备用等效键。
4. **无源蜂鸣器模块（3 脚低电平触发）**
   - 必须使用 `VCC → 3V3`、`GND → GND`、`I/O → GPIO 18`。
   - 固件 `PassiveBuzzer` 默认 `activeLow = true`，不发声时自动断开 PWM 并输出 `HIGH` 彻底关闭，避免长鸣与额外耗电。
5. **三引脚拨动开关（物理静音）**
   - 中间脚接 `GPIO 19`，任意一侧脚接 `GND`，另一侧脚**悬空**（切勿接 3V3，避免误接短路）。
   - 规则：`物理静音开关` 与 `微信小程序静音开关` 任一开启即静音，OLED 右下角会显示反白 `M`。

---

## 4. 后期洞洞板与电池供电预留（待阶段 7 接入）

- **锂电池 + 充电/升压模块**：后续将稳压后的 `5V` 接入 ESP32 的 `VIN`（`5V`）引脚（或稳压 `3.3V` 接 `3V3`），并在电源正极串接一个总电源开关。
- **可选电池电量检测**：预留 ADC 引脚 `GPIO 34`（或 `GPIO 35`，仅输入引脚），后续通过两颗 `100kΩ` 等值分压电阻测锂电池电压并在 OLED/小程序显示电量。
