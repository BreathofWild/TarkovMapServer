"use strict";
const { contextBridge, ipcRenderer } = require("electron");

contextBridge.exposeInMainWorld("overlayApi", {
  hide: () => ipcRenderer.send("overlay-hide"),
  quit: () => ipcRenderer.send("overlay-quit"),
});
