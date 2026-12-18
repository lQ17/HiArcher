#!/usr/bin/env python3
r"""
HiArcher 200Hz 六轴样本分析与固件 v0.7 离线流式回放工具

用法示例：
  python d:\HiArcher\tools\analyze_samples.py D:\hiarcher_samples_20261218_142908.zip
  python d:\HiArcher\tools\analyze_samples.py D:\hiarcher_samples_20261218_142908.zip --th 6.0 --plot out_charts
"""

import argparse
import io
import math
import os
import zipfile
import numpy as np
import pandas as pd

# 与 firmware/src/main.cpp (v0.7) 1:1 对应的算法常量
DET_PEAK_SEARCH_FRAMES = 13
DET_RING_START_OFFSET = 10
DET_RING_END_OFFSET = 30
DET_BUF_CAPACITY = DET_PEAK_SEARCH_FRAMES + DET_RING_END_OFFSET + 3
DET_REF_THRESHOLD_G = 6.0
DET_BASE_RING_PA = 5.2
DET_BASE_RING_PG = 135.0
DET_MIN_PA_NORM = 0.50
DET_MIN_SCALE = 0.45
SHOT_COOLDOWN_MS = 1500.0


def load_samples_from_zip(zip_path: str):
    samples = []
    with zipfile.ZipFile(zip_path, "r") as z:
        idx_df = pd.read_csv(io.BytesIO(z.read("index.csv")))
        for _, row in idx_df.iterrows():
            fname = row["file_name"]
            raw = z.read(fname).decode("utf-8-sig")
            meta, lines = {}, []
            for ln in raw.splitlines():
                if ln.startswith("#"):
                    if "=" in ln:
                        k, v = ln[1:].split("=", 1)
                        meta[k.strip()] = v.strip()
                else:
                    lines.append(ln)
            df = pd.read_csv(io.StringIO("\n".join(lines)))
            samples.append({
                "file_name": fname,
                "short": fname.replace(".csv", ""),
                "label": meta.get("label", row["label"]),
                "note": meta.get("note", str(row["note"])),
                "baseline_g": float(meta.get("baseline_g", row["baseline_g"])),
                "meta_peak_g": float(meta.get("peak_g", row["peak_g"])),
                "df": df,
            })
    return samples


def simulate_legacy_single_threshold(sample, threshold_g=2.5):
    """复现旧版 v0.6 单阈值检测逻辑"""
    df = sample["df"]
    dt = df["dt_ms"].values
    ax, ay, az = df["ax_g"].values, df["ay_g"].values, df["az_g"].values
    baseline = sample["baseline_g"]
    last_shot_ms = -1e9
    shots = []
    for i in range(len(dt)):
        t = float(dt[i])
        total_g = math.sqrt(ax[i] ** 2 + ay[i] ** 2 + az[i] ** 2)
        imp = abs(total_g - baseline)
        in_cd = (last_shot_ms >= 0.0) and (t - last_shot_ms < SHOT_COOLDOWN_MS)
        if (not in_cd) and (imp >= threshold_g):
            last_shot_ms = t
            shots.append({"t_ms": t, "peak_g": imp})
        elif (not in_cd) and (imp < 0.35):
            baseline = baseline * 0.98 + total_g * 0.02
    return shots


