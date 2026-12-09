const { app, BrowserWindow, dialog, ipcMain, protocol, net, globalShortcut, nativeImage } = require("electron");
const path = require("path");
const fs = require("fs");
const { pathToFileURL } = require("url");

const AUDIO = new Set(
  "3ga aac ac3 aif aifc aiff amr ape flac m4a m4b m4p mka mp3 oga ogg opus wav wma weba".split(" ")
);
const SCAN_CAP = 4000;

protocol.registerSchemesAsPrivileged([
  {
    scheme: "media",
    privileges: {
      standard: true,
      secure: true,
      supportFetchAPI: true,
      stream: true,
      corsEnabled: true,
    },
  },
]);

function mediaUrl(filePath) {
  const normalized = filePath.replace(/\\/g, "/");
  return "media:///" + encodeURI(normalized).replace(/#/g, "%23").replace(/\?/g, "%3F");
}

function kindOf(name) {
  const ext = path.extname(name).slice(1).toLowerCase();
  return AUDIO.has(ext) ? "audio" : "";
}

function item(filePath, displayPath) {
  const name = path.basename(filePath);
  return {
    path: displayPath.replace(/\\/g, "/"),
    name,
    kind: kindOf(name),
    url: mediaUrl(filePath),
    abs: filePath,
    file: { name },
  };
}

function scanDir(dir, display, out, depth) {
  if (depth > 12 || out.length >= SCAN_CAP) return;
  let entries = [];
  try {
    entries = fs.readdirSync(dir, { withFileTypes: true });
  } catch (e) {
    return;
  }
  const dirs = [];
  for (const entry of entries) {
    if (out.length >= SCAN_CAP) return;
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) dirs.push(entry.name);
    else if (entry.isFile() && kindOf(entry.name)) {
      out.push(item(full, display + "/" + entry.name));
    }
  }
  for (const name of dirs) scanDir(path.join(dir, name), display + "/" + name, out, depth + 1);
}

function samePath(a, b) {
  if (process.platform === "win32") return String(a).toLowerCase() === String(b).toLowerCase();
  return a === b;
}

function statePath() {
  return path.join(app.getPath("userData"), "library.json");
}

function emptyState() {
  return {
    folders: [],
    files: [],
    playlists: [],
    queue: [],
    qpos: -1,
    time: 0,
    volume: 0.8,
    speed: 1,
    shuffle: false,
    repeat: 0,
  };
}

function readState() {
  try {
    return Object.assign(emptyState(), JSON.parse(fs.readFileSync(statePath(), "utf8")));
  } catch (e) {
    return emptyState();
  }
}

function writeState(state) {
  fs.mkdirSync(path.dirname(statePath()), { recursive: true });
  fs.writeFileSync(statePath(), JSON.stringify(state));
}

function remember(list, value) {
  if (!list.some((entry) => samePath(entry, value))) list.push(value);
}

function collectLibrary(state) {
  const out = [];
  for (const dir of state.folders) {
    try {
      if (fs.existsSync(dir)) scanDir(dir, path.basename(dir) || "Music", out, 0);
    } catch (e) {}
  }
  for (const file of state.files) {
    try {
      if (fs.existsSync(file) && kindOf(file)) out.push(item(file, "Loose files/" + path.basename(file)));
    } catch (e) {}
  }
  return out;
}

function libraryPayload() {
  const state = readState();
  return {
    items: collectLibrary(state),
    playlists: state.playlists,
    queue: state.queue,
    qpos: state.qpos,
    time: state.time,
    volume: state.volume,
    speed: state.speed,
    shuffle: state.shuffle,
    repeat: state.repeat,
  };
}
function createWindow() {
  const win = new BrowserWindow({
    width: 1180,
    height: 780,
    minWidth: 860,
    minHeight: 560,
    backgroundColor: "#0a0a12",
    title: "Elohim 777 Player",
    autoHideMenuBar: true,
    icon: path.join(__dirname, "..", "build", "icon.ico"),
    webPreferences: {
      preload: path.join(__dirname, "preload.js"),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true,
    },
  });
  win.loadFile(path.join(__dirname, "..", "app", "index.html"));
  return win;
}

