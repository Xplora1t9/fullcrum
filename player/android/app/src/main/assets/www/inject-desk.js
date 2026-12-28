(function () {
  if (!document.getElementById("elohim-desk-patch")) {
    var l = document.createElement("link");
    l.id = "elohim-desk-patch";
    l.rel = "stylesheet";
    l.href = "desk-patch.css";
    document.documentElement.appendChild(l);
  }

  function bumpMainIfSilent() {
    try {
      var KEY = "elohim777-mx-v1";
      var raw = localStorage.getItem(KEY);
      var S = raw ? JSON.parse(raw) : null;
      if (!S || typeof S !== "object") return false;
      if (typeof S.main === "number" && S.main < 0.08) {
        S.main = 0.8;
        localStorage.setItem(KEY, JSON.stringify(S));
        return true;
      }
    } catch (e) {}
    return false;
  }

  function wireStart() {
    var btn = document.getElementById("mxStart");
    if (!btn || btn.__elohimWired) return;
    btn.__elohimWired = true;
    btn.addEventListener(
      "click",
      function () {
        if (bumpMainIfSilent()) {
          var note = document.getElementById("mxNote");
          if (note) {
            note.hidden = false;
            note.textContent =
              "Main was at -infinity (silent). Raised back to U. Drag Main up if it still looks low.";
          }
        }
      },
      true
    );
  }

  function refreshTitleFromQueue() {
    try {
      var titleEl = document.getElementById("nowTitle");
      var albumEl = document.getElementById("nowAlbum");
      if (!titleEl) return;
      var empty =
        !titleEl.textContent ||
        titleEl.textContent === "No track loaded" ||
        titleEl.textContent.trim() === "";
      if (empty && navigator.mediaSession && navigator.mediaSession.metadata) {
        var md = navigator.mediaSession.metadata;
        if (md && md.title) titleEl.textContent = md.title;
        if (albumEl && md) {
          var bits = [];
          if (md.artist) bits.push(md.artist);
          if (md.album) bits.push(md.album);
          if (bits.length) albumEl.textContent = bits.join(" · ");
        }
      }
    } catch (e) {}
  }

  function boot() {
    wireStart();
    bumpMainIfSilent();
    refreshTitleFromQueue();
    setInterval(refreshTitleFromQueue, 2000);
  }

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", boot);
  } else {
    boot();
  }
})();
