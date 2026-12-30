'use strict';
/**
 * A stand-in for the website relay's room ticket route, for two-world-check.sh only.
 *
 *   node scripts/liveroom/ticket-stub.js <port> <issuer.key> <dt-live-relay checkout>
 *
 * Answers POST /dev/live-room/ticket { uuid, name, serverId } in the real route's shape
 * (dp-relay docs/live-rooms.md): { ok, ticket, expiresAt }, signed with the live relay's own ticket
 * code and a throwaway key. It takes any non-empty serverId as proof: the real route checks it with
 * Mojang, which a test with no game cannot do. Each player's FIRST ask is answered 503, so the game's
 * retry is used too. Prints one line per answer, never a ticket.
 */
const http = require('http');
const crypto = require('crypto');
const fs = require('fs');
const path = require('path');

const [port, issuerFile, relayDir] = process.argv.slice(2);
if (!port || !issuerFile || !relayDir) {
  console.error('usage: node ticket-stub.js <port> <issuer.key> <dt-live-relay checkout>');
  process.exit(1);
}
const { signTicket } = require(path.join(relayDir, 'src', 'ticket'));
const issuer = JSON.parse(fs.readFileSync(issuerFile, 'utf8'));
const privateKey = crypto.createPrivateKey(issuer.privateKey);
const scoreKey = Buffer.from(issuer.scoreKey, 'base64');
const LIFE_MS = 5 * 60 * 1000;
const asked = new Set();

function send(res, status, body, note) {
  console.log(`ticket ${status} ${note}`);
  res.writeHead(status, { 'Content-Type': 'application/json', 'Cache-Control': 'no-store' });
  res.end(JSON.stringify(body));
}

http.createServer((req, res) => {
  if (req.url !== '/dev/live-room/ticket') return send(res, 404, { error: 'live_rooms_closed' }, 'wrong path');
  if (req.method !== 'POST') return send(res, 405, { error: 'method_not_allowed' }, 'not a POST');
  const chunks = [];
  req.on('data', (chunk) => chunks.push(chunk));
  req.on('end', () => {
    let rec;
    try {
      rec = JSON.parse(Buffer.concat(chunks).toString('utf8'));
    } catch (_) {
      return send(res, 400, { error: 'bad_request' }, 'not JSON');
    }
    if (!rec || typeof rec.serverId !== 'string' || !rec.serverId) return send(res, 400, { error: 'bad_request' }, 'no proof');
    if (!/^[0-9a-f]{32}$/.test(rec.uuid || '') || !/^[A-Za-z0-9_]{1,16}$/.test(rec.name || '')) {
      return send(res, 403, { error: 'not_proven' }, 'bad player');
    }
    if (!asked.has(rec.uuid)) {
      asked.add(rec.uuid);
      return send(res, 503, { error: 'tickets_unavailable' }, rec.name);
    }
    const expiresAt = Date.now() + LIFE_MS;
    const ticket = signTicket({ uuid: rec.uuid, name: rec.name, expiresMs: expiresAt, score: 5 }, privateKey, scoreKey);
    return send(res, 200, { ok: true, ticket, expiresAt }, rec.name);
  });
}).listen(Number(port), '127.0.0.1', () => console.log(`ticket stub on 127.0.0.1:${port}`));
