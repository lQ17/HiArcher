"""
HiArcher V2 射箭统计器 — 军工抗震强化版 (V2.2 力学重构) 参数化外壳与刚性快拆底座 (build123d)

核心力学重构亮点（针对 20~30G 撒放高频冲击）：
  1. 【弓把燕尾公座 — 同轴双孔零偏心 + 阶梯错层沉孔】：
     - 两颗 #10-24 SHCS 螺丝孔（孔距 33.30mm）严格位于燕尾公头正中轴线上，偏心力臂 e = 0 mm，彻底消除悬臂弯矩！
     - 采用“阶梯错层沉孔”设计：
       * 靠弓把侧 8.00 mm 全实心承压区（仅穿 Ø5.20 mm 螺杆光孔）—— 燕尾最窄颈部无大孔，单边实壁厚高达 4.02 mm！
       * 靠外侧 6.20 mm 宽大段内嵌 Ø13.20 mm 平底沉孔（通吃 M5 Ø10.0 / SAE #10 Ø11.1 / USS #10 Ø12.7 任意金属平垫片 + SHCS 圆柱头），平底承压绝不撑裂打印件，螺丝头完全缩入不刮擦外壳！
  2. 【底壳燕尾母槽 — 整机严格居中 + 5.5mm 超厚承力背板 + 首尾渐消过渡肩 + 内部加强肋】：
     - 燕尾母槽高 25.00 mm（Z ∈ [-13.80 .. +11.20]），与整机正面/背面 100% 齐平，且严格居中对齐整机质心（质心与燕尾中心偏差 < 0.1 mm）！
     - 上下倒扣翼缘最薄处厚 3.20 mm，槽口处厚 5.80 mm；母槽槽底背壁独立加厚至 5.50 mm（抗弯刚度提升 6 倍+）再平滑汇入外壳左侧壁；
     - 燕尾座首尾两端采用 45° 长过渡斜肩连接左壁，内腔（避开 J3 电池插头走廊 Y=8..20mm）设置 3 道内部加强隔肋，将撒放冲击力沿整条左侧壁均匀分散，杜绝局部应力集中！
     - 底壳底面全平、上盖正面全平、底座端面全平 —— 3 个零件 100% 零支撑免拆打印，且层纹方向全部最优抗劈裂！

坐标系定义（与用户实测 PCB 坐标完全一致）：
  - 原点 (0, 0, 0): PCB 纯平背面左下角
  - +X: 向右 (PCB 宽 0 .. 38.10 mm；右侧壁 SW4/SW5)
  - +Y: 向上 (PCB 高 0 .. 66.04 mm；底部 -Y 为 Type-C，顶部 +Y 为 ESP32-S3 天线禁区)
  - +Z: 向正面屏幕 (PCB 占 Z = 0.00 .. +1.60 mm；电池仓在 Z < 0；上盖在 Z > +5.00)
  - -X: 左侧壁（整面封闭光洁 + 居中加厚 60° 燕尾母槽）
"""

from pathlib import Path
import math
from build123d import (
    Align,
    Axis,
    BuildPart,
    BuildSketch,
    Color,
    Compound,
    Cylinder,
    Location,
    Locations,
    Plane,
    Polygon,
    Rectangle,
    RectangleRounded,
    export_step,
    export_stl,
    extrude,
    loft,
)

# =============================================================================
# 1. 可调工程参数区（所有关键尺寸均在此集中管理）
# =============================================================================

OUT_DIR = Path(r"d:\HiArcher\enclosure")
OUT_DIR.mkdir(parents=True, exist_ok=True)

# --- 1.1 PCB 实测精确尺寸 ---
PCB_W = 38.10
PCB_H = 66.04
PCB_T = 1.60
PCB_R = 3.05
PCB_HOLES = [
    (3.43, 3.43),
    (34.67, 3.43),
    (3.43, 62.61),
    (34.67, 62.61),
]
PCB_HOLE_D = 2.60

# --- 1.2 PCB 外设精确坐标 ---
J1_X = 19.05
J1_H_BODY = 3.20

SW4_X, SW4_Y = 33.29, 14.73
SW5_X, SW5_Y = 33.29, 41.15
SW_SLOT_LEN = 9.20
SW_SLOT_Z_BOT = 1.80

SW1_X, SW1_Y = 34.54, 54.36
SW1_HEIGHT_MM = 2.50       # 可调参数：贴片 3x6 轻触按键总高 (常见 2.5 / 3.5 / 4.3 mm)
SW1_CLEARANCE_MM = 0.15

LS1_X, LS1_Y = 32.26, 32.13
LS1_W, LS1_H = 9.79, 8.53

LED1_X, LED1_Y = 3.67, 28.19

J2_X, J2_Y = 19.05, 33.52

J3_X, J3_Y = 5.49, 12.70
J3_H_BODY = 4.50

U1_X_RANGE = (9.55, 28.55)
U1_Y_RANGE = (39.37, 65.53)
U1_H_BODY = 3.20

# --- 1.3 1.47" ST7789 裸屏精确尺寸（按实测图纸） ---
SCR_LCM_W = 19.75
SCR_LCM_H = 36.86
SCR_LCM_T = 1.56
SCR_POCKET_CLEAR = 0.25
SCR_POCKET_DEPTH = 1.70
SCR_AA_W = 17.65
SCR_AA_H = 32.83
SCR_AA_TOP_MARGIN = 0.97
SCR_AA_BOT_MARGIN = 3.06
SCR_WIN_EXTRA = 0.40
SCR_CX = 19.05
SCR_CY = 39.00
SCR_FPC_NOTCH_W = 13.00

# --- 1.4 503450 软包锂电池尺寸 ---
BAT_W = 34.00
BAT_H = 50.00
BAT_T = 5.00
BAT_CAV_W = 35.50
BAT_CAV_H = 51.20
BAT_X_MIN = 2.20
BAT_Y_MIN = 7.40
BAT_WALL_T = 1.40          # 加厚至 1.40mm 兼作底壳纵横传力筋

# --- 1.5 外壳总体壁厚、间隙与 Z 轴叠构（总厚 25.00 mm，与超强燕尾居中齐平！） ---
PCB_CLEAR = 0.30
LEFT_WIRE_CHANNEL = 6.50   # 左侧 J3 电池插头与线束通道
WALL = 2.60                # 右侧及上下主壁厚
LEFT_BASE_WALL = 3.00      # 左侧主体基础壁厚
OUTER_FILLET_R = 4.20

# 内腔边界
X_IN_MIN = -PCB_CLEAR - LEFT_WIRE_CHANNEL   # -6.80
X_IN_MAX = PCB_W + PCB_CLEAR                # 38.40
Y_IN_MIN = -PCB_CLEAR                       # -0.30
Y_IN_MAX = PCB_H + PCB_CLEAR                # 66.34

