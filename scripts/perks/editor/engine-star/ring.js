// The editor's "Tier 1 ring": every tier-1 star on one plane through The Engine, all the same distance from
// it, each keeping its compass direction. The plane is tilted {@code tilt} radians from flat, rising towards
// the compass direction {@code lean} (0 = +x on the flat map, turning towards +y). Pure: no DOM.

import { ROOT } from './layout.js';

/** The tier-1 perks (The Engine's first ring). */
export const tierOne = tree => tree.perks.filter(p => p.id !== ROOT && p.tier === 1);

/** Unit normal of the tilted plane. */
export function planeNormal(tilt, lean) {
  // tilt is held inside ±89° by the page, so the plane is never vertical (n[1] > 0)
  return [-Math.sin(tilt) * Math.cos(lean), Math.cos(tilt), -Math.sin(tilt) * Math.sin(lean)];
}

/**
 * Where a star in compass direction {@code from} (any unit-space point; only its x/z direction is read) sits on
 * the plane at distance {@code radius}: straight above or below its flat direction, so the compass direction
 * (and so its look on the flat map) is unchanged.
 */
export function onRing(from, radius, tilt, lean) {
  const h = Math.hypot(from[0], from[2]);
  const d = h < 1.0e-9 ? [1, 0, 0] : [from[0] / h, 0, from[2] / h];
  const n = planeNormal(tilt, lean);
  const p = [d[0], -(n[0] * d[0] + n[2] * d[2]) / n[1], d[2]];
  const len = Math.hypot(p[0], p[1], p[2]);
  return p.map(v => v / len * radius);
}

/** The tier-1 stars' mean distance from The Engine (unit space), for the ring's starting radius. */
export function meanRadius(positions, ids) {
  if (!ids.length) return 0;
  return ids.reduce((sum, id) => sum + Math.hypot(...positions.get(id)), 0) / ids.length;
}
