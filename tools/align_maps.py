#!/usr/bin/env python3
"""把用户提供的高清底图配准到 wiki 坐标系。

原理:
  1. 用无头 Edge 把 wiki 各楼层 SVG 精确渲染为位图(1:1 像素)
  2. SIFT 特征匹配 高清图 <-> wiki 渲染图, RANSAC 求仿射变换 T: wiki像素 -> 高清图像素
  3. 选内点最多且覆盖度达标的楼层
  4. 变换写入 floor.transform=[a,b,c,d,tx,ty] + floor.width/height/file;
     标点(marker)与标定(calibration)保持 wiki 空间不动(前端渲染时按楼层变换)

幂等: 已对齐(带 transform)的图自动跳过。
"""
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import time

import cv2
import numpy as np
from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DATA = os.path.join(ROOT, "data", "maps.json")
NEW_MAP_DIR = os.path.join(ROOT, "src", "main", "resources", "data", "map")
RENDER_DIR = os.path.join(ROOT, "tools", "testdata", "render")
REPORT = os.path.join(ROOT, "tools", "testdata", "align_report.txt")
EDGE = r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe"

# 新图文件名(中文) -> wiki 地图名
FILE_TO_NAME = {
    "中心区.jpg": "中心区",
    "储备站.jpg": "储备站",
    "工厂.jpg": "工厂",
    "森林.jpg": "森林",
    "海关.jpg": "海关",
    "立交桥.jpg": "立交桥",
    "街区.jpg": "塔科夫街区",
}

MIN_INLIERS = 25
MIN_COVERAGE = 0.18
MAX_NEW_EDGE = 4096  # 新图长边降采样上限(匹配用), 变换会换算回原尺寸