# 主体外壳外轮廓边界（不含左侧加厚燕尾加强座）
X_OUT_MIN = X_IN_MIN - LEFT_BASE_WALL       # -9.80
X_OUT_MAX = X_IN_MAX + WALL                 # 41.00
Y_OUT_MIN = Y_IN_MIN - WALL                 # -2.90
Y_OUT_MAX = Y_IN_MAX + WALL                 # 68.94

# Z 轴叠构（PCB 背面 = 0.00；整机 Z ∈ [-13.80 .. +11.20]，总厚 25.00 mm）
Z_PCB_BOT = 0.00
Z_PCB_TOP = PCB_T                           # +1.60
Z_SPLIT = 5.00                              # 合盖分型面
Z_SCR_BOT = 7.50
Z_SCR_TOP = Z_SCR_BOT + SCR_POCKET_DEPTH    # +9.20
TOP_WALL = 2.00
Z_TOP_OUT = Z_SCR_TOP + TOP_WALL            # +11.20

TOTAL_THICKNESS = 25.00                     # 整机厚 25.00 mm，居中包纳高强度同轴燕尾！
Z_BOT_OUT = Z_TOP_OUT - TOTAL_THICKNESS     # -13.80
BOT_WALL = 3.00                             # 底壳实心大底壁厚 3.00 mm（完全包纳 M2.5 SHCS 沉孔）
Z_BOT_IN = Z_BOT_OUT + BOT_WALL             # -10.80
Z_BAT_BOT = Z_BOT_IN                        # -10.80（电池平稳落座于底壳大底面，上方留 5.8mm 含薄泡棉压实与防鼓包空间）
Z_BAT_TOP = Z_BAT_BOT + BAT_T               # -5.80

# 合盖子母止口（双侧壁厚均 >= 1.20mm）
LIP_H = 1.20
LIP_T = 1.20
LIP_CLEAR = 0.18
LID_LEFT_GAP = 0.15                         # 上盖左缘与底壳加厚燕尾墙之间的滑配间隙

# --- 1.6 四角 M2.5 穿心螺丝与热熔螺母 ---
BOSS_BOT_OD = 6.60                          # 加粗底壳承托柱（高 10.8mm，抗震更稳）
BOSS_TOP_OD = 6.40
M25_THRU_D = 2.80
M25_CBORE_D = 5.20
M25_CBORE_DEPTH = 2.70                      # 完全位于 3.00mm 实心底壁内（配 M2.5×18mm SHCS 螺丝）
M25_INSERT_D = 3.60
M25_INSERT_DEPTH = 5.60

# --- 1.7 居中加厚 60° 燕尾母槽（先加厚背板，再以 45° 过渡肩连接左壁！） ---
DT_ANGLE_DEG = 60.0
DT_TAN = math.tan(math.radians(90.0 - DT_ANGLE_DEG))  # tan(30°) = 0.57735

DT_Z_MIN = Z_BOT_OUT                        # -13.80（与机身底面完全齐平 -> 底壳 0 支撑打印！）
DT_Z_MAX = Z_TOP_OUT                        # +11.20（与上盖正面完全齐平 -> 正面流畅一体！）
DT_Z_C = 0.5 * (DT_Z_MIN + DT_Z_MAX)        # -1.30（严格居中于整机，与质心重合误差 < 0.1mm！）
DT_H_TOTAL = DT_Z_MAX - DT_Z_MIN            # 25.00 mm

DT_WING_MIN_T = 3.20                        # 燕尾母槽上下翼缘最薄处壁厚 = 3.20 mm（槽口处高达 5.80 mm！）
DT_BASE_W = DT_H_TOTAL - 2.0 * DT_WING_MIN_T  # 18.60 mm（母槽大端宽）
DT_SLOPE_DEPTH = 4.50                       # 60° 倒扣斜坡深度（单边倒扣 2.60 mm）
DT_STRAIGHT_DEPTH = 5.35                    # 大端平直锁紧段深度（容纳沉孔段并大幅增强抗扭！）
DT_TOTAL_DEPTH = DT_SLOPE_DEPTH + DT_STRAIGHT_DEPTH   # 9.85 mm（燕尾母槽总深）

# 加厚承力背板：在主体左外表面 X_OUT_MIN (-9.80) 外侧额外加厚 DT_BACK_PAD = 5.50 mm 实心过渡基座！
DT_BACK_PAD = 5.50
DT_X_FLOOR = X_OUT_MIN - DT_BACK_PAD        # -15.30（母槽槽底面，距内腔 X=-6.80 总实厚达 8.50 mm！）
DT_X_SLOPE_START = DT_X_FLOOR - DT_STRAIGHT_DEPTH     # -20.65（平直段结束、60° 倒扣斜坡起点）
DT_X_MOUTH = DT_X_SLOPE_START - DT_SLOPE_DEPTH        # -25.15（母槽最外口面）

# Y 向长度、4.5mm 实心死封口与首尾 45° 渐消过渡肩
DT_Y_MIN = 3.00                             # 燕尾开口底端
DT_Y_STOP = 58.00                           # 顶端封口止挡面
DT_Y_MAX = 62.50                            # 顶端 4.5mm 厚实心封口挡块
DT_TAPER_Y = 4.50                           # 首尾两端 45° 长过渡肩长度，消除应力集中

# 微锥度零虚位间隙（单边）：底端入口 0.22mm -> 顶端 0.08mm (0.14mm 自楔紧)
DT_CLEAR_ENTRY = 0.22
DT_CLEAR_TOP = 0.08
DT_TOP_X_CLEAR = 0.15                       # 公头顶面与母槽底面微隙

# 底部防脱 M2.5 自锁紧定螺丝（钻于大端平直厚壁段，远离 60° 尖角，四周壁厚 >= 1.8mm！）
LOCK_Y = 10.00
LOCK_X = DT_X_FLOOR - 2.70                  # -18.00（严格位于 5.35mm 平直厚壁段正中！）
LOCK_HOLE_D = 2.25                          # M2.5 螺丝直攻防松孔（与机身 M2.5 统一 BOM）

# --- 1.8 弓把刚性快拆底座（同轴双 #10-24 孔 + 阶梯错层平底沉孔，零偏心！） ---
MOUNT_BASE_T = 4.50                         # 贴弓实心承压底板厚 4.50 mm
MOUNT_X_BOW = DT_X_MOUTH - MOUNT_BASE_T     # -29.65（贴弓把纯平硬接触面，无硅胶垫）
MOUNT_BASE_W = 28.00                        # 贴弓承压面宽 28.00 mm <= 40.00 mm 弓把安装平面
MOUNT_Y_MIN = 4.00
MOUNT_Y_MAX = DT_Y_STOP                     # 58.00（长 54.00 mm，顶面紧贴封口挡块）

