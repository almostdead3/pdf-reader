(function () {
  'use strict';
  var H = 48, TOP = 100, BOTTOM = 24;
  var wrap = document.createElement('div');
  wrap.id = 'fsWrap';
  var pill = document.createElement('div');
  pill.id = 'fsPill';
  var handle = document.createElement('div');
  handle.id = 'fsHandle';
  handle.innerHTML =
    '<svg viewBox="0 0 20 24" width="20" height="24"><path d="M3 10l7-6 7 6z M3 14l7 6 7-6z" fill="currentColor"/></svg>';
  wrap.appendChild(pill);
  wrap.appendChild(handle);
  document.body.appendChild(wrap);

  var cont = document.getElementById('viewerContainer');
  var hideTimer = null;
  var dragging = false;

  function show() {
    wrap.classList.add('on');
    clearTimeout(hideTimer);
    hideTimer = setTimeout(function () {
      if (!dragging) wrap.classList.remove('on');
    }, 1500);
  }

  function update() {
    var app = window.PDFViewerApplication;
    if (!app || !app.pagesCount) return;
    var max = cont.scrollHeight - cont.clientHeight;
    if (max <= 0) return;
    var r = Math.min(1, Math.max(0, cont.scrollTop / max));
    var y = TOP + r * (window.innerHeight - TOP - BOTTOM - H);
    handle.style.top = y + 'px';
    pill.style.top = (y + (H - 32) / 2) + 'px';
    pill.textContent = app.page + '/' + app.pagesCount;
    show();
  }

  function drag(e) {
    var t = e.touches[0];
    var span = window.innerHeight - TOP - BOTTOM - H;
    var r = Math.min(1, Math.max(0, (t.clientY - H / 2 - TOP) / span));
    cont.scrollTop = r * (cont.scrollHeight - cont.clientHeight);
    e.preventDefault();
  }

  handle.addEventListener('touchstart', function (e) {
    dragging = true;
    show();
    drag(e);
  }, { passive: false });
  handle.addEventListener('touchmove', drag, { passive: false });
  function end() {
    dragging = false;
    show();
  }
  handle.addEventListener('touchend', end);
  handle.addEventListener('touchcancel', end);

  cont.addEventListener('scroll', update, { passive: true });
  window.addEventListener('resize', update);
})();
