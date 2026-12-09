const { contextBridge, ipcRenderer } = require("electron");

contextBridge.exposeInMainWorld("GalleryNative", {
  scan: () => ipcRenderer.sendSync("gallery-scan"),
  statuses: () => "[]",
  savedStatuses: () => "[]",
  requestAccess: () => ipcRenderer.sendSync("gallery-scan"),
  saveImage: (dataUrl, name) => ipcRenderer.send("gallery-save", dataUrl, name),
});