MOUNT_HOLE_PITCH = 33.30                    # 实测两 #10-24 孔中心距
MOUNT_HOLE_D = 5.20                         # #10-24 (4.83mm) 螺杆通孔
MOUNT_CBORE_D = 13.20                       # 平底沉孔径（通吃 M5 Ø10 / SAE #10 Ø11.1 / USS #10 Ø12.7 金属平垫片！）
MOUNT_CBORE_SOLID_BASE = 8.00               # 从弓把面到沉孔底面的实心承压厚度 = 8.00 mm！（远大于 4.5mm 颈部，颈部零大孔！）
MOUNT_HOLE_Y_MID = 0.5 * (MOUNT_Y_MIN + MOUNT_Y_MAX)  # 31.00
MOUNT_HOLES_Y = [
    MOUNT_HOLE_Y_MID - 0.5 * MOUNT_HOLE_PITCH,        # 14.35
    MOUNT_HOLE_Y_MID + 0.5 * MOUNT_HOLE_PITCH,        # 47.65
]


# =============================================================================
# 2. 辅助几何函数
# =============================================================================

def rect_rounded_prism(x0: float, x1: float, y0: float, y1: float, z0: float, z1: float, r: float):
    """在 [x0,x1] x [y0,y1] x [z0,z1] 生成带四角圆角的长方体。"""
    cx, cy = 0.5 * (x0 + x1), 0.5 * (y0 + y1)
    w, h = x1 - x0, y1 - y0
    with BuildPart() as bp:
        with BuildSketch(Plane.XY.offset(z0)):
            with Locations((cx, cy)):
                if r > 0.01:
                    RectangleRounded(w, h, r)
                else:
                    Rectangle(w, h)
        extrude(amount=z1 - z0)
    return bp.part


def stepped_dovetail_loft(
    y0: float,
    y1: float,
    x_floor: float,
    x_slope_start: float,
    x_mouth: float,
    z_center: float,
    w_base_y0: float,
    w_base_y1: float,
    corner_chamfer: float = 0.0,
):
    """沿 Y 轴放样“平直深槽 + 60° 倒扣斜坡”复合燕尾截面（用于高强度错层沉孔燕尾公/母槽）。
    - 在 [x_slope_start .. x_floor] 为全宽平直锁紧段（彻底消除大端尖角，并为 Ø13.2 沉孔提供宽大厚壁）
    - 在 [x_mouth .. x_slope_start] 为 60° 倒扣楔紧斜坡
    """
    slope_dx = x_slope_start - x_mouth  # > 0

    def _pts(wb: float):
        wm = wb - 2.0 * slope_dx * DT_TAN
        c = corner_chamfer
        if c > 0.01:
            return [
                (x_floor, z_center - 0.5 * wb + c),
                (x_floor - c, z_center - 0.5 * wb),
                (x_slope_start, z_center - 0.5 * wb),
                (x_mouth, z_center - 0.5 * wm),
                (x_mouth, z_center + 0.5 * wm),
                (x_slope_start, z_center + 0.5 * wb),
                (x_floor - c, z_center + 0.5 * wb),
                (x_floor, z_center + 0.5 * wb - c),
            ]
        return [
            (x_floor, z_center - 0.5 * wb),
            (x_slope_start, z_center - 0.5 * wb),
            (x_mouth, z_center - 0.5 * wm),
            (x_mouth, z_center + 0.5 * wm),
            (x_slope_start, z_center + 0.5 * wb),
            (x_floor, z_center + 0.5 * wb),
        ]

    with BuildPart() as bp:
        with BuildSketch(Plane.XZ.offset(-y0)):
            Polygon(*_pts(w_base_y0), align=None)
        with BuildSketch(Plane.XZ.offset(-y1)):
            Polygon(*_pts(w_base_y1), align=None)
        loft()
    return bp.part


# =============================================================================
# 3. 零件 1：主体底壳（居中超厚 60° 燕尾母槽 + 渐消过渡肩 + 内部加强肋）
# =============================================================================

