'use strict';
// Wire format for the live-room relay prototype. Throwaway code: the sizes are what matter.
//
// Every datagram (UDP) or frame (TCP, after a u16 length prefix) starts with a 12-byte header:
//   u8  type
//   u8  flags      bit0 = side (0 = A, 1 = B), set by the sender once matched
//   u16 seq        per-sender counter, wraps
//   u64 sid        session id from MATCHED; 0 before a match
// The relay reads only this header for anything that has a sid, and forwards the rest untouched.

const HEADER = 12;
const T = {
  PING: 1, PONG: 2,          // region pick: 8-byte body echoed back
  JOIN: 3, QUEUED: 4, MATCHED: 5,
  STATE: 6,                  // pose + reliable events riding along until acked
  LEAVE: 8, PEER_GONE: 9,
};

function header(type, flags, seq, sid) {
  const b = Buffer.alloc(HEADER);
  b[0] = type; b[1] = flags; b.writeUInt16BE(seq & 0xffff, 2); b.writeBigUInt64BE(sid, 4);
  return b;
}
function parseHeader(b) {
  if (b.length < HEADER) return null;
  return { type: b[0], flags: b[1], seq: b.readUInt16BE(2), sid: b.readBigUInt64BE(4) };
}

// JOIN body: ticket(32) build(u32) roomSet(u32) nPings(u8) pings[nPings]{region u8, ms u16} nKeys(u8) keys[i16]
// The ticket stands in for the signed pass dp-relay would hand out; here it is 32 random bytes.
function join({ ticket, build, roomSet, pings, keys }) {
  const b = Buffer.alloc(32 + 4 + 4 + 1 + pings.length * 3 + 1 + keys.length * 2);
  let o = 0;
  ticket.copy(b, o); o += 32;
  b.writeUInt32BE(build >>> 0, o); o += 4;
  b.writeUInt32BE(roomSet >>> 0, o); o += 4;
  b[o++] = pings.length;
  for (const p of pings) { b[o++] = p.region; b.writeUInt16BE(Math.min(65535, p.ms), o); o += 2; }
  b[o++] = keys.length;
  for (const k of keys) { b.writeInt16BE(k, o); o += 2; }
  return Buffer.concat([header(T.JOIN, 0, 0, 0n), b]);
}
function parseJoin(b) {
  let o = HEADER;
  const ticket = b.subarray(o, o + 32); o += 32;
  const build = b.readUInt32BE(o); o += 4;
  const roomSet = b.readUInt32BE(o); o += 4;
  const pings = []; const np = b[o++];
  for (let i = 0; i < np; i++) { pings.push({ region: b[o], ms: b.readUInt16BE(o + 1) }); o += 3; }
  const keys = []; const nk = b[o++];
  for (let i = 0; i < nk; i++) { keys.push(b.readInt16BE(o)); o += 2; }
  return { ticket, build, roomSet, pings, keys };
}

// MATCHED body: side(u8) room(u16) seed(u32)   (the sid is in the header)
function matched(sid, side, room, seed) {
  const b = Buffer.alloc(7);
  b[0] = side; b.writeUInt16BE(room, 1); b.writeUInt32BE(seed >>> 0, 3);
  return Buffer.concat([header(T.MATCHED, side, 0, sid), b]);
}

// STATE body:
//   pose (16 bytes):
//     u32 t        sender clock, 0.1 ms units
//     i16 x,y,z    room-local, 1/128 block  (+-256 blocks, 8 mm steps)
//     i16 yaw      1/182 degree             (65536 per turn)
//     i8  pitch    degrees * 127/90
//     i8  headYaw  offset from body yaw, 1.4 degree steps
//     u8  flags    sneak, sprint, swim, glide, onGround, usingItem, blocking
//     u8  hotbar   selected slot (0-8) | pose enum << 4
//   u16 ackEvent   highest event seq received in order from the peer
//   u8  nEvents
//   events[]: u16 eseq, u8 kind, u8 len, bytes[len]
const POSE = 16;
function state(flags, seq, sid, pose, ackEvent, events) {
  let n = POSE + 3;
  for (const e of events) n += 4 + e.data.length;
  const b = Buffer.alloc(n);
  let o = 0;
  b.writeUInt32BE(pose.t >>> 0, o); o += 4;
  b.writeInt16BE(pose.x, o); b.writeInt16BE(pose.y, o + 2); b.writeInt16BE(pose.z, o + 4); o += 6;
  b.writeInt16BE(pose.yaw, o); o += 2;
  b.writeInt8(pose.pitch, o++); b.writeInt8(pose.headYaw, o++);
  b[o++] = pose.flags; b[o++] = pose.hotbar;
  b.writeUInt16BE(ackEvent & 0xffff, o); o += 2;
  b[o++] = events.length;
  for (const e of events) {
    b.writeUInt16BE(e.eseq & 0xffff, o); b[o + 2] = e.kind; b[o + 3] = e.data.length; o += 4;
    e.data.copy(b, o); o += e.data.length;
  }
  return Buffer.concat([header(T.STATE, flags, seq, sid), b]);
}
function parseState(b) {
  let o = HEADER;
  const pose = {
    t: b.readUInt32BE(o), x: b.readInt16BE(o + 4), y: b.readInt16BE(o + 6), z: b.readInt16BE(o + 8),
    yaw: b.readInt16BE(o + 10), pitch: b.readInt8(o + 12), headYaw: b.readInt8(o + 13),
    flags: b[o + 14], hotbar: b[o + 15],
  };
  o += POSE;
  const ackEvent = b.readUInt16BE(o); o += 2;
  const n = b[o++]; const events = [];
  for (let i = 0; i < n; i++) {
    const eseq = b.readUInt16BE(o), kind = b[o + 2], len = b[o + 3]; o += 4;
    events.push({ eseq, kind, data: b.subarray(o, o + len) }); o += len;
  }
  return { pose, ackEvent, events };
}

// Event kinds and the body sizes the mod side should expect (bytes, before the 4-byte event header).
const EVENT = {
  SWING: { kind: 1, size: 1 },        // hand
  HELD_ITEM: { kind: 2, size: 6 },    // slot u8, item registry id varint (<=3), count u8, enchanted flag
  HIT: { kind: 3, size: 6 },          // target (0 = the other player), damage f32 as u16 x100, knockback yaw i16, crit flag
  BLOCK_EDIT: { kind: 4, size: 8 },   // x,y,z u8 room-local... 3 bytes, block state id varint (<=3), cause u8, pad
  HURT: { kind: 5, size: 3 },         // health after u16 x100, source kind u8
  EQUIP: { kind: 6, size: 16 },       // 4 armour slots + offhand, item ids
  EMOTE_CHAT: { kind: 7, size: 64 },  // optional short text, moderated on each side as normal chat
};

module.exports = { HEADER, POSE, T, EVENT, header, parseHeader, join, parseJoin, matched, state, parseState };
