const { contextBridge, ipcRenderer } = require("electron");

contextBridge.exposeInMainWorld("cast", {
  adbForward: () => ipcRenderer.invoke("adb-forward"),
});