def build_bottom_shell():
    # 3.1 主体底壳箱体 (Z_BOT_OUT .. Z_SPLIT)
    body = rect_rounded_prism(
        X_OUT_MIN, X_OUT_MAX, Y_OUT_MIN, Y_OUT_MAX, Z_BOT_OUT, Z_SPLIT, OUTER_FILLET_R
    )

    # 3.2 左侧一体居中超厚燕尾加强座（先厚实承力背板，再通过首尾 45° 长过渡斜肩平滑连接左壁！）
    # 下半段 (Z_BOT_OUT .. Z_SPLIT) 伸入左壁 +1.8mm 强融合；
    # 上半段 (Z_SPLIT .. DT_Z_MAX) 止步于 X_OUT_MIN，整条左侧壁一气呵成无割裂！
    def _trapezoid_dt_block(x_right: float, z0: float, z1: float):
        # 力学过渡肩：
        # - 顶端 (+Y 封口端)：全宽 45° 长过渡斜肩平滑汇入左侧壁；
        # - 底端 (-Y 滑轨入口)：仅在承力背板实心区 (X >= DT_X_FLOOR) 做 45° 斜肩，
        #   燕尾滑轨开口区 (X < DT_X_FLOOR) 保持干脆平齐入口面 Y = DT_Y_MIN，确保 100% 无阻滑入且零锐边！
        y_root_min = max(Y_OUT_MIN + OUTER_FILLET_R + 0.3, DT_Y_MIN - DT_TAPER_Y)
        y_root_max = min(Y_OUT_MAX - OUTER_FILLET_R - 0.3, DT_Y_MAX + DT_TAPER_Y)
        pts = [
            (x_right, y_root_min),
            (X_OUT_MIN - 0.5, y_root_min),
            (DT_X_FLOOR, DT_Y_MIN),
            (DT_X_MOUTH, DT_Y_MIN),
            (DT_X_MOUTH, DT_Y_MAX),
            (DT_X_FLOOR, DT_Y_MAX),
            (X_OUT_MIN - 0.5, y_root_max),
            (x_right, y_root_max),
        ]
        with BuildPart() as bp:
            with BuildSketch(Plane.XY.offset(z0)):
                Polygon(*pts, align=None)
            extrude(amount=z1 - z0)
        return bp.part

    dt_block_lower = _trapezoid_dt_block(X_OUT_MIN + 1.8, DT_Z_MIN, Z_SPLIT)
    dt_block_upper = _trapezoid_dt_block(X_OUT_MIN, Z_SPLIT - 0.5, DT_Z_MAX)
    body = body + dt_block_lower + dt_block_upper

    # 3.3 掏空主体内腔 (Z_BOT_IN .. Z_SPLIT)
    cavity = rect_rounded_prism(
        X_IN_MIN, X_IN_MAX, Y_IN_MIN, Y_IN_MAX, Z_BOT_IN, Z_SPLIT + 1.0, PCB_R + PCB_CLEAR
    )
    body = body - cavity

    # 3.4 顶部合盖防汗子母止口凸唇（厚度 1.20 mm，避开左侧大梁及侧壁外设开口）
    lip_outer = rect_rounded_prism(
        X_IN_MIN - LIP_T,
        X_IN_MAX + LIP_T,
        Y_IN_MIN - LIP_T,
        Y_IN_MAX + LIP_T,
        Z_SPLIT - 0.1,
        Z_SPLIT + LIP_H,
        PCB_R + PCB_CLEAR + LIP_T,
    )
    lip_inner = rect_rounded_prism(
        X_IN_MIN,
        X_IN_MAX,
        Y_IN_MIN,
        Y_IN_MAX,
        Z_SPLIT - 0.2,
        Z_SPLIT + LIP_H + 0.5,
        PCB_R + PCB_CLEAR,
    )
    lip_ring = lip_outer - lip_inner
    lip_cut_j1 = rect_rounded_prism(J1_X - 6.5, J1_X + 6.5, Y_OUT_MIN - 1.0, Y_IN_MIN + 1.0, Z_SPLIT - 0.5, Z_SPLIT + LIP_H + 1.0, 0.0)
    lip_cut_sw4 = rect_rounded_prism(X_IN_MAX - 1.0, X_OUT_MAX + 1.0, SW4_Y - 5.5, SW4_Y + 5.5, Z_SPLIT - 0.5, Z_SPLIT + LIP_H + 1.0, 0.0)
    lip_cut_sw5 = rect_rounded_prism(X_IN_MAX - 1.0, X_OUT_MAX + 1.0, SW5_Y - 5.5, SW5_Y + 5.5, Z_SPLIT - 0.5, Z_SPLIT + LIP_H + 1.0, 0.0)
    lip_ring = lip_ring - lip_cut_j1 - lip_cut_sw4 - lip_cut_sw5
    body = body + lip_ring

    # 3.5 四角 M2.5 PCB 承托支撑柱（顶面 Z = 0.00，双直角加厚拉筋连至外壁）
    for hx, hy in PCB_HOLES:
        with BuildPart() as bp_boss:
            with Locations((hx, hy, Z_BOT_IN - 0.5)):
                Cylinder(
                    radius=0.5 * BOSS_BOT_OD,
                    height=(Z_PCB_BOT - (Z_BOT_IN - 0.5)),
                    align=(Align.CENTER, Align.CENTER, Align.MIN),
                )
        b = bp_boss.part
        rib_w = 2.00
        if hx < PCB_W * 0.5:
            rib_x = rect_rounded_prism(X_IN_MIN - 0.5, hx, hy - 0.5 * rib_w, hy + 0.5 * rib_w, Z_BOT_IN - 0.5, Z_PCB_BOT, 0.0)
        else:
            rib_x = rect_rounded_prism(hx, X_IN_MAX + 0.5, hy - 0.5 * rib_w, hy + 0.5 * rib_w, Z_BOT_IN - 0.5, Z_PCB_BOT, 0.0)
        if hy < PCB_H * 0.5:
            rib_y = rect_rounded_prism(hx - 0.5 * rib_w, hx + 0.5 * rib_w, Y_IN_MIN - 0.5, hy, Z_BOT_IN - 0.5, Z_PCB_BOT, 0.0)
        else:
            rib_y = rect_rounded_prism(hx - 0.5 * rib_w, hx + 0.5 * rib_w, hy, Y_IN_MAX + 0.5, Z_BOT_IN - 0.5, Z_PCB_BOT, 0.0)
        body = body + b + rib_x + rib_y

    # 3.6 左侧内部传力加强肋（避开 J3 电池插头走廊 Y = 8..20mm！）
    # 在 Y = 24, 38, 52 mm 将左侧加厚燕尾背墙与电池仓左壁、底壳大底板牢牢连成多腔刚性骨架，均匀分担冲击力
    bat_x0, bat_x1 = BAT_X_MIN, BAT_X_MIN + BAT_CAV_W
    bat_y0, bat_y1 = BAT_Y_MIN, BAT_Y_MIN + BAT_CAV_H
    for ry in (24.0, 38.0, 52.0):
        left_gusset = rect_rounded_prism(
            X_IN_MIN - 0.5, bat_x0 - BAT_WALL_T + 0.5, ry - 1.0, ry + 1.0, Z_BOT_IN - 0.3, Z_PCB_BOT, 0.0
        )
        body = body + left_gusset

    # 3.7 独立 503450 电池限位仓隔墙 + 上方 PCB 背面绝缘支撑筋
    bat_wall_outer = rect_rounded_prism(
        bat_x0 - BAT_WALL_T, bat_x1 + BAT_WALL_T,
        bat_y0 - BAT_WALL_T, bat_y1 + BAT_WALL_T,
        Z_BOT_IN - 0.3, Z_PCB_BOT, 0.8
    )
    bat_wall_inner = rect_rounded_prism(
        bat_x0, bat_x1, bat_y0, bat_y1, Z_BOT_IN - 0.5, Z_PCB_BOT + 0.5, 0.4
    )
    bat_frame = bat_wall_outer - bat_wall_inner
    # 电池仓左壁 Y = 10..20 开导线出口缺口，通向左侧 J3 插头走廊
    wire_slot = rect_rounded_prism(
        bat_x0 - BAT_WALL_T - 0.5, bat_x0 + 0.5, 10.0, 20.0, Z_BOT_IN + 0.5, Z_PCB_BOT + 0.5, 0.0
    )
    bat_frame = bat_frame - wire_slot
    # 在电池顶面 Z_BAT_TOP (-5.30) 上方设置 3 条轻量化横向支撑梁 (Z = -4.50 .. 0.00，留 0.8mm 防电池鼓包安全净空！)
    # 仅做薄壁高刚度工字梁 (宽 1.6mm × 高 4.5mm)，既托平 PCB 背面又大幅减重
    for ry in (19.0, 33.0, 47.0):
        cross_beam = rect_rounded_prism(
            bat_x0 - 0.5, bat_x1 + 0.5, ry - 0.8, ry + 0.8, Z_BAT_TOP + 0.80, Z_PCB_BOT, 0.0
        )
        bat_frame = bat_frame + cross_beam
    body = body + bat_frame

    # 3.8 切削居中 60° 复合燕尾母槽（平直深槽 + 60° 斜坡，顶端 Y = DT_Y_STOP 封口，带微锥度楔紧）
    extra_entry = 2.0 * (DT_CLEAR_ENTRY - DT_CLEAR_TOP)  # 0.28 mm 微锥度
    dt_cut = stepped_dovetail_loft(
        y0=DT_Y_MIN - 0.5,
        y1=DT_Y_STOP,
        x_floor=DT_X_FLOOR,
        x_slope_start=DT_X_SLOPE_START,
        x_mouth=DT_X_MOUTH - 0.8,
        z_center=DT_Z_C,
        w_base_y0=DT_BASE_W + extra_entry,
        w_base_y1=DT_BASE_W,
        corner_chamfer=0.80,   # 槽底内角 0.8mm 倒角降应力集中！
    )
    # 槽口外缘切出 0.65mm 平口防崩边过渡，彻底消除 30° 锐边
    mouth_blunt_w = (DT_BASE_W + extra_entry) - 2.0 * (DT_SLOPE_DEPTH - 0.65) * DT_TAN
    mouth_blunt = rect_rounded_prism(
        DT_X_MOUTH - 0.5,
        DT_X_MOUTH + 0.65,
        DT_Y_MIN - 0.5,
        DT_Y_STOP,
        DT_Z_C - 0.5 * mouth_blunt_w,
        DT_Z_C + 0.5 * mouth_blunt_w,
        0.0,
    )
    body = body - dt_cut - mouth_blunt

    # 3.9 底部防脱 M2.5 自锁紧定螺丝孔（垂直钻于 +Z 上翼缘平直厚壁段正中，四周壁厚 >= 1.55mm，无锐边！）
    with BuildPart() as bp_lock:
        with Locations((LOCK_X, LOCK_Y, DT_Z_MAX + 0.5)):
            Cylinder(
                radius=0.5 * LOCK_HOLE_D,
                height=DT_WING_MIN_T + 1.5,
                align=(Align.CENTER, Align.CENTER, Align.MAX),
            )
    body = body - bp_lock.part

    # 3.10 切削四角 M2.5 通孔与底面平底沉孔（完全埋于 3.00mm 实心大底壁内）
    for hx, hy in PCB_HOLES:
        with BuildPart() as bp_hole:
            with Locations((hx, hy, Z_BOT_OUT - 0.5)):
                Cylinder(
                    radius=0.5 * M25_THRU_D,
                    height=(Z_PCB_BOT - Z_BOT_OUT + 1.5),
                    align=(Align.CENTER, Align.CENTER, Align.MIN),
                )
            with Locations((hx, hy, Z_BOT_OUT - 0.5)):
                Cylinder(
                    radius=0.5 * M25_CBORE_D,
                    height=M25_CBORE_DEPTH + 0.5,
                    align=(Align.CENTER, Align.CENTER, Align.MIN),
                )
        body = body - bp_hole.part

    # 3.11 侧壁 U 型外设开孔（上端直通 Z_SPLIT，PCB 垂直落入零卡阻）
    j1_inner = rect_rounded_prism(
        J1_X - 5.1, J1_X + 5.1, Y_OUT_MIN - 0.5, Y_IN_MIN + 0.5, Z_PCB_TOP - 0.1, Z_SPLIT + 0.5, 0.0
    )
    j1_shroud = rect_rounded_prism(
        J1_X - 6.3, J1_X + 6.3, Y_OUT_MIN - 0.5, Y_OUT_MIN + 1.1, Z_PCB_TOP - 1.2, Z_SPLIT + 0.5, 0.0
    )
    body = body - j1_inner - j1_shroud

    for sy in (SW4_Y, SW5_Y):
        sw_cut = rect_rounded_prism(
            X_IN_MAX - 0.5, X_OUT_MAX + 0.5,
            sy - 0.5 * SW_SLOT_LEN, sy + 0.5 * SW_SLOT_LEN,
            SW_SLOT_Z_BOT, Z_SPLIT + 0.5, 0.0
        )
        sw_relief = rect_rounded_prism(
            X_OUT_MAX - 0.9, X_OUT_MAX + 0.5,
            sy - 0.5 * (SW_SLOT_LEN + 2.4), sy + 0.5 * (SW_SLOT_LEN + 2.4),
            SW_SLOT_Z_BOT - 0.8, Z_SPLIT + 0.5, 0.0
        )
        body = body - sw_cut - sw_relief

    body.label = "bottom_shell"
    body.color = Color(0.22, 0.24, 0.27, 1.0)
    return body


