/* Service worker for the carer page: shows medication reminders sent from the repo's scheduled job. */
self.addEventListener("install", function () { self.skipWaiting() });
self.addEventListener("activate", function (e) { e.waitUntil(self.clients.claim()) });
self.addEventListener("push", function (e) {
  var d = {};
  try { d = e.data ? e.data.json() : {} } catch (x) { d = {title: "Bruce's medication", body: e.data ? e.data.text() : ""} }
  e.waitUntil(self.registration.showNotification(d.title || "Bruce's medication", {
    body: d.body || "", tag: d.tag || "bruce", renotify: true, icon: "assets/icon-only.png", badge: "assets/icon-only.png", data: {url: "carer.html"}
  }));
});
self.addEventListener("notificationclick", function (e) {
  e.notification.close();
  e.waitUntil(self.clients.matchAll({type: "window", includeUncontrolled: true}).then(function (list) {
    for (var i = 0; i < list.length; i++) if (/carer\.html/.test(list[i].url)) return list[i].focus();
    return self.clients.openWindow("carer.html");
  }));
});
