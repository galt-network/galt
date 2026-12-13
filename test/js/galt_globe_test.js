const test = require("node:test");
const assert = require("node:assert/strict");

const CORE = "../../resources/public/js/galt-globe.js";
const URL = "https://cdn.example/globe.gl.min.js";
const SRI = "sha384-abc";

function fakeClassList() {
  const values = new Set();
  return {
    add(...names) {
      names.forEach((name) => values.add(name));
    },
    remove(...names) {
      names.forEach((name) => values.delete(name));
    },
    contains(name) {
      return values.has(name);
    }
  };
}

function fakeElement(id) {
  return {
    id,
    isConnected: true,
    clientWidth: 640,
    clientHeight: 320,
    style: {},
    attributes: {},
    children: [],
    classList: fakeClassList(),
    setAttribute(name, value) {
      this.attributes[name] = String(value);
    },
    getAttribute(name) {
      return name in this.attributes ? this.attributes[name] : null;
    },
    removeAttribute(name) {
      delete this.attributes[name];
    },
    appendChild(child) {
      this.children.push(child);
      child.parentNode = this;
      return child;
    },
    removeChild(child) {
      this.children = this.children.filter((other) => other !== child);
      child.parentNode = null;
      return child;
    },
    querySelector(selector) {
      return this.children.find((child) => child.selector === selector) || null;
    }
  };
}

function globeElement(id, width = 640, height = 320) {
  const element = fakeElement(id);
  element.clientWidth = width;
  element.clientHeight = height;
  const fallback = fakeElement("fallback");
  fallback.selector = "[data-globe-fallback]";
  element.appendChild(fallback);
  return element;
}

/* A fresh core in a fresh fake browser. Every observer, media query and script
 * the core creates is recorded so a test can fire it. */
function setup({ webgl = true } = {}) {
  delete require.cache[require.resolve(CORE)];
  const observers = [];
  const resizers = [];
  const appended = [];

  globalThis.window = globalThis;
  globalThis.MutationObserver = class {
    constructor(callback) {
      this.callback = callback;
      this.targets = [];
      this.disconnected = false;
      observers.push(this);
    }
    observe(target, options) {
      this.targets.push({ target, options });
    }
    disconnect() {
      this.disconnected = true;
    }
  };
  globalThis.ResizeObserver = class {
    constructor(callback) {
      this.callback = callback;
      this.observed = [];
      this.disconnected = false;
      resizers.push(this);
    }
    observe(target) {
      this.observed.push(target);
    }
    disconnect() {
      this.disconnected = true;
    }
  };
  const queries = new Map();
  globalThis.matchMedia = (query) => {
    if (!queries.has(query)) {
      queries.set(query, {
        matches: false,
        listener: null,
        addEventListener(type, listener) {
          this.listener = listener;
        }
      });
    }
    return queries.get(query);
  };
  globalThis.WebGLRenderingContext = webgl
    ? function WebGLRenderingContext() {}
    : undefined;
  globalThis.Globe = undefined;

  function FakeGlobe(element) {
    if (!(this instanceof FakeGlobe)) return new FakeGlobe(element);
    this.element = element;
    this.calls = [];
    this.controlsObj = {
      autoRotate: false,
      autoRotateSpeed: 1,
      enableZoom: false,
      minAltitude: 0,
      maxAltitude: 5
    };
    this.colorSet = null;
    this.emissiveSet = null;
    this.material = {
      color: { set: (value) => (this.colorSet = value) },
      emissive: { set: (value) => (this.emissiveSet = value) },
      emissiveIntensity: 0
    };
    this.rendererObj = {
      disposed: 0,
      lost: 0,
      dispose() {
        this.disposed += 1;
      },
      forceContextLoss() {
        this.lost += 1;
      }
    };
    this.destructed = 0;
    element.children.slice().forEach((child) => element.removeChild(child));
    const canvas = fakeElement("canvas");
    canvas.selector = "canvas";
    element.appendChild(canvas);
  }
  FakeGlobe.prototype.record = function (name, args) {
    this.calls.push([name, args]);
    return this;
  };
  ["width", "height", "backgroundColor", "atmosphereColor"].forEach((name) => {
    FakeGlobe.prototype[name] = function (...args) {
      return this.record(name, args);
    };
  });
  FakeGlobe.prototype.pointOfView = function (...args) {
    if (!args.length) return { altitude: 2 };
    return this.record("pointOfView", args);
  };
  FakeGlobe.prototype.controls = function () {
    return this.controlsObj;
  };
  FakeGlobe.prototype.globeMaterial = function () {
    return this.material;
  };
  FakeGlobe.prototype.renderer = function () {
    return this.rendererObj;
  };
  FakeGlobe.prototype._destructor = function () {
    this.destructed += 1;
  };

  const options = [fakeElement("option"), fakeElement("option")];
  const document = {
    readyState: "complete",
    documentElement: { classList: fakeClassList() },
    body: fakeElement("body"),
    head: {
      appendChild(script) {
        appended.push(script);
      }
    },
    createElement(tag) {
      return tag === "canvas" ? { getContext: () => ({}) } : fakeElement(tag);
    },
    querySelector(selector) {
      return selector === "script[data-globe-url]"
        ? {
            getAttribute: (name) =>
              ({ "data-globe-url": URL, "data-globe-integrity": SRI })[name] ?? null
          }
        : null;
    },
    querySelectorAll(selector) {
      return selector === "[data-globe-option]" ? options : [];
    },
    getElementById() {
      return null;
    },
    addEventListener() {}
  };
  globalThis.document = document;

  return { core: require(CORE), document, observers, resizers, appended, options, Globe: FakeGlobe };
}