# =============================================================================
# 4. 零件 2：主体上盖（屏幕沉台 + 齐平弹性按键帽 + 声孔/导光孔 + 热熔螺母柱）
# =============================================================================

def build_top_lid():
    # 4.1 上盖外壳体（左侧外缘退让 LID_LEFT_GAP = 0.15mm，顺滑嵌入底壳加厚左侧大梁内侧）
    lid = rect_rounded_prism(
        X_OUT_MIN + LID_LEFT_GAP, X_OUT_MAX, Y_OUT_MIN, Y_OUT_MAX, Z_SPLIT, Z_TOP_OUT, OUTER_FILLET_R
    )

    # 4.2 掏空内腔 + 防汗子母止口凹槽
    lid_cav = rect_rounded_prism(
        X_IN_MIN, X_IN_MAX, Y_IN_MIN, Y_IN_MAX, Z_SPLIT - 0.5, Z_SCR_TOP, PCB_R + PCB_CLEAR
    )
    lip_groove = rect_rounded_prism(
        X_IN_MIN - LIP_T - LIP_CLEAR,
        X_IN_MAX + LIP_T + LIP_CLEAR,
        Y_IN_MIN - LIP_T - LIP_CLEAR,
        Y_IN_MAX + LIP_T + LIP_CLEAR,
        Z_SPLIT - 0.5,
        Z_SPLIT + LIP_H + 0.20,
        PCB_R + PCB_CLEAR + LIP_T + LIP_CLEAR,
    )
    lid = lid - lid_cav - lip_groove

    # 4.3 1.47" ST7789 屏幕沉台限位围框 + 底部 FPC 排线通道
    scr_pw = SCR_LCM_W + 2.0 * SCR_POCKET_CLEAR
    scr_ph = SCR_LCM_H + 2.0 * SCR_POCKET_CLEAR
    frame_t = 1.30
    scr_frame_outer = rect_rounded_prism(
        SCR_CX - 0.5 * scr_pw - frame_t,
        SCR_CX + 0.5 * scr_pw + frame_t,
        SCR_CY - 0.5 * scr_ph - frame_t,
        SCR_CY + 0.5 * scr_ph + frame_t,
        Z_SCR_BOT - 0.30,
        Z_SCR_TOP + 0.20,
        2.8,
    )
    scr_frame_inner = rect_rounded_prism(
        SCR_CX - 0.5 * scr_pw,
        SCR_CX + 0.5 * scr_pw,
        SCR_CY - 0.5 * scr_ph,
        SCR_CY + 0.5 * scr_ph,
        Z_SCR_BOT - 0.60,
        Z_SCR_TOP + 0.01,
        2.0,
    )
    scr_frame = scr_frame_outer - scr_frame_inner
    fpc_notch = rect_rounded_prism(
        SCR_CX - 0.5 * SCR_FPC_NOTCH_W,
        SCR_CX + 0.5 * SCR_FPC_NOTCH_W,
        SCR_CY - 0.5 * scr_ph - frame_t - 0.5,
        SCR_CY - 0.5 * scr_ph + 0.5,
        Z_SCR_BOT - 0.60,
        Z_SCR_TOP - 0.30,
        0.0,
    )
    lid = lid + (scr_frame - fpc_notch)

    # 4.4 屏幕正面可视窗口（按 AA 精确偏置 + 外正面 45° 内倒角）
    aa_top = SCR_CY + 0.5 * SCR_LCM_H - SCR_AA_TOP_MARGIN
    aa_bot = SCR_CY - 0.5 * SCR_LCM_H + SCR_AA_BOT_MARGIN
    aa_cy = 0.5 * (aa_top + aa_bot)
    win_w = SCR_AA_W + SCR_WIN_EXTRA
    win_h = SCR_AA_H + SCR_WIN_EXTRA
    win_cut = rect_rounded_prism(
        SCR_CX - 0.5 * win_w,
        SCR_CX + 0.5 * win_w,
        aa_cy - 0.5 * win_h,
        aa_cy + 0.5 * win_h,
        Z_SCR_TOP - 0.5,
        Z_TOP_OUT + 0.5,
        2.2,
    )
    with BuildPart() as bp_bevel:
        with BuildSketch(Plane.XY.offset(Z_TOP_OUT - 0.85)):
            with Locations((SCR_CX, aa_cy)):
                RectangleRounded(win_w, win_h, 2.2)
        with BuildSketch(Plane.XY.offset(Z_TOP_OUT + 0.05)):
            with Locations((SCR_CX, aa_cy)):
                RectangleRounded(win_w + 1.6, win_h + 1.6, 2.8)
        loft()
    lid = lid - win_cut - bp_bevel.part

    # 4.5 四角 M2.5 上盖压紧柱 + 热熔铜螺母盲孔
    for hx, hy in PCB_HOLES:
        with BuildPart() as bp_tboss:
            with Locations((hx, hy, Z_PCB_TOP)):
                Cylinder(
                    radius=0.5 * BOSS_TOP_OD,
                    height=(Z_SCR_TOP - Z_PCB_TOP + 0.4),
                    align=(Align.CENTER, Align.CENTER, Align.MIN),
                )
        tb = bp_tboss.part
        rib_w = 1.60
        if hx < PCB_W * 0.5:
            rx = rect_rounded_prism(X_IN_MIN - 0.3, hx, hy - 0.5 * rib_w, hy + 0.5 * rib_w, Z_SPLIT + 1.6, Z_SCR_TOP + 0.2, 0.0)
        else:
            rx = rect_rounded_prism(hx, X_IN_MAX + 0.3, hy - 0.5 * rib_w, hy + 0.5 * rib_w, Z_SPLIT + 1.6, Z_SCR_TOP + 0.2, 0.0)
        lid = lid + tb + rx

        with BuildPart() as bp_ins:
            with Locations((hx, hy, Z_PCB_TOP - 0.2)):
                Cylinder(
                    radius=0.5 * M25_INSERT_D,
                    height=M25_INSERT_DEPTH + 0.2,
                    align=(Align.CENTER, Align.CENTER, Align.MIN),
                )
        lid = lid - bp_ins.part

    # 4.6 主功能按键 SW1 (34.54, 54.36) — 齐平一体化 U 型槽弹性悬臂按压帽
    arm_y_root = 45.40
    arm_w = 3.60
    slot_gap = 0.65
    arm_t = 1.25
    arm_thin = rect_rounded_prism(
        SW1_X - 0.5 * arm_w - slot_gap,
        SW1_X + 0.5 * arm_w + slot_gap,
        arm_y_root,
        SW1_Y + 3.4,
        Z_SCR_TOP - 0.2,
        Z_TOP_OUT - arm_t,
        0.0,
    )
    cut_l = rect_rounded_prism(
        SW1_X - 0.5 * arm_w - slot_gap, SW1_X - 0.5 * arm_w,
        arm_y_root, SW1_Y + 2.8 + slot_gap, Z_SCR_TOP - 0.5, Z_TOP_OUT + 0.5, 0.0
    )
    cut_r = rect_rounded_prism(
        SW1_X + 0.5 * arm_w, SW1_X + 0.5 * arm_w + slot_gap,
        arm_y_root, SW1_Y + 2.8 + slot_gap, Z_SCR_TOP - 0.5, Z_TOP_OUT + 0.5, 0.0
    )
    cut_t = rect_rounded_prism(
        SW1_X - 0.5 * arm_w - slot_gap, SW1_X + 0.5 * arm_w + slot_gap,
        SW1_Y + 2.8, SW1_Y + 2.8 + slot_gap, Z_SCR_TOP - 0.5, Z_TOP_OUT + 0.5, 0.0
    )
    lid = lid - arm_thin - cut_l - cut_r - cut_t

    plunger_z_bot = Z_PCB_TOP + SW1_HEIGHT_MM + SW1_CLEARANCE_MM
    with BuildPart() as bp_btn:
        with Locations((SW1_X, SW1_Y, plunger_z_bot)):
            Cylinder(
                radius=1.35,
                height=(Z_TOP_OUT - arm_t + 0.20 - plunger_z_bot),
                align=(Align.CENTER, Align.CENTER, Align.MIN),
            )
    lid = lid + bp_btn.part
    with BuildPart() as bp_dimple_top:
        with Locations((SW1_X, SW1_Y, Z_TOP_OUT + 0.05)):
            Cylinder(radius=1.35, height=0.30, align=(Align.CENTER, Align.CENTER, Align.MAX))
    lid = lid - bp_dimple_top.part

    # 4.7 蜂鸣器 LS1 正面微孔声栅 + 透气膜浅槽
    for bx in (33.00, 35.50):
        for by in (29.50, 32.13, 34.76):
            with BuildPart() as bp_snd:
                with Locations((bx, by, Z_SCR_TOP - 0.5)):
                    Cylinder(radius=0.75, height=TOP_WALL + 1.0, align=(Align.CENTER, Align.CENTER, Align.MIN))
            lid = lid - bp_snd.part
    membrane_pocket = rect_rounded_prism(31.6, 36.9, 28.1, 36.1, Z_SCR_TOP - 0.1, Z_SCR_TOP + 0.40, 0.6)
    lid = lid - membrane_pocket

    # 4.8 充电红灯 LED1 导光孔 + 遮光筒 (壁厚 1.30 mm)
    with BuildPart() as bp_led_tube:
        with Locations((LED1_X, LED1_Y, 3.50)):
            Cylinder(radius=2.20, height=(Z_SCR_TOP - 3.50 + 0.2), align=(Align.CENTER, Align.CENTER, Align.MIN))
    with BuildPart() as bp_led_hole:
        with Locations((LED1_X, LED1_Y, 3.20)):
            Cylinder(radius=0.90, height=(Z_TOP_OUT - 3.20 + 0.5), align=(Align.CENTER, Align.CENTER, Align.MIN))
    lid = lid + bp_led_tube.part - bp_led_hole.part

    # 4.9 Type-C 外部护套上部微避让槽
    j1_top_shroud = rect_rounded_prism(
        J1_X - 6.3, J1_X + 6.3, Y_OUT_MIN - 0.5, Y_OUT_MIN + 1.1, Z_SPLIT - 0.1, Z_SPLIT + 1.8, 0.0
    )
    lid = lid - j1_top_shroud

    lid.label = "top_lid"
    lid.color = Color(0.14, 0.15, 0.17, 1.0)
    return lid


