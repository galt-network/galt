/*
 * window.GaltMaps — plain browser helper shared by the GALT landing page maps.
 * No build step: the page loads this file directly.
 *
 * Public API
 * ----------
 *   GaltMaps.initGlobe(element) -> Globe | null
 *     Idempotent. Checks WebGL, then loads globe.gl 2.46.2 from the pinned
 *     jsdelivr URL only after the window load event. The script carries a
 *     subresource-integrity hash and anonymous CORS. When WebGL is missing, the
 *     script fails, or the Globe global is missing, the card's
 *     "Interactive 3D Atlas" label is shown instead. Returns the globe instance
 *     once ready (null before then or when unsupported), so diagnostics and
 *     browser checks can read its camera and controls.
 *
 *   GaltMaps.initFlat(element) -> flatState | null
 *     Idempotent. Turns the card's inline SVG world map into a positioned
 *     marker layer and renders the current points. Markers are created only
 *     here, in the browser: without JavaScript the card shows the bare land
 *     outline from the page's SVG path.
 *
 *   GaltMaps.project(lat, lng) -> {x, y} | null
 *     Equirectangular projection into percentages of the flat map's 16:9 card.
 *     The inline SVG uses viewBox "0 -11.25 360 202.5": x = 0 at 180°W and
 *     x = 100 at 180°E; y = 0 at the card's top edge, with 11.25° of empty
 *     ocean above and below the poles so the whole world stays visible without
 *     cropping or distortion.
 *
 *   GaltMaps.place(point) -> Element | null
 *     Adds or updates one flat-map marker at its latitude/longitude. A point is
 *     {id, kind: "city" | "event", lat, lng, label, href, count}. Cities render
 *     as chips with a pulsing dot and the city name only; the dot grows with
 *     the square root of count, capped. Events render as gold pills with the
 *     Event title and ignore count.
 *
 *   GaltMaps.remove(id)
 *     Removes the flat-map marker with that id.
 *
 *   GaltMaps.setPoints(points)
 *     Replaces the city and Event points on both the globe and the flat map,
 *     keyed by id. A point is {id, kind: "city" | "event", lat, lng, label,
 *     href, count}. Calls made before a map initialises are kept and applied
 *     on init.
 *
 *   GaltMaps.setArcs(arcs)
 *     Replaces the arcs. An arc is {start-lat, start-lng, end-lat, end-lng};
 *     camelCase keys are accepted too. Calls are kept until init like points.
 *
 * The page carries the points and arcs as Datastar signals and calls the
 * helper from data-effect expressions. The helper never invents a marker:
 * the server sends only real city/country counts and real Events.
 */
