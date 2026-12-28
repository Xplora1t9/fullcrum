(function () {
  if (!document.getElementById("elohim-desk-patch")) {
    var l = document.createElement("link");
    l.id = "elohim-desk-patch";
    l.rel = "stylesheet";
    l.href = "desk-patch.css";
    document.documentElement.appendChild(l);
  }
  function boot() {}
  if (document.readyState === "loading") document.addEventListener("DOMContentLoaded", boot);
  else boot();
})();
