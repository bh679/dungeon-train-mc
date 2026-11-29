// The move gizmo on the selected star, Unity-style: X (red), Y (green) and Z (blue) arrows, and three plane
// squares (XY, XZ, YZ) in the corner between their two axes, coloured by the axis they're square to and
// flipped to the camera's side, so each sits in the corner you can see. Axes are the cluster's own frame
// (X and Z turn with its spin; Y is up). A drag along an arrow follows the point on that axis nearest the
// mouse ray; a drag on a square follows where the mouse ray meets that plane, so the star tracks the cursor
// in true 3D.
//
// Relative to centre, the three arrows turn to face The Engine instead: Around (red) circles it at the same
// height, Over (green) rises or dips over it, Out (blue) goes straight away from or towards it. Around and Over
// orbit, keeping the star's distance from The Engine; their squares combine two of the three.

import { project, ray } from './render.js';

export const HANDLE_PX = 90;
/** A plane square runs from this far along each of its axes to {@link #PLANE_TO} (fractions of an arrow). */
const PLANE_FROM = 0.12, PLANE_TO = 0.38, PICK_PX = 8;
export const COLOURS = { x: '#ff4d4d', y: '#3fdc6a', z: '#4d8dff' };
/** Each plane square: its two axes and the axis it's square to (its colour, as in Unity). */
export const PLANES = { xy: ['x', 'y', 'z'], xz: ['x', 'z', 'y'], yz: ['y', 'z', 'x'] };

const add = (a, b, k = 1) => [a[0] + b[0] * k, a[1] + b[1] * k, a[2] + b[2] * k];
const sub = (a, b) => [a[0] - b[0], a[1] - b[1], a[2] - b[2]];
const dot = (a, b) => a[0] * b[0] + a[1] * b[1] + a[2] * b[2];

export function axes(spin) {
  const c = Math.cos(spin), s = Math.sin(spin);
  return { x: [c, 0, s], y: [0, 1, 0], z: [-s, 0, c] };
}

const UP = [0, 1, 0];
const norm = a => Math.hypot(a[0], a[1], a[2]);
const unit = a => { const l = norm(a) || 1; return [a[0] / l, a[1] / l, a[2] / l]; };
const cross = (a, b) => [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]];
function rotate(v, k, angle) {
  const c = Math.cos(angle), s = Math.sin(angle), kv = cross(k, v), d = dot(k, v) * (1 - c);
  return [0, 1, 2].map(i => v[i] * c + kv[i] * s + k[i] * d);
}

/** The Engine-centred frame at {@code at}: x Around, y Over, z Out. Null at The Engine itself. */
export function centreAxes(at) {
  if (norm(at) < 1.0e-6) return null;
  const out = unit(at);
  let around = cross(UP, out);
  around = norm(around) < 1.0e-6 ? [0, 0, -1] : unit(around); // straight above or below: any level way round
  return { x: around, y: cross(out, around), z: out };
}

/** Arrow labels for each frame. */
const LABELS = { world: { x: 'X', y: 'Y', z: 'Z' }, centre: { x: 'Around', y: 'Over', z: 'Out' } };

/** Screen geometry of the gizmo at world point {@code at}, or null when the star is behind the eye. */
export function layoutGizmo(at, spin, cam, px = 1, relative = false) {
  const origin = project(at, cam);
  if (!origin) return null;
  const centred = relative ? centreAxes(at) : null;
  const len = HANDLE_PX * px / origin.s, ax = centred ?? axes(spin);
  const tips = {};
  for (const k of ['x', 'y', 'z']) tips[k] = project(add(at, ax[k], len), cam);
  // each square leans into the camera's side of its axes, like Unity's
  const toEye = sub(cam.eye, at), side = {};
  for (const k of ['x', 'y', 'z']) side[k] = dot(ax[k], toEye) < 0 ? -1 : 1;
  const planes = {};
  for (const [name, [a, b]] of Object.entries(PLANES)) {
    const corner = (i, j) => project(add(add(at, ax[a], len * side[a] * i), ax[b], len * side[b] * j), cam);
    const quad = [corner(PLANE_FROM, PLANE_FROM), corner(PLANE_TO, PLANE_FROM), corner(PLANE_TO, PLANE_TO), corner(PLANE_FROM, PLANE_TO)];
    if (quad.every(Boolean)) planes[name] = quad;
  }
  return { at, origin, len, px, axes: ax, tips, planes, relative: !!centred };
}

