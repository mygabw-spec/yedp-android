/* YEDP app shell: service worker, install prompt, offline strip, stacked tables, press feedback. Safe to fail: the portal works without it. */
(function () {
  'use strict';
  var root = (window.YEDF_ROOT || ''), mq = window.matchMedia ? matchMedia('(max-width:700px)') : { matches: false };
  function ls(k, v) { try { if (v === undefined) return localStorage.getItem(k); localStorage.setItem(k, v); } catch (e) { return null; } }
  var standalone = (window.matchMedia && matchMedia('(display-mode:standalone)').matches) || window.navigator.standalone === true || /YEDPApp\//.test(navigator.userAgent);

  /* 1. service worker (needs https or localhost) */
  if ('serviceWorker' in navigator && (location.protocol === 'https:' || location.hostname === 'localhost' || location.hostname === '127.0.0.1')) {
    window.addEventListener('load', function () { navigator.serviceWorker.register(root + 'sw.js').catch(function () {}); });
  }

  /* 2. (the "You are offline" strip was removed on request) */

  /* 3. tables -> stacked cards on phones: copy each column heading onto its cells */
  function stack() {
    [].forEach.call(document.querySelectorAll('table.tbl'), function (t) {
      if (t.classList.contains('stack') || t.dataset.nostack != null) return;
      var th = t.querySelectorAll('thead th'); if (!th.length) return;
      var heads = [].map.call(th, function (h) { return (h.textContent || '').trim(); });
      [].forEach.call(t.querySelectorAll('tbody tr'), function (tr) { var i = 0; [].forEach.call(tr.children, function (td) { td.setAttribute('data-label', heads[i] || ''); i += (td.colSpan || 1); }); });
      t.classList.add('stack');
    });
  }
  document.addEventListener('DOMContentLoaded', stack);

  /* 4. install prompt */
  var deferred = null, box = null;
  function build(ios) {
    return;   // replaced by the install pop-up in section 7
    if (box || standalone || !mq.matches || ls('yedp_install') === 'no') return;
    box = document.createElement('div'); box.className = 'app-install'; box.setAttribute('role', 'dialog'); box.setAttribute('aria-label', 'Install the app');
    box.innerHTML = '<img src="' + root + 'images/app-192.png" alt=""><div><b>Add YEDP to your home screen</b><small>' + (ios ? 'Tap Share, then “Add to Home Screen”.' : 'Opens like an app, one tap away.') + '</small></div>' + (ios ? '' : '<button class="go" type="button">Install</button>') + '<button class="x" type="button" aria-label="Not now">&times;</button>';
    document.body.appendChild(box);
    setTimeout(function () { box.classList.add('show'); }, 2500);
    box.querySelector('.x').onclick = function () { box.classList.remove('show'); ls('yedp_install', 'no'); };
    var go = box.querySelector('.go'); if (go) go.onclick = function () { if (!deferred) return; deferred.prompt(); deferred.userChoice.then(function () { deferred = null; box.classList.remove('show'); ls('yedp_install', 'no'); }); };
  }
  window.addEventListener('beforeinstallprompt', function (e) { e.preventDefault(); deferred = e; if (document.body) build(false); else document.addEventListener('DOMContentLoaded', function () { build(false); }); });
  window.addEventListener('appinstalled', function () { if (box) box.classList.remove('show'); ls('yedp_install', 'no'); });
  document.addEventListener('DOMContentLoaded', function () {
    var ua = navigator.userAgent || '', ios = /iPad|iPhone|iPod/.test(ua) && !window.MSStream;
    if (ios && !standalone) setTimeout(function () { build(true); }, 4000);
  });

  /* 5. light tap feedback where the phone supports it (ignored elsewhere) */
  document.addEventListener('click', function (e) { if (e.target.closest && e.target.closest('.ynav a, .btn, .chip') && navigator.vibrate) { try { navigator.vibrate(8); } catch (x) {} } }, { passive: true });

  /* 6. "Are you sure?" before signing out (header button, profile menu, staff menu) */
  (function () {
    var css = document.createElement('style');
    css.textContent = '#so-ov{display:none;position:fixed;inset:0;z-index:2147483100;background:rgba(10,35,66,.6);backdrop-filter:blur(4px);align-items:center;justify-content:center;padding:16px}#so-ov.show{display:flex}' +
      '#so-box{background:#fff;border-radius:26px;max-width:360px;width:100%;text-align:center;padding:28px 24px 22px;box-shadow:0 24px 70px rgba(0,0,0,.35);font-family:"Source Sans 3",system-ui,sans-serif}' +
      '#so-box i{display:grid;place-items:center;width:58px;height:58px;margin:0 auto 10px;border-radius:50%;background:#fde3df;color:#a3281a;font-size:24px}' +
      '#so-box h3{margin:0 0 6px;font:800 20px Montserrat,system-ui,sans-serif;color:#0a2342}#so-box p{margin:0 0 16px;color:#5a6a7a;line-height:1.45}' +
      '#so-box button{display:block;width:100%;border:0;border-radius:999px;padding:13px;font:700 15px "Source Sans 3",system-ui,sans-serif;cursor:pointer;margin-top:8px}' +
      '#so-yes{background:#c93a27;color:#fff}#so-no{background:#e3f1f7;color:#0c688d}#so-box button:focus-visible{outline:3px solid #0a2342;outline-offset:2px}';
    document.head.appendChild(css);
    var ov = document.createElement('div'); ov.id = 'so-ov'; ov.setAttribute('role', 'alertdialog'); ov.setAttribute('aria-modal', 'true'); ov.setAttribute('aria-labelledby', 'so-h');
    ov.innerHTML = '<div id="so-box"><i class="fa fa-right-from-bracket"></i><h3 id="so-h">Sign out?</h3><p>Are you sure you want to sign out?</p><button type="button" id="so-yes">Yes, sign me out</button><button type="button" id="so-no">No, stay signed in</button></div>';
    var pending = null;
    function close() { ov.classList.remove('show'); pending = null; }
    function ready() { document.body.appendChild(ov); document.getElementById('so-no').onclick = close; ov.addEventListener('click', function (e) { if (e.target === ov) close(); });
      document.getElementById('so-yes').onclick = function () { var f = pending; ov.classList.remove('show'); if (f) { f.setAttribute('data-ok', '1'); f.submit(); } };
      document.addEventListener('keydown', function (e) { if (e.key === 'Escape' && ov.classList.contains('show')) close(); }); }
    if (document.body) ready(); else document.addEventListener('DOMContentLoaded', ready);
    document.addEventListener('submit', function (e) {
      var f = e.target; if (!f || !f.matches || !f.matches('form.yh-out, form.mgw-out, form.stf-out') || f.getAttribute('data-ok')) return;
      e.preventDefault(); pending = f; ov.classList.add('show'); document.getElementById('so-no').focus();
    }, true);
  })();

  /* 7. "Install app" button that is always there on phones (the pop-up card can be dismissed or never fire, e.g. on http:// or iPhone) */
  (function () {
    var ua = navigator.userAgent || '', ios = /iPad|iPhone|iPod/.test(ua) && !window.MSStream;
    var css = document.createElement('style');
    css.textContent = '.inst-btn{display:none;align-items:center;gap:8px;border:0;cursor:pointer;border-radius:999px;padding:9px 16px;font:700 14px "Source Sans 3",system-ui,sans-serif;background:#0c688d;color:#fff;box-shadow:0 4px 12px rgba(12,104,141,.25)}' +
      '@media(max-width:700px){.inst-btn{display:inline-flex}}body.is-app .inst-btn{display:none!important}' +
      '#in-ov{display:none;position:fixed;inset:0;z-index:2147483100;background:rgba(10,35,66,.6);backdrop-filter:blur(4px);align-items:flex-end;justify-content:center;padding:0}#in-ov.show{display:flex}' +
      '#in-box{background:#fff;border-radius:26px 26px 0 0;max-width:480px;width:100%;padding:24px 22px calc(22px + env(safe-area-inset-bottom,0px));box-shadow:0 -20px 60px rgba(0,0,0,.3);font-family:"Source Sans 3",system-ui,sans-serif;color:#0a2342}' +
      '#in-box h3{margin:0 0 4px;font:800 20px Montserrat,system-ui,sans-serif}#in-box p{margin:0 0 10px;color:#5a6a7a;line-height:1.45}#in-box ol{margin:0 0 12px;padding-left:20px;line-height:1.6}' +
      '#in-box .nt{font-size:13px;background:#fff6dd;border-radius:12px;padding:8px 12px;color:#6a5311}#in-box button{display:block;width:100%;border:0;border-radius:999px;padding:13px;font:700 15px "Source Sans 3",system-ui,sans-serif;cursor:pointer;margin-top:8px}#in-go{background:#0c688d;color:#fff}#in-later{background:#fff!important;box-shadow:inset 0 0 0 2px #0c688d;color:#0c688d}#in-no{background:#e3f1f7;color:#0c688d}';
    document.head.appendChild(css);
    var ov = document.createElement('div'); ov.id = 'in-ov'; ov.setAttribute('role', 'dialog'); ov.setAttribute('aria-modal', 'true'); ov.setAttribute('aria-labelledby', 'in-h');
    var KEY = 'yedp_inst_until', auto = false;
    function until(d) { try { localStorage.setItem(KEY, String(Date.now() + d * 86400000)); } catch (e) {} }
    function snoozed() { try { return (+localStorage.getItem(KEY) || 0) > Date.now(); } catch (e) { return false; } }
    function sheet(isAuto) {
      auto = !!isAuto; var secure = location.protocol === 'https:' || /^(localhost|127\.0\.0\.1)$/.test(location.hostname);
      var steps = ios ? '<li>Tap the <b>Share</b> button at the bottom of Safari.</li><li>Scroll and tap <b>Add to Home Screen</b>.</li><li>Tap <b>Add</b>.</li>'
        : '<li>Open the browser menu (<b>⋮</b> at the top right).</li><li>Tap <b>Install app</b> or <b>Add to Home screen</b>.</li><li>Tap <b>Install</b>.</li>';
      ov.innerHTML = '<div id="in-box"><img src="' + root + 'images/app-192.png" alt="" style="width:64px;height:64px;border-radius:18px;display:block;margin:0 auto 10px"><h3 id="in-h" style="text-align:center">Install YEDP</h3><p style="text-align:center">Add the YEDP app to your ' + (mq.matches ? 'home screen' : 'device') + '. It opens full screen, one tap away.</p>' +
        '<ol id="in-steps" style="display:none">' + steps + '</ol>' + (!secure && !ios ? '<p class="nt" id="in-nt" style="display:none">This address is not secure (https), so your browser may only offer “Add to Home screen”.</p>' : '') +
        '<button type="button" id="in-go">Install now</button>' + (auto ? '<button type="button" id="in-later">Install later</button>' : '') + '<button type="button" id="in-no">' + (auto ? 'Not now' : 'Close') + '</button></div>';
      ov.classList.add('show');
      document.getElementById('in-go').onclick = function () {
        if (deferred) { deferred.prompt(); deferred.userChoice.then(function () { deferred = null; ov.classList.remove('show'); until(30); }); return; }
        document.getElementById('in-steps').style.display = 'block'; var n = document.getElementById('in-nt'); if (n) n.style.display = 'block'; this.style.display = 'none';
      };
      var l = document.getElementById('in-later'); if (l) l.onclick = function () { until(1); ov.classList.remove('show'); };
      document.getElementById('in-no').onclick = function () { if (auto) until(14); ov.classList.remove('show'); };
    }
    function maybeAuto() { if (standalone || snoozed() || ov.classList.contains('show')) return; var w = document.getElementById('lw'); if (w && w.classList.contains('show')) { setTimeout(maybeAuto, 3000); return; } if (mq.matches || deferred || /[?&]install=1/.test(location.search)) sheet(true); }
    window.addEventListener('beforeinstallprompt', function () { setTimeout(maybeAuto, 800); });
    function mk() { var b = document.createElement('button'); b.type = 'button'; b.className = 'inst-btn'; b.innerHTML = '<i class="fa fa-mobile-screen-button"></i> Install app'; b.onclick = function (e) { e.preventDefault(); sheet(false); }; return b; }
    function ready() {
      document.body.appendChild(ov); ov.addEventListener('click', function (e) { if (e.target === ov) ov.classList.remove('show'); });
      if (standalone) { document.body.classList.add('is-app'); return; }
      setTimeout(maybeAuto, 2500);
      var foot = document.querySelector('.foot'); if (foot) { var w = document.createElement('div'); w.style.cssText = 'text-align:center;margin:0 0 10px'; w.appendChild(mk()); foot.parentNode.insertBefore(w, foot); }
      var out = document.querySelector('.mgw-out'); if (out) { var b2 = mk(); b2.style.margin = '0 0 8px'; b2.style.width = '100%'; b2.style.justifyContent = 'center'; out.parentNode.insertBefore(b2, out); }
      var more = document.querySelector('.stf-more'); if (more) { var b3 = mk(); b3.style.gridColumn = '1/-1'; b3.style.justifyContent = 'center'; more.insertBefore(b3, more.firstChild); }
    }
    if (document.body) ready(); else document.addEventListener('DOMContentLoaded', ready);
  })();
})();