def simulate_v07_detector(sample, threshold_g=6.0):
    """与 firmware/src/main.cpp v0.7 stepShotDetector() 1:1 等价的 200Hz 纯因果流式仿真"""
    df = sample["df"]
    dt = df["dt_ms"].values
    ax, ay, az = df["ax_g"].values, df["ay_g"].values, df["az_g"].values
    gx, gy, gz = df["gx_dps"].values, df["gy_dps"].values, df["gz_dps"].values

    baseline = sample["baseline_g"]
    entry_th = max(1.5, min(threshold_g * 0.6, 3.5))
    sc = max(DET_MIN_SCALE, min(1.0, threshold_g / DET_REF_THRESHOLD_G))
    th_pa = DET_BASE_RING_PA * sc
    th_pg = DET_BASE_RING_PG * sc

    state = "IDLE"
    last_shot_ms = -1e9
    prev_valid = False
    pax = pay = paz = pgx = pgy = pgz = 0.0

    buf_imp, buf_da, buf_dg = [], [], []
    peak_idx = 0
    peak_g = 0.0
    trig_t = 0.0

    shots = []
    candidates = []

    for i in range(len(dt)):
        t = float(dt[i])
        cax, cay, caz = float(ax[i]), float(ay[i]), float(az[i])
        cgx, cgy, cgz = float(gx[i]), float(gy[i]), float(gz[i])

        total_g = math.sqrt(cax * cax + cay * cay + caz * caz)
        imp = abs(total_g - baseline)

        if prev_valid:
            da = math.sqrt((cax - pax) ** 2 + (cay - pay) ** 2 + (caz - paz) ** 2)
            dg = math.sqrt((cgx - pgx) ** 2 + (cgy - pgy) ** 2 + (cgz - pgz) ** 2)
        else:
            da = dg = 0.0
            prev_valid = True
        pax, pay, paz = cax, cay, caz
        pgx, pgy, pgz = cgx, cgy, cgz

        if last_shot_ms >= 0.0 and (t - last_shot_ms < SHOT_COOLDOWN_MS):
            state = "IDLE"
            buf_imp.clear(); buf_da.clear(); buf_dg.clear()
            continue

        if state == "IDLE":
            if imp >= entry_th:
                state = "CAPTURING"
                trig_t = t
                buf_imp = [imp]
                buf_da = [da]
                buf_dg = [dg]
                peak_idx = 0
                peak_g = imp
            elif imp < 0.35:
                baseline = baseline * 0.98 + total_g * 0.02
            continue

        cur_idx = len(buf_imp)
        if cur_idx < DET_BUF_CAPACITY:
            buf_imp.append(imp)
            buf_da.append(da)
            buf_dg.append(dg)

        if cur_idx <= DET_PEAK_SEARCH_FRAMES and imp > peak_g:
            peak_g = imp
            peak_idx = cur_idx

        if cur_idx >= peak_idx + DET_RING_END_OFFSET or len(buf_imp) >= DET_BUF_CAPACITY:
            s0 = peak_idx + DET_RING_START_OFFSET
            s1 = min(len(buf_imp), peak_idx + DET_RING_END_OFFSET + 1)
            cnt = max(0, s1 - s0)
            ring_pa = sum(buf_imp[k] * buf_da[k] for k in range(s0, s1)) / cnt if cnt else 0.0
            ring_pg = sum(buf_imp[k] * buf_dg[k] for k in range(s0, s1)) / cnt if cnt else 0.0
            pa_norm = ring_pa / max(peak_g, 0.1)

            passed = (
                (peak_g >= threshold_g)
                and (ring_pa >= th_pa)
                and (ring_pg >= th_pg)
                and (pa_norm >= DET_MIN_PA_NORM)
            )
            ev = {
                "t_ms": trig_t + peak_idx * 5.0,
                "peak_g": peak_g,
                "ring_pa": ring_pa,
                "ring_pg": ring_pg,
                "pa_norm": pa_norm,
                "score": min(peak_g / threshold_g, ring_pa / th_pa, ring_pg / th_pg, pa_norm / DET_MIN_PA_NORM),
                "passed": passed,
            }
            candidates.append(ev)
            state = "IDLE"
            buf_imp.clear(); buf_da.clear(); buf_dg.clear()
            if passed:
                shots.append(ev)
                last_shot_ms = t

    return shots, candidates


def evaluate_dataset(samples, th_default=6.0):
    n_pos = sum(1 for s in samples if s["label"] == "positive")
    n_neg = len(samples) - n_pos
    print(f"已加载样本总数: {len(samples)} (正样本 {n_pos} 条, 负样本 {n_neg} 条)\n")

    print("=== 1. 旧单阈值算法 (v0.6) vs 新余振算法 (v0.7) 阈值扫描对比 ===")
    print(f"{'TH(G)':>6s} | {'旧TP/FN':>8s} {'旧FP':>5s} {'旧Prec':>7s} {'旧Rec':>7s} | {'新TP/FN':>8s} {'新FP':>5s} {'新Prec':>7s} {'新Rec':>7s}")
    print("-" * 78)
    for th in [2.5, 4.0, 5.0, 6.0, 7.0, 7.5, 8.5, 10.0]:
        o_tp = o_fn = o_fp = 0
        n_tp = n_fn = n_fp = 0
        for s in samples:
            os_ = simulate_legacy_single_threshold(s, th)
            ns_, _ = simulate_v07_detector(s, th)
            if s["label"] == "positive":
                if len(os_) >= 1:
                    o_tp += 1; o_fp += len(os_) - 1
                else:
                    o_fn += 1
                if len(ns_) >= 1:
                    n_tp += 1; n_fp += len(ns_) - 1
                else:
                    n_fn += 1
            else:
                o_fp += len(os_)
                n_fp += len(ns_)
        o_p = o_tp / max(o_tp + o_fp, 1) * 100
        o_r = o_tp / max(n_pos, 1) * 100
        n_p = n_tp / max(n_tp + n_fp, 1) * 100
        n_r = n_tp / max(n_pos, 1) * 100
        print(f"{th:6.1f} | {o_tp:3d}/{o_fn:<4d} {o_fp:5d} {o_p:6.1f}% {o_r:6.1f}% | {n_tp:3d}/{n_fn:<4d} {n_fp:5d} {n_p:6.1f}% {n_r:6.1f}%")

    print(f"\n=== 2. 新算法 TH={th_default:.1f}G 逐样本边界明细（按瓶颈裕度排序）===")
    rows = []
    for s in samples:
        shots, cands = simulate_v07_detector(s, th_default)
        best = max(cands, key=lambda e: e["score"]) if cands else None
        rows.append({
            "file": s["short"],
            "label": "正" if s["label"] == "positive" else "负",
            "cnt": len(shots),
            "ok": "OK" if ((s["label"] == "positive" and len(shots) == 1) or (s["label"] == "negative" and len(shots) == 0)) else "ERR",
            "peak_g": round(best["peak_g"], 2) if best else round(s["meta_peak_g"], 2),
            "ring_pa": round(best["ring_pa"], 2) if best else 0.0,
            "ring_pg": round(best["ring_pg"], 1) if best else 0.0,
            "pa_norm": round(best["pa_norm"], 2) if best else 0.0,
            "margin": round(best["score"], 2) if best else 0.0,
            "note": s["note"],
        })
    rdf = pd.DataFrame(rows)
    pos_df = rdf[rdf["label"] == "正"].sort_values("margin", ascending=True)
    neg_df = rdf[rdf["label"] == "负"].sort_values("margin", ascending=False)
    print(pd.concat([pos_df, neg_df], ignore_index=True).to_string(index=False))
    return rdf


