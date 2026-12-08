// Multiplayer snake: one shared room, up to 4 players, no npm packages needed.
// It hooks into your existing server by wrapping http.createServer, so your
// current server.js only needs ONE new line at the very top: require('./multiplayer');
const http = require('http');
const crypto = require('crypto');

const W = 24, H = 24, TICK_MS = 150, MAX_PLAYERS = 4, APPLES = 3;
const COUNTDOWN_MS = 3000, ROUND_END_MS = 5000;
const COLORS = ['#4CAF50', '#2196F3', '#FF9800', '#E91E63'];
const DIRS = { U: [0, -1], D: [0, 1], L: [-1, 0], R: [1, 0] };
const OPP = { U: 'D', D: 'U', L: 'R', R: 'L' };
const STARTS = [
  { x: 4, y: 4, d: 'R' }, { x: W - 5, y: H - 5, d: 'L' },
  { x: W - 5, y: 4, d: 'D' }, { x: 4, y: H - 5, d: 'U' }
];

const players = new Map(); // id -> player
let nextId = 1;
let status = 'waiting';    // waiting | countdown | playing | over
let message = 'Waiting for another player...';
let apples = [];
let timer = null;
let phaseTimeout = null;

// ---------- minimal WebSocket (RFC 6455) ----------
function send(sock, obj) {
  if (!sock.writable) return;
  const data = Buffer.from(JSON.stringify(obj));
  let header;
  if (data.length < 126) header = Buffer.from([0x81, data.length]);
  else if (data.length < 65536) { header = Buffer.alloc(4); header[0] = 0x81; header[1] = 126; header.writeUInt16BE(data.length, 2); }
  else { header = Buffer.alloc(10); header[0] = 0x81; header[1] = 127; header.writeBigUInt64BE(BigInt(data.length), 2); }
  sock.write(Buffer.concat([header, data]));
}

function parseFrames(p, chunk) {
  p.buf = Buffer.concat([p.buf, chunk]);
  while (p.buf.length >= 2) {
    const b = p.buf;
    const opcode = b[0] & 0x0f, masked = (b[1] & 0x80) !== 0;
    let len = b[1] & 0x7f, off = 2;
    if (len === 126) { if (b.length < 4) return; len = b.readUInt16BE(2); off = 4; }
    else if (len === 127) { if (b.length < 10) return; len = Number(b.readBigUInt64BE(2)); off = 10; }
    if (len > 65536) { p.sock.destroy(); return; }
    const maskLen = masked ? 4 : 0;
    if (b.length < off + maskLen + len) return;
    let payload = b.slice(off + maskLen, off + maskLen + len);
    if (masked) {
      const mask = b.slice(off, off + 4);
      payload = Buffer.from(payload.map((v, i) => v ^ mask[i % 4]));
    }
    p.buf = b.slice(off + maskLen + len);
    if (opcode === 0x8) { p.sock.end(); return; }
    if (opcode === 0x9) { p.sock.write(Buffer.concat([Buffer.from([0x8a, payload.length]), payload])); continue; }
    if (opcode === 0x1) { try { onMessage(p, JSON.parse(payload.toString())); } catch (e) {} }
  }
}

// ---------- game ----------
function occupied(x, y) {
  for (const p of players.values()) if (p.body.some(s => s[0] === x && s[1] === y)) return true;
  return apples.some(a => a[0] === x && a[1] === y);
}
function placeApple() {
  for (let i = 0; i < 200; i++) {
    const x = Math.floor(Math.random() * W), y = Math.floor(Math.random() * H);
    if (!occupied(x, y)) { apples.push([x, y]); return; }
  }
}

function broadcast() {
  const snakes = [...players.values()].map(p => ({
    id: p.id, name: p.name, color: p.color, body: p.body, alive: p.alive, score: p.score, playing: p.inRound
  }));
  const countdown = status === 'countdown' ? Math.max(0, Math.ceil((phaseEnd - Date.now()) / 1000)) : 0;
  for (const p of players.values())
    send(p.sock, { t: 'state', w: W, h: H, status, message, countdown, apples, snakes, you: p.id });
}

let phaseEnd = 0;
function setPhase(next, ms, fn) {
  clearTimeout(phaseTimeout);
  status = next; phaseEnd = Date.now() + ms;
  if (fn) phaseTimeout = setTimeout(fn, ms);
}

function maybeStart() {
  if (status === 'playing' || status === 'countdown') return;
  if (players.size >= 2) {
    message = 'Get ready!';
    setPhase('countdown', COUNTDOWN_MS, startRound);
  } else {
    status = 'waiting'; message = 'Waiting for another player...';
  }
  broadcast();
}

