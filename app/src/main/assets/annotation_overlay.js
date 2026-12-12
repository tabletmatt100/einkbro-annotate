(function () {
  if (window.__einkbroAnnotate) {
    window.__einkbroAnnotate.init();
    return;
  }

  var SVG_NS = "http://www.w3.org/2000/svg";
  var LAYER_ID = "__einkbro_annotation_layer";
  var svgEl = null;
  var isVisible = true;
  var resizeObserver = null;

  function round1(n) {
    return Math.round(n * 10) / 10;
  }

  function updateSvgSize() {
    if (!svgEl) return;
    var docEl = document.documentElement;
    var body = document.body;
    var w = Math.max(
      docEl ? docEl.scrollWidth : 0,
      body ? body.scrollWidth : 0,
      window.innerWidth || 0
    );
    var h = Math.max(
      docEl ? docEl.scrollHeight : 0,
      body ? body.scrollHeight : 0,
      window.innerHeight || 0
    );
    svgEl.setAttribute("width", String(w));
    svgEl.setAttribute("height", String(h));
    svgEl.style.width = w + "px";
    svgEl.style.height = h + "px";
  }

  function ensureLayer() {
    if (svgEl && svgEl.isConnected) {
      updateSvgSize();
      return svgEl;
    }
    var existing = document.getElementById(LAYER_ID);
    if (existing) {
      svgEl = existing;
      updateSvgSize();
      return svgEl;
    }
    svgEl = document.createElementNS(SVG_NS, "svg");
    svgEl.setAttribute("id", LAYER_ID);
    svgEl.style.position = "absolute";
    svgEl.style.top = "0";
    svgEl.style.left = "0";
    svgEl.style.pointerEvents = "none";
    svgEl.style.zIndex = "2147483646";
    svgEl.style.overflow = "visible";
    svgEl.style.display = isVisible ? "" : "none";

    var root = document.documentElement || document.body;
    if (root) {
      root.appendChild(svgEl);
    }
    updateSvgSize();

    if (!resizeObserver && typeof ResizeObserver !== "undefined" && document.documentElement) {
      try {
        resizeObserver = new ResizeObserver(function () {
          updateSvgSize();
        });
        resizeObserver.observe(document.documentElement);
      } catch (e) {
        // Ignore observer errors on restricted documents.
      }
    }
    return svgEl;
  }

  function buildPathData(points, isHighlighter) {
    if (!points || points.length === 0) return "";
    if (points.length === 1) {
      var px = round1(points[0].x);
      var py = round1(points[0].y);
      var dx = isHighlighter ? 1 : 0.1;
      return "M " + px + " " + py + " L " + round1(px + dx) + " " + py;
    }
    if (points.length === 2) {
      return (
        "M " +
        round1(points[0].x) +
        " " +
        round1(points[0].y) +
        " L " +
        round1(points[1].x) +
        " " +
        round1(points[1].y)
      );
    }
    var parts = ["M " + round1(points[0].x) + " " + round1(points[0].y)];
    for (var i = 1; i < points.length - 1; i++) {
      var curr = points[i];
      var next = points[i + 1];
      var midX = (curr.x + next.x) / 2;
      var midY = (curr.y + next.y) / 2;
      parts.push(
        "Q " +
          round1(curr.x) +
          " " +
          round1(curr.y) +
          " " +
          round1(midX) +
          " " +
          round1(midY)
      );
    }
    var last = points[points.length - 1];
    parts.push("L " + round1(last.x) + " " + round1(last.y));
    return parts.join(" ");
  }

  function createStrokeElement(stroke) {
    if (!stroke || !stroke.points || stroke.points.length === 0) return null;
    var isHighlighter = stroke.tool === "highlighter";
    var d = buildPathData(stroke.points, isHighlighter);
    if (!d) return null;

    var path = document.createElementNS(SVG_NS, "path");
    if (stroke.id != null) {
      path.setAttribute("data-stroke-id", String(stroke.id));
    }
    path.setAttribute("d", d);
    path.setAttribute("fill", "none");

    if (isHighlighter) {
      path.setAttribute("stroke", stroke.color || "#888888");
      path.setAttribute("stroke-width", String(stroke.width || 16));
      path.setAttribute("stroke-opacity", "0.32");
      path.setAttribute("stroke-linecap", "butt");
      path.setAttribute("stroke-linejoin", "round");
      path.style.mixBlendMode = "multiply";
    } else {
      path.setAttribute("stroke", stroke.color || "#000000");
      path.setAttribute("stroke-width", String(stroke.width || 2.5));
      path.setAttribute("stroke-linecap", "round");
      path.setAttribute("stroke-linejoin", "round");
    }
    return path;
  }

  function parseInput(value) {
    if (typeof value === "string") {
      try {
        return JSON.parse(value);
      } catch (e) {
        return null;
      }
    }
    return value;
  }

  function removeById(id) {
    if (!svgEl || id == null) return;
    var targetId = String(id);
    var children = svgEl.children;
    for (var i = children.length - 1; i >= 0; i--) {
      if (children[i].getAttribute("data-stroke-id") === targetId) {
        svgEl.removeChild(children[i]);
      }
    }
  }

  window.addEventListener("resize", updateSvgSize, { passive: true });

  window.__einkbroAnnotate = {
    init: function () {
      ensureLayer();
    },

    setStrokes: function (strokesArrayOrJson) {
      var layer = ensureLayer();
      var strokes = parseInput(strokesArrayOrJson);
      while (layer.firstChild) {
        layer.removeChild(layer.firstChild);
      }
      if (!Array.isArray(strokes)) return;
      var frag = document.createDocumentFragment();
      for (var i = 0; i < strokes.length; i++) {
        var el = createStrokeElement(strokes[i]);
        if (el) frag.appendChild(el);
      }
      layer.appendChild(frag);
      updateSvgSize();
    },

    addStroke: function (strokeOrJson) {
      var layer = ensureLayer();
      var stroke = parseInput(strokeOrJson);
      if (!stroke) return;
      if (stroke.id != null) {
        removeById(stroke.id);
      }
      var el = createStrokeElement(stroke);
      if (el) {
        layer.appendChild(el);
        updateSvgSize();
      }
    },

    removeStroke: function (id) {
      ensureLayer();
      removeById(id);
    },

    clearAll: function () {
      var layer = ensureLayer();
      while (layer.firstChild) {
        layer.removeChild(layer.firstChild);
      }
    },

    setVisible: function (visible) {
      isVisible = Boolean(visible);
      var layer = ensureLayer();
      layer.style.display = isVisible ? "" : "none";
    },

    getViewportMetrics: function () {
      return JSON.stringify({
        scrollX: window.scrollX || 0,
        scrollY: window.scrollY || 0,
        visualScale: window.visualViewport ? window.visualViewport.scale : 1,
        dpr: window.devicePixelRatio || 1,
        innerWidth: window.innerWidth || 0,
        innerHeight: window.innerHeight || 0
      });
    }
  };

  ensureLayer();
})();
