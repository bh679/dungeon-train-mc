// node scripts/perks/editor/engine-star/test_layout.mjs
// layout.js must match the golden EngineStarLayout.java is also held to, and its inverse must undo it.
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import assert from 'node:assert/strict';
import { layout, classAnchor, classIndex, moveTo, place, unplace, jitter } from './layout.js';

const fixture = JSON.parse(readFileSync(fileURLToPath(new URL('./layout-fixture.json', import.meta.url)), 'utf8'));
const tree = fixture.tree;
const close = (a, b, msg, eps = 1e-8) => a.forEach((v, i) => assert.ok(Math.abs(v - b[i]) < eps, `${msg}: ${a} vs ${b}`));
let n = 0;
const test = (name, fn) => { fn(); n++; console.log(`ok ${name}`); };

test('every perk sits where the golden (and the Java) says', () => {
  const pos = layout(tree);
  assert.equal(pos.size, Object.keys(fixture.expected.perks).length);
  for (const [id, want] of Object.entries(fixture.expected.perks)) close(pos.get(id), want, id);
});

test('class names hang where the golden says', () => {
  const pos = layout(tree);
  for (const c of tree.classes) close(classAnchor(tree, pos, c.id), fixture.expected.classes[c.id], c.id);
});

test('jitter wraps like Java String.hashCode', () => {
  // "polygenelubricants".hashCode() == Integer.MIN_VALUE: unsigned 2147483648 % 1000 = 648
  assert.equal(jitter('polygenelubricants'), 0.648);
  assert.equal(jitter(''), 0);
});

test('unplace undoes place, lift included', () => {
  const index = classIndex(tree);
  for (const p of tree.perks) {
    if (p.id === 'root' || p.at3d || (p.x === 400 && p.y === 400)) continue;
    const back = unplace(p, index, place(p, index));
    close([back.x, back.y, back.lift], [p.x, p.y, p.lift || 0], p.id, 1e-6);
  }
});

test('moving along one axis leaves the other two still', () => {
  const index = classIndex(tree);
  const p = tree.perks.find(q => q.id === 'own-carriage-return');
  const u = place(p, index);
  for (const axis of [0, 1, 2]) {
    const q = [...u];
    q[axis] += 0.137;
    const moved = { ...p, ...unplace(p, index, q) };
    close(place(moved, index), q, `axis ${axis}`, 1e-9);
  }
});

test('a 3D move saves only at3d, so the 2D map never moves', () => {
  const index = classIndex(tree);
  const p = tree.perks.find(q => q.id === 'own-carriage-return');
  const q = place(p, index).map(v => v + 0.21);
  const fields = moveTo(q);
  assert.deepEqual(Object.keys(fields), ['at3d']);
  const moved = { ...p, ...fields };
  assert.equal(moved.x, p.x);
  assert.equal(moved.y, p.y);
  close(place(moved, index), q, 'lands where dropped', 1e-9);
});

console.log(`${n} passed`);
