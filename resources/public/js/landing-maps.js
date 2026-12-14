/*
 * Landing maps: the globe and the flat SVG map of the landing page. Builds on
 * window.GaltGlobe (galt-globe.js), which owns loading globe.gl, the WebGL
 * check, themes, motion preferences, resizing and teardown.
 *
 *   GaltLandingMaps.initGlobe(element)  mount the globe into `element`
 *   GaltLandingMaps.initFlat(element)   prepare the SVG map's marker layer
 *   GaltLandingMaps.setPoints(points)   city and Event points for both maps
 *   GaltLandingMaps.setArcs(arcs)       arcs for the globe
 *   GaltLandingMaps.place(point)        add or update one flat-map marker
 *   GaltLandingMaps.remove(id)          remove one flat-map marker
 *   GaltLandingMaps.project(lat, lng)   lat/lng to percent of the SVG viewBox
 *
 * Both maps only draw what the server sends; neither ever invents a marker.
 */
(function () {
  "use strict";

  var Globe = window.GaltGlobe;
  var number = Globe.number;
  var escapeHtml = Globe.escapeHtml;
  var theme = Globe.theme;

  /* Matches the inline SVG's viewBox in landing-page.clj. */
  var FLAT_VIEWBOX = { y: -11.25, width: 360, height: 202.5 };
  var CITY_MARKER_CLASSES =
    "absolute z-10 flex items-center gap-1.5 pointer-events-auto " +
    "focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-primary " +
    "focus-visible:rounded-full";
  var CITY_DOT_CLASSES = "relative flex shrink-0";
  var CITY_PING_CLASSES =
    "animate-ping absolute inline-flex h-full w-full rounded-full bg-primary opacity-75";
  var CITY_DOT_CORE_CLASSES =
    "relative inline-flex h-full w-full rounded-full bg-primary ring-2 ring-canvas-base";
  var CITY_LABEL_CLASSES =
    "inline-block whitespace-nowrap rounded border border-border-gold/40 " +
    "bg-canvas-base/90 px-2 py-0.5 font-label text-label-sm text-text-primary";
  var EVENT_MARKER_CLASSES =
    "absolute z-10 inline-flex items-center gap-1 whitespace-nowrap rounded-full " +
    "bg-secondary px-2.5 py-1 font-label text-label-sm uppercase text-on-secondary shadow-lg " +
    "pointer-events-auto focus-visible:outline-none focus-visible:ring-2 " +
    "focus-visible:ring-primary";
  var EVENT_ICON_CLASSES = "material-symbols-outlined text-sm";
  var MARKER_LAYER_CLASSES = "pointer-events-none absolute inset-0";
  var CITY_DOT_BASE_PX = 12;
  var CITY_DOT_MAX_PX = 28;

  var points = [];
  var groups = [];
  var arcs = [];
  var autoRotate = true;
  var initialViewApplied = false;
  var handle = null;

  var flatState = {
    element: null,
    layer: null,
    markers: Object.create(null),
    ready: false
  };

  function cityDotSize(count) {
    var users = Math.max(1, number(count) || 1);
    return Math.min(CITY_DOT_MAX_PX, Math.round(CITY_DOT_BASE_PX * Math.sqrt(users)));
  }

  function normalizePoints(points) {
    if (!Array.isArray(points)) return [];
    var byId = Object.create(null);
    points.forEach(function (point) {
      if (!point) return;
      var lat = number(point.lat);
      var lng = number(point.lng);
      if (lat === null || lng === null) return;
      var id = point.id == null ? lat + ":" + lng + ":" + (point.label || "") : String(point.id);
      byId[id] = {
        id: id,
        kind: point.kind === "event" ? "event" : "city",
        lat: lat,
        lng: lng,
        label: point.label == null ? "" : String(point.label),
        href: point.href == null ? "" : String(point.href),
        count: point.count == null ? null : number(point.count)
      };
    });
    return Object.keys(byId).map(function (id) {
      return byId[id];
    });
  }

  function normalizeArcs(arcs) {
    if (!Array.isArray(arcs)) return [];
    return arcs.reduce(function (result, arc) {
      if (!arc) return result;
      var startLat = number(arc["start-lat"] != null ? arc["start-lat"] : arc.startLat);
      var startLng = number(arc["start-lng"] != null ? arc["start-lng"] : arc.startLng);
      var endLat = number(arc["end-lat"] != null ? arc["end-lat"] : arc.endLat);
      var endLng = number(arc["end-lng"] != null ? arc["end-lng"] : arc.endLng);
      if (startLat === null || startLng === null || endLat === null || endLng === null) return result;
      var animateMs = number(arc["animate-ms"] != null ? arc["animate-ms"] : arc.animateMs);
      var dashLength = number(arc["dash-length"] != null ? arc["dash-length"] : arc.dashLength);
      var dashGap = number(arc["dash-gap"] != null ? arc["dash-gap"] : arc.dashGap);
      var initialGap = number(arc["initial-gap"] != null ? arc["initial-gap"] : arc.initialGap);
      var altitude = number(arc.altitude);
      var stroke = number(arc.stroke);
      result.push({
        startLat: startLat,
        startLng: startLng,
        endLat: endLat,
        endLng: endLng,
        color: arc.color && (arc.color.dark || arc.color.light) ? arc.color : null,
        animateMs: animateMs !== null ? animateMs : 4000,
        dashLength: dashLength !== null ? dashLength : 0.35,
        dashGap: dashGap !== null ? dashGap : 0.15,
        initialGap: initialGap !== null ? initialGap : 0,
        altitude: altitude !== null ? altitude : 0.2,
        stroke: stroke !== null ? stroke : 0.5
      });
      return result;
    }, []);
  }

  function project(lat, lng) {
    var latitude = number(lat);
    var longitude = number(lng);
    if (latitude === null || longitude === null) return null;
    if (latitude < -90 || latitude > 90) return null;
    return {
      x: ((longitude + 180) / FLAT_VIEWBOX.width) * 100,
      y: ((90 - latitude - FLAT_VIEWBOX.y) / FLAT_VIEWBOX.height) * 100
    };
  }

  function markerLayer(element) {
    var layer = element.querySelector("[data-galt-map-markers]");
    if (layer) return layer;
    layer = document.createElement("div");
    layer.setAttribute("data-galt-map-markers", "true");
    layer.className = MARKER_LAYER_CLASSES;
    element.appendChild(layer);
    return layer;
  }

  function createMarker(point) {
    var marker = document.createElement("a");
    marker.setAttribute("data-galt-map-marker", point.id);
    marker.setAttribute("data-kind", point.kind);
    marker.setAttribute("aria-label", point.label);
    marker.className = point.kind === "event" ? EVENT_MARKER_CLASSES : CITY_MARKER_CLASSES;

    if (point.kind === "event") {
      var icon = document.createElement("span");
      icon.setAttribute("aria-hidden", "true");
      icon.className = EVENT_ICON_CLASSES;
      icon.textContent = "event";
      var title = document.createElement("span");
      title.textContent = point.label;
      marker.appendChild(icon);
      marker.appendChild(title);
    } else {
      var dot = document.createElement("span");
      dot.setAttribute("aria-hidden", "true");
      dot.setAttribute("data-city-dot", "true");
      dot.className = CITY_DOT_CLASSES;
      var ping = document.createElement("span");
      ping.className = CITY_PING_CLASSES;
      var core = document.createElement("span");
      core.className = CITY_DOT_CORE_CLASSES;
      dot.appendChild(ping);
      dot.appendChild(core);
      var label = document.createElement("span");
      label.className = CITY_LABEL_CLASSES;
      label.textContent = point.label;
      marker.appendChild(dot);
      marker.appendChild(label);
    }
    return marker;
  }

  function updateMarker(marker, point, position) {
    marker.setAttribute("href", point.href || "#");
    marker.setAttribute("aria-label", point.label);
    marker.style.left = position.x + "%";
    marker.style.top = position.y + "%";

    if (point.kind === "event") {
      var dy = position.y < 18 ? 28 : -28;
      marker.style.transform =
        "translate(calc(-50% + 12px), calc(-50% + " + dy + "px))";
      return;
    }

    var dot = marker.querySelector("[data-city-dot]");
    if (dot) {
      var size = cityDotSize(point.count) + "px";
      dot.style.width = size;
      dot.style.height = size;
    }

    var flip = position.x > 78;
    marker.classList.toggle("flex-row-reverse", flip);
    marker.style.transform = flip
      ? "translate(calc(-100% + 7px), -50%)"
      : "translate(-7px, -50%)";
  }

  function place(point) {
    var normalized = normalizePoints([point])[0];
    if (!normalized || !flatState.ready || !flatState.layer) return null;
    var position = project(normalized.lat, normalized.lng);
    if (!position) return null;

    var marker = flatState.markers[normalized.id];
    if (marker && marker.getAttribute("data-kind") !== normalized.kind) {
      remove(normalized.id);
      marker = null;
    }
    if (!marker) {
      marker = createMarker(normalized);
      flatState.markers[normalized.id] = marker;
      flatState.layer.appendChild(marker);
    }
    updateMarker(marker, normalized, position);
    return marker;
  }

  function remove(id) {
    var marker = flatState.markers[String(id)];
    if (marker && marker.parentNode) marker.parentNode.removeChild(marker);
    delete flatState.markers[String(id)];
  }

  function applyFlatPoints() {
    if (!flatState.ready || !flatState.layer) return;
    var present = Object.create(null);
    points.forEach(function (point) {
      if (point.kind === "event") return;
      present[point.id] = true;
      place(point);
    });
    Object.keys(flatState.markers).forEach(function (id) {
      if (!present[id]) remove(id);
    });
  }

  function initFlat(element) {
    if (typeof element === "string") element = document.getElementById(element);
    if (!element) return null;
    if (flatState.element === element && flatState.ready) return flatState;

    flatState.element = element;
    flatState.layer = markerLayer(element);
    flatState.markers = Object.create(null);
    flatState.ready = true;
    applyFlatPoints();
    return flatState;
  }

  var GLOBE_MARKER_COLORS = {
    dark: { city: "#38bdf8", event: "#f5c242", group: "#2dd4bf" },
    light: { city: "#0284c7", event: "#d97706", group: "#0d9488" }
  };

  function isLightMode() {
    return document.documentElement.classList.contains("light");
  }

  function markerSvg(kind, color) {
    var sizeClass = kind === "event" || kind === "group" ? "w-4 h-4" : "w-3.5 h-3.5";
    var body = kind === "event"
      ? '<rect x="3" y="4" width="18" height="18" rx="2"/><line x1="16" y1="2" x2="16" y2="6"/>' +
        '<line x1="8" y1="2" x2="8" y2="6"/><line x1="3" y1="10" x2="21" y2="10"/>' +
        '<circle cx="12" cy="15" r="1.5" fill="' + color + '"/>'
      : kind === "group"
        ? '<path d="M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2"/>' +
          '<circle cx="9" cy="7" r="3"/>' +
          '<path d="M22 21v-2a4 4 0 0 0-3-3.87"/>' +
          '<path d="M16 3.13a3 3 0 0 1 0 5.75"/>'
        : '<path d="M20 21v-2a4 4 0 0 0-4-4H8a4 4 0 0 0-4 4v2"/>' +
          '<circle cx="12" cy="7" r="4"/>';
    return '<svg viewBox="0 0 24 24" class="' + sizeClass + '" fill="none" stroke="' + color +
      '" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">' +
      body + '</svg>';
  }

  function createGlobeMarkerElement(item) {
    var mode = isLightMode() ? "light" : "dark";
    var color = GLOBE_MARKER_COLORS[mode][item.kind] || GLOBE_MARKER_COLORS[mode].city;
    var el = document.createElement("div");
    el.setAttribute("data-kind", item.kind);
    el.setAttribute("aria-hidden", "true");
    el.className = "pointer-events-none select-none flex items-center justify-center";
    el.style.transform = "translate(-50%, -50%)";
    el.style.filter = "drop-shadow(0 0 4px " + color + ")";
    el.innerHTML = markerSvg(item.kind, color);
    return el;
  }

  function normalizeGroups(next) {
    if (!Array.isArray(next)) return [];
    return next.reduce(function (result, group) {
      if (!group) return result;
      var lat = number(group.lat);
      var lng = number(group.lng);
      if (lat === null || lng === null) return result;
      result.push({
        id: group.id == null ? "group-" + lat + ":" + lng : String(group.id),
        kind: "group",
        lat: lat,
        lng: lng,
        memberCount: number(group.memberCount)
      });
      return result;
    }, []);
  }

  function arcColorFor(arc) {
    var mode = isLightMode() ? "light" : "dark";
    if (arc && arc.color && arc.color[mode]) return arc.color[mode];
    return [theme().event, theme().user];
  }

  function globeMarkers() {
    return points.concat(groups);
  }

  function applyLandingTheme(globe) {
    globe.arcColor(arcColorFor);
    globe.htmlElementsData([]);
    globe.htmlElementsData(globeMarkers());
    globe.arcsData(arcs);
  }

  function applyGlobeMarkers() {
    var globe = handle && handle.getGlobe();
    if (globe) {
      globe.htmlElementsData(globeMarkers());
      if (!initialViewApplied && points.length) {
        globe.pointOfView(
          { lat: points[0].lat, lng: points[0].lng, altitude: 1.8 },
          0
        );
        initialViewApplied = true;
      }
    }
  }

  function applyPoints() {
    applyGlobeMarkers();
    applyFlatPoints();
  }

  function applyArcs() {
    var globe = handle && handle.getGlobe();
    if (globe) globe.arcsData(arcs);
  }

  function initGlobe(element) {
    if (typeof element === "string") element = document.getElementById(element);
    if (!element) return handle ? handle.getGlobe() : null;
    var mounted = Globe.mount(element, {
      defaultHeight: 320,
      autoRotate: autoRotate,
      autoRotateSpeed: 0.18,
      enableZoom: true,
      minAltitude: 0.6,
      maxAltitude: 1.8,
      pointOfView: { lat: 20, lng: 0, altitude: 1.8 },
      onReady: function (globe) {
        globe
          .globeImageUrl("https://cdn.jsdelivr.net/npm/three-globe/example/img/earth-blue-marble.jpg")
          .bumpImageUrl("https://cdn.jsdelivr.net/npm/three-globe/example/img/earth-topology.png")
          .showAtmosphere(true)
          .atmosphereAltitude(0.12)
          .showGraticules(false)
          .htmlLat("lat")
          .htmlLng("lng")
          .htmlAltitude(0.01)
          .htmlElement(createGlobeMarkerElement)
          .arcStartLat("startLat")
          .arcStartLng("startLng")
          .arcEndLat("endLat")
          .arcEndLng("endLng")
          .arcColor(arcColorFor)
          .arcAltitude("altitude")
          .arcStroke("stroke")
          .arcDashLength("dashLength")
          .arcDashGap("dashGap")
          .arcDashInitialGap("initialGap")
          .arcDashAnimateTime("animateMs");
        applyGlobeMarkers();
        applyArcs();
      },
      onTheme: applyLandingTheme
    });
    if (mounted !== handle) {
      handle = mounted;
      initialViewApplied = false;
    }
    return handle.getGlobe();
  }

  function setPoints(next) {
    points = normalizePoints(next);
    applyPoints();
  }

  function setGroups(next) {
    groups = normalizeGroups(next);
    applyGlobeMarkers();
  }

  function setArcs(next) {
    arcs = normalizeArcs(next);
    applyArcs();
  }

  function setAutoRotate(enabled) {
    autoRotate = Boolean(enabled);
    if (handle && typeof handle.setAutoRotate === "function") {
      handle.setAutoRotate(autoRotate);
    }
  }

  window.GaltLandingMaps = {
    initGlobe: initGlobe,
    initFlat: initFlat,
    place: place,
    remove: remove,
    project: project,
    setPoints: setPoints,
    setGroups: setGroups,
    setArcs: setArcs,
    setAutoRotate: setAutoRotate
  };
})();
