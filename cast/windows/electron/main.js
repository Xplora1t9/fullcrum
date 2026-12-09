const { app, BrowserWindow, ipcMain } = require("electron");
const path = require("path");
const fs = require("fs");
const { execFile } = require("child_process");

function adbBin() {
  const names = process.platform === "win32" ? ["adb.exe"] : ["adb"];
  const roots = [
    process.resourcesPath,
    path.join(__dirname, "..", "build", "platform-tools"),
  ];
  for (const root of roots) {
    for (const name of names) {
      const candidate = path.join(root, name);
      if (fs.existsSync(candidate)) return candidate;
    }
  }
  return names[0];
}

function adb(args) {
  return new Promise((resolve, reject) => {
    execFile(adbBin(), args, { timeout: 12000, windowsHide: true }, (err, stdout, stderr) => {
      if (err) reject(new Error((stderr || stdout || err.message || "adb failed").trim()));
      else resolve(String(stdout || ""));
    });
  });
}

function createWindow() {
  const win = new BrowserWindow({
    width: 1280,
    height: 800,
    minWidth: 900,
    minHeight: 600,
    backgroundColor: "#000000",
    autoHideMenuBar: true,
    title: "ELOHIM 777 CAST",
    icon: path.join(__dirname, "..", "build", "icon.ico"),
    webPreferences: {
      preload: path.join(__dirname, "preload.js"),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: false,
      webSecurity: false,
    },
  });
  win.loadFile(path.join(__dirname, "..", "app", "index.html"));
}

app.whenReady().then(createWindow);
app.on("window-all-closed", () => app.quit());

ipcMain.handle("adb-forward", async () => {
  let listed;
  try {
    listed = await adb(["devices"]);
  } catch (e) {
    throw new Error("The cable tools are missing. Reinstall the app, or turn on USB tethering and type the address shown on the phone.");
  }
  const ready = listed.split(/\r?\n/).map((line) => line.trim()).filter((line) => line.endsWith("\tdevice"));
  if (!ready.length) {
    const denied = /unauthorized/.test(listed);
    throw new Error(denied
      ? "The phone is waiting for you to allow USB debugging."
      : "No phone on the cable. Plug in a data cable, turn on USB debugging, and try again.");
  }
  await adb(["forward", "tcp:8777", "tcp:8777"]);
  return { address: "http://127.0.0.1:8777" };
});
