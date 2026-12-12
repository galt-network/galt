(function () {
  "use strict";

  var TILE_URL = "https://tile.openstreetmap.org/{z}/{x}/{y}.png";
  var TILE_OPTS = {
    maxZoom: 19,
    attribution: "&copy; OpenStreetMap contributors",
  };

  function makePinIcon() {
    return window.L.divIcon({
      className: "",
      iconSize: [24, 24],
      iconAnchor: [12, 12],
      popupAnchor: [0, -14],
      html:
        '<div style="width:24px;height:24px;border-radius:9999px;' +
        "background:rgba(245,194,66,0.28);display:flex;align-items:center;" +
        'justify-content:center;">' +
        '<div style="width:12px;height:12px;border-radius:9999px;' +
        "background:#f5c242;border:2px solid #141b24;" +
        'box-shadow:0 0 10px rgba(245,194,66,0.75);"></div></div>',
    });
  }

  function toNum(v) {
    if (v === null || v === undefined || v === "") return NaN;
    var n = Number(v);
    return Number.isFinite(n) ? n : NaN;
  }

  function roundCoord(n) {
    return Math.round(n * 100000) / 100000;
  }

  function escapeHtml(s) {
    var d = document.createElement("div");
    d.textContent = s || "";
    return d.innerHTML;
  }

  function attachResizeObserver(el, map) {
    if (typeof ResizeObserver === "undefined") return;
    var ro = new ResizeObserver(function () {
      if (el.offsetWidth > 0 && el.offsetHeight > 0) {
        map.invalidateSize();
      }
    });
    ro.observe(el);
    el._galtMapRO = ro;
  }

  function initView(el) {
    if (!el || !window.L) return null;
    if (el._galtViewMap) return el._galtViewMap;

    var lat = toNum(el.getAttribute("data-lat"));
    var lng = toNum(el.getAttribute("data-lng"));
    if (!Number.isFinite(lat) || !Number.isFinite(lng)) return null;

    var title = el.getAttribute("data-title") || "";
    var subtitle = el.getAttribute("data-subtitle") || "";

    var map = window.L.map(el, {
      scrollWheelZoom: false,
      attributionControl: true,
    }).setView([lat, lng], 12);

    window.L.tileLayer(TILE_URL, TILE_OPTS).addTo(map);

    var marker = window.L.marker([lat, lng], { icon: makePinIcon() }).addTo(map);
    if (title || subtitle) {
      var popupHtml =
        '<div style="font-family:Plus Jakarta Sans,sans-serif;font-size:12px;line-height:1.4;">' +
        (title ? "<strong>" + escapeHtml(title) + "</strong>" : "") +
        (subtitle ? "<br/><span>" + escapeHtml(subtitle) + "</span>" : "") +
        "</div>";
      marker.bindPopup(popupHtml);
    }

    attachResizeObserver(el, map);
    el._galtViewMap = map;
    return map;
  }

  function emitCoords(el, lat, lng) {
    el.dispatchEvent(
      new CustomEvent("update-coordinates", {
        detail: [roundCoord(lat), roundCoord(lng)],
      })
    );
  }

  function ensureEditMarker(state, lat, lng) {
    if (!state.marker) {
      var marker = window.L.marker([lat, lng], {
        draggable: true,
        icon: makePinIcon(),
      }).addTo(state.map);
      marker.on("dragend", function () {
        var pos = marker.getLatLng();
        emitCoords(state.el, pos.lat, pos.lng);
      });
      state.marker = marker;
    } else {
      state.marker.setLatLng([lat, lng]);
    }
    return state.marker;
  }

  function initEdit(el) {
    if (!el || !window.L) return null;
    if (el._galtEditState) return el._galtEditState;

    var initLat = toNum(el.getAttribute("data-lat"));
    var initLng = toNum(el.getAttribute("data-lng"));
    var hasInit = Number.isFinite(initLat) && Number.isFinite(initLng);

    var map = window.L.map(el, {
      scrollWheelZoom: true,
      attributionControl: true,
    }).setView(hasInit ? [initLat, initLng] : [20, 10], hasInit ? 11 : 2);

    window.L.tileLayer(TILE_URL, TILE_OPTS).addTo(map);

    var state = { el: el, map: map, marker: null };
    if (hasInit) {
      ensureEditMarker(state, initLat, initLng);
    }

    map.on("click", function (e) {
      ensureEditMarker(state, e.latlng.lat, e.latlng.lng);
      emitCoords(el, e.latlng.lat, e.latlng.lng);
    });

    attachResizeObserver(el, map);
    el._galtEditState = state;
    return state;
  }

  function syncEdit(el, latVal, lngVal, hasCity) {
    var state = initEdit(el);
    if (!state) return;

    var lat = toNum(latVal);
    var lng = toNum(lngVal);

    if (!Number.isFinite(lat) || !Number.isFinite(lng)) {
      if (state.marker) {
        state.map.removeLayer(state.marker);
        state.marker = null;
      }
      return;
    }

    if (state.marker) {
      var cur = state.marker.getLatLng();
      if (Math.abs(cur.lat - lat) < 0.00001 && Math.abs(cur.lng - lng) < 0.00001) {
        return;
      }
    }

    ensureEditMarker(state, lat, lng);
    var targetZoom = hasCity ? 11 : 6;
    state.map.setView([lat, lng], Math.max(state.map.getZoom(), targetZoom), {
      animate: true,
    });
  }

  window.GaltLocationMap = {
    initView: initView,
    initEdit: initEdit,
    syncEdit: syncEdit,
  };
})();
