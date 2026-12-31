/* 塔科夫本地地图 - 前端 */
"use strict";

const $ = (id) => document.getElementById(id);

const state = {
  maps: [],            // /api/maps 列表
  detail: null,        // 当前地图完整数据
  floor: null,         // 当前楼层 {key,name,file,width,height}
  scale: 1, tx: 0, ty: 0,
  minScale: 0.05, maxScale: 6,
  enabledCats: new Set(),
  player: null,        // {mapId,floor,svgX,svgY,arrowAngle,gameX,gameY,gameZ}
  auto: false, autoTimer: null, lastPosTime: 0,
  popupMarker: null,
  config: null,                       // /api/config 运行时配置
  myId: "",                           // 联机 ID
  friends: new Map(),                 // 其他玩家位置 id -> PlayerState
};

const LS = {
  map: "tarkov_map_last",
  cats: "tarkov_map_cats",
  tasks: "tarkov_map_tasks",
  scale: "tarkov_map_scale",
  pid: "tarkov_map_player_id",
};

// ------------------------------------------------------------------ init
async function init() {
  bindIdDialog();
  try {
    const res = await fetch("/api/maps");
    state.maps = await res.json();
  } catch (e) {
    $("loading").textContent = "无法连接服务: " + e;
    return;
  }
  try {
    const c = await fetch("/api/config");
    state.config = await c.json();
  } catch (e) { state.config = {}; }
  const sel = $("map-select");
  state.maps.forEach((m) => {
    const o = document.createElement("option");
    o.value = m.id;
    o.textContent = `${m.name} · ${m.nameEn}`;
    sel.appendChild(o);
  });
  sel.addEventListener("change", () => loadMap(sel.value));

  const last = localStorage.getItem(LS.map);
  const first = state.maps.find((m) => m.id === last) || state.maps[0];
  await loadMap(first.id);
  $("loading").classList.add("hidden");

  bindViewport();
  bindAuto();
  bindControls();
  bindSettings();
  pollPlayers();
  setInterval(pollPlayers, 2000);
}

async function loadMap(id) {
  $("map-select").value = id;
  localStorage.setItem(LS.map, id);
  const res = await fetch("/api/maps/" + id);
  if (!res.ok) {
    toast("地图加载失败", true);
    return;
  }
  state.detail = await res.json();
  hidePopup();
  renderFloorBar();
  renderCategories();
  renderMeta();
  const defaultFloor = state.detail.floors.find((f) => f.key === "1") || state.detail.floors[0];
  setFloor(defaultFloor.key);
  // 若玩家在本图，恢复图钉
  if (state.player && state.player.mapId === id) {
    showPlayer(state.player, false);
  } else {
    $("player-pin").classList.add("hidden");
    $("zoom-player").classList.add("hidden");
    state.player = null;
  }
}

function renderFloorBar() {
  const bar = $("floor-bar");
  bar.innerHTML = "";
  state.detail.floors.forEach((f) => {
    const b = document.createElement("button");
    b.textContent = f.name;
    b.dataset.key = f.key;
    b.addEventListener("click", () => setFloor(f.key));
    bar.appendChild(b);
  });
}

function setFloor(key) {
  const f = state.detail.floors.find((x) => x.key === key) || state.detail.floors[0];
  state.floor = f;
  [...$("floor-bar").children].forEach((b) =>
    b.classList.toggle("active", b.dataset.key === f.key));
  const img = $("floor-img");
  img.src = f.file;
  img.width = f.width;
  img.height = f.height;
  $("world").style.width = f.width + "px";
  $("world").style.height = f.height + "px";
  $("area-layer").setAttribute("viewBox", `0 0 ${f.width} ${f.height}`);
  $("area-layer").style.width = f.width + "px";
  $("area-layer").style.height = f.height + "px";
  hidePopup();
  renderMarkers();
  renderFriends();
  fitView();
}

// ------------------------------------------------------------------ categories
function catGroup(marker) {
  const p = marker.categoryPath || marker.category || "其他";
  return p.includes(" - ") ? p.split(" - ")[0] : p;
}