function segmentDistance(m, a, b) {
  const vx = b.x - a.x, vy = b.y - a.y, l2 = vx * vx + vy * vy || 1;
  const t = Math.max(0, Math.min(1, ((m[0] - a.x) * vx + (m[1] - a.y) * vy) / l2));
  return Math.hypot(a.x + vx * t - m[0], a.y + vy * t - m[1]);
}

function inside(m, poly) {
  let hit = false;
  for (let i = 0, j = poly.length - 1; i < poly.length; j = i++) {
    const a = poly[i], b = poly[j];
    if ((a.y > m[1]) !== (b.y > m[1]) && m[0] < (b.x - a.x) * (m[1] - a.y) / (b.y - a.y) + a.x) hit = !hit;
  }
  return hit;
}

/** Which handle is under screen point m: 'x' | 'y' | 'z' | 'xy' | 'xz' | 'yz' | null. Squares win over arrows. */
export function pickHandle(gizmo, m) {
  if (!gizmo) return null;
  for (const [name, quad] of Object.entries(gizmo.planes)) if (inside(m, quad)) return name;
  let best = null, bestD = PICK_PX * gizmo.px;
  for (const k of ['x', 'y', 'z']) {
    const tip = gizmo.tips[k];
    if (!tip) continue;
    const d = segmentDistance(m, gizmo.origin, tip);
    if (d < bestD) { bestD = d; best = k; }
  }
  return best;
}

/** Parameter along the axis line (origin + t·dir) nearest the mouse ray; null when they're parallel. */
function alongAxis(origin, dir, cam, m) {
  const d = ray(cam, m[0], m[1]), w0 = sub(origin, cam.eye);
  const a = dot(dir, dir), b = dot(dir, d), c = dot(d, d), dd = dot(dir, w0), e = dot(d, w0);
  const den = a * c - b * b;
  if (Math.abs(den) < 1.0e-9) return null;
  return (b * e - c * dd) / den;
}

/** Where the mouse ray meets the plane through {@code at} square to {@code normal}; null when it can't. */
function onPlane(at, normal, cam, m) {
  const d = ray(cam, m[0], m[1]), den = dot(d, normal);
  if (Math.abs(den) < 1.0e-6) return null;
  const t = dot(sub(at, cam.eye), normal) / den;
  return t > 0 ? add(cam.eye, d, t) : null;
}

/** Start a drag on {@code handle}: remembers where on the handle it was grabbed. */
export function beginDrag(gizmo, handle, cam, m) {
  const plane = PLANES[handle];
  const grab = plane ? onPlane(gizmo.at, gizmo.axes[plane[2]], cam, m) : alongAxis(gizmo.at, gizmo.axes[handle], cam, m);
  return grab == null ? null : { handle, start: gizmo.at, axes: gizmo.axes, grab, relative: gizmo.relative };
}

/**
 * The star's new world position for the mouse at m. {@code step} (blocks, 0 = free) snaps the move along
 * each axis, so a snapped move stays on its axes.
 */
export function dragTo(drag, cam, m, step) {
  const straight = straightTo(drag, cam, m, step);
  return straight && drag.relative ? orbitTo(drag, straight) : straight;
}

/**
 * Relative to centre: the straight move read in the centred frame and turned into an orbit. Around turns the
 * star about the vertical through The Engine, Over tips it about the level line across it (both by the arc
 * the move covers, so the star stays under the cursor near the start), Out changes its distance.
 */
