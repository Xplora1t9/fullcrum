const { app, BrowserWindow, ipcMain, shell } = require("electron");
const https = require("https");
const path = require("path");

ipcMain.handle("x-request", (_event, method, url, token) => {
  if (!String(url || "").startsWith("https://api.x.com/")) {
    return Promise.resolve({ status: 0, body: "", error: "Only X is allowed." });
  }
  return new Promise((resolve) => {
    const req = https.request(
      url,
      {
        method: method || "GET",
        headers: {
          Authorization: "Bearer " + (token || ""),
          Accept: "application/json",
        },
      },
      (res) => {
        const chunks = [];
        res.on("data", (chunk) => chunks.push(chunk));
        res.on("end", () => {
          resolve({
            status: res.statusCode || 0,
            body: Buffer.concat(chunks).toString("utf8"),
            remaining: res.headers["x-rate-limit-remaining"] || null,
            reset: res.headers["x-rate-limit-reset"] || null,
          });
        });
      }
    );
    req.on("error", (err) => resolve({ status: 0, body: "", error: err.message }));
    req.end();
  });
});

function createWindow() {
  const win = new BrowserWindow({
    width: 920,
    height: 820,
    minWidth: 390,
    minHeight: 560,
    backgroundColor: "#070d18",
    autoHideMenuBar: true,
    title: "Unfollow",
    icon: path.join(__dirname, "../build/icon.ico"),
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

app.whenReady().then(createWindow);
app.on("window-all-closed", () => {
  if (process.platform !== "darwin") app.quit();
});