app.whenReady().then(() => {
  protocol.handle("media", (request) => {
    let pathname = decodeURIComponent(new URL(request.url).pathname);
    if (process.platform === "win32" && /^\/[A-Za-z]:\//.test(pathname)) pathname = pathname.slice(1);
    return net.fetch(pathToFileURL(pathname).toString(), { headers: request.headers });
  });

  ipcMain.handle("net-json", async (_event, url) => {
  if (typeof url !== "string" || !/^https:\/\/(lrclib\.net|itunes\.apple\.com|en\.wikipedia\.org)\//.test(url)) return "";
  try {
    const res = await net.fetch(url, { headers: { "user-agent": "Elohim777Player/1.6" } });
    return await res.text();
  } catch (e) {
    return "";
  }
});

ipcMain.handle("pick-folder", async () => {
    const res = await dialog.showOpenDialog({
      title: "Choose a music folder",
      properties: ["openDirectory"],
    });
    if (res.canceled || !res.filePaths[0]) return [];
    const dir = res.filePaths[0];
    const state = readState();
    remember(state.folders, dir);
    writeState(state);
    const out = [];
    scanDir(dir, path.basename(dir) || "Music", out, 0);
    return out;
  });

  ipcMain.handle("pick-files", async () => {
    const res = await dialog.showOpenDialog({
      title: "Add music",
      properties: ["openFile", "multiSelections"],
      filters: [
        {
          name: "Audio",
          extensions: [...AUDIO],
        },
      ],
    });
    if (res.canceled) return [];
    const chosen = res.filePaths.filter((file) => kindOf(file));
    const state = readState();
    chosen.forEach((file) => remember(state.files, file));
    writeState(state);
    return chosen.map((file) => item(file, "Loose files/" + path.basename(file)));
  });

  ipcMain.handle("load-library", () => libraryPayload());

  ipcMain.handle("save-session", (_event, session) => {
    const state = readState();
    if (session && typeof session === "object") {
      state.playlists = Array.isArray(session.playlists) ? session.playlists : state.playlists;
      state.queue = Array.isArray(session.queue) ? session.queue : state.queue;
      state.qpos = Number.isFinite(session.qpos) ? session.qpos : state.qpos;
      state.time = Number.isFinite(session.time) ? session.time : state.time;
      state.volume = Number.isFinite(session.volume) ? session.volume : state.volume;
      state.speed = Number.isFinite(session.speed) ? session.speed : state.speed;
      state.shuffle = !!session.shuffle;
      state.repeat = Number.isFinite(session.repeat) ? session.repeat : state.repeat;
    }
    writeState(state);
    return true;
  });

  const win = createWindow();
  win.on("close", (event) => {
    if (win.__closing) return;
    event.preventDefault();
    win.__closing = true;
    const finish = () => {
      if (!win.isDestroyed()) win.destroy();
    };
    const timer = setTimeout(finish, 1500);
    win.webContents
      .executeJavaScript("window.flushSession ? window.flushSession() : 0")
      .then(() => {
        clearTimeout(timer);
        finish();
      })
      .catch(() => {
        clearTimeout(timer);
        finish();
      });
  });
  const send = (cmd) => {
    if (!win.isDestroyed()) {
      win.webContents.executeJavaScript(
        "window.nativeTransport&&window.nativeTransport(" + JSON.stringify(cmd) + ")"
      );
    }
  };
  if (process.platform === "win32") {
    const icon = (name) => nativeImage.createFromPath(path.join(__dirname, "icons", name));
    win.setThumbarButtons([
      { tooltip: "Previous", icon: icon("prev.png"), click: () => send("prev") },
      { tooltip: "Play or pause", icon: icon("play.png"), click: () => send("toggle") },
      { tooltip: "Next", icon: icon("next.png"), click: () => send("next") },
    ]);
  }
  globalShortcut.register("MediaPlayPause", () => {
    if (!win.isDestroyed()) win.webContents.executeJavaScript("document.getElementById('playBtn')&&document.getElementById('playBtn').click()");
  });
  globalShortcut.register("MediaNextTrack", () => send("next"));
  globalShortcut.register("MediaPreviousTrack", () => send("prev"));

  app.on("activate", () => {
    if (BrowserWindow.getAllWindows().length === 0) createWindow();
  });
});

app.on("window-all-closed", () => {
  if (process.platform !== "darwin") app.quit();
});

app.on("will-quit", () => {
  globalShortcut.unregisterAll();
});