function orbitTo(drag, straight) {
  const d = sub(straight, drag.start), r0 = norm(drag.start);
  const around = dot(d, drag.axes.x), over = dot(d, drag.axes.y), out = dot(d, drag.axes.z);
  let p = drag.start;
  const level = Math.hypot(p[0], p[2]);
  if (level > 1.0e-6) p = rotate(p, UP, around / level);
  if (r0 > 1.0e-6) {
    const axis = cross(unit(p), centreAxes(p)?.y ?? UP);
    if (norm(axis) > 1.0e-6) p = rotate(p, unit(axis), over / r0);
  }
  return [0, 1, 2].map(i => unit(p)[i] * Math.max(0.02, r0 + out));
}

function straightTo(drag, cam, m, step) {
  const snap = v => (step > 0 ? Math.round(v / step) * step : v);
  const plane = PLANES[drag.handle];
  if (plane) {
    const [a, b, normal] = plane;
    const hit = onPlane(drag.start, drag.axes[normal], cam, m);
    if (!hit) return null;
    const delta = sub(hit, drag.grab);
    return add(add(drag.start, drag.axes[a], snap(dot(delta, drag.axes[a]))), drag.axes[b], snap(dot(delta, drag.axes[b])));
  }
  const t = alongAxis(drag.start, drag.axes[drag.handle], cam, m);
  return t == null ? null : add(drag.start, drag.axes[drag.handle], snap(t - drag.grab));
}

const rgba = (hex, a) => `rgba(${parseInt(hex.slice(1, 3), 16)},${parseInt(hex.slice(3, 5), 16)},${parseInt(hex.slice(5, 7), 16)},${a})`;

export function drawGizmo(g, gizmo, hot) {
  if (!gizmo) return;
  const o = gizmo.origin, px = gizmo.px;
  for (const [name, quad] of Object.entries(gizmo.planes)) {
    const colour = COLOURS[PLANES[name][2]], lit = hot === name;
    g.fillStyle = lit ? 'rgba(255,255,255,0.75)' : rgba(colour, 0.35);
    g.strokeStyle = lit ? '#ffffff' : rgba(colour, 0.9);
    g.lineWidth = 1.5 * px;
    g.beginPath();
    quad.forEach((v, i) => (i ? g.lineTo(v.x, v.y) : g.moveTo(v.x, v.y)));
    g.closePath();
    g.fill();
    g.stroke();
  }
  for (const k of ['x', 'z', 'y']) {
    const tip = gizmo.tips[k];
    if (!tip) continue;
    const colour = hot === k ? '#ffffff' : COLOURS[k];
    g.strokeStyle = colour;
    g.fillStyle = colour;
    g.lineWidth = (hot === k ? 4 : 2.5) * px;
    g.beginPath(); g.moveTo(o.x, o.y); g.lineTo(tip.x, tip.y); g.stroke();
    const a = Math.atan2(tip.y - o.y, tip.x - o.x);
    g.beginPath();
    g.moveTo(tip.x + Math.cos(a) * 12 * px, tip.y + Math.sin(a) * 12 * px);
    g.lineTo(tip.x + Math.cos(a + 2.5) * 8 * px, tip.y + Math.sin(a + 2.5) * 8 * px);
    g.lineTo(tip.x + Math.cos(a - 2.5) * 8 * px, tip.y + Math.sin(a - 2.5) * 8 * px);
    g.closePath();
    g.fill();
    g.font = `${11 * px}px ui-monospace, monospace`;
    g.textBaseline = 'middle';
    const text = LABELS[gizmo.relative ? 'centre' : 'world'][k];
    g.textAlign = Math.cos(a) < -0.3 ? 'right' : Math.cos(a) > 0.3 ? 'left' : 'center';
    g.fillText(text, tip.x + Math.cos(a) * 18 * px, tip.y + Math.sin(a) * 18 * px);
    g.textAlign = 'left';
  }
}