/** wiki 像素 -> 当前楼层显示空间(高清底图) */
function toDispX(x, y) {
  const t = state.floor && state.floor.transform;
  return t ? t[0] * x + t[1] * y + t[4] : x;
}
function toDispY(x, y) {
  const t = state.floor && state.floor.transform;
  return t ? t[2] * x + t[3] * y + t[5] : y;
}

function renderCategories() {
  const groups = new Map();
  state.detail.markers.forEach((m) => {
    const g = catGroup(m);
    if (!groups.has(g)) groups.set(g, { count: 0, color: m.color || "#888" });
    groups.get(g).count++;
  });

  // 图层记忆: 已知图层沿用记忆值，新出现的图层默认开启
  let saved = null;
  try {
    saved = JSON.parse(localStorage.getItem(LS.cats) || "null");
  } catch (e) { saved = null; }
  const known = new Set(Array.isArray(saved?.known) ? saved.known : (Array.isArray(saved?.enabled) ? saved.enabled : []));
  const enabledSaved = new Set(Array.isArray(saved?.enabled) ? saved.enabled : []);
  state.enabledCats = new Set();
  state.knownCats = new Set(known);
  groups.forEach((_, g) => {
    state.knownCats.add(g);
    if (!known.has(g) || enabledSaved.has(g)) state.enabledCats.add(g);
  });

  const list = $("cat-list");
  list.innerHTML = "";
  // 任务相关点位按任务分组，支持只显示选定任务
  const taskGroups = new Map();
  state.detail.markers.forEach((m) => {
    if (m.taskId && (m.categoryPath || "").startsWith("任务相关")) {
      const t = taskGroups.get(m.taskId) || { name: m.title || m.taskId, count: 0 };
      t.count++;
      taskGroups.set(m.taskId, t);
    }
  });
  [...groups.entries()].sort((a, b) => b[1].count - a[1].count).forEach(([g, info]) => {
    const row = document.createElement("label");
    row.className = "cat-row" + (g === "任务相关" && taskGroups.size ? " has-sub" : "");
    const cb = document.createElement("input");
    cb.type = "checkbox";
    cb.checked = state.enabledCats.has(g);
    cb.addEventListener("change", () => {
      if (cb.checked) state.enabledCats.add(g); else state.enabledCats.delete(g);
      saveCats();
      renderMarkers();
    });
    const dot = document.createElement("span");
    dot.className = "dot";
    dot.style.background = info.color;
    const name = document.createElement("span");
    name.textContent = g;
    const cnt = document.createElement("span");
    cnt.className = "cnt";
    cnt.textContent = info.count;
    row.append(cb, dot, name, cnt);
    list.appendChild(row);
    if (g === "任务相关" && taskGroups.size) buildTaskSub(list, taskGroups);
  });
}

