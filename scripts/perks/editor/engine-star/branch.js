// A star's branch: the perks further out from The Engine that hang off it, and the turn that carries them
// along when it moves. Pure: no DOM. Used by the editor so moving a star swings its whole branch round the
// Engine with it, as if the branch were rotated about the centre.

import { ROOT } from './layout.js';

/** A solid (requirement) line counts as one step; a dashed (cross) line only when no solid route exists. */
const STEP = { req: 1, cross: 100 };

/**
 * Each perk's distance from The Engine along the lines, solid lines preferred. With {@code onlyClass}, routes
 * run through that class's perks only (its lobe). Perks with no route are left out.
 */
export function depths(tree, onlyClass = undefined) {
  const cls = new Map(tree.perks.map(p => [p.id, p.cls]));
  const out = new Map([[ROOT, 0]]);
  const open = [ROOT];
  while (open.length) {
    open.sort((a, b) => out.get(a) - out.get(b));
    const at = open.shift();
    for (const l of tree.links) {
      if (l.a !== at && l.b !== at) continue;
      const other = l.a === at ? l.b : l.a;
      if (onlyClass !== undefined && cls.get(other) !== onlyClass) continue;
      const d = out.get(at) + (STEP[l.kind] ?? STEP.req);
      if (!out.has(other) || d < out.get(other)) {
        out.set(other, d);
        if (!open.includes(other)) open.push(other);
      }
    }
  }
  return out;
}

/**
 * The perks of {@code id}'s class whose shortest route to The Engine, within the class, runs through
 * {@code id} (not {@code id} itself). A branch stays in its class's lobe: a line on into another class
 * doesn't carry that class along.
 */
export function branchOf(tree, id) {
  const cls = new Map(tree.perks.map(p => [p.id, p.cls]));
  const own = cls.get(id);
  const depth = depths(tree, own);
  if (id === ROOT || !depth.has(id)) return new Set();
  const out = new Set(), todo = [id];
  while (todo.length) {
    const at = todo.pop();
    for (const l of tree.links) {
      if (l.a !== at && l.b !== at) continue;
      const other = l.a === at ? l.b : l.a;
      if (other === id || out.has(other) || !depth.has(other) || cls.get(other) !== own) continue;
      if (depth.get(other) === depth.get(at) + (STEP[l.kind] ?? STEP.req)) {
        out.add(other);
        todo.push(other);
      }
    }
  }
  return out;
}

const norm = v => Math.hypot(v[0], v[1], v[2]);
const cross = (a, b) => [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]];
const dot = (a, b) => a[0] * b[0] + a[1] * b[1] + a[2] * b[2];

/**
 * The turn about The Engine that points {@code from}'s direction at {@code to}'s, as a function on points.
 * Identity when either is at the centre or they point opposite ways (no single turn is the obvious one).
 */
export function turnBetween(from, to) {
  const la = norm(from), lb = norm(to);
  if (la < 1.0e-9 || lb < 1.0e-9) return p => [...p];
  const a = from.map(v => v / la), b = to.map(v => v / lb);
  const c = dot(a, b);
  if (c < -0.999999) return p => [...p];
  const k = cross(a, b), s = norm(k);
  if (s < 1.0e-12) return p => [...p];
  const axis = k.map(v => v / s), angle = Math.atan2(s, c);
  const cos = Math.cos(angle), sin = Math.sin(angle);
  // Rodrigues: p cos + (axis × p) sin + axis (axis · p)(1 − cos)
  return p => {
    const kp = cross(axis, p), d = dot(axis, p) * (1 - cos);
    return [0, 1, 2].map(i => p[i] * cos + kp[i] * sin + axis[i] * d);
  };
}
