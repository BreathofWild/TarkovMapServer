#!/usr/bin/env python3
"""控制点标定: 新底图上目测的撤离点徽章坐标 <-> wiki 标点坐标, 拟合仿射变换。

流程:
  1. 人工在网格对照图上读取新图徽章位置 (百分比) -> CONTROL_POINTS
  2. 按名称匹配 wiki 撤离点标点(像素坐标, 精确)
  3. 多同名点迭代最近邻消歧; 最小二乘拟合 仿射 new->wiki
  4. 求逆得 wiki->new 写入 floor.transform + 新图尺寸/文件

用法: python tools/calibrate_points.py [地图名...]   # 缺省处理 CONTROL_POINTS 全部
"""
import json
import os
import sys

import numpy as np
from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DATA = os.path.join(ROOT, "data", "maps.json")
NEW_DIR = os.path.join(ROOT, "src", "main", "resources", "data", "map")
REPORT = os.path.join(ROOT, "tools", "testdata", "calibrate_report.txt")

FILE_BY_NAME = {
    "中心区": "中心区.jpg", "储备站": "储备站.jpg", "工厂": "工厂.jpg",
    "森林": "森林.jpg", "海关": "海关.jpg", "立交桥": "立交桥.jpg",
    "塔科夫街区": "街区.jpg",
}

# 地图名 -> [(标签, new_x%, new_y%), ...]  在 grid_<地图>.jpg 下半部分(NEW panel)读取
# 标签 = wiki 撤离点名称(或其子串), 与新图底部图例对照后填写
CONTROL_POINTS = {
    # ===== 工厂 (新图为四层拼接, 仅标定"一层"视图区域; 徽章坐标经颜色检测) =====
    "工厂": [
        ("3号门", 49.745, 20.195),
        ("庭院大门", 48.79, 32.74),
        ("前往森林", 48.79, 34.7),
        ("0号门", 51.06, 65.34),
        ("前往海关", 70.81, 33.88),
        ("医疗帐篷大门", 71.98, 48.41),
    ],
    # ===== 海关 =====
    "海关": [
        ("ZB-1011", 6.8, 41.4),
        ("行政区大门", 1.5, 47.0),
        ("Scav检查站", 4.2, 62.8),
        ("前往储备站", 4.0, 63.0),
        ("通往储备站的铁路", 18.2, 71.4),
        ("宿舍载具撤离点", 47.0, 71.2),
        ("狙击手路障", 62.0, 65.0),
        ("前往海岸线", 63.5, 65.0),
        ("走私者的船", 68.1, 63.9),
        ("十字路口", 95.5, 46.0),
        ("前往立交桥", 96.9, 36.7),
        ("拖车停车场", 95.5, 34.9),
        ("通往塔科夫的铁路", 80.5, 35.1),
        ("铁路通道", 50.0, 30.0),
        ("ZB-1013", 46.5, 40.1),
        ("地下室锅炉房", 53.8, 47.8),
        ("老加油站", 36.3, 37.9),
        ("前往工厂", 32.5, 36.5),
        ("走私者的地堡", 22.1, 43.1),
    ],
}


def load_maps():
    with open(DATA, encoding="utf-8") as f:
        return json.load(f)


def wiki_extract_markers(m):
    out = {}
    for mk in m["markers"]:
        if not (mk.get("categoryPath") or "").startswith("撤离点"):
            continue
        t = (mk.get("title") or "").strip()
        if t:
            out.setdefault(t, []).append((float(mk["x"]), float(mk["y"])))
    return out


def find_candidates(label, wiki_by_name):
    if label in wiki_by_name:
        pts = wiki_by_name[label]
    else:
        pts = None
        for t, p in wiki_by_name.items():
            if (label and t) and (label in t or t in label):
                pts = p
                break
    if not pts:
        return None
    # 去除重复坐标 (PMC/SCAV 双图标同点)
    uniq = []
    for p in pts:
        if p not in uniq:
            uniq.append(p)
    return uniq


def fit_affine(src, dst):
    """src(new) -> dst(wiki): wiki = A*new + t, 返回 2x3。"""
    src = np.float64(src)
    dst = np.float64(dst)
    X = np.hstack([src, np.ones((len(src), 1))])
    sol, *_ = np.linalg.lstsq(X, dst, rcond=None)
    return sol.T


