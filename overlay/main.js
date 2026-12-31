/* 塔科夫地图悬浮窗主进程：透明置顶窗口 + 全局热键 */
"use strict";
const { app, BrowserWindow, globalShortcut, ipcMain, screen, dialog } = require("electron");
const path = require("path");
const fs = require("fs");

const SERVER = resolveServer();
const BOUNDS_FILE = path.join(__dirname, "bounds.json");

/**
 * 悬浮窗连接的地图服务地址，优先级：
 * overlay/config.json 的 "server" > 环境变量 TARKOV_MAP_SERVER > 本机8080。
 * 局域网其他电脑使用时，把 config.json 改成 http://<服务端IP>:8080。
 */
function resolveServer() {
  try {
    const cfg = JSON.parse(fs.readFileSync(path.join(__dirname, "config.json"), "utf8"));
    if (cfg && typeof cfg.server === "string" && cfg.server.trim()) {
      return cfg.server.trim().replace(/\/+$/, "");
    }
  } catch (e) { /* 无 config.json 时走默认 */ }
  if (process.env.TARKOV_MAP_SERVER) {
    return process.env.TARKOV_MAP_SERVER.trim().replace(/\/+$/, "");
  }
  return `http://127.0.0.1:${process.env.TARKOV_MAP_PORT || 8080}`;
}

let win = null;
let currentHotkey = null;
let lastFailedHotkey = null;
let saveTimer = null;

if (!app.requestSingleInstanceLock()) {
  app.quit();
} else {
  main();
}

function main() {
  app.whenReady().then(async () => {
    console.log(`[overlay] server: ${SERVER}`);
    const cfg = await fetchConfig();
    createWindow(cfg);
    applyHotkey(cfg && cfg.overlayHotkey);
    setInterval(async () => {
      const c = await fetchConfig();
      if (c) applyHotkey(c.overlayHotkey);
    }, 3000);
  });

  app.on("window-all-closed", () => {
    // 窗口关了也保持热键可用（Windows 不像 macOS 退出）
  });

  ipcMain.on("overlay-hide", () => {
    if (win && !win.isDestroyed()) win.hide();
  });
  ipcMain.on("overlay-quit", () => app.quit());
}

async function fetchConfig() {
  try {
    const res = await fetch(SERVER + "/api/config", { signal: AbortSignal.timeout(2000) });
    if (!res.ok) return null;
    return await res.json();
  } catch (e) {
    return null;
  }
}

function createWindow(cfg) {
  const area = screen.getPrimaryDisplay().workArea;
  const defW = 720, defH = 520;
  let bounds = null;
  try {
    bounds = JSON.parse(fs.readFileSync(BOUNDS_FILE, "utf8"));
  } catch (e) { /* 首次运行 */ }
  if (bounds && !isOnScreen(bounds)) bounds = null;

  win = new BrowserWindow({
    width: (bounds && bounds.width) || defW,
    height: (bounds && bounds.height) || defH,
    x: (bounds && bounds.x) || area.x + area.width - defW - 40,
    y: (bounds && bounds.y) || area.y + 48,
    transparent: true,
    frame: false,
    resizable: true,
    alwaysOnTop: true,
    skipTaskbar: true,
    hasShadow: false,
    show: false,
    webPreferences: {
      preload: path.join(__dirname, "preload.js"),
      contextIsolation: true,
      nodeIntegration: false,
    },
  });
  win.setAlwaysOnTop(true, "screen-saver");

  win.loadURL(SERVER + "/overlay.html").catch(() => {
    dialog.showMessageBox({
      type: "error",
      message: "无法连接地图服务",
      detail: `请先启动服务（run.bat），再运行本悬浮窗。\n${SERVER}`,
    });
  });

  win.once("ready-to-show", () => win.showInactive());

  const persist = () => {
    if (!win || win.isDestroyed()) return;
    clearTimeout(saveTimer);
    saveTimer = setTimeout(() => {
      try {
        fs.writeFileSync(BOUNDS_FILE, JSON.stringify(win.getBounds()));
      } catch (e) { /* 忽略 */ }
    }, 500);
  };
  win.on("moved", persist);
  win.on("resized", persist);
  win.on("closed", () => { win = null; });
}

function isOnScreen(b) {
  return screen.getAllDisplays().some((d) => {
    const a = d.workArea;
    return b.x + b.width > a.x + 20 && b.x < a.x + a.width - 20
        && b.y + b.height > a.y + 20 && b.y < a.y + a.height - 20;
  });
}

function toggle() {
  if (!win || win.isDestroyed()) {
    createWindow(null);
    return;
  }
  if (win.isVisible()) {
    win.hide();
    console.log("[overlay] hidden");
  } else {
    win.showInactive();
    win.setAlwaysOnTop(true, "screen-saver");
    console.log("[overlay] shown");
  }
}

function applyHotkey(accel) {
  accel = (accel || "").trim();
  if (!accel || accel === currentHotkey) return;
  if (currentHotkey) {
    try { globalShortcut.unregister(currentHotkey); } catch (e) { /* ignore */ }
    currentHotkey = null;
  }
  let ok = false;
  try {
    ok = globalShortcut.register(accel, toggle);
  } catch (e) {
    ok = false;
  }
  if (ok) {
    currentHotkey = accel;
    lastFailedHotkey = null;
    console.log(`[overlay] hotkey registered: ${accel}`);
  } else if (accel !== lastFailedHotkey) {
    lastFailedHotkey = accel;
    console.error(`[overlay] hotkey register failed (可能被占用): ${accel}`);
    dialog.showMessageBox({
      type: "warning",
      title: "悬浮窗热键",
      message: `热键 ${accel} 注册失败`,
      detail: "可能已被其他程序占用，请在网页设置中更换热键。",
    });
  }
}
