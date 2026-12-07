// nina-android's card on her settings page (the user, 2026-11-29: every plugin its own card): what the app's own plugin
// does, its version (the app's own, or updated from the marketplace) and what she can open on this device. It talks to
// Nina only through her panel.
const panelOf = () => (location.port === "8770" ? location.origin : `http://${location.hostname}:8770`);
const OPENS = ["a web page", "a web search", "the dialer with a number (it does not call)", "a text message or an email, ready to send",
  "a place on the map, directions", "the share sheet", "an app by its name", "music in another app", "the Clock's alarm and timer",
  "a settings screen (Wi-Fi, Bluetooth, sound, display, apps, battery)"];
class NinaAndroidCard extends HTMLElement {
  setConfig(c) {
    this.c = c || {};
    if (this.root) return;
    this.root = this.attachShadow({ mode: "open" });
    this.root.innerHTML = `<style>
      .card { border-radius: 14px; padding: 14px 16px; color: #f3eee8; font: 14px/1.45 Roboto, "Noto Sans", system-ui, sans-serif;
              background: linear-gradient(180deg, rgba(36,30,28,.96), rgba(22,19,18,.98)); }
      h3 { margin: 0 0 2px; font-size: 16px; font-weight: 500; } .sub { opacity: .7; font-size: .85em; margin-bottom: 8px; }
      ul { margin: 6px 0 0 18px; padding: 0; } li { margin: 1px 0; } .v { margin: 8px 0 0; }
      button { border: 0; border-radius: 999px; padding: 7px 16px; font: inherit; cursor: pointer; background: #d97757; color: #fff; margin-top: 10px; }
      button.ghost { background: rgba(255,255,255,.1); color: #f3eee8; } .msg { font-size: .85em; opacity: .8; margin-left: 8px; }</style>
      <div class="card"><h3>Android</h3><div class="sub">this phone or tablet: its media player plays her music, and she opens things on it for you (you finish them there)</div>
      <div>She can open:</div><ul>${OPENS.map((o) => `<li>${o}</li>`).join("")}</ul>
      <div class="v"></div><div><button class="up" hidden></button><span class="msg"></span></div>
      <div class="near" hidden><h3 style="margin-top:14px">In the background</h3>
        <label style="display:block"><input type="checkbox" class="nbg"> <b>Running in the background</b>: she keeps going behind other apps (a notification stays): her words come as notifications, and this phone stays the owner's at a paired place. Off, Android may suspend her until you open her.</label>
        <label style="display:block;margin-top:8px"><input type="checkbox" class="nls"> <b>Listening in the background</b>: you can call her by her name while another app is in front (a book, music): it pauses while you talk</label>
        <div class="sub nbgnote"></div>
        <h3 style="margin-top:14px">The owner's phone</h3>
        <div class="sub">paired with a place's Nina, this phone is its owner while it is near her: what anyone asks there is done without asking back</div>
        <div class="nplaces"></div>
        <div><button class="nscan">Scan the pairing code</button><button class="ghost npaste" style="margin-left:8px">Paste its text</button><span class="msg nmsg"></span></div>
        <div class="ntextrow" hidden><input class="ntext" placeholder="nina-pair:1:…" style="width:62%;font:inherit;padding:6px 10px;border-radius:10px;border:1px solid rgba(255,255,255,.25);background:rgba(0,0,0,.4);color:#fff;margin-top:8px"><button class="nok" style="margin-left:8px">Pair</button></div></div></div>`;
    const q = (s) => this.root.querySelector(s);
    q(".up").addEventListener("click", async () => {
      const act = this.installed ? ["plugin_uninstall", "nina-android"] : ["plugin_install", "nina-android"];
      q(".msg").textContent = this.installed ? "back to the app's own…" : "updating…";
      const r = await fetch(`${panelOf()}/api/do`, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ action: act[0], arg: act[1] }) })
        .then((r) => r.json()).catch((e) => ({ error: String(e) }));
      q(".msg").textContent = r?.error || "done: restart her (her Plugins card) to use it";
    });
    // the owner's phone (Nina Pocket's Near: arm64 builds; nina-live docs/design/near-phone.md): pair, see, unpair
    const app = window.NinaApp, near = () => { try { return JSON.parse(app.near()); } catch (e) { return { available: false }; } };
    const drawNear = (msg) => {
      const n = near();
      q(".near").hidden = !n.available;
      if (!n.available) return;
      const box = q(".nplaces"); box.textContent = "";
      for (const p of n.places || []) {
        const row = document.createElement("div"), b = document.createElement("button");
        row.textContent = `Paired with ${p}` + (n.state === "on" ? ": her signal is on" : n.state && n.state !== "off" ? `: ${n.state}` : "");
        b.textContent = "Unpair"; b.className = "ghost"; b.style.marginLeft = "8px";
        b.addEventListener("click", () => { app.nearUnpair(p); drawNear("forgotten on this phone; remove it on her card at the place too"); });
        row.appendChild(b); box.appendChild(row);
      }
      q(".nbg").checked = !!n.background;
      q(".nls").checked = !!n.background && !!n.listen; q(".nls").disabled = !n.background;
      q(".nbgnote").textContent = !n.background || !n.listen ? "" : n.wake_word ? "On: a notification stays while she listens. Only her name wakes her; nothing else leaves the phone."
        : "Not listening yet: switch her wake word on (her settings, the Nina card) and restart her. Without it she would hear everything, so the microphone stays off behind other apps.";
      if (msg !== undefined) q(".nmsg").textContent = msg;
    };
    if (app?.near) {
      q(".nbg").addEventListener("change", () => { app.set("background", q(".nbg").checked); setTimeout(drawNear, 600); setTimeout(drawNear, 3000); });
      q(".nls").addEventListener("change", () => { app.set("listen", q(".nls").checked); setTimeout(drawNear, 600); setTimeout(drawNear, 3000); });
      q(".nscan").addEventListener("click", () => { q(".nmsg").textContent = "opening the camera…"; app.nearScan(); });
      const pairText = (text) => { const why = app.nearPair(text.trim()); if (!why) { q(".ntextrow").hidden = true; q(".ntext").value = ""; } drawNear(why || "paired"); setTimeout(drawNear, 1500); };
      q(".npaste").addEventListener("click", async () => {
        let text = "";
        try { text = await navigator.clipboard.readText(); } catch (e) { /* no clipboard for this page: typed or pasted into the field */ }
        if (/^nina-pair:/.test(text.trim())) return pairText(text);
        q(".ntextrow").hidden = false; q(".ntext").focus();
      });
      q(".nok").addEventListener("click", () => { if (q(".ntext").value.trim()) pairText(q(".ntext").value); });
      window.addEventListener("nina-near", (e) => { drawNear(e.detail || "paired"); setTimeout(drawNear, 1500); });
      drawNear();
    }
    fetch(`${panelOf()}/api/state`).then((r) => r.json()).then((s) => this.take(s.facts?.settings?.market)).catch(() => {});
  }
  getCardSize() { return 5; }
  take(m) {
    const a = (m?.available || []).find((x) => x.name === "nina-android"), i = (m?.installed || []).find((x) => x.name === "nina-android");
    this.installed = !!i;
    const q = (s) => this.root.querySelector(s);
    q(".v").textContent = i ? `Updated from ${i.marketplace}: ${i.version}${i.commit ? " (" + i.commit + ")" : ""}.` : "The app's own copy" + (a?.version ? `; ${a.version} is in the marketplace.` : ".");
    if (a?.upgradable) { const b = q(".up"); b.hidden = false; b.textContent = i ? "Use the app's own" : "Update"; b.className = i ? "up ghost" : "up"; }
  }
}
if (!customElements.get("nina-android-card")) customElements.define("nina-android-card", NinaAndroidCard);