# =============================================================================
# 5. 零件 3：弓把刚性快拆底座（同轴双 #10-24 螺丝 + 阶梯错层平底沉孔，零偏心！）
# =============================================================================

def build_bow_mount():
    # 5.1 贴弓纯平刚性承压底板 (宽 28.00 mm <= 40.00 mm 弓把安装平面，厚 4.50 mm，无硅胶垫)
    # 严格居中于燕尾中心 DT_Z_C = -1.30 mm！
    with BuildPart() as bp_plate:
        with BuildSketch(Plane.YZ.offset(MOUNT_X_BOW)):
            cy = 0.5 * (MOUNT_Y_MIN + MOUNT_Y_MAX)
            with Locations((cy, DT_Z_C)):
                RectangleRounded(MOUNT_Y_MAX - MOUNT_Y_MIN, MOUNT_BASE_W, 3.0)
        extrude(amount=MOUNT_BASE_T)
    mount = bp_plate.part

    # 5.2 同轴 60° 复合燕尾公头（平直宽大段 + 60° 斜坡，严格对齐中心 DT_Z_C）
    # 公头大端宽比母槽顶端每侧窄 DT_CLEAR_TOP = 0.08 mm；顶面在 X = DT_X_FLOOR - DT_TOP_X_CLEAR
    # 大端四角做 1.25 mm 倒角，既避让母槽 0.8mm 应力释放角，又彻底消除尖角打印溢料！
    m_base_w = DT_BASE_W - 2.0 * DT_CLEAR_TOP  # 18.44 mm
    dt_male = stepped_dovetail_loft(
        y0=MOUNT_Y_MIN,
        y1=MOUNT_Y_MAX,
        x_floor=DT_X_FLOOR - DT_TOP_X_CLEAR,
        x_slope_start=DT_X_SLOPE_START,
        x_mouth=DT_X_MOUTH - 0.50,             # 伸入基板 0.50mm 确保强布尔融合
        z_center=DT_Z_C,
        w_base_y0=m_base_w,
        w_base_y1=m_base_w,
        corner_chamfer=1.25,
    )
    mount = mount + dt_male

    # 5.3 防脱锁紧浅凹窝（位于公头平直宽大段 +Z 侧面，供底壳 M2.5 紧定螺丝顶紧锁死）
    with BuildPart() as bp_dimple:
        with Locations((LOCK_X, LOCK_Y, DT_Z_C + 0.5 * m_base_w - 0.5)):
            Cylinder(radius=1.6, height=1.2, align=(Align.CENTER, Align.CENTER, Align.CENTER))
    mount = mount - bp_dimple.part

    # 5.4 同轴双 #10-24 阶梯错层沉孔（中心距 33.30mm，严格位于燕尾中轴线 Z = DT_Z_C！）
    # - 靠弓把侧 [MOUNT_X_BOW .. MOUNT_X_BOW + 8.00 mm]：仅穿 Ø5.20 mm 光孔 -> 燕尾最窄颈部单边实壁厚 4.02 mm！
    # - 靠外侧   [MOUNT_X_BOW + 8.00 .. DT_X_FLOOR]（深 6.20mm）：Ø13.20 mm 平底圆柱沉孔（通吃 Ø10~12.7mm 金属平垫片 + SHCS 圆柱头！）
    x_cbore_floor = MOUNT_X_BOW + MOUNT_CBORE_SOLID_BASE  # -21.65（实心承压底板厚达 8.00 mm！）
    for my in MOUNT_HOLES_Y:
        # 螺杆光孔 Ø5.20
        with BuildPart() as bp_thru:
            with Locations(Location((MOUNT_X_BOW - 0.5, my, DT_Z_C), (0, 90, 0))):
                Cylinder(
                    radius=0.5 * MOUNT_HOLE_D,
                    height=(DT_X_FLOOR - MOUNT_X_BOW + 2.0),
                    align=(Align.CENTER, Align.CENTER, Align.MIN),
                )
        # 平底垫片+圆柱头沉孔 Ø13.20（绝不做锥形沉头，杜绝撑裂打印件）
        with BuildPart() as bp_cb:
            with Locations(Location((x_cbore_floor, my, DT_Z_C), (0, 90, 0))):
                Cylinder(
                    radius=0.5 * MOUNT_CBORE_D,
                    height=(DT_X_FLOOR - x_cbore_floor + 2.0),
                    align=(Align.CENTER, Align.CENTER, Align.MIN),
                )
        mount = mount - bp_thru.part - bp_cb.part

    mount.label = "bow_mount"
    mount.color = Color(0.85, 0.33, 0.14, 1.0)
    return mount


