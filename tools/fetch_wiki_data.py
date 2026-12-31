#!/usr/bin/env python3
"""抓取塔科夫中文 wiki 的地图数据，生成本地服务所需的数据文件。

产出:
  src/main/resources/data/maps.json          所有地图(楼层/标点/标定)
  src/main/resources/static/maps/<id>/<f>.svg  底图
  src/main/resources/static/icons/<name>       标点图标

数据来源: https://www.eftarkov.com/ (仅限个人本地使用)
"""
import json
import math
import os
import re
import sys
import time
import urllib.request

BASE = "https://www.eftarkov.com"
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, "src", "main", "resources")
DATA_DIR = os.path.join(RES, "data")
STATIC_MAPS = os.path.join(RES, "static", "maps")
STATIC_ICONS = os.path.join(RES, "static", "icons")

UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36"

MAPS = [
    ("653e6760052c01c1c805532f", "中心区", "Ground Zero"),
    ("55f2d3fd4bdc2d5f408b4567", "工厂", "Factory"),
    ("56f40101d2720b2a4d8b45d6", "海关", "Customs"),
    ("5704e3c2d2720bac5b8b4567", "森林", "Woods"),
    ("5704e4dad2720bb55b8b4567", "灯塔", "Lighthouse"),
    ("5704e554d2720bac5b8b456e", "海岸线", "Shoreline"),
    ("5714dbc024597771384a510d", "立交桥", "Interchange"),
    ("5704e5fad2720bc05b8b4567", "储备站", "Reserve"),
    ("5714dc692459777137212e12", "塔科夫街区", "Streets of Tarkov"),
    ("5b0fc42d86f7744a585f9105", "实验室", "Labs"),
    ("69af492a4819ea4ba10a69c5", "破冰船", "Icebreaker"),
    ("6733700029c367a3d40b02af", "迷宫", "The Labyrinth"),
    ("6abfb97d7cf98258c40ebf11", "末路", "End of the Line"),
    ("65cc8f81a9aac3e77d0cfd3e", "码头", "Terminal"),
]


def fetch(url, binary=False, retries=3):
    req = urllib.request.Request(url, headers={"User-Agent": UA})
    last = None
    for i in range(retries):
        try:
            with urllib.request.urlopen(req, timeout=60) as resp:
                data = resp.read()
                return data if binary else data.decode("utf-8", "replace")
        except Exception as e:  # noqa: BLE001
            last = e
            time.sleep(1.5 * (i + 1))
    raise RuntimeError(f"fetch failed: {url}: {last}")


# ---------------------------------------------------------------- JS 对象解析
def skip_ws(s, i):
    while i < len(s) and s[i] in " \t\r\n":
        i += 1
    return i


def parse_js_value(s, i):
    i = skip_ws(s, i)
    c = s[i]
    if c == "{":
        obj = {}
        i += 1
        while True:
            i = skip_ws(s, i)
            if s[i] == "}":
                return obj, i + 1
            if s[i] in "'\"":
                key, i = parse_js_value(s, i)
            else:
                m = re.match(r"[A-Za-z_$][\w$]*", s[i:])
                if not m:
                    raise ValueError(f"bad key at {i}: {s[i:i+60]!r}")
                key = m.group(0)
                i += len(m.group(0))
            i = skip_ws(s, i)
            assert s[i] == ":", f"expected : at {i}: {s[i:i+60]!r}"
            val, i = parse_js_value(s, i + 1)
            obj[key] = val
            i = skip_ws(s, i)
            if s[i] == ",":
                i += 1
    if c == "[":
        arr = []
        i += 1
        while True:
            i = skip_ws(s, i)
            if s[i] == "]":
                return arr, i + 1
            val, i = parse_js_value(s, i)
            arr.append(val)
            i = skip_ws(s, i)
            if s[i] == ",":
                i += 1
    if c in "'\"":
        quote = c
        i += 1
        out = []
        while s[i] != quote:
            if s[i] == "\\":
                out.append(s[i:i + 2])
                i += 2
            else:
                out.append(s[i])
                i += 1
        raw = "".join(out)
        try:
            return json.loads(f'"{raw}"'), i + 1
        except Exception:  # noqa: BLE001
            return raw, i + 1
    m = re.match(r"-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?", s[i:])
    if m:
        txt = m.group(0)
        return (float(txt) if "." in txt or "e" in txt.lower() else int(txt)), i + len(txt)
    for lit in ("true", "false", "null"):
        if s.startswith(lit, i):
            return {"true": True, "false": False, "null": None}[lit], i + len(lit)
    if s.startswith("Infinity", i):
        return float("inf"), i + 8
    if s.startswith("-Infinity", i):
        return float("-inf"), i + 9
    if s.startswith("NaN", i):
        return float("nan"), i + 3
    raise ValueError(f"cannot parse value at {i}: {s[i:i+80]!r}")