/** 任务子筛选: 只勾选当前在做的任务, 对应点位才显示 */
function buildTaskSub(container, taskGroups) {
  let saved = null;
  try { saved = JSON.parse(localStorage.getItem(LS.tasks) || "null"); } catch (e) { saved = null; }
  const known = new Set(Array.isArray(saved?.known) ? saved.known
    : (Array.isArray(saved?.enabled) ? saved.enabled : []));
  const enabledSaved = new Set(Array.isArray(saved?.enabled) ? saved.enabled : []);
  state.knownTasks = new Set(known);
  state.taskEnabled = new Set();
  taskGroups.forEach((_, id) => {
    state.knownTasks.add(id);
    if (!known.has(id) || enabledSaved.has(id)) state.taskEnabled.add(id);
  });

  const sub = document.createElement("div");
  sub.className = "task-sub";

  const search = document.createElement("input");
  search.className = "task-search";
  search.placeholder = "搜索任务…";

  const acts = document.createElement("div");
  acts.className = "task-acts";
  const btnAll = document.createElement("button");
  btnAll.textContent = "全选";
  const btnNone = document.createElement("button");
  btnNone.textContent = "清空";
  acts.append(btnAll, btnNone);

  const listBox = document.createElement("div");
  listBox.className = "task-list";
  const rows = [];
  [...taskGroups.entries()]
    .sort((a, b) => b[1].count - a[1].count)
    .forEach(([id, t]) => {
      const r = document.createElement("label");
      r.className = "task-row";
      const cb = document.createElement("input");
      cb.type = "checkbox";
      cb.checked = state.taskEnabled.has(id);
      cb.addEventListener("change", () => {
        if (cb.checked) state.taskEnabled.add(id); else state.taskEnabled.delete(id);
        saveTaskState();
        renderMarkers();
      });
      const nm = document.createElement("span");
      nm.className = "t-name";
      nm.textContent = t.name;
      nm.title = t.name;
      const cnt = document.createElement("span");
      cnt.className = "cnt";
      cnt.textContent = t.count;
      r.append(cb, nm, cnt);
      rows.push({ el: r, name: t.name, cb });
      listBox.appendChild(r);
    });

  search.addEventListener("input", () => {
    const q = search.value.trim().toLowerCase();
    rows.forEach(({ el, name }) => {
      el.style.display = !q || name.toLowerCase().includes(q) ? "" : "none";
    });
  });
  const setAll = (on) => {
    rows.forEach(({ cb }) => { cb.checked = on; });
    taskGroups.forEach((_, id) => { if (on) state.taskEnabled.add(id); else state.taskEnabled.delete(id); });
    saveTaskState();
    renderMarkers();
  };
  btnAll.addEventListener("click", () => setAll(true));
  btnNone.addEventListener("click", () => setAll(false));

  sub.append(search, acts, listBox);
  container.appendChild(sub);
}

function saveTaskState() {
  localStorage.setItem(LS.tasks, JSON.stringify({
    enabled: [...(state.taskEnabled || [])],
    known: [...(state.knownTasks || [])],
  }));
}

function saveCats() {
  localStorage.setItem(LS.cats, JSON.stringify({
    enabled: [...state.enabledCats],
    known: [...(state.knownCats || [])],
  }));
}

