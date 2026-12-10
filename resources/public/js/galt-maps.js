/*
 * window.GaltMaps — plain browser helper shared by the GALT landing page maps
 * and the Connect globe. No build step: the page loads this file directly.
 *
 * Public API
 * ----------
 *   GaltMaps.initGlobe(element) -> Globe | null
 *     Idempotent landing globe initialiser. Checks WebGL, then loads globe.gl
 *     2.46.2 from the pinned jsdelivr URL only after the window load event. The
 *     script carries a subresource-integrity hash and anonymous CORS. When
 *     WebGL is missing, the script fails, or the Globe global is missing, the
 *     card's "Interactive 3D Atlas" label is shown instead.
 *
 *   GaltMaps.initFlat(element) -> flatState | null
 *     Idempotent. Turns the card's inline SVG world map into a positioned
 *     marker layer and renders the current points. Markers are created only
 *     here, in the browser: without JavaScript the card shows the bare land
 *     outline from the page's SVG path.
 *
 *   GaltMaps.project(lat, lng) -> {x, y} | null
 *     Equirectangular projection into percentages of the flat map's 16:9 card.
 *
 *   GaltMaps.place(point) -> Element | null
 *   GaltMaps.remove(id)
 *     Add, update or remove one flat-map marker.
 *
 *   GaltMaps.setPoints(points)
 *     Replaces the city and Event points on both the landing globe and the flat
 *     map, keyed by id.
 *
 *   GaltMaps.setArcs(arcs)
 *     Replaces the landing arcs.
 *
 *   GaltMaps.initConnectGlobe(element) -> Globe | null
 *     Idempotent Connect globe initialiser. Creates the globe once per page and
 *     ignores later calls. Markers are HTML buttons in globe.gl's HTML-elements
 *     layer. A failed WebGL check hides the globe option instead.
 *
 *   GaltMaps.showConnectGlobe()
 *     Called by the Connect view toggle; initialises the globe after the view
 *     becomes visible and resizes it to its container.
 *
 *   GaltMaps.setConnectPoints(element-or-id)
 *     Reads the JSON points from the element's data-points attribute and updates
 *     the globe. Datastar calls it from data-effect after every results refresh;
 *     the globe itself is never recreated.
 *
 * The page carries the landing points and arcs as Datastar signals and calls
 * the helper from data-effect expressions. The helper never invents a marker:
 * the server sends only real city/country counts and real Hits.
 */
