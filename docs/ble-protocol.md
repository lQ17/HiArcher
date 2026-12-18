# HiArcher BLE 通信协议文档

本文档定义 ESP32 射箭统计器（`firmware/`）与 Android 原生应用（`android/`）之间的低功耗蓝牙（BLE）通信协议。

---

## 1. 基础信息

- **设备广播名（Device Name）**：`HiArcher`
- **通信方式**：BLE (Bluetooth Low Energy)，采用 NimBLE 协议栈
- **MTU 协商**：双方请求 `247` 字节（兼容降级，数据包按协商 MTU 动态分包）
- **编码格式**：状态与指令采用 UTF-8 纯文本；原始六轴样本回传采用紧凑二进制小端序（Little-Endian）

---

## 2. GATT 服务与特征 UUID

| 角色 | UUID | 属性 | 说明 |
| :--- | :--- | :--- | :--- |
| **Service** | `4fafc201-1fb5-459e-8fcc-c5c9c331914b` | Primary | HiArcher 主服务（客户端扫描过滤用） |
| **Status Characteristic** | `beb5483e-36e1-4688-b7f5-ea07361b26a8` | `READ`, `NOTIFY` | 设备上报当前射箭统计状态 |
| **Command Characteristic** | `1c95d5e3-d8f7-413a-bf3d-7a2e5d7be87e` | `WRITE`, `WRITE_NR` | 移动端向设备下发控制指令 |
| **Sample Characteristic** | `d49f6c3a-51b2-4e77-9a81-3f2c8b0e5d10` | `NOTIFY` | 样本录制状态事件与 200Hz 六轴二进制数据回传 |

---

## 3. 设备上报格式（Status Characteristic）

触发时机：每次射箭计数、切换下一组、全部清零、修改阈值/录制配置，或收到 `SYNC` 指令时自动通过 `Notify` 推送；也可随时通过 `Read` 主动读取。

采用紧凑逗号分隔格式 `t,g,ga,pk,th,gt,m,b,rc,rd`：

```text
12,2,6,4.8,2.5,6,0,88,5,10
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
| 8 | `rc` | integer | 样本录制倒计时秒数（`0` ~ `15`，默认 `5`） |
| 9 | `rd` | integer | 样本录制窗口时长秒数（`3` ~ `15`，默认 `10`） |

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
| `RECCFG:<倒计时>,<时长>` | 设置样本录制倒计时（`0~15s`）与录制时长（`3~15s`），如 `RECCFG:5,10` | 写入 NVS 并推送最新状态（按键三击同步生效） |
| `REC` 或 `REC:<倒计时>,<时长>` | 启动一次六轴样本录制（必须处于 BLE 已连接状态） | 依次进入倒计时、200Hz 采集、BLE 批量回传 |
| `RECSTOP` | 中止当前倒计时或录制流程 | 立即恢复正常计数模式并通知 `ABORTED` |

---

## 5. 样本录制回传格式（Sample Characteristic）

所有多字节整数均采用 **小端序（Little-Endian）**，第 `0` 字节为包类型 `type`：

### 5.1 控制事件包（`type = 0x01`）

| `byte[1]` 事件码 | 含义 | 后续载荷 |
| :--- | :--- | :--- |
| `0x01` (`COUNTDOWN`) | 倒计时进行中 | `byte[2]` = 剩余秒数 (`uint8`)，`byte[3]` = 目标录制时长秒数 (`uint8`) |
| `0x02` (`RECORDING`) | 进入 200Hz 录制窗口 | `byte[2]` = 目标录制时长秒数 (`uint8`) |
| `0x03` (`UPLOAD_START`) | 录制结束，开始回传 | `byte[2..3]` = `totalFrames` (`uint16`)，`byte[4..5]` = `sampleRateHz` (`uint16`, 200)，`byte[6..7]` = `baselineMilliG` (`uint16`) |
| `0x04` (`UPLOAD_DONE`) | 全部帧发送完毕 | `byte[2..3]` = `totalFrames` (`uint16`)，`byte[4..5]` = `peakMilliG` (`uint16`, 窗口内最大合成冲击毫 G) |
| `0x05` (`ABORTED`) | 录制中止/失败 | `byte[2]` = 原因码（`1`=蓝牙断开，`2`=用户取消/内存不足） |

### 5.2 六轴采样数据包（`type = 0x02`）

- `byte[1..2]`：`startFrameIdx`（`uint16`，本包首帧索引，从 `0` 开始）
- `byte[3]`：`frameCount`（`uint8`，本包包含的帧数，按当前连接 MTU 动态计算，MTU=247 时为 `14` 帧）
- `byte[4..]`：连续 `frameCount` 个采样帧，每帧固定 **14 字节**：

| 偏移 | 类型 | 字段 | 物理换算 |
| :--- | :--- | :--- | :--- |
| `0..1` | `uint16` | `dt_ms` | 相对录制开始的毫秒时间戳（ms） |
| `2..3` | `int16` | `ax_mg` | 加速度 X = `ax_mg / 1000.0`（单位 `G`） |
| `4..5` | `int16` | `ay_mg` | 加速度 Y = `ay_mg / 1000.0`（单位 `G`） |
| `6..7` | `int16` | `az_mg` | 加速度 Z = `az_mg / 1000.0`（单位 `G`） |
| `8..9` | `int16` | `gx_d10` | 角速度 X = `gx_d10 / 10.0`（单位 `deg/s`） |
| `10..11` | `int16` | `gy_d10` | 角速度 Y = `gy_d10 / 10.0`（单位 `deg/s`） |
| `12..13` | `int16` | `gz_d10` | 角速度 Z = `gz_d10 / 10.0`（单位 `deg/s`） |
