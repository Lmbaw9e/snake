// Snake server: tracks every device that plays (name, IP, best score, online/offline, time played)
// and serves a password-protected dashboard. No dependencies, needs Node.js 14+.
//
//   node server.js                         -> port 3000, random dashboard password printed at startup
//   ADMIN_PASSWORD=mysecret node server.js -> fixed dashboard password
//   PORT=8080 node server.js               -> custom port
//
// Used by the app (no password):
//   POST /heartbeat  {deviceId, deviceName, bestScore}   sent every ~15 s while the app is open
//   POST /scores     {deviceId, deviceName, score}       sent when a game ends
//   GET  /scores/top                                      top 10 best scores (names only)
// Used by you (password: user "admin"):
//   GET  /            dashboard page
//   GET  /players     same data as JSON

require('./multiplayer');
const http = require('http');
const fs = require('fs');
const path = require('path');
const crypto = require('crypto');

const PORT = process.env.PORT || 3000;
const DB_FILE = path.join(__dirname, 'players.json');
const ADMIN_PASSWORD = process.env.ADMIN_PASSWORD || crypto.randomBytes(6).toString('hex');
const ONLINE_WINDOW_MS = 45 * 1000;   // online if a heartbeat arrived in the last 45 s
const MAX_COUNTED_GAP_MS = 45 * 1000; // gaps longer than this are not counted as play time

let devices = {};
try { devices = JSON.parse(fs.readFileSync(DB_FILE, 'utf8')); } catch { devices = {}; }

let saveQueued = false;
function save() {
  if (saveQueued) return;
  saveQueued = true;
  setTimeout(() => {
    saveQueued = false;
    fs.writeFile(DB_FILE, JSON.stringify(devices, null, 2), () => {});
  }, 3000);
}

function clientIp(req) {
  const fwd = req.headers['x-forwarded-for'];
  if (fwd) return String(fwd).split(',')[0].trim();
  return (req.socket.remoteAddress || '').replace('::ffff:', '');
}

function send(res, status, body, type) {
  res.writeHead(status, { 'Content-Type': type || 'application/json' });
  res.end(typeof body === 'string' ? body : JSON.stringify(body));
}

function isAdmin(req) {
  const h = req.headers.authorization || '';
  if (!h.startsWith('Basic ')) return false;
  const given = Buffer.from(h.slice(6), 'base64').toString();
  const idx = given.indexOf(':');
  const pass = idx >= 0 ? given.slice(idx + 1) : '';
  const a = Buffer.from(pass), b = Buffer.from(ADMIN_PASSWORD);
  return a.length === b.length && crypto.timingSafeEqual(a, b);
}
function askLogin(res) {
  res.writeHead(401, { 'WWW-Authenticate': 'Basic realm="Snake admin"', 'Content-Type': 'text/plain' });
  res.end('Login required');
}

function readJson(req, res, cb) {
  let body = '';
  req.on('data', (c) => { body += c; if (body.length > 10000) req.destroy(); });
  req.on('end', () => {
    try { cb(JSON.parse(body)); } catch { send(res, 400, { error: 'bad request' }); }
  });
}

function getDevice(data, req) {
  const id = String(data.deviceId || '').slice(0, 64);
  if (!/^[A-Za-z0-9-]{8,64}$/.test(id)) return null;
  const now = Date.now();
  const d = devices[id] || (devices[id] = {
    id, name: 'unknown', ip: '', bestScore: 0, totalSeconds: 0, firstSeen: now, lastSeen: 0,
  });
  d.name = String(data.deviceName || d.name).slice(0, 60);
  d.ip = clientIp(req);
  return d;
}

function playersList() {
  const now = Date.now();
  return Object.values(devices)
    .map((d) => ({
      name: d.name, ip: d.ip, bestScore: d.bestScore,
      online: now - d.lastSeen <= ONLINE_WINDOW_MS,
      totalSeconds: Math.round(d.totalSeconds),
      lastSeen: d.lastSeen, firstSeen: d.firstSeen,
    }))
    .sort((a, b) => b.online - a.online || b.bestScore - a.bestScore);
}

