/*
 * GaltGlobe: the shared core of every 3D globe page. A page script mounts a
 * globe into one element and owns its layers, data and cards; the core owns
 * what every globe needs:
 *
 *   - the WebGL check, and loading globe.gl once per page after window `load`,
 *     pinned and SRI-checked. The URL and hash are read from this script's own
 *     tag (data-globe-url, data-globe-integrity), so galt.core.views.maps stays
 *     their single source of truth.
 *   - the element's size, the theme (html.light / dark) and the reduced-motion
 *     preference, applied to every mounted globe.
 *   - the server-rendered fallback: hidden once the globe is drawn, shown for
 *     good when WebGL or globe.gl is unavailable.
 *   - teardown: a globe whose element leaves the document is destroyed.
 *
 *   GaltGlobe.mount(element, opts) -> handle, idempotent for an element.
 *     opts: defaultWidth, defaultHeight, autoRotate (default true),
 *           autoRotateSpeed, enableZoom, minAltitude, maxAltitude,
 *           pointOfView ({lat, lng, altitude}),
 *           onReady(globe, handle), onTheme(globe, colours, themeName),
 *           onFail(), onDestroy()
 *     handle: getGlobe(), resize(), setTheme(), destroy()
 *   GaltGlobe.gateGlobeOptions()  hide [data-globe-option] controls without WebGL
 */
