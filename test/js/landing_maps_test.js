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
  var pointsData = [];

  var fakeGlobe = {
    showAtmosphere: function () { return fakeGlobe; },
    atmosphereAltitude: function () { return fakeGlobe; },
    showGraticules: function () { return fakeGlobe; },
    pointLat: function (v) { recorded.pointLat = v; return fakeGlobe; },
    pointLng: function (v) { recorded.pointLng = v; return fakeGlobe; },
    pointAltitude: function (v) { recorded.pointAltitude = v; return fakeGlobe; },
    pointRadius: function (v) { recorded.pointRadius = v; return fakeGlobe; },
    pointColor: function (v) { recorded.pointColor = v; return fakeGlobe; },
    pointLabel: function (v) { recorded.pointLabel = v; return fakeGlobe; },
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
    pointsTransitionDuration: function () { return fakeGlobe; },
    pointsData: function (d) { if (d) { pointsData = d; return fakeGlobe; } return pointsData; },
    arcsData: function (d) { if (d) { arcsData = d; return fakeGlobe; } return arcsData; }
  };

  var sandbox = {
    document: {
      documentElement: {
        classList: {
          contains: function (cls) { return cls === "light" && light; }
        }
      },
      getElementById: function () { return { id: "landing-globe" }; }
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
        mountOpts.onReady(fakeGlobe);
        mountOpts.onTheme(fakeGlobe);
        return { getGlobe: function () { return fakeGlobe; } };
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
