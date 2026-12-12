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
  var mutationObserver = null;
  var syncRafId = 0;
  var delayedSyncTimer = 0;
  var strokeEntries = [];

  var INLINE_TAGS = {
    SPAN: 1,
    A: 1,
    B: 1,
    I: 1,
    U: 1,
    S: 1,
    EM: 1,
    STRONG: 1,
    SMALL: 1,
    SUB: 1,
    SUP: 1,
    CODE: 1,
    MARK: 1,
    FONT: 1,
    ABBR: 1,
    CITE: 1,
    Q: 1,
    TIME: 1,
    LABEL: 1,
    BR: 1,
    WBR: 1,
    SVG: 1,
    PATH: 1,
    G: 1,
    USE: 1,
    CIRCLE: 1,
    RECT: 1,
    LINE: 1,
    POLYLINE: 1,
    POLYGON: 1
  };

  var OPAQUE_TAGS = {
    IMG: 1,
    VIDEO: 1,
    CANVAS: 1,
    IFRAME: 1,
    OBJECT: 1,
    EMBED: 1
  };

  var CLIP_OVERFLOWS = {
    hidden: 1,
    scroll: 1,
    auto: 1,
    clip: 1
  };

  function round1(n) {
    return Math.round(n * 10) / 10;
  }

  function escapeCssIdent(value) {
    if (typeof CSS !== "undefined" && typeof CSS.escape === "function") {
      return CSS.escape(value);
    }
    return String(value).replace(/([^\w-])/g, "\\$1");
  }

  function isRootElement(el) {
    return !el || el === document.documentElement || el === document.body;
  }

  function isOverlayElement(el) {
    return Boolean(el && svgEl && (el === svgEl || svgEl.contains(el)));
  }

  function getSamplePoints(points) {
    if (!points || points.length === 0) return [];
    if (points.length <= 5) return points.slice();
    var indices = [
      0,
      Math.floor((points.length - 1) * 0.25),
      Math.floor((points.length - 1) * 0.5),
      Math.floor((points.length - 1) * 0.75),
      points.length - 1
    ];
    var samples = [];
    for (var i = 0; i < indices.length; i++) {
      samples.push(points[indices[i]]);
    }
    return samples;
  }

  function computeStrokeBounds(points) {
    var minX = Infinity;
    var minY = Infinity;
    var maxX = -Infinity;
    var maxY = -Infinity;
    for (var i = 0; i < points.length; i++) {
      var pt = points[i];
      if (pt.x < minX) minX = pt.x;
      if (pt.y < minY) minY = pt.y;
      if (pt.x > maxX) maxX = pt.x;
      if (pt.y > maxY) maxY = pt.y;
    }
    return { minX: minX, minY: minY, maxX: maxX, maxY: maxY };
  }

  function promoteToBlockContainer(el) {
    var cur = el;
    while (cur && !isRootElement(cur)) {
      if (cur.namespaceURI === SVG_NS || INLINE_TAGS[cur.tagName]) {
        cur = cur.parentElement;
        continue;
      }
      break;
    }
    if (!cur || isRootElement(cur)) {
      return !isRootElement(el) ? el : null;
    }
    return cur;
  }

  function lowestCommonAncestor(a, b) {
    if (!a || !b) return null;
    if (a === b) return a;
    if (a.contains(b)) return a;
    if (b.contains(a)) return b;
    var cur = a.parentElement;
    while (cur) {
      if (cur.contains(b)) return cur;
      cur = cur.parentElement;
    }
    return null;
  }

  function findAnchorElementForPoints(points) {
    if (!points || points.length === 0 || typeof document.elementsFromPoint !== "function") {
      return null;
    }
    var scrollX = window.scrollX || 0;
    var scrollY = window.scrollY || 0;
    var vw = window.innerWidth || 0;
    var vh = window.innerHeight || 0;

    var samples = getSamplePoints(points);
    var bounds = computeStrokeBounds(points);
    if (isFinite(bounds.minX)) {
      samples.push({
        x: (bounds.minX + bounds.maxX) / 2,
        y: (bounds.minY + bounds.maxY) / 2
      });
    }

    var candidates = [];
    var counts = [];
    for (var i = 0; i < samples.length; i++) {
      var cx = samples[i].x - scrollX;
      var cy = samples[i].y - scrollY;
      if (cx < 0 || cy < 0 || cx > vw || cy > vh) continue;

      var hits = document.elementsFromPoint(cx, cy);
      var picked = null;
      for (var j = 0; j < hits.length; j++) {
        var h = hits[j];
        if (isOverlayElement(h) || isRootElement(h)) continue;
        picked = promoteToBlockContainer(h);
        if (picked && !isRootElement(picked)) break;
      }
      if (!picked || isRootElement(picked)) continue;

      var idx = candidates.indexOf(picked);
      if (idx === -1) {
        candidates.push(picked);
        counts.push(1);
      } else {
        counts[idx]++;
      }
    }

    if (candidates.length === 0) return null;
    if (candidates.length === 1) return candidates[0];

    var majorityEl = candidates[0];
    var majorityCount = counts[0];
    for (var k = 1; k < candidates.length; k++) {
      if (counts[k] > majorityCount) {
        majorityEl = candidates[k];
        majorityCount = counts[k];
      }
    }

    var lca = candidates[0];
    for (var m = 1; m < candidates.length; m++) {
      lca = lowestCommonAncestor(lca, candidates[m]);
      if (!lca || isRootElement(lca)) break;
    }

    if (lca && !isRootElement(lca)) {
      var docHeight = Math.max(
        document.documentElement ? document.documentElement.scrollHeight : 0,
        document.body ? document.body.scrollHeight : 0
      );
      var lcaRect = lca.getBoundingClientRect();
      var majRect = majorityEl.getBoundingClientRect();
      // Avoid jumping to a giant full-page wrapper if a single stray point clipped another section.
      if (docHeight > 1200 && lcaRect.height > docHeight * 0.85 && majRect.height < docHeight * 0.5) {
        return majorityEl;
      }
      return lca;
    }

    return majorityEl;
  }

  function buildCssSelector(el) {
    if (!el || isRootElement(el)) return "";
    var parts = [];
    var cur = el;
    var depth = 0;
    while (cur && !isRootElement(cur) && depth < 12) {
      if (cur.id) {
        var idSel = "#" + escapeCssIdent(cur.id);
        try {
          if (document.querySelectorAll(idSel).length === 1) {
            parts.unshift(idSel);
            break;
          }
        } catch (e) {
          // Ignore invalid selector edge cases.
        }
      }
      var tag = cur.tagName.toLowerCase();
      var nth = 1;
      var sib = cur.previousElementSibling;
      while (sib) {
        if (sib.tagName === cur.tagName) nth++;
        sib = sib.previousElementSibling;
      }
      parts.unshift(tag + ":nth-of-type(" + nth + ")");
      cur = cur.parentElement;
      depth++;
    }
    return parts.join(" > ");
  }

  function getTextSnippet(el) {
    if (!el) return "";
    var raw = el.textContent || "";
    return raw.replace(/\s+/g, " ").trim().slice(0, 48);
  }

  function createAnchorMetadata(el) {
    if (!el || isRootElement(el)) return null;
    var selector = buildCssSelector(el);
    if (!selector) return null;
    var rect = el.getBoundingClientRect();
    var scrollX = window.scrollX || 0;
    var scrollY = window.scrollY || 0;
    return {
      selector: selector,
      textSnippet: getTextSnippet(el),
      originX: round1(rect.left + scrollX),
      originY: round1(rect.top + scrollY),
      width: round1(rect.width),
      height: round1(rect.height)
    };
  }

  function resolveAnchorElement(anchor) {
    if (!anchor || !anchor.selector) return null;
    var matched = null;
    try {
      matched = document.querySelector(anchor.selector);
    } catch (e) {
      matched = null;
    }
    if (matched && !isRootElement(matched)) {
      if (!anchor.textSnippet) return matched;
      var matchedText = getTextSnippet(matched);
      if (
        matchedText === anchor.textSnippet ||
        matchedText.indexOf(anchor.textSnippet.slice(0, 20)) !== -1
      ) {
        return matched;
      }
    }

    // Fallback: match by tag name + text snippet if DOM sibling indices shifted.
    if (anchor.textSnippet && anchor.textSnippet.length >= 6) {
      var parts = anchor.selector.split(">");
      var lastPart = parts[parts.length - 1].trim();
      var tagMatch = /^([a-zA-Z0-9-]+)/.exec(lastPart);
      var tagName = tagMatch ? tagMatch[1] : "*";
      try {
        var nodes = document.getElementsByTagName(tagName);
        var limit = Math.min(nodes.length, 250);
        var needle = anchor.textSnippet.slice(0, 24);
        for (var i = 0; i < limit; i++) {
          var node = nodes[i];
          if (isOverlayElement(node) || isRootElement(node)) continue;
          var txt = getTextSnippet(node);
          if (txt && txt.indexOf(needle) !== -1) {
            return node;
          }
        }
      } catch (e) {
        // Ignore fallback lookup errors.
      }
    }

    return matched && !isRootElement(matched) ? matched : null;
  }

  function parseCssAlpha(colorStr) {
    if (!colorStr || colorStr === "transparent") return 0;
    var m = /^rgba?\(\s*[\d.]+\s*,\s*[\d.]+\s*,\s*[\d.]+\s*(?:,\s*([\d.]+)\s*)?\)$/i.exec(
      colorStr.trim()
    );
    if (!m) return 0;
    if (m[1] === undefined) return 1;
    var a = parseFloat(m[1]);
    return isNaN(a) ? 0 : a;
  }

  function isVisuallyOpaque(el) {
    if (!el || isRootElement(el)) return false;
    var cs = window.getComputedStyle(el);
    if (!cs) return false;
    if (cs.display === "none" || cs.visibility === "hidden" || cs.visibility === "collapse") {
      return false;
    }
    var opacity = parseFloat(cs.opacity);
    if (!isNaN(opacity) && opacity <= 0.05) return false;

    if (OPAQUE_TAGS[el.tagName]) return true;
    if (parseCssAlpha(cs.backgroundColor) > 0.15) return true;
    if (cs.backgroundImage && cs.backgroundImage !== "none") return true;
    var bf = cs.backdropFilter || cs.webkitBackdropFilter;
    if (bf && bf !== "none") return true;
    return false;
  }

  function isElementVisible(el, rect) {
    if (!el || !el.isConnected) return false;
    if (!rect || rect.width < 1 || rect.height < 1) return false;
    var cs = window.getComputedStyle(el);
    if (!cs) return true;
    if (cs.display === "none" || cs.visibility === "hidden" || cs.visibility === "collapse") {
      return false;
    }
    var opacity = parseFloat(cs.opacity);
    if (!isNaN(opacity) && opacity <= 0.01) return false;
    return true;
  }

  function isClippedOutByOverflowAncestors(el, strokeViewportRect) {
    var cur = el.parentElement;
    var depth = 0;
    while (cur && !isRootElement(cur) && depth < 16) {
      var cs = window.getComputedStyle(cur);
      if (cs && (CLIP_OVERFLOWS[cs.overflow] || CLIP_OVERFLOWS[cs.overflowX] || CLIP_OVERFLOWS[cs.overflowY])) {
        var r = cur.getBoundingClientRect();
        if (r.width < 1 || r.height < 1) return true;
        if (
          strokeViewportRect.maxX < r.left ||
          strokeViewportRect.minX > r.right ||
          strokeViewportRect.maxY < r.top ||
          strokeViewportRect.minY > r.bottom
        ) {
          return true;
        }
      }
      cur = cur.parentElement;
      depth++;
    }
    return false;
  }

  function isPointOccluded(cx, cy, anchorEl) {
    var hits = document.elementsFromPoint(cx, cy);
    for (var i = 0; i < hits.length; i++) {
      var hit = hits[i];
      if (!hit || isOverlayElement(hit)) continue;
      if (hit === anchorEl || anchorEl.contains(hit)) {
        return false;
      }
      if (hit.contains(anchorEl)) {
        continue;
      }
      if (isVisuallyOpaque(hit)) {
        return true;
      }
    }
    return false;
  }

  function isStrokeOccluded(points, dx, dy, anchorEl) {
    if (!anchorEl || typeof document.elementsFromPoint !== "function") return false;
    var scrollX = window.scrollX || 0;
    var scrollY = window.scrollY || 0;
    var vw = window.innerWidth || 0;
    var vh = window.innerHeight || 0;

    var samples = getSamplePoints(points);
    var tested = 0;
    var occluded = 0;
    for (var i = 0; i < samples.length; i++) {
      var cx = samples[i].x + dx - scrollX;
      var cy = samples[i].y + dy - scrollY;
      if (cx < 0 || cy < 0 || cx > vw || cy > vh) continue;
      tested++;
      if (isPointOccluded(cx, cy, anchorEl)) {
        occluded++;
      }
    }
    if (tested === 0) return false;
    return occluded >= Math.ceil(tested / 2);
  }

  function syncEntry(entry) {
    var pathEl = entry.pathEl;
    if (!pathEl || !pathEl.isConnected) return;

    var scrollX = window.scrollX || 0;
    var scrollY = window.scrollY || 0;
    var vw = window.innerWidth || 0;
    var vh = window.innerHeight || 0;

    // Lazily attach a runtime anchor for legacy strokes that were saved without one.
    if (!entry.anchor && !entry.anchorEl) {
      var guessedEl = findAnchorElementForPoints(entry.stroke.points);
      if (guessedEl) {
        entry.anchorEl = guessedEl;
        entry.anchor = createAnchorMetadata(guessedEl);
      }
    }

    var dx = 0;
    var dy = 0;
    var anchorEl = entry.anchorEl;

    if (entry.anchor) {
      if (!anchorEl || !anchorEl.isConnected) {
        anchorEl = resolveAnchorElement(entry.anchor);
        entry.anchorEl = anchorEl;
      }
      if (!anchorEl) {
        pathEl.style.display = "none";
        return;
      }

      var rect = anchorEl.getBoundingClientRect();
      if (!isElementVisible(anchorEl, rect)) {
        pathEl.style.display = "none";
        return;
      }

      dx = round1(rect.left + scrollX - entry.anchor.originX);
      dy = round1(rect.top + scrollY - entry.anchor.originY);

      if (dx !== 0 || dy !== 0) {
        pathEl.setAttribute("transform", "translate(" + dx + " " + dy + ")");
      } else if (pathEl.hasAttribute("transform")) {
        pathEl.removeAttribute("transform");
      }

      var b = entry.bounds;
      var strokeVpRect = {
        minX: b.minX + dx - scrollX,
        minY: b.minY + dy - scrollY,
        maxX: b.maxX + dx - scrollX,
        maxY: b.maxY + dy - scrollY
      };

      // Skip expensive hit-testing when completely outside the viewport.
      if (
        strokeVpRect.maxY < -20 ||
        strokeVpRect.minY > vh + 20 ||
        strokeVpRect.maxX < -20 ||
        strokeVpRect.minX > vw + 20
      ) {
        pathEl.style.display = "";
        return;
      }

      if (isClippedOutByOverflowAncestors(anchorEl, strokeVpRect)) {
        pathEl.style.display = "none";
        return;
      }

      if (isStrokeOccluded(entry.stroke.points, dx, dy, anchorEl)) {
        pathEl.style.display = "none";
        return;
      }
    }

    pathEl.style.display = "";
  }

  function syncAllStrokes() {
    syncRafId = 0;
    if (!svgEl || !isVisible || strokeEntries.length === 0) return;
    for (var i = 0; i < strokeEntries.length; i++) {
      syncEntry(strokeEntries[i]);
    }
  }

  function scheduleSync(withDelayedFollowup) {
    if (!syncRafId) {
      syncRafId = window.requestAnimationFrame(syncAllStrokes);
    }
    if (withDelayedFollowup) {
      if (delayedSyncTimer) clearTimeout(delayedSyncTimer);
      delayedSyncTimer = setTimeout(function () {
        delayedSyncTimer = 0;
        scheduleSync(false);
      }, 160);
    }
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

  function ensureObservers() {
    if (!resizeObserver && typeof ResizeObserver !== "undefined" && document.documentElement) {
      try {
        resizeObserver = new ResizeObserver(function () {
          updateSvgSize();
          scheduleSync(false);
        });
        resizeObserver.observe(document.documentElement);
      } catch (e) {
        // Ignore observer errors on restricted documents.
      }
    }

    if (!mutationObserver && typeof MutationObserver !== "undefined" && document.documentElement) {
      try {
        mutationObserver = new MutationObserver(function (records) {
          for (var i = 0; i < records.length; i++) {
            var target = records[i].target;
            if (!isOverlayElement(target)) {
              scheduleSync(false);
              return;
            }
          }
        });
        mutationObserver.observe(document.documentElement, {
          childList: true,
          subtree: true,
          attributes: true,
          attributeFilter: ["style", "class", "hidden", "aria-hidden", "open"]
        });
      } catch (e) {
        // Ignore observer errors on restricted documents.
      }
    }
  }

  function ensureLayer() {
    if (svgEl && svgEl.isConnected) {
      updateSvgSize();
      ensureObservers();
      return svgEl;
    }
    var existing = document.getElementById(LAYER_ID);
    if (existing) {
      svgEl = existing;
      updateSvgSize();
      ensureObservers();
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
    ensureObservers();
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
    if (id == null) return;
    var targetId = String(id);
    for (var j = strokeEntries.length - 1; j >= 0; j--) {
      if (String(strokeEntries[j].stroke.id) === targetId) {
        strokeEntries.splice(j, 1);
      }
    }
    if (!svgEl) return;
    var children = svgEl.children;
    for (var i = children.length - 1; i >= 0; i--) {
      if (children[i].getAttribute("data-stroke-id") === targetId) {
        svgEl.removeChild(children[i]);
      }
    }
  }

  window.addEventListener("resize", function () {
    updateSvgSize();
    scheduleSync(false);
  }, { passive: true });
  window.addEventListener("scroll", function () {
    scheduleSync(false);
  }, { passive: true, capture: true });
  document.addEventListener("focusin", function () {
    scheduleSync(true);
  }, true);
  document.addEventListener("focusout", function () {
    scheduleSync(true);
  }, true);
  document.addEventListener("click", function () {
    scheduleSync(true);
  }, true);
  document.addEventListener("transitionend", function () {
    scheduleSync(false);
  }, true);

  window.__einkbroAnnotate = {
    init: function () {
      ensureLayer();
      scheduleSync(false);
    },

    setStrokes: function (strokesArrayOrJson) {
      var layer = ensureLayer();
      var strokes = parseInput(strokesArrayOrJson);
      while (layer.firstChild) {
        layer.removeChild(layer.firstChild);
      }
      strokeEntries = [];
      if (!Array.isArray(strokes)) return;
      var frag = document.createDocumentFragment();
      for (var i = 0; i < strokes.length; i++) {
        var stroke = strokes[i];
        var el = createStrokeElement(stroke);
        if (el) {
          frag.appendChild(el);
          var anchor = stroke.anchor || null;
          var anchorEl = anchor ? resolveAnchorElement(anchor) : null;
          strokeEntries.push({
            stroke: stroke,
            pathEl: el,
            anchor: anchor,
            anchorEl: anchorEl,
            bounds: computeStrokeBounds(stroke.points)
          });
        }
      }
      layer.appendChild(frag);
      updateSvgSize();
      syncAllStrokes();
    },

    addStroke: function (strokeOrJson) {
      var layer = ensureLayer();
      var stroke = parseInput(strokeOrJson);
      if (!stroke) return null;
      if (stroke.id != null) {
        removeById(stroke.id);
      }
      var el = createStrokeElement(stroke);
      if (!el) return null;

      var anchor = stroke.anchor || null;
      var anchorEl = null;
      if (anchor) {
        anchorEl = resolveAnchorElement(anchor);
      } else {
        anchorEl = findAnchorElementForPoints(stroke.points);
        if (anchorEl) {
          anchor = createAnchorMetadata(anchorEl);
        }
      }

      var entry = {
        stroke: stroke,
        pathEl: el,
        anchor: anchor,
        anchorEl: anchorEl,
        bounds: computeStrokeBounds(stroke.points)
      };
      strokeEntries.push(entry);
      layer.appendChild(el);
      updateSvgSize();
      syncEntry(entry);
      return anchor ? JSON.stringify(anchor) : null;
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
      strokeEntries = [];
    },

    setVisible: function (visible) {
      isVisible = Boolean(visible);
      var layer = ensureLayer();
      layer.style.display = isVisible ? "" : "none";
      if (isVisible) {
        scheduleSync(false);
      }
    },

    syncAnchors: function () {
      syncAllStrokes();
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
