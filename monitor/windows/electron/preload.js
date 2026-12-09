const { contextBridge } = require("electron");

contextBridge.exposeInMainWorld("elohim", { platform: "windows" });