function renderMarkers() {
  const layer = $("marker-layer");
  const svg = $("area-layer");
  layer.innerHTML = "";
  svg.innerHTML = "";
  if (!state.detail || !state.floor) return;

  for (const m of state.detail.markers) {
    if (m.floor !== state.floor.key) continue;
    const g = catGroup(m);
    if (!state.enabledCats.has(g)) continue;
    // 任务点位: 只显示选定的任务
    if (g === "任务相关" && m.taskId && state.taskEnabled && !state.taskEnabled.has(m.taskId)) continue;
    const dx = toDispX(m.x, m.y);
    const dy = toDispY(m.x, m.y);

    if (m.type === "area" && m.area && m.area.length >= 3) {
      const poly = document.createElementNS("http://www.w3.org/2000/svg", "polygon");
      poly.setAttribute("points",
        m.area.map((p) => `${toDispX(p[0], p[1])},${toDispY(p[0], p[1])}`).join(" "));
      poly.setAttribute("fill", hexAlpha(m.color || "#f59e0b", 0.18));
      poly.setAttribute("stroke", m.color || "#f59e0b");
      poly.setAttribute("stroke-width", "2");
      svg.appendChild(poly);
      continue;
    }

    const el = document.createElement("div");
    el.className = "marker";
    el.style.left = dx + "px";
    el.style.top = dy + "px";
    if (m.icon) {
      const img = document.createElement("img");
      img.src = m.icon;
      img.loading = "lazy";
      img.alt = m.title || "";
      el.appendChild(img);
    } else {
      const dot = document.createElement("span");
      dot.className = "fallback";
      dot.style.background = m.color || "#f59e0b";
      el.appendChild(dot);
    }
    // 任务/钥匙刷点固定显示文字，其余按标点自身的 showTitle
    const showLbl = m.showTitle || g === "任务相关" || g === "钥匙刷新点";
    if (showLbl && m.title) {
      const lbl = document.createElement("span");
      lbl.className = "lbl";
      lbl.textContent = m.title;
      el.appendChild(lbl);
    }
    el.addEventListener("click", (ev) => {
      if (dragJustEnded) return;
      ev.stopPropagation();
      openPopup(m, ev.clientX, ev.clientY);
    });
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

function renderMeta() {
  const m = state.detail;
  $("map-meta").innerHTML =
    `${m.name} / ${m.nameEn} · ${m.raid || ""}<br>` +
    `标点 ${m.markers.length} 个 · 楼层 ${m.floors.length} 层` +
    (m.calibration ? "" : "<br>⚠ 该图暂无定位标定");
}

// ------------------------------------------------------------------ viewport
function applyTransform() {
  $("world").style.transform =
    `translate(${state.tx}px, ${state.ty}px) scale(${state.scale})`;
  if (state.popupMarker) repositionPopup();
}

function fitView() {
  const vp = $("viewport");
  const w = state.floor.width, h = state.floor.height;
  const s = Math.min(vp.clientWidth / w, vp.clientHeight / h) * 0.96;
  state.scale = clamp(s, state.minScale, state.maxScale);
  state.tx = (vp.clientWidth - w * state.scale) / 2;
  state.ty = (vp.clientHeight - h * state.scale) / 2;
  applyTransform();
}

function clamp(v, a, b) { return Math.max(a, Math.min(b, v)); }

function zoomAt(factor, cx, cy) {
  const vp = $("viewport");
  const mx = cx ?? vp.clientWidth / 2;
  const my = cy ?? vp.clientHeight / 2;
  const ns = clamp(state.scale * factor, state.minScale, state.maxScale);
  const k = ns / state.scale;
  state.tx = mx - (mx - state.tx) * k;
  state.ty = my - (my - state.ty) * k;
  state.scale = ns;
  applyTransform();
}

// 拖拽收尾时浏览器会向按下/抬起的元素补发一次 click，置位以忽略它，避免误开标点弹窗
let dragJustEnded = false;

function bindViewport() {
  const vp = $("viewport");
  vp.addEventListener("wheel", (e) => {
    if (e.target.closest("#settings-mask") || e.target.closest("#id-mask") || e.target.closest("#popup")) return;
    e.preventDefault();
    const r = vp.getBoundingClientRect();
    zoomAt(e.deltaY < 0 ? 1.18 : 1 / 1.18, e.clientX - r.left, e.clientY - r.top);
  }, { passive: false });

  let dragging = false, lx = 0, ly = 0, moved = false;
  vp.addEventListener("pointerdown", (e) => {
    if (e.button !== 0) return;
    dragJustEnded = false;
    // 交互控件上不启动拖拽，保证设置面板/缩放按钮/弹窗的点击正常
    if (e.target.closest("button, input, select, textarea, a, #popup, #settings-mask, #id-mask")) return;
    dragging = true; moved = false;
    lx = e.clientX; ly = e.clientY;
    vp.classList.add("dragging");
  });
  // move/up 挂在 window 上代替 setPointerCapture：指针捕获会把 click 重定向到视口，
  // 导致视口内所有按钮与标点都点不动（设置面板、缩放按钮、标点弹窗全部失效）
  window.addEventListener("pointermove", (e) => {
    if (!dragging) return;
    const dx = e.clientX - lx, dy = e.clientY - ly;
    if (Math.abs(dx) + Math.abs(dy) > 3) moved = true;
    state.tx += dx; state.ty += dy;
    lx = e.clientX; ly = e.clientY;
    applyTransform();
  });
  window.addEventListener("pointerup", (e) => {
    if (!dragging) return;
    dragging = false;
    vp.classList.remove("dragging");
    if (moved) { dragJustEnded = true; return; }
    if (!e.target.closest(".marker") && !e.target.closest("#popup")) hidePopup();
  });
  window.addEventListener("pointercancel", () => {
    dragging = false; vp.classList.remove("dragging");
  });
}

function bindControls() {
  $("zoom-in").addEventListener("click", () => zoomAt(1.3));
  $("zoom-out").addEventListener("click", () => zoomAt(1 / 1.3));
  $("zoom-reset").addEventListener("click", fitView);
  $("zoom-player").addEventListener("click", centerOnPlayer);
  $("cat-all").addEventListener("click", () => setAllCats(true));
  $("cat-none").addEventListener("click", () => setAllCats(false));
  bindScaleControls();
}

/** 标识/文字大小滑杆 */
function bindScaleControls() {
  const mk = $("mk-scale");
  const tx = $("tx-scale");
  let saved = null;
  try { saved = JSON.parse(localStorage.getItem(LS.scale) || "null"); } catch (e) { saved = null; }
  if (saved) {
    if (saved.mk) mk.value = saved.mk;
    if (saved.tx) tx.value = saved.tx;
  }
  const apply = () => {
    const root = document.documentElement;
    root.style.setProperty("--mk", mk.value);
    root.style.setProperty("--tx", tx.value);
    $("mk-val").textContent = Number(mk.value).toFixed(1) + "×";
    $("tx-val").textContent = Number(tx.value).toFixed(1) + "×";
    localStorage.setItem(LS.scale, JSON.stringify({ mk: mk.value, tx: tx.value }));
  };
  mk.addEventListener("input", apply);
  tx.addEventListener("input", apply);
  apply();
}

function setAllCats(on) {
  [...$("cat-list").querySelectorAll(".cat-row input")].forEach((cb) => {
    cb.checked = on;
    const g = cb.parentElement.querySelector("span:nth-of-type(2)").textContent;
    if (on) state.enabledCats.add(g); else state.enabledCats.delete(g);
  });
  saveCats();
  renderMarkers();
}

// ------------------------------------------------------------------ popup
function openPopup(m, clientX, clientY) {
  const p = $("popup");
  p.innerHTML = "";
  const close = document.createElement("button");
  close.className = "close";
  close.textContent = "✕";
  close.addEventListener("click", hidePopup);
  const h = document.createElement("h3");
  h.textContent = m.title || m.category || "标记";
  const cat = document.createElement("div");
  cat.className = "cat";
  cat.textContent = (m.categoryPath || m.category || "") +
    (m.floor ? ` · ${floorName(m.floor)}` : "");
  p.append(close, h, cat);
  if (m.desc) {
    const d = document.createElement("p");
    d.textContent = m.desc;
    p.appendChild(d);
  }
  if (m.imageUrl) {
    const img = document.createElement("img");
    img.src = m.imageUrl;
    img.loading = "lazy";
    p.appendChild(img);
  }
  if (m.taskId) {
    const a = document.createElement("a");
    a.href = "https://www.eftarkov.com/task/" + m.taskId;
    a.target = "_blank";
    a.textContent = "查看任务详情 →";
    p.appendChild(a);
  }
  p.classList.remove("hidden");
  state.popupMarker = m;
  const vp = $("viewport").getBoundingClientRect();
  let x = clientX - vp.left + 14;
  let y = clientY - vp.top + 14;
  x = clamp(x, 8, vp.width - 296);
  y = clamp(y, 8, vp.height - 220);
  p.style.left = x + "px";
  p.style.top = y + "px";
}

function repositionPopup() {
  if (!state.popupMarker || !state.floor) return;
  const m = state.popupMarker;
  const vp = $("viewport");
  const sx = state.tx + toDispX(m.x, m.y) * state.scale;
  const sy = state.ty + toDispY(m.x, m.y) * state.scale;
  const p = $("popup");
  let x = sx + 18, y = sy + 18;
  x = clamp(x, 8, vp.clientWidth - 296);
  y = clamp(y, 8, Math.max(8, vp.clientHeight - 220));
  p.style.left = x + "px";
  p.style.top = y + "px";
}

function hidePopup() {
  $("popup").classList.add("hidden");
  state.popupMarker = null;
}

function floorName(key) {
  const f = state.detail?.floors.find((x) => x.key === key);
  return f ? f.name : key;
}

// ------------------------------------------------------------------ locate
/** 自动定位默认开启：打开页面即轮询服务端，取截图目录取最新截图的结果 */
function bindAuto() {
  $("auto-btn").addEventListener("click", toggleAuto);
  startAuto();
}

function startAuto() {
  if (state.auto) return;
  state.auto = true;
  $("auto-btn").classList.add("on");
  $("auto-btn").textContent = "自动定位中…";
  pollLatest(true);
  state.autoTimer = setInterval(() => pollLatest(false), 1500);
}

function toggleAuto() {
  if (state.auto) {
    state.auto = false;
    clearInterval(state.autoTimer);
    state.autoTimer = null;
    $("auto-btn").classList.remove("on");
    $("auto-btn").textContent = "自动定位";
    setStatus("");
  } else {
    startAuto();
  }
}

function handleLocateResult(r, auto) {
  if (!r || !r.ok) {
    setStatus((r && r.message) || "定位失败", true);
    if (!auto) toast((r && r.message) || "定位失败", true);
    return;
  }
  setStatus(`${r.message === "定位成功" ? "" : r.message + " · "}${r.mapName} · ${r.floorName} (${r.gameX}, ${r.gameZ})`, false);

  if (!state.detail || state.detail.id !== r.mapId) {
    loadMap(r.mapId).then(() => applyLocate(r, auto));
  } else {
    applyLocate(r, auto);
  }
}

function applyLocate(r, auto) {
  if (r.floor !== state.floor.key) setFloor(r.floor);
  const player = {
    mapId: r.mapId, floor: r.floor,
    svgX: r.displayX ?? r.svgX, svgY: r.displayY ?? r.svgY, arrowAngle: r.arrowAngle ?? 0,
    gameX: r.gameX, gameY: r.gameY, gameZ: r.gameZ,
    conf: r.confidence,
  };
  showPlayer(player, !auto || needRecenter(player));
  pushMyState();
  toast(`${auto ? "已自动定位" : "已定位"}：${r.gameX}, ${r.gameY}, ${r.gameZ}`);
}

function needRecenter(player) {
  // 图钉不在视野内则重新居中
  const vp = $("viewport");
  const sx = state.tx + player.svgX * state.scale;
  const sy = state.ty + player.svgY * state.scale;
  return sx < 40 || sy < 40 || sx > vp.clientWidth - 40 || sy > vp.clientHeight - 40;
}

function showPlayer(p, center) {
  state.player = p;
  const pin = $("player-pin");
  pin.classList.remove("hidden");
  pin.style.left = p.svgX + "px";
  pin.style.top = p.svgY + "px";
  const svg = pin.querySelector("svg");
  svg.style.transform = `rotate(${p.arrowAngle}deg)`;
  refreshPlayerLabel();
  $("zoom-player").classList.remove("hidden");
  if (center) centerOnPlayer();
}

/** 箭头下方文字：ID + 坐标 */
function refreshPlayerLabel() {
  if (!state.player) return;
  $("player-label").textContent =
    `${state.myId || "我"} (${state.player.gameX}, ${state.player.gameZ})`;
}

function centerOnPlayer() {
  if (!state.player) return;
  const vp = $("viewport");
  const target = clamp(Math.max(state.scale, 0.9), state.minScale, state.maxScale);
  state.scale = target;
  state.tx = vp.clientWidth / 2 - state.player.svgX * target;
  state.ty = vp.clientHeight / 2 - state.player.svgY * target;
  applyTransform();
}

async function pollLatest(initial) {
  try {
    const res = await fetch("/api/locate/latest");
    const data = await res.json();
    if (data.location && data.location.ok && data.positionTime > state.lastPosTime) {
      state.lastPosTime = data.positionTime;
      handleLocateResult(data.location, true);
    } else if (initial && !data.location) {
      setStatus("等待新截图…（游戏内按 PrtSc 截图）");
    }
  } catch (e) { /* ignore */ }
}

// ------------------------------------------------------------------ multiplayer
/** 进入网页即弹出 ID 输入框（预填上次的 ID），Enter 或按钮确认 */
function bindIdDialog() {
  const inp = $("id-input");
  inp.value = localStorage.getItem(LS.pid) || "";
  $("id-mask").classList.remove("hidden");
  const confirm = () => {
    const id = inp.value.trim();
    if (!id) return;
    state.myId = id;
    localStorage.setItem(LS.pid, id);
    $("id-mask").classList.add("hidden");
    refreshPlayerLabel();
    pushMyState();
    inp.blur();
  };
  $("id-ok").addEventListener("click", confirm);
  inp.addEventListener("keydown", (e) => {
    if (e.key === "Enter") confirm();
  });
}

/** 定位成功后把自己的位置上报服务器，队友进入地图即可看到 */
function pushMyState() {
  const p = state.player;
  if (!state.myId || !p) return;
  fetch("/api/players/locate", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({
      id: state.myId, mapId: p.mapId, floor: p.floor,
      x: p.svgX, y: p.svgY, arrowAngle: p.arrowAngle,
      gameX: p.gameX, gameY: p.gameY, gameZ: p.gameZ,
    }),
  }).catch(() => {});
}

async function pollPlayers() {
  try {
    const res = await fetch("/api/players");
    const list = await res.json();
    state.friends = new Map();
    (Array.isArray(list) ? list : []).forEach((p) => {
      if (p && p.id && p.id !== state.myId) state.friends.set(p.id, p);
    });
    renderFriends();
  } catch (e) { /* ignore */ }
}

function renderFriends() {
  const layer = $("friends-layer");
  layer.innerHTML = "";
  if (!state.detail || !state.floor) return;
  for (const p of state.friends.values()) {
    if (p.mapId !== state.detail.id || p.floor !== state.floor.key) continue;
    const el = document.createElement("div");
    el.className = "friend-pin";
    el.style.left = p.x + "px";
    el.style.top = p.y + "px";
    el.innerHTML =
      `<svg viewBox="0 0 40 40" width="40" height="40" style="transform:rotate(${p.arrowAngle || 0}deg)">` +
      `<circle cx="20" cy="20" r="16" fill="rgba(34,197,94,.25)" stroke="#22c55e" stroke-width="2"/>` +
      `<path d="M20 6 L26 24 L20 20 L14 24 Z" fill="#fff" stroke="#16a34a" stroke-width="1.5"/></svg>` +
      `<div class="label"></div>`;
    el.querySelector(".label").textContent =
      `${p.id} (${p.gameX ?? "?"}, ${p.gameZ ?? "?"})`;
    layer.appendChild(el);
  }
}

// ------------------------------------------------------------------ hotkey
/** 事件 -> 组合键字符串（与录制器、Electron accelerator 同格式），修饰键单独按下返回 null */
function comboFromEvent(e) {
  const key = e.key;
  if (key === "Control" || key === "Alt" || key === "Shift" || key === "Meta") return null;
  const mods = [];
  if (e.ctrlKey) mods.push("Ctrl");
  if (e.altKey) mods.push("Alt");
  if (e.shiftKey) mods.push("Shift");
  if (e.metaKey) mods.push("Super");
  let k = key;
  if (k === " ") k = "Space";
  else if (k.startsWith("Arrow")) k = k.slice(5);
  else if (k.length === 1) k = k.toUpperCase();
  return [...mods, k].join("+");
}

// ------------------------------------------------------------------ settings
function bindSettings() {
  $("settings-btn").addEventListener("click", openSettings);
  $("set-close").addEventListener("click", () => $("settings-mask").classList.add("hidden"));
  $("set-detect").addEventListener("click", detectDirs);
  $("set-save").addEventListener("click", saveSettings);
  $("set-overlay-hk").addEventListener("click", (e) => recordHotkey(e.currentTarget));
}

function openSettings() {
  const c = state.config || {};
  $("set-dir").value = c.screenshotsDirOverridden ? (c.screenshotsDir || "") : "";
  $("set-overlay-hk").textContent = c.overlayHotkey || "Ctrl+Alt+M";
  $("detect-list").classList.add("hidden");
  $("set-status").textContent = "";
  $("set-status").classList.remove("err");
  $("settings-mask").classList.remove("hidden");
}

async function detectDirs() {
  const btn = $("set-detect");
  btn.textContent = "识别中…";
  btn.disabled = true;
  try {
    const res = await fetch("/api/config/detect-screenshots", { method: "POST" });
    const data = await res.json();
    renderDetect(data.candidates || []);
  } catch (e) {
    setSetStatus("识别失败: " + e, true);
  } finally {
    btn.textContent = "自动识别";
    btn.disabled = false;
  }
}

function renderDetect(list) {
  const box = $("detect-list");
  box.innerHTML = "";
  if (!list.length) {
    box.innerHTML = '<div class="detect-empty">未找到候选目录，可手动填写</div>';
  }
  list.forEach((c) => {
    const row = document.createElement("div");
    row.className = "detect-item";
    const p = document.createElement("span");
    p.className = "p";
    p.textContent = c.path;
    p.title = c.path;
    const tag = document.createElement("span");
    tag.className = "tag" + (c.supported ? "" : " bad");
    tag.textContent = c.supported ? `可定位 · ${c.coordFiles} 张`
      : (c.exists ? (c.note ? "无坐标" : "不可用") : "不存在");
    row.append(p, tag);
    if (c.note) row.title = (row.title ? row.title + " — " : "") + c.note;
    if (c.exists) {
      row.addEventListener("click", () => { $("set-dir").value = c.path; });
    } else {
      row.style.opacity = ".5";
      row.style.cursor = "default";
    }
    box.appendChild(row);
  });
  box.classList.remove("hidden");
}

/** 点击后按键录制热键（任意键或组合键）；Esc 取消 */
function recordHotkey(btn) {
  const prev = btn.textContent;
  btn.textContent = "请按下新按键…（Esc 取消）";
  btn.classList.add("recording");
  const stop = () => {
    document.removeEventListener("keydown", handler, true);
    btn.classList.remove("recording");
  };
  const handler = (e) => {
    e.preventDefault();
    e.stopPropagation();
    if (e.key === "Escape") { stop(); btn.textContent = prev; return; }
    const combo = comboFromEvent(e);
    if (!combo) return;
    stop();
    btn.textContent = combo;
  };
  document.addEventListener("keydown", handler, true);
}

async function saveSettings() {
  const hkBtn = $("set-overlay-hk");
  if (hkBtn.classList.contains("recording")) {
    setSetStatus("请先完成/取消热键录制", true);
    return;
  }
  const oldDir = state.config && state.config.screenshotsDir;
  setSetStatus("保存中…", false);
  try {
    const body = {
      screenshotsDir: $("set-dir").value.trim(),
      overlayHotkey: hkBtn.textContent,
    };
    const res = await fetch("/api/config", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(body),
    });
    state.config = await res.json();
    const dirChanged = state.config.screenshotsDir !== oldDir;
    setSetStatus(dirChanged ? "已保存 · 截图监听已切换目录" : "已保存", false);
    setTimeout(() => {
      if (!$("settings-mask").classList.contains("hidden")) {
        $("set-status").textContent = "";
      }
    }, 2500);
  } catch (e) {
    setSetStatus("保存失败: " + e, true);
  }
}

function setSetStatus(msg, isErr) {
  const el = $("set-status");
  el.textContent = msg;
  el.classList.toggle("err", !!isErr);
}

// ------------------------------------------------------------------ utils
function setStatus(msg, isErr) {
  const el = $("locate-status");
  el.textContent = msg;
  el.classList.toggle("err", !!isErr);
  el.classList.toggle("ok", !isErr && !!msg);
}

let toastTimer = null;
function toast(msg, isErr) {
  const t = $("toast");
  t.textContent = msg;
  t.classList.toggle("err", !!isErr);
  t.classList.remove("hidden");
  t.style.opacity = "1";
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => {
    t.style.opacity = "0";
    setTimeout(() => t.classList.add("hidden"), 300);
  }, 3000);
}

init();
