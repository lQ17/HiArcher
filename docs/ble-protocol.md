# HiArcher BLE 通信协议文档

本文档定义 ESP32 射箭统计器（`firmware/`）与 Android 原生应用（`android/`）之间的低功耗蓝牙（BLE）通信协议。

---

## 1. 基础信息

- **设备广播名（Device Name）**：`HiArcher`
- **通信方式**：BLE (Bluetooth Low Energy)，采用 NimBLE 协议栈
- **编码格式**：UTF-8 纯文本 / 紧凑 JSON（单包 < 80 字节，避免 MTU 拆包）

---

## 2. GATT 服务与特征 UUID

| 角色 | UUID | 属性 | 说明 |
| :--- | :--- | :--- | :--- |
| **Service** | `4fafc201-1fb5-459e-8fcc-c5c9c331914b` | Primary | HiArcher 主服务（客户端扫描过滤用） |
| **Status Characteristic** | `beb5483e-36e1-4688-b7f5-ea07361b26a8` | `READ`, `NOTIFY` | 设备上报当前射箭统计状态 |
| **Command Characteristic** | `1c95d5e3-d8f7-413a-bf3d-7a2e5d7be87e` | `WRITE`, `WRITE_NR` | 移动端向设备下发控制指令 |

---

## 3. 设备上报格式（Status Characteristic）

触发时机：每次射箭计数、切换下一组、全部清零、修改阈值，或收到 `SYNC` 指令时自动通过 `Notify` 推送；也可随时通过 `Read` 主动读取。

为确保在 BLE 通信中极简高效且不截断（Android 端同时调用 `setBLEMTU(128)`），采用紧凑逗号分隔格式 `t,g,ga,pk,th,gt,m,b`：

```text
12,2,6,4.8,2.5,6,0,88
```

| 位置 | 字段 | 类型 | 说明 |
| :--- | :--- | :--- | :--- |
| 0 | `t` | integer | 累计总箭数（`totalArrows`） |
| 1 | `g` | integer | 当前组号，从 `1` 开始（`groupIndex`） |
| 2 | `ga` | integer | 本组箭数（`groupArrows`） |
| 3 | `pk` | number | 最近一箭撒放冲击峰值，单位 `G`（保留 1 位小数） |
| 4 | `th` | number | 当前撒放触发阈值，单位 `G`（保留 1 位小数） |
| 5 | `gt` | integer | 满组提醒目标箭数（`0` 表示关闭，默认 `6`） |
| 6 | `m` | integer | 当前生效静音状态（`0` = 发声，`1` = 静音，物理开关与软静音任一开启即生效） |
| 7 | `b` | integer | 锂电池电量百分比（`0` ~ `100`；`-1` 表示未接电池分压 / USB 供电模式） |

---

## 4. 移动端下发指令（Command Characteristic）

客户端向 Command Characteristic 写入 UTF-8 字符串（不区分大小写，自动忽略首尾空白）：

| 指令 | 作用 | 设备响应 |
| :--- | :--- | :--- |
| `SYNC` | 请求立即同步最新数据 | 通过 Status 特征推送一次最新状态 |
| `NEXT` | 开启下一组（`g + 1`, `ga = 0`） | 写入 NVS、播放换组音、刷新 OLED 并推送最新状态 |
| `RESET` | 全部清零（`t = 0`, `g = 1`, `ga = 0`） | 写入 NVS、播放清零音、刷新 OLED 并推送最新状态 |
| `TH:<值>` | 设置撒放触发阈值，例如 `TH:5.5`（合法范围 `1.0` ~ `15.0`） | 更新阈值、写入 NVS 并推送最新状态 |
| `GT:<值>` | 设置满组提醒目标箭数，例如 `GT:6`（`0` 关闭，范围 `0` ~ `30`） | 更新满组目标、写入 NVS 并推送最新状态 |
| `MUTE:<0\|1>` | 软件静音开关（`MUTE:1` 静音，`MUTE:0` 取消软静音） | 更新静音状态、写入 NVS 并推送最新状态 |