(function () {
  "use strict";

  var GLOBE_URL = "https://cdn.jsdelivr.net/npm/globe.gl@2.46.2/dist/globe.gl.min.js";
  var GLOBE_INTEGRITY = "sha384-1uolMBZ25k3zJcNwCLEv49+L+m2dZudqAzsoSAJfQTzDCSBxJzrMuZ2dkp/5JKiT";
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
  var CONNECT_MARKER_CLASSES =
    "connect-globe-marker pointer-events-auto border-0 cursor-pointer " +
    "font-label text-label-sm leading-none flex items-center justify-center " +
    "focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-primary";
  var CONNECT_PIN_CLASSES = "connect-globe-marker--pin";
  var CONNECT_CARD_ROW_CLASSES =
    "connect-globe-card-row flex items-center gap-2 rounded-lg p-1 " +
    "hover:bg-surface-container focus-visible:outline-none focus-visible:ring-2 " +
    "focus-visible:ring-primary";
  var CITY_DOT_BASE_PX = 12;
  var CITY_DOT_MAX_PX = 28;
  var GLOBE_CITY_RADIUS_MAX = 2.4;
  var CONNECT_MIN_ALTITUDE = 0.12;

  var THEMES = {
    dark: {
      surface: "#1b2430",
      emissive: "#141b24",
      atmosphere: "#38bdf8",
      event: "#f5c242",
      group: "#38bdf8",
      user: "#ffe2a6",
      tooltipBg: "#141b24",
      tooltipBorder: "#3b4a5e",
      tooltipText: "#eef2f7"
    },
    light: {
      surface: "#d4e0ec",
      emissive: "#e6eef6",
      atmosphere: "#0284c7",
      event: "#d97706",
      group: "#0284c7",
      user: "#b45309",
      tooltipBg: "#ffffff",
      tooltipBorder: "#cbd8e6",
      tooltipText: "#0f172a"
    }
  };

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

  var connectState = {
    element: null,
    globe: null,
    points: [],
    status: "idle",
    resizeObserver: null,
    clusterAltitude: null,
    clusterFrame: null,
    cameraListener: false
  };

  var scriptState = {
    status: "idle",
    waiting: []
  };

  var themeObserver = null;
  var motionQuery = null;
  var connectDataObserver = null;
  var connectDataRaw = null;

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

  function prefersReducedMotion() {
    return !!(
      window.matchMedia &&
      window.matchMedia("(prefers-reduced-motion: reduce)").matches
    );
  }

  function themeName() {
    return document.documentElement.classList.contains("light") ? "light" : "dark";
  }

  function theme() {
    return THEMES[themeName()];
  }

  function pinColour(type) {
    var colours = theme();
    if (type === "event") return colours.event;
    if (type === "group") return colours.group;
    return colours.user;
  }

  function markerTextColour(type) {
    if (themeName() === "light" && type === "user") return "#ffffff";
    return "#141b24";
  }

  function gateGlobeOptions() {
    var supported = hasWebGL();
    var options = document.querySelectorAll("[data-globe-option]");
    Array.prototype.forEach.call(options, function (option) {
      if (supported) {
        option.classList.remove("hidden");
        option.removeAttribute("aria-hidden");
        option.removeAttribute("disabled");
      } else {
        option.classList.add("hidden");
        option.setAttribute("aria-hidden", "true");
        option.setAttribute("disabled", "disabled");
      }
    });
  }

  function attachThemeObserver() {
    if (themeObserver || !window.MutationObserver) return;
    themeObserver = new MutationObserver(function () {
      applyThemes();
    });
    themeObserver.observe(document.documentElement, {
      attributes: true,
      attributeFilter: ["class"]
    });
  }

  function attachMotionListener() {
    if (motionQuery || !window.matchMedia) return;
    motionQuery = window.matchMedia("(prefers-reduced-motion: reduce)");
    var onChange = function () {
      applyMotionPreference();
    };
    if (motionQuery.addEventListener) motionQuery.addEventListener("change", onChange);
    else if (motionQuery.addListener) motionQuery.addListener(onChange);
  }

  function applyMotionPreference() {
    var reduced = prefersReducedMotion();
    if (state.globe) state.globe.controls().autoRotate = !reduced;
    if (connectState.globe) connectState.globe.controls().autoRotate = !reduced;
  }

  function applyThemes() {
    if (state.globe) applyLandingTheme();
    if (connectState.globe) {
      applyConnectTheme(connectState.globe);
      renderConnectClusters();
    }
  }

  function loadGlobeScript(callback) {
    if (scriptState.status === "ready") {
      callback();
      return;
    }
    if (scriptState.status === "failed") return;
    scriptState.waiting.push(callback);
    if (scriptState.status === "loading") return;
    if (!hasWebGL()) {
      scriptState.status = "failed";
      scriptState.waiting = [];
      return;
    }
    scriptState.status = "loading";
    var script = document.createElement("script");
    script.src = GLOBE_URL;
    script.integrity = GLOBE_INTEGRITY;
    script.crossOrigin = "anonymous";
    script.async = true;
    script.onload = function () {
      if (typeof window.Globe !== "function") {
        scriptState.status = "failed";
        scriptState.waiting = [];
        return;
      }
      scriptState.status = "ready";
      var callbacks = scriptState.waiting;
      scriptState.waiting = [];
      callbacks.forEach(function (ready) {
        try {
          ready();
        } catch (error) {
          /* one broken map must not stop the other callbacks */
        }
      });
    };
    script.onerror = function () {
      scriptState.status = "failed";
      scriptState.waiting = [];
    };
    document.head.appendChild(script);
  }

  /* ---------------------------------------------------------------------- *
   * Landing globe
   * ---------------------------------------------------------------------- */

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
    label.className = "font-label text-label-sm uppercase tracking-widest text-text-muted";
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

  function landingTooltip(point) {
    var colours = theme();
    return '<div style="padding:4px 8px;background:' + colours.tooltipBg +
      ";border:1px solid " + colours.tooltipBorder +
      ";border-radius:6px;font-family:monospace;font-size:12px;color:" +
      colours.tooltipText + '">' + escapeHtml(point.label) + "</div>";
  }

  function applyLandingTheme() {
    var globe = state.globe;
    if (!globe) return;
    var colours = theme();
    var material = globe.globeMaterial();
    if (material) {
      if (material.color) material.color.set(colours.surface);
      if (material.emissive) {
        material.emissive.set(colours.emissive);
        material.emissiveIntensity = 1;
      }
    }
    globe.atmosphereColor(colours.atmosphere);
    globe.pointColor(function () {
      return theme().event;
    });
    globe.arcColor(function () {
      return [theme().event, theme().user];
    });
    globe.pointLabel(landingTooltip);
    globe.pointsData(state.points);
    globe.arcsData(state.arcs);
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

  function createLandingGlobe() {
    var globe = new window.Globe(state.element);
    var element = state.element;

    globe
      .width(element.clientWidth || 640)
      .height(element.clientHeight || 320)
      .backgroundColor("rgba(0,0,0,0)")
      .showAtmosphere(true)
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
      .arcStartLat("startLat")
      .arcStartLng("startLng")
      .arcEndLat("endLat")
      .arcEndLng("endLng")
      .arcAltitude(0.2)
      .arcStroke(0.5)
      .arcDashLength(0.35)
      .arcDashGap(0.15)
      .arcDashAnimateTime(4000)
      .pointsTransitionDuration(0);

    var controls = globe.controls();
    controls.enableZoom = false;
    controls.autoRotate = !prefersReducedMotion();
    controls.autoRotateSpeed = 0.18;
    globe.pointOfView({ lat: 20, lng: 0, altitude: 1.8 });

    state.globe = globe;
    state.status = "ready";
    applyLandingTheme(globe);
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

  function initGlobe(element) {
    if (typeof element === "string") element = document.getElementById(element);
    if (!element) return state.globe;
    if (state.element !== element) {
      if (state.resizeObserver) {
        state.resizeObserver.disconnect();
        state.resizeObserver = null;
      }
      state.element = element;
      state.fallback = null;
      state.globe = null;
      state.initialViewApplied = false;
      state.status = "idle";
    }
    state.fallback = fallbackElement(element);
    attachThemeObserver();
    attachMotionListener();
    if (state.status === "ready") return state.globe;
    if (state.status === "failed" || state.status === "loading" || state.status === "waiting") {
      return state.globe;
    }
    state.status = "waiting";
    afterWindowLoad(function () {
      if (scriptState.status === "failed" || !hasWebGL()) {
        fail();
        return;
      }
      state.status = "loading";
      loadGlobeScript(function () {
        if (typeof window.Globe !== "function") {
          fail();
          return;
        }
        try {
          createLandingGlobe();
        } catch (error) {
          fail();
        }
      });
    });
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

  /* ---------------------------------------------------------------------- *
   * Connect globe
   * ---------------------------------------------------------------------- */

  function normalizeConnectPoints(points) {
    if (!Array.isArray(points)) return [];
    return points.reduce(function (result, point) {
      if (!point) return result;
      var lat = number(point.lat);
      var lng = number(point.lng);
      if (lat === null || lng === null) return result;
      result.push({
        id: point.id == null ? lat + ":" + lng + ":" + (point.title || "") : String(point.id),
        type: point.type === "event" || point.type === "group" ? point.type : "user",
        lat: lat,
        lng: lng,
        title: point.title == null ? "" : String(point.title),
        location: point.location == null ? "" : String(point.location),
        badge: point.badge == null ? "" : String(point.badge),
        date: point.date == null ? "" : String(point.date),
        size: point.size == null ? "" : String(point.size),
        href: point.href == null ? "" : String(point.href),
        image: point.image == null ? "" : String(point.image)
      });
      return result;
    }, []);
  }

  function connectElement(id) {
    return typeof document.getElementById === "function"
      ? document.getElementById(id)
      : null;
  }

  function connectCard() {
    return connectElement("connect-globe-card");
  }

  function hideConnectCard() {
    var card = connectCard();
    if (card) card.classList.add("hidden");
  }

  function markerIcon(type) {
    if (type === "event") return "event";
    if (type === "group") return "groups";
    return "person";
  }

  function pointAccessibleName(point) {
    var text = point.badge || point.type;
    text += ": " + point.title;
    if (point.location) text += " — " + point.location;
    return text;
  }

  function clusterAccessibleName(cluster) {
    if (cluster.count === 1) return pointAccessibleName(cluster.points[0]);
    var first = cluster.points[0];
    return String(cluster.count) + " Hits" +
      (first && first.location ? " near " + first.location : "");
  }

  function setMarkerColour(button, type) {
    var colours = theme();
    button.style.backgroundColor = type ? pinColour(type) : colours.event;
    button.style.color = type ? markerTextColour(type) : markerTextColour("event");
    button.style.boxShadow = "0 0 0 2px " + colours.surface;
  }

  function createConnectMarker(cluster) {
    var button = document.createElement("button");
    button.type = "button";
    button.className =
      CONNECT_MARKER_CLASSES + (cluster.count > 1 ? " " + CONNECT_PIN_CLASSES : "");
    button.setAttribute("data-count", String(cluster.count));
    if (cluster.count === 1) button.setAttribute("data-type", cluster.points[0].type);

    var accessible = document.createElement("span");
    accessible.className = "sr-only";
    accessible.textContent = clusterAccessibleName(cluster);
    button.appendChild(accessible);

    if (cluster.count > 1) {
      var count = document.createElement("span");
      count.setAttribute("aria-hidden", "true");
      count.textContent = String(cluster.count);
      button.appendChild(count);
      setMarkerColour(button, null);
    } else {
      setMarkerColour(button, cluster.points[0].type);
    }

    button.addEventListener("click", function (event) {
      if (event) {
        event.preventDefault();
        event.stopPropagation();
      }
      onClusterClick(cluster);
    });
    return button;
  }

  function sameLocation(points) {
    if (!points.length) return true;
    var first = points[0];
    return points.every(function (point) {
      return Math.abs(point.lat - first.lat) < 0.000001 &&
        Math.abs(point.lng - first.lng) < 0.000001;
    });
  }

  function closestZoom() {
    if (!connectState.globe) return true;
    var altitude = connectState.globe.pointOfView().altitude;
    return altitude <= CONNECT_MIN_ALTITUDE;
  }

  function zoomToCluster(cluster) {
    hideConnectCard();
    var altitude = window.GaltGlobeCluster
      ? window.GaltGlobeCluster.fitAltitude(cluster.points)
      : 0.2;
    connectState.globe.pointOfView(
      { lat: cluster.lat, lng: cluster.lng, altitude: altitude },
      800
    );
  }

  function onClusterClick(cluster) {
    if (!connectState.globe) return;
    if (cluster.count === 1) {
      showConnectCard(cluster.points[0]);
      return;
    }
    var fit = window.GaltGlobeCluster
      ? window.GaltGlobeCluster.fitAltitude(cluster.points)
      : 0.2;
    if (sameLocation(cluster.points) || closestZoom() || fit <= CONNECT_MIN_ALTITUDE) {
      showConnectCardList(cluster);
      return;
    }
    zoomToCluster(cluster);
  }

  function setCardPicture(point) {
    var image = connectElement("connect-globe-card-img");
    var icon = connectElement("connect-globe-card-icon");
    if (!image || !icon) return;
    if (point.image) {
      image.src = point.image;
      image.alt = point.title;
      image.classList.remove("hidden");
      icon.classList.add("hidden");
    } else {
      image.removeAttribute("src");
      image.alt = "";
      image.classList.add("hidden");
      icon.classList.remove("hidden");
      icon.textContent = markerIcon(point.type);
    }
  }

  function showConnectCard(point) {
    var card = connectCard();
    if (!card) return;
    var link = connectElement("connect-globe-card-link");
    var list = connectElement("connect-globe-card-list");
    var meta = connectElement("connect-globe-card-meta");
    var title = connectElement("connect-globe-card-title");
    var sub = connectElement("connect-globe-card-sub");
    if (!link || !list || !meta || !title || !sub) return;

    link.href = point.href || "#";
    setCardPicture(point);
    meta.textContent = point.badge + (point.location ? " • " + point.location : "");
    title.textContent = point.title;
    sub.textContent = [point.date, point.size].filter(Boolean).join(" • ");
    link.classList.remove("hidden");
    list.classList.add("hidden");
    card.classList.remove("hidden");
  }

  function connectCardRow(point) {
    var row = document.createElement("a");
    row.href = point.href || "#";
    row.className = CONNECT_CARD_ROW_CLASSES;

    var picture = document.createElement("span");
    picture.className =
      "w-8 h-8 rounded overflow-hidden border border-border-gold bg-surface-container " +
      "flex items-center justify-center shrink-0";
    if (point.image) {
      var image = document.createElement("img");
      image.src = point.image;
      image.alt = "";
      image.className = "w-full h-full object-cover";
      picture.appendChild(image);
    } else {
      var icon = document.createElement("span");
      icon.className = "material-symbols-outlined text-[16px] text-text-muted";
      icon.setAttribute("aria-hidden", "true");
      icon.textContent = markerIcon(point.type);
      picture.appendChild(icon);
    }

    var text = document.createElement("span");
    text.className = "min-w-0 flex-1";
    var name = document.createElement("span");
    name.className = "block font-body text-body-sm text-text-primary truncate";
    name.textContent = point.title;
    var meta = document.createElement("span");
    meta.className = "block font-label text-label-xs text-on-surface-variant truncate";
    meta.textContent = [point.location, point.date].filter(Boolean).join(" • ");
    text.appendChild(name);
    text.appendChild(meta);

    row.appendChild(picture);
    row.appendChild(text);
    return row;
  }

  function showConnectCardList(cluster) {
    var card = connectCard();
    if (!card) return;
    var link = connectElement("connect-globe-card-link");
    var list = connectElement("connect-globe-card-list");
    var heading = connectElement("connect-globe-card-list-heading");
    var rows = connectElement("connect-globe-card-list-rows");
    if (!link || !list || !heading || !rows) return;

    var first = cluster.points[0];
    heading.textContent = cluster.count + " Hits" +
      (first && first.location ? " • " + first.location : "");
    while (rows.firstChild) rows.removeChild(rows.firstChild);
    cluster.points.forEach(function (point) {
      rows.appendChild(connectCardRow(point));
    });
    link.classList.add("hidden");
    list.classList.remove("hidden");
    card.classList.remove("hidden");
  }

  function renderConnectClusters() {
    if (!connectState.globe || !window.GaltGlobeCluster) return;
    var view = connectState.globe.pointOfView();
    var altitude = view && number(view.altitude) !== null
      ? view.altitude
      : connectState.clusterAltitude || 2.1;
    var clusters = window.GaltGlobeCluster.cluster(connectState.points, altitude);
    clusters.forEach(function (cluster) {
      cluster.element = createConnectMarker(cluster);
    });
    connectState.clusters = clusters;
    connectState.clusterAltitude = altitude;
    connectState.globe.htmlElementsData(clusters);
  }

  function scheduleConnectRecluster() {
    if (connectState.clusterFrame) return;
    var schedule = window.requestAnimationFrame || function (callback) {
      return window.setTimeout(callback, 16);
    };
    connectState.clusterFrame = schedule(function () {
      connectState.clusterFrame = null;
      renderConnectClusters();
    });
  }

  function watchConnectCamera() {
    if (!connectState.globe || connectState.cameraListener) return;
    connectState.cameraListener = true;
    connectState.globe.controls().addEventListener("change", function () {
      if (!connectState.globe) return;
      var view = connectState.globe.pointOfView();
      var altitude = view && number(view.altitude);
      if (altitude === null) return;
      if (Math.abs(altitude - (connectState.clusterAltitude || altitude)) > 0.08) {
        scheduleConnectRecluster();
      }
    });
  }

  function resizeConnectGlobe() {
    if (!connectState.globe || !connectState.element) return;
    var width = connectState.element.clientWidth;
    var height = connectState.element.clientHeight;
    if (width && height) {
      connectState.globe.width(width).height(height);
    }
  }

  function applyConnectTheme(globe) {
    if (!globe) return;
    var colours = theme();
    var material = globe.globeMaterial();
    if (material) {
      if (material.color) material.color.set(colours.surface);
      if (material.emissive) {
        material.emissive.set(colours.emissive);
        material.emissiveIntensity = 1;
      }
    }
    globe.atmosphereColor(colours.atmosphere);
  }

  function createConnectGlobe() {
    var element = connectState.element;
    var globe = new window.Globe(element);
    globe
      .width(element.clientWidth || 640)
      .height(element.clientHeight || 460)
      .backgroundColor("rgba(0,0,0,0)")
      .showGraticules(true)
      .showAtmosphere(true)
      .atmosphereAltitude(0.14)
      .htmlLat("lat")
      .htmlLng("lng")
      .htmlAltitude(function () {
        return 0.06;
      })
      .htmlElement(function (cluster) {
        return cluster.element;
      })
      .htmlTransitionDuration(0)
      .htmlElementsData([]);

    var controls = globe.controls();
    controls.autoRotate = !prefersReducedMotion();
    controls.autoRotateSpeed = 0.35;
    controls.enableZoom = true;
    if ("minAltitude" in controls) controls.minAltitude = 0.05;
    if ("maxAltitude" in controls) controls.maxAltitude = 2.5;
    globe.pointOfView({ lat: 30, lng: -20, altitude: 2.1 });

    connectState.globe = globe;
    connectState.status = "ready";
    connectState.clusterAltitude = 2.1;
    applyConnectTheme(globe);
    if (window.ResizeObserver) {
      if (connectState.resizeObserver) connectState.resizeObserver.disconnect();
      connectState.resizeObserver = new ResizeObserver(function () {
        resizeConnectGlobe();
      });
      connectState.resizeObserver.observe(element);
    }
    watchConnectCamera();
    renderConnectClusters();
    return globe;
  }

  function initConnectGlobe(element) {
    if (typeof element === "string") element = document.getElementById(element);
    if (!element) return connectState.globe;
    var dataElement = connectElement("connect-globe-data");
    if (dataElement) setConnectPoints(dataElement);
    if (connectState.element !== element) {
      if (connectState.resizeObserver) {
        connectState.resizeObserver.disconnect();
        connectState.resizeObserver = null;
      }
      connectState.element = element;
      connectState.globe = null;
      connectState.clusters = null;
      connectState.status = "idle";
      connectState.cameraListener = false;
    }
    attachThemeObserver();
    attachMotionListener();
    if (connectState.status === "ready") return connectState.globe;
    if (connectState.status === "failed" || connectState.status === "loading" ||
        connectState.status === "waiting") {
      return connectState.globe;
    }
    connectState.status = "waiting";
    afterWindowLoad(function () {
      if (scriptState.status === "failed" || !hasWebGL()) {
        connectState.status = "failed";
        return;
      }
      connectState.status = "loading";
      loadGlobeScript(function () {
        if (typeof window.Globe !== "function") {
          connectState.status = "failed";
          return;
        }
        try {
          createConnectGlobe();
        } catch (error) {
          connectState.status = "failed";
        }
      });
    });
    return connectState.globe;
  }

  function showConnectGlobe() {
    var element = connectElement("connect-globe-canvas");
    initConnectGlobe(element);
    var frame = window.requestAnimationFrame || function (callback) {
      return window.setTimeout(callback, 16);
    };
    frame(function () {
      frame(function () {
        resizeConnectGlobe();
        renderConnectClusters();
      });
    });
  }

  function watchConnectData() {
    if (connectDataObserver || !window.MutationObserver) return;
    var root = document.getElementById("connect") || document.body;
    if (!root) return;
    connectDataObserver = new MutationObserver(function () {
      var element = connectElement("connect-globe-data");
      if (!element) return;
      if ((element.getAttribute("data-points") || "[]") !== connectDataRaw) {
        readConnectPoints(element);
      }
    });
    connectDataObserver.observe(root, {
      subtree: true,
      childList: true,
      attributes: true,
      attributeFilter: ["data-points"]
    });
  }

  function readConnectPoints(element) {
    var raw = element.getAttribute("data-points") || "[]";
    if (raw === connectDataRaw) return;
    connectDataRaw = raw;
    var points = [];
    try {
      points = JSON.parse(raw);
    } catch (error) {
      points = [];
    }
    connectState.points = normalizeConnectPoints(points);
    hideConnectCard();
    if (connectState.globe) renderConnectClusters();
  }

  function setConnectPoints(source) {
    var element = source;
    if (typeof source === "string") element = document.getElementById(source);
    if (!element && typeof document !== "undefined") {
      element = connectElement("connect-globe-data");
    }
    if (!element) return;
    watchConnectData();
    readConnectPoints(element);
  }

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", gateGlobeOptions);
  } else {
    gateGlobeOptions();
  }

  window.GaltMaps = {
    initGlobe: initGlobe,
    initFlat: initFlat,
    place: place,
    remove: remove,
    project: project,
    setPoints: setPoints,
    setArcs: setArcs,
    initConnectGlobe: initConnectGlobe,
    showConnectGlobe: showConnectGlobe,
    setConnectPoints: setConnectPoints
  };
})();