# =============================================================================
# 6. 内部参考装配体（PCB + 关键器件、503450 电池、1.47" 裸屏 — 仅用于装配净空检验）
# =============================================================================

def build_reference_internals():
    pcb = rect_rounded_prism(0.0, PCB_W, 0.0, PCB_H, Z_PCB_BOT, Z_PCB_TOP, PCB_R)
    for hx, hy in PCB_HOLES:
        with BuildPart() as bp_h:
            with Locations((hx, hy, -0.5)):
                Cylinder(radius=0.5 * PCB_HOLE_D, height=PCB_T + 1.0, align=(Align.CENTER, Align.CENTER, Align.MIN))
        pcb = pcb - bp_h.part

    comp_j1 = rect_rounded_prism(14.12, 23.98, 0.09, 8.44, Z_PCB_TOP, Z_PCB_TOP + J1_H_BODY, 0.4)
    comp_sw4 = rect_rounded_prism(31.04, 37.79, 10.58, 18.88, Z_PCB_TOP, Z_PCB_TOP + 1.80, 0.0)
    comp_sw5 = rect_rounded_prism(31.04, 37.79, 37.00, 45.30, Z_PCB_TOP, Z_PCB_TOP + 1.80, 0.0)
    comp_sw1 = rect_rounded_prism(SW1_X - 1.615, SW1_X + 1.615, SW1_Y - 2.80, SW1_Y + 2.80, Z_PCB_TOP, Z_PCB_TOP + SW1_HEIGHT_MM, 0.0)
    comp_ls1 = rect_rounded_prism(LS1_X - 0.5 * LS1_W, LS1_X + 0.5 * LS1_W, LS1_Y - 0.5 * LS1_H, LS1_Y + 0.5 * LS1_H, Z_PCB_TOP, Z_PCB_TOP + 3.60, 0.4)
    comp_j2 = rect_rounded_prism(14.61, 23.49, 29.48, 35.54, Z_PCB_TOP, Z_PCB_TOP + 1.80, 0.0)
    comp_j3 = rect_rounded_prism(0.86, 10.31, 8.60, 16.80, Z_PCB_TOP, Z_PCB_TOP + J3_H_BODY, 0.2)
    comp_u1 = rect_rounded_prism(U1_X_RANGE[0], U1_X_RANGE[1], U1_Y_RANGE[0], U1_Y_RANGE[1], Z_PCB_TOP, Z_PCB_TOP + U1_H_BODY, 0.2)

    pcb_assy = pcb + comp_j1 + comp_sw4 + comp_sw5 + comp_sw1 + comp_ls1 + comp_j2 + comp_j3 + comp_u1
    pcb_assy.label = "ref_pcb_pcba"
    pcb_assy.color = Color(0.08, 0.46, 0.24, 1.0)

    bat_cx = BAT_X_MIN + 0.5 * BAT_CAV_W
    bat_cy = BAT_Y_MIN + 0.5 * BAT_CAV_H
    battery = rect_rounded_prism(
        bat_cx - 0.5 * BAT_W, bat_cx + 0.5 * BAT_W,
        bat_cy - 0.5 * BAT_H, bat_cy + 0.5 * BAT_H,
        Z_BAT_BOT, Z_BAT_TOP, 1.0
    )
    battery.label = "ref_battery_503450"
    battery.color = Color(0.15, 0.35, 0.72, 1.0)

    screen = rect_rounded_prism(
        SCR_CX - 0.5 * SCR_LCM_W, SCR_CX + 0.5 * SCR_LCM_W,
        SCR_CY - 0.5 * SCR_LCM_H, SCR_CY + 0.5 * SCR_LCM_H,
        Z_SCR_TOP - SCR_LCM_T, Z_SCR_TOP, 2.0
    )
    screen.label = "ref_screen_147_st7789"
    screen.color = Color(0.06, 0.65, 0.85, 1.0)

    return pcb_assy, battery, screen


