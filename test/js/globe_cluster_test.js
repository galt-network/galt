/*
 * Run with: npm run test:globe
 */
const test = require("node:test");
const assert = require("node:assert/strict");
const clusterer = require("../../resources/public/js/galt-globe-cluster.js");

const point = (id, lat, lng) => ({ id, lat, lng });

test("separate markers stay separate", () => {
  const clusters = clusterer.cluster(
    [point("a", 0, 0), point("b", 40, 40)],
    0.2
  );
  assert.equal(clusters.length, 2);
  assert.deepEqual(
    clusters.map((cluster) => cluster.count),
    [1, 1]
  );
});

test("markers in one cell merge into one numbered pin at the mean position", () => {
  const clusters = clusterer.cluster(
    [point("a", 10, 20), point("b", 10.2, 20.2)],
    2
  );
  assert.equal(clusters.length, 1);
  assert.equal(clusters[0].count, 2);
  assert.ok(Math.abs(clusters[0].lat - 10.1) < 1e-9);
  assert.ok(Math.abs(clusters[0].lng - 20.1) < 1e-9);
  assert.deepEqual(
    clusters[0].points.map((member) => member.id).sort(),
    ["a", "b"]
  );
});

test("a larger cell merges more markers", () => {
  const points = [point("a", 0, 0), point("b", 4, 4), point("c", 8, 8)];
  const close = clusterer.cluster(points, 0.5);
  const wide = clusterer.cluster(points, 3);
  assert.ok(wide.length < close.length);
  assert.equal(wide.length, 1);
  assert.equal(wide[0].count, 3);
});

test("fit altitude grows with the spread of the members", () => {
  const near = clusterer.fitAltitude([point("a", 10, 20), point("b", 10.1, 20.1)]);
  const far = clusterer.fitAltitude([point("a", 10, 20), point("b", 30, 50)]);
  assert.ok(far > near);
  assert.equal(clusterer.fitAltitude([point("a", 10, 20)]), 0.08);
});