/* Mount, then let the pinned script finish loading. */
function mountLoaded(ctx, element, opts) {
  const handle = ctx.core.mount(element, opts);
  assert.equal(ctx.appended.length, 1);
  globalThis.Globe = ctx.Globe;
  ctx.appended[0].onload();
  return handle;
}

function call(globe, name) {
  return globe.calls.find(([method]) => method === name);
}

function observerOn(ctx, target) {
  const observer = ctx.observers.find((candidate) =>
    candidate.targets.some((entry) => entry.target === target)
  );
  assert.ok(observer, "no observer watches " + target.id);
  return observer;
}

test("the helpers read the theme from the document element", () => {
  const ctx = setup();
  const { core, document } = ctx;
  assert.equal(core.number("1.5"), 1.5);
  assert.equal(core.number("nope"), null);
  assert.equal(core.escapeHtml('<a href="x">&\''), "&lt;a href=&quot;x&quot;&gt;&amp;&#39;");
  assert.equal(core.themeName(), "dark");
  assert.equal(core.pinColour("event"), "#f5c242");
  assert.equal(core.markerTextColour("user"), "#141b24");
  document.documentElement.classList.add("light");
  assert.equal(core.themeName(), "light");
  assert.equal(core.pinColour("group"), "#0284c7");
  assert.equal(core.markerTextColour("user"), "#ffffff");
});

test("the 3D option is hidden without WebGL and shown with it", () => {
  const supported = setup();
  supported.options.forEach((option) => {
    option.classList.add("hidden");
    option.setAttribute("aria-hidden", "true");
    option.setAttribute("disabled", "disabled");
  });
  supported.core.gateGlobeOptions();
  supported.options.forEach((option) => {
    assert.equal(option.classList.contains("hidden"), false);
    assert.equal(option.getAttribute("aria-hidden"), null);
    assert.equal(option.getAttribute("disabled"), null);
  });

  const unsupported = setup({ webgl: false });
  unsupported.options.forEach((option) => {
    assert.equal(option.classList.contains("hidden"), true);
    assert.equal(option.getAttribute("aria-hidden"), "true");
    assert.equal(option.getAttribute("disabled"), "disabled");
  });
});

test("mount is idempotent and loads globe.gl once, pinned, for every globe", () => {
  const ctx = setup();
  const element = globeElement("first");
  const first = ctx.core.mount(element, {});
  const again = ctx.core.mount(element, {});
  assert.equal(again, first);
  ctx.core.mount(globeElement("second"), {});
  assert.equal(ctx.appended.length, 1);
  const [script] = ctx.appended;
  assert.equal(script.src, URL);
  assert.equal(script.integrity, SRI);
  assert.equal(script.crossOrigin, "anonymous");
  assert.equal(script.async, true);
  assert.equal(ctx.core.mount(null, {}), null);
});

test("once globe.gl is ready the globe is drawn, sized, themed and the fallback hidden", () => {
  const ctx = setup();
  const ready = [];
  const element = globeElement("map", 500, 400);
  const fallback = element.querySelector("[data-globe-fallback]");
  const handle = mountLoaded(ctx, element, {
    defaultHeight: 460,
    autoRotateSpeed: 0.35,
    enableZoom: true,
    minAltitude: 0.05,
    maxAltitude: 2.5,
    pointOfView: { lat: 30, lng: -20, altitude: 2.1 },
    onReady: (globe, mounted) => ready.push([globe, mounted])
  });
  const globe = handle.getGlobe();
  assert.ok(globe instanceof ctx.Globe);
  assert.deepEqual(ready, [[globe, handle]]);
  assert.deepEqual(call(globe, "width")[1], [500]);
  assert.deepEqual(call(globe, "height")[1], [400]);
  assert.deepEqual(call(globe, "pointOfView")[1], [{ lat: 30, lng: -20, altitude: 2.1 }]);
  assert.deepEqual(call(globe, "atmosphereColor")[1], ["#38bdf8"]);
  assert.equal(globe.colorSet, "#1b2430");
  assert.equal(globe.emissiveSet, "#141b24");
  assert.deepEqual(globe.controlsObj, {
    autoRotate: true,
    autoRotateSpeed: 0.35,
    enableZoom: true,
    minAltitude: 0.05,
    maxAltitude: 2.5
  });
  assert.equal(fallback.style.display, "none");
  assert.equal(element.querySelector("[data-globe-fallback]"), null);

  element.clientWidth = 700;
  ctx.resizers[0].callback();
  assert.deepEqual(globe.calls.filter(([name]) => name === "width").at(-1)[1], [700]);

  const hidden = ctx.core.mount(globeElement("hidden", 0, 0), { defaultHeight: 460 });
  assert.deepEqual(call(hidden.getGlobe(), "width")[1], [640]);
  assert.deepEqual(call(hidden.getGlobe(), "height")[1], [460]);
});