def apply_affine(T, pts):
    pts = np.float64(pts)
    return (T[:, :2] @ pts.T).T + T[:, 2]


def fit_affine_ransac(src, dst, thresh=40.0, iters=3000, seed=7):
    """RANSAC 仿射拟合, 返回 (T 2x3, inlier_mask)。"""
    rng = np.random.default_rng(seed)
    src = np.float64(src)
    dst = np.float64(dst)
    n = len(src)
    if n < 4:
        raise ValueError("need >=4 points")
    best_mask = None
    best_inliers = -1
    for _ in range(iters):
        idx = rng.choice(n, 4, replace=False)
        try:
            T = fit_affine(src[idx], dst[idx])
        except np.linalg.LinAlgError:
            continue
        pred = apply_affine(T, src)
        r = np.linalg.norm(pred - dst, axis=1)
        mask = r < thresh
        cnt = int(mask.sum())
        if cnt > best_inliers:
            best_inliers = cnt
            best_mask = mask
    if best_mask is None or best_inliers < 4:
        raise ValueError("ransac failed")
    # 用内点精化, 迭代
    for _ in range(3):
        T = fit_affine(src[best_mask], dst[best_mask])
        pred = apply_affine(T, src)
        r = np.linalg.norm(pred - dst, axis=1)
        new_mask = r < thresh
        if (new_mask == best_mask).all():
            break
        best_mask = new_mask
    return T, best_mask


