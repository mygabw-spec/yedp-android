/**
 * SECURE DOWNLOAD (ported from MYGA) - password prompt for every Word / PDF download (Data Protection).
 *
 *   MygaSecureDownload.fetchAndSave(url, {filename})   download a file from the server, protected with a password you choose
 *   MygaSecureDownload.saveBlob(blob, filename)         protect a file the browser just created, then save it
 *   MygaSecureDownload.ask({filename})                  just the password prompt -> Promise<string|null>
 *
 * The password is only ever sent in a request header / POST body (never in the address), is not stored,
 * and the server never returns the plain file.
 */
(function (w) {
  'use strict';
  if (w.MygaSecureDownload) return;
  var API = 'api/download_protect_api.php';   // not used by YEDF (server-built files only)
  var MIN = 8, MAX = 128;

  function el(tag, attrs, kids) {
    var e = document.createElement(tag);
    Object.keys(attrs || {}).forEach(function (k) {
      if (k === 'text') e.textContent = attrs[k]; else if (k === 'style') e.style.cssText = attrs[k]; else e.setAttribute(k, attrs[k]);
    });
    (kids || []).forEach(function (c) { e.appendChild(c); });
    return e;
  }

  function injectCss() {
    if (document.getElementById('msd-css')) return;
    var s = document.createElement('style'); s.id = 'msd-css';
    s.textContent =
      '.msd-ov{position:fixed;inset:0;background:rgba(13,27,42,.55);display:flex;align-items:center;justify-content:center;z-index:2147483000;padding:16px;font-family:"Source Sans 3",system-ui,-apple-system,Segoe UI,Roboto,Arial,sans-serif}' +
      '.msd-card{background:#fff;color:#1e293b;border-radius:24px;max-width:440px;width:100%;box-shadow:0 20px 60px rgba(0,0,0,.35);overflow:hidden}' +
      '.msd-hd{background:linear-gradient(135deg,#0c688d,#1796c9);color:#fff;padding:16px 20px;display:flex;gap:12px;align-items:center}' +
      '.msd-hd b{font-size:16px}.msd-hd small{display:block;opacity:.75;font-size:12px;margin-top:2px;word-break:break-all}' +
      '.msd-bd{padding:18px 20px}.msd-bd label{display:block;font-size:12.5px;font-weight:600;margin:10px 0 4px}' +
      '.msd-row{position:relative}.msd-row input{width:100%;box-sizing:border-box;padding:10px 64px 10px 12px;border:1px solid #cbd5e1;border-radius:8px;font-size:15px}' +
      '.msd-row input:focus{outline:2px solid #0c688d;border-color:#0c688d}' +
      '.msd-eye{position:absolute;right:6px;top:50%;transform:translateY(-50%);border:0;background:none;color:#0c688d;font-size:12px;cursor:pointer;padding:6px}' +
      '.msd-meter{height:6px;background:#e2e8f0;border-radius:4px;margin-top:8px;overflow:hidden}.msd-meter i{display:block;height:100%;width:0;transition:width .15s,background .15s}' +
      '.msd-ml{font-size:11.5px;color:#64748b;margin-top:4px;min-height:15px}' +
      '.msd-req{list-style:none;margin:8px 0 0;padding:0;font-size:12px;color:#64748b}.msd-req li:before{content:"○ ";}.msd-req li.ok{color:#15803d}.msd-req li.ok:before{content:"● ";}' +
      '.msd-note{background:#e3f1f7;border:1px solid #aed9ea;color:#0a2342;border-radius:8px;padding:9px 11px;font-size:12px;margin-top:14px;line-height:1.45}' +
      '.msd-err{color:#b91c1c;font-size:12.5px;margin-top:8px;min-height:16px}' +
      '.msd-ft{display:flex;gap:10px;justify-content:flex-end;padding:0 20px 18px}' +
      '.msd-btn{border:0;border-radius:999px;padding:10px 20px;font-size:14px;font-weight:600;cursor:pointer}.msd-pri{background:#0c688d;color:#fff}.msd-pri:disabled{opacity:.4;cursor:not-allowed}.msd-sec{background:#e2e8f0;color:#1e293b}' +
      '.msd-busy{background:#fff;border-radius:12px;padding:18px 24px;font-size:14px;box-shadow:0 10px 40px rgba(0,0,0,.3)}';
    document.head.appendChild(s);
  }

  function checks(pw) {
    return {
      len: pw.length >= MIN,
      up: /[A-ZÀ-Þ]/.test(pw) || /\p{Lu}/u.test(pw),
      low: /\p{Ll}/u.test(pw),
      num: /\p{Nd}/u.test(pw)
    };
  }
  function problem(pw) {
    if (pw.length < MIN) return 'At least ' + MIN + ' characters.';
    if (pw.length > MAX) return 'No more than ' + MAX + ' characters.';
    var c = checks(pw);
    if (!c.up || !c.low || !c.num) return 'Use an upper-case letter, a lower-case letter and a number.';
    return '';
  }
  function strength(pw) {
    var s = 0, c = checks(pw);
    if (pw.length >= 8) s++; if (pw.length >= 12) s++; if (pw.length >= 16) s++;
    if (c.up && c.low) s++; if (c.num) s++; if (/[^\p{L}\p{N}]/u.test(pw)) s++;
    s = Math.min(4, Math.max(0, s - 1));
    if (!pw) return ['', '#dc2626', 0];
    return [['Too weak', '#dc2626', 12], ['Weak', '#0a2342', 30], ['Fair', '#0c688d', 55], ['Good', '#1796c9', 80], ['Strong', '#15803d', 100]][s];
  }
  function b64(s) { return btoa(unescape(encodeURIComponent(s))); }

  function ask(opts) {
    opts = opts || {};
    injectCss();
    return new Promise(function (resolve) {
      var pw = el('input', { type: 'password', autocomplete: 'new-password', maxlength: String(MAX), id: 'msd-pw' });
      var pw2 = el('input', { type: 'password', autocomplete: 'new-password', maxlength: String(MAX), id: 'msd-pw2' });
      var eye = el('button', { type: 'button', 'class': 'msd-eye', text: 'Show' });
      var meterBar = el('i'); var meter = el('div', { 'class': 'msd-meter' }, [meterBar]);
      var ml = el('div', { 'class': 'msd-ml' });
      var req = el('ul', { 'class': 'msd-req' }, [el('li', { text: MIN + '+ characters' }), el('li', { text: 'Upper-case letter' }), el('li', { text: 'Lower-case letter' }), el('li', { text: 'Number' })]);
      var err = el('div', { 'class': 'msd-err', role: 'alert' });
      var ok = el('button', { type: 'button', 'class': 'msd-btn msd-pri', text: 'Protect & download' }); ok.disabled = true;
      var cancel = el('button', { type: 'button', 'class': 'msd-btn msd-sec', text: 'Cancel' });
      var card = el('div', { 'class': 'msd-card', role: 'dialog', 'aria-modal': 'true', 'aria-label': 'Protect this download with a password' }, [
        el('div', { 'class': 'msd-hd' }, [el('span', { style: 'font-size:26px', text: '🔒' }),
          el('div', {}, [el('b', { text: 'Protect this download with a password' }), el('small', { text: opts.filename || 'Document' })])]),
        el('div', { 'class': 'msd-bd' }, [
          el('label', { 'for': 'msd-pw', text: 'Choose a password' }), el('div', { 'class': 'msd-row' }, [pw, eye]), meter, ml, req,
          el('label', { 'for': 'msd-pw2', text: 'Confirm password' }), el('div', { 'class': 'msd-row' }, [pw2]), err,
          el('div', { 'class': 'msd-note', text: 'The file is encrypted (AES-256) and can only be opened with this password. Share the password separately — never in the same email or message as the file. It cannot be recovered if it is lost.' })]),
        el('div', { 'class': 'msd-ft' }, [cancel, ok])]);
      var ov = el('div', { 'class': 'msd-ov' }, [card]);
      document.body.appendChild(ov);
      pw.focus();

      function done(v) { document.removeEventListener('keydown', onKey, true); ov.remove(); resolve(v); }
      function update() {
        var v = pw.value, s = strength(v), c = checks(v), lis = req.children;
        meterBar.style.width = s[2] + '%'; meterBar.style.background = s[1]; ml.textContent = v ? s[0] : '';
        [c.len, c.up, c.low, c.num].forEach(function (b, i) { lis[i].className = b ? 'ok' : ''; });
        var p = problem(v), match = v === pw2.value;
        err.textContent = (pw2.value && !match) ? 'The two passwords do not match.' : '';
        ok.disabled = !!p || !match || !pw2.value;
      }
      function submit() { if (!ok.disabled) done(pw.value); }
      function onKey(e) { if (e.key === 'Escape') { e.stopPropagation(); done(null); } else if (e.key === 'Enter') { e.preventDefault(); submit(); } }
      pw.addEventListener('input', update); pw2.addEventListener('input', update);
      eye.addEventListener('click', function () { var t = pw.type === 'password' ? 'text' : 'password'; pw.type = t; pw2.type = t; eye.textContent = t === 'text' ? 'Hide' : 'Show'; });
      ok.addEventListener('click', submit); cancel.addEventListener('click', function () { done(null); });
      document.addEventListener('keydown', onKey, true);
    });
  }

  function busy(msg) {
    injectCss();
    var ov = el('div', { 'class': 'msd-ov' }, [el('div', { 'class': 'msd-busy', text: msg })]);
    document.body.appendChild(ov);
    return function () { ov.remove(); };
  }

  function nameFrom(res, fallback) {
    var cd = res.headers.get('Content-Disposition') || '', m;
    if ((m = /filename\*\s*=\s*UTF-8''([^;]+)/i.exec(cd))) { try { return decodeURIComponent(m[1]); } catch (e) { /* fall through */ } }
    if ((m = /filename\s*=\s*"([^"]+)"/i.exec(cd))) return m[1];
    return fallback || 'download';
  }

  function save(blob, name) {
    if (window.YEDPApp && window.YEDPApp.save) {          // inside the Android app: hand the file to the phone
      var fr = new FileReader();
      fr.onloadend = function () { var d = String(fr.result || ''), i = d.indexOf(','); window.YEDPApp.save(name, blob.type || 'application/octet-stream', i >= 0 ? d.slice(i + 1) : ''); };
      fr.readAsDataURL(blob);
      return;
    }
    var url = URL.createObjectURL(blob), a = document.createElement('a');
    a.href = url; a.download = name; a.style.display = 'none';
    document.body.appendChild(a); a.click();
    setTimeout(function () { URL.revokeObjectURL(url); a.remove(); }, 4000);
  }

  function failMsg(res) {
    return res.text().then(function (t) {
      try { var j = JSON.parse(t); return j.error || j.message || ('Download failed (' + res.status + ').'); } catch (e) { return 'Download failed (' + res.status + ').'; }
    });
  }

  function finish(res, fallbackName) {
    if (!res.ok) return failMsg(res).then(function (m) { throw new Error(m); });
    return res.blob().then(function (b) { var n = nameFrom(res, fallbackName); save(b, n); return { name: n }; });
  }

  // GET a file that the server protects: server answers 428 "password needed" -> we ask -> we repeat the request with the password in a header.
  function fetchAndSave(url, opts) {
    opts = opts || {};
    function go(pw) {
      var h = { 'X-MYGA-Dl': '1' }; if (pw) h['X-MYGA-Dl-Password'] = b64(pw);
      return fetch(url, { credentials: 'same-origin', headers: h, cache: 'no-store' });
    }
    function withPw(name) {
      return ask({ filename: name }).then(function (pw) {
        if (pw === null) return { cancelled: true };
        var stop = busy('Encrypting your file…');
        return go(pw).then(function (r) { return finish(r, name); }).then(function (x) { stop(); return x; }, function (e) { stop(); throw e; });
      });
    }
    if (opts.askFirst) return withPw(opts.filename);
    return go(null).then(function (r) {
      if (r.status === 428) return r.json().then(function (j) { return withPw(j.filename || opts.filename); });
      return finish(r, opts.filename);
    });
  }

  // For files the browser builds itself (client-side Word / PDF): send to the server to be password-protected, then save.
  function saveBlob(blob, filename, opts) {
    return ask({ filename: filename }).then(function (pw) {
      if (pw === null) return { cancelled: true };
      var stop = busy('Encrypting your file…');
      var fd = new FormData(); fd.append('file', blob, filename); fd.append('name', filename); fd.append('password', pw);
      return fetch((opts && opts.api) || API, { method: 'POST', body: fd, credentials: 'same-origin', headers: { 'X-MYGA-Dl': '1' } })
        .then(function (r) { return finish(r, filename); })
        .then(function (x) { stop(); return x; }, function (e) { stop(); throw e; });
    });
  }

  // Used by the stand-alone prompt page that the server shows when a protected file is opened by a plain link.
  function pagePrompt(url, filename, ui) {
    function run() {
      ui.state('Waiting for a password…');
      fetchAndSave(url, { filename: filename, askFirst: true }).then(function (r) {
        if (r.cancelled) ui.state('Download cancelled.', true); else ui.state('Done — "' + r.name + '" was downloaded, protected by your password. Share the password separately from the file.', false, true);
      }, function (e) { ui.state(e.message || 'The file could not be protected.', true); });
    }
    ui.retry(run); run();
  }

  w.MygaSecureDownload = { ask: ask, fetchAndSave: fetchAndSave, saveBlob: saveBlob, pagePrompt: pagePrompt, passwordProblem: problem };
})(window);