def strip_js_comments(s):
    out = []
    i = 0
    n = len(s)
    in_str = None
    while i < n:
        c = s[i]
        if in_str:
            out.append(c)
            if c == "\\":
                out.append(s[i + 1])
                i += 2
                continue
            if c == in_str:
                in_str = None
            i += 1
            continue
        if c in "'\"":
            in_str = c
            out.append(c)
            i += 1
            continue
        if c == "/" and i + 1 < n and s[i + 1] == "/":
            while i < n and s[i] != "\n":
                i += 1
            continue
        if c == "/" and i + 1 < n and s[i + 1] == "*":
            i += 2
            while i + 1 < n and not (s[i] == "*" and s[i + 1] == "/"):
                i += 1
            i += 2
            continue
        out.append(c)
        i += 1
    return "".join(out)


def extract_locator_configs(js_text):
    marker = "const locatorConfigs = {"
    idx = js_text.index(marker)
    start = idx + len("const locatorConfigs = ")
    cleaned = strip_js_comments(js_text)
    start = cleaned.index("const locatorConfigs = {") + len("const locatorConfigs = ")
    obj, _ = parse_js_value(cleaned, start)
    return obj


# ---------------------------------------------------------------- 页面 JSON
def extract_page_map_json(html, map_id):
    key = '{"mapId":"' + map_id + '"'
    idx = html.index(key)
    obj, _ = json.JSONDecoder().raw_decode(html[idx:])
    return obj


def save_file(path, data, binary=False):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    mode = "wb" if binary else "w"
    with open(path, mode, encoding=None if binary else "utf-8") as f:
        f.write(data)


