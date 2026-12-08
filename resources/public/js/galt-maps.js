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
 *   GaltMaps.setPoints(points)
 *     Replaces the city and Event points, keyed by id. A point is
 *     {id, kind: "city" | "event", lat, lng, label, href}. Calls made before the
 *     library finishes loading are kept and applied on init.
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
        href: point.href == null ? "" : String(point.href)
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
        return point.kind === "event" ? 0.75 : 1.0;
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
    setPoints: setPoints,
    setArcs: setArcs
  };
})();
