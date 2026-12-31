/* 悬浮窗地图（Electron 置顶窗口内加载，透明背景、跟随定位） */
"use strict";

const $ = (id) => document.getElementById(id);

const state = {
  maps: [],
  detail: null, floor: null,
  scale: 1, tx: 0, ty: 0,
  minScale: 0.05, maxScale: 6,
  enabledCats: new Set(),
  taskEnabled: null,
  player: null,
  lastPosTime: 0,
  locatedOnce: false,
};

async function init() {
  try {
    const res = await fetch("/api/maps");
    state.maps = await res.json();
  } catch (e) {
    $("ov-status").textContent = "无法连接服务: " + e;
    return;
  }
  const last = localStorage.getItem("tarkov_map_last");
  const first = state.maps.find((m) => m.id === last) || state.maps[0];
  await loadMap(first.id);
  bindView();
  bindButtons();
  setInterval(pollLatest, 1500);
  setInterval(refreshHotkey, 10000);
  refreshHotkey();
  pollLatest();
}

async function refreshHotkey() {
  try {
    const r = await fetch("/api/config");
    const c = await r.json();
    $("ov-hotkey").textContent = c.overlayHotkey || "";
  } catch (e) { /* 服务未启动时忽略 */ }
}

async function loadMap(id) {
  const res = await fetch("/api/maps/" + id);
  if (!res.ok) return;
  state.detail = await res.json();
  loadCatFilter();
  const def = state.detail.floors.find((f) => f.key === "1") || state.detail.floors[0];
  setFloor(def.key, !state.locatedOnce);
}

function catGroup(marker) {
  const p = marker.categoryPath || marker.category || "其他";
  return p.includes(" - ") ? p.split(" - ")[0] : p;
}

/** 与主页面共用 localStorage 图层记忆（同源）：老图层沿用记忆值，新图层默认开 */
function loadCatFilter() {
  let saved = null;
  try { saved = JSON.parse(localStorage.getItem("tarkov_map_cats") || "null"); } catch (e) { saved = null; }
  const known = new Set(Array.isArray(saved?.known) ? saved.known
    : (Array.isArray(saved?.enabled) ? saved.enabled : []));
  const enabledSaved = new Set(Array.isArray(saved?.enabled) ? saved.enabled : []);
  state.enabledCats = new Set();
  const groups = new Set();
  state.detail.markers.forEach((m) => groups.add(catGroup(m)));
  groups.forEach((g) => {
    if (!known.has(g) || enabledSaved.has(g)) state.enabledCats.add(g);
  });

  let tsaved = null;
  try { tsaved = JSON.parse(localStorage.getItem("tarkov_map_tasks") || "null"); } catch (e) { tsaved = null; }
  const tKnown = new Set(Array.isArray(tsaved?.known) ? tsaved.known
    : (Array.isArray(tsaved?.enabled) ? tsaved.enabled : []));
  const tEnabled = new Set(Array.isArray(tsaved?.enabled) ? tsaved.enabled : []);
  state.taskEnabled = new Set();
  state.detail.markers.forEach((m) => {
    if (m.taskId && (m.categoryPath || "").startsWith("任务相关")) state.taskEnabled.add(m.taskId);
  });
  [...state.taskEnabled].forEach((id) => {
    if (tKnown.has(id) && !tEnabled.has(id)) state.taskEnabled.delete(id);
  });
}

function setFloor(key, fit) {
  const f = state.detail.floors.find((x) => x.key === key) || state.detail.floors[0];
  state.floor = f;
  const img = $("ov-floor");
  img.src = f.file;
  img.width = f.width;
  img.height = f.height;
  $("ov-world").style.width = f.width + "px";
  $("ov-world").style.height = f.height + "px";
  $("ov-areas").setAttribute("viewBox", `0 0 ${f.width} ${f.height}`);
  $("ov-areas").style.width = f.width + "px";
  $("ov-areas").style.height = f.height + "px";
  $("ov-mapname").textContent =
    `${state.detail.name} · ${f.name}` + (state.detail.nameEn ? ` · ${state.detail.nameEn}` : "");
  renderMarkers();
  if (fit) fitView(); else applyTransform();
}

/** wiki 像素 -> 高清底图显示空间（与主页面一致） */
function toDispX(x, y) {
  const t = state.floor && state.floor.transform;
  return t ? t[0] * x + t[1] * y + t[4] : x;
}
function toDispY(x, y) {
  const t = state.floor && state.floor.transform;
  return t ? t[2] * x + t[3] * y + t[5] : y;
}

function renderMarkers() {
  const layer = $("ov-markers");
  const svg = $("ov-areas");
  layer.innerHTML = "";
  svg.innerHTML = "";
  if (!state.detail || !state.floor) return;

  for (const m of state.detail.markers) {
    if (m.floor !== state.floor.key) continue;
    const g = catGroup(m);
    if (!state.enabledCats.has(g)) continue;
    if (g === "任务相关" && m.taskId && state.taskEnabled && !state.taskEnabled.has(m.taskId)) continue;

    if (m.type === "area" && m.area && m.area.length >= 3) {
      const poly = document.createElementNS("http://www.w3.org/2000/svg", "polygon");
      poly.setAttribute("points",
        m.area.map((p) => `${toDispX(p[0], p[1])},${toDispY(p[0], p[1])}`).join(" "));
      poly.setAttribute("fill", hexAlpha(m.color || "#f59e0b", 0.16));
      poly.setAttribute("stroke", m.color || "#f59e0b");
      poly.setAttribute("stroke-width", "2");
      svg.appendChild(poly);
      continue;
    }

    const el = document.createElement("div");
    el.className = "m";
    el.style.left = toDispX(m.x, m.y) + "px";
    el.style.top = toDispY(m.x, m.y) + "px";
    if (m.icon) {
      const img = document.createElement("img");
      img.src = m.icon;
      el.appendChild(img);
    } else {
      const dot = document.createElement("span");
      dot.className = "dot";
      dot.style.background = m.color || "#f59e0b";
      el.appendChild(dot);
    }
    layer.appendChild(el);
  }
}