const DASHBOARD = `<!doctype html><html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>Snake players</title>
<style>
body{font-family:system-ui,sans-serif;background:#12181a;color:#e8eee8;margin:0;padding:20px}
h1{margin:0 0 14px}table{border-collapse:collapse;width:100%;max-width:1000px}
th,td{padding:10px 12px;text-align:left;border-bottom:1px solid #2a3a30}
th{color:#8fb09a;font-weight:600}.on{color:#5fd16a}.off{color:#888}
</style></head><body><h1>Snake players</h1>
<table><thead><tr><th>Device</th><th>IP</th><th>Best score</th><th>Status</th><th>Time playing</th><th>Last seen</th></tr></thead>
<tbody id="rows"></tbody></table><p id="empty" style="color:#888"></p>
<script>
function fmt(s){var h=Math.floor(s/3600),m=Math.floor(s%3600/60);return h?h+'h '+m+'m':m+'m '+(s%60)+'s';}
function ago(t){if(!t)return'-';var s=Math.round((Date.now()-t)/1000);if(s<60)return s+'s ago';if(s<3600)return Math.round(s/60)+'m ago';if(s<86400)return Math.round(s/3600)+'h ago';return Math.round(s/86400)+'d ago';}
function cell(tr,text,cls){var td=document.createElement('td');td.textContent=text;if(cls)td.className=cls;tr.appendChild(td);}
function load(){fetch('/players').then(function(r){return r.json()}).then(function(list){
 var body=document.getElementById('rows');body.innerHTML='';
 document.getElementById('empty').textContent=list.length?'':'No devices yet.';
 list.forEach(function(p){var tr=document.createElement('tr');
  cell(tr,p.name);cell(tr,p.ip);cell(tr,p.bestScore);
  cell(tr,p.online?'Online':'Offline',p.online?'on':'off');
  cell(tr,fmt(p.totalSeconds));cell(tr,p.online?'now':ago(p.lastSeen));body.appendChild(tr);});});}
load();setInterval(load,5000);
</script></body></html>`;

const server = http.createServer((req, res) => {
  const url = req.url.split('?')[0];

  if (req.method === 'GET' && url === '/health') return send(res, 200, { ok: true });

  if (req.method === 'POST' && url === '/heartbeat') {
    return readJson(req, res, (data) => {
      const d = getDevice(data, req);
      if (!d) return send(res, 400, { error: 'invalid device' });
      const now = Date.now();
      const gap = now - d.lastSeen;
      if (d.lastSeen && gap <= MAX_COUNTED_GAP_MS) d.totalSeconds += gap / 1000;
      d.lastSeen = now;
      const best = Number.isInteger(data.bestScore) ? data.bestScore : 0;
      if (best > d.bestScore && best <= 100000) d.bestScore = best;
      save();
      send(res, 200, { ok: true });
    });
  }

  if (req.method === 'POST' && url === '/scores') {
    return readJson(req, res, (data) => {
      const d = getDevice(data, req);
      if (!d) return send(res, 400, { error: 'invalid device' });
      if (!Number.isInteger(data.score) || data.score < 0 || data.score > 100000) {
        return send(res, 400, { error: 'invalid score' });
      }
      if (data.score > d.bestScore) d.bestScore = data.score;
      save();
      send(res, 201, { ok: true });
    });
  }

  if (req.method === 'GET' && url === '/scores/top') {
    const top = Object.values(devices)
      .filter((d) => d.bestScore > 0)
      .sort((a, b) => b.bestScore - a.bestScore)
      .slice(0, 10)
      .map((d) => ({ player: d.name, score: d.bestScore }));
    return send(res, 200, top);
  }

  if (req.method === 'GET' && (url === '/' || url === '/players')) {
    if (!isAdmin(req)) return askLogin(res);
    if (url === '/players') return send(res, 200, playersList());
    return send(res, 200, DASHBOARD, 'text/html; charset=utf-8');
  }

  send(res, 404, { error: 'not found' });
});

server.listen(PORT, '0.0.0.0', () => {
  console.log(`Snake server running on port ${PORT}`);
  console.log(`Dashboard: http://localhost:${PORT}/   user: admin   password: ${ADMIN_PASSWORD}`);
});
