/*
 * GaltGlobeCluster — pure grid clustering for the Connect globe.
 *
 * Loaded as a plain script in the browser (window.GaltGlobeCluster) and as a
 * CommonJS module by the Node test in test/js/globe_cluster_test.js.
 */
(function (root, factory) {
  if (typeof module === "object" && module.exports) {
    module.exports = factory();
  } else {
    root.GaltGlobeCluster = factory();
  }
})(typeof globalThis !== "undefined" ? globalThis : this, function () {
  "use strict";

  var MIN_CELL_DEGREES = 0.6;
  var MAX_CELL_DEGREES = 40;
  var DEGREES_PER_ALTITUDE = 3;

  function number(value) {
    var n = typeof value === "number" ? value : parseFloat(value);
    return isFinite(n) ? n : null;
  }

  function cellSize(altitude) {
    var value = number(altitude);
    if (value === null || value < 0) value = 0;
    return Math.max(
      MIN_CELL_DEGREES,
      Math.min(MAX_CELL_DEGREES, value * DEGREES_PER_ALTITUDE)
    );
  }

  function located(point) {
    return point && number(point.lat) !== null && number(point.lng) !== null;
  }

  function cluster(points, altitude) {
    var size = cellSize(altitude);
    var groups = Object.create(null);

    (Array.isArray(points) ? points : []).forEach(function (point) {
      if (!located(point)) return;
      var lat = number(point.lat);
      var lng = number(point.lng);
      var key = Math.floor(lat / size) + ":" + Math.floor(lng / size);
      if (!groups[key]) groups[key] = [];
      groups[key].push(point);
    });

    return Object.keys(groups)
      .map(function (key) {
        var members = groups[key];
        var lat = 0;
        var lng = 0;
        members.forEach(function (point) {
          lat += number(point.lat);
          lng += number(point.lng);
        });
        return {
          id: key,
          lat: lat / members.length,
          lng: lng / members.length,
          count: members.length,
          points: members
        };
      })
      .sort(function (a, b) {
        if (b.count !== a.count) return b.count - a.count;
        if (a.lat !== b.lat) return a.lat - b.lat;
        return a.lng - b.lng;
      });
  }

  function distanceDegrees(a, b) {
    var meanLat = ((number(a.lat) + number(b.lat)) / 2) * (Math.PI / 180);
    var dLat = number(a.lat) - number(b.lat);
    var dLng = (number(a.lng) - number(b.lng)) * Math.cos(meanLat);
    return Math.sqrt(dLat * dLat + dLng * dLng);
  }

  function fitAltitude(points) {
    var members = (Array.isArray(points) ? points : []).filter(located);
    if (members.length < 2) return 0.08;
    var spread = 0;
    for (var i = 0; i < members.length; i += 1) {
      for (var j = i + 1; j < members.length; j += 1) {
        spread = Math.max(spread, distanceDegrees(members[i], members[j]));
      }
    }
    return Math.max(0.08, Math.min(2.5, spread / 25));
  }

  return {
    cellSize: cellSize,
    cluster: cluster,
    fitAltitude: fitAltitude
  };
});
