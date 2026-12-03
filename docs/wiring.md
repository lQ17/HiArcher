# HiArcher 硬件接线图（完整便携成品版 v0.5）

> 本文档记录 HiArcher 射箭统计器的**全部外设接线**与**锂电池供电/电量检测电路**，供面包板验证与洞洞板焊接对照使用。

---

## 1. 供电与电量检测连线图

```mermaid
flowchart LR
    subgraph BAT["聚合物锂电池 3.7V 1000mAh (503450)"]
        B_POS["红线 (+)"]
        B_NEG["黑线 (-)"]
    end

    subgraph TP["TP4056 充电保护模块 (Type-C, 1A)"]
        TP_BP["B+"]
        TP_BM["B-"]
        TP_OP["OUT+"]
        TP_OM["OUT-"]
    end

    subgraph PSW["总电源拨动开关"]
        PSW_COM["中间脚 COM"]
        PSW_ON["ON 侧脚"]
    end

    subgraph S08["DC-DC 自动升降压模块 3.3V (S08)"]
        S_INP["IN+"]
        S_INM["IN-"]
        S_OUTP["OUT+ (3.3V)"]
        S_OUTM["OUT- (GND)"]
    end

    subgraph DIV["电量分压电路 (100kΩ × 2)"]
        R1["R1 100kΩ"]
        MID["分压中点"]
        R2["R2 100kΩ"]
    end

    subgraph ESP_PWR["ESP32-CP2102 电源与ADC"]
        E_3V3["3V3"]
        E_GND["GND"]
        E_34["GPIO 34 (ADC)"]
    end

    B_POS --> TP_BP
    B_NEG --> TP_BM
    TP_OP --> PSW_COM
    PSW_ON --> S_INP
    TP_OM --> S_INM

    S_OUTP --> E_3V3
    S_OUTM --> E_GND

    PSW_ON --> R1
    R1 --> MID
    MID --> E_34
    MID --> R2
    R2 --> E_GND
```

> **3 条供电安全铁律（务必遵守）**：
> 1. **严禁电池与 USB 同时供电**：插电脑 USB 烧录程序时，**必须先把总电源开关拨到 OFF**；上弓使用时拔掉 USB，再把总开关拨到 ON。
> 2. **Type-C 充电时关闭总开关**：防止边充边放导致 TP4056 无法正常判满截止。
> 3. **电池红黑线切勿接反**：TP4056 无防反接保护，焊前务必确认 `B+` 接红线、`B-` 接黑线；负载必须从 `OUT+ / OUT-` 引出以启用过放保护。
> 4. **分压电阻接在总开关之后**：关机后与电池彻底物理断开，零漏电且不向未上电的 ESP32 倒灌电流。

---

## 2. 外设与信号连线图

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
        P34["GPIO 34 (ADC)"]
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
    P34 ---|"100kΩ×2 分压中点"| P34
```

---

## 3. ESP32 引脚速查表

| ESP32-CP2102 引脚 | 连接目标 | 软件配置 / 说明 |
| :--- | :--- | :--- |
| **3V3** | S08 `OUT+` + OLED `VCC` + MPU6050 `VCC` + 蜂鸣器 `VCC` | 统一 3.3V 稳压供电（插 USB 时须断开总电源开关） |
| **GND** | S08 `OUT-` + 所有外设 `GND` + 按键/静音开关一侧 + R2 下端 | 全系统共地 |
| **GPIO 21** (`D21`) | OLED `SDA` + MPU6050 `SDA` | I2C 数据线（400kHz，两外设并联共用） |
| **GPIO 22** (`D22`) | OLED `SCL` + MPU6050 `SCL` | I2C 时钟线（400kHz，两外设并联共用） |
| **GPIO 4** (`D4`) | 微动按键另一脚 | `INPUT_PULLUP`，按下拉低（单击切视图 / 双击下一组 / 长按 1.5s 清零） |
| **GPIO 18** (`D18`) | 无源蜂鸣器模块 `I/O` | 低电平触发，LEDC PWM 驱动，空闲拉高 `HIGH` 关断 |
| **GPIO 19** (`D19`) | 静音拨动开关中间脚 (`COM`) | `INPUT_PULLUP`，拨至 GND 侧 = 物理静音，另一侧悬空 = 发声 |
| **GPIO 34** (`D34`) | `100kΩ + 100kΩ` 分压中点 | 仅输入 ADC 引脚，`ADC_11db`；检测锂电池电压并换算 0~100% 电量 |

---

## 4. 焊接洞洞板实用提示

1. **MPU6050 刚性固定**：直接紧贴洞洞板或外壳锁紧，不要用软线悬空，确保弓身撒放冲击无衰减传导（不限制安装方向）。
2. **BLE 瞬时峰值缓冲电容（可选）**：若电池供电开蓝牙瞬间偶发重启，在 S08 的 `3.3V` 与 `GND` 之间并联一颗 `100uF~470uF` 电解电容即可彻底解决。
3. **无电池分压时的兼容**：若仅用 USB 调试且未焊 `100kΩ×2` 分压电阻，`GPIO 34` 测得电压低于 `2.6V` 时固件会自动判定为 USB 模式（不显示电量也不误报低电）。