def render_svg(url, out_png, w, h):
    """渲染 SVG 为 PNG。Edge 的 --screenshot 异步落盘, 需轮询等待。"""
    def size_ok():
        if not os.path.exists(out_png):
            return False
        try:
            with Image.open(out_png) as im:
                return im.size == (w, h)
        except Exception:  # noqa: BLE001
            return False

    if size_ok() and os.path.getsize(out_png) > 10000:
        return True
    if os.path.exists(out_png):
        try:
            os.remove(out_png)
        except OSError:
            pass

    profile = tempfile.mkdtemp(prefix="edge_render_")
    cmd = [
        EDGE, "--headless=new", "--disable-gpu", "--hide-scrollbars",
        "--force-device-scale-factor=1",
        f"--user-data-dir={profile}",
        f"--screenshot={out_png}", f"--window-size={w},{h}", url,
    ]
    try:
        subprocess.run(cmd, timeout=90, check=False,
                       stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    except Exception as e:  # noqa: BLE001
        print(f"    render fail: {e}")
        return False
    for _ in range(120):  # 最多等 30s
        if size_ok():
            return True
        time.sleep(0.25)
    return False


def imread_gray(path):
    """cv2.imread 不支持 Windows 中文路径, 用 fromfile+imdecode。"""
    try:
        data = np.fromfile(path, dtype=np.uint8)
        return cv2.imdecode(data, cv2.IMREAD_GRAYSCALE)
    except Exception:  # noqa: BLE001
        return None


def sift_features(img_gray, nfeatures=8000):
    sift = cv2.SIFT_create(nfeatures=nfeatures)
    return sift.detectAndCompute(img_gray, None)


def match_affine(render_gray, new_gray_full):
    """返回 (T 2x3, inliers, coverage) 或 None。T: render像素 -> new_full像素。"""
    # 新图降采样以加速
    h, w = new_gray_full.shape[:2]
    scale = 1.0
    if max(h, w) > MAX_NEW_EDGE:
        scale = MAX_NEW_EDGE / max(h, w)
        new_small = cv2.resize(new_gray_full, (int(w * scale), int(h * scale)),
                               interpolation=cv2.INTER_AREA)
    else:
        new_small = new_gray_full

    kp1, des1 = sift_features(render_gray)
    kp2, des2 = sift_features(new_small)
    if des1 is None or des2 is None or len(kp1) < 10 or len(kp2) < 10:
        return None
    bf = cv2.BFMatcher()
    try:
        knn = bf.knnMatch(des1, des2, k=2)
    except cv2.error:
        return None
    good = [m for m, n in (p for p in knn if len(p) == 2) if m.distance < 0.72 * n.distance]
    if len(good) < 12:
        return None
    src = np.float32([kp1[m.queryIdx].pt for m in good]).reshape(-1, 1, 2)
    dst = np.float32([kp2[m.trainIdx].pt for m in good]).reshape(-1, 1, 2)
    T, mask = cv2.estimateAffine2D(src, dst, method=cv2.RANSAC,
                                   ransacReprojThreshold=6.0, maxIters=5000)
    if T is None or mask is None:
        return None
    inliers = int(mask.sum())
    if inliers < MIN_INLIERS:
        return None
    # 覆盖度: 内点在渲染图上的分布面积占比
    in_pts = src[mask.ravel() == 1].reshape(-1, 2)
    x0, y0 = in_pts.min(axis=0)
    x1, y1 = in_pts.max(axis=0)
    rh, rw = render_gray.shape[:2]
    coverage = ((x1 - x0) * (y1 - y0)) / float(rw * rh)
    if coverage < MIN_COVERAGE:
        return None
    # 换算回新图原尺寸
    if scale != 1.0:
        T = T.copy()
        T[0] /= scale
        T[1] /= scale
    return T, inliers, coverage


def main():
    os.makedirs(RENDER_DIR, exist_ok=True)
    with open(DATA, encoding="utf-8") as f:
        maps = json.load(f)
    by_name = {m["name"]: m for m in maps}
    lines = []

    for fname, cn in FILE_TO_NAME.items():
        new_path = os.path.join(NEW_MAP_DIR, fname)
        if not os.path.exists(new_path):
            lines.append(f"[SKIP] {cn}: 新图不存在 {fname}")
            continue
        m = by_name.get(cn)
        if not m:
            lines.append(f"[SKIP] {cn}: maps.json 无此图")
            continue
        already = [fl for fl in m["floors"] if fl.get("transform")]
        if already:
            lines.append(f"[SKIP] {cn}: 已对齐 -> {already[0]['file']}")
            continue

        new_full = imread_gray(new_path)
        if new_full is None:
            lines.append(f"[FAIL] {cn}: 无法读取新图")
            continue
        new_h, new_w = new_full.shape[:2]

        best = None  # (inliers, floor, T, coverage)
        for fl in m["floors"]:
            w, h = int(fl["width"]), int(fl["height"])
            url = f"http://localhost:8080/maps/{m['id']}/{os.path.basename(fl['file'])}"
            out = os.path.join(RENDER_DIR, f"{m['id']}_{fl['key']}.png")
            if not render_svg(url, out, w, h):
                lines.append(f"  {cn}/floor {fl['key']}: 渲染失败")
                continue
            render_gray = imread_gray(out)
            if render_gray is None:
                continue
            r = match_affine(render_gray, new_full)
            if r is None:
                continue
            T, inl, cov = r
            lines.append(f"  {cn}/floor {fl['key']}: inliers={inl} coverage={cov:.2f}")
            if best is None or inl > best[0]:
                best = (inl, fl, T, cov)

        if best is None:
            lines.append(f"[FAIL] {cn}: 所有楼层均未匹配成功, 保留 wiki 底图")
            continue

        inl, fl, T, cov = best
        # 应用到 floor: 显示空间 = 高清图
        old_file = fl["file"]
        ext = os.path.splitext(old_file)[1]
        new_file = f"/maps/{m['id']}/{fl['key']}.jpg"
        dest_rel = os.path.join("static", "maps", m["id"], f"{fl['key']}.jpg")
        for base in (os.path.join(ROOT, "static", "maps", m["id"]),
                     os.path.join(ROOT, "src", "main", "resources", "static", "maps", m["id"])):
            os.makedirs(base, exist_ok=True)
            shutil.copy2(new_path, os.path.join(base, f"{fl['key']}.jpg"))
        fl["file"] = new_file
        fl["width"] = new_w
        fl["height"] = new_h
        fl["transform"] = [round(float(v), 10) for v in T.ravel()]
        fl["alignedFrom"] = old_file
        lines.append(f"[OK] {cn}: floor {fl['key']}({fl['name']}) -> {new_w}x{new_h} "
                     f"inliers={inl} coverage={cov:.2f} T={fl['transform']}")

    with open(DATA, "w", encoding="utf-8") as f:
        json.dump(maps, f, ensure_ascii=False, separators=(",", ":"))
    # 同步 jar 内置数据
    shutil.copy2(DATA, os.path.join(ROOT, "src", "main", "resources", "data", "maps.json"))

    text = "\n".join(lines)
    with open(REPORT, "w", encoding="utf-8") as f:
        f.write(text)
    print(text.encode("ascii", "replace").decode())


if __name__ == "__main__":
    sys.exit(main())
