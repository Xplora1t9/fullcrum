const { app, BrowserWindow, session, shell } = require("electron");
const http = require("http");
const fs = require("fs");
const path = require("path");

const root = path.join(__dirname, "../app");

function serve() {
  return new Promise((resolve) => {
    const server = http.createServer((req, res) => {
      const url = new URL(req.url || "/", "http://127.0.0.1");
      let name = decodeURIComponent(url.pathname);
      if (name === "/") name = "/index.html";
      const file = path.normalize(path.join(root, name));
      if (!file.startsWith(root)) {
        res.writeHead(403);
        res.end();
        return;
      }
      fs.readFile(file, (err, data) => {
        if (err) {
          res.writeHead(404);
          res.end();
          return;
        }
        const types = {
          ".html": "text/html; charset=utf-8",
          ".js": "text/javascript; charset=utf-8",
          ".css": "text/css; charset=utf-8",
          ".png": "image/png",
          ".svg": "image/svg+xml",
        };
        res.writeHead(200, { "content-type": types[path.extname(file)] || "application/octet-stream" });
        res.end(data);
      });
    });
    server.listen(0, "127.0.0.1", () => resolve(server.address().port));
  });
}

const DESK_PATCH = `
(function () {
  try {
    var obs = new MutationObserver(function () {
      document.querySelectorAll('#screens iframe').forEach(function (frame) {
        var src = frame.getAttribute('src') || '';
        if (src.indexOf('youtube.com/embed') >= 0 && src.indexOf('youtube-nocookie') < 0) {
          frame.setAttribute('src', src.replace('www.youtube.com/embed', 'www.youtube-nocookie.com/embed'));
        }
      });
    });
    obs.observe(document.documentElement, { childList: true, subtree: true });

    setInterval(function () {
      try {
        if (typeof load === 'function') load();
        if (typeof refreshLiveIds === 'function') refreshLiveIds();
      } catch (e) {}
    }, 60000);

    var dock = document.getElementById('dock');
    if (dock && !dock.dataset.patched) {
      dock.dataset.patched = '1';
      dock.addEventListener('click', function (event) {
        var btn = event.target.closest('button');
        if (!btn) return;
        var view = btn.getAttribute('data-view');
        setTimeout(function () {
          try {
            if (view === 'news' || view === 'live') { if (typeof load === 'function') load(); }
            if (view === 'live' && typeof refreshLiveIds === 'function') refreshLiveIds();
          } catch (e) {}
        }, 50);
      }, true);
    }
  } catch (e) {}
})();
`;

function createWindow(port) {
  const origin = "http://127.0.0.1:" + port;
  const win = new BrowserWindow({
    width: 1280,
    height: 840,
    minWidth: 720,
    minHeight: 520,
    backgroundColor: "#07111f",
    autoHideMenuBar: true,
    title: "Elohim Monitor",
    icon: path.join(__dirname, "../build/icon.ico"),
    webPreferences: {
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true,
      webSecurity: false,
      allowRunningInsecureContent: true,
      preload: path.join(__dirname, "preload.js"),
    },
  });
  win.webContents.setWindowOpenHandler(({ url }) => {
    if (/^https?:/i.test(url) && !url.startsWith(origin)) shell.openExternal(url);
    return { action: "deny" };
  });
  win.webContents.on("will-navigate", (event, url) => {
    if (url.startsWith(origin)) return;
    event.preventDefault();
    if (/^https?:/i.test(url)) shell.openExternal(url);
  });
  win.webContents.on("did-finish-load", () => {
    win.webContents.executeJavaScript(DESK_PATCH).catch(() => {});
  });
  win.loadURL(origin + "/");
}

app.whenReady().then(async () => {
  const ses = session.defaultSession;

  const chromeUA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
  ses.setUserAgent(chromeUA);

  ses.setPermissionRequestHandler((_wc, permission, callback) => {
    const allow = ["media", "mediaKeySystem", "fullscreen", "pointerLock", "clipboard-sanitized-write"];
    callback(allow.includes(permission));
  });

  const ytFilter = {
    urls: [
      "*://*.youtube.com/*",
      "*://*.youtube-nocookie.com/*",
      "*://*.googlevideo.com/*",
      "*://*.ytimg.com/*",
      "*://*.ggpht.com/*",
      "*://*.google.com/*",
    ],
  };
  ses.webRequest.onBeforeSendHeaders(ytFilter, (details, callback) => {
    const headers = { ...details.requestHeaders };
    headers["User-Agent"] = chromeUA;
    headers.Referer = "https://www.youtube-nocookie.com/";
    headers.Origin = "https://www.youtube-nocookie.com";
    callback({ requestHeaders: headers });
  });

  ses.webRequest.onHeadersReceived((details, callback) => {
    const headers = { ...(details.responseHeaders || {}) };
    delete headers["x-frame-options"];
    delete headers["X-Frame-Options"];
    const cspKey = Object.keys(headers).find((k) => k.toLowerCase() === "content-security-policy");
    if (cspKey) delete headers[cspKey];
    headers["access-control-allow-origin"] = ["*"];
    callback({ responseHeaders: headers });
  });

  createWindow(await serve());
});

app.on("window-all-closed", () => {
  if (process.platform !== "darwin") app.quit();
});
