const { app, BrowserWindow, ipcMain, shell, session } = require("electron");
const path = require("path");

// Electron 22 is the last shell that still starts on Windows 8 and 8.1.
// The same build runs on Windows 10 and Windows 11.

let windowRef = null;

function createWindow() {
  const win = new BrowserWindow({
    width: 1200,
    height: 800,
    minWidth: 720,
    minHeight: 520,
    backgroundColor: "#07111f",
    autoHideMenuBar: true,
    title: "Elohim",
    icon: path.join(__dirname, "../build/icon.ico"),
    webPreferences: {
      webviewTag: true,
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: false,
      preload: path.join(__dirname, "preload.js"),
    },
  });
  windowRef = win;
  win.webContents.setWindowOpenHandler(() => ({ action: "deny" }));
  win.webContents.on("will-navigate", (event, url) => {
    if (!url.startsWith("file:")) event.preventDefault();
  });
  win.loadFile(path.join(__dirname, "../app/index.html"));
}

app.on("web-contents-created", (_event, contents) => {
  if (contents.getType() !== "webview") return;
  contents.setWindowOpenHandler(({ url }) => {
    if (windowRef && /^https?:/i.test(url)) windowRef.webContents.send("open-url", url);
    return { action: "deny" };
  });
  contents.on("will-navigate", (event, url) => {
    if (!/^https?:/i.test(url)) event.preventDefault();
  });
  contents.session.on("will-download", (_event, item) => {
    if (windowRef) {
      windowRef.webContents.send("download", { url: item.getURL(), name: item.getFilename() });
    }
  });
});

ipcMain.handle("open-external", (_event, url) => {
  if (typeof url === "string" && /^(https?:|mailto:|tel:)/i.test(url)) shell.openExternal(url);
});

app.whenReady().then(() => {
  session.defaultSession.setPermissionRequestHandler((_wc, _permission, callback) => callback(false));
  createWindow();
});

app.on("window-all-closed", () => {
  if (process.platform !== "darwin") app.quit();
});
