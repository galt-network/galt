/*
 * Connect globe: the 3D view of the Connect page. Builds on window.GaltGlobe
 * (galt-globe.js), which owns loading globe.gl, the WebGL check, themes, motion
 * preferences, resizing and teardown.
 *
 *   GaltConnectGlobe.init(element)      mount the globe into `element`
 *   GaltConnectGlobe.show()             mount, then fit the globe now that it is visible
 *   GaltConnectGlobe.setPoints(source)  read the Hits from `source` (a #connect-globe-data
 *                                       element carrying them as JSON in data-points) and
 *                                       keep following its changes
 *   GaltConnectGlobe.setAutoRotate(on)  enable or disable globe auto-rotation
 *   GaltConnectGlobe.syncUrl(signals)   sync active view & filters to the URL query string
 *
 * Markers are HTML elements in globe.gl's HTML-elements layer, clustered by
 * GaltGlobeCluster: single Hits render an SVG map pin with a compact card above
 * it; multi-Hit clusters render a count pill that zooms in or switches to List
 * view filtered by that location. Without WebGL or globe.gl the view keeps its
 * fallback text. The globe only draws the Hits the server sends; it never invents
 * a marker.
 */
(function () {
  "use strict";

  var Globe = window.GaltGlobe;
  var number = Globe.number;
  var theme = Globe.theme;
  var pinColour = Globe.pinColour;

  var SVG_NS = "http://www.w3.org/2000/svg";
  var CONNECT_MIN_ALTITUDE = 0.12;

  var state = {
    handle: null,
    globe: null,
    points: [],
    clusters: null,
    clusterAltitude: null,
    clusterFrame: null,
    cameraListener: false,
    autoRotate: true
  };

  var dataObserver = null;
  var dataRaw = null;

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

  function createSvgPin(fillColour, strokeColour) {
    var svg = document.createElementNS(SVG_NS, "svg");
    svg.setAttribute("width", "16");
    svg.setAttribute("height", "20");
    svg.setAttribute("viewBox", "0 0 16 20");
    svg.setAttribute("aria-hidden", "true");
    svg.setAttribute("class", "-mt-px shrink-0 drop-shadow");
    var path = document.createElementNS(SVG_NS, "path");
    path.setAttribute(
      "d",
      "M8 0C3.58 0 0 3.58 0 8c0 5.5 8 12 8 12s8-6.5 8-12c0-4.42-3.58-8-8-8zm0 11a3 3 0 1 1 0-6 3 3 0 0 1 0 6z"
    );
    path.setAttribute("fill", fillColour);
    path.setAttribute("stroke", strokeColour);
    path.setAttribute("stroke-width", "1.5");
    svg.appendChild(path);
    return svg;
  }

  function createCompactCard(point, borderColour) {
    var card = document.createElement("a");
    card.href = point.href || "#";
    card.setAttribute("aria-label", pointAccessibleName(point));
    card.className =
      "connect-globe-card pointer-events-auto flex items-center gap-1.5 p-1 pr-2 " +
      "rounded-lg bg-surface-container-low/95 backdrop-blur-md border shadow-lg " +
      "max-w-[180px] hover:border-primary transition-colors no-underline";
    card.style.borderColor = borderColour;
    card.addEventListener("click", function (event) {
      if (event) event.stopPropagation();
    });

    var thumb = document.createElement("span");
    thumb.className =
      "w-7 h-7 rounded overflow-hidden border border-border-gold bg-surface-container " +
      "flex items-center justify-center shrink-0";
    if (point.image) {
      var img = document.createElement("img");
      img.src = point.image;
      img.alt = "";
      img.className = "w-full h-full object-cover";
      thumb.appendChild(img);
    } else {
      var icon = document.createElement("span");
      icon.className = "material-symbols-outlined text-[15px] text-text-muted";
      icon.setAttribute("aria-hidden", "true");
      icon.textContent = markerIcon(point.type);
      thumb.appendChild(icon);
    }

    var text = document.createElement("span");
    text.className = "min-w-0 flex-1";
    var title = document.createElement("span");
    title.className =
      "block font-headline text-[11px] font-semibold leading-tight text-text-primary truncate";
    title.textContent = point.title;
    var badge = document.createElement("span");
    badge.className =
      "block font-label text-[9px] leading-tight uppercase text-secondary truncate";
    badge.textContent = point.badge;
    text.appendChild(title);
    text.appendChild(badge);

    card.appendChild(thumb);
    card.appendChild(text);
    return card;
  }

  function createClusterPill(cluster, borderColour) {
    var button = document.createElement("button");
    button.type = "button";
    button.className =
      "connect-globe-cluster pointer-events-auto px-2.5 py-1 rounded-full " +
      "bg-surface-container-low/95 backdrop-blur-md border shadow-lg font-label " +
      "text-[10px] font-semibold text-text-primary whitespace-nowrap " +
      "hover:border-primary cursor-pointer focus-visible:outline-none " +
      "focus-visible:ring-2 focus-visible:ring-primary";
    button.style.borderColor = borderColour;
    button.setAttribute("data-count", String(cluster.count));

    var accessible = document.createElement("span");
    accessible.className = "sr-only";
    accessible.textContent = clusterAccessibleName(cluster);
    button.appendChild(accessible);

    var label = document.createElement("span");
    label.setAttribute("aria-hidden", "true");
    label.textContent = String(cluster.count) + " Hits";
    button.appendChild(label);

    button.addEventListener("click", function (event) {
      if (event) {
        event.preventDefault();
        event.stopPropagation();
      }
      onClusterClick(cluster);
    });
    return button;
  }

  function createConnectMarker(cluster) {
    var colours = theme();
    var colour = cluster.count === 1 ? pinColour(cluster.points[0].type) : colours.event;
    var wrap = document.createElement("div");
    wrap.className = "connect-globe-marker-wrap relative w-0 h-0 pointer-events-none";
    wrap.setAttribute("data-count", String(cluster.count));

    var inner = document.createElement("div");
    inner.className = "absolute bottom-0 left-1/2 -translate-x-1/2 flex flex-col items-center pointer-events-none";
    if (cluster.count === 1) {
      wrap.setAttribute("data-type", cluster.points[0].type);
      inner.appendChild(createCompactCard(cluster.points[0], colour));
    } else {
      inner.appendChild(createClusterPill(cluster, colour));
    }
    inner.appendChild(createSvgPin(colour, colours.surface));
    wrap.appendChild(inner);
    return wrap;
  }

  function sameLocationLabel(points) {
    if (!points.length || !points[0].location) return null;
    var first = points[0].location;
    var allSame = points.every(function (point) {
      return point.location === first;
    });
    return allSame ? first : null;
  }

  function primaryLocation(points) {
    var counts = {};
    var best = null;
    var bestCount = 0;
    points.forEach(function (point) {
      if (!point.location) return;
      counts[point.location] = (counts[point.location] || 0) + 1;
      if (counts[point.location] > bestCount) {
        bestCount = counts[point.location];
        best = point.location;
      }
    });
    return best;
  }

  function closestZoom() {
    if (!state.globe) return true;
    var altitude = state.globe.pointOfView().altitude;
    return altitude <= CONNECT_MIN_ALTITUDE;
  }

  function zoomToCluster(cluster) {
    var altitude = window.GaltGlobeCluster
      ? window.GaltGlobeCluster.fitAltitude(cluster.points)
      : 0.2;
    state.globe.pointOfView(
      { lat: cluster.lat, lng: cluster.lng, altitude: altitude },
      800
    );
  }

  function selectLocationAndShowList(location) {
    var select = connectElement("connect-location");
    if (select && location) {
      var hasOption = Array.prototype.some.call(select.options || [], function (opt) {
        return opt.value === location;
      });
      if (hasOption) {
        select.value = location;
        select.dispatchEvent(new Event("input", { bubbles: true }));
        select.dispatchEvent(new Event("change", { bubbles: true }));
      }
    }
    var listBtn = connectElement("connect-view-list");
    if (listBtn) listBtn.click();
  }

  function onClusterClick(cluster) {
    if (!state.globe || cluster.count <= 1) return;
    var shared = sameLocationLabel(cluster.points);
    if (shared || closestZoom()) {
      selectLocationAndShowList(shared || primaryLocation(cluster.points));
      return;
    }
    zoomToCluster(cluster);
  }

  function renderConnectClusters() {
    if (!state.globe || !window.GaltGlobeCluster) return;
    var view = state.globe.pointOfView();
    var altitude = view && number(view.altitude) !== null
      ? view.altitude
      : state.clusterAltitude || 2.1;
    var clusters = window.GaltGlobeCluster.cluster(state.points, altitude);
    clusters.forEach(function (cluster) {
      cluster.element = createConnectMarker(cluster);
    });
    state.clusters = clusters;
    state.clusterAltitude = altitude;
    state.globe.htmlElementsData(clusters);
  }

  function scheduleConnectRecluster() {
    if (state.clusterFrame) return;
    var schedule = window.requestAnimationFrame || function (callback) {
      return window.setTimeout(callback, 16);
    };
    state.clusterFrame = schedule(function () {
      state.clusterFrame = null;
      renderConnectClusters();
    });
  }

  function watchConnectCamera() {
    if (!state.globe || state.cameraListener) return;
    state.cameraListener = true;
    state.globe.controls().addEventListener("change", function () {
      if (!state.globe) return;
      var view = state.globe.pointOfView();
      var altitude = view && number(view.altitude);
      if (altitude === null) return;
      if (Math.abs(altitude - (state.clusterAltitude || altitude)) > 0.08) {
        scheduleConnectRecluster();
      }
    });
  }

  function reset() {
    state.globe = null;
    state.clusters = null;
    state.clusterAltitude = null;
    state.clusterFrame = null;
    state.cameraListener = false;
  }

  function prefersReducedMotion() {
    return !!(
      window.matchMedia &&
      window.matchMedia("(prefers-reduced-motion: reduce)").matches
    );
  }

  function applyAutoRotate() {
    if (!state.globe) return;
    state.globe.controls().autoRotate = state.autoRotate && !prefersReducedMotion();
  }

  function setAutoRotate(enabled) {
    state.autoRotate = !!enabled;
    applyAutoRotate();
  }

  function syncUrl(signals) {
    if (typeof window === "undefined" || !window.history || !window.history.replaceState || !signals) {
      return;
    }
    var params = new URLSearchParams();
    if (signals.viewMode === "globe") params.set("view", "map");
    if (signals.query) params.set("query", signals.query);
    var types = [];
    if (signals.user) types.push("user");
    if (signals.group) types.push("group");
    if (signals.event) types.push("event");
    if (types.length > 0 && types.length < 3) params.set("types", types.join(","));
    if (signals.eventFormat && signals.eventFormat !== "all") params.set("format", signals.eventFormat);
    if (signals.locationLabel) params.set("location", signals.locationLabel);
    if (signals.sort && signals.sort !== "relevance") params.set("sort", signals.sort);
    var qs = params.toString();
    var nextUrl = window.location.pathname + (qs ? "?" + qs : "");
    if (nextUrl !== window.location.pathname + window.location.search) {
      window.history.replaceState(null, "", nextUrl);
    }
  }

  function addLayers(globe) {
    globe
      .globeImageUrl("https://cdn.jsdelivr.net/npm/three-globe/example/img/earth-blue-marble.jpg")
      .bumpImageUrl("https://cdn.jsdelivr.net/npm/three-globe/example/img/earth-topology.png")
      .showGraticules(true)
      .showAtmosphere(true)
      .atmosphereAltitude(0.14)
      .htmlLat("lat")
      .htmlLng("lng")
      .htmlAltitude(function () {
        return 0;
      })
      .htmlElement(function (cluster) {
        return cluster.element;
      })
      .htmlTransitionDuration(0)
      .htmlElementsData([]);
    state.globe = globe;
    state.clusterAltitude = 2.1;
    applyAutoRotate();
    watchConnectCamera();
    renderConnectClusters();
  }

  function syncReducedMotionToggle() {
    if (!prefersReducedMotion()) return;
    state.autoRotate = false;
    var toggle = connectElement("connect-globe-rotate-toggle");
    if (toggle && toggle.getAttribute("aria-checked") === "true" && toggle.click) {
      toggle.click();
    }
  }

  function init(element) {
    if (typeof element === "string") element = document.getElementById(element);
    if (!element || !Globe) return state.globe;
    syncReducedMotionToggle();
    var dataElement = connectElement("connect-globe-data");
    if (dataElement) setPoints(dataElement);
    var mounted = Globe.mount(element, {
      defaultHeight: 460,
      autoRotateSpeed: 0.35,
      enableZoom: true,
      minAltitude: 0.05,
      maxAltitude: 2.5,
      pointOfView: { lat: 30, lng: -20, altitude: 2.1 },
      onReady: addLayers,
      onTheme: function () {
        renderConnectClusters();
      },
      onDestroy: reset
    });
    if (mounted !== state.handle) {
      state.handle = mounted;
      reset();
    }
    return state.globe;
  }

  function show() {
    init(connectElement("connect-globe-canvas"));
    var frame = window.requestAnimationFrame || function (callback) {
      return window.setTimeout(callback, 16);
    };
    frame(function () {
      frame(function () {
        if (!state.handle) return;
        state.handle.resize();
        renderConnectClusters();
      });
    });
  }

  function watchConnectData() {
    if (dataObserver || !window.MutationObserver) return;
    var root = document.getElementById("connect") || document.body;
    if (!root) return;
    dataObserver = new MutationObserver(function () {
      var element = connectElement("connect-globe-data");
      if (!element) return;
      if ((element.getAttribute("data-points") || "[]") !== dataRaw) {
        readConnectPoints(element);
      }
    });
    dataObserver.observe(root, {
      subtree: true,
      childList: true,
      attributes: true,
      attributeFilter: ["data-points"]
    });
  }

  function readConnectPoints(element) {
    var raw = element.getAttribute("data-points") || "[]";
    if (raw === dataRaw) return;
    dataRaw = raw;
    var points = [];
    try {
      points = JSON.parse(raw);
    } catch (error) {
      points = [];
    }
    state.points = normalizeConnectPoints(points);
    if (state.globe) renderConnectClusters();
  }

  function setPoints(source) {
    var element = source;
    if (typeof source === "string") element = document.getElementById(source);
    if (!element && typeof document !== "undefined") {
      element = connectElement("connect-globe-data");
    }
    if (!element) return;
    watchConnectData();
    readConnectPoints(element);
  }

  window.GaltConnectGlobe = {
    init: init,
    show: show,
    setPoints: setPoints,
    setAutoRotate: setAutoRotate,
    syncUrl: syncUrl
  };
})();
