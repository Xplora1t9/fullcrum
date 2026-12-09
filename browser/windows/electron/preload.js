const { contextBridge, ipcRenderer } = require("electron");

contextBridge.exposeInMainWorld("elohim", {
  platform: "windows",
  openExternal: (url) => ipcRenderer.invoke("open-external", url),
  onDownload: (cb) => ipcRenderer.on("download", (_event, item) => cb(item)),
  onOpen: (cb) => ipcRenderer.on("open-url", (_event, url) => cb(url)),
});
