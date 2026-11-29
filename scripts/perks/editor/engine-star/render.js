// Draws the Engine Star on a canvas the way client/enginestar/EngineStarRenderer.java draws it in game:
// camera-facing discs, tier rays, points rings, path ribbons and class names, far to near, no depth test.
// Sizes are in blocks, so they scale with distance exactly as in game. Constants mirror the Java ones.

import { RADIUS, ROOT, place, classAnchor } from './layout.js';

export const CORE = [0, 0.035, 0.05, 0.06];
const ROOT_CORE = 0.014, HALO = 2.6, ACTIVE_HALO = 1.5;
const SPARK_LENGTH = 0.08, SPARK_WIDTH = 0.012, STAR_LONG = 0.13, STAR_SHORT = 0.075, STAR_WIDTH = 0.014;
const STAR_TURN_MS = 25000, LINE_WIDTH = 0.008, ACTIVE_LINE_SCALE = 1.8, DASH = 0.06;
const PATH_ALPHA = { active: 240, open: 70, closed: 28 };
const RING_GAP = 0.006, RING_OUT = 0.03, RING_FULL_WIDTH = 0.014, RING_EMPTY_WIDTH = 0.004, RING_SLOTS = 10;
const FADE_OPEN = 0.3, FADE_CLOSED = 0.1;
const STAR_TEXT_SCALE = 0.014, CLASS_TEXT_SCALE = 0.016, POINTS_TEXT_SCALE = 0.010, FONT_PX = 9;
export const TOO_CLOSE = 0.3;
const GOLD = 0xE4B95A, LOCKED = 0x4A5068, SHADOW_RGB = 0x070B16;
const LINE = { active: 0xFFD98A, open: 0xE4B95A, closed: 0x46527A };
export const FOV_DEG = 70;

/** EngineStarRenderer.CLASS_COLOURS: the cluster's own brighter class colours. */
export const CLASS_COLOURS = {
  c0: 0xE04BFF, c3: 0xFF5FA8, c4: 0xFFD21F, c5: 0x9BE22D, c6: 0x1FD18A, c7: 0xFF8A1F,
  c8: 0x3B7BFF, c9: 0xFF3B3B, cbuilder: 0xF2F2F2, calchemist: 0x19D3FF, cwarlock: 0x8A4BFF,
};

/** EngineStarStyle: palette, shadow scale, shadow alpha, glow added on, glow strength, outline. */
export const STYLES = {
  dusk: ['distinct', 2.6, 150, true, 1.0, 'none'],
  glow: ['distinct', 0, 0, true, 1.0, 'none'],
  ink: ['distinct', 1.7, 200, true, 0.0, 'dark'],
  neon: ['distinct', 2.0, 120, true, 1.6, 'white'],
  pastel: ['menu', 2.6, 150, true, 1.0, 'none'],
  porthole: ['distinct', 5.5, 215, true, 1.0, 'none'],
  starlight: ['white_core', 2.2, 120, true, 1.4, 'none'],
  halo: ['distinct', 0, 0, false, 0.8, 'dark'],
};

const rgba = (rgb, a) => `rgba(${rgb >> 16 & 255},${rgb >> 8 & 255},${rgb & 255},${Math.max(0, Math.min(1, a))})`;
const hex = s => parseInt(String(s).replace('#', ''), 16);

/** Unit layout position → world blocks round the Engine, spun about the vertical like EngineStarScene. */
export function toWorld(u, spin) {
  const c = Math.cos(spin), s = Math.sin(spin);
  return [(u[0] * c - u[2] * s) * RADIUS, u[1] * RADIUS, (u[0] * s + u[2] * c) * RADIUS];
}

export function fromWorld(w, spin) {
  const c = Math.cos(-spin), s = Math.sin(-spin);
  const x = w[0] / RADIUS, z = w[2] / RADIUS;
  return [x * c - z * s, w[1] / RADIUS, x * s + z * c];
}

/**
 * The camera: orbiting a point (The Engine until panned), or standing at it (the player's eye, as in game).
 * {@code view.pan} shifts that point in world blocks.
 */
