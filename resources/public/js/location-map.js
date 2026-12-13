// Shared 2D maps for GALT: a read-only map of one Location (`initView`, container from
// galt.core.views.maps/location-map) and the Location picker (`syncEdit`).
//
// Leaflet 2 arrives as an ES module through the import map in `leaflet-head-tags` and is
// imported on first use: with a static import this file would not run before Leaflet has
// downloaded, and Datastar would find no window.GaltLocationMap for its first data-effect pass.

const TILE_URL = "https://tile.openstreetmap.org/{z}/{x}/{y}.png";
const PIN_ICON = {
  className: "",
  iconSize: [24, 24],
  iconAnchor: [12, 12],
  popupAnchor: [0, -14],
  html:
    '<div class="flex h-6 w-6 items-center justify-center rounded-full bg-primary/25">' +
      '<div class="h-3 w-3 rounded-full border-2 border-surface-container-lowest bg-primary shadow-[0_0_10px] shadow-primary/75"></div>' +
    "</div>",
};

// element -> { el, edit, coords, hasCity, map, marker, resizeObserver }
const instances = new Map();
let leaflet = null;
let removalWatcher = null;

// Datastar offers no hook for when a data-effect element leaves the page.
function watchRemovals() {
  if (removalWatcher) return;
  removalWatcher = new MutationObserver(() => {
    for (const el of instances.keys()) if (!el.isConnected) destroy(el);
  });
  removalWatcher.observe(document.body, { childList: true, subtree: true });
}

function destroy(el) {
  const state = instances.get(el);
  if (!state) return;
  state.resizeObserver?.disconnect();
  state.map?.remove();
  instances.delete(el);
}

function toNum(value) {
  return value === null || value === undefined || value === "" ? NaN : Number(value);
}

function toCoords(lat, lng) {
  const pair = [toNum(lat), toNum(lng)];
  return pair.every(Number.isFinite) ? pair : null;
}

function emitCoords(el, lat, lng) {
  const detail = [lat, lng].map((n) => Math.round(n * 100000) / 100000);
  el.dispatchEvent(new CustomEvent("update-coordinates", { detail }));
}

function escapeHtml(text) {
  const div = document.createElement("div");
  div.textContent = text || "";
  return div.innerHTML;
}

function popupHtml(title, subtitle) {
  return (
    '<div class="font-body">' +
    (title ? `<strong>${escapeHtml(title)}</strong>` : "") +
    (subtitle ? `<br /><span class="text-text-muted">${escapeHtml(subtitle)}</span>` : "") +
    "</div>"
  );
}

function instance(el, edit) {
  let state = instances.get(el);
  if (!state) {
    state = { el, edit, coords: null, hasCity: false, map: null, marker: null, resizeObserver: null };
    instances.set(el, state);
    watchRemovals();
    import("leaflet").then(
      (L) => {
        if (instances.get(el) === state) mount(state, L);
      },
      (error) => console.error("Leaflet did not load", error),
    );
  }
  return state;
}

function placePin(state, [lat, lng]) {
  if (!state.marker) {
    const marker = new leaflet.Marker([lat, lng], { draggable: state.edit, icon: new leaflet.DivIcon(PIN_ICON) });
    marker.on("dragend", () => {
      const { lat, lng } = marker.getLatLng();
      emitCoords(state.el, lat, lng);
    });
    state.marker = marker.addTo(state.map);
  } else {
    state.marker.setLatLng([lat, lng]);
  }
  state.coords = [lat, lng];
  return state.marker;
}

function mount(state, L) {
  const { el } = state;
  leaflet = L;
  el.querySelector("[data-map-fallback]")?.remove();
  const map = new L.Map(el, { scrollWheelZoom: state.edit }).setView(
    state.coords ?? [20, 10],
    state.coords ? (state.edit ? 11 : 12) : 2,
  );
  new L.TileLayer(TILE_URL, { maxZoom: 19, attribution: "&copy; OpenStreetMap contributors" }).addTo(map);
  state.map = map;
  state.resizeObserver = new ResizeObserver(() => {
    if (el.offsetWidth && el.offsetHeight) map.invalidateSize();
  });
  state.resizeObserver.observe(el);

  if (!state.edit) {
    if (state.coords) {
      const marker = placePin(state, state.coords);
      const { title, subtitle } = el.dataset;
      if (title || subtitle) {
        marker.bindPopup(popupHtml(title, subtitle), {
          autoPanPaddingTopLeft: [12, 52],
          autoPanPaddingBottomRight: [12, 12],
        });
      }
    }
    return;
  }
  map.on("click", (event) => {
    placePin(state, [event.latlng.lat, event.latlng.lng]);
    emitCoords(el, event.latlng.lat, event.latlng.lng);
  });
  if (state.coords) placePin(state, state.coords);
}

function initView(el) {
  if (!el) return;
  const state = instance(el, false);
  const coords = toCoords(el.dataset.lat, el.dataset.lng);
  state.coords = coords;
  if (state.map && coords) {
    placePin(state, coords);
    state.map.setView(coords, state.map.getZoom());
  }
}

// Keeps the picker's pin and view in step with the latitude, longitude and city signals.
function syncEdit(el, lat, lng, hasCity) {
  if (!el) return;
  const state = instance(el, true);
  const coords = toCoords(lat, lng);
  state.hasCity = Boolean(hasCity);
  if (!state.map) {
    state.coords = coords;
    return;
  }
  if (!coords) {
    if (state.marker) {
      state.marker.remove();
      state.marker = null;
    }
    return;
  }
  const current = state.marker?.getLatLng();
  if (current && Math.abs(current.lat - coords[0]) < 0.00001 && Math.abs(current.lng - coords[1]) < 0.00001) return;
  placePin(state, coords);
  state.map.setView(coords, Math.max(state.map.getZoom(), state.hasCity ? 11 : 6), { animate: true });
}

window.GaltLocationMap = { initView, syncEdit, destroy };