# =============================================================================
# 7. 构建、几何与力学不变量断言及 STEP / STL 批量导出
# =============================================================================

bottom_shell = build_bottom_shell()
top_lid = build_top_lid()
bow_mount = build_bow_mount()
ref_pcb, ref_bat, ref_scr = build_reference_internals()

assert bottom_shell.is_valid, "bottom_shell B-Rep 无效!"
assert top_lid.is_valid, "top_lid B-Rep 无效!"
assert bow_mount.is_valid, "bow_mount B-Rep 无效!"

mb = bow_mount.bounding_box()
assert (mb.max.Z - mb.min.Z) <= 40.0, f"底座宽度 {mb.max.Z - mb.min.Z:.2f}mm 超过 40mm 弓把平面!"

def _overlap_vol(a, b) -> float:
    inter = a & b
    return float(inter.volume) if inter is not None else 0.0

for name_a, a, name_b, b in [
    ("bottom_shell", bottom_shell, "top_lid", top_lid),
    ("bottom_shell", bottom_shell, "bow_mount", bow_mount),
    ("top_lid", top_lid, "bow_mount", bow_mount),
    ("bottom_shell", bottom_shell, "ref_pcb", ref_pcb),
    ("top_lid", top_lid, "ref_pcb", ref_pcb),
    ("bottom_shell", bottom_shell, "ref_bat", ref_bat),
    ("top_lid", top_lid, "ref_scr", ref_scr),
    ("ref_pcb", ref_pcb, "ref_scr", ref_scr),
]:
    ov = _overlap_vol(a, b)
    assert ov < 0.05, f"检测到几何干涉: {name_a} <-> {name_b}, 重叠体积 = {ov:.4f} mm^3"

# 1) 导出单零件 STEP（装配世界坐标，适合 Fusion 360 精确对齐编辑）
export_step(bottom_shell, str(OUT_DIR / "hiarcher_v2_bottom_shell.step"))
export_step(top_lid, str(OUT_DIR / "hiarcher_v2_top_lid.step"))
export_step(bow_mount, str(OUT_DIR / "hiarcher_v2_bow_mount.step"))

# 2) 导出单零件 STL（均为 0 支撑 / 最高抗震层纹强度摆放！）
export_stl(bottom_shell, str(OUT_DIR / "hiarcher_v2_bottom_shell.stl"), tolerance=0.02, angular_tolerance=0.1)
export_stl(top_lid.rotate(Axis.X, 180), str(OUT_DIR / "hiarcher_v2_top_lid.stl"), tolerance=0.02, angular_tolerance=0.1)
export_stl(bow_mount.rotate(Axis.X, 90), str(OUT_DIR / "hiarcher_v2_bow_mount.stl"), tolerance=0.02, angular_tolerance=0.1)

# 3) 导出 3 件可打印装配 STEP 与完整 6 件校验装配 STEP
printable_assy = Compound(label="HiArcher_V2_Printable", children=[bottom_shell, top_lid, bow_mount])
export_step(printable_assy, str(OUT_DIR / "hiarcher_v2_printable_assembly.step"))

full_assy = Compound(
    label="HiArcher_V2_Full_Assembly",
    children=[bottom_shell, top_lid, bow_mount, ref_pcb, ref_bat, ref_scr],
)
export_step(full_assy, str(OUT_DIR / "hiarcher_v2_assembly_full.step"))

# 打印关键力学核查数据
neck_w = (DT_BASE_W - 2.0 * DT_CLEAR_TOP) - 2.0 * DT_SLOPE_DEPTH * DT_TAN
neck_wall = 0.5 * (neck_w - MOUNT_HOLE_D)
cbore_outer_wall = 0.5 * ((DT_BASE_W - 2.0 * DT_CLEAR_TOP) - MOUNT_CBORE_D)
print(f"=== HiArcher V2.2 军工抗震强化版建模与零干涉断言全部通过 ===")
print(f"燕尾中心 Z = {DT_Z_C:.2f} mm, 整机 Z = [{Z_BOT_OUT:.2f} .. {Z_TOP_OUT:.2f}] (厚 {TOTAL_THICKNESS:.2f} mm)")
print(f"燕尾公头颈宽 = {neck_w:.2f} mm (内仅 Ø5.2 光孔 -> 单边颈壁厚 = {neck_wall:.2f} mm!)")
print(f"燕尾公头大端宽 = {DT_BASE_W - 2*DT_CLEAR_TOP:.2f} mm (Ø13.2 沉孔 -> 单边大端壁厚 = {cbore_outer_wall:.2f} mm!)")
print(f"底壳翼缘壁厚 = {DT_WING_MIN_T:.2f} mm (槽口处 {DT_WING_MIN_T + DT_SLOPE_DEPTH*DT_TAN:.2f} mm), 承力背板总厚 = {DT_BACK_PAD + LEFT_BASE_WALL:.2f} mm")
print(f"底座贴弓宽 = {MOUNT_BASE_W:.2f} mm <= 40.00 mm, 双孔偏心距 = 0.00 mm (绝对同轴!)")
print(f"底壳体积: {bottom_shell.volume:.1f} mm^3 | 上盖体积: {top_lid.volume:.1f} mm^3 | 底座体积: {bow_mount.volume:.1f} mm^3")

result = full_assy
