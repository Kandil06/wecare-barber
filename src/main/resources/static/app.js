// We Care — mobile web client for the booking API.
// Market defaults (Egypt); replaced at startup by /api/config/app.
let REGION = { currency: "EGP", currencyLabel: "EGP", phonePrefix: "+20", defaultCity: "Cairo", defaultLat: 30.0444, defaultLng: 31.2357,
  freeCancellationHours: 3, mobilePattern: "", showDemoAccounts: false };
const DAYS = ["MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY"];
const PACKAGES = ["MEN_PACKAGE", "WOMEN_PACKAGE"];

const store = {
  get(k) { try { return JSON.parse(localStorage.getItem(k)); } catch { return null; } },
  set(k, v) { try { localStorage.setItem(k, JSON.stringify(v)); } catch { /* private mode */ } },
  del(k) { try { localStorage.removeItem(k); } catch { /* ignore */ } },
};

const state = {
  token: store.get("token"),
  user: store.get("user"),
  lang: store.get("lang") || ((navigator.language || "").startsWith("ar") ? "ar" : "en"),
  location: null,
  categories: [],
  filters: { category: "", minPrice: "", maxPrice: "", shopType: "", homeService: false, date: today(1), onlyAvailable: false, sort: "RECOMMENDED", radiusKm: 10 },
  searches: 0,
};

const $view = document.getElementById("view");

// ---------- language ----------
function t(key, vars = {}) {
  const s = I18N[state.lang]?.[key] ?? I18N.en[key] ?? key;
  return s.replace(/\{(\w+)\}/g, (_, k) => vars[k] ?? "");
}
function label(kind, code) {
  return LABELS[state.lang]?.[kind]?.[code] ?? LABELS.en[kind]?.[code] ?? nice(code);
}
function catName(code, fallback) {
  return LABELS[state.lang]?.category?.[code] ?? fallback ?? state.categories.find(c => c.code === code)?.name ?? nice(code);
}
const locale = () => state.lang === "ar" ? "ar-EG-u-nu-latn" : "en-EG";

function applyLanguage() {
  document.documentElement.lang = state.lang;
  document.documentElement.dir = state.lang === "ar" ? "rtl" : "ltr";
  document.querySelectorAll("[data-i18n]").forEach(el => el.textContent = t(el.dataset.i18n));
  document.getElementById("lang").textContent = t("langSwitch");
}
function setLanguage(lang) {
  state.lang = lang;
  store.set("lang", lang);
  applyLanguage();
  nativePush.send(); // pushes follow the app's language
  route();
}