export function camera(view, canvas) {
  const cy = Math.cos(view.yaw), sy = Math.sin(view.yaw), cp = Math.cos(view.pitch), sp = Math.sin(view.pitch);
  const f = [-sy * cp, -sp, -cy * cp];
  const pan = view.pan || [0, 0, 0], back = view.mode === 'eye' ? 0 : view.dist;
  const eye = [pan[0] - f[0] * back, pan[1] - f[1] * back, pan[2] - f[2] * back];
  const r = [cy, 0, -sy];
  const u = [r[1] * f[2] - r[2] * f[1], r[2] * f[0] - r[0] * f[2], r[0] * f[1] - r[1] * f[0]];
  const focal = canvas.height / 2 / Math.tan(FOV_DEG / 2 * Math.PI / 180);
  return { eye, f, r, u, focal, w: canvas.width, h: canvas.height };
}

/** World point → screen {x, y, s (pixels per block there), dist}, or null behind the eye. */
export function project(p, cam) {
  const d = [p[0] - cam.eye[0], p[1] - cam.eye[1], p[2] - cam.eye[2]];
  const z = d[0] * cam.f[0] + d[1] * cam.f[1] + d[2] * cam.f[2];
  if (z < 0.05) return null;
  const s = cam.focal / z;
  return {
    x: cam.w / 2 + (d[0] * cam.r[0] + d[1] * cam.r[1] + d[2] * cam.r[2]) * s,
    y: cam.h / 2 - (d[0] * cam.u[0] + d[1] * cam.u[1] + d[2] * cam.u[2]) * s,
    s, dist: Math.hypot(d[0], d[1], d[2]),
  };
}

/** Screen pixel → world ray direction from the eye. */
export function ray(cam, px, py) {
  const dx = (px - cam.w / 2) / cam.focal, dy = -(py - cam.h / 2) / cam.focal;
  return [0, 1, 2].map(i => cam.f[i] + cam.r[i] * dx + cam.u[i] * dy);
}

/** A perk's points and unlock level for the preview state (the game reads these from the player). */
export function preview(state, perk) {
  if (perk.id === ROOT) return { points: 0, level: 0, lit: true };
  if (state === 'fresh') return { points: 0, level: 0, lit: perk.tier === 1 };
  if (state === 'unlocked') return { points: 0, level: perk.tier, lit: true };
  if (state === 'some') return { points: perk.tier === 1 ? 1 : 0, level: perk.tier, lit: true };
  return { points: perk.tier, level: perk.tier, lit: true };
}

const isActive = (state, perk) => perk.id === ROOT || preview(state, perk).points > 0;

function colourOf(tree, perk, style) {
  if (perk.id === ROOT || perk.cls == null) return GOLD;
  const own = style[0] === 'menu' ? undefined : CLASS_COLOURS[perk.cls];
  if (own !== undefined) return own;
  const c = tree.classes.find(k => k.id === perk.cls);
  return c ? hex(c.color) : 0x888888;
}

function disc(g, x, y, r, rgb, a0, a1, fade) {
  if (r <= 0) return;
  const grad = g.createRadialGradient(x, y, 0, x, y, r);
  grad.addColorStop(0, rgba(rgb, a0 / 255 * fade));
  grad.addColorStop(1, rgba(rgb, a1 / 255 * fade));
  g.fillStyle = grad;
  g.beginPath();
  g.arc(x, y, Math.max(r, 0.4), 0, Math.PI * 2);
  g.fill();
}

// rim angles as the game's: 0 = camera's left... a point at angle a sits at (-cos a, -sin a) on screen
const rim = (x, y, r, a) => [x - Math.cos(a) * r, y - Math.sin(a) * r];

function rays(g, at, s, tier, rgb, alpha, focus, now, fade) {
  if (tier < 2) return;
  const n = tier === 2 ? 4 : 8;
  const turn = tier === 2 ? Math.PI / 4 : now / STAR_TURN_MS * Math.PI * 2 % (Math.PI * 2);
  const width = (tier === 2 ? SPARK_WIDTH : STAR_WIDTH) * s, reach = focus ? 1.25 : 1.0;
  for (let i = 0; i < n; i++) {
    const a = turn + i * Math.PI * 2 / n;
    const len = (tier === 2 ? SPARK_LENGTH : i % 2 === 0 ? STAR_LONG : STAR_SHORT) * reach * s;
    const tip = rim(at.x, at.y, len, a), l = rim(at.x, at.y, width, a + Math.PI / 2), r = rim(at.x, at.y, width, a - Math.PI / 2);
    const grad = g.createLinearGradient(at.x, at.y, tip[0], tip[1]);
    grad.addColorStop(0, rgba(rgb, alpha / 255 * fade));
    grad.addColorStop(1, rgba(rgb, 0));
    g.fillStyle = grad;
    g.beginPath(); g.moveTo(l[0], l[1]); g.lineTo(tip[0], tip[1]); g.lineTo(r[0], r[1]); g.closePath(); g.fill();
  }
}

