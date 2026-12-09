const { contextBridge, ipcRenderer } = require("electron");

contextBridge.exposeInMainWorld("Notepen", {
  fetch: (url) => ipcRenderer.invoke("notepen-fetch", url),
});
