(function(){
  var pad = document.getElementById("pad");
  var btn = document.getElementById("backup");
  if(!pad || !btn || !window.crypto || !crypto.subtle) return;
  var timer = 0;

  function b64(bytes){
    var s = "";
    for(var i = 0; i < bytes.length; i += 0x8000) s += String.fromCharCode.apply(null, bytes.subarray(i, i + 0x8000));
    return btoa(s);
  }
  function unb64(text){
    var bin = atob(text), out = new Uint8Array(bin.length);
    for(var i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
    return out;
  }
  async function sha(text){
    var buf = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text));
    return Array.from(new Uint8Array(buf)).map(function(b){ return b.toString(16).padStart(2, "0"); }).join("");
  }
  async function derive(code){
    var base = await crypto.subtle.importKey("raw", new TextEncoder().encode(code), "PBKDF2", false, ["deriveKey"]);
    return crypto.subtle.deriveKey(
      {name:"PBKDF2", salt:new TextEncoder().encode("elohim-notepen"), iterations:80000, hash:"SHA-256"},
      base, {name:"AES-GCM", length:256}, false, ["encrypt","decrypt"]
    );
  }
  async function seal(code, text){
    var iv = crypto.getRandomValues(new Uint8Array(12));
    var ct = new Uint8Array(await crypto.subtle.encrypt({name:"AES-GCM", iv:iv}, await derive(code), new TextEncoder().encode(text)));
    return b64(iv) + "." + b64(ct);
  }
  async function openSeal(code, payload){
    var parts = String(payload).split(".");
    if(parts.length !== 2) throw new Error("seal");
    var plain = await crypto.subtle.decrypt({name:"AES-GCM", iv:unb64(parts[0])}, await derive(code), unb64(parts[1]));
    return new TextDecoder().decode(plain);
  }
  function address(){
    if(location.protocol === "http:" || location.protocol === "https:") return location.origin.replace(/\/$/, "");
    return (localStorage.getItem("notepen-sync-url") || "").replace(/\/$/, "");
  }
  function stamp(){
    var n = Date.now();
    localStorage.setItem("notepen-updated", String(n));
    return n;
  }
  async function pullPush(){
    var code = localStorage.getItem("notepen-link") || "";
    var base = address();
    if(!code || !base) return;
    var hash = await sha(code);
    var localUpdated = Number(localStorage.getItem("notepen-updated") || 0);
    var res = await fetch(base + "/api/notepen?code=" + hash);
    if(!res.ok) return;
    var remote = await res.json();
    var remoteUpdated = Number(remote.updated || 0);
    if(remote.payload && remoteUpdated > localUpdated){
      var text = await openSeal(code, remote.payload);
      pad.value = text;
      localStorage.setItem("notepen-text", text);
      localStorage.setItem("notepen-updated", String(remoteUpdated));
      pad.dispatchEvent(new Event("input"));
      return;
    }
    if(localUpdated > remoteUpdated){
      var body = {code:hash, payload:await seal(code, pad.value), updated:localUpdated};
      await fetch(base + "/api/notepen", {method:"POST", headers:{"content-type":"application/json"}, body:JSON.stringify(body)});
    }
  }
  function download(name, text){
    var blob = new Blob([text], {type:"text/plain"});
    var a = document.createElement("a");
    a.href = URL.createObjectURL(blob);
    a.download = name;
    a.click();
    setTimeout(function(){ URL.revokeObjectURL(a.href); }, 1500);
  }
  async function saveCopy(){
    var code = prompt("Link code. Use the same words on the phone and the computer.", localStorage.getItem("notepen-link") || "");
    if(!code) return;
    code = code.trim();
    localStorage.setItem("notepen-link", code);
    var updated = stamp();
    var payload = "ELOHIM-NOTEPEN-1\n" + updated + "\n" + await seal(code, pad.value);
    if(window.Notepen && Notepen.shareNote) Notepen.shareNote(payload);
    else download("elohim-notepen.note", payload);
  }
  async function openCopy(text){
    var lines = String(text || "").replace(/^\uFEFF/, "").split(/\r?\n/);
    if(lines[0] !== "ELOHIM-NOTEPEN-1") throw new Error("file");
    var code = localStorage.getItem("notepen-link") || "";
    code = prompt("Link code for this backup.", code);
    if(!code) return;
    code = code.trim();
    localStorage.setItem("notepen-link", code);
    var body = lines.slice(2).join("\n");
    var plain = await openSeal(code, body);
    pad.value = plain;
    localStorage.setItem("notepen-text", plain);
    var updated = Number(lines[1]) || Date.now();
    localStorage.setItem("notepen-updated", String(updated));
    pad.dispatchEvent(new Event("input"));
  }
  btn.addEventListener("click", function(){
    saveCopy().catch(function(){ alert("Could not make the backup."); });
  });
  var restore = document.getElementById("restore");
  var picker = document.createElement("input");
  picker.type = "file";
  picker.accept = ".note,text/plain";
  picker.hidden = true;
  document.body.appendChild(picker);
  if(restore) restore.addEventListener("click", function(){ picker.click(); });
  picker.addEventListener("change", function(){
    var file = picker.files && picker.files[0];
    picker.value = "";
    if(!file) return;
    var reader = new FileReader();
    reader.onload = function(){
      openCopy(String(reader.result || "")).catch(function(){ alert("That backup did not open. Use the same link code."); });
    };
    reader.readAsText(file);
  });
  pad.addEventListener("input", function(){
    stamp();
    clearTimeout(timer);
    timer = setTimeout(function(){ pullPush().catch(function(){}); }, 1500);
  });
  window.addEventListener("online", function(){ pullPush().catch(function(){}); });
  setTimeout(function(){ pullPush().catch(function(){}); }, 1200);
})();
