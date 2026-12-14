"use strict";

var test = require("node:test");
var assert = require("node:assert/strict");
var fs = require("node:fs");
var path = require("node:path");
var vm = require("node:vm");

function loadLandingMaps(opts) {
  opts = opts || {};
  var light = Boolean(opts.light);
  var recorded = {};
  var arcsData = [];
  var htmlData = [];
  var mountOptions = null;
  var autoRotateCalls = [];

  var fakeGlobe = {
    globeImageUrl: function (v) { recorded.globeImageUrl = v; return fakeGlobe; },
    bumpImageUrl: function (v) { recorded.bumpImageUrl = v; return fakeGlobe; },
    showAtmosphere: function () { return fakeGlobe; },
    atmosphereAltitude: function () { return fakeGlobe; },
    showGraticules: function () { return fakeGlobe; },
    pointOfView: function () { return fakeGlobe; },
    htmlLat: function (v) { recorded.htmlLat = v; return fakeGlobe; },
    htmlLng: function (v) { recorded.htmlLng = v; return fakeGlobe; },
    htmlAltitude: function (v) { recorded.htmlAltitude = v; return fakeGlobe; },
    htmlElement: function (v) { recorded.htmlElement = v; return fakeGlobe; },
    arcStartLat: function (v) { recorded.arcStartLat = v; return fakeGlobe; },
    arcStartLng: function (v) { recorded.arcStartLng = v; return fakeGlobe; },
    arcEndLat: function (v) { recorded.arcEndLat = v; return fakeGlobe; },
    arcEndLng: function (v) { recorded.arcEndLng = v; return fakeGlobe; },
    arcAltitude: function (v) { recorded.arcAltitude = v; return fakeGlobe; },
    arcStroke: function (v) { recorded.arcStroke = v; return fakeGlobe; },
    arcDashLength: function (v) { recorded.arcDashLength = v; return fakeGlobe; },
    arcDashGap: function (v) { recorded.arcDashGap = v; return fakeGlobe; },
    arcDashInitialGap: function (v) { recorded.arcDashInitialGap = v; return fakeGlobe; },
    arcDashAnimateTime: function (v) { recorded.arcDashAnimateTime = v; return fakeGlobe; },
    arcColor: function (v) { recorded.arcColor = v; return fakeGlobe; },
    htmlElementsData: function (d) { if (d) { htmlData = d; return fakeGlobe; } return htmlData; },
    arcsData: function (d) { if (d) { arcsData = d; return fakeGlobe; } return arcsData; }
  };

  function makeElement(tag) {
    var attrs = {};
    var children = [];
    var el = {
      tagName: tag.toUpperCase(),
      style: {},
      className: "",
      innerHTML: "",
      textContent: "",
      children: children,
      parentNode: null,
      classList: { toggle: function () {} },
      setAttribute: function (k, v) { attrs[k] = v; },
      getAttribute: function (k) { return attrs[k]; },
      appendChild: function (child) {
        child.parentNode = el;
        children.push(child);
        return child;
      },
      removeChild: function (child) {
        var idx = children.indexOf(child);
        if (idx >= 0) children.splice(idx, 1);
        child.parentNode = null;
        return child;
      },
      querySelector: function () { return null; }
    };
    return el;
  }

  var flatContainer = makeElement("div");
  flatContainer.id = "landing-flat-map";

  var sandbox = {
    document: {
      documentElement: {
        classList: {
          contains: function (cls) { return cls === "light" && light; }
        }
      },
      createElement: makeElement,
      getElementById: function (id) {
        return id === "landing-flat-map" ? flatContainer : { id: id };
      }
    },
    window: null
  };

  sandbox.window = {
    GaltGlobe: {
      number: function (v) {
        var n = Number(v);
        return v === null || v === undefined || v === "" || !Number.isFinite(n) ? null : n;
      },
      escapeHtml: function (s) { return String(s); },
      theme: function () {
        return { event: "#f5c242", user: "#38bdf8", tooltipBg: "#000", tooltipBorder: "#333", tooltipText: "#fff" };
      },
      mount: function (_el, mountOpts) {
        mountOptions = mountOpts;
        mountOpts.onReady(fakeGlobe);
        if (opts.triggerTheme) mountOpts.onTheme(fakeGlobe);
        return {
          getGlobe: function () { return fakeGlobe; },
          setAutoRotate: function (v) { autoRotateCalls.push(v); }
        };
      }
    }
  };

  var code = fs.readFileSync(
    path.join(__dirname, "../../resources/public/js/landing-maps.js"),
    "utf8"
  );
  vm.runInNewContext(code, sandbox);

  return {
    api: sandbox.window.GaltLandingMaps,
    recorded: recorded,
    getArcsData: function () { return arcsData; },
    getHtmlData: function () { return htmlData; },
    getMountOptions: function () { return mountOptions; },
    getAutoRotateCalls: function () { return autoRotateCalls; },
    flatContainer: flatContainer,
    setLight: function (next) { light = next; }
  };
}

