"use strict";

var test = require("node:test");
var assert = require("node:assert/strict");
var fs = require("node:fs");
var path = require("node:path");
var vm = require("node:vm");

function makeElement(tag) {
  var el = {
    tagName: String(tag || "div").toUpperCase(),
    attributes: {},
    children: [],
    listeners: {},
    style: {},
    className: "",
    textContent: "",
    href: "",
    type: "",
    src: "",
    alt: "",
    value: "",
    options: [],
    classList: {
      add: function () {},
      remove: function () {},
      contains: function () { return false; }
    },
    setAttribute: function (k, v) { el.attributes[k] = String(v); },
    getAttribute: function (k) { return el.attributes[k]; },
    appendChild: function (child) { el.children.push(child); return child; },
    addEventListener: function (ev, fn) {
      el.listeners[ev] = el.listeners[ev] || [];
      el.listeners[ev].push(fn);
    },
    dispatchEvent: function (ev) {
      (el.listeners[ev.type] || []).forEach(function (fn) { fn(ev); });
    },
    click: function () {
      (el.listeners.click || []).forEach(function (fn) { fn({ preventDefault: function () {}, stopPropagation: function () {} }); });
    }
  };
  return el;
}

function loadConnectGlobe(opts) {
  opts = opts || {};
  var replacedUrls = [];
  var elementsById = opts.elementsById || {};
  var controls = { autoRotate: true, addEventListener: function () {} };
  var pov = { lat: 0, lng: 0, altitude: opts.altitude || 2.1 };
  var htmlData = [];

  var fakeGlobeInstance = {
    globeImageUrl: function () { return fakeGlobeInstance; },
    bumpImageUrl: function () { return fakeGlobeInstance; },
    showGraticules: function () { return fakeGlobeInstance; },
    showAtmosphere: function () { return fakeGlobeInstance; },
    atmosphereAltitude: function () { return fakeGlobeInstance; },
    htmlLat: function () { return fakeGlobeInstance; },
    htmlLng: function () { return fakeGlobeInstance; },
    htmlAltitude: function () { return fakeGlobeInstance; },
    htmlElement: function () { return fakeGlobeInstance; },
    htmlTransitionDuration: function () { return fakeGlobeInstance; },
    htmlElementsData: function (d) { if (d) { htmlData = d; return fakeGlobeInstance; } return htmlData; },
    controls: function () { return controls; },
    pointOfView: function (next) { if (next) { pov = next; return fakeGlobeInstance; } return pov; }
  };

  var sandbox = {
    URLSearchParams: URLSearchParams,
    Event: function (type) { this.type = type; },
    MutationObserver: function () { this.observe = function () {}; },
    requestAnimationFrame: function (fn) { fn(); },
    cancelAnimationFrame: function () {},
    document: {
      createElement: makeElement,
      createElementNS: function (_ns, tag) { return makeElement(tag); },
      getElementById: function (id) { return elementsById[id] || null; }
    },
    window: null
  };
  sandbox.window = {
    location: { pathname: "/connect", search: "" },
    history: {
      replaceState: function (_s, _t, url) {
        replacedUrls.push(url);
        var parts = url.split("?");
        sandbox.window.location.search = parts[1] ? "?" + parts[1] : "";
      }
    },
    matchMedia: function () { return { matches: !!opts.reducedMotion }; },
    GaltGlobe: {
      number: function (v, fallback) { var n = Number(v); return Number.isFinite(n) ? n : fallback; },
      theme: function () { return { user: "#d4af37", group: "#86efac", event: "#f59e0b", surface: "#111" }; },
      pinColour: function (type) { return type === "event" ? "#f59e0b" : "#d4af37"; },
      mount: function (_el, opts) {
        if (opts && opts.onReady) Promise.resolve().then(function () { opts.onReady(fakeGlobeInstance); });
        return { fit: function () {} };
      }
    },
    GaltGlobeCluster: {
      cluster: function (points) {
        if (!points.length) return [];
        if (points.length === 1) return [{ lat: points[0].lat, lng: points[0].lng, count: 1, points: points }];
        return [{ lat: points[0].lat, lng: points[0].lng, count: points.length, points: points }];
      },
      fitAltitude: function () { return 0.3; }
    }
  };
  vm.createContext(sandbox);
  var src = fs.readFileSync(path.join(__dirname, "../../resources/public/js/connect-globe.js"), "utf8");
  vm.runInContext(src, sandbox);
  return {
    api: sandbox.window.GaltConnectGlobe,
    replacedUrls: replacedUrls,
    controls: controls,
    getHtmlData: function () { return htmlData; },
    getPov: function () { return pov; }
  };
}

