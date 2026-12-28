/* Sends medication reminders to the carer page (web push).
   Runs every 15 minutes from .github/workflows/carer-reminders.yml.
   Reads Bruce's synced record and sends a notification when a dose is due, then every hour
   while it is still not ticked off. Needs repository secrets FIREBASE_URL and FAMILY_CODE. */
const webpush = require("web-push");

const BASE = (process.env.FIREBASE_URL || "").replace(/\/+$/, "");
const CODE = process.env.FAMILY_CODE || "";
const NOW = process.env.NOW ? +process.env.NOW : Date.now();
const DRY = !!process.env.DRY_RUN;
const H = 36e5;
const GROUPS = [{g: "CBD oil", dose: "0.2 ml"}, {g: "Forthyron", dose: "200 mcg, 1 pill"}];
const CHEW = {n: "Flea, tick & worming chewable", dose: "1 chewable", dom: 15};
const LT = {Medication: 1, Symptom: 1, Note: 1};

const arr = v => Array.isArray(v) ? v.filter(Boolean) : v && typeof v === "object" ? Object.values(v) : [];
const tk = (p, k) => (p + k).replace(/[.$#\[\]\/]/g, "_");
const lkey = e => e.n + "|" + e.at + "|" + (e.skipped ? 1 : 0);
const tm = t => new Date(t).toLocaleTimeString("en-US", {hour: "numeric", minute: "2-digit"});
const url = (code, path = "") => BASE + "/dogcare/" + encodeURIComponent(code) + path + ".json";

async function get(code) { const r = await fetch(url(code)); if (!r.ok) throw new Error("GET " + r.status); return (await r.json()) || {} }
async function patch(code, body) {
  if (DRY) { console.log("PATCH", code, JSON.stringify(body).slice(0, 200)); return }
  const r = await fetch(url(code), {method: "PATCH", body: JSON.stringify(body)}); if (!r.ok) throw new Error("PATCH " + r.status)
}

function log(doc) {
  const del = doc.del || {};
  return arr(doc.log).filter(e => LT[e.type] && !(del[tk("l", lkey(e))] && !(e.ct > del[tk("l", lkey(e))]))).sort((a, b) => b.at - a.at)
}
function iso(d) { return d.getFullYear() + "-" + String(d.getMonth() + 1).padStart(2, "0") + "-" + String(d.getDate()).padStart(2, "0") }
function doseOf(doc, g, fb) {
  const td = iso(new Date(NOW));
  const es = arr(doc.meds).filter(e => e.n && e.n.toLowerCase() === g.toLowerCase() && (!e.d || e.d <= td))
    .sort((a, b) => (a.d || "") < (b.d || "") ? -1 : (a.d || "") > (b.d || "") ? 1 : a.id - b.id);
  return es.length && es[es.length - 1].dose ? es[es.length - 1].dose : fb
}
/* Same rule as the app: next dose 12 h after the last given (+12 h per skip since), alternating AM/PM. */
function nextOf(G, L) {
  const names = [G.g + " (AM)", G.g + " (PM)"], ents = L.filter(e => names.includes(e.n)), lg = ents.find(e => !e.skipped);
  if (!lg) return null; // no history yet: nothing to remind about
  const sk = ents.filter(e => e.skipped && e.at > lg.at).length;
  return lg.at + 12 * H * (sk + 1)
}
function chewDue(L) {
  const l = L.find(e => e.n === CHEW.n), n = new Date(NOW);
  const d = l ? (a => new Date(a.getFullYear(), a.getMonth() + 1, CHEW.dom))(new Date(l.at)) : new Date(n.getFullYear(), n.getMonth(), CHEW.dom);
  return new Date(d.getFullYear(), d.getMonth(), d.getDate(), 9).getTime()
}

async function main() {
  if (!BASE || !CODE) { console.log("FIREBASE_URL / FAMILY_CODE secrets not set: nothing to do."); return }
  const PCODE = CODE + "_push";
  const [doc, pd] = await Promise.all([get(CODE), get(PCODE)]);
  let vapid = pd.vapid;
  if (!vapid || !vapid.publicKey) {
    vapid = webpush.generateVAPIDKeys();
    await patch(PCODE, {vapid});
    console.log("Created reminder keys. The carer can now turn on reminders.");
  }
  webpush.setVapidDetails("mailto:noreply@bruce-care.invalid", vapid.publicKey, vapid.privateKey);
  const subs = Object.entries(pd.subs || {});
  const sent = pd.sent || {}, L = log(doc), out = [];

  // daily meds: one notification for the doses due together
  const due = GROUPS.map(G => ({...G, T: nextOf(G, L), dose: doseOf(doc, G.g, G.dose)})).filter(x => x.T);
  if (due.length) {
    const T = Math.min(...due.map(x => x.T)), grp = due.filter(x => Math.abs(x.T - T) < 2 * H);
    const k = Math.floor((NOW - T) / H), key = "d" + T, pm = new Date(T).getHours() >= 12;
    if (NOW >= T && NOW - T < 12 * H && !(sent[key] >= k)) {
      out.push({key, k, msg: {
        title: k ? "Bruce's " + (pm ? "evening" : "morning") + " meds are overdue" : "Time for Bruce's " + (pm ? "evening" : "morning") + " meds",
        body: grp.map(x => x.g + " " + x.dose).join(", ") + (k ? ". Was due " + tm(T) + "." : "."), tag: key}})
    }
  }
  // monthly chewable: from 9 AM on its due day, hourly in the daytime until given
  const cd = chewDue(L), hr = new Date(NOW).getHours();
  if (NOW >= cd && NOW - cd < 7 * 24 * H && hr >= 8 && hr < 21) {
    const k = Math.floor((NOW - cd) / H), key = "c" + cd;
    if (!(sent[key] >= k)) out.push({key, k, msg: {title: "Bruce's monthly chewable is due", body: CHEW.n + ", " + CHEW.dose + ".", tag: key}});
  }

  if (!out.length) { console.log("Nothing due."); return }
  if (!subs.length) { console.log("Due, but no phone has turned on reminders yet."); return }
  const upd = {};
  for (const o of out) {
    for (const [id, s] of subs) {
      if (DRY) { console.log("SEND to", s.name || id, JSON.stringify(o.msg)); continue }
      try { await webpush.sendNotification(s.sub, JSON.stringify(o.msg), {TTL: 3600, urgency: "high"}) }
      catch (e) { console.log("Send failed for", s.name || id, e.statusCode || e.message); if (e.statusCode === 404 || e.statusCode === 410) upd["subs/" + id] = null }
    }
    upd["sent/" + o.key] = o.k;
    console.log("Sent:", o.msg.title);
  }
  for (const key of Object.keys(sent)) if (NOW - +key.slice(1) > 3 * 24 * H) upd["sent/" + key] = null;
  await patch(PCODE, upd);
}
main().catch(e => { console.error(e); process.exit(1) });