def save_overview_plot(samples, out_dir, th_default=6.0):
    import matplotlib
    matplotlib.use("Agg")
    import matplotlib.pyplot as plt

    plt.rcParams["font.sans-serif"] = ["Microsoft YaHei", "SimHei", "DejaVu Sans"]
    plt.rcParams["axes.unicode_minus"] = False
    os.makedirs(out_dir, exist_ok=True)

    xs_p, ys_p, xs_n, ys_n = [], [], [], []
    for s in samples:
        _, cands = simulate_v07_detector(s, th_default)
        if not cands:
            pk, pa = s["meta_peak_g"], 0.0
        else:
            b = max(cands, key=lambda e: e["score"])
            pk, pa = b["peak_g"], b["ring_pa"]
        if s["label"] == "positive":
            xs_p.append(pk); ys_p.append(pa)
        else:
            xs_n.append(pk); ys_n.append(pa)

    fig, ax = plt.subplots(figsize=(8.5, 5.5), dpi=140)
    ax.scatter(xs_p, ys_p, c="#16A34A", label=f"正样本 ({len(xs_p)})", s=60, alpha=0.85)
    ax.scatter(xs_n, ys_n, c="#DC2626", marker="X", label=f"负样本 ({len(xs_n)})", s=70, alpha=0.85)
    ax.axvline(th_default, color="#0284C7", ls="--", lw=1.4, label=f"主峰阈值 {th_default:.1f}G")
    ax.axhline(DET_BASE_RING_PA, color="#16A34A", ls="--", lw=1.4, label=f"余振门限 {DET_BASE_RING_PA}")
    xs = np.linspace(0, 18, 100)
    ax.plot(xs, DET_MIN_PA_NORM * xs, color="#DC2626", ls=":", lw=1.4, label=f"防摔线 pa/pk={DET_MIN_PA_NORM}")
    ax.set_xlabel("主峰动态冲击 peak_g (G)")
    ax.set_ylabel("主峰后 50~150ms 高频余振功率 ring_pa (G²)")
    ax.set_title("HiArcher 样本特征分布与 v0.7 决策边界")
    ax.grid(True, ls=":", alpha=0.45)
    ax.legend()
    out_path = os.path.join(out_dir, "hiarcher_decision_boundary.png")
    plt.tight_layout()
    plt.savefig(out_path)
    plt.close()
    print(f"\n决策边界图已保存至: {out_path}")


def main():
    parser = argparse.ArgumentParser(description="HiArcher 六轴样本分析与 v0.7 离线回放工具")
    parser.add_argument("zip_path", help="Android App 导出的 hiarcher_samples_*.zip 路径")
    parser.add_argument("--th", type=float, default=6.0, help="评测主阈值 (默认 6.0G)")
    parser.add_argument("--plot", type=str, default="", help="可选：输出决策边界图目录")
    args = parser.parse_args()

    samples = load_samples_from_zip(args.zip_path)
    evaluate_dataset(samples, th_default=args.th)
    if args.plot:
        save_overview_plot(samples, args.plot, th_default=args.th)


if __name__ == "__main__":
    main()