def calibrate_one(m, points, new_w, new_h, lines):
    name = m["name"]
    wiki_by_name = wiki_extract_markers(m)
    floor = next((f for f in m["floors"] if f["key"] == "1"), m["floors"][0])
    if floor.get("transform"):
        lines.append(f"[SKIP] {name}: 已对齐")
        return False
    fw, fh = float(floor["width"]), float(floor["height"])  # wiki 画布

    # new 百分比 -> 像素
    items = []
    for label, xp, yp in points:
        cands = find_candidates(label, wiki_by_name)
        if not cands:
            lines.append(f"  {name}: 标签 '{label}' 无 wiki 对应, 忽略")
            continue
        items.append({"label": label,
                      "new": (xp / 100.0 * new_w, yp / 100.0 * new_h),
                      "cands": cands})
    if len(items) < 4:
        lines.append(f"[FAIL] {name}: 有效控制点不足 ({len(items)})")
        return False

    # 自动迭代精化: RANSAC(40) -> 离群点用模型修正 -> 重拟合, 直到内点占多数
    fixed = dict((l, (x, y)) for l, x, y in points)  # 当前读数
    T = None
    mask = None
    best = None
    for round_i in range(4):
        # 重建坐标列表(用 fixed 中可能被修正过的百分比)
        cn, cw, cl = [], [], []
        for it in items:
            lab = it["label"]
            xp, yp = fixed[lab]
            nx = xp / 100.0 * new_w
            ny = yp / 100.0 * new_h
            if len(it["cands"]) == 1:
                wp = it["cands"][0]
            else:
                if T is None:
                    continue  # 首轮无模型, 跳过多候选点
                pred = apply_affine(T, [(nx, ny)])[0]
                wp = min(it["cands"],
                         key=lambda c: (c[0] - pred[0]) ** 2 + (c[1] - pred[1]) ** 2)
            cn.append((nx, ny))
            cw.append(wp)
            cl.append(lab)
        if len(cn) < 4:
            break
        try:
            T_try, mask_try = fit_affine_ransac(cn, cw, thresh=40.0)
        except ValueError:
            if T is None:
                # 放宽阈值找种子
                try:
                    T_try, mask_try = fit_affine_ransac(cn, cw, thresh=120.0)
                except ValueError:
                    break
            else:
                break
        T, mask = T_try, mask_try
        # 用模型修正离群点读数
        T_inv_try = np.linalg.inv(np.vstack([T, [0, 0, 1]]))[:2]
        changed = False
        for i, lab in enumerate(cl):
            if not mask[i]:
                sug = apply_affine(T_inv_try, [cw[i]])[0]
                fixed[lab] = (sug[0] / new_w * 100.0, sug[1] / new_h * 100.0)
                changed = True
        in_n = int(mask.sum())
        best = (in_n, len(cl), T, mask, cl, cn, cw)
        if in_n >= len(cl) * 0.85 or not changed:
            break
    if best is None:
        lines.append(f"[FAIL] {name}: RANSAC 失败(点位质量过差)")
        return False
    in_n, total, T, mask, cl, cn, cw = best
    outliers = [(cl[i], cn[i], cw[i]) for i in range(total) if not mask[i]]
    if outliers:
        lines.append(f"  {name}: 残余离群点 {len(outliers)}: {[o[0] for o in outliers]}")
    if in_n < 6:
        lines.append(f"[FAIL] {name}: 内点不足 ({in_n})")
        return False
    all_new_f = [p for p, k in zip(cn, mask) if k]
    all_wiki_f = [p for p, k in zip(cw, mask) if k]
    all_label_f = [p for p, k in zip(cl, mask) if k]

    # 残差(wiki 像素, 仅内点)
    pred = apply_affine(T, all_new_f)
    resid = np.linalg.norm(pred - np.float64(all_wiki_f), axis=1)
    rms = float(np.sqrt(np.mean(resid ** 2)))
    mx = float(resid.max())

    # 检查变换合理性: 两图同为左上原点 y 向下, 无镜像 -> det 应为正且不过小
    det = float(np.linalg.det(T[:, :2]))
    if det < 1e-3:
        lines.append(f"[FAIL] {name}: 变换退化 det={det:.6f}")
        return False
    if rms > 18 or mx > 45:
        lines.append(f"[FAIL] {name}: 残差过大 rms={rms:.1f}px max={mx:.1f}px 点数={len(all_new_f)}")
        for lab, nw, ww, pr, r in zip(all_label_f, all_new_f, all_wiki_f, pred, resid):
            lines.append(
                f"    {lab}: new=({nw[0]:.0f},{nw[1]:.0f}) pred=({pr[0]:.0f},{pr[1]:.0f}) "
                f"true=({ww[0]:.0f},{ww[1]:.0f}) r={r:.1f}")
        return False

    # 逆变换 wiki->new, 按消费端约定 [a,b,c,d,tx,ty] 排列
    T_inv = np.linalg.inv(np.vstack([T, [0, 0, 1]]))[:2]
    transform = [round(float(T_inv[0, 0]), 10), round(float(T_inv[0, 1]), 10),
                 round(float(T_inv[1, 0]), 10), round(float(T_inv[1, 1]), 10),
                 round(float(T_inv[0, 2]), 10), round(float(T_inv[1, 2]), 10)]

    # 复制新图
    import shutil
    src_img = os.path.join(NEW_DIR, FILE_BY_NAME[name])
    for base in (os.path.join(ROOT, "static", "maps", m["id"]),
                 os.path.join(ROOT, "src", "main", "resources", "static", "maps", m["id"])):
        os.makedirs(base, exist_ok=True)
        shutil.copy2(src_img, os.path.join(base, f"{floor['key']}.jpg"))

    old_file = floor["file"]
    floor["file"] = f"/maps/{m['id']}/{floor['key']}.jpg"
    floor["width"] = new_w
    floor["height"] = new_h
    floor["transform"] = transform
    floor["alignedFrom"] = old_file
    lines.append(f"[OK] {name}: floor {floor['key']} {new_w}x{new_h} 点数={len(all_new_f)} "
                 f"rms={rms:.1f}px max={mx:.1f}px(wiki空间)")
    lines.append(f"    T_inv={transform}")
    return True


def main():
    only = set(sys.argv[1:])
    maps = load_maps()
    lines = []
    ok = 0
    for name, points in CONTROL_POINTS.items():
        if only and name not in only:
            continue
        m = next((x for x in maps if x["name"] == name), None)
        if m is None:
            lines.append(f"[FAIL] {name}: 无此图")
            continue
        img_path = os.path.join(NEW_DIR, FILE_BY_NAME[name])
        with Image.open(img_path) as im:
            w, h = im.size
        if calibrate_one(m, points, w, h, lines):
            ok += 1

    if ok:
        with open(DATA, "w", encoding="utf-8") as f:
            json.dump(maps, f, ensure_ascii=False, separators=(",", ":"))
        import shutil
        shutil.copy2(DATA, os.path.join(ROOT, "src", "main", "resources", "data", "maps.json"))

    text = "\n".join(lines)
    with open(REPORT, "w", encoding="utf-8") as f:
        f.write(text)
    print(text.encode("ascii", "replace").decode())


if __name__ == "__main__":
    sys.exit(main())
