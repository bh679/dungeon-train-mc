// node scripts/perks/editor/engine-star/test_gizmo.mjs
// The move gizmo's drags stay on their handle: an arrow moves along one axis, a square within its plane.
import assert from 'node:assert/strict';
import { camera, project } from './render.js';
import { PLANES, beginDrag, dragTo, layoutGizmo, pickHandle } from './gizmo.js';

const canvas = { width: 1200, height: 800 };
const cam = camera({ mode: 'orbit', yaw: 0.6, pitch: 0.45, dist: 5, pan: [0, 0, 0] }, canvas);
const at = [0.8, 0.3, -0.4], spin = 0.9;
const gizmo = layoutGizmo(at, spin, cam);
const dot = (a, b) => a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
const sub = (a, b) => [a[0] - b[0], a[1] - b[1], a[2] - b[2]];
let n = 0;
const test = (name, fn) => { fn(); n++; console.log(`ok ${name}`); };
const centre = quad => [quad.reduce((s, v) => s + v.x, 0) / 4, quad.reduce((s, v) => s + v.y, 0) / 4];

test('all three plane squares are drawn and picked at their centres', () => {
  for (const name of Object.keys(PLANES)) {
    assert.ok(gizmo.planes[name], name);
    assert.equal(pickHandle(gizmo, centre(gizmo.planes[name])), name);
  }
});

test('a plane drag never moves the star along the axis the plane is square to', () => {
  for (const [name, [, , normal]] of Object.entries(PLANES)) {
    const start = centre(gizmo.planes[name]);
    const drag = beginDrag(gizmo, name, cam, start);
    assert.ok(drag, name);
    const moved = dragTo(drag, cam, [start[0] + 37, start[1] - 23], 0);
    assert.ok(moved, name);
    assert.ok(Math.abs(dot(sub(moved, at), gizmo.axes[normal])) < 1e-9, `${name} kept ${normal}`);
    assert.ok(Math.hypot(...sub(moved, at)) > 1e-3, `${name} moved`);
  }
});

test('an arrow drag moves along its axis only, keeping the grabbed point under the cursor', () => {
  for (const k of ['x', 'y', 'z']) {
    const o = gizmo.origin, tip = gizmo.tips[k];
    const grab = [(o.x + tip.x) / 2, (o.y + tip.y) / 2];
    const drag = beginDrag(gizmo, k, cam, grab);
    const moved = dragTo(drag, cam, [grab[0] + (tip.x - o.x) * 0.5, grab[1] + (tip.y - o.y) * 0.5], 0);
    const d = sub(moved, at), along = dot(d, gizmo.axes[k]);
    assert.ok(Math.hypot(...d.map((v, i) => v - gizmo.axes[k][i] * along)) < 1e-9, `${k} only`);
    // the point grabbed on the arrow stays under the cursor
    const grabbed = moved.map((v, i) => v + gizmo.axes[k][i] * drag.grab);
    const seen = project(grabbed, cam);
    assert.ok(Math.hypot(seen.x - (grab[0] + (tip.x - o.x) * 0.5), seen.y - (grab[1] + (tip.y - o.y) * 0.5)) < 1, `${k} under cursor`);
  }
});

test('relative to centre: Around and Over orbit at the same distance, Out keeps the direction', () => {
  const g2 = layoutGizmo(at, spin, cam, 1, true);
  assert.ok(g2.relative);
  const r0 = Math.hypot(...at), dir0 = at.map(v => v / r0);
  for (const k of ['x', 'y', 'z']) {
    const o = g2.origin, tip = g2.tips[k];
    const grab = [(o.x + tip.x) / 2, (o.y + tip.y) / 2];
    const drag = beginDrag(g2, k, cam, grab);
    const moved = dragTo(drag, cam, [grab[0] + (tip.x - o.x) * 0.6, grab[1] + (tip.y - o.y) * 0.6], 0);
    const r = Math.hypot(...moved);
    if (k === 'z') {
      assert.ok(r > r0 + 1e-3, 'Out moves away');
      moved.forEach((v, i) => assert.ok(Math.abs(v / r - dir0[i]) < 1e-9, 'Out keeps the direction'));
    } else {
      assert.ok(Math.abs(r - r0) < 1e-9, `${k} keeps the distance`);
      assert.ok(Math.hypot(...sub(moved, at)) > 1e-3, `${k} moved`);
    }
    if (k === 'x') assert.ok(Math.abs(moved[1] - at[1]) < 1e-9, 'Around keeps the height');
    if (k === 'y') assert.ok(moved[1] > at[1], 'Over dragged up rises');
  }
});

console.log(`${n} passed`);