function hexAlpha(hex, a) {
  const h = hex.replace("#", "");
  const v = h.length === 3 ? h.split("").map((c) => c + c).join("") : h;
  const n = parseInt(v, 16);
  if (Number.isNaN(n)) return `rgba(245,158,11,${a})`;
  return `rgba(${(n >> 16) & 255},${(n >> 8) & 255},${n & 255},${a})`;
}

function applyTransform() {
  $("ov-world").style.transform =
    `translate(${state.tx}px, ${state.ty}px) scale(${state.scale})`;
}

function fitView() {
  const vp = $("ov-view");
  const w = state.floor.width, h = state.floor.height;
  const s = Math.min(vp.clientWidth / w, vp.clientHeight / h) * 0.95;
  state.scale = clamp(s, state.minScale, state.maxScale);
  state.tx = (vp.clientWidth - w * state.scale) / 2;
  state.ty = (vp.clientHeight - h * state.scale) / 2;
  applyTransform();
}

function clamp(v, a, b) { return Math.max(a, Math.min(b, v)); }

function zoomAt(factor, cx, cy) {
  const vp = $("ov-view");
  const mx = cx ?? vp.clientWidth / 2;
  const my = cy ?? vp.clientHeight / 2;
  const ns = clamp(state.scale * factor, state.minScale, state.maxScale);
  const k = ns / state.scale;
  state.tx = mx - (mx - state.tx) * k;
  state.ty = my - (my - state.ty) * k;
  state.scale = ns;
  applyTransform();
}

function centerOnPlayer() {
  if (!state.player) return;
  const vp = $("ov-view");
  state.tx = vp.clientWidth / 2 - state.player.x * state.scale;
  state.ty = vp.clientHeight / 2 - state.player.y * state.scale;
  applyTransform();
}

function bindView() {
  const vp = $("ov-view");
  vp.addEventListener("wheel", (e) => {
    e.preventDefault();
    const r = vp.getBoundingClientRect();
    zoomAt(e.deltaY < 0 ? 1.2 : 1 / 1.2, e.clientX - r.left, e.clientY - r.top);
  }, { passive: false });

  let dragging = false, lx = 0, ly = 0;
  vp.addEventListener("pointerdown", (e) => {
    if (e.button !== 0) return;
    dragging = true; lx = e.clientX; ly = e.clientY;
    vp.classList.add("dragging");
    vp.setPointerCapture(e.pointerId);
  });
  vp.addEventListener("pointermove", (e) => {
    if (!dragging) return;
    state.tx += e.clientX - lx;
    state.ty += e.clientY - ly;
    lx = e.clientX; ly = e.clientY;
    applyTransform();
  });
  const stop = () => { dragging = false; vp.classList.remove("dragging"); };
  vp.addEventListener("pointerup", stop);
  vp.addEventListener("pointercancel", stop);
}

function bindButtons() {
  $("ov-center").addEventListener("click", centerOnPlayer);
  $("ov-hide").addEventListener("click", () => window.overlayApi?.hide());
  $("ov-quit").addEventListener("click", () => window.overlayApi?.quit());
  document.addEventListener("keydown", (e) => {
    if (e.key === "Escape") window.overlayApi?.hide();
  });
}

async function pollLatest() {
  try {
    const res = await fetch("/api/locate/latest");
    const data = await res.json();
    if (data.location && data.location.ok && data.positionTime > state.lastPosTime) {
      state.lastPosTime = data.positionTime;
      applyLocate(data.location);
    } else if (!data.location && !state.locatedOnce) {
      $("ov-status").textContent = "等待定位…（游戏内按 PrtSc 截图）";
    }
  } catch (e) { /* ignore */ }
}

async function applyLocate(r) {
  if (!state.detail || state.detail.id !== r.mapId) {
    await loadMap(r.mapId);
  }
  if (!state.floor || r.floor !== state.floor.key) setFloor(r.floor, false);

  const x = r.displayX ?? r.svgX;
  const y = r.displayY ?? r.svgY;
  state.player = { x, y, angle: r.arrowAngle ?? 0 };
  const pin = $("ov-player");
  pin.classList.remove("hidden");
  pin.style.left = x + "px";
  pin.style.top = y + "px";
  pin.querySelector("svg").style.transform = `rotate(${state.player.angle}deg)`;

  if (!state.locatedOnce) {
    // 首次定位：适配到可读缩放再居中
    const vp = $("ov-view");
    const fitS = Math.min(vp.clientWidth / state.floor.width,
                         vp.clientHeight / state.floor.height) * 0.95;
    state.scale = clamp(Math.max(fitS, 0.9), state.minScale, state.maxScale);
    state.locatedOnce = true;
  }
  centerOnPlayer();
  $("ov-status").textContent =
    `${r.mapName} · ${r.floorName} (${r.gameX}, ${r.gameZ})`;
}

init();
