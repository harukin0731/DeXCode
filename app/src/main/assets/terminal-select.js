(function() {
  'use strict';
  if (window.__dexcodeTerminalSelectInstalled) return;
  window.__dexcodeTerminalSelectInstalled = true;
  // Touch never produces a drag-selection in xterm: a drag scrolls and a tap clicks.
  // Long-press starts a word selection, dragging extends it, and lifting shows a Copy button.
  const HOLD_MS = 420, SLOP = 10;
  const ja = String(navigator.language || '').toLowerCase().startsWith('ja');
  let timer = null, start = null, active = null, bar = null;

  const screenOf = target => target && typeof target.closest === 'function' ? target.closest('.xterm-screen') : null;
  function mouse(type, target, x, y, extra) {
    const terminal = active && active.terminal;
    // With mouse reporting on (tmux, vim, TUI agents) xterm only selects when Shift forces it;
    // without it, Shift would extend an old selection instead of starting a new one.
    const shiftKey = !!(terminal && terminal.classList.contains('enable-mouse-events'));
    target.dispatchEvent(new MouseEvent(type, Object.assign({bubbles:true, cancelable:true, composed:true,
      view:window, clientX:x, clientY:y, screenX:x, screenY:y, button:0, buttons:type === 'mouseup' ? 0 : 1,
      detail:1, shiftKey}, extra || {})));
  }
  function cancelHold() { clearTimeout(timer); timer = null; start = null; }
  function hideBar() { if (bar) { bar.remove(); bar = null; } }
  function swallow(event) { if (event.cancelable) event.preventDefault(); event.stopImmediatePropagation(); }

  function showBar(x, y) {
    hideBar();
    const dark = !document.querySelector('.monaco-workbench.vs');
    bar = document.createElement('div');
    bar.setAttribute('role', 'toolbar');
    bar.style.cssText = 'position:fixed;z-index:2147483647;display:flex;gap:2px;padding:4px;border-radius:20px;' +
      'box-shadow:0 4px 16px rgba(0,0,0,.35);font:500 14px system-ui,sans-serif;touch-action:none;' +
      (dark ? 'background:#2b2d31;color:#f2f2f2;' : 'background:#ffffff;color:#1f1f1f;');
    const button = (label, action) => {
      const b = document.createElement('button');
      b.type = 'button'; b.textContent = label;
      b.style.cssText = 'all:unset;padding:8px 14px;border-radius:16px;cursor:pointer;color:inherit;';
      // Keep focus (and the xterm selection) where it is.
      b.addEventListener('pointerdown', e => e.preventDefault());
      b.addEventListener('mousedown', e => e.preventDefault());
      b.addEventListener('click', e => { e.preventDefault(); e.stopPropagation(); action(); });
      bar.appendChild(b);
    };
    button(ja ? 'コピー' : 'Copy', () => {
      const copy = window.__dexcodeCopyTerminalSelection;
      const done = outcome => {
        if (!bar) return;
        const ok = outcome === 'written';
        bar.firstChild.textContent = ok ? (ja ? 'コピーしました' : 'Copied') : (ja ? 'コピー失敗' : 'Copy failed');
        setTimeout(hideBar, ok ? 700 : 1500);
      };
      if (typeof copy === 'function') copy().then(done, () => done('failed')); else done('failed');
    });
    button('✕', hideBar);
    document.body.appendChild(bar);
    const rect = bar.getBoundingClientRect(), vw = window.innerWidth, vh = window.innerHeight;
    let top = y - rect.height - 48;
    if (top < 8) top = Math.min(y + 32, vh - rect.height - 8);
    bar.style.left = Math.max(8, Math.min(x - rect.width / 2, vw - rect.width - 8)) + 'px';
    bar.style.top = Math.max(8, top) + 'px';
  }

  document.addEventListener('touchstart', event => {
    if (bar && !bar.contains(event.target)) hideBar();
    cancelHold();
    if (active) return;
    const screen = screenOf(event.target);
    if (!screen || !event.isTrusted || event.touches.length !== 1) return;
    const touch = event.touches[0];
    start = {x:touch.clientX, y:touch.clientY, id:touch.identifier, screen};
    follow(event.target);
    timer = setTimeout(() => {
      const s = start; cancelHold();
      if (!s || !s.screen.isConnected) return;
      active = {id:s.id, screen:s.screen, terminal:s.screen.closest('.xterm'), x:s.x, y:s.y};
      // detail:2 is xterm's double-click: select the word under the finger, then extend by words.
      mouse('mousedown', s.screen, s.x, s.y, {detail:2});
      try { navigator.vibrate && navigator.vibrate(20); } catch (_) {}
    }, HOLD_MS);
  }, {capture:true, passive:true});

  const seen = new WeakSet();
  const once = handler => event => { if (seen.has(event)) return; seen.add(event); handler(event); };
  // xterm's DOM renderer replaces row nodes on every refresh. Touch events keep targeting the
  // original (now detached) node and never reach document, so also listen on that node.
  let followed = null;
  function follow(node) {
    unfollow();
    if (!node || typeof node.addEventListener !== 'function') return;
    followed = node;
    node.addEventListener('touchmove', onMove, {passive:false});
    node.addEventListener('touchend', onEnd, {passive:false});
    node.addEventListener('touchcancel', onCancel, {passive:false});
  }
  function unfollow() {
    if (!followed) return;
    followed.removeEventListener('touchmove', onMove);
    followed.removeEventListener('touchend', onEnd);
    followed.removeEventListener('touchcancel', onCancel);
    followed = null;
  }
  const onMove = once(event => {
    if (start) {
      const touch = Array.from(event.touches).find(t => t.identifier === start.id);
      if (!touch || event.touches.length > 1 || Math.hypot(touch.clientX - start.x, touch.clientY - start.y) > SLOP) cancelHold();
      return;
    }
    if (!active) return;
    swallow(event); // no scrolling, no terminal gesture while selecting
    const touch = Array.from(event.touches).find(t => t.identifier === active.id);
    if (!touch) return;
    active.x = touch.clientX; active.y = touch.clientY;
    mouse('mousemove', document, active.x, active.y);
  });

  function finish(event, cancelled) {
    cancelHold();
    if (!event.touches || !event.touches.length) unfollow();
    if (!active) return;
    const touch = Array.from(event.changedTouches || []).find(t => t.identifier === active.id);
    if (!touch) return;
    swallow(event); // suppresses the emulated mousedown/click that would clear the selection
    const a = active; active = null;
    mouse('mouseup', document, a.x, a.y);
    if (!cancelled) showBar(a.x, a.y);
  }
  const onEnd = once(event => finish(event, false)), onCancel = once(event => finish(event, true));
  document.addEventListener('touchmove', onMove, {capture:true, passive:false});
  document.addEventListener('touchend', onEnd, {capture:true, passive:false});
  document.addEventListener('touchcancel', onCancel, {capture:true, passive:false});
  // The system long-press menu would otherwise open on top of the selection.
  document.addEventListener('contextmenu', event => {
    if ((active || timer) && screenOf(event.target)) swallow(event);
  }, true);
  window.addEventListener('scroll', hideBar, true);
  window.addEventListener('blur', () => { cancelHold(); hideBar(); });
})();
