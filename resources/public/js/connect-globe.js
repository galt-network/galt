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
 *
 * Markers are HTML buttons in globe.gl's HTML-elements layer, clustered by
 * GaltGlobeCluster. A click opens the inspect card (#connect-globe-card). Without
 * WebGL or globe.gl the view keeps its fallback text. The globe only draws the
 * Hits the server sends; it never invents a marker.
 */
(function () {
  "use strict";

  var Globe = window.GaltGlobe;
  var number = Globe.number;
  var theme = Globe.theme;
  var pinColour = Globe.pinColour;
  var markerTextColour = Globe.markerTextColour;

  var CONNECT_MARKER_CLASSES =
    "connect-globe-marker pointer-events-auto border-0 cursor-pointer " +
    "font-label text-label-sm leading-none flex items-center justify-center " +
    "focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-primary";
  var CONNECT_PIN_CLASSES = "connect-globe-marker--pin";
  var CONNECT_CARD_ROW_CLASSES =
    "connect-globe-card-row flex items-center gap-2 rounded-lg p-1 " +
    "hover:bg-surface-container focus-visible:outline-none focus-visible:ring-2 " +
    "focus-visible:ring-primary";
  var CONNECT_MIN_ALTITUDE = 0.12;

  var state = {
    handle: null,
    globe: null,
    points: [],
    clusters: null,
    clusterAltitude: null,
    clusterFrame: null,
    cameraListener: false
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
    if (!state.globe) return true;
    var altitude = state.globe.pointOfView().altitude;
    return altitude <= CONNECT_MIN_ALTITUDE;
  }

  function zoomToCluster(cluster) {
    hideConnectCard();
    var altitude = window.GaltGlobeCluster
      ? window.GaltGlobeCluster.fitAltitude(cluster.points)
      : 0.2;
    state.globe.pointOfView(
      { lat: cluster.lat, lng: cluster.lng, altitude: altitude },
      800
    );
  }

  function onClusterClick(cluster) {
    if (!state.globe) return;
    if (cluster.count === 1) {
      showConnectCard(cluster.points[0]);
      return;
    }
    if (sameLocation(cluster.points) || closestZoom()) {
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

  function addLayers(globe) {
    globe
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
    state.globe = globe;
    state.clusterAltitude = 2.1;
    watchConnectCamera();
    renderConnectClusters();
  }

  function init(element) {
    if (typeof element === "string") element = document.getElementById(element);
    if (!element || !Globe) return state.globe;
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
    hideConnectCard();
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

  window.GaltConnectGlobe = { init: init, show: show, setPoints: setPoints };
})();