test("landing-maps normalizes per-arc config and binds globe accessors", function () {
  var env = loadLandingMaps({ light: false });
  env.api.initGlobe("landing-globe");
  env.api.setArcs([
    {
      "start-lat": 59.44,
      "start-lng": 24.75,
      "end-lat": 52.52,
      "end-lng": 13.40,
      color: { dark: ["#38bdf8", "#a5f3fc"], light: ["#0284c7", "#38bdf8"] },
      "animate-ms": 2200,
      "dash-length": 0.45,
      "dash-gap": 0.65,
      "initial-gap": 0.35,
      altitude: 0.25,
      stroke: 0.55
    }
  ]);

  assert.equal(env.recorded.globeImageUrl, "https://cdn.jsdelivr.net/npm/three-globe/example/img/earth-blue-marble.jpg");
  assert.equal(env.recorded.bumpImageUrl, "https://cdn.jsdelivr.net/npm/three-globe/example/img/earth-topology.png");
  assert.equal(env.recorded.arcAltitude, "altitude");
  assert.equal(env.recorded.arcStroke, "stroke");
  assert.equal(env.recorded.arcDashLength, "dashLength");
  assert.equal(env.recorded.arcDashGap, "dashGap");
  assert.equal(env.recorded.arcDashInitialGap, "initialGap");
  assert.equal(env.recorded.arcDashAnimateTime, "animateMs");

  var arcs = env.getArcsData();
  assert.equal(arcs.length, 1);
  assert.equal(arcs[0].animateMs, 2200);
  assert.equal(arcs[0].dashLength, 0.45);
  assert.equal(arcs[0].dashGap, 0.65);
  assert.equal(arcs[0].initialGap, 0.35);
  assert.equal(arcs[0].altitude, 0.25);
  assert.equal(arcs[0].stroke, 0.55);

  assert.deepEqual(env.recorded.arcColor(arcs[0]), ["#38bdf8", "#a5f3fc"]);
  env.setLight(true);
  assert.deepEqual(env.recorded.arcColor(arcs[0]), ["#0284c7", "#38bdf8"]);
});

test("landing-maps configures 3x zoom, non-clickable SVG htmlElements for points + groups, and setAutoRotate", function () {
  var env = loadLandingMaps({ light: false });
  env.api.initGlobe("landing-globe");

  var opts = env.getMountOptions();
  assert.equal(opts.enableZoom, true);
  assert.equal(opts.minAltitude, 0.6);
  assert.equal(opts.maxAltitude, 1.8);

  env.api.setPoints([
    { id: "city-1", kind: "city", lat: 59.44, lng: 24.75, label: "Tallinn", count: 3 },
    { id: "event-1", kind: "event", lat: 52.52, lng: 13.4, label: "Meetup" }
  ]);
  env.api.setGroups([
    { id: "group-1", kind: "group", lat: 21.16, lng: -86.85, memberCount: 12 }
  ]);

  var items = env.getHtmlData();
  assert.equal(items.length, 3);
  assert.deepEqual(Array.from(items, function (i) { return i.kind; }), ["city", "event", "group"]);

  var cityEl = env.recorded.htmlElement(items[0]);
  var eventEl = env.recorded.htmlElement(items[1]);
  var groupEl = env.recorded.htmlElement(items[2]);
  assert.equal(cityEl.tagName, "DIV");
  assert.ok(cityEl.className.includes("pointer-events-none"));
  assert.ok(cityEl.innerHTML.includes("#38bdf8"));
  assert.ok(eventEl.innerHTML.includes("#f5c242"));
  assert.ok(groupEl.innerHTML.includes("#2dd4bf"));

  env.api.setAutoRotate(false);
  env.api.setAutoRotate(true);
  assert.deepEqual(Array.from(env.getAutoRotateCalls()), [false, true]);
});

test("initFlat renders only location dots and preserves their Connect location href", function () {
  var env = loadLandingMaps();
  env.api.initFlat("landing-flat-map");
  env.api.setPoints([
    {
      id: "city-1",
      kind: "city",
      lat: 59.44,
      lng: 24.75,
      label: "Tallinn",
      count: 3,
      href: "/connect?location=Tallinn%2C+EE"
    },
    {
      id: "event-1",
      kind: "event",
      lat: 52.52,
      lng: 13.4,
      label: "Big Event Title",
      href: "/events/event-1"
    }
  ]);

  var layer = env.flatContainer.children[0];
  assert.equal(layer.children.length, 1);
  assert.equal(layer.children[0].getAttribute("data-kind"), "city");
  assert.equal(layer.children[0].getAttribute("href"), "/connect?location=Tallinn%2C+EE");
});