test("syncUrl encodes non-default view and filters and omits defaults", function () {
  var env = loadConnectGlobe();
  env.api.syncUrl({
    viewMode: "globe",
    query: "bitcoin",
    user: true,
    group: false,
    event: true,
    eventFormat: "online",
    locationLabel: "Austin, TX",
    sort: "time"
  });
  assert.deepEqual(env.replacedUrls, [
    "/connect?view=map&query=bitcoin&types=user%2Cevent&format=online&location=Austin%2C+TX&sort=time"
  ]);

  env.api.syncUrl({
    viewMode: "list",
    query: "",
    user: true,
    group: true,
    event: true,
    eventFormat: "all",
    locationLabel: "",
    sort: "relevance"
  });
  assert.equal(env.replacedUrls[1], "/connect");
});

test("setAutoRotate toggles globe controls.autoRotate and respects reduced motion", async function () {
  var env = loadConnectGlobe();
  env.api.init(makeElement("div"));
  await Promise.resolve();
  assert.equal(env.controls.autoRotate, true);
  env.api.setAutoRotate(false);
  assert.equal(env.controls.autoRotate, false);
  env.api.setAutoRotate(true);
  assert.equal(env.controls.autoRotate, true);

  var reducedEnv = loadConnectGlobe({ reducedMotion: true });
  reducedEnv.api.init(makeElement("div"));
  await Promise.resolve();
  assert.equal(reducedEnv.controls.autoRotate, false);
});

test("single point renders compact card + SVG pin; same-location cluster switches to List + Location", async function () {
  var select = makeElement("select");
  select.options = [{ value: "" }, { value: "Austin, TX" }];
  var changeFired = false;
  select.addEventListener("change", function () { changeFired = true; });
  var listBtn = makeElement("button");
  var listClicked = false;
  listBtn.addEventListener("click", function () { listClicked = true; });

  var dataEl = makeElement("div");
  dataEl.attributes["data-points"] = JSON.stringify([
    { id: "1", type: "user", title: "Ada", badge: "User", href: "/users/ada", lat: 30.2, lng: -97.7, location: "Austin, TX" }
  ]);
  var env = loadConnectGlobe({
    elementsById: {
      "connect-location": select,
      "connect-view-list": listBtn,
      "connect-globe-data": dataEl
    }
  });
  env.api.init(makeElement("div"));
  await Promise.resolve();
  env.api.setPoints(dataEl);
  var single = env.getHtmlData()[0];
  var singleInner = single.element.children[0];
  assert.equal(singleInner.children[0].tagName, "A");
  assert.equal(singleInner.children[0].href, "/users/ada");
  assert.equal(singleInner.children[1].tagName, "SVG");

  dataEl.attributes["data-points"] = JSON.stringify([
    { id: "1", type: "user", title: "Ada", badge: "User", href: "/users/ada", lat: 30.2, lng: -97.7, location: "Austin, TX" },
    { id: "2", type: "event", title: "Meetup", badge: "Event", href: "/events/1", lat: 30.2, lng: -97.7, location: "Austin, TX" }
  ]);
  env.api.setPoints(dataEl);
  var cluster = env.getHtmlData()[0];
  var clusterInner = cluster.element.children[0];
  assert.equal(clusterInner.children[0].tagName, "BUTTON");
  assert.equal(clusterInner.children[1].tagName, "SVG");
  clusterInner.children[0].click();
  assert.equal(select.value, "Austin, TX");
  assert.equal(changeFired, true);
  assert.equal(listClicked, true);
});
