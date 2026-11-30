/* Certificate setup page. With HTTPS on, plain http:// only shows this page: it explains how to
   install the PC's certificate and moves to https:// by itself once this device trusts it. */
'use strict';
setLang(navigator.language);
document.documentElement.lang = LANG;
const $ = id => document.getElementById(id);
// from the standard http port 80 the https:// link goes to 443 (or the agent's port if 443 is not open)
let secureUrl = `https://${location.host}/`;
function setSecure(port) {
  if (location.port === '' && port) secureUrl = `https://${location.hostname}${port === 443 ? '' : ':' + port}/`;
  $('suOpen').href = secureUrl;
}
const ua = navigator.userAgent;
const platform = /android/i.test(ua) ? 'android' : /iphone|ipad|ipod/i.test(ua) || (/macintosh/i.test(ua) && navigator.maxTouchPoints > 1) ? 'ios' : 'desktop';

function text(id, key) { $(id).textContent = T(key); }
text('suTitle', 'su.title'); text('suIntro', 'su.intro'); text('suDownload', 'su.download'); text('suAgain', 'su.again');
text('suFpLabel', 'su.fp'); text('suOpen', 'su.open'); text('suOpenHint', 'su.open_hint');

const steps = T('su.' + platform).split('\n');
const ol = document.createElement('ol');
ol.className = 'setup-steps';
steps.forEach(s => { const li = document.createElement('li'); li.textContent = s; ol.appendChild(li); });
$('suSteps').appendChild(ol);

function state(kind, key) { $('suDot').className = 'dot ' + kind; $('suState').textContent = T(key); }

// a request to the https:// address only succeeds when the browser trusts the certificate
async function trusted() {
  try {
    await fetch(secureUrl + 'icon.svg?probe=' + Date.now(), { mode: 'no-cors', cache: 'no-store' });
    return true;
  } catch { return false; }
}

async function check() {
  if (location.protocol === 'https:') { state('ok', 'su.secure'); text('suOpen', 'su.open_dash'); $('suOpenHint').textContent = ''; return; }
  state('wait', 'su.checking');
  if (await trusted()) { state('ok', 'su.ok'); setTimeout(() => location.replace(secureUrl), 600); }
  else state('err', 'su.not');
}

$('suAgain').addEventListener('click', check);
document.addEventListener('visibilitychange', () => { if (document.visibilityState === 'visible') check(); });
setSecure(null);
fetch('/ca.json', { cache: 'no-store' }).then(r => r.json())
  .then(d => { $('suFp').textContent = d.fingerprint || '—'; setSecure(d.port); })
  .catch(() => {}).finally(check);