(function () {
  "use strict";

  var GLOBE_URL = "https://cdn.jsdelivr.net/npm/globe.gl@2.46.2/dist/globe.gl.min.js";
  var GLOBE_INTEGRITY = "sha384-1uolMBZ25k3zJcNwCLEv49+L+m2dZudqAzsoSAJfQTzDCSBxJzrMuZ2dkp/5JKiT";
  var GOLD = "#f5c242";
  var CHAMPAGNE = "#ffe2a6";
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
    "bg-canvas-base/90 px-2 py-0.5 font-label-sm text-label-sm text-text-primary";
  var EVENT_MARKER_CLASSES =
    "absolute z-10 inline-flex items-center gap-1 whitespace-nowrap rounded-full " +
    "bg-secondary px-2.5 py-1 font-label-sm text-label-sm uppercase text-on-secondary shadow-lg " +
    "pointer-events-auto focus-visible:outline-none focus-visible:ring-2 " +
    "focus-visible:ring-primary";
  var EVENT_ICON_CLASSES = "material-symbols-outlined text-sm";
  var MARKER_LAYER_CLASSES = "pointer-events-none absolute inset-0";
  var CITY_DOT_BASE_PX = 12;
  var CITY_DOT_MAX_PX = 28;
  var GLOBE_CITY_RADIUS_MAX = 2.4;

  var state = {
    element: null,
    fallback: null,
    globe: null,
    points: [],
    arcs: [],
    initialViewApplied: false,
    resizeObserver: null,
    status: "idle"
  };

  var flatState = {
    element: null,
    layer: null,
    markers: Object.create(null),
    ready: false
  };

  function number(value) {
    var n = typeof value === "number" ? value : parseFloat(value);
    return isFinite(n) ? n : null;
  }

  function escapeHtml(value) {
    return String(value == null ? "" : value).replace(/[&<>"']/g, function (character) {
      return {
        "&": "&amp;",
        "<": "&lt;",
        ">": "&gt;",
        '"': "&quot;",
        "'": "&#39;"
      }[character];
    });
  }

  function cityDotSize(count) {
    var users = Math.max(1, number(count) || 1);
    return Math.min(CITY_DOT_MAX_PX, Math.round(CITY_DOT_BASE_PX * Math.sqrt(users)));
  }

  function cityPointRadius(count) {
    return Math.min(GLOBE_CITY_RADIUS_MAX, Math.sqrt(Math.max(1, number(count) || 1)));
  }

  function hasWebGL() {
    try {
      var canvas = document.createElement("canvas");
      return !!(
        window.WebGLRenderingContext &&
        (canvas.getContext("webgl") || canvas.getContext("experimental-webgl"))
      );
    } catch (error) {
      return false;
    }
  }

  function afterWindowLoad(callback) {
    if (document.readyState === "complete") {
      callback();
    } else {
      window.addEventListener("load", callback, { once: true });
    }
  }

  function fallbackElement(element) {
    if (state.fallback && state.fallback.isConnected) return state.fallback;
    var existing = element.querySelector("[data-globe-fallback]");
    if (existing) return existing;
    var created = document.createElement("div");
    created.setAttribute("data-globe-fallback", "true");
    created.className = "pointer-events-none absolute inset-0 flex items-center justify-center opacity-0";
    created.style.opacity = "0";
    created.style.display = "none";
    var label = document.createElement("span");
    label.className = "font-label-sm text-label-sm uppercase tracking-widest text-text-muted";
    label.textContent = "Interactive 3D Atlas";
    created.appendChild(label);
    element.appendChild(created);
    return created;
  }

  function showFallback() {
    var fallback = fallbackElement(state.element);
    state.fallback = fallback;
    fallback.classList.remove("opacity-0");
    fallback.classList.add("opacity-100");
    fallback.style.display = "flex";
    fallback.style.opacity = "1";
  }

  function hideFallback() {
    var fallback = fallbackElement(state.element);
    state.fallback = fallback;
    fallback.classList.remove("opacity-100");
    fallback.classList.add("opacity-0");
    fallback.style.opacity = "0";
    fallback.style.display = "none";
  }

  function fail() {
    state.status = "failed";
    state.globe = null;
    showFallback();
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
      result.push({ startLat: startLat, startLng: startLng, endLat: endLat, endLng: endLng });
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
      /* Nudge the pill off the city dot, as in the design; flip below the
         coordinate when there is no room above it. */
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

    /* Keep city names inside the card near its eastern edge. */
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
    state.points.forEach(function (point) {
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

  function applyPoints() {
    if (state.globe) {
      state.globe.pointsData(state.points);
      if (!state.initialViewApplied && state.points.length) {
        state.globe.pointOfView(
          { lat: state.points[0].lat, lng: state.points[0].lng, altitude: 1.8 },
          0
        );
        state.initialViewApplied = true;
      }
    }
    applyFlatPoints();
  }

  function applyArcs() {
    if (state.globe) {
      state.globe.arcsData(state.arcs);
    }
  }

  function prefersReducedMotion() {
    return !!(
      window.matchMedia &&
      window.matchMedia("(prefers-reduced-motion: reduce)").matches
    );
  }

  function darkMaterial(globe) {
    var material = globe.globeMaterial();
    if (!material) return;
    if (material.color) material.color.set("#0e0e11");
    if (material.emissive) {
      material.emissive.set("#050506");
      material.emissiveIntensity = 1;
    }
    if (material.specular) material.specular.set("#3a3327");
    material.shininess = 8;
  }

  function createGlobe() {
    var globe = new window.Globe(state.element);
    var element = state.element;

    globe
      .width(element.clientWidth)
      .height(element.clientHeight)
      .backgroundColor("rgba(0,0,0,0)")
      .showAtmosphere(true)
      .atmosphereColor(GOLD)
      .atmosphereAltitude(0.12)
      .showGraticules(false)
      .pointLat("lat")
      .pointLng("lng")
      .pointAltitude(function (point) {
        return point.kind === "event" ? 0.07 : 0.05;
      })
      .pointRadius(function (point) {
        return point.kind === "event" ? 0.75 : cityPointRadius(point.count);
      })
      .pointColor(function (point) {
        return point.kind === "event" ? GOLD : CHAMPAGNE;
      })
      .pointLabel(function (point) {
        return escapeHtml(point.label);
      })
      .onPointClick(function (point) {
        if (point && point.href) window.location.assign(point.href);
      })
      .arcStartLat("startLat")
      .arcStartLng("startLng")
      .arcEndLat("endLat")
      .arcEndLng("endLng")
      .arcColor([GOLD, GOLD])
      .arcAltitude(0.2)
      .arcStroke(0.5)
      .arcDashLength(0.35)
      .arcDashGap(0.15)
      .arcDashAnimateTime(4000)
      .pointsTransitionDuration(0);

    darkMaterial(globe);

    var controls = globe.controls();
    controls.enableZoom = false;
    controls.autoRotate = !prefersReducedMotion();
    controls.autoRotateSpeed = 0.18;
    globe.pointOfView({ lat: 20, lng: 0, altitude: 1.8 });

    state.globe = globe;
    state.status = "ready";
    if (window.ResizeObserver) {
      if (state.resizeObserver) state.resizeObserver.disconnect();
      state.resizeObserver = new ResizeObserver(function () {
        var width = element.clientWidth;
        var height = element.clientHeight;
        if (width && height) globe.width(width).height(height);
      });
      state.resizeObserver.observe(element);
    }
    hideFallback();
    applyPoints();
    applyArcs();
    return globe;
  }

  function loadGlobe() {
    if (state.status === "loading" || state.status === "ready" || state.status === "failed") return;
    if (!hasWebGL()) {
      fail();
      return;
    }
    state.status = "loading";
    var script = document.createElement("script");
    script.src = GLOBE_URL;
    script.integrity = GLOBE_INTEGRITY;
    script.crossOrigin = "anonymous";
    script.async = true;
    script.onload = function () {
      if (typeof window.Globe !== "function") {
        fail();
        return;
      }
      try {
        createGlobe();
      } catch (error) {
        fail();
      }
    };
    script.onerror = fail;
    document.head.appendChild(script);
  }

  function initGlobe(element) {
    if (typeof element === "string") {
      element = document.getElementById(element);
    }
    if (!element) return state.globe;
    if (state.element !== element) {
      if (state.resizeObserver) {
        state.resizeObserver.disconnect();
        state.resizeObserver = null;
      }
      state.element = element;
      state.fallback = null;
      state.globe = null;
      state.points = state.points || [];
      state.arcs = state.arcs || [];
      state.initialViewApplied = false;
      state.status = "idle";
    }
    state.fallback = fallbackElement(element);
    if (state.status === "ready") return state.globe;
    if (state.status === "failed" || state.status === "loading" || state.status === "waiting") {
      return state.globe;
    }
    state.status = "waiting";
    afterWindowLoad(loadGlobe);
    return state.globe;
  }

  function setPoints(points) {
    state.points = normalizePoints(points);
    applyPoints();
  }

  function setArcs(arcs) {
    state.arcs = normalizeArcs(arcs);
    applyArcs();
  }

  window.GaltMaps = {
    initGlobe: initGlobe,
    initFlat: initFlat,
    place: place,
    remove: remove,
    project: project,
    setPoints: setPoints,
    setArcs: setArcs
  };
})();
