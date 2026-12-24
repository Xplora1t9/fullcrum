const { contextBridge, ipcRenderer } = require("electron");

contextBridge.exposeInMainWorld("Elohim", {
  request: (method, url, token) => ipcRenderer.invoke("x-request", method, url, token),
});