(function (root, factory) {
  if (typeof module === "object" && module.exports) module.exports = factory();
  else root.GaltGlobe = factory();
})(typeof globalThis !== "undefined" ? globalThis : this, function () {
  "use strict";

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

  /* element -> { el, opts, globe, status, resizeObserver, handle } */
  var instances = new Map();
  var scriptState = { status: "idle", waiting: [] };
  var removalObserver = null;
  var themeObserver = null;
  var motionQuery = null;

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

  function setFallbackDisplay(instance, display) {
    var fallback = instance.el.querySelector("[data-globe-fallback]") || instance.fallback;
    if (!fallback) return;
    if (display === "" && fallback.parentNode !== instance.el) {
      instance.el.appendChild(fallback);
    }
    fallback.style.display = display;
  }

  function fail(instance) {
    instance.status = "failed";
    setFallbackDisplay(instance, "");
    if (typeof instance.opts.onFail === "function") instance.opts.onFail();
  }

  function loadGlobeScript(callback) {
    if (scriptState.status === "ready" || scriptState.status === "failed") {
      callback();
      return;
    }
    scriptState.waiting.push(callback);
    if (scriptState.status === "loading") return;
    scriptState.status = "loading";
    var source = document.querySelector("script[data-globe-url]");
    var script = document.createElement("script");
    script.src = source ? source.getAttribute("data-globe-url") : "";
    script.integrity = source ? source.getAttribute("data-globe-integrity") : "";
    script.crossOrigin = "anonymous";
    script.async = true;
    var settle = function () {
      scriptState.status = typeof window.Globe === "function" ? "ready" : "failed";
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
    script.onload = settle;
    script.onerror = settle;
    document.head.appendChild(script);
  }

  function applySurfaceTheme(globe, colours) {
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

  function wantsAutoRotate(instance) {
    return instance.opts.autoRotate !== false && !prefersReducedMotion();
  }

  function resize(instance) {
    var el = instance.el;
    if (!instance.globe || !el.clientWidth || !el.clientHeight) return;
    instance.globe.width(el.clientWidth).height(el.clientHeight);
  }

  function disposeGlobe(globe) {
    try {
      /* globe.gl 2.46 has no public teardown: _destructor stops its animation
       * loop and frees the layers; the renderer is asked to drop the WebGL context. */
      if (typeof globe._destructor === "function") globe._destructor();
      var renderer = typeof globe.renderer === "function" ? globe.renderer() : null;
      if (renderer) {
        if (typeof renderer.dispose === "function") renderer.dispose();
        if (typeof renderer.forceContextLoss === "function") renderer.forceContextLoss();
      }
    } catch (error) {
      /* nothing left to free */
    }
  }

  function release(instance) {
    if (instance.resizeObserver) instance.resizeObserver.disconnect();
    instance.resizeObserver = null;
    if (instance.globe) {
      disposeGlobe(instance.globe);
      var canvas = instance.el.querySelector("canvas");
      if (canvas && canvas.parentNode) canvas.parentNode.removeChild(canvas);
    }
    instance.globe = null;
  }

  function createGlobe(instance) {
    var opts = instance.opts;
    var el = instance.el;
    var globe = new window.Globe(el);
    globe
      .width(el.clientWidth || opts.defaultWidth || 640)
      .height(el.clientHeight || opts.defaultHeight || 320)
      .globeImageUrl("https://cdn.jsdelivr.net/npm/three-globe/example/img/earth-blue-marble.jpg")
      .bumpImageUrl("https://cdn.jsdelivr.net/npm/three-globe/example/img/earth-topology.png")
      .backgroundColor("rgba(0,0,0,0)");
    var controls = globe.controls();
    controls.autoRotate = wantsAutoRotate(instance);
    if (opts.autoRotateSpeed != null) controls.autoRotateSpeed = opts.autoRotateSpeed;
    if (opts.enableZoom != null) controls.enableZoom = opts.enableZoom;
    var radius = typeof globe.getGlobeRadius === "function" ? globe.getGlobeRadius() : 100;
    if (opts.minAltitude != null) {
      if ("minAltitude" in controls) controls.minAltitude = opts.minAltitude;
      else if ("minDistance" in controls) controls.minDistance = radius * (1 + opts.minAltitude);
    }
    if (opts.maxAltitude != null) {
      if ("maxAltitude" in controls) controls.maxAltitude = opts.maxAltitude;
      else if ("maxDistance" in controls) controls.maxDistance = radius * (1 + opts.maxAltitude);
    }
    if (opts.pointOfView) globe.pointOfView(opts.pointOfView);

    instance.globe = globe;
    instance.status = "ready";
    applySurfaceTheme(globe, theme());
    if (window.ResizeObserver) {
      instance.resizeObserver = new ResizeObserver(function () {
        resize(instance);
      });
      instance.resizeObserver.observe(el);
    }
    setFallbackDisplay(instance, "none");
    if (typeof opts.onReady === "function") opts.onReady(globe, instance.handle);
  }

  function start(instance) {
    instance.status = "waiting";
    afterWindowLoad(function () {
      if (instance.status !== "waiting") return;
      if (!hasWebGL() || scriptState.status === "failed") {
        fail(instance);
        return;
      }
      instance.status = "loading";
      loadGlobeScript(function () {
        if (instance.status !== "loading") return;
        if (typeof window.Globe !== "function") {
          fail(instance);
          return;
        }
        try {
          createGlobe(instance);
        } catch (error) {
          release(instance);
          fail(instance);
        }
      });
    });
  }

  function destroy(element) {
    if (typeof element === "string") element = document.getElementById(element);
    var instance = element ? instances.get(element) : null;
    if (!instance) return;
    instances.delete(element);
    release(instance);
    instance.status = "destroyed";
    setFallbackDisplay(instance, "");
    if (typeof instance.opts.onDestroy === "function") instance.opts.onDestroy();
  }

  function watchRemovals() {
    if (removalObserver || !window.MutationObserver || !document.body) return;
    removalObserver = new MutationObserver(function () {
      Array.from(instances.keys()).forEach(function (element) {
        if (!element.isConnected) destroy(element);
      });
    });
    removalObserver.observe(document.body, { childList: true, subtree: true });
  }

  function attachThemeObserver() {
    if (themeObserver || !window.MutationObserver) return;
    themeObserver = new MutationObserver(function () {
      var colours = theme();
      instances.forEach(function (instance) {
        if (!instance.globe) return;
        applySurfaceTheme(instance.globe, colours);
        instance.handle.setTheme();
      });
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
      instances.forEach(function (instance) {
        if (instance.globe) instance.globe.controls().autoRotate = wantsAutoRotate(instance);
      });
    };
    if (motionQuery.addEventListener) motionQuery.addEventListener("change", onChange);
    else if (motionQuery.addListener) motionQuery.addListener(onChange);
  }

  function mount(element, opts) {
    if (typeof element === "string") element = document.getElementById(element);
    if (!element) return null;
    var existing = instances.get(element);
    if (existing) return existing.handle;
    var instance = {
      el: element,
      fallback: element.querySelector("[data-globe-fallback]"),
      opts: opts || {},
      globe: null,
      status: "idle",
      resizeObserver: null,
      handle: null
    };
    instance.handle = {
      getGlobe: function () {
        return instance.globe;
      },
      resize: function () {
        resize(instance);
      },
      setTheme: function () {
        if (instance.globe && typeof instance.opts.onTheme === "function") {
          instance.opts.onTheme(instance.globe, theme(), themeName());
        }
      },
      setAutoRotate: function (enabled) {
        instance.opts.autoRotate = Boolean(enabled);
        if (instance.globe) {
          instance.globe.controls().autoRotate = wantsAutoRotate(instance);
        }
      },
      destroy: function () {
        destroy(element);
      }
    };
    instances.set(element, instance);
    watchRemovals();
    attachThemeObserver();
    attachMotionListener();
    start(instance);
    return instance.handle;
  }

  if (typeof document !== "undefined") {
    if (document.readyState === "loading") {
      document.addEventListener("DOMContentLoaded", gateGlobeOptions);
    } else {
      gateGlobeOptions();
    }
  }

  return {
    THEMES: THEMES,
    mount: mount,
    destroy: destroy,
    gateGlobeOptions: gateGlobeOptions,
    theme: theme,
    themeName: themeName,
    pinColour: pinColour,
    markerTextColour: markerTextColour,
    number: number,
    escapeHtml: escapeHtml
  };
});