def main():
    print("fetching interactive-map.js ...")
    js = fetch(f"{BASE}/assets/js/interactive-map.js")
    configs = extract_locator_configs(js)
    print(f"  locatorConfigs: {len(configs)} entries")

    # 别名 -> 真实 id (如工厂/实验室的旧 id)
    alias = {}
    for m in re.finditer(r"locatorConfigs\['([0-9a-f]{24})'\]\s*=\s*locatorConfigs\['([0-9a-f]{24})'\]", js):
        alias[m.group(1)] = m.group(2)

    result = []
    for map_id, cn, en in MAPS:
        print(f"fetching {cn} ({map_id}) ...")
        html = fetch(f"{BASE}/map/{map_id}")
        page = extract_page_map_json(html, map_id)
        floors = page.get("floors", [])
        markers = page.get("markers", [])
        print(f"  floors={len(floors)} markers={len(markers)}")

        calib = configs.get(map_id)
        if calib is None:
            for a, target in alias.items():
                if target == map_id and a in configs:
                    calib = configs[a]
                    break
        if calib is None:
            print(f"  !! no calibration for {map_id}")

        out_floors = []
        for fl in floors:
            src = fl.get("src", "")
            fname = os.path.basename(src)
            dest = os.path.join(STATIC_MAPS, map_id, fname)
            if not os.path.exists(dest):
                svg = fetch(BASE + src)
                save_file(dest, svg)
                time.sleep(0.2)
            out_floors.append({
                "key": str(fl.get("key")),
                "name": fl.get("name", ""),
                "file": f"/maps/{map_id}/{fname}",
                "width": fl.get("width"),
                "height": fl.get("height"),
            })

        # 图标
        for mk in markers:
            icon = mk.get("icon") or ""
            if icon.startswith("/uploads/"):
                fname = os.path.basename(icon.split("?")[0])
                dest = os.path.join(STATIC_ICONS, fname)
                if not os.path.exists(dest):
                    try:
                        data = fetch(BASE + icon, binary=True)
                        save_file(dest, data, binary=True)
                        time.sleep(0.1)
                    except Exception as e:  # noqa: BLE001
                        print(f"  icon skip {fname}: {e}")
                        continue
                mk["icon"] = f"/icons/{fname}"
            img = mk.get("image_url") or ""
            if img.startswith("/"):
                mk["image_url"] = BASE + img
            imgs = mk.get("image_urls") or []
            mk["image_urls"] = [BASE + u if u.startswith("/") else u for u in imgs]

        # 精简 marker 字段，减小数据体积
        def norm_area(pts):
            out = []
            for it in pts or []:
                if isinstance(it, dict):
                    out.append([it.get("x", 0), it.get("y", 0)])
                elif isinstance(it, (list, tuple)) and len(it) >= 2:
                    out.append([it[0], it[1]])
            return out

        slim = []
        for mk in markers:
            slim.append({
                "id": mk.get("id"),
                "floor": str(mk.get("floor_key", "1")),
                "category": mk.get("category", ""),
                "categoryPath": mk.get("category_path", ""),
                "title": mk.get("title", ""),
                "desc": mk.get("description") or "",
                "type": mk.get("marker_type", "point"),
                "x": float(mk.get("x") or 0),
                "y": float(mk.get("y") or 0),
                "icon": mk.get("icon") or "",
                "color": mk.get("color") or "",
                "showTitle": bool(mk.get("display_title")),
                "area": norm_area(mk.get("area_points")),
                "imageUrl": mk.get("image_url") or "",
                "taskId": mk.get("task_id") or "",
            })

        result.append({
            "id": map_id,
            "name": cn,
            "nameEn": en,
            "raid": "35分钟10-12人",
            "floors": out_floors,
            "markers": slim,
            "calibration": calib,
        })
        time.sleep(0.5)

    os.makedirs(DATA_DIR, exist_ok=True)
    out_path = os.path.join(DATA_DIR, "maps.json")

    def sanitize(o):
        if isinstance(o, float) and not math.isfinite(o):
            return None
        if isinstance(o, dict):
            return {k: sanitize(v) for k, v in o.items()}
        if isinstance(o, list):
            return [sanitize(v) for v in o]
        return o

    with open(out_path, "w", encoding="utf-8") as f:
        json.dump(sanitize(result), f, ensure_ascii=False, separators=(",", ":"))
    # 同步一份到项目根 data/，服务端优先读取外部文件（更新数据无需重新打包）
    ext_dir = os.path.join(ROOT, "data")
    os.makedirs(ext_dir, exist_ok=True)
    with open(os.path.join(ext_dir, "maps.json"), "w", encoding="utf-8") as f:
        json.dump(sanitize(result), f, ensure_ascii=False, separators=(",", ":"))
    size = os.path.getsize(out_path)
    total_mk = sum(len(m["markers"]) for m in result)
    no_calib = [m["name"] for m in result if not m["calibration"]]
    print(f"\nwrote {out_path} ({size/1024:.0f} KB), maps={len(result)}, markers={total_mk}")
    if no_calib:
        print(f"maps WITHOUT calibration: {no_calib}")


if __name__ == "__main__":
    sys.exit(main())
