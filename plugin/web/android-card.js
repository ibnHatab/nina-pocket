// nina-android's card on her settings page (the user, 2026-11-29: every plugin its own card): what the app's own plugin
// does, its version (the app's own, or updated from the marketplace) and what she can open on this device. It talks to
// Nina only through her panel.
const panelOf = () => (location.port === "8770" ? location.origin : `http://${location.hostname}:8770`);
const OPENS = ["a web page", "a web search", "the dialer with a number (it does not call)", "a text message or an email, ready to send",
  "a place on the map, directions", "the share sheet", "an app by its name", "music in another app", "the Clock's alarm and timer",
  "a settings screen (Wi-Fi, Bluetooth, sound, display, apps, battery)"];
// On her card frame and sheet (window.Nina.Base, nina-ui.js; the user, 2026-12-09: "move the Android card onto the
// shared switch"): its on-or-off settings her switch, its rows, buttons and notes hers; no style of its own.
await customElements.whenDefined("nina-whatsapp-card"); // nina-cards.js loaded: window.Nina is there
const { Base } = window.Nina;
class NinaAndroidCard extends Base {
  setConfig(c) {
    this.c = c || {};
    if (this.root) return;
    const el = this.frame("explain", 2, "mdi:cellphone", "Android",
      "this phone or tablet: its media player plays her music, and she opens things on it for you (you finish them there)");
    // what may be hidden is a plain div (her sheet's .row is a flex box: hidden would not hide it)
    el.innerHTML = `
      <div class="note">She can open:</div><ul class="note">${OPENS.map((o) => `<li>${o}</li>`).join("")}</ul>
      <div class="note v"></div><div class="row"><div hidden class="uprow"><button class="up"></button></div><span class="note msg"></span></div>
      <div class="near" hidden>
        <div class="row"><label>In the background</label><input type="checkbox" class="nbg" aria-label="running in the background"></div>
        <div class="note">She keeps going behind other apps (a notification stays): her words come as notifications, and this phone stays the owner's at a paired place. Off, Android may suspend her until you open her.</div>
        <div class="row"><label>Listening</label><input type="checkbox" class="nls" aria-label="listening in the background"></div>
        <div class="note">You can call her by her name while another app is in front (a book, music): it pauses while you talk.</div>
        <div class="note nbgnote"></div>
        <div class="row"><label>The owner's phone</label></div>
        <div class="note">Paired with a place's Nina, this phone is its owner while it is near her: what anyone asks there is done without asking back.</div>
        <div class="nplaces"></div>
        <div class="row"><button class="nscan">Scan the pairing code</button><button class="ghost npaste">Paste its text</button></div>
        <div class="note nmsg"></div>
        <div class="ntextrow" hidden><div class="row"><input class="ntext" placeholder="nina-pair:1:…"><button class="nok">Pair</button></div></div></div>`;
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
        const row = document.createElement("div"), t = document.createElement("span"), b = document.createElement("button");
        row.className = "row";
        t.textContent = `Paired with ${p}` + (n.state === "on" ? ": her signal is on" : n.state && n.state !== "off" ? `: ${n.state}` : "");
        b.textContent = "Unpair"; b.className = "ghost";
        b.addEventListener("click", () => { app.nearUnpair(p); drawNear("forgotten on this phone; remove it on her card at the place too"); });
        row.append(t, b); box.appendChild(row);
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
    if (a?.upgradable) { const b = q(".up"); q(".uprow").hidden = false; b.textContent = i ? "Use the app's own" : "Update"; b.className = i ? "up ghost" : "up"; }
  }
}
if (!customElements.get("nina-android-card")) customElements.define("nina-android-card", NinaAndroidCard);