function startRound() {
  apples = [];
  let i = 0;
  for (const p of players.values()) {
    const s = STARTS[i++ % STARTS.length];
    p.body = [[s.x, s.y], [s.x - DIRS[s.d][0], s.y - DIRS[s.d][1]], [s.x - 2 * DIRS[s.d][0], s.y - 2 * DIRS[s.d][1]]];
    p.dir = s.d; p.nextDir = s.d; p.alive = true; p.inRound = true; p.score = 0; p.grow = 0;
  }
  for (let k = 0; k < APPLES; k++) placeApple();
  status = 'playing'; message = 'Go!';
  clearInterval(timer);
  timer = setInterval(tick, TICK_MS);
  broadcast();
}

function tick() {
  const active = [...players.values()].filter(p => p.inRound && p.alive);
  const heads = new Map();
  for (const p of active) {
    p.dir = p.nextDir;
    const d = DIRS[p.dir];
    const head = [p.body[0][0] + d[0], p.body[0][1] + d[1]];
    heads.set(p, head);
  }
  const dead = new Set();
  for (const [p, h] of heads) {
    if (h[0] < 0 || h[1] < 0 || h[0] >= W || h[1] >= H) { dead.add(p); continue; }
    for (const q of players.values()) {
      if (!q.inRound || !q.alive) continue;
      // tail will move away unless it is growing, so ignore it
      const body = (q.grow > 0 || apples.some(a => heads.get(q) && a[0] === heads.get(q)[0] && a[1] === heads.get(q)[1]))
        ? q.body : q.body.slice(0, -1);
      if (body.some(s => s[0] === h[0] && s[1] === h[1])) { dead.add(p); break; }
    }
    for (const [o, oh] of heads) if (o !== p && oh[0] === h[0] && oh[1] === h[1]) dead.add(p); // head-on
  }
  for (const [p, h] of heads) {
    if (dead.has(p)) { p.alive = false; continue; }
    p.body.unshift(h);
    const ai = apples.findIndex(a => a[0] === h[0] && a[1] === h[1]);
    if (ai >= 0) { apples.splice(ai, 1); p.score++; placeApple(); }
    else if (p.grow > 0) p.grow--;
    else p.body.pop();
  }
  const alive = [...players.values()].filter(p => p.inRound && p.alive);
  const total = [...players.values()].filter(p => p.inRound).length;
  if (alive.length <= 1 && total >= 2 || total < 2) endRound(alive[0]);
  else broadcast();
}

function endRound(winner) {
  clearInterval(timer); timer = null;
  message = winner ? winner.name + ' wins!' : 'Everyone crashed - draw!';
  setPhase('over', ROUND_END_MS, () => { status = 'waiting'; maybeStart(); });
  broadcast();
}

function onMessage(p, m) {
  if (m.t === 'join') {
    p.name = String(m.name || 'Player').slice(0, 20);
    send(p.sock, { t: 'joined', id: p.id });
    maybeStart();
  } else if (m.t === 'dir' && DIRS[m.d] && p.alive && p.inRound) {
    if (m.d !== OPP[p.dir]) p.nextDir = m.d;
  }
}

function removePlayer(p) {
  if (!players.delete(p.id)) return;
  if (status === 'playing') {
    const total = [...players.values()].filter(q => q.inRound).length;
    if (total < 2) { const w = [...players.values()].find(q => q.inRound && q.alive); endRound(w); return; }
  }
  if (players.size < 2 && status === 'countdown') { clearTimeout(phaseTimeout); status = 'waiting'; message = 'Waiting for another player...'; }
  broadcast();
}

function attach(server) {
  server.on('upgrade', (req, sock) => {
    if (!req.url.startsWith('/play') || !req.headers['sec-websocket-key']) { sock.destroy(); return; }
    if (players.size >= MAX_PLAYERS) {
      sock.write('HTTP/1.1 503 Service Unavailable\r\nConnection: close\r\n\r\nRoom full'); sock.destroy(); return;
    }
    const accept = crypto.createHash('sha1')
      .update(req.headers['sec-websocket-key'] + '258EAFA5-E914-47DA-95CA-C5AB0DC85B11').digest('base64');
    sock.write('HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: ' + accept + '\r\n\r\n');
    const used = new Set([...players.values()].map(q => q.color));
    const p = { id: nextId++, sock, buf: Buffer.alloc(0), name: 'Player', body: [], dir: 'R', nextDir: 'R',
      alive: false, inRound: false, score: 0, grow: 0, color: COLORS.find(c => !used.has(c)) };
    players.set(p.id, p);
    sock.setNoDelay(true);
    sock.on('data', d => parseFrames(p, d));
    sock.on('close', () => removePlayer(p));
    sock.on('error', () => sock.destroy());
  });
}

// Wrap http.createServer so every server created afterwards gets multiplayer support.
const origCreate = http.createServer;
http.createServer = function () { const s = origCreate.apply(this, arguments); attach(s); return s; };
module.exports = { attach };