// ---------- helpers ----------
function esc(s) {
  return String(s ?? "").replace(/[&<>"']/g, c => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
}
// Date as YYYY-MM-DD in the market's time zone (from /api/config/app), not UTC: toISOString() would
// give yesterday's date in Cairo between midnight and 02:00/03:00. Falls back to the device's zone.
function today(offset = 0) {
  const opts = { year: "numeric", month: "2-digit", day: "2-digit" };
  if (REGION.timeZone) opts.timeZone = REGION.timeZone;
  return new Intl.DateTimeFormat("en-CA", opts).format(new Date(Date.now() + offset * 86400000));
}
const time = iso => iso ? iso.slice(11, 16) : "";
const dateTime = iso => iso ? new Date(iso).toLocaleDateString(locale(), { weekday: "short", day: "numeric", month: "short" }) + " · " + time(iso) : "";
const money = v => v == null ? "" : Number(v).toLocaleString(locale(), { maximumFractionDigits: 0 }) + " "
  + (state.lang === "ar" ? CURRENCY_AR[REGION.currency] || REGION.currencyLabel : REGION.currencyLabel);
const nice = s => String(s).toLowerCase().replace(/_/g, " ").replace(/^./, c => c.toUpperCase());
const stars = n => "★".repeat(Math.round(n)) + "☆".repeat(5 - Math.round(n));
function ratingBadge(avg, count) {
  if (!count) return `<span class="rating muted">☆ ${t("newShop")}</span>`;
  return `<span class="rating">★ ${avg.toFixed(1)} <span class="muted">(${count})</span></span>`;
}
const policyText = () => t("policyText", { hours: REGION.freeCancellationHours });

/** Same check as the server (PhoneNumbers.java): a local mobile, written in any of the usual ways. */
function validMobile(phone) {
  let p = String(phone || "").replace(/[٠-٩]/g, d => "٠١٢٣٤٥٦٧٨٩".indexOf(d)).replace(/[\s().\-]/g, "");
  if (p.startsWith("00")) p = "+" + p.slice(2);
  else if (p.startsWith("0")) p = REGION.phonePrefix + p.slice(1);
  if (p.startsWith(REGION.phonePrefix.slice(1))) p = "+" + p;
  return p.startsWith(REGION.phonePrefix)
    && new RegExp("^(?:" + (REGION.mobilePattern || "[0-9]+") + ")$").test(p.slice(REGION.phonePrefix.length));
}

/** WhatsApp and call buttons. The server builds the links, with a ready-made message in the app's language. */
async function loadContact(el, path) {
  const run = el.dataset.run = String(Math.random());
  let c;
  try { c = await api(path + (path.includes("?") ? "&" : "?") + "lang=" + state.lang); } catch { return; }
  if (el.dataset.run !== run) return; // the customer picked something else meanwhile
  el.innerHTML = c.whatsappUrl ? `
    <a class="btn small pinkbtn" target="_blank" rel="noopener" style="text-decoration:none" href="${esc(c.whatsappUrl)}">${t("whatsapp")}</a>
    <a class="btn small pinkbtn" style="text-decoration:none" href="${esc(c.callUrl)}">${t("call")}</a>`
    : `<span class="muted">${t("noContact")}</span>`;
}

function toast(msg, err = false) {
  const el = document.createElement("div");
  el.className = "toast" + (err ? " err" : "");
  el.textContent = msg;
  document.body.appendChild(el);
  setTimeout(() => el.remove(), 2800);
}

async function api(path, { method = "GET", body, blob = false } = {}) {
  const form = body instanceof FormData; // file upload: the browser sets the multipart Content-Type
  const headers = { "Accept-Language": state.lang };
  if (!form) headers["Content-Type"] = "application/json";
  if (state.token) headers.Authorization = "Bearer " + state.token;
  const res = await fetch((window.WECARE_API_BASE || "") + path, { method, headers, body: form ? body : body ? JSON.stringify(body) : undefined });
  if (res.status === 401 && state.token) { logout(); throw new Error(t("pleaseLogin")); }
  if (blob && res.ok) return res.blob();
  const text = await res.text();
  const data = text ? JSON.parse(text) : null;
  if (!res.ok) throw new Error(data?.detail || res.statusText || "Request failed");
  return data;
}

function setSession(auth) {
  state.token = auth.token; state.user = auth.user;
  store.set("token", auth.token); store.set("user", auth.user);
  renderChrome();
  nativePush.sync();
}
function logout() {
  nativePush.unregister(state.token); // this phone stops getting the leaving account's pushes
  state.token = null; state.user = null;
  store.del("token"); store.del("user");
  renderChrome();
  location.hash = "#/";
}

function renderChrome() {
  const who = document.getElementById("who");
  who.innerHTML = state.user ? `${esc(state.user.fullName)}<br><span style="color:var(--dusty-pink)">${label("role", state.user.role)}</span>` : t("guest");
  document.getElementById("nav-owner").hidden = !(state.user && state.user.role === "SHOP_OWNER");
  const navAdmin = document.getElementById("nav-admin");
  const moderates = !!state.user && (state.user.role === "ADMIN" || state.user.role === "MODERATOR");
  navAdmin.hidden = !moderates;
  const navAdminLabel = navAdmin.querySelector("[data-i18n]");
  if (navAdminLabel) {
    // keep data-i18n in step so applyLanguage() relabels it correctly after a language switch
    navAdminLabel.dataset.i18n = state.user?.role === "MODERATOR" ? "navModeration" : "navAdmin";
    navAdminLabel.textContent = t(navAdminLabel.dataset.i18n);
  }
  document.getElementById("bell").hidden = !state.user;
  const route = (location.hash.split("/")[1] || "explore").replace("shop", "explore").replace("favorites", "account");
  document.querySelectorAll(".nav a").forEach(a => a.classList.toggle("on", a.dataset.nav === route || (route === "" && a.dataset.nav === "explore")));
  refreshBadge();
}

async function refreshBadge() {
  const badge = document.getElementById("badge");
  if (!state.token) { badge.hidden = true; return; }
  try {
    const { count } = await api("/api/notifications/unread-count");
    badge.textContent = count > 9 ? "9+" : count;
    badge.hidden = !count;
  } catch { /* offline */ }
}

// ---------- Explore ----------
async function viewExplore() {
  const f = state.filters;
  $view.innerHTML = `
    ${state.token ? `<a class="favlink" href="#/favorites">♥\uFE0E ${t("favTitle")}</a>` : ""}
    <h2>${t("featured")}</h2>
    <div class="carousel" id="featured"><div class="muted">${t("loading")}</div></div>

    <h2>${t("findSlot")}</h2>
    <div class="card">
      <div class="chips" id="types">
        ${[["", t("all")], ["MEN", label("shopType", "MEN")], ["WOMEN", label("shopType", "WOMEN")], ["UNISEX", label("shopType", "UNISEX")]].map(([v, l]) =>
          `<button class="chip ${f.shopType === v ? "on" : ""}" data-type="${v}">${l}</button>`).join("")}
      </div>
      <label>${t("packages")}</label>
      <div class="chips" id="pkgs"></div>
      <label>${t("service")}</label>
      <select id="f-category"></select>
      <div class="grid2">
        <div><label>${t("minBudget")}</label><input id="f-min" type="number" min="0" inputmode="numeric" placeholder="0" value="${esc(f.minPrice)}"></div>
        <div><label>${t("maxBudget")}</label><input id="f-max" type="number" min="0" inputmode="numeric" placeholder="${t("any")}" value="${esc(f.maxPrice)}"></div>
      </div>
      <div class="grid2">
        <div><label>${t("date")}</label><input id="f-date" type="date" min="${today()}" value="${f.date}"></div>
        <div><label>${t("within")}</label><select id="f-radius">
          ${[2, 5, 10, 25, 50].map(r => `<option value="${r}" ${+f.radiusKm === r ? "selected" : ""}>${r} km</option>`).join("")}
        </select></div>
      </div>
      <label>${t("sortBy")}</label>
      <select id="f-sort">
        ${[["RECOMMENDED", t("sortRecommended")], ["DISTANCE", t("sortDistance")], ["PRICE", t("sortPrice")], ["RATING", t("sortRating")]].map(([v, l]) =>
          `<option value="${v}" ${f.sort === v ? "selected" : ""}>${l}</option>`).join("")}
      </select>
      <label class="toggle"><input type="checkbox" id="f-home" ${f.homeService ? "checked" : ""}> ${t("homeServiceFilter")}</label>
      <label class="toggle"><input type="checkbox" id="f-avail" ${f.onlyAvailable ? "checked" : ""}> ${t("onlyAvailable")}</label>
      <button class="btn block" id="go">${t("search")}</button>
      <div class="muted" id="loc" style="margin-top:10px;text-align:center"></div>
    </div>
    <div id="results"></div>`;

  const readFilters = () => {
    f.category = val("f-category"); f.minPrice = val("f-min"); f.maxPrice = val("f-max");
    f.date = val("f-date"); f.radiusKm = val("f-radius"); f.sort = val("f-sort");
    f.homeService = document.getElementById("f-home").checked;
    f.onlyAvailable = document.getElementById("f-avail").checked;
  };
  // Package chips and the service list only offer what fits the chosen Men / Women tab.
  const drawCategories = () => {
    const shown = categoriesFor(f.shopType);
    if (f.category && !shown.some(c => c.code === f.category)) f.category = "";
    document.getElementById("pkgs").innerHTML = shown.filter(c => PACKAGES.includes(c.code)).map(c =>
      `<button class="chip pkg ${f.category === c.code ? "on" : ""}" data-pkg="${c.code}">${esc(catName(c.code, c.name))}</button>`).join("");
    document.getElementById("f-category").innerHTML = `<option value="">${t("anyService")}</option>` + shown.map(c =>
      `<option value="${c.code}" ${f.category === c.code ? "selected" : ""}>${esc(catName(c.code, c.name))}</option>`).join("");
    // Package chips: one tap searches men's or women's packages; tap again to clear.
    document.querySelectorAll("#pkgs .chip").forEach(b => b.onclick = () => {
      readFilters();
      f.category = f.category === b.dataset.pkg ? "" : b.dataset.pkg;
      document.getElementById("f-category").value = f.category;
      document.querySelectorAll("#pkgs .chip").forEach(x => x.classList.toggle("on", x.dataset.pkg === f.category));
      search(true);
    });
  };
  drawCategories();
  document.querySelectorAll("#types .chip").forEach(b => b.onclick = () => {
    readFilters();
    f.shopType = b.dataset.type;
    document.querySelectorAll("#types .chip").forEach(x => x.classList.toggle("on", x === b));
    drawCategories();
    search(true);
  });
  document.getElementById("f-category").onchange = e =>
    document.querySelectorAll("#pkgs .chip").forEach(x => x.classList.toggle("on", x.dataset.pkg === e.target.value));
  document.getElementById("go").onclick = () => { readFilters(); search(true); };

  const loc = await getLocation();
  document.getElementById("loc").textContent = loc.demo ? t("locationOff", { city: REGION.defaultCity }) : t("usingLocation");
  loadFeatured(loc);
  search(false);
}

function val(id) { return document.getElementById(id).value; }

/** Categories for a Men / Women choice: that audience plus unisex ones. "" or UNISEX = everything. */
function categoriesFor(audience) {
  return state.categories.filter(c => !audience || audience === "UNISEX" || c.audience === "UNISEX" || c.audience === audience);
}

/** After "Use my current location": fill the empty city/area/street boxes from the pin. Never overwrites what the
 *  barber typed; if the lookup fails or finds nothing, the boxes simply stay as they are. */
async function fillAddressFromPin(at, note) {
  let place;
  try { place = await api(`/api/geo/reverse?lat=${at.lat}&lng=${at.lng}&lang=${state.lang}`); } catch { return; }
  if (!place) return;
  let filled = false;
  for (const [id, value] of [["a-city", place.city], ["a-area", place.area], ["a-address", place.address]]) {
    const el = document.getElementById(id);
    // A box we filled earlier (and the barber hasn't touched) follows the pin when it moves.
    if (el && value && (!el.value.trim() || el.dataset.auto === "1")) { el.value = value; el.dataset.auto = "1"; filled = true; }
  }
  if (filled && note && note.isConnected) note.textContent = t("locFilled");
}

/** Loads the map library (kept in /vendor, so nothing comes from another site) the first time a map is needed. */
let leafletLoading = null;
function loadLeaflet() {
  if (window.L) return Promise.resolve(window.L);
  if (leafletLoading) return leafletLoading;
  leafletLoading = new Promise((resolve, reject) => {
    const css = document.createElement("link");
    css.rel = "stylesheet"; css.href = "vendor/leaflet/leaflet.css";
    document.head.appendChild(css);
    const js = document.createElement("script");
    js.src = "vendor/leaflet/leaflet.js";
    js.onload = () => resolve(window.L);
    js.onerror = () => { leafletLoading = null; reject(new Error("map")); };
    document.head.appendChild(js);
  });
  return leafletLoading;
}

/** Map where the barber taps or drags the pin to the shop. onPick(lat, lng) runs for every new spot. */
async function pickerMap(el, start, onPick) {
  const L = await loadLeaflet();
  L.Icon.Default.imagePath = "vendor/leaflet/images/";
  const center = start ? [start.lat, start.lng] : [REGION.defaultLat, REGION.defaultLng];
  const map = L.map(el, { scrollWheelZoom: false }).setView(center, start ? 17 : 11);
  map.attributionControl.setPrefix(false); // keep only the OpenStreetMap credit
  L.tileLayer("https://tile.openstreetmap.org/{z}/{x}/{y}.png", {
    maxZoom: 19, attribution: "© <a href=\"https://www.openstreetmap.org/copyright\" target=\"_blank\" rel=\"noopener\">OpenStreetMap</a>"
  }).addTo(map);
  let marker = null;
  const place = (lat, lng) => {
    if (marker) marker.setLatLng([lat, lng]);
    else {
      marker = L.marker([lat, lng], { draggable: true }).addTo(map);
      marker.on("dragend", () => { const p = marker.getLatLng(); onPick(p.lat, p.lng); });
    }
  };
  if (start) place(start.lat, start.lng);
  map.on("click", e => { place(e.latlng.lat, e.latlng.lng); onPick(e.latlng.lat, e.latlng.lng); });
  return {
    moveTo(lat, lng) { place(lat, lng); map.setView([lat, lng], Math.max(map.getZoom(), 17)); },
    refresh() { map.invalidateSize(); }
  };
}

function getLocation() {
  if (state.location) return Promise.resolve(state.location);
  return new Promise(resolve => {
    const fallback = () => resolve(state.location = { lat: REGION.defaultLat, lng: REGION.defaultLng, demo: true });
    if (!navigator.geolocation) return fallback();
    navigator.geolocation.getCurrentPosition(
      p => resolve(state.location = { lat: p.coords.latitude, lng: p.coords.longitude, demo: false }),
      fallback, { timeout: 4000, maximumAge: 600000 });
  });
}

async function loadFeatured(loc) {
  const el = document.getElementById("featured");
  try {
    const list = await api(`/api/shops/featured?lat=${loc.lat}&lng=${loc.lng}`);
    el.innerHTML = list.length ? list.map((s, i) => `
      <div class="card ${["burgundy", "pink", "sand"][i % 3]} clickable" data-shop="${s.id}">
        <div class="row between"><span class="tag sponsored">${t("sponsored")}</span>${ratingBadge(s.averageRating, s.reviewCount)}</div>
        <h3 style="margin-top:10px">${esc(s.name)}</h3>
        <div class="muted">${esc(s.city || "")}${s.distanceKm != null ? " · " + s.distanceKm + " km" : ""}</div>
        <div style="margin-top:8px">${t("from")} <b>${money(s.fromPrice)}</b></div>
      </div>`).join("") : `<div class="muted">${t("noFeatured")}</div>`;
    bindShopLinks(el);
  } catch (e) { el.innerHTML = `<div class="muted">${esc(e.message)}</div>`; }
}

async function search(userInitiated) {
  const f = state.filters, loc = state.location;
  const el = document.getElementById("results");
  el.innerHTML = `<div class="empty">${t("searching")}</div>`;
  const q = new URLSearchParams({ lat: loc.lat, lng: loc.lng, radiusKm: f.radiusKm, sort: f.sort, homeService: f.homeService, onlyAvailable: f.onlyAvailable });
  for (const k of ["category", "minPrice", "maxPrice", "shopType", "date"]) if (f[k]) q.set(k, f[k]);
  try {
    const list = await api("/api/shops/search?" + q);
    el.innerHTML = `<h2>${list.length === 1 ? t("oneShopNearby") : t("shopsNearby", { n: list.length })}</h2>` + (list.length ? list.map(s => `
      <div class="card clickable" data-shop="${s.id}">
        <div class="row between">
          <div class="grow">
            <div class="row wrap" style="gap:6px;margin-bottom:6px">
              ${s.sponsored ? `<span class="tag sponsored">${t("sponsored")}</span>` : ""}
              <span class="tag">${label("shopType", s.shopType)}</span>
              ${s.homeServiceAvailable ? `<span class="tag dark">${t("homeService")}</span>` : ""}
            </div>
            <h3>${esc(s.name)}</h3>
            <div class="muted">${esc(s.address || s.city || "")}${s.distanceKm != null ? " · " + s.distanceKm + " km" : ""}</div>
            <div style="margin-top:4px">${ratingBadge(s.averageRating, s.reviewCount)}</div>
          </div>
          <div class="end">${heartBtn(s.id)}<div class="muted">${t("from")}</div><div class="price">${money(s.fromPrice)}</div></div>
        </div>
        ${s.nextFreeSlot ? `<div style="margin-top:10px" class="muted">${t("nextFree", { time: `<b style="color:var(--burgundy)">${time(s.nextFreeSlot)}</b>`, date: esc(f.date) })}</div>`
          : f.date ? `<div style="margin-top:10px" class="muted">${t("fullyBooked", { date: esc(f.date) })}</div>` : ""}
      </div>`).join("") : `<div class="empty">${t("noMatch")}</div>`);
    bindShopLinks(el);
    syncHearts(el);
  } catch (e) { el.innerHTML = `<div class="empty">${esc(e.message)}</div>`; }
}

function bindShopLinks(root) {
  root.querySelectorAll("[data-shop]").forEach(c => c.onclick = () => location.hash = "#/shop/" + c.dataset.shop);
}

// ---------- Shop page & booking ----------
function serviceRow(s) {
  return `
    <label class="service" style="text-transform:none;letter-spacing:0;font-size:1rem;color:var(--ink);margin:0">
      <input type="checkbox" value="${s.id}" data-home="${s.availableAtHome}">
      <div class="grow"><div>${esc(s.name)}</div><div class="muted">${t("min", { n: s.durationMinutes })}${s.availableAtHome ? " · " + t("atHomeOk") : ""}</div></div>
      <div class="price">${money(s.price)}</div>
    </label>`;
}

async function viewShop(id, showAll = false) {
  $view.innerHTML = `<div class="empty">${t("loading")}</div>`;
  let shop;
  try { shop = await api("/api/shops/" + id); } catch (e) { $view.innerHTML = `<div class="empty">${esc(e.message)}</div>`; return; }

  const sel = { ids: new Set(), date: state.filters.date || today(1), atHome: false, slot: null };
  // Men's and women's packages get their own sections at the top; other services are grouped by category.
  // Browsing Men (or Women): a unisex shop only lists that side's services unless "show all" is tapped.
  const audience = state.filters.shopType === "MEN" || state.filters.shopType === "WOMEN" ? state.filters.shopType : "";
  const fits = new Set(categoriesFor(audience).map(c => c.code));
  const visible = showAll || !audience ? shop.services : shop.services.filter(s => fits.has(s.category));
  const hiddenCount = shop.services.length - visible.length;
  const byCat = {};
  visible.forEach(s => (byCat[s.category] ||= []).push(s));
  const order = [...PACKAGES.filter(p => byCat[p]), ...Object.keys(byCat).filter(c => !PACKAGES.includes(c))];
  const hoursToday = shop.workingHours.find(w => w.dayOfWeek === DAYS[(new Date().getDay() + 6) % 7]);

  $view.innerHTML = `
    <div class="card burgundy" style="margin-top:18px">
      <div class="row between"><span class="tag sponsored">${label("shopType", shop.shopType)}</span><span class="row" style="gap:6px">${ratingBadge(shop.averageRating, shop.reviewCount)}${heartBtn(shop.id, true)}</span></div>
      <h1 style="margin-top:10px">${esc(shop.name)}</h1>
      <div class="muted" style="margin-top:4px">${esc(shop.address || "")}${shop.city ? ", " + esc(shop.city) : ""}</div>
      <div class="row wrap" style="margin-top:12px;gap:8px">
        <span class="tag">${hoursToday && !hoursToday.closed ? t("todayHours", { open: hoursToday.openTime.slice(0, 5), close: hoursToday.closeTime.slice(0, 5) }) : t("closedToday")}</span>
        <span class="tag">${t("chairs", { n: shop.chairs })}</span>
        ${shop.homeServiceAvailable ? `<span class="tag">${t("homeServiceFee", { fee: money(shop.homeServiceFee) })}</span>` : ""}
      </div>
      ${shop.description ? `<p style="margin:12px 0 0">${esc(shop.description)}</p>` : ""}
      <div class="row" style="margin-top:12px;gap:8px">
        <span class="row wrap" style="gap:8px" id="shop-contact"></span>
        <a class="btn small pinkbtn" target="_blank" rel="noopener" style="text-decoration:none" href="https://www.google.com/maps?q=${shop.latitude},${shop.longitude}">${t("directions")}</a>
      </div>
    </div>

    <h2>${t("chooseServices")}</h2>
    ${hiddenCount ? `<div class="muted" style="margin:-4px 0 10px">${t("showingFor", { who: label("shopType", audience) })} ·
      <a href="#" id="show-all" style="color:var(--burgundy)">${t("showAllServices", { n: hiddenCount })}</a></div>` : ""}
    ${order.map(cat => `
      <div class="card ${PACKAGES.includes(cat) ? "package" : ""}">
        <div class="eyebrow" style="margin-bottom:4px">${esc(catName(cat, byCat[cat][0].categoryName))}</div>
        ${byCat[cat].map(serviceRow).join("")}
      </div>`).join("") || `<div class="empty">${t("noServices")}</div>`}

    <h2>${t("pickTime")}</h2>
    <div class="card">
      <input type="date" id="b-date" min="${today()}" value="${sel.date}">
      ${shop.homeServiceAvailable ? `<label class="toggle"><input type="checkbox" id="b-home"> ${t("comeHome", { fee: money(shop.homeServiceFee) })}</label>
        <div id="home-fields" hidden><label>${t("homeAddress")}</label><input id="b-addr" placeholder="${t("homeAddressPh")}"></div>` : ""}
      <div id="slot-info" class="muted" style="margin:14px 0 10px">${t("selectService")}</div>
      <div class="slots" id="slots"></div>
    </div>

    <div class="card sand">
      <div class="row between"><div><div class="eyebrow">${t("total")}</div><div class="price" id="total" style="font-size:1.5rem">—</div></div>
      <div class="muted end" id="when"></div></div>
      <label>${t("notes")}</label>
      <textarea id="b-notes" rows="2" placeholder="${t("notesPh")}"></textarea>
      <button class="btn block" id="book" disabled>${t("book")}</button>
      <div class="muted" style="margin:12px 0 8px">${t("contactHint")}</div>
      <div class="row wrap" style="gap:8px" id="book-contact"></div>
      <details class="policy"><summary>${t("policyTitle")}</summary><p>${policyText()}</p></details>
    </div>

    <h2>${t("reviews")} ${shop.reviewCount ? `<span class="muted">${ratingBadge(shop.averageRating, shop.reviewCount)}</span>` : ""}</h2>
    <div id="reviews"><div class="muted">${t("loading")}</div></div>`;

  // The WhatsApp message follows what the customer has picked so far.
  const refreshContact = () => {
    const q = new URLSearchParams();
    if (sel.ids.size) q.set("serviceIds", [...sel.ids].join(","));
    if (sel.slot) q.set("start", sel.slot);
    loadContact(document.getElementById("book-contact"), `/api/shops/${id}/contact?${q}`);
  };
  loadContact(document.getElementById("shop-contact"), `/api/shops/${id}/contact`);
  refreshContact();

  const refresh = async () => {
    sel.slot = null;
    refreshContact();
    document.getElementById("book").disabled = true;
    document.getElementById("when").textContent = "";
    const slotsEl = document.getElementById("slots"), info = document.getElementById("slot-info");
    if (!sel.ids.size) { slotsEl.innerHTML = ""; info.textContent = t("selectService"); document.getElementById("total").textContent = "—"; return; }
    if (sel.atHome && [...document.querySelectorAll(".service input:checked")].some(i => i.dataset.home !== "true")) {
      slotsEl.innerHTML = ""; info.textContent = t("notAtHome"); return;
    }
    info.textContent = t("loadingTimes");
    try {
      const r = await api(`/api/shops/${id}/slots?date=${sel.date}&serviceIds=${[...sel.ids].join(",")}&atHome=${sel.atHome}`);
      document.getElementById("total").textContent = money(r.totalPrice);
      info.textContent = r.slots.length ? t("freeTimes", { min: r.totalDurationMinutes, n: r.slots.length }) : t("noTimes");
      slotsEl.innerHTML = r.slots.map(s => `<button class="slot" data-start="${s.start}">${time(s.start)}</button>`).join("");
      slotsEl.querySelectorAll(".slot").forEach(b => b.onclick = () => {
        slotsEl.querySelectorAll(".slot").forEach(x => x.classList.toggle("on", x === b));
        sel.slot = b.dataset.start;
        document.getElementById("when").textContent = dateTime(sel.slot);
        document.getElementById("book").disabled = false;
        refreshContact();
      });
    } catch (e) { info.textContent = e.message; slotsEl.innerHTML = ""; }
  };

  document.getElementById("show-all")?.addEventListener("click", e => { e.preventDefault(); viewShop(id, true); });
  document.querySelectorAll(".service input").forEach(i => i.onchange = () => {
    i.checked ? sel.ids.add(+i.value) : sel.ids.delete(+i.value); refresh();
  });
  document.getElementById("b-date").onchange = e => { sel.date = e.target.value; refresh(); };
  const home = document.getElementById("b-home");
  if (home) home.onchange = () => { sel.atHome = home.checked; document.getElementById("home-fields").hidden = !home.checked; refresh(); };

  document.getElementById("book").onclick = async () => {
    if (!state.token) { toast(t("loginToBook"), true); sessionStorage.setItem("after-login", location.hash); location.hash = "#/account"; return; }
    try {
      const b = await api("/api/bookings", { method: "POST", body: {
        shopId: +id, serviceIds: [...sel.ids], startTime: sel.slot, atHome: sel.atHome,
        homeAddress: sel.atHome ? val("b-addr") : null,
        homeLatitude: sel.atHome ? state.location?.lat : null, homeLongitude: sel.atHome ? state.location?.lng : null,
        notes: val("b-notes") || null } });
      toast(t("booked", { when: dateTime(b.startTime) }));
      location.hash = "#/bookings";
    } catch (e) { toast(e.message, true); refresh(); }
  };

  syncHearts($view);
  loadReviews(id);
}

async function loadReviews(shopId) {
  const el = document.getElementById("reviews");
  try {
    const list = await api(`/api/shops/${shopId}/reviews`);
    el.innerHTML = list.length ? list.map(r => `
      <div class="card">
        <div class="row between"><b>${esc(r.customerName)}</b><span class="stars">${stars(r.rating)}</span></div>
        ${r.comment ? `<p style="margin:6px 0 0">${esc(r.comment)}</p>` : ""}
        <div class="row between muted" style="margin-top:4px">
          <span>${new Date(r.createdAt).toLocaleDateString(locale(), { day: "numeric", month: "short", year: "numeric" })}</span>
          <a href="#" data-report="${r.id}" style="color:inherit">${t("reportReview")}</a></div>
      </div>`).join("") : `<div class="muted">${t("noReviews")}</div>`;
    el.querySelectorAll("[data-report]").forEach(a => a.onclick = async e => {
      e.preventDefault();
      if (!state.token) { toast(t("loginToReport"), true); return; }
      if (!confirm(t("reportConfirm"))) return;
      try { await api(`/api/shops/reviews/${a.dataset.report}/report`, { method: "POST" }); a.replaceWith(t("reported")); }
      catch (err) { toast(err.message, true); }
    });
  } catch (e) { el.innerHTML = `<div class="muted">${esc(e.message)}</div>`; }
}

// ---------- My bookings ----------
const active = b => ["PENDING", "CONFIRMED"].includes(b.status);
const stillRefundable = b => new Date() < new Date(b.freeCancellationUntil);

// Only old bookings have a fee, from before payments were removed. Show it only if it was really paid.
function depositLine(b) {
  if (!["PAID", "REFUNDED", "FORFEITED"].includes(b.depositStatus)) return "";
  const text = t("dep_" + b.depositStatus, { amount: money(b.depositAmount) });
  return text && Number(b.depositAmount) > 0 ? `<div class="deposit ${b.depositStatus}">${text}</div>` : "";
}

async function viewBookings() {
  if (!state.token) { return needLogin(t("loginWhy")); }
  $view.innerHTML = `<h2>${t("myAppointments")}</h2><div id="list"><div class="empty">${t("loading")}</div></div>
    <details class="policy card"><summary>${t("policyTitle")}</summary><p>${policyText()}</p></details>`;
  try {
    const list = await api("/api/bookings/mine");
    document.getElementById("list").innerHTML = list.length ? list.map(b => `
      <div class="card" id="booking-${b.id}">
        <div class="row between"><h3>${esc(b.shopName)}</h3><span class="status ${b.status}">${label("status", b.status)}</span></div>
        <div class="muted">${dateTime(b.startTime)} – ${time(b.endTime)}${b.atHome ? " · " + t("atHome") : ""}</div>
        <div style="margin:8px 0">${b.services.map(s => esc(s.name)).join(" · ")}</div>
        ${depositLine(b)}
        ${active(b) && b.depositStatus === "PAID" ? `<div class="muted" style="margin-top:4px">${stillRefundable(b)
          ? t("freeCancelUntil", { when: dateTime(b.freeCancellationUntil) }) : t("noRefundNow", { hours: REGION.freeCancellationHours })}</div>` : ""}
        <div class="row between" style="margin-top:8px"><div class="price">${money(b.totalPrice)}</div>
          <div class="row" style="gap:6px">
            ${b.canReschedule ? `<button class="btn small ghost" data-resched="${b.id}">${t("changeTime")}</button>` : ""}
            ${active(b) ? `<button class="btn small ghost" data-cancel="${b.id}">${t("cancel")}</button>` : ""}
          </div>
        </div>
        ${active(b) ? `<div class="muted" style="margin:10px 0 8px">${t(b.status === "PENDING" ? "contactHint" : "contactConfirmed")}</div>
          <div class="row wrap" style="gap:8px" data-contact="${b.id}"></div>` : ""}
        ${b.canReschedule ? `<div class="resched" id="resched-${b.id}" hidden></div>` : ""}
        ${b.status === "COMPLETED" ? (b.reviewRating
          ? `<div class="muted" style="margin-top:8px">${t("yourRating")}: <span class="stars">${stars(b.reviewRating)}</span></div>`
          : reviewForm(b.id)) : ""}
      </div>`).join("") : `<div class="empty">${t("noAppointments")}<br><br><a class="btn" href="#/" style="text-decoration:none">${t("findBarber")}</a></div>`;

    document.querySelectorAll("[data-cancel]").forEach(btn => btn.onclick = async () => {
      const b = list.find(x => x.id === +btn.dataset.cancel);
      const amount = money(b.depositAmount);
      const msg = b.depositStatus !== "PAID" ? t("confirmCancel")
        : stillRefundable(b) ? t("confirmCancelRefund", { amount })
        : t("confirmCancelNoRefund", { amount, hours: REGION.freeCancellationHours });
      if (!confirm(msg)) return;
      try { await api(`/api/bookings/${b.id}/cancel`, { method: "POST" }); toast(t("cancelled")); viewBookings(); }
      catch (e) { toast(e.message, true); }
    });
    document.querySelectorAll("[data-contact]").forEach(el => loadContact(el, `/api/bookings/${el.dataset.contact}/contact`));
    bindReviewForms();
    bindReschedule(list);
    const focus = sessionStorage.getItem("focus-booking");
    if (focus) { sessionStorage.removeItem("focus-booking"); document.getElementById("booking-" + focus)?.scrollIntoView({ block: "center" }); }
  } catch (e) { document.getElementById("list").innerHTML = `<div class="empty">${esc(e.message)}</div>`; }
}

// "Change time": same services, duration and price; only free times of that shop on the chosen date.
function bindReschedule(list) {
  document.querySelectorAll("[data-resched]").forEach(btn => btn.onclick = () => {
    const b = list.find(x => x.id === +btn.dataset.resched);
    const box = document.getElementById("resched-" + b.id);
    if (!box.hidden) { box.hidden = true; return; }
    const day = b.startTime.slice(0, 10);
    box.hidden = false;
    box.innerHTML = `
      <div class="eyebrow" style="margin-top:12px">${t("pickNewTime")}</div>
      <input type="date" min="${today()}" value="${day < today() ? today() : day}">
      <div class="muted resched-info" style="margin:10px 0">${t("loadingTimes")}</div>
      <div class="slots"></div>
      <button class="btn small block" style="margin-top:10px" disabled>${t("confirmNewTime")}</button>`;
    const dateEl = box.querySelector("input"), info = box.querySelector(".resched-info"),
      slotsEl = box.querySelector(".slots"), ok = box.querySelector(".btn");
    let chosen = null;
    const load = async () => {
      chosen = null; ok.disabled = true; slotsEl.innerHTML = ""; info.textContent = t("loadingTimes");
      try {
        const r = await api(`/api/shops/${b.shopId}/slots?date=${dateEl.value}&serviceIds=${b.services.map(s => s.id).join(",")}&atHome=${b.atHome}`);
        const slots = r.slots.filter(s => s.start.slice(0, 16) !== b.startTime.slice(0, 16));
        info.textContent = slots.length ? t("freeTimes", { min: r.totalDurationMinutes, n: slots.length }) : t("noTimes");
        slotsEl.innerHTML = slots.map(s => `<button class="slot" data-start="${s.start}">${time(s.start)}</button>`).join("");
        slotsEl.querySelectorAll(".slot").forEach(x => x.onclick = () => {
          slotsEl.querySelectorAll(".slot").forEach(y => y.classList.toggle("on", y === x));
          chosen = x.dataset.start; ok.disabled = false;
        });
      } catch (e) { info.textContent = e.message; }
    };
    dateEl.onchange = load;
    ok.onclick = async () => {
      if (!chosen) return;
      ok.disabled = true;
      try {
        const moved = await api(`/api/bookings/${b.id}/reschedule`, { method: "POST", body: { startTime: chosen.slice(0, 16) } });
        toast(t("rescheduled", { when: dateTime(moved.startTime) })); viewBookings();
      } catch (e) { toast(e.message, true); load(); }
    };
    load();
  });
}

function reviewForm(bookingId) {
  return `
    <div class="review-form" data-review="${bookingId}">
      <div class="eyebrow" style="margin-top:12px">${t("rateVisit")}</div>
      <div class="star-pick" role="radiogroup">${[1, 2, 3, 4, 5].map(n => `<button type="button" data-star="${n}" aria-label="${n}">☆</button>`).join("")}</div>
      <textarea rows="2" placeholder="${t("commentPh")}" maxlength="2000"></textarea>
      <button class="btn small" style="margin-top:8px">${t("sendReview")}</button>
    </div>`;
}

function bindReviewForms() {
  document.querySelectorAll("[data-review]").forEach(form => {
    let rating = 0;
    const btns = form.querySelectorAll("[data-star]");
    btns.forEach(b => b.onclick = () => {
      rating = +b.dataset.star;
      btns.forEach(x => { const on = +x.dataset.star <= rating; x.textContent = on ? "★" : "☆"; x.classList.toggle("on", on); });
    });
    form.querySelector(".btn").onclick = async () => {
      if (!rating) return toast(t("pickStars"), true);
      try {
        await api(`/api/bookings/${form.dataset.review}/review`, { method: "POST", body: { rating, comment: form.querySelector("textarea").value || null } });
        toast(t("thanksReview")); viewBookings();
      } catch (e) { toast(e.message, true); }
    };
  });
}

// ---------- Notifications ----------
function notificationText(n) {
  const vars = { shop: esc(n.shopName || ""), when: dateTime(n.bookingStart), amount: money(n.amount) };
  vars.note = esc(n.note || "");
  const key = n.type === "BOOKING_CANCELLED_BY_SHOP" && n.amount ? "n_BOOKING_CANCELLED_BY_SHOP_refund" : "n_" + n.type;
  return t(key, vars);
}

/** The screen a notification opens, from the inbox or from a tapped phone push. */
function notificationTarget(type, bookingId) {
  return type === "VERIFICATION_SUBMITTED" ? "#/admin"
    : type === "BOOKING_RESCHEDULED" || type === "NEW_BOOKING" ? "#/owner"
    : type.startsWith("VERIFICATION_") ? "#/owner"
    : bookingId ? "#/bookings" : "#/notifications";
}

async function viewNotifications() {
  if (!state.token) { return needLogin(t("loginWhy")); }
  $view.innerHTML = `<div class="row between"><h2>${t("notifications")}</h2><button class="btn small ghost" id="read-all">${t("markAllRead")}</button></div>
    <div id="notes"><div class="empty">${t("loading")}</div></div>`;
  document.getElementById("read-all").onclick = async () => {
    await api("/api/notifications/read-all", { method: "POST" }); viewNotifications(); refreshBadge();
  };
  try {
    const list = await api("/api/notifications");
    document.getElementById("notes").innerHTML = list.length ? list.map(n => `
      <div class="card clickable note ${n.read ? "" : "unread"}" data-note="${n.id}" data-type="${n.type}" data-booking="${n.bookingId ?? ""}">
        <div>${notificationText(n)}</div>
        <div class="row between" style="margin-top:6px">
          <span class="muted">${new Date(n.createdAt).toLocaleString(locale(), { day: "numeric", month: "short", hour: "2-digit", minute: "2-digit" })}</span>
          ${n.type === "REVIEW_REQUEST" ? `<span class="tag">${t("rateVisit")}</span>` : ""}
        </div>
      </div>`).join("") : `<div class="empty">${t("noNotifications")}</div>`;
    document.querySelectorAll("[data-note]").forEach(el => el.onclick = async () => {
      try { await api(`/api/notifications/${el.dataset.note}/read`, { method: "POST" }); } catch { /* still navigate */ }
      if (el.dataset.booking) sessionStorage.setItem("focus-booking", el.dataset.booking);
      location.hash = notificationTarget(el.dataset.type, el.dataset.booking);
    });
  } catch (e) { document.getElementById("notes").innerHTML = `<div class="empty">${esc(e.message)}</div>`; }
  refreshBadge();
}

function needLogin(why) {
  $view.innerHTML = `<div class="empty"><h2>${t("loginTitle")}</h2><p>${esc(why)}</p><a class="btn" href="#/account" style="text-decoration:none">${t("loginOrRegister")}</a></div>`;
}

// ---------- Account ----------
function languagePicker() {
  return `<div class="tabs" id="langs">
    <button data-l="en" class="${state.lang === "en" ? "on" : ""}">English</button>
    <button data-l="ar" class="${state.lang === "ar" ? "on" : ""}">العربية</button></div>`;
}
function bindLanguagePicker() {
  document.querySelectorAll("#langs button").forEach(b => b.onclick = () => setLanguage(b.dataset.l));
}

function viewAccount() {
  if (state.user) {
    $view.innerHTML = `
      <div class="card" style="margin-top:18px">
        <div class="eyebrow">${t("signedIn")}</div>
        <h2 style="margin:.4rem 0 .2rem">${esc(state.user.fullName)}</h2>
        <div class="muted"><bdi>@${esc(state.user.username || "")}</bdi> · ${esc(state.user.email)}${state.user.phone ? ` · <bdi>${esc(state.user.phone)}</bdi>` : ""}</div>
        <div class="muted">${label("role", state.user.role)}</div>
        <button class="btn block ghost" id="logout">${t("logout")}</button>
      </div>
      <a class="card clickable row between favcard" href="#/favorites"><span>♥\uFE0E ${t("favTitle")}</span><span class="muted">›</span></a>
      <h2>${t("language")}</h2>
      ${languagePicker()}
      <h2>${t("changePassword")}</h2>
      <div class="card">
        <label>${t("currentPassword")}</label><input id="pw-old" type="password" dir="ltr" autocomplete="current-password">
        <label>${t("newPassword")}</label><input id="pw-new" type="password" dir="ltr" autocomplete="new-password" placeholder="${t("passwordPh")}">
        <button class="btn block" id="pw-save">${t("changePassword")}</button>
      </div>
      <h2>${t("policyTitle")}</h2>
      <div class="card sand"><p style="margin:0">${policyText()}</p></div>
      <h2>${t("legalTitle")}</h2>
      <div class="card">
        <a href="terms.html">${t("termsLink")}</a> · <a href="privacy.html">${t("privacyLink")}</a> · <a href="support.html">${t("supportLink")}</a>
      </div>
      <h2>${t("deleteTitle")}</h2>
      <div class="card">
        ${state.user.role === "ADMIN" ? `<p class="muted" style="margin:0">${t("deleteAdminNo")}</p>` : `
        <p class="muted" style="margin-top:0">${t("deleteInfo")}</p>
        ${state.user.role === "SHOP_OWNER" ? `<p class="muted" style="color:var(--burgundy)">${t("deleteOwnerInfo")}</p>` : ""}
        <label>${t("deletePasswordLabel")}</label><input id="del-pw" type="password" dir="ltr" autocomplete="current-password">
        <button class="btn block ghost" id="del-btn">${t("deleteBtn")}</button>`}
      </div>`;
    document.getElementById("logout").onclick = logout;
    document.getElementById("pw-save").onclick = async () => {
      try {
        const auth = await api("/api/auth/password", { method: "POST", body: { currentPassword: val("pw-old"), newPassword: val("pw-new") } });
        if (auth && auth.token) setSession(auth); // other devices are logged out; this one gets a new token
        toast(t("passwordChanged"));
        document.getElementById("pw-old").value = document.getElementById("pw-new").value = "";
      } catch (e) { toast(e.message, true); }
    };
    const delBtn = document.getElementById("del-btn");
    if (delBtn) delBtn.onclick = async () => {
      if (!val("del-pw")) { document.getElementById("del-pw").focus(); return; }
      if (!confirm(t("deleteConfirm"))) return;
      try {
        await api("/api/auth/delete-account", { method: "POST", body: { password: val("del-pw") } });
        store.del("deviceToken"); // the account is gone, so its "trusted device" token is useless
        logout();
        toast(t("deleteDone"));
      } catch (e) { toast(e.message, true); }
    };
    bindLanguagePicker();
    return;
  }
  let mode = "login";
  let draft = null; // sign-up fields kept in memory while the email-code screen is open, so "back" doesn't wipe them
  const draw = () => {
    $view.innerHTML = `
      <div class="tabs"><button data-m="login" class="${mode === "login" ? "on" : ""}">${t("login")}</button><button data-m="register" class="${mode === "register" ? "on" : ""}">${t("register")}</button></div>
      <div class="card" style="margin-top:14px">
        ${mode === "register" ? `
          <label>${t("iAm")}</label>
          <div class="chips" id="roles">
            <button class="chip on" data-r="CUSTOMER">${t("customer")}</button>
            <button class="chip" data-r="SHOP_OWNER">${t("owner")}</button>
          </div>
          <label>${t("fullName")}</label><input id="a-name" autocomplete="name">
          <label>${t("phone")}</label><input id="a-phone" type="tel" dir="ltr" autocomplete="tel" placeholder="01x xxxx xxxx">
          <label>${t("username")}</label><input id="a-user" dir="ltr" autocomplete="username" autocapitalize="none" placeholder="${t("usernamePh")}">
          <label>${t("email")}</label><input id="a-email" type="email" dir="ltr" autocomplete="email">`
        : `<label>${t("loginId")}</label><input id="a-id" dir="ltr" autocomplete="username" autocapitalize="none">`}
        <label>${t("password")}</label><input id="a-pass" type="password" dir="ltr" autocomplete="${mode === "login" ? "current-password" : "new-password"}" placeholder="${mode === "register" ? t("passwordPh") : ""}">
        ${mode === "register" ? `          <div id="owner-fields" hidden>
            <div class="muted" style="margin-top:12px">${t("ownerSignupIntro")}</div>
            <h3 style="margin-top:14px">${t("ownerSignupLocation")}</h3>
            <label>${t("locCity")}</label><input id="a-city" autocomplete="address-level1" placeholder="${t("locCityPh")}">
            <label>${t("locArea")}</label><input id="a-area" autocomplete="address-level2" placeholder="${t("locAreaPh")}">
            <label>${t("locAddress")}</label><input id="a-address" autocomplete="street-address" placeholder="${t("locAddressPh")}">
            <button class="btn small ghost" id="a-locate" type="button" style="margin-top:8px">${t("locUseMine")}</button>
            <div class="muted" id="a-loc-note" style="margin-top:6px"></div>
            <div class="muted" style="margin-top:10px">${t("mapHint")}</div>
            <div id="a-map" class="pick-map" role="application" aria-label="${t("mapHint")}"></div>
            <h3 style="margin-top:14px">${t("ownerSignupId")}</h3>
            <label>${t("idNumber")}</label><input id="a-idnum" dir="ltr" inputmode="numeric" autocomplete="off">
            <label>${t("idFront")}</label><input id="a-front" type="file" accept="image/jpeg,image/png,image/webp,application/pdf">
            <label>${t("idBack")}</label><input id="a-back" type="file" accept="image/jpeg,image/png,image/webp,application/pdf">
            <div class="muted" style="margin-top:6px;color:var(--burgundy)">${t("idPrivacy")}</div>
          </div>` : ""}
        <button class="btn block" id="a-go">${mode === "login" ? t("login") : t("createAccount")}</button>
        ${mode === "register" ? `<p class="muted" style="font-size:.85rem;margin:8px 0 0">${t("agreeTerms", { terms: `<a href="terms.html">${t("termsLink")}</a>`, privacy: `<a href="privacy.html">${t("privacyLink")}</a>` })}</p>` : ""}
        ${mode === "login" ? `<p style="text-align:center;margin-top:14px"><a href="#" id="a-forgot">${esc(t("forgotPassword"))}</a></p>` : ""}
      </div>
      ${REGION.showDemoAccounts ? `<div class="card sand">
        <div class="eyebrow">${t("demoAccounts")}</div>
        <div class="muted" style="margin-top:6px" dir="ltr">${t("demoHint")}</div>
      </div>` : ""}
      ${languagePicker()}
      <p class="muted" style="text-align:center;margin-top:16px"><a href="terms.html">${t("termsLink")}</a> · <a href="privacy.html">${t("privacyLink")}</a> · <a href="support.html">${t("supportLink")}</a></p>`;
    document.querySelectorAll(".tabs:not(#langs) button").forEach(b => b.onclick = () => { mode = b.dataset.m; draw(); });
    bindLanguagePicker();
    let role = "CUSTOMER";
    let pin = null; // the shop's spot: from "use my current location" or the map (barbers only)
    let picker = null, pickerStarting = false;
    const startMap = () => {
      const el = document.getElementById("a-map");
      if (!el || picker || pickerStarting) { if (picker) picker.refresh(); return; }
      pickerStarting = true;
      pickerMap(el, pin, (lat, lng) => setPin(lat, lng, false))
        .then(m => { picker = m; })
        .catch(() => { el.hidden = true; }) // map couldn't load: the address boxes still work
        .finally(() => { pickerStarting = false; });
    };
    const setPin = (lat, lng, moveMap) => {
      pin = { lat, lng };
      const n = document.getElementById("a-loc-note");
      if (n) n.textContent = t("locSaved");
      if (moveMap && picker) picker.moveTo(lat, lng);
      fillAddressFromPin(pin, n);
    };
    const showRole = () => {
      document.querySelectorAll("#roles .chip").forEach(x => x.classList.toggle("on", x.dataset.r === role));
      const owner = document.getElementById("owner-fields");
      if (owner) owner.hidden = role !== "SHOP_OWNER";
      if (owner && !owner.hidden) startMap();
      const go = document.getElementById("a-go");
      if (go && mode === "register") go.textContent = role === "SHOP_OWNER" ? t("ownerContinue") : t("createAccount");
    };
    document.querySelectorAll("#roles .chip").forEach(b => b.onclick = () => { role = b.dataset.r; showRole(); });
    if (mode === "register" && draft) {
      const set = (id, v) => { const el = document.getElementById(id); if (el) el.value = v || ""; };
      set("a-name", draft.name); set("a-phone", draft.phone); set("a-user", draft.user); set("a-email", draft.email); set("a-pass", draft.pass);
      set("a-city", draft.city); set("a-area", draft.area); set("a-address", draft.address); set("a-idnum", draft.idNumber);
      role = draft.role;
      pin = draft.pin || null;
      // Files can't be put back into a file input; keep the chosen ones unless the user picks new ones.
      const keepFile = (id, file) => {
        const el = document.getElementById(id);
        if (!el || !file) return;
        try { const dt = new DataTransfer(); dt.items.add(file); el.files = dt.files; } catch { /* older browsers */ }
      };
      keepFile("a-front", draft.front); keepFile("a-back", draft.back);
    }
    // Once the barber types in an address box, a new pin no longer changes it.
    ["a-city", "a-area", "a-address"].forEach(id => {
      const el = document.getElementById(id);
      if (el) el.addEventListener("input", () => { delete el.dataset.auto; });
    });
    showRole();
    const note = document.getElementById("a-loc-note");
    if (note && pin) note.textContent = t("locSaved");
    const locate = document.getElementById("a-locate");
    if (locate) locate.onclick = () => {
      if (!navigator.geolocation || window.isSecureContext === false) { note.textContent = t("locFailed"); return; }
      locate.disabled = true;
      note.textContent = t("locFinding");
      const done = msg => { note.textContent = msg; locate.disabled = false; };
      const ok = p => { done(t("locSaved")); setPin(p.coords.latitude, p.coords.longitude, true); };
      // Say why it failed, so the barber knows what to fix (blocked permission vs. location switched off).
      const why = e => done(e && e.code === 1 ? t("locDenied") : e && e.code === 2 ? t("locOff") : t("locFailed"));
      // First a quick Wi-Fi/network fix; if that fails or is too slow (common on phones indoors and in the app),
      // try once more with GPS and more time before giving up.
      navigator.geolocation.getCurrentPosition(ok,
        e => e && e.code === 1 ? why(e)
          : navigator.geolocation.getCurrentPosition(ok, why, { enableHighAccuracy: true, timeout: 25000, maximumAge: 0 }),
        { enableHighAccuracy: false, timeout: 8000, maximumAge: 300000 });
    };
    const forgot = document.getElementById("a-forgot");
    if (forgot) forgot.onclick = ev => {
      ev.preventDefault();
      const typed = val("a-id").trim();
      drawForgot(typed.includes("@") ? typed : "");
    };
    const goBtn = document.getElementById("a-go");
    let goBusy = false;
    goBtn.onclick = async () => {
      if (goBusy) return; // a double tap must not send the request twice (it would issue two codes)
      goBusy = true; goBtn.disabled = true;
      try {
        const owner = mode === "register" && role === "SHOP_OWNER";
        const front = owner ? document.getElementById("a-front").files[0] : null;
        const back = owner ? document.getElementById("a-back").files[0] : null;
        if (owner) {
          // Checked here too so the barber doesn't wait for the server to hear about a missing field.
          if (!val("a-city").trim() || !val("a-address").trim()) { toast(t("locMissing"), true); return; }
          if (!front) { toast(t("idFrontMissing"), true); return; }
          if ([front, back].some(f => f && f.size > 5 * 1024 * 1024)) { toast(t("idTooBig"), true); return; }
        }
        let auth;
        if (mode === "login") {
          auth = await api("/api/auth/login", { method: "POST", body: { identifier: val("a-id").trim(), password: val("a-pass"), deviceToken: store.get("deviceToken") || null } });
        } else if (owner) {
          // Barber: account, location and ID go together; the account is only made after the email code.
          const form = new FormData();
          const fields = { email: val("a-email"), password: val("a-pass"), fullName: val("a-name"), phone: val("a-phone"),
            username: val("a-user").trim(), city: val("a-city").trim(), area: val("a-area").trim(), address: val("a-address").trim(),
            idNumber: val("a-idnum") };
          if (pin) { fields.latitude = pin.lat; fields.longitude = pin.lng; }
          Object.entries(fields).forEach(([k, v]) => { if (v !== "" && v != null) form.append(k, v); });
          form.append("front", front);
          if (back) form.append("back", back);
          auth = await api("/api/auth/register/owner", { method: "POST", body: form });
        } else {
          auth = await api("/api/auth/register", { method: "POST", body: { email: val("a-email"), password: val("a-pass"), fullName: val("a-name"),
            phone: val("a-phone") || null, username: val("a-user").trim() || null, role } });
        }
        if (auth.twoFactorRequired) {
          // Sign-up: the server emailed a code to confirm the address. Keep what was typed in case the user goes back.
          if (mode === "register") draft = { role, name: val("a-name"), phone: val("a-phone"), user: val("a-user"), email: val("a-email"), pass: val("a-pass"),
            city: owner ? val("a-city") : "", area: owner ? val("a-area") : "", address: owner ? val("a-address") : "",
            idNumber: owner ? val("a-idnum") : "", front, back, pin };
          drawCode(auth, mode === "register" ? "register" : "login");
          return;
        }
        finishLogin(auth);
      } catch (e) { toast(e.message, true); }
      finally { goBusy = false; goBtn.disabled = false; }
    };
  };

  const finishLogin = auth => {
    draft = null;
    setSession(auth);
    toast(t("welcome", { name: auth.user.fullName }));
    const back = sessionStorage.getItem("after-login");
    sessionStorage.removeItem("after-login");
    location.hash = back || (auth.user.role === "CUSTOMER" ? "#/" : auth.user.role === "MODERATOR" ? "#/admin" : "#/owner");
  };

  // Step 2 of login: the 6-digit code that was emailed after the password was accepted.
  // kind "register": same screen, but confirming the email address at sign-up (/api/auth/register/verify|resend).
  const drawCode = (pending, kind = "login") => {
    const base = kind === "register" ? "/api/auth/register" : "/api/auth/login";
    let timer = null;
    $view.innerHTML = `
      <div class="card" style="margin-top:14px">
        <h2 style="margin-top:0">${t("codeTitle")}</h2>
        <p class="muted" dir="auto">${t(kind === "register" ? "codeSentSignup" : "codeSent", { email: `<bdi dir="ltr">${esc(pending.emailHint || "")}</bdi>` })}</p>
        <label>${t("codeLabel")}</label>
        <input id="a-code" dir="ltr" inputmode="numeric" pattern="[0-9]*" maxlength="6" autocomplete="one-time-code" placeholder="123456" style="letter-spacing:.4em;text-align:center;font-size:1.3rem">
        <label class="toggle"><input type="checkbox" id="a-trust"> ${t("trustDevice")}</label>
        <button class="btn block" id="a-verify">${t("verifyCode")}</button>
        <button class="btn block ghost" id="a-resend" disabled></button>
        <p style="text-align:center;margin-top:14px"><a href="#" id="a-back">${t(kind === "register" ? "backToSignup" : "backToLogin")}</a></p>
      </div>`;
    const resend = document.getElementById("a-resend");
    const startCountdown = () => {
      let left = 60;
      clearInterval(timer);
      const tick = () => {
        // the user may have left this screen
        if (!document.body.contains(resend)) { clearInterval(timer); return; }
        resend.disabled = left > 0;
        resend.textContent = left > 0 ? t("resendIn", { s: left }) : t("resendCode");
        left--;
      };
      tick();
      timer = setInterval(() => { tick(); if (left < -1) clearInterval(timer); }, 1000);
    };
    startCountdown();
    const code = document.getElementById("a-code");
    code.focus();
    // Arabic keyboards type ٠١٢٣٤٥٦٧٨٩ (U+0660-0669) or ۰۱۲۳۴۵۶۷۸۹ (U+06F0-06F9): turn them into 0-9 first.
    code.oninput = () => {
      code.value = code.value
        .replace(/[٠-٩]/g, d => String(d.charCodeAt(0) - 0x0660))
        .replace(/[۰-۹]/g, d => String(d.charCodeAt(0) - 0x06F0))
        .replace(/\D/g, "").slice(0, 6);
    };
    const backToPassword = () => { clearInterval(timer); draw(); };
    document.getElementById("a-back").onclick = ev => { ev.preventDefault(); backToPassword(); };
    // The code is no longer usable (expired, or too many wrong tries): start again from the password form.
    // Also covers the 429 "Too many ... Try again later" answer when the account is locked.
    // At sign-up, a 409 ("... already registered": the email was taken meanwhile) also sends the user back to the form.
    const mustRestart = e => /log in again|expired|too many|try again|locked/i.test(e.message || "")
      || (kind === "register" && /already/i.test(e.message || ""));
    let resendBusy = false;
    resend.onclick = async () => {
      if (resendBusy) return;
      resendBusy = true;
      resend.disabled = true;
      try {
        await api(base + "/resend", { method: "POST", body: { challengeId: pending.challengeId } });
        toast(t("codeResent"));
        startCountdown();
      } catch (e) {
        toast(e.message, true);
        if (mustRestart(e)) backToPassword(); else resend.disabled = false;
      } finally { resendBusy = false; }
    };
    const verifyBtn = document.getElementById("a-verify");
    let verifyBusy = false;
    const verify = async () => {
      if (verifyBusy) return; // Enter + click, or a double tap, must not send the code twice
      if (code.value.length !== 6) { code.focus(); return; }
      verifyBusy = true; verifyBtn.disabled = true;
      try {
        const auth = await api(base + "/verify", { method: "POST", body: {
          challengeId: pending.challengeId, code: code.value, trustDevice: document.getElementById("a-trust").checked } });
        clearInterval(timer);
        if (auth.deviceToken) store.set("deviceToken", auth.deviceToken);
        finishLogin(auth);
      } catch (e) {
        toast(e.message, true);
        if (mustRestart(e)) backToPassword(); else { code.value = ""; code.focus(); }
      } finally { verifyBusy = false; verifyBtn.disabled = false; }
    };
    verifyBtn.onclick = verify;
    code.onkeydown = ev => { if (ev.key === "Enter") verify(); };
  };

  // "Forgot password?", step 1: the email address. The server answers the same whether or not it has an account.
  const drawForgot = (prefill = "") => {
    $view.innerHTML = `
      <div class="card" style="margin-top:14px">
        <h2 style="margin-top:0">${esc(t("resetTitle"))}</h2>
        <p class="muted" dir="auto">${esc(t("resetIntro"))}</p>
        <label>${esc(t("email"))}</label><input id="f-email" type="email" dir="ltr" autocomplete="email" autocapitalize="none">
        <button class="btn block" id="f-send">${esc(t("sendCode"))}</button>
        <p style="text-align:center;margin-top:14px"><a href="#" id="f-back">${esc(t("backToLogin"))}</a></p>
      </div>`;
    const email = document.getElementById("f-email");
    email.value = prefill;
    email.focus();
    document.getElementById("f-back").onclick = ev => { ev.preventDefault(); mode = "login"; draw(); };
    const sendBtn = document.getElementById("f-send");
    let busy = false;
    const send = async () => {
      if (busy) return; // a double tap must not ask for two codes
      if (!email.value.trim()) { email.focus(); return; }
      busy = true; sendBtn.disabled = true;
      try {
        const pending = await api("/api/auth/password/forgot", { method: "POST", body: { email: email.value.trim() } });
        drawReset(pending, email.value.trim());
      } catch (e) { toast(e.message, true); }
      finally { busy = false; sendBtn.disabled = false; }
    };
    sendBtn.onclick = send;
    email.onkeydown = ev => { if (ev.key === "Enter") send(); };
  };

  // "Forgot password?", step 2: the emailed code and the new password. Success logs the user in.
  const drawReset = (pending, typedEmail) => {
    let timer = null;
    $view.innerHTML = `
      <div class="card" style="margin-top:14px">
        <h2 style="margin-top:0">${esc(t("resetTitle"))}</h2>
        <p class="muted" dir="auto">${t("resetCodeSent", { email: `<bdi dir="ltr">${esc(pending.emailHint || "")}</bdi>` })}</p>
        <label>${esc(t("codeLabel"))}</label>
        <input id="r-code" dir="ltr" inputmode="numeric" pattern="[0-9]*" maxlength="6" autocomplete="one-time-code" placeholder="123456" style="letter-spacing:.4em;text-align:center;font-size:1.3rem">
        <label>${esc(t("newPassword"))}</label>
        <input id="r-pass" type="password" dir="ltr" autocomplete="new-password" placeholder="${esc(t("passwordPh"))}">
        <label class="toggle"><input type="checkbox" id="r-trust"> ${esc(t("trustDevice"))}</label>
        <button class="btn block" id="r-go">${esc(t("resetBtn"))}</button>
        <button class="btn block ghost" id="r-resend" disabled></button>
        <p style="text-align:center;margin-top:14px"><a href="#" id="r-back">${esc(t("backToLogin"))}</a></p>
      </div>`;
    const resend = document.getElementById("r-resend");
    const startCountdown = () => {
      let left = 60;
      clearInterval(timer);
      const tick = () => {
        if (!document.body.contains(resend)) { clearInterval(timer); return; } // the user left this screen
        resend.disabled = left > 0;
        resend.textContent = left > 0 ? t("resendIn", { s: left }) : t("resendCode");
        left--;
      };
      tick();
      timer = setInterval(() => { tick(); if (left < -1) clearInterval(timer); }, 1000);
    };
    startCountdown();
    const code = document.getElementById("r-code");
    const pass = document.getElementById("r-pass");
    code.focus();
    // Arabic keyboards type ٠١٢٣٤٥٦٧٨٩ (U+0660-0669) or ۰۱۲۳۴۵۶۷۸۹ (U+06F0-06F9): turn them into 0-9 first.
    code.oninput = () => {
      code.value = code.value
        .replace(/[٠-٩]/g, d => String(d.charCodeAt(0) - 0x0660))
        .replace(/[۰-۹]/g, d => String(d.charCodeAt(0) - 0x06F0))
        .replace(/\D/g, "").slice(0, 6);
    };
    const back = () => { clearInterval(timer); drawForgot(typedEmail); };
    document.getElementById("r-back").onclick = ev => { ev.preventDefault(); back(); };
    // The code can't be used any more (expired, or too many wrong tries): ask for a new one.
    const mustRestart = e => /start again|expired|too many|try again|locked/i.test(e.message || "");
    let resendBusy = false;
    resend.onclick = async () => {
      if (resendBusy) return;
      resendBusy = true;
      resend.disabled = true;
      try {
        await api("/api/auth/password/forgot/resend", { method: "POST", body: { challengeId: pending.challengeId } });
        toast(t("codeResent"));
        startCountdown();
      } catch (e) {
        toast(e.message, true);
        if (mustRestart(e)) back(); else resend.disabled = false;
      } finally { resendBusy = false; }
    };
    const goBtn = document.getElementById("r-go");
    let busy = false;
    const submit = async () => {
      if (busy) return; // Enter + click, or a double tap, must not send the code twice
      if (code.value.length !== 6) { code.focus(); return; }
      if (pass.value.length < 8) { pass.focus(); return; }
      busy = true; goBtn.disabled = true;
      try {
        const auth = await api("/api/auth/password/reset", { method: "POST", body: {
          challengeId: pending.challengeId, code: code.value, newPassword: pass.value,
          trustDevice: document.getElementById("r-trust").checked } });
        clearInterval(timer);
        if (auth.deviceToken) store.set("deviceToken", auth.deviceToken);
        finishLogin(auth);
        toast(t("passwordResetDone"));
      } catch (e) {
        toast(e.message, true);
        if (mustRestart(e)) back(); else if (/code/i.test(e.message || "")) { code.value = ""; code.focus(); }
      } finally { busy = false; goBtn.disabled = false; }
    };
    goBtn.onclick = submit;
    code.onkeydown = ev => { if (ev.key === "Enter") pass.focus(); };
    pass.onkeydown = ev => { if (ev.key === "Enter") submit(); };
  };
  draw();
}

// ---------- Owner dashboard ----------
async function viewOwner() {
  if (!state.user || state.user.role === "CUSTOMER") return needLogin(t("ownerWhy"));
  $view.innerHTML = `<div class="empty">${t("loading")}</div>`;
  let shops, verification;
  try {
    verification = await api("/api/owner/verification");
    // Until a moderator or admin approves the ID, the account can only send its ID and wait.
    if (verification.status !== "APPROVED" && state.user.role === "SHOP_OWNER") {
      $view.innerHTML = `
        <div class="card burgundy" style="margin-top:16px">
          <h2 style="margin-top:0">${t("accountWaiting")}</h2>
          <div>${t(verification.status === "PENDING" ? "accountWaitingText" : "accountRejectedText")}</div>
        </div>
        ${verification.status === "PENDING" ? "" : verificationCard(verification)}`;
      bindVerificationForm();
      return;
    }
    shops = await api("/api/owner/shops");
  }
  catch (e) { $view.innerHTML = `<div class="empty">${esc(e.message)}</div>`; return; }
  if (!shops.length) return shopForm(null);
  const verified = verification.status === "APPROVED";

  const shopId = +(sessionStorage.getItem("owner-shop") || shops[0].id);
  const shop = shops.find(s => s.id === shopId) || shops[0];
  // Appointment filters, kept for the tab: when = upcoming | past | all | day; status = "" (any) or a status.
  let filter = { when: "upcoming", day: "", status: "" };
  try { filter = { ...filter, ...JSON.parse(sessionStorage.getItem("owner-filter") || "{}") }; } catch { /* ignore */ }
  // Only categories this shop may sell: a men's shop can't add women's packages and vice versa.
  const allowed = state.categories.filter(c => c.audience === "UNISEX" || shop.shopType === "UNISEX" || c.audience === shop.shopType);
  const services = shop.services.filter(s => s.active)
    .sort((a, b) => PACKAGES.includes(b.category) - PACKAGES.includes(a.category));

  $view.innerHTML = `
    ${verified ? "" : verificationCard(verification)}
    ${shops.length > 1 ? `<div class="chips" style="margin-top:16px">${shops.map(s => `<button class="chip ${s.id === shop.id ? "on" : ""}" data-sid="${s.id}">${esc(s.name)}</button>`).join("")}</div>` : ""}
    <div class="card burgundy" style="margin-top:16px">
      <div class="row between"><span class="tag sponsored">${!verified ? t("waitingId") : shop.active ? t("live") : t("hidden")}</span>
        <span class="row" style="gap:8px">${ratingBadge(shop.averageRating, shop.reviewCount)}${shop.featured ? `<span class="tag">${t("sponsored")}</span>` : ""}</span></div>
      <h1 style="margin-top:10px">${esc(shop.name)}</h1>
      <div class="muted">${label("shopType", shop.shopType)} · ${esc(shop.city || "")} · ${t("chairs", { n: shop.chairs })} · ${t("servicesCount", { n: services.length })}</div>
      <div class="row wrap" style="margin-top:12px;gap:8px">
        <button class="btn small pinkbtn" id="edit">${t("editShop")}</button>
        <button class="btn small pinkbtn" id="toggle">${shop.active ? t("hideShop") : t("goLive")}</button>
        <button class="btn small pinkbtn" id="newshop">${t("addShop")}</button>
      </div>
    </div>

    ${validMobile(shop.phone) ? "" : `<div class="card sand"><b>${t("phoneInvalid")}</b></div>`}
    <h2>${t("appointments")}</h2>
    <div class="chips" id="o-when">${["upcoming", "past", "all"].map(w =>
      `<button class="chip ${filter.when === w ? "on" : ""}" data-w="${w}">${t("when_" + w)}</button>`).join("")}</div>
    <div class="grid2" style="margin-top:8px">
      <div><label>${t("filterDay")}</label><input type="date" id="o-day" value="${filter.when === "day" ? filter.day : ""}"></div>
      <div><label>${t("filterStatus")}</label><select id="o-status"><option value="">${t("anyStatus")}</option>${
        ["PENDING", "CONFIRMED", "COMPLETED", "CANCELLED", "NO_SHOW"].map(st =>
          `<option value="${st}" ${filter.status === st ? "selected" : ""}>${label("status", st)}</option>`).join("")}</select></div>
    </div>
    <div class="muted" id="o-count" style="margin-top:8px"></div>
    <div id="o-bookings" style="margin-top:10px"><div class="empty">${t("loading")}</div></div>

    <h2>${t("services")}</h2>
    <div class="card">${services.map(s => `
      <div class="service" style="cursor:default">
        <div class="grow"><div>${esc(s.name)}</div><div class="muted">${esc(catName(s.category, s.categoryName))} · ${t("min", { n: s.durationMinutes })}${s.availableAtHome ? " · " + t("homeService") : ""}</div></div>
        <div class="price">${money(s.price)}</div>
        <button class="btn small ghost" data-del="${s.id}">✕</button>
      </div>`).join("") || `<div class="muted">${t("noServicesOwner")}</div>`}
    </div>
    <div class="card sand">
      <div class="eyebrow">${t("addService")}</div>
      <label>${t("category")}</label>
      <select id="s-cat">${allowed.map(c => `<option value="${c.code}">${esc(catName(c.code, c.name))}</option>`).join("")}</select>
      <div class="muted" id="s-pkg-hint" style="margin-top:6px" hidden>${t("packageHint")}</div>
      <label>${t("name")}</label><input id="s-name" placeholder="${t("namePh")}">
      <div class="grid2">
        <div><label>${t("price")}</label><input id="s-price" type="number" min="0" inputmode="decimal"></div>
        <div><label>${t("duration")}</label><input id="s-dur" type="number" min="5" max="600" step="5" value="30"></div>
      </div>
      <label class="toggle"><input type="checkbox" id="s-home"> ${t("availableHome")}</label>
      <button class="btn block" id="s-add">${t("addService")}</button>
    </div>

    <h2>${t("openingHours")}</h2>
    <div class="card" id="hours">
      ${DAYS.map(d => { const w = shop.workingHours.find(x => x.dayOfWeek === d) || { closed: true }; return `
        <div class="row" style="margin-bottom:8px" data-day="${d}">
          <div style="width:64px" class="muted">${label("day", d)}</div>
          <input type="time" class="h-open" value="${(w.openTime || "10:00").slice(0, 5)}" style="padding:8px 10px">
          <input type="time" class="h-close" value="${(w.closeTime || "22:00").slice(0, 5)}" style="padding:8px 10px">
          <label class="toggle" style="margin:0;white-space:nowrap"><input type="checkbox" class="h-closed" ${w.closed ? "checked" : ""}>${t("off")}</label>
        </div>`; }).join("")}
      <button class="btn block" id="h-save">${t("saveHours")}</button>
    </div>`;

  document.querySelectorAll("[data-sid]").forEach(b => b.onclick = () => { sessionStorage.setItem("owner-shop", b.dataset.sid); viewOwner(); });
  document.getElementById("edit").onclick = () => shopForm(shop);
  document.getElementById("newshop").onclick = () => shopForm(null);
  document.getElementById("toggle").onclick = async () => {
    await api(`/api/owner/shops/${shop.id}/active?value=${!shop.active}`, { method: "PATCH" }); viewOwner();
  };
  const dayEl = document.getElementById("o-day");
  const applyFilter = change => {
    filter = { ...filter, ...change };
    try { sessionStorage.setItem("owner-filter", JSON.stringify(filter)); } catch { /* ignore */ }
    document.querySelectorAll("#o-when .chip").forEach(c => c.classList.toggle("on", c.dataset.w === filter.when));
    if (filter.when !== "day") dayEl.value = "";
    loadOwnerBookings(shop.id, filter);
  };
  document.querySelectorAll("#o-when .chip").forEach(c => c.onclick = () => applyFilter({ when: c.dataset.w, day: "" }));
  dayEl.onchange = e => applyFilter(e.target.value ? { when: "day", day: e.target.value } : { when: "upcoming", day: "" });
  document.getElementById("o-status").onchange = e => applyFilter({ status: e.target.value });
  document.querySelectorAll("[data-del]").forEach(b => b.onclick = async () => {
    if (!confirm(t("removeService"))) return;
    await api(`/api/owner/shops/${shop.id}/services/${b.dataset.del}`, { method: "DELETE" }); viewOwner();
  });
  const cat = document.getElementById("s-cat");
  cat.onchange = () => document.getElementById("s-pkg-hint").hidden = !PACKAGES.includes(cat.value);
  cat.onchange();
  document.getElementById("s-add").onclick = async () => {
    try {
      await api(`/api/owner/shops/${shop.id}/services`, { method: "POST", body: {
        category: val("s-cat"), name: val("s-name"), price: +val("s-price"), durationMinutes: +val("s-dur"),
        availableAtHome: document.getElementById("s-home").checked } });
      toast(t("serviceAdded")); viewOwner();
    } catch (e) { toast(e.message, true); }
  };
  document.getElementById("h-save").onclick = async () => {
    const days = [...document.querySelectorAll("#hours [data-day]")].map(r => ({
      dayOfWeek: r.dataset.day, openTime: r.querySelector(".h-open").value, closeTime: r.querySelector(".h-close").value,
      closed: r.querySelector(".h-closed").checked }));
    try { await api(`/api/owner/shops/${shop.id}/working-hours`, { method: "PUT", body: { days } }); toast(t("hoursSaved")); }
    catch (e) { toast(e.message, true); }
  };
  bindVerificationForm();
  loadOwnerBookings(shop.id, filter);
}

// ---------- ID verification (owner side) ----------
function verificationCard(v) {
  if (v.status === "PENDING") {
    return `<div class="card pink" style="margin-top:16px"><div class="eyebrow" style="color:var(--burgundy)">${t("idTitle")}</div>
      <h3 style="margin-top:6px">${t("idPending")}</h3><div>${t("idPendingText")}</div></div>`;
  }
  return `
    <div class="card pink" style="margin-top:16px" id="verify">
      <div class="eyebrow" style="color:var(--burgundy)">${t("idTitle")}</div>
      ${v.status === "REJECTED" ? `<h3 style="margin-top:6px">${t("idRejected")}</h3><div><b>${t("reason")}:</b> ${esc(v.rejectionReason)}</div>`
        : `<h3 style="margin-top:6px">${t("idNeeded")}</h3>`}
      <div style="margin-top:4px">${t("idWhy")}</div>
      <label>${t("idNumber")}</label><input id="v-number" dir="ltr" inputmode="numeric" autocomplete="off">
      <label>${t("idFront")}</label><input id="v-front" type="file" accept="image/jpeg,image/png,image/webp,application/pdf">
      <label>${t("idBack")}</label><input id="v-back" type="file" accept="image/jpeg,image/png,image/webp,application/pdf">
      <div class="muted" style="margin-top:6px;color:var(--burgundy)">${t("idPrivacy")}</div>
      <button class="btn block" id="v-send">${t("idSend")}</button>
    </div>`;
}

function bindVerificationForm() {
  const send = document.getElementById("v-send");
  if (!send) return;
  send.onclick = async () => {
    const front = document.getElementById("v-front").files[0], back = document.getElementById("v-back").files[0];
    if (!front) return toast(t("idFrontMissing"), true);
    if ([front, back].some(f => f && f.size > 5 * 1024 * 1024)) return toast(t("idTooBig"), true);
    const form = new FormData();
    form.append("idNumber", val("v-number"));
    form.append("front", front);
    if (back) form.append("back", back);
    send.disabled = true;
    try { await api("/api/owner/verification", { method: "POST", body: form }); toast(t("idSent")); viewOwner(); }
    catch (e) { toast(e.message, true); send.disabled = false; }
  };
}

// ---------- Admin: review shop owners' IDs ----------
async function viewAdmin() {
  if (!state.user || (state.user.role !== "ADMIN" && state.user.role !== "MODERATOR")) return needLogin(t("moderatorWhy"));
  // Reports are admin only, never shown to moderators (the server refuses them too).
  const tabs = ["PENDING", "APPROVED", "REJECTED", "REPORTED", "ACCOUNTS", "SHOPS"]
    .concat(state.user.role === "ADMIN" ? ["REPORTS"] : []);
  let status = sessionStorage.getItem("admin-tab") || "PENDING";
  if (!tabs.includes(status)) status = "PENDING";
  $view.innerHTML = `
    <h2>${state.user.role === "MODERATOR" ? t("moderationTitle") : t("idReviews")}</h2>
    <div class="tabs" id="vtabs">${tabs.map(s =>
      `<button data-s="${s}" class="${s === status ? "on" : ""}">${t("vs_" + s)}</button>`).join("")}</div>
    <div id="vlist" style="margin-top:14px"><div class="empty">${t("loading")}</div></div>`;
  document.querySelectorAll("#vtabs button").forEach(b => b.onclick = () => { sessionStorage.setItem("admin-tab", b.dataset.s); viewAdmin(); });
  const el = document.getElementById("vlist");
  if (status === "REPORTED") return loadReportedReviews(el);
  if (status === "ACCOUNTS") return loadAccounts(el);
  if (status === "SHOPS") return loadAdminShops(el);
  if (status === "REPORTS") return loadReports(el);
  if (status === "CONTRACTS") return loadContracts(el);
  try {
    const list = await api("/api/admin/verifications?status=" + status);
    el.innerHTML = list.length ? list.map(v => `
      <div class="card" data-v="${v.id}">
        <div class="row between"><h3>${esc(v.fullName)}</h3><span class="status">${t("vs_" + v.status)}</span></div>
        <div class="muted" dir="ltr" style="text-align:start">${esc(v.email)}${v.phone ? " · " + esc(v.phone) : ""}</div>
        <div style="margin-top:6px">${t("idNumber")}: <b dir="ltr">${esc(v.idNumber)}</b></div>
        ${v.location ? `<div class="muted">${t("locationLabel")}: ${esc([v.location.address, v.location.area, v.location.city].filter(Boolean).join(", "))}${
          v.location.latitude != null ? ` · <a href="https://www.google.com/maps?q=${+v.location.latitude},${+v.location.longitude}" target="_blank" rel="noopener">${t("openMap")}</a>` : ""}</div>` : ""}
        <div class="muted">${t("shopsLabel")}: ${v.shopNames.map(esc).join(", ") || "—"}</div>
        <div class="muted">${t("submitted")}: ${new Date(v.submittedAt).toLocaleString(locale(), { day: "numeric", month: "short", hour: "2-digit", minute: "2-digit" })}</div>
        ${v.rejectionReason ? `<div class="muted">${t("reason")}: ${esc(v.rejectionReason)}</div>` : ""}
        <div class="id-docs" id="docs-${v.id}">${v.documents.map(side =>
          `<button class="btn small ghost" data-doc="${side}" data-vid="${v.id}">${t("side_" + side)}</button>`).join("")}</div>
        ${v.status === "PENDING" ? `<div class="row wrap" style="gap:6px;margin-top:10px">
          <button class="btn small" data-approve="${v.id}">${t("approve")}</button>
          <button class="btn small ghost" data-reject="${v.id}">${t("reject")}</button></div>` : ""}
      </div>`).join("") : `<div class="empty">${t("noVerifications")}</div>`;

    // ID images need the admin's token, so fetch them as blobs instead of plain <img src>.
    el.querySelectorAll("[data-doc]").forEach(btn => btn.onclick = async () => {
      try {
        const file = await api(`/api/admin/verifications/${btn.dataset.vid}/documents/${btn.dataset.doc}`, { blob: true });
        const url = URL.createObjectURL(file);
        const holder = document.createElement("div");
        holder.className = "id-doc";
        holder.innerHTML = file.type === "application/pdf"
          ? `<a href="${url}" target="_blank" rel="noopener">${t("openPdf")}</a>`
          : `<img src="${url}" alt="${t("side_" + btn.dataset.doc)}">`;
        btn.replaceWith(holder);
      } catch (e) { toast(e.message, true); }
    });
    el.querySelectorAll("[data-approve]").forEach(b => b.onclick = async () => {
      if (!confirm(t("approveConfirm"))) return;
      try { await api(`/api/admin/verifications/${b.dataset.approve}/approve`, { method: "POST" }); toast(t("approved")); viewAdmin(); }
      catch (e) { toast(e.message, true); }
    });
    el.querySelectorAll("[data-reject]").forEach(b => b.onclick = async () => {
      const reason = prompt(t("rejectPrompt"));
      if (!reason || !reason.trim()) return;
      try { await api(`/api/admin/verifications/${b.dataset.reject}/reject`, { method: "POST", body: { reason } }); toast(t("rejected")); viewAdmin(); }
      catch (e) { toast(e.message, true); }
    });
  } catch (e) { el.innerHTML = `<div class="empty">${esc(e.message)}</div>`; }
}

// Reviews users reported: hide removes one from the shop, keep clears the report.
async function loadReportedReviews(el) {
  try {
    const list = await api("/api/admin/reviews/reported");
    el.innerHTML = list.length ? list.map(r => `
      <div class="card">
        <div class="row between"><h3>${esc(r.shopName)}</h3><span class="stars">${stars(r.rating)}</span></div>
        <div class="muted">${esc(r.customerName)}</div>
        ${r.comment ? `<p style="margin:6px 0 0">${esc(r.comment)}</p>` : ""}
        <div class="row wrap" style="gap:6px;margin-top:10px">
          <button class="btn small" data-hide="${r.id}">${t("hideReview")}</button>
          <button class="btn small ghost" data-keep="${r.id}">${t("keepReview")}</button></div>
      </div>`).join("") : `<div class="empty">${t("noReported")}</div>`;
    const moderate = (id, hide) => api(`/api/admin/reviews/${id}/moderate?hide=${hide}`, { method: "POST" })
      .then(() => viewAdmin()).catch(e => toast(e.message, true));
    el.querySelectorAll("[data-hide]").forEach(b => b.onclick = () => moderate(b.dataset.hide, true));
    el.querySelectorAll("[data-keep]").forEach(b => b.onclick = () => moderate(b.dataset.keep, false));
  } catch (e) { el.innerHTML = `<div class="empty">${esc(e.message)}</div>`; }
}

// Accounts: search users, ban/unban them; an admin can also turn a customer into a moderator and back.
function loadAccounts(el) {
  const q0 = sessionStorage.getItem("accounts-q") || "";
  const banned0 = sessionStorage.getItem("accounts-banned") === "true";
  el.innerHTML = `
    <div class="card">
      <input id="acc-q" type="search" placeholder="${esc(t("searchAccounts"))}" value="${esc(q0)}">
      <label class="toggle"><input type="checkbox" id="acc-banned" ${banned0 ? "checked" : ""}> ${t("bannedOnly")}</label>
    </div>
    <div id="acc-list"><div class="empty">${t("loading")}</div></div>`;
  const qInput = document.getElementById("acc-q");
  const bannedBox = document.getElementById("acc-banned");
  const listEl = document.getElementById("acc-list");
  const me = state.user;
  const isAdmin = me.role === "ADMIN";
  const fmtDate = iso => iso ? new Date(iso).toLocaleDateString(locale(), { day: "numeric", month: "short", year: "numeric" }) : "";
  let seq = 0;

  const card = u => {
    const isBanned = !!u.bannedAt;
    const canBan = u.id !== me.id && u.role !== "ADMIN" && (u.role !== "MODERATOR" || isAdmin);
    const contact = [u.email, u.username ? "@" + u.username : "", u.phone].filter(Boolean).map(esc).join(" · ");
    const buttons = [];
    if (canBan) buttons.push(isBanned
      ? `<button class="btn small ghost" data-unban="${esc(u.id)}">${t("unban")}</button>`
      : `<button class="btn small" data-ban="${esc(u.id)}">${t("ban")}</button>`);
    if (isAdmin && u.id !== me.id && u.role === "CUSTOMER" && !isBanned)
      buttons.push(`<button class="btn small ghost" data-role="MODERATOR" data-uid="${esc(u.id)}">${t("makeModerator")}</button>`);
    if (isAdmin && u.id !== me.id && u.role === "MODERATOR")
      buttons.push(`<button class="btn small ghost" data-role="CUSTOMER" data-uid="${esc(u.id)}">${t("removeModerator")}</button>`);
    return `
      <div class="card">
        <div class="row between"><h3>${esc(u.fullName)}</h3>
          ${isBanned ? `<span class="status CANCELLED">${t("bannedTag")}</span>` : `<span class="status">${esc(label("role", u.role))}</span>`}</div>
        <div class="muted" dir="ltr" style="text-align:start">${contact}</div>
        ${isBanned ? `<div class="muted">${esc(label("role", u.role))}</div>` : ""}
        <div class="muted">${t("joined")}: ${esc(fmtDate(u.createdAt))}</div>
        ${isBanned ? `<div class="muted">${t("banReasonLabel")}: ${esc(u.banReason || "—")} · ${esc(fmtDate(u.bannedAt))}</div>` : ""}
        ${buttons.length ? `<div class="row wrap" style="gap:6px;margin-top:10px">${buttons.join("")}</div>` : ""}
      </div>`;
  };

  const refresh = async () => {
    const mine = ++seq; // ignore answers to searches the user has already typed past
    const q = qInput.value.trim();
    const banned = bannedBox.checked;
    try { sessionStorage.setItem("accounts-q", q); sessionStorage.setItem("accounts-banned", String(banned)); } catch { /* storage off */ }
    try {
      const list = await api(`/api/admin/users?q=${encodeURIComponent(q)}&banned=${banned}`);
      if (mine !== seq || !document.body.contains(listEl)) return;
      listEl.innerHTML = list.length ? list.map(card).join("") : `<div class="empty">${t("noAccounts")}</div>`;
      bind();
    } catch (e) {
      if (mine === seq) listEl.innerHTML = `<div class="empty">${esc(e.message)}</div>`;
    }
  };

  const act = async (promise, msg) => {
    try { await promise; toast(msg); } catch (e) { toast(e.message, true); }
    refresh();
  };

  const bind = () => {
    listEl.querySelectorAll("[data-ban]").forEach(b => b.onclick = () => {
      const reason = prompt(t("banPrompt"));
      if (!reason || !reason.trim()) return;
      act(api(`/api/admin/users/${b.dataset.ban}/ban`, { method: "POST", body: { reason: reason.trim() } }), t("banned"));
    });
    listEl.querySelectorAll("[data-unban]").forEach(b => b.onclick = () => {
      if (!confirm(t("unbanConfirm"))) return;
      act(api(`/api/admin/users/${b.dataset.unban}/unban`, { method: "POST" }), t("unbanned"));
    });
    listEl.querySelectorAll("[data-role]").forEach(b => b.onclick = () => {
      if (b.dataset.role === "MODERATOR" && !confirm(t("makeModeratorConfirm"))) return;
      act(api(`/api/admin/users/${b.dataset.uid}/role?role=${b.dataset.role}`, { method: "PATCH" }), t("roleChanged"));
    });
  };

  let debounce = null;
  qInput.oninput = () => { clearTimeout(debounce); debounce = setTimeout(refresh, 300); };
  bannedBox.onchange = refresh;
  refresh();
}

// ---------- Shops tab: every shop with its owner; hide/unhide (admin + moderator), featured (admin only) ----------
function loadAdminShops(el) {
  const q0 = ssGet("shops-q") || "";
  const f0 = ssGet("shops-filter") || "ALL";
  const isAdmin = state.user.role === "ADMIN";
  el.innerHTML = `
    <div class="card">
      <input id="sh-q" type="search" placeholder="${esc(t("searchShops"))}" value="${esc(q0)}">
      <select id="sh-filter" style="margin-top:8px">${["ALL", "NOT_LISTED", "HIDDEN", "FEATURED"].map(v =>
        `<option value="${v}" ${v === f0 ? "selected" : ""}>${t("shf_" + v)}</option>`).join("")}</select>
    </div>
    <div id="sh-list"><div class="empty">${t("loading")}</div></div>`;
  const qInput = document.getElementById("sh-q"), filterEl = document.getElementById("sh-filter");
  const listEl = document.getElementById("sh-list");
  let seq = 0;

  // Why customers can't see a shop: the first reason that applies.
  const whyHidden = s => s.hiddenAt ? t("shopHiddenTag") : s.ownerBanned ? t("bannedTag")
    : s.ownerVerification !== "APPROVED" ? t("shopIdNotApproved") : !s.active ? t("shopOffByOwner") : "";

  const card = s => {
    const buttons = [];
    buttons.push(s.hiddenAt
      ? `<button class="btn small ghost" data-unhide="${esc(s.id)}">${t("unhideShop")}</button>`
      : `<button class="btn small" data-hide="${esc(s.id)}">${t("hideShop")}</button>`);
    if (isAdmin && !s.hiddenAt) buttons.push(`<button class="btn small ghost" data-feat="${esc(s.id)}" data-v="${!s.featured}">${
      s.featured ? t("unfeatureShop") : t("featureShop")}</button>`);
    buttons.push(`<a class="btn small ghost" href="#/shop/${esc(s.id)}" style="text-decoration:none">${t("openShop")}</a>`);
    return `
      <div class="card">
        <div class="row between"><h3>${esc(s.name)}</h3>
          <span class="row" style="gap:6px">${s.featured ? `<span class="tag">${t("sponsored")}</span>` : ""}
          ${s.listed ? `<span class="status CONFIRMED">${t("shopListed")}</span>` : `<span class="status CANCELLED">${esc(whyHidden(s))}</span>`}</span></div>
        <div class="muted">${esc([s.address, s.city].filter(Boolean).join(", "))}${s.phone ? ` · <span dir="ltr">${esc(s.phone)}</span>` : ""}</div>
        <div class="muted">${t("ownerLabel")}: ${esc(s.ownerName)} · <span dir="ltr">${esc(s.ownerEmail)}</span></div>
        <div class="muted">${ratingBadge(s.averageRating, s.reviewCount)} · ${t("shopBookings", { n: Number(s.bookings).toLocaleString(locale()) })}</div>
        ${s.hiddenAt ? `<div class="muted">${t("reason")}: ${esc(s.hiddenReason || "—")} · ${esc(fmtWhen(s.hiddenAt))}</div>` : ""}
        <div class="row wrap" style="gap:6px;margin-top:10px">${buttons.join("")}</div>
      </div>`;
  };

  const refresh = async () => {
    const mine = ++seq;
    const q = qInput.value.trim(), filter = filterEl.value;
    ssSet("shops-q", q); ssSet("shops-filter", filter);
    try {
      const list = await api(`/api/admin/shops?q=${encodeURIComponent(q)}&filter=${filter}`);
      if (mine !== seq || !document.body.contains(listEl)) return;
      listEl.innerHTML = list.length ? list.map(card).join("") : `<div class="empty">${t("noShopsFound")}</div>`;
      bind();
    } catch (e) {
      if (mine === seq) listEl.innerHTML = `<div class="empty">${esc(e.message)}</div>`;
    }
  };
  const act = async (promise, msg) => {
    try { await promise; toast(msg); } catch (e) { toast(e.message, true); }
    refresh();
  };
  const bind = () => {
    listEl.querySelectorAll("[data-hide]").forEach(b => b.onclick = () => {
      const reason = prompt(t("hideShopPrompt"));
      if (!reason || !reason.trim()) return;
      act(api(`/api/admin/shops/${b.dataset.hide}/hide`, { method: "POST", body: { reason: reason.trim() } }), t("shopHidden"));
    });
    listEl.querySelectorAll("[data-unhide]").forEach(b => b.onclick = () => {
      if (!confirm(t("unhideShopConfirm"))) return;
      act(api(`/api/admin/shops/${b.dataset.unhide}/unhide`, { method: "POST" }), t("shopUnhidden"));
    });
    listEl.querySelectorAll("[data-feat]").forEach(b => b.onclick = () =>
      act(api(`/api/admin/shops/${b.dataset.feat}/featured?value=${b.dataset.v}`, { method: "PATCH" }),
        b.dataset.v === "true" ? t("shopFeatured") : t("shopUnfeatured")));
  };

  let debounce = null;
  qInput.oninput = () => { clearTimeout(debounce); debounce = setTimeout(refresh, 300); };
  filterEl.onchange = refresh;
  refresh();
}

// ---------- Admin only: reports (numbers, all bookings, old booking fees) ----------
const ssGet = k => { try { return sessionStorage.getItem(k); } catch { return null; } };
const ssSet = (k, v) => { try { sessionStorage.setItem(k, v); } catch { /* storage off */ } };
const fmtDay = d => d ? new Date(d + "T12:00:00").toLocaleDateString(locale(), { day: "numeric", month: "short", year: "numeric" }) : "";
const fmtWhen = iso => iso ? new Date(iso).toLocaleString(locale(), { day: "numeric", month: "short", year: "numeric", hour: "2-digit", minute: "2-digit" }) : "";

function pager(p, attr) {
  if (!p || p.totalPages <= 1) return "";
  return `<div class="row between" style="margin-top:8px">
    <button class="btn small ghost" ${attr}="${p.page - 1}" ${p.page <= 0 ? "disabled" : ""}>${t("prevPage")}</button>
    <span class="muted">${t("pageOf", { page: p.page + 1, pages: p.totalPages, total: p.totalItems })}</span>
    <button class="btn small ghost" ${attr}="${p.page + 1}" ${p.page + 1 >= p.totalPages ? "disabled" : ""}>${t("nextPage")}</button></div>`;
}

function loadReports(el) {
  const from0 = ssGet("rep-from") || today(-29);
  const to0 = ssGet("rep-to") || today();
  el.innerHTML = `
    <div class="card">
      <div class="grid2">
        <div><label>${t("fromDate")}</label><input id="rep-from" type="date" value="${esc(from0)}"></div>
        <div><label>${t("toDate")}</label><input id="rep-to" type="date" value="${esc(to0)}"></div>
      </div>
      <button class="btn small" id="rep-go" style="margin-top:10px">${t("showReport")}</button>
    </div>
    <div id="rep-summary"><div class="empty">${t("loading")}</div></div>
    <h3 style="margin-top:20px">${t("allBookings")}</h3>
    <div class="card">
      <label>${t("repStatus")}</label>
      <select id="rep-status"><option value="">${t("all")}</option>${["PENDING", "CONFIRMED", "COMPLETED", "CANCELLED", "NO_SHOW"]
        .map(s => `<option value="${s}" ${ssGet("rep-status") === s ? "selected" : ""}>${esc(label("status", s))}</option>`).join("")}</select>
    </div>
    <div id="rep-bookings"></div>
    <div id="rep-past" hidden>
    <div class="row between wrap" style="margin-top:20px;gap:8px">
      <h3 style="margin:0">${t("paymentsTitle")}</h3>
      <button class="btn small" id="rep-csv">${t("downloadCsv")}</button>
    </div>
    <p class="muted" style="margin:4px 0 8px">${t("paymentsHint")}</p>
    <div id="rep-payments"></div></div>`;
  const fromEl = document.getElementById("rep-from"), toEl = document.getElementById("rep-to");
  const statusEl = document.getElementById("rep-status");
  const q = () => `from=${encodeURIComponent(fromEl.value)}&to=${encodeURIComponent(toEl.value)}`;
  const n = v => Number(v || 0).toLocaleString(locale());

  const stat = (value, name) => `<div class="stat"><b>${value}</b><span>${esc(name)}</span></div>`;
  const summary = async () => {
    const box = document.getElementById("rep-summary");
    try {
      const s = await api(`/api/admin/reports/summary?${q()}`);
      const d = s.deposits;
      box.innerHTML = `
        <div class="card"><h3>${t("repPlatform")}</h3><div class="stats">
          ${stat(n(s.totalUsers), t("repUsers"))}
          ${stat(n(s.usersByRole.CUSTOMER), label("role", "CUSTOMER"))}
          ${stat(n(s.usersByRole.SHOP_OWNER), label("role", "SHOP_OWNER"))}
          ${stat(n(s.usersByRole.MODERATOR), label("role", "MODERATOR"))}
          ${stat(n(s.listedShops), t("repListedShops"))}
          ${stat(n(s.totalShops), t("repAllShops"))}
        </div></div>
        <div class="card"><h3>${t("repBookings")}</h3><p class="muted" style="margin:0 0 8px">${esc(fmtDay(s.from))} – ${esc(fmtDay(s.to))}</p><div class="stats">
          ${stat(n(s.totalBookings), t("all"))}
          ${["PENDING", "CONFIRMED", "COMPLETED", "CANCELLED", "NO_SHOW"].map(k => stat(n(s.bookingsByStatus[k]), label("status", k))).join("")}
        </div></div>
        ${d.collected.count ? `<div class="card"><h3>${t("repDeposits")}</h3><div class="stats">
          ${stat(money(d.collected.amount), t("repCollected", { n: n(d.collected.count) }))}
          ${stat(money(d.paid.amount), t("repHeld", { n: n(d.paid.count) }))}
          ${stat(money(d.refunded.amount), t("repRefunded", { n: n(d.refunded.count) }))}
          ${stat(money(d.forfeited.amount), t("repForfeited", { n: n(d.forfeited.count) }))}
        </div></div>` : ""}`;
    } catch (e) { box.innerHTML = `<div class="empty">${esc(e.message)}</div>`; }
  };

  const bookingsTable = async (page = 0) => {
    const box = document.getElementById("rep-bookings");
    try {
      const st = statusEl.value;
      const p = await api(`/api/admin/bookings?${q()}&page=${page}${st ? "&status=" + st : ""}`);
      box.innerHTML = p.items.length ? `<div class="table-wrap"><table class="data">
        <thead><tr><th>${t("colWhen")}</th><th>${t("colShop")}</th><th>${t("colCustomer")}</th><th>${t("colTotal")}</th><th>${t("repStatus")}</th></tr></thead>
        <tbody>${p.items.map(b => `<tr>
          <td>${esc(dateTime(b.startTime))}</td>
          <td>${esc(b.shopName)}</td>
          <td>${esc(b.customerName)}<div class="muted" dir="ltr">${esc(b.customerEmail)}</div></td>
          <td>${esc(money(b.totalPrice))}</td>
          <td><span class="status ${esc(b.status)}">${esc(label("status", b.status))}</span></td>
        </tr>`).join("")}</tbody></table></div>${pager(p, "data-bpage")}` : `<div class="empty">${t("noBookingsRange")}</div>`;
      box.querySelectorAll("[data-bpage]").forEach(b => b.onclick = () => bookingsTable(+b.dataset.bpage));
    } catch (e) { box.innerHTML = `<div class="empty">${esc(e.message)}</div>`; }
  };

  const paymentsTable = async (page = 0) => {
    const box = document.getElementById("rep-payments");
    try {
      const p = await api(`/api/admin/payments?${q()}&page=${page}`);
      document.getElementById("rep-past").hidden = !p.totalItems; // only dates with old booking fees
      box.innerHTML = p.items.length ? `<div class="table-wrap"><table class="data">
        <thead><tr><th>${t("colPaidAt")}</th><th>${t("colReference")}</th><th>${t("colAmount")}</th><th>${t("repStatus")}</th><th>${t("colShop")}</th><th>${t("colCustomer")}</th><th>#</th></tr></thead>
        <tbody>${p.items.map(r => `<tr>
          <td>${esc(fmtWhen(r.paidAt))}</td>
          <td dir="ltr" class="mono">${esc(r.paymentReference || "—")}</td>
          <td>${esc(money(r.amount))}</td>
          <td>${esc(label("deposit", r.depositStatus))}<div class="muted">${esc(label("status", r.bookingStatus))}</div></td>
          <td>${esc(r.shopName)}</td>
          <td>${esc(r.customerName)}<div class="muted" dir="ltr">${esc(r.customerEmail)}</div></td>
          <td dir="ltr">${esc(r.bookingId)}</td>
        </tr>`).join("")}</tbody></table></div>${pager(p, "data-ppage")}` : `<div class="empty">${t("noPayments")}</div>`;
      box.querySelectorAll("[data-ppage]").forEach(b => b.onclick = () => paymentsTable(+b.dataset.ppage));
    } catch (e) { box.innerHTML = `<div class="empty">${esc(e.message)}</div>`; }
  };

  const all = () => {
    if (fromEl.value && toEl.value && toEl.value < fromEl.value) return toast(t("rangeInvalid"), true);
    ssSet("rep-from", fromEl.value); ssSet("rep-to", toEl.value);
    summary(); bookingsTable(); paymentsTable();
  };
  document.getElementById("rep-go").onclick = all;
  statusEl.onchange = () => { ssSet("rep-status", statusEl.value); bookingsTable(); };
  // The CSV needs the admin's token, so fetch it as a file and hand it to the browser to save.
  document.getElementById("rep-csv").onclick = async () => {
    try {
      const file = await api(`/api/admin/payments.csv?${q()}`, { blob: true });
      const url = URL.createObjectURL(file);
      const a = document.createElement("a");
      a.href = url;
      a.download = `wecare-payments-${fromEl.value}-to-${toEl.value}.csv`;
      document.body.appendChild(a); a.click(); a.remove();
      setTimeout(() => URL.revokeObjectURL(url), 10000);
    } catch (e) { toast(e.message, true); }
  };
  all();
}

// ---------- Admin only: barbers' yearly contracts (tab hidden for now; add "CONTRACTS" back in viewAdmin to show it) ----------
function loadContracts(el) {
  const filter0 = ssGet("ctr-filter") || "";
  el.innerHTML = `
    <div class="card">
      <div class="row between wrap" style="gap:8px">
        <select id="ctr-filter" style="flex:1 1 160px">${["", "active", "expiring", "expired", "unpaid"].map(f =>
          `<option value="${f}" ${f === filter0 ? "selected" : ""}>${t("ctrF_" + (f || "all"))}</option>`).join("")}</select>
        <button class="btn small" id="ctr-add">${t("addContract")}</button>
      </div>
    </div>
    <div id="ctr-form"></div>
    <div id="ctr-list"><div class="empty">${t("loading")}</div></div>`;
  const filterEl = document.getElementById("ctr-filter");
  const formEl = document.getElementById("ctr-form");
  const listEl = document.getElementById("ctr-list");
  let owners = null; // loaded once, the first time the form opens
  let rows = [];

  const plusYear = d => { const [y, m, dd] = d.split("-"); return `${+y + 1}-${m}-${dd}`; };
  const daysText = c => c.state === "EXPIRED" ? t("ctrExpiredAgo", { n: -c.daysLeft })
    : c.state === "UPCOMING" ? t("ctrStartsOn", { date: fmtDay(c.startDate) }) : t("ctrDaysLeft", { n: c.daysLeft });

  const refresh = async () => {
    ssSet("ctr-filter", filterEl.value);
    try {
      rows = await api(`/api/admin/contracts${filterEl.value ? "?status=" + filterEl.value : ""}`);
      listEl.innerHTML = rows.length ? `<div class="table-wrap"><table class="data">
        <thead><tr><th>${t("colOwner")}</th><th>${t("colShop")}</th><th>${t("colPeriod")}</th><th>${t("colFee")}</th><th>${t("colPaid")}</th><th>${t("colDaysLeft")}</th><th></th></tr></thead>
        <tbody>${rows.map(c => `<tr>
          <td>${esc(c.ownerName)}<div class="muted" dir="ltr">${esc(c.ownerEmail)}</div></td>
          <td>${esc(c.shopName || "—")}</td>
          <td>${esc(fmtDay(c.startDate))} – ${esc(fmtDay(c.endDate))}</td>
          <td>${esc(money(c.feeEgp))}</td>
          <td>${c.paid ? `${t("ctrPaidYes")}<div class="muted">${esc(fmtWhen(c.paidAt))}</div>${c.paymentNote ? `<div class="muted">${esc(c.paymentNote)}</div>` : ""}` : `<span class="status CANCELLED">${t("unpaidTag")}</span>`}</td>
          <td><span class="status ${c.state === "ACTIVE" ? "CONFIRMED" : c.state === "EXPIRED" ? "CANCELLED" : ""}">${esc(label("contract", c.state))}</span><div class="muted">${esc(daysText(c))}</div></td>
          <td><div class="row wrap" style="gap:4px">
            <button class="btn small ghost" data-edit="${esc(c.id)}">${t("ctrEdit")}</button>
            ${c.paid ? "" : `<button class="btn small" data-paid="${esc(c.id)}">${t("markPaid")}</button>`}</div></td>
        </tr>${c.notes ? `<tr class="note"><td colspan="7" class="muted">${esc(c.notes)}</td></tr>` : ""}`).join("")}</tbody></table></div>`
        : `<div class="empty">${t("noContracts")}</div>`;
      listEl.querySelectorAll("[data-edit]").forEach(b => b.onclick = () => openForm(rows.find(c => String(c.id) === b.dataset.edit)));
      listEl.querySelectorAll("[data-paid]").forEach(b => b.onclick = async () => {
        const note = prompt(t("markPaidPrompt"));
        if (note === null) return;
        try { await api(`/api/admin/contracts/${b.dataset.paid}/paid`, { method: "POST", body: { paymentNote: note.trim() } }); toast(t("markedPaid")); refresh(); }
        catch (e) { toast(e.message, true); }
      });
    } catch (e) { listEl.innerHTML = `<div class="empty">${esc(e.message)}</div>`; }
  };

  const openForm = async (c) => {
    try { owners = owners || await api("/api/admin/contracts/owners"); } catch (e) { return toast(e.message, true); }
    const start = c?.startDate || today();
    formEl.innerHTML = `
      <div class="card">
        <h3>${c ? t("editContract") : t("addContract")}</h3>
        <label>${t("colOwner")}</label>
        <select id="cf-owner"><option value="">—</option>${owners.map(o =>
          `<option value="${esc(o.id)}" ${c && c.ownerId === o.id ? "selected" : ""}>${esc(o.fullName)} · ${esc(o.email)}</option>`).join("")}</select>
        <label>${t("colShop")} (${t("ctrOptional")})</label>
        <select id="cf-shop"></select>
        <label>${t("feeEgp", { currency: REGION.currencyLabel })}</label>
        <input id="cf-fee" type="number" min="0" step="0.01" inputmode="decimal" value="${esc(c?.feeEgp ?? "")}">
        <div class="grid2">
          <div><label>${t("startDate")}</label><input id="cf-start" type="date" value="${esc(start)}"></div>
          <div><label>${t("endDate")}</label><input id="cf-end" type="date" value="${esc(c?.endDate || plusYear(start))}"></div>
        </div>
        <label>${t("paymentNoteLabel")}</label>
        <input id="cf-pnote" maxlength="500" value="${esc(c?.paymentNote || "")}">
        <label>${t("notesLabel")}</label>
        <textarea id="cf-notes" maxlength="2000" rows="2">${esc(c?.notes || "")}</textarea>
        <div class="row wrap" style="gap:6px;margin-top:10px">
          <button class="btn small" id="cf-save">${t("save")}</button>
          <button class="btn small ghost" id="cf-cancel">${t("cancel")}</button></div>
      </div>`;
    const ownerEl = document.getElementById("cf-owner"), shopEl = document.getElementById("cf-shop");
    const fillShops = (selected) => {
      const o = owners.find(x => String(x.id) === ownerEl.value);
      shopEl.innerHTML = `<option value="">—</option>` + (o ? o.shops.map(s =>
        `<option value="${esc(s.id)}" ${selected === s.id ? "selected" : ""}>${esc(s.name)}</option>`).join("") : "");
    };
    fillShops(c?.shopId);
    ownerEl.onchange = () => fillShops(null);
    document.getElementById("cf-cancel").onclick = () => { formEl.innerHTML = ""; };
    document.getElementById("cf-save").onclick = async () => {
      const body = {
        ownerId: ownerEl.value ? +ownerEl.value : null,
        shopId: shopEl.value ? +shopEl.value : null,
        feeEgp: document.getElementById("cf-fee").value === "" ? null : document.getElementById("cf-fee").value,
        startDate: document.getElementById("cf-start").value || null,
        endDate: document.getElementById("cf-end").value || null,
        paymentNote: document.getElementById("cf-pnote").value,
        notes: document.getElementById("cf-notes").value,
      };
      if (!body.ownerId || body.feeEgp == null || !body.startDate || !body.endDate) return toast(t("contractMissing"), true);
      if (body.endDate <= body.startDate) return toast(t("contractDates"), true);
      try {
        await api(c ? `/api/admin/contracts/${c.id}` : "/api/admin/contracts", { method: c ? "PUT" : "POST", body });
        toast(t("contractSaved")); formEl.innerHTML = ""; refresh();
      } catch (e) { toast(e.message, true); }
    };
    formEl.scrollIntoView({ behavior: "smooth", block: "start" });
  };

  document.getElementById("ctr-add").onclick = () => openForm(null);
  filterEl.onchange = refresh;
  refresh();
}

async function loadOwnerBookings(shopId, f) {
  const el = document.getElementById("o-bookings");
  const day = f.when === "day" ? f.day : "";
  try {
    // Upcoming: today on (a year ahead). Past: the last year, newest first. All: both. Day: only that date.
    const [from, to] = day ? [day, day] : f.when === "past" ? [today(-365), today(-1)]
      : f.when === "all" ? [today(-365), today(365)] : [today(), today(365)];
    let list = await api(`/api/owner/shops/${shopId}/bookings?from=${from}&to=${to}`);
    if (f.status) list = list.filter(b => b.status === f.status);
    if (f.when === "past") list = list.slice().reverse();
    const countEl = document.getElementById("o-count");
    if (countEl) countEl.textContent = t("appointmentsCount", { n: list.length });
    let lastDay = "";
    const heading = b => {
      const d = (b.startTime || "").slice(0, 10);
      if (day || d === lastDay) return "";
      lastDay = d;
      return `<h3 class="muted" style="margin:14px 0 6px">${d === today() ? t("todayLabel") + " · " : ""}${new Date(d + "T12:00:00").toLocaleDateString(locale(), { weekday: "long", day: "numeric", month: "long" })}</h3>`;
    };
    el.innerHTML = list.length ? list.map(b => `${heading(b)}
      <div class="card">
        <div class="row between"><h3>${time(b.startTime)} – ${time(b.endTime)}</h3><span class="status ${b.status}">${label("status", b.status)}</span></div>
        <div>${esc(b.customerName)} ${b.customerPhone ? `· <a href="tel:${esc(b.customerPhone)}" style="color:var(--burgundy)" dir="ltr">${esc(b.customerPhone)}</a>` : ""}</div>
        <div class="muted">${b.services.map(s => esc(s.name)).join(" · ")} · ${money(b.totalPrice)}</div>
        ${depositLine(b)}
        ${b.atHome ? `<div class="muted">🏠 ${esc(b.homeAddress)}</div>` : ""}
        ${b.notes ? `<div class="muted">“${esc(b.notes)}”</div>` : ""}
        ${b.reviewRating ? `<div class="stars" style="margin-top:4px">${stars(b.reviewRating)}</div>` : ""}
        ${active(b) ? `<div class="row wrap" style="gap:6px;margin-top:10px">
          ${b.status === "PENDING" ? `<button class="btn small" data-st="CONFIRMED" data-b="${b.id}">${t("confirm")}</button>` : ""}
          <button class="btn small pinkbtn" data-st="COMPLETED" data-b="${b.id}">${t("done")}</button>
          <button class="btn small ghost" data-st="NO_SHOW" data-b="${b.id}">${t("noShow")}</button>
          <button class="btn small ghost" data-st="CANCELLED" data-b="${b.id}">${t("cancel")}</button></div>` : ""}
        ${b.status === "COMPLETED" && !b.reviewRating ? `<div class="row wrap" style="gap:6px;margin-top:10px">
          <button class="btn small ghost" data-st="NO_SHOW" data-b="${b.id}">${t("markNoShow")}</button></div>` : ""}
      </div>`).join("") : `<div class="empty">${t(day ? "noAppointmentsDay" : "noAppointmentsFilter")}</div>`;
    el.querySelectorAll("[data-st]").forEach(btn => btn.onclick = async () => {
      try { await api(`/api/owner/bookings/${btn.dataset.b}/status`, { method: "PATCH", body: { status: btn.dataset.st } }); loadOwnerBookings(shopId, f); }
      catch (e) { toast(e.message, true); }
    });
  } catch (e) { el.innerHTML = `<div class="empty">${esc(e.message)}</div>`; }
}

function shopForm(shop) {
  // A new shop starts from the location the barber gave at sign-up.
  const loc = (state.user && state.user.location) || {};
  const s = shop || { shopType: "MEN", chairs: 1, slotIntervalMinutes: 15, homeServiceFee: 0, homeServiceRadiusKm: 10,
    timeZone: REGION.timeZone || "", city: loc.city || REGION.defaultCity,
    address: [loc.address, loc.area].filter(Boolean).join(", "), latitude: loc.latitude ?? "", longitude: loc.longitude ?? "" };
  $view.innerHTML = `
    <h2>${shop ? t("editShopTitle") : t("registerShop")}</h2>
    <div class="card">
      <label>${t("shopName")}</label><input id="p-name" value="${esc(s.name)}" placeholder="We Care - Barber Workshop">
      <label>${t("type")}</label>
      <select id="p-type">${["MEN", "WOMEN", "UNISEX"].map(v => `<option value="${v}" ${s.shopType === v ? "selected" : ""}>${label("shopType", v)}</option>`).join("")}</select>
      <label>${t("description")}</label><textarea id="p-desc" rows="2">${esc(s.description)}</textarea>
      <label>${t("phone")}</label><input id="p-phone" type="tel" dir="ltr" value="${esc(s.phone)}" placeholder="${esc(REGION.phonePrefix)} 10 xxxx xxxx" required>
      <div class="muted">${t("phoneHint")}</div>
      <label>${t("address")}</label><input id="p-addr" value="${esc(s.address)}">
      <label>${t("city")}</label><input id="p-city" value="${esc(s.city)}">
      <div class="grid2">
        <div><label>${t("latitude")}</label><input id="p-lat" type="number" step="any" value="${s.latitude}"></div>
        <div><label>${t("longitude")}</label><input id="p-lng" type="number" step="any" value="${s.longitude}"></div>
      </div>
      <button class="btn small ghost" id="p-here" style="margin-top:10px">${t("useLocation")}</button>
      <div class="grid2">
        <div><label>${t("chairs", { n: "" }).trim()}</label><input id="p-chairs" type="number" min="1" max="50" value="${s.chairs}"></div>
        <div><label>${t("slotStep")}</label><select id="p-step">${[10, 15, 20, 30].map(n => `<option ${s.slotIntervalMinutes === n ? "selected" : ""}>${n}</option>`).join("")}</select></div>
      </div>
      <label>${t("timeZone")}</label><input id="p-tz" dir="ltr" value="${esc(s.timeZone)}">
      <label class="toggle"><input type="checkbox" id="p-home" ${s.homeServiceAvailable ? "checked" : ""}> ${t("offerHome")}</label>
      <div class="grid2">
        <div><label>${t("homeFee")}</label><input id="p-fee" type="number" min="0" value="${s.homeServiceFee}"></div>
        <div><label>${t("area")}</label><input id="p-radius" type="number" min="0" value="${s.homeServiceRadiusKm}"></div>
      </div>
      <button class="btn block" id="p-save">${shop ? t("save") : t("registerShop")}</button>
      ${shop ? `<button class="btn block ghost" id="p-cancel">${t("back")}</button>` : ""}
    </div>`;
  document.getElementById("p-here").onclick = async () => {
    state.location = null;
    const l = await getLocation();
    document.getElementById("p-lat").value = l.lat.toFixed(6);
    document.getElementById("p-lng").value = l.lng.toFixed(6);
    if (l.demo) toast(t("locationDemo"), true);
  };
  if (shop) document.getElementById("p-cancel").onclick = viewOwner;
  document.getElementById("p-save").onclick = async () => {
    if (!validMobile(val("p-phone"))) return toast(t("phoneInvalid"), true);
    const body = {
      name: val("p-name"), shopType: val("p-type"), description: val("p-desc"), phone: val("p-phone"),
      address: val("p-addr"), city: val("p-city"), timeZone: val("p-tz") || null,
      latitude: val("p-lat") === "" ? null : +val("p-lat"), longitude: val("p-lng") === "" ? null : +val("p-lng"),
      chairs: +val("p-chairs"), slotIntervalMinutes: +val("p-step"),
      homeServiceAvailable: document.getElementById("p-home").checked, homeServiceFee: +val("p-fee"), homeServiceRadiusKm: +val("p-radius"),
    };
    try {
      const saved = await api(shop ? `/api/owner/shops/${shop.id}` : "/api/owner/shops", { method: shop ? "PUT" : "POST", body });
      sessionStorage.setItem("owner-shop", saved.id);
      toast(shop ? t("saved") : t("shopRegistered"));
      viewOwner();
    } catch (e) { toast(e.message, true); }
  };
}

// ---------- Ads ----------
// On the web: a "featured shop" house ad in the same spot.
const isNative = () => !!(window.Capacitor && window.Capacitor.isNativePlatform && window.Capacitor.isNativePlatform());

// ---------- Phone push ----------
// Firebase Cloud Messaging through @capacitor/push-notifications. Only inside the iOS / Android app and only when
// the plugin is installed; on the web every call below does nothing.
const nativePush = {
  token: store.get("push-token"),
  listening: false,
  plugin() { return isNative() ? window.Capacitor?.Plugins?.PushNotifications : null; },

  /** Listeners go on at startup, so the tap that opened the app isn't missed. */
  listen() {
    const P = this.plugin();
    if (!P || this.listening) return;
    this.listening = true;
    P.addListener("registration", ({ value }) => { this.token = value; store.set("push-token", value); this.send(); });
    P.addListener("registrationError", e => console.warn("Push registration failed", e));
    P.addListener("pushNotificationActionPerformed", ({ notification }) => {
      const d = notification?.data || {};
      if (d.bookingId) sessionStorage.setItem("focus-booking", d.bookingId);
      location.hash = d.type ? notificationTarget(d.type, d.bookingId) : "#/notifications";
    });
  },

  /** After login and on each start while logged in: ask for permission once, then register (fires "registration"). */
  async sync() {
    const P = this.plugin();
    if (!P || !state.token) return;
    this.listen();
    try {
      let { receive } = await P.checkPermissions();
      if (receive === "prompt" || receive === "prompt-with-rationale") ({ receive } = await P.requestPermissions());
      if (receive === "granted") await P.register();
    } catch (e) { console.warn("Push setup failed", e); }
  },

  async send() {
    if (!this.plugin() || !this.token || !state.token) return;
    try {
      await api("/api/push/devices", { method: "POST",
        body: { token: this.token, platform: window.Capacitor.getPlatform(), language: state.lang } });
    } catch { /* offline: sent again on the next start */ }
  },

  /** On logout, with the leaving account's login token (state is cleared right after). */
  unregister(authToken) {
    if (!this.plugin() || !this.token || !authToken) return;
    fetch((window.WECARE_API_BASE || "") + "/api/push/devices", { method: "DELETE",
      headers: { "Content-Type": "application/json", Authorization: "Bearer " + authToken },
      body: JSON.stringify({ token: this.token }) }).catch(() => { /* offline */ });
  },
};

async function loadAd() {
  try {
    const cfg = await api("/api/config/ads");
    if (!cfg.enabled || isNative()) return; // the phone apps have no ads
    const ad = document.getElementById("ad");
    const featured = await api(`/api/shops/featured?lat=${REGION.defaultLat}&lng=${REGION.defaultLng}&limit=1`);
    ad.innerHTML = featured.length
      ? `<b>AD</b> ${t("adBook", { shop: esc(featured[0].name), price: money(featured[0].fromPrice) })}`
      : `<b>AD</b> ${t("adYourAd")}`;
    if (featured.length) { ad.style.cursor = "pointer"; ad.onclick = () => location.hash = "#/shop/" + featured[0].id; }
    ad.hidden = false;
  } catch { /* ads are optional */ }
}

// ---------- Favourites ----------
// The heart on shop cards and the shop page, and the #/favorites list. Only shown when logged in.
const favs = { token: null, ids: new Set(), loading: null };

/** The caller's saved shop ids, fetched once per login (the token is the cache key). */
function loadFavs() {
  if (!state.token) return Promise.resolve(new Set());
  if (favs.token === state.token && favs.loading) return favs.loading;
  favs.token = state.token;
  favs.ids = new Set();
  favs.loading = api("/api/favorites")
    .then(list => (favs.ids = new Set(list.map(s => s.id))))
    .catch(() => { favs.loading = null; return favs.ids; });
  return favs.loading;
}
const isFav = id => favs.token === state.token && favs.ids.has(+id);

function heartBtn(shopId, onDark = false) {
  if (!state.token) return "";
  const on = isFav(shopId);
  return `<button type="button" class="heart${onDark ? " light" : ""}${on ? " on" : ""}" data-fav="${shopId}"
    aria-pressed="${on}" aria-label="${t(on ? "favRemove" : "favAdd")}" title="${t(on ? "favRemove" : "favAdd")}">${on ? "♥" : "♡"}\uFE0E</button>`;
}
function paintHeart(b, on) {
  b.classList.toggle("on", on);
  b.setAttribute("aria-pressed", on);
  b.setAttribute("aria-label", t(on ? "favRemove" : "favAdd"));
  b.title = t(on ? "favRemove" : "favAdd");
  b.textContent = (on ? "♥" : "♡") + "\uFE0E";
}

/** Wires every heart under root, and repaints them once the saved list has loaded. */
function syncHearts(root) {
  const hearts = root.querySelectorAll("[data-fav]");
  if (!state.token || !hearts.length) return;
  hearts.forEach(b => b.onclick = async e => {
    e.stopPropagation(); e.preventDefault(); // the card behind it opens the shop
    const id = +b.dataset.fav, on = !isFav(id);
    on ? favs.ids.add(id) : favs.ids.delete(id);
    root.querySelectorAll(`[data-fav="${id}"]`).forEach(x => paintHeart(x, on));
    try {
      await api("/api/favorites/" + id, { method: on ? "PUT" : "DELETE" });
      toast(t(on ? "favAdded" : "favRemoved"));
    } catch (err) {
      on ? favs.ids.delete(id) : favs.ids.add(id);
      root.querySelectorAll(`[data-fav="${id}"]`).forEach(x => paintHeart(x, !on));
      toast(err.message, true);
    }
  });
  loadFavs().then(() => hearts.forEach(b => paintHeart(b, isFav(b.dataset.fav))));
}

async function viewFavorites() {
  if (!state.token) return needLogin(t("favLoginWhy"));
  $view.innerHTML = `<h2>${t("favTitle")}</h2><div id="fav-list"><div class="empty">${t("loading")}</div></div>`;
  const el = document.getElementById("fav-list");
  try {
    const list = await api("/api/favorites");
    favs.token = state.token; favs.ids = new Set(list.map(s => s.id)); favs.loading = Promise.resolve(favs.ids);
    el.innerHTML = list.length ? list.map(s => `
      <div class="card clickable" data-shop="${s.id}">
        <div class="row between">
          <div class="grow">
            <div class="row wrap" style="gap:6px;margin-bottom:6px">
              <span class="tag">${label("shopType", s.shopType)}</span>
              ${s.homeServiceAvailable ? `<span class="tag dark">${t("homeService")}</span>` : ""}
            </div>
            <h3>${esc(s.name)}</h3>
            <div class="muted">${esc(s.address || s.city || "")}</div>
            <div style="margin-top:4px">${ratingBadge(s.averageRating, s.reviewCount)}</div>
          </div>
          <div class="end">${heartBtn(s.id)}${s.fromPrice != null ? `<div class="muted">${t("from")}</div><div class="price">${money(s.fromPrice)}</div>` : ""}</div>
        </div>
      </div>`).join("") : `<div class="empty"><p>${t("favEmpty")}</p><a class="btn" href="#/" style="text-decoration:none">${t("findBarber")}</a></div>`;
    bindShopLinks(el);
    syncHearts(el);
  } catch (e) { el.innerHTML = `<div class="empty">${esc(e.message)}</div>`; }
}

// ---------- Router ----------
async function route() {
  const [, page, id] = location.hash.split("/");
  renderChrome();
  window.scrollTo(0, 0);
  if (page === "shop" && id) return viewShop(id);
  if (page === "bookings") return viewBookings();
  if (page === "notifications") return viewNotifications();
  if (page === "owner") return viewOwner();
  if (page === "admin") return viewAdmin();
  if (page === "account") return viewAccount();
  if (page === "favorites") return viewFavorites();
  return viewExplore();
}

let lastRefresh = 0;
(async function init() {
  applyLanguage();
  document.getElementById("lang").onclick = () => setLanguage(state.lang === "ar" ? "en" : "ar");
  try {
    const [categories, region] = await Promise.all([api("/api/catalog/categories"), api("/api/config/app")]);
    state.categories = categories;
    REGION = { ...REGION, ...region };
  } catch { /* server down — keep defaults */ }
  if (state.token) {
    // Swap the token for a fresh one so active users stay logged in; a 401 here logs out (see api()).
    try {
      const auth = await api("/api/auth/refresh", { method: "POST" });
      if (auth && auth.token) { setSession(auth); lastRefresh = Date.now(); }
    } catch { /* offline or logged out — carry on */ }
  }
  // The phone app can stay open in the background for days: renew the token when it comes back (at most twice a day).
  document.addEventListener("visibilitychange", async () => {
    if (document.visibilityState !== "visible" || !state.token || Date.now() - lastRefresh < 12 * 3600 * 1000) return;
    lastRefresh = Date.now();
    try {
      const auth = await api("/api/auth/refresh", { method: "POST" });
      if (auth && auth.token) setSession(auth);
    } catch { /* offline or logged out — carry on */ }
  });
  nativePush.listen();
  window.addEventListener("hashchange", route);
  setInterval(refreshBadge, 60000);
  loadAd();
  route();
})();
