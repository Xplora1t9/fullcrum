const { contextBridge, ipcRenderer } = require("electron");

contextBridge.exposeInMainWorld("desktop", {
  pickFolder: () => ipcRenderer.invoke("pick-folder"),
  pickFiles: () => ipcRenderer.invoke("pick-files"),
  loadLibrary: () => ipcRenderer.invoke("load-library"),
  rescanLibrary: () => ipcRenderer.invoke("rescan-library"),
  remoteInfo: () => ipcRenderer.invoke("remote-info"),
  saveSession: (session) => ipcRenderer.invoke("save-session", session),
  net: (url) => ipcRenderer.invoke("net-json", url),
});
