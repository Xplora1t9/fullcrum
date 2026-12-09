const { app, BrowserWindow, ipcMain, net, shell } = require("electron");
const path = require("path");

function allowed(url) {
  return url.startsWith("https://en.wikipedia.org/") || url.startsWith("https://grokipedia.com/");
}

function createWindow() {
  const win = new BrowserWindow({
    width: 1180,
    height: 800,
    minWidth: 720,
    minHeight: 520,
    backgroundColor: "#0a0a12",
    autoHideMenuBar: true,
    title: "ELOHIM 777 NOTEPEN",
    webPreferences: {
      contextIsolation: true,
      nodeIntegration: false,
      preload: path.join(__dirname, "preload.js"),
    },
  });
  win.webContents.setWindowOpenHandler(({ url }) => {
    if (url.startsWith("https://")) shell.openExternal(url);
    return { action: "deny" };
  });
  win.loadFile(path.join(__dirname, "../app/index.html"));
}

ipcMain.handle("notepen-fetch", async (_event, url) => {
  if (typeof url !== "string" || !allowed(url)) return "";
  const res = await net.fetch(url, { redirect: "follow" });
  if (!res.ok) return "";
  const text = await res.text();
  return text.length > 700000 ? text.slice(0, 700000) : text;
});

app.whenReady().then(createWindow);

app.on("window-all-closed", () => {
  if (process.platform !== "darwin") app.quit();
});

app.on("activate", () => {
  if (BrowserWindow.getAllWindows().length === 0) createWindow();
});
