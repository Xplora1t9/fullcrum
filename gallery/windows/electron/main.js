const { app, BrowserWindow, dialog, ipcMain, protocol, net } = require("electron");
const path = require("path");
const fs = require("fs");
const { pathToFileURL } = require("url");

const IMAGE = new Set("jpg jpeg png gif webp bmp heic heif tif tiff nef cr2 arw dng orf raf rw2 nrw".split(" "));
const VIDEO = new Set("mp4 m4v webm mkv mov 3gp 3g2 avi ts m2ts flv wmv ogv mpeg mpg".split(" "));
const RAW = new Set("nef cr2 arw dng orf raf rw2 nrw".split(" "));

let folders = [];
const files = new Map();

protocol.registerSchemesAsPrivileged([
  { scheme: "gallery", privileges: { standard: true, secure: true, supportFetchAPI: true, stream: true, corsEnabled: true } },
]);

function extOf(name) {
  return path.extname(name).slice(1).toLowerCase();
}

function kindOf(name) {
  const ext = extOf(name);
  if (RAW.has(ext)) return "raw";
  if (VIDEO.has(ext)) return "video";
  return "image";
}

function walk(dir, out, depth) {
  if (depth > 6 || out.length > 4000) return;
  let entries = [];
  try { entries = fs.readdirSync(dir, { withFileTypes: true }); } catch (e) { return; }
  for (const entry of entries) {
    if (out.length > 4000) return;
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) walk(full, out, depth + 1);
    else if (entry.isFile()) {
      const ext = extOf(entry.name);
      if (!IMAGE.has(ext) && !VIDEO.has(ext)) continue;
      const id = "f" + (files.size + 1);
      files.set(id, full);
      let stat = { size: 0, mtimeMs: Date.now() };
      try { stat = fs.statSync(full); } catch (e) {}
      out.push({
        id,
        name: entry.name,
        kind: kindOf(entry.name),
        mime: "",
        folder: path.basename(dir),
        date: stat.mtimeMs,
        size: stat.size,
      });
    }
  }
}

function scan() {
  files.clear();
  const items = [];
  for (const folder of folders) walk(folder, items, 0);
  return JSON.stringify(items);
}

function createWindow() {
  const win = new BrowserWindow({
    width: 1200,
    height: 800,
    minWidth: 780,
    minHeight: 560,
    backgroundColor: "#1a120e",
    autoHideMenuBar: true,
    title: "ELOHIM 777 GALLERY",
    webPreferences: {
      contextIsolation: true,
      nodeIntegration: false,
      preload: path.join(__dirname, "preload.js"),
    },
  });
  win.loadURL("gallery://app/index.html");
}

app.whenReady().then(() => {
  protocol.handle("gallery", (request) => {
    const url = new URL(request.url);
    if (url.hostname !== "app") return new Response("no", { status: 404 });
    if (url.pathname.startsWith("/media/")) {
      const id = decodeURIComponent(url.pathname.slice("/media/".length));
      const file = files.get(id);
      if (!file) return new Response("missing", { status: 404 });
      return net.fetch(pathToFileURL(file).toString());
    }
    const rel = url.pathname === "/" ? "index.html" : url.pathname.replace(/^[/]/, "");
    const file = path.join(__dirname, "..", "app", rel);
    return net.fetch(pathToFileURL(file).toString());
  });
  ipcMain.on("gallery-scan", (event) => {
    if (!folders.length) {
      const picked = dialog.showOpenDialogSync({ properties: ["openDirectory"] });
      if (picked && picked.length) folders = picked;
    }
    event.returnValue = scan();
  });
  ipcMain.on("gallery-save", (_event, dataUrl, name) => {
    const comma = String(dataUrl || "").indexOf(",");
    const clean = comma >= 0 ? dataUrl.slice(comma + 1) : "";
    const target = dialog.showSaveDialogSync({ defaultPath: name || "elohim777-edit.jpg" });
    if (!target || !clean) return;
    fs.writeFileSync(target, Buffer.from(clean, "base64"));
  });
  createWindow();
});

app.on("window-all-closed", () => {
  if (process.platform !== "darwin") app.quit();
});
