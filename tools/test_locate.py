#!/usr/bin/env python3
"""端到端定位精度测试:
用 exits.json 的撤离点世界坐标反造截图文件名 -> POST /api/locate
1) 锁定地图(mapId): 与 wiki 标点像素位置比对, 测变换精度
2) 跨图自动识别: 真实地图是否进入候选前三, 测判图召回
"""
import json
import os
import urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
BASE = "http://localhost:8080"
OUT = os.path.join(ROOT, "tools", "testdata", "result.txt")

KEY_BY_NAME = {
    "工厂": "factory", "海关": "customs", "森林": "woods", "灯塔": "lighthouse",
    "海岸线": "shoreline", "储备站": "reserve", "立交桥": "interchange",
    "塔科夫街区": "streetsoftarkov", "实验室": "lab", "中心区": "groundzero",
}


def post(path, obj):
    req = urllib.request.Request(
        BASE + path, data=json.dumps(obj).encode(),
        headers={"Content-Type": "application/json"}, method="POST")
    with urllib.request.urlopen(req, timeout=10) as r:
        return json.load(r)


def main():
    maps = json.load(open(os.path.join(ROOT, "data", "maps.json"), encoding="utf-8"))
    exits = json.load(open(os.path.join(ROOT, "tools", "testdata", "exits.json"),
                           encoding="utf-8"))
    lines = []
    ok_locked = total_locked = 0
    ok_auto = total_auto = 0

    for m in maps:
        key = KEY_BY_NAME.get(m["name"])
        if not key or key not in exits or not m.get("calibration"):
            continue
        wiki_ext = {}
        for mk in m["markers"]:
            if (mk.get("categoryPath") or "").startswith("撤离点") and mk.get("title"):
                wiki_ext.setdefault(mk["title"].strip(), mk)
        seen = set()
        for e in exits[key]["extracts"]:
            name = e["name"].strip()
            if name not in wiki_ext or name in seen:
                continue
            seen.add(name)
            mk = wiki_ext[name]
            fn = (f"2026-08-30[17-30]_{e['x']:.2f}, {e['y']:.2f}, {e['z']:.2f}"
                  f"_0.0, 0.0, 0.0, 1.0_0.0 (0).png")

            # --- 1. 锁定地图 ---
            total_locked += 1
            r = post("/api/locate", {"filename": fn, "mapId": m["id"]})
            if not r.get("ok"):
                lines.append(f"[FAIL] locked {m['name']} {name}: {r.get('message')}")
            else:
                dist = ((r["svgX"] - mk["x"]) ** 2 + (r["svgY"] - mk["y"]) ** 2) ** 0.5
                floor_ok = r["floor"] == mk["floor"]
                good = dist < 60 and floor_ok
                if good:
                    ok_locked += 1
                lines.append(
                    f"[{'OK  ' if good else 'BAD '}] locked {m['name']:<6} {name:<26} "
                    f"dist={dist:6.1f}px floor={r['floor']}(wiki {mk['floor']})")

            # --- 2. 跨图自动识别 ---
            total_auto += 1
            r2 = post("/api/locate", {"filename": fn})
            if r2.get("ok"):
                in_top = any(c["mapId"] == m["id"] for c in (r2.get("candidates") or []))
                first = r2["mapId"] == m["id"]
                if in_top:
                    ok_auto += 1
                lines.append(
                    f"[{'OK  ' if first else 'WARN'}] auto   {m['name']:<6} {name:<26} "
                    f"first={r2['mapName']} top3_has_true={in_top}")
            else:
                lines.append(f"[FAIL] auto   {m['name']} {name}: {r2.get('message')}")

    r = post("/api/locate", {"filename": "Steam_Screenshot_2026.png"})
    lines.append(f"[{'OK  ' if not r.get('ok') else 'BAD '}] 无坐标文件名")
    r = post("/api/locate", {"filename": "2026-01-01[00-00]_99999.0, 0.0, 99999.0_0,0,0,1_0 (0).png"})
    lines.append(f"[{'OK  ' if not r.get('ok') else 'BAD '}] 越界坐标")

    # --- 3. 全图覆盖: 每张有世界坐标数据的图, 所有撤离点变换后是否落在
    #         wiki 撤离点标点附近(自动最近邻, 距离<=60px 视为命中) ---
    lines.append("\n--- nearest-marker validation (all maps with exits data) ---")
    for m in maps:
        key = KEY_BY_NAME.get(m["name"])
        if not key or key not in exits or not m.get("calibration"):
            continue
        wiki_pts = [(mk["x"], mk["y"], mk["title"])
                    for mk in m["markers"]
                    if (mk.get("categoryPath") or "").startswith("撤离点")]
        if not wiki_pts:
            continue
        hit = miss = 0
        misses = []
        seen = set()
        for e in exits[key]["extracts"]:
            fn = (f"2026-08-30[17-30]_{e['x']:.2f}, {e['y']:.2f}, {e['z']:.2f}"
                  f"_0.0, 0.0, 0.0, 1.0_0.0 (0).png")
            r = post("/api/locate", {"filename": fn, "mapId": m["id"]})
            if not r.get("ok"):
                miss += 1
                continue
            d, title = min(
                (((r["svgX"] - px) ** 2 + (r["svgY"] - py) ** 2) ** 0.5, t)
                for px, py, t in wiki_pts)
            tag = f"{e['name']}->{title}"
            if d <= 60:
                hit += 1
                if tag not in seen:
                    seen.add(tag)
            else:
                miss += 1
                if len(misses) < 3:
                    misses.append(f"{tag} d={d:.0f}")
        lines.append(
            f"[{'OK  ' if hit >= max(1, int(0.6 * (hit + miss))) else 'BAD '}] "
            f"{m['name']:<8} hit={hit} miss={miss} sample_misses={'; '.join(misses)}")

    lines.append(f"\nlocked accuracy : {ok_locked}/{total_locked} (dist<60px & floor)")
    lines.append(f"auto recall@top3: {ok_auto}/{total_auto}")
    text = "\n".join(lines)
    with open(OUT, "w", encoding="utf-8") as f:
        f.write(text)
    print(text.encode("ascii", "replace").decode())


if __name__ == "__main__":
    main()