function arc(g, x, y, inner, outer, from, to, rgb, alpha, fade) {
  // screen angle for rim angle a is a + PI (x -cos, y -sin), and canvas arcs run the same way round
  g.fillStyle = rgba(rgb, alpha / 255 * fade);
  g.beginPath();
  g.arc(x, y, outer, from + Math.PI, to + Math.PI);
  g.arc(x, y, inner, to + Math.PI, from + Math.PI, true);
  g.closePath();
  g.fill();
}

function pointsRing(g, at, s, core, rgb, points, level, fade) {
  if (level <= 0) return;
  const slots = Math.max(RING_SLOTS, level), radius = core + RING_OUT, slot = Math.PI * 2 / slots;
  const gap = Math.min(RING_GAP / radius, slot * 0.3), half = RING_FULL_WIDTH / 2, edge = RING_EMPTY_WIDTH;
  for (let i = 0; i < level; i++) {
    const a0 = Math.PI / 2 + i * slot + gap / 2, a1 = Math.PI / 2 + (i + 1) * slot - gap / 2;
    if (i < points) {
      arc(g, at.x, at.y, (radius - half) * s, (radius + half) * s, a0, a1, rgb, 255, fade);
    } else {
      const tick = edge / radius;
      arc(g, at.x, at.y, (radius + half - edge) * s, (radius + half) * s, a0, a1, rgb, 200, fade);
      arc(g, at.x, at.y, (radius - half) * s, (radius - half + edge) * s, a0, a1, rgb, 200, fade);
      arc(g, at.x, at.y, (radius - half) * s, (radius + half) * s, a0, a0 + tick, rgb, 200, fade);
      arc(g, at.x, at.y, (radius - half) * s, (radius + half) * s, a1 - tick, a1, rgb, 200, fade);
    }
  }
}

function label(g, at, s, text, rgb, scale, liftBlocks) {
  const px = FONT_PX * scale * s;
  if (px < 4) return;
  g.font = `${px}px "Minecraft", ui-monospace, monospace`;
  const w = g.measureText(text).width, y = at.y - liftBlocks * s;
  g.fillStyle = 'rgba(7,11,22,0.82)';
  g.fillRect(at.x - w / 2 - px * 0.15, y - px * 0.6, w + px * 0.3, px * 1.15);
  g.fillStyle = rgba(rgb, 1);
  g.textBaseline = 'middle';
  g.fillText(text, at.x - w / 2, y);
}

/** The editor's mark on a star that moves with the selected one (not drawn in game). */
function branchRing(g, at, r) {
  g.globalCompositeOperation = 'source-over';
  g.strokeStyle = 'rgba(255,255,255,0.75)';
  g.lineWidth = Math.max(1, r * 0.12);
  g.setLineDash([r * 0.35, r * 0.25]);
  g.beginPath(); g.arc(at.x, at.y, Math.max(r, 5), 0, Math.PI * 2); g.stroke();
  g.setLineDash([]);
}

