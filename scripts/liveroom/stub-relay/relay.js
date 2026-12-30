'use strict';
// The relay: a pairing queue plus a blind forwarder. One process, no dependencies.
//   node relay.js <udpPort> <tcpPort>
// UDP and TCP run side by side only so the benchmark can compare them; a real one ships one transport.
const dgram = require('dgram');
const net = require('net');
const crypto = require('crypto');
const P = require('./proto');

const udpPort = Number(process.argv[2] || 47000);
const tcpPort = Number(process.argv[3] || 47001);
const IDLE_MS = 3000;          // no packet from a side for this long = it dropped
const RATE_PER_SEC = 60;       // packets a side may send per second (20 poses + events + headroom)
const MAX_BYTES = 600;         // biggest datagram the relay forwards

const sessions = new Map();    // sid -> { sides: [peer, peer] }
const waiting = new Map();     // "build:roomSet" -> [{ peer, join }]
let forwarded = 0, dropped = 0;

// A peer is one game server's connection: { send(buf), key, last, tokens, tokenAt }
function allow(peer, now) {
  const add = (now - peer.tokenAt) * RATE_PER_SEC / 1000;
  peer.tokens = Math.min(RATE_PER_SEC, peer.tokens + add); peer.tokenAt = now;
  if (peer.tokens < 1) return false;
  peer.tokens -= 1; return true;
}

function onJoin(peer, buf) {
  const j = P.parseJoin(buf);
  const key = j.build + ':' + j.roomSet;
  const list = waiting.get(key) || [];
  // Pairing rule for the prototype: first in the same build + room set. The real one sorts by the
  // opaque keys and picks the relay region with the lowest summed ping from both sides' ping tables.
  const other = list.find(w => w.peer !== peer && !w.join.ticket.equals(j.ticket));
  if (!other) {
    if (!list.some(w => w.peer === peer)) list.push({ peer, join: j });
    waiting.set(key, list);
    peer.send(P.header(P.T.QUEUED, 0, 0, 0n));
    return;
  }
  waiting.set(key, list.filter(w => w !== other));
  const sid = crypto.randomBytes(8).readBigUInt64BE();
  const seed = crypto.randomBytes(4).readUInt32BE();
  sessions.set(sid, { sides: [other.peer, peer] });
  other.peer.sid = sid; peer.sid = sid;
  other.peer.send(P.matched(sid, 0, 1, seed));
  peer.send(P.matched(sid, 1, 1, seed));
}

function end(sid, goneSide) {
  const s = sessions.get(sid); if (!s) return;
  sessions.delete(sid);
  const stay = s.sides[1 - goneSide];
  if (stay) stay.send(P.header(P.T.PEER_GONE, 0, 0, sid));
}

function handle(peer, buf) {
  const now = Date.now();
  const h = P.parseHeader(buf);
  if (!h || buf.length > MAX_BYTES) { dropped++; return; }
  if (!allow(peer, now)) { dropped++; return; }
  peer.last = now;
  if (h.type === P.T.PING) { const r = Buffer.from(buf); r[0] = P.T.PONG; peer.send(r); return; }
  if (h.type === P.T.JOIN) { onJoin(peer, buf); return; }
  const s = sessions.get(h.sid);
  if (!s) { dropped++; return; }
  const side = h.flags & 1;
  // The side must be the connection that was matched. (UDP: same source address. A real relay would
  // also check a short MAC so a roaming NAT address can be re-learned safely.)
  if (s.sides[side] !== peer) { dropped++; return; }
  if (h.type === P.T.LEAVE) { end(h.sid, side); return; }
  s.sides[1 - side].send(buf);
  forwarded++;
}

setInterval(() => {
  const now = Date.now();
  for (const [sid, s] of sessions) {
    for (let i = 0; i < 2; i++) if (now - s.sides[i].last > IDLE_MS) { end(sid, i); break; }
  }
}, 500).unref();

// ---- UDP ----
const udp = dgram.createSocket('udp4');
const udpPeers = new Map();
udp.on('message', (buf, r) => {
  const key = r.address + ':' + r.port;
  let peer = udpPeers.get(key);
  if (!peer) {
    peer = { key, last: Date.now(), tokens: RATE_PER_SEC, tokenAt: Date.now(),
             send: b => udp.send(b, r.port, r.address) };
    udpPeers.set(key, peer);
  }
  handle(peer, buf);
});
udp.bind(udpPort, '127.0.0.1');

// ---- TCP (u16 length prefix; a WebSocket would add 2-8 bytes a frame and behave the same) ----
net.createServer(sock => {
  sock.setNoDelay(true);
  const peer = { key: 'tcp', last: Date.now(), tokens: RATE_PER_SEC, tokenAt: Date.now(),
                 send: b => { if (!sock.destroyed) { const l = Buffer.alloc(2); l.writeUInt16BE(b.length); sock.write(Buffer.concat([l, b])); } } };
  let acc = Buffer.alloc(0);
  sock.on('data', d => {
    acc = acc.length ? Buffer.concat([acc, d]) : d;
    while (acc.length >= 2) {
      const n = acc.readUInt16BE(0);
      if (acc.length < 2 + n) break;
      handle(peer, acc.subarray(2, 2 + n));
      acc = acc.subarray(2 + n);
    }
  });
  sock.on('error', () => {});
  sock.on('close', () => { peer.last = 0; });
}).listen(tcpPort, '127.0.0.1', () => { if (process.send) process.send({ ready: true }); });

process.on('message', m => {
  if (m === 'stats') process.send({ forwarded, dropped, sessions: sessions.size, rss: process.memoryUsage().rss, cpu: process.cpuUsage() });
});