test("a failed download shows the fallback and fails the next globe without retrying", () => {
  const ctx = setup();
  const failed = [];
  const element = globeElement("map");
  const handle = ctx.core.mount(element, { onFail: () => failed.push(element) });
  ctx.appended[0].onerror();
  assert.equal(handle.getGlobe(), null);
  assert.deepEqual(failed, [element]);
  assert.equal(element.querySelector("[data-globe-fallback]").style.display, "");

  const later = globeElement("later");
  ctx.core.mount(later, {});
  assert.equal(ctx.appended.length, 1);
  assert.equal(later.querySelector("[data-globe-fallback]").style.display, "");
});

test("a globe that throws while drawing fails like a missing library", () => {
  const ctx = setup();
  globalThis.Globe = function () {
    throw new Error("no context");
  };
  const failed = [];
  const element = globeElement("map");
  const handle = ctx.core.mount(element, { onFail: () => failed.push(true) });
  ctx.appended[0].onload();
  assert.equal(handle.getGlobe(), null);
  assert.deepEqual(failed, [true]);
  assert.equal(element.querySelector("[data-globe-fallback]").style.display, "");
});

test("without WebGL the fallback stays and nothing is downloaded", () => {
  const ctx = setup({ webgl: false });
  const element = globeElement("map");
  const handle = ctx.core.mount(element, {});
  assert.equal(handle.getGlobe(), null);
  assert.equal(ctx.appended.length, 0);
  assert.equal(element.querySelector("[data-globe-fallback]").style.display, "");
});

test("a theme change recolours every globe and tells its page", () => {
  const ctx = setup();
  const told = [];
  const first = mountLoaded(ctx, globeElement("first"), {
    onTheme: (globe, colours, name) => told.push([name, colours.surface])
  });
  const second = ctx.core.mount(globeElement("second"), {});
  observerOn(ctx, ctx.document.documentElement).callback([]);
  assert.deepEqual(told, [["dark", "#1b2430"]]);

  ctx.document.documentElement.classList.add("light");
  observerOn(ctx, ctx.document.documentElement).callback([]);
  assert.deepEqual(told.at(-1), ["light", "#d4e0ec"]);
  assert.equal(first.getGlobe().colorSet, "#d4e0ec");
  assert.equal(second.getGlobe().colorSet, "#d4e0ec");
});

test("the reduced-motion preference reaches every globe", () => {
  const ctx = setup();
  const turning = mountLoaded(ctx, globeElement("first"), {});
  const still = ctx.core.mount(globeElement("second"), { autoRotate: false });
  const query = globalThis.matchMedia("(prefers-reduced-motion: reduce)");
  assert.equal(turning.getGlobe().controlsObj.autoRotate, true);
  assert.equal(still.getGlobe().controlsObj.autoRotate, false);

  query.matches = true;
  query.listener();
  assert.equal(turning.getGlobe().controlsObj.autoRotate, false);
  assert.equal(still.getGlobe().controlsObj.autoRotate, false);

  query.matches = false;
  query.listener();
  assert.equal(turning.getGlobe().controlsObj.autoRotate, true);
  assert.equal(still.getGlobe().controlsObj.autoRotate, false);
});

test("a globe whose element leaves the document is destroyed once", () => {
  const ctx = setup();
  const destroyed = [];
  const element = globeElement("map");
  const handle = mountLoaded(ctx, element, { onDestroy: () => destroyed.push(true) });
  const globe = handle.getGlobe();
  assert.ok(element.querySelector("canvas"));

  element.isConnected = false;
  const removal = observerOn(ctx, ctx.document.body);
  removal.callback([]);
  removal.callback([]);
  assert.equal(globe.destructed, 1);
  assert.equal(globe.rendererObj.disposed, 1);
  assert.equal(globe.rendererObj.lost, 1);
  assert.equal(handle.getGlobe(), null);
  assert.equal(element.querySelector("canvas"), null);
  assert.equal(element.querySelector("[data-globe-fallback]").style.display, "");
  assert.deepEqual(destroyed, [true]);
  assert.equal(ctx.resizers[0].disconnected, true);
});

test("destroy releases the globe and the element can be mounted again", () => {
  const ctx = setup();
  const element = globeElement("map");
  const handle = mountLoaded(ctx, element, {});
  const globe = handle.getGlobe();
  handle.destroy();
  handle.destroy();
  assert.equal(globe.destructed, 1);
  assert.equal(handle.getGlobe(), null);
  assert.equal(element.querySelector("[data-globe-fallback]").style.display, "");

  const again = ctx.core.mount(element, {});
  assert.notEqual(again, handle);
  assert.ok(again.getGlobe() instanceof ctx.Globe);
});
