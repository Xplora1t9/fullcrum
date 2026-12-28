const { app, BrowserWindow, dialog, ipcMain, protocol, net, globalShortcut, nativeImage } = require("electron");
const path = require("path");
const fs = require("fs");
const http = require("http");
const os = require("os");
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
    cachedItems: [],
    stats: { counts: {}, recent: [] },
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
    items: Array.isArray(state.cachedItems) ? state.cachedItems : [],
    playlists: state.playlists,
    queue: state.queue,
    qpos: state.qpos,
    time: 0,
    volume: state.volume,
    speed: state.speed,
    shuffle: state.shuffle,
    repeat: state.repeat,
    stats: state.stats || { counts: {}, recent: [] },
  };
}

function rememberItems(state, items, replace) {
  if (replace) {
    state.cachedItems = items.slice(0, SCAN_CAP);
    return;
  }
  const cached = Array.isArray(state.cachedItems) ? state.cachedItems : [];
  const seen = new Set(cached.map((row) => row.abs || row.url));
  for (const row of items) {
    const key = row.abs || row.url;
    if (!key || seen.has(key)) continue;
    cached.push(row);
    seen.add(key);
  }
  state.cachedItems = cached.slice(0, SCAN_CAP);
}

function lanUrls() {
  const urls = [];
  const nets = os.networkInterfaces();
  for (const list of Object.values(nets)) {
    for (const entry of list || []) {
      const v4 = entry.family === "IPv4" || entry.family === 4;
      if (v4 && !entry.internal) urls.push("http://" + entry.address + ":7771/");
    }
  }
  if (!urls.length) urls.push("http://127.0.0.1:7771/");
  return urls;
}

const REMOTE_PAGE = `<!doctype html>\n<meta charset="utf-8">\n<meta name="viewport" content="width=device-width,initial-scale=1">\n<title>Elohim remote</title>\n<style>\nbody{margin:0;min-height:100dvh;display:grid;place-items:center;background:#070d18;color:#e8e2d4;font:16px/1.45 system-ui,sans-serif}\nmain{width:min(440px,100%);padding:32px 24px;display:grid;gap:16px}\nh1{margin:0;font-family:Georgia,serif;font-weight:500;font-size:36px}\np{margin:0;color:#a39b8c}\nbutton{height:64px;border-radius:16px;border:0;background:#e8a33d;color:#070d18;font:inherit;font-weight:650}\n.row{display:grid;grid-template-columns:1fr 1fr;gap:12px}\n.ghost{background:#102033;color:#e8e2d4;border:1px solid rgba(232,163,61,.45)}\n</style>\n<main>\n<h1>Elohim remote</h1>\n<p>Same Wi-Fi as the computer. These buttons only play, pause, and skip.</p>\n<button id="toggle">Play / pause</button>\n<div class="row"><button class="ghost" id="prev">Previous</button><button class="ghost" id="next">Next</button></div>\n</main>\n<script>\nfunction send(c){fetch("/cmd?c="+encodeURIComponent(c)).catch(function(){})}\ndocument.getElementById("toggle").onclick=function(){send("toggle")}\ndocument.getElementById("prev").onclick=function(){send("prev")}\ndocument.getElementById("next").onclick=function(){send("next")}\n</script>`;

function startRemote(send) {
  const server = http.createServer((req, res) => {
    const url = new URL(req.url || "/", "http://127.0.0.1");
    if (req.method === "OPTIONS") {
      res.writeHead(204, { "access-control-allow-origin": "*", "access-control-allow-methods": "GET" });
      res.end();
      return;
    }
    if (url.pathname === "/cmd") {
      const cmd = url.searchParams.get("c") || "";
      if (cmd === "play" || cmd === "pause" || cmd === "toggle" || cmd === "next" || cmd === "prev") send(cmd);
      res.writeHead(200, { "content-type": "text/plain", "access-control-allow-origin": "*" });
      res.end("ok");
      return;
    }
    res.writeHead(200, { "content-type": "text/html; charset=utf-8" });
    res.end(REMOTE_PAGE);
  });
  server.on("error", () => {});
  server.listen(7771, "0.0.0.0");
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
  win.webContents.on("did-finish-load", () => {
    win.webContents
      .executeJavaScript(
        "(function(){if(document.getElementById('elohim-desk-patch'))return;" +
          "var l=document.createElement('link');l.id='elohim-desk-patch';" +
          "l.rel='stylesheet';l.href='desk-patch.css';" +
          "document.documentElement.appendChild(l);})();"
      )
      .catch(() => {});
  });
  return win;
}

app.whenReady().then(() => {
  protocol.handle("media", (request) => {
    let pathname = decodeURIComponent(new URL(request.url).pathname);
    if (process.platform === "win32" && /^\\/[A-Za-z]:\\//.test(pathname)) pathname = pathname.slice(1);
    return net.fetch(pathToFileURL(pathname).toString(), { headers: request.headers });
  });

  ipcMain.handle("net-json", async (_event, url) => {
  if (typeof url !== "string" || !/^https:\\/\\/(lrclib\\.net|itunes\\.apple\\.com|en\\.wikipedia\\.org|musicbrainz\\.org|api\\.lyrics\\.ovh)\\//.test(url)) return "";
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
    const out = [];
    scanDir(dir, path.basename(dir) || "Music", out, 0);
    rememberItems(state, out, false);
    writeState(state);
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
    const added = chosen.map((file) => item(file, "Loose files/" + path.basename(file)));
    rememberItems(state, added, false);
    writeState(state);
    return added;
  });

  ipcMain.handle("load-library", () => libraryPayload());

  ipcMain.handle("rescan-library", () => {
    const state = readState();
    rememberItems(state, collectLibrary(state), true);
    writeState(state);
    return libraryPayload();
  });

  ipcMain.handle("remote-info", () => {
    const urls = lanUrls();
    return { url: urls[0], urls };
  });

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
      if (session.stats && typeof session.stats === "object") state.stats = session.stats;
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
  startRemote(send);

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