/** Everything for one frame. Returns the screen positions (by perk id) for picking. */
export function draw(g, tree, opts) {
  const { cam, spin, state, styleId, selected, hovered, now } = opts;
  const carried = opts.branch || new Set();
  const style = STYLES[styleId] || STYLES.dusk;
  const perks = new Map(tree.perks.map(p => [p.id, p]));
  const index = new Map(tree.classes.map((c, i) => [c.id, i]));
  const world = new Map(), screen = new Map();
  for (const p of tree.perks) {
    const w = toWorld(place(p, index), spin);
    world.set(p.id, w);
    const at = project(w, cam);
    if (at) screen.set(p.id, at);
  }
  const inEye = id => opts.view === 'eye' && screen.get(id) && screen.get(id).dist < TOO_CLOSE;

  for (const l of tree.links) {
    const a = screen.get(l.a), b = screen.get(l.b);
    if (!a || !b || inEye(l.a) || inEye(l.b)) continue;
    const aOn = isActive(state, perks.get(l.a)), bOn = isActive(state, perks.get(l.b));
    const path = aOn && bOn ? 'active' : aOn || bOn ? 'open' : 'closed';
    const dashed = l.kind === 'cross' && path !== 'active';
    const alpha = PATH_ALPHA[path] / (dashed ? 2 : 1);
    const s = (a.s + b.s) / 2;
    g.strokeStyle = rgba(LINE[path], alpha / 255);
    g.lineWidth = Math.max(0.6, LINE_WIDTH * (path === 'active' ? ACTIVE_LINE_SCALE : 1) * s);
    g.setLineDash(dashed ? [DASH * s, DASH * s] : []);
    g.beginPath(); g.moveTo(a.x, a.y); g.lineTo(b.x, b.y); g.stroke();
  }
  g.setLineDash([]);

  const items = [];
  for (const p of tree.perks) if (screen.has(p.id) && !inEye(p.id)) items.push({ d: screen.get(p.id).dist, p });
  const positions = new Map(tree.perks.map(p => [p.id, place(p, index)]));
  for (const c of tree.classes) {
    const u = classAnchor(tree, positions, c.id);
    const at = u && project(toWorld(u, spin), cam);
    if (at) items.push({ d: at.dist, c, at });
  }
  items.sort((x, y) => y.d - x.d);
  for (const it of items) {
    if (it.p) {
      const at = screen.get(it.p.id);
      drawStar(g, tree, it.p, at, style, state, it.p.id === selected, it.p.id === hovered, now);
      if (carried.has(it.p.id)) branchRing(g, at, CORE[Math.max(1, Math.min(3, it.p.tier))] * 1.9 * at.s);
    }
    else label(g, it.at, it.at.s, it.c.name, style[0] === 'menu' ? hex(it.c.color) : CLASS_COLOURS[it.c.id] ?? hex(it.c.color), CLASS_TEXT_SCALE, 0);
  }
  g.globalCompositeOperation = 'source-over';
  return { screen, world };

  function drawStar(g2, t, p, at, sty, st, isSel, isHov, time) {
    const pv = preview(st, p), active = isActive(st, p), lit = pv.lit, root = p.id === ROOT;
    const rgb = root ? GOLD : lit ? colourOf(t, p, sty) : LOCKED;
    const coreRgb = sty[0] === 'white_core' && lit && !root ? 0xFFFFFF : rgb;
    const s = at.s, core = (root ? ROOT_CORE : CORE[Math.max(1, Math.min(3, p.tier))]);
    const nextToActive = t.links.some(l => (l.a === p.id && isActive(st, perks.get(l.b))) || (l.b === p.id && isActive(st, perks.get(l.a))));
    const fade = root || active ? 1 : nextToActive ? FADE_OPEN : FADE_CLOSED;
    const focus = isSel || isHov;
    g2.globalCompositeOperation = 'source-over';
    if (sty[2] > 0 && active) disc(g2, at.x, at.y, core * sty[1] * s, SHADOW_RGB, sty[2], 0, fade);
    if (sty[4] > 0 && !root) {
      g2.globalCompositeOperation = sty[3] ? 'lighter' : 'source-over';
      const halo = core * HALO * (active ? ACTIVE_HALO : 1) * (focus ? 1.3 : 1);
      disc(g2, at.x, at.y, halo * s, rgb, Math.min(255, (lit ? (active ? 110 : 60) : 25) * sty[4]), 0, fade);
      rays(g2, at, s, p.tier, rgb, Math.min(255, (lit ? 240 : 90) * Math.min(1, sty[4])), focus, time, fade);
      g2.globalCompositeOperation = 'source-over';
    }
    if (isSel) disc(g2, at.x, at.y, core * 1.6 * s, 0xFFFFFF, 220, 220, fade);
    if (sty[5] === 'white' || (sty[5] === 'dark' && active)) {
      disc(g2, at.x, at.y, core * 1.35 * s, sty[5] === 'dark' ? SHADOW_RGB : 0xFFFFFF, 255, 255, fade);
    }
    if (sty[4] <= 0 && !root) rays(g2, at, s, p.tier, rgb, lit ? 255 : 120, focus, time, fade);
    disc(g2, at.x, at.y, core * s, coreRgb, 255, 255, fade);
    if (lit && !root) {
      const whole = fade === FADE_OPEN;
      disc(g2, at.x, at.y, core * 0.45 * s, 0xFFFFFF, whole ? 255 : 210, whole ? 255 : 210, whole ? 1 : fade);
    }
    if (!root) pointsRing(g2, at, s, core, rgb, pv.points, pv.level, fade);
    if (focus) {
      label(g2, at, s, p.name, 0xFFFFFF, STAR_TEXT_SCALE, STAR_LONG + 0.08);
      if (pv.level > 0) label(g2, at, s, `${pv.points} / ${pv.level}`, 0xFFD46B, POINTS_TEXT_SCALE, STAR_LONG - 0.02);
    }
  }
}
