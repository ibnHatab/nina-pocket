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
      <div class="v"></div><div><button class="up" hidden></button><span class="msg"></span></div></div>`;
    const q = (s) => this.root.querySelector(s);
    q(".up").addEventListener("click", async () => {
      const act = this.installed ? ["plugin_uninstall", "nina-android"] : ["plugin_install", "nina-android"];
      q(".msg").textContent = this.installed ? "back to the app's own…" : "updating…";
      const r = await fetch(`${panelOf()}/api/do`, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ action: act[0], arg: act[1] }) })
        .then((r) => r.json()).catch((e) => ({ error: String(e) }));
      q(".msg").textContent = r?.error || "done: restart her (her Plugins card) to use it";
    });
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
