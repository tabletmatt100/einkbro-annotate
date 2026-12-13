(function () {
  if (window.__einkbroPassthrough) return;

  function makePointerEvent(type, clientX, clientY, pressure, isEraser, buttons) {
    return new PointerEvent(type, {
      pointerId: 9001,
      pointerType: isEraser ? 'eraser' : 'pen',
      isPrimary: true,
      bubbles: true,
      cancelable: true,
      composed: true,
      button: isEraser ? 5 : 0,
      buttons: buttons,
      clientX: clientX,
      clientY: clientY,
      pressure: pressure,
    });
  }

  function normalizePressure(pt) {
    const p = pt && pt.length >= 3 ? Number(pt[2]) : NaN;
    if (!Number.isFinite(p) || p <= 0) return 0.5;
    return p > 1 ? 1 : p;
  }

  function replayStroke(points, isEraser) {
    if (!Array.isArray(points) || points.length === 0) return;

    const erasing = Boolean(isEraser);
    if (typeof window.__einkbroInkPassthrough === 'function') {
      window.__einkbroInkPassthrough(points, erasing);
      return;
    }

    const first = points[0];
    if (!Array.isArray(first) || first.length < 2) return;
    const firstX = Number(first[0]);
    const firstY = Number(first[1]);
    if (!Number.isFinite(firstX) || !Number.isFinite(firstY)) return;

    const target =
      document.elementFromPoint(firstX, firstY) ||
      document.body ||
      document.documentElement;
    if (!target) return;

    let totalTravel = 0;
    for (let i = 1; i < points.length; i++) {
      const prev = points[i - 1];
      const curr = points[i];
      const dx = Number(curr[0]) - Number(prev[0]);
      const dy = Number(curr[1]) - Number(prev[1]);
      if (Number.isFinite(dx) && Number.isFinite(dy)) {
        totalTravel += Math.hypot(dx, dy);
      }
    }

    if (!erasing && totalTravel < 8) {
      const interactive = target.closest
        ? target.closest(
            'button, a, input, textarea, select, summary, label, [role="button"]'
          )
        : null;
      if (interactive) {
        const tag = interactive.tagName ? interactive.tagName.toLowerCase() : '';
        if (
          tag === 'input' ||
          tag === 'textarea' ||
          tag === 'select' ||
          interactive.isContentEditable
        ) {
          if (typeof interactive.focus === 'function') {
            interactive.focus();
          }
        }
        interactive.dispatchEvent(
          makePointerEvent('pointerdown', firstX, firstY, 0.5, false, 1)
        );
        interactive.dispatchEvent(
          makePointerEvent('pointerup', firstX, firstY, 0, false, 0)
        );
        if (typeof interactive.click === 'function') {
          interactive.click();
        } else {
          interactive.dispatchEvent(
            new MouseEvent('click', {
              bubbles: true,
              cancelable: true,
              composed: true,
              clientX: firstX,
              clientY: firstY,
            })
          );
        }
        return;
      }
    }

    const activeButtons = erasing ? 32 : 1;
    target.dispatchEvent(
      makePointerEvent(
        'pointerdown',
        firstX,
        firstY,
        normalizePressure(first),
        erasing,
        activeButtons
      )
    );

    for (let i = 1; i < points.length; i++) {
      const pt = points[i];
      const x = Number(pt[0]);
      const y = Number(pt[1]);
      if (!Number.isFinite(x) || !Number.isFinite(y)) continue;
      target.dispatchEvent(
        makePointerEvent(
          'pointermove',
          x,
          y,
          normalizePressure(pt),
          erasing,
          activeButtons
        )
      );
    }

    const last = points[points.length - 1];
    const lastX = Number(last[0]);
    const lastY = Number(last[1]);
    target.dispatchEvent(
      makePointerEvent(
        'pointerup',
        Number.isFinite(lastX) ? lastX : firstX,
        Number.isFinite(lastY) ? lastY : firstY,
        0,
        erasing,
        0
      )
    );
  }

  function dispatchHoverClick(clientX, clientY) {
    const x = Number(clientX);
    const y = Number(clientY);
    if (!Number.isFinite(x) || !Number.isFinite(y)) return;

    const target =
      document.elementFromPoint(x, y) ||
      document.body ||
      document.documentElement;

    window.dispatchEvent(
      new CustomEvent('einkbro-stylus-hover-click', {
        detail: { clientX: x, clientY: y, target: target },
        bubbles: true,
        cancelable: true,
      })
    );
  }

  window.__einkbroPassthrough = {
    replayStroke: replayStroke,
    dispatchHoverClick: dispatchHoverClick,
  };
})();
