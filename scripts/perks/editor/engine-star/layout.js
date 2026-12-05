// The Engine Star's 3D layout: client/enginestar/EngineStarLayout.java (and EngineStarScene#classAnchor)
// in JavaScript, plus its inverse for the editor's move gizmo. Pure: no DOM. layout-fixture.json holds
// the expected positions; test_layout.mjs checks this file against it and EngineStarLayoutFixtureTest
// checks the Java, so the two can't drift apart.

export const CENTRE = 400.0;
export const EDGE = 290.0;
export const CLASS_TILT = 0.9;
export const CLASS_STEP = 2.4;
export const JITTER = 0.5;
/** Blocks from the cluster's centre to the edge of the sky (EngineStarScene.RADIUS). */
export const RADIUS = 2.0;
/** EngineStarScene.CLASS_LABEL_OUT: a class's name sits this far past its furthest perk. */
export const CLASS_LABEL_OUT = 0.22;
export const ROOT = 'root';

/** 0..1, fixed per id: Java's String hash (32-bit, wrapping) read unsigned, mod 1000. */
export function jitter(id) {
  let h = 0;
  for (let i = 0; i < id.length; i++) h = (Math.imul(h, 31) + id.charCodeAt(i)) | 0;
  return (h >>> 0) % 1000 / 1000;
}

/** Class id → its index in tree.classes (the order tree.json lists them). */
export function classIndex(tree) {
  const out = new Map();
  tree.classes.forEach((c, i) => out.set(c.id, i));
  return out;
}

/** The class's lean plus this perk's own jitter; 0 for a perk with no (known) class. */
export function tilt(perk, index) {
  const ci = perk.cls == null ? undefined : index.get(perk.cls);
  if (ci === undefined) return 0;
  return Math.sin(ci * CLASS_STEP) * CLASS_TILT + (jitter(perk.id) - 0.5) * JITTER;
}

/** Unit position [x, y(up), z] of one perk, about 1 at the edge of the sky. */
export function place(perk, index) {
  if (perk.id === ROOT) return [0, 0, 0];
  if (perk.at3d) return perk.at3d.map(v => v / EDGE); // its own 3D place, free of the flat map
  const x = (perk.x - CENTRE) / EDGE, z = (perk.y - CENTRE) / EDGE;
  const r = Math.hypot(x, z);
  const lift = (perk.lift || 0) / EDGE;
  if (r < 1.0e-6) return [0, lift, 0];
  const t = tilt(perk, index), flat = Math.cos(t);
  return [x * flat, r * Math.sin(t) + lift, z * flat];
}

/** Every perk's unit position, by id. */
export function layout(tree) {
  const index = classIndex(tree);
  const out = new Map();
  for (const p of tree.perks) out.set(p.id, place(p, index));
  return out;
}

/** Where a class's name hangs (unit space), or null for a class with no perks. */
export function classAnchor(tree, positions, classId) {
  let sx = 0, sy = 0, sz = 0, far = 0, n = 0;
  for (const p of tree.perks) {
    if (p.cls !== classId) continue;
    const u = positions.get(p.id);
    if (!u) continue;
    sx += u[0]; sy += u[1]; sz += u[2];
    far = Math.max(far, Math.hypot(u[0], u[1], u[2]));
    n++;
  }
  const len = Math.hypot(sx, sy, sz);
  if (n === 0 || len < 1.0e-6) return null;
  const r = far + CLASS_LABEL_OUT;
  return [sx / len * r, sy / len * r, sz / len * r];
}

/**
 * The tree fields that put {@code perk} at unit position {@code q}: x/y from the horizontal part (undoing the
 * class tilt's flattening), lift for whatever height the tilt doesn't give. Exact inverse of {@link place}
 * (the tilt depends only on the perk's id and class, never on where it is).
 */
export function unplace(perk, index, q) {
  const t = tilt(perk, index), flat = Math.cos(t);
  const x = q[0] / flat, z = q[2] / flat;
  const r = Math.hypot(x, z);
  return { x: CENTRE + x * EDGE, y: CENTRE + z * EDGE, lift: (q[1] - r * Math.sin(t)) * EDGE };
}

/**
 * The tree fields a move in the 3D editor saves for a star placed at unit position {@code q}: always its own
 * 3D place ({@code at3d}, map units), never x/y or lift. x/y are the flat map the 2D perks menu, the sky, the
 * nap and the perks page draw, so moving a star in 3D must leave them alone.
 */
export function moveTo(q) {
  return { at3d: q.map(v => v * EDGE) };
}
