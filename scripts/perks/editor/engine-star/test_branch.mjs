// node scripts/perks/editor/engine-star/test_branch.mjs
// Moving a star carries its branch (the perks further out in its class) round The Engine with it.
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { branchOf, turnBetween } from './branch.js';
import { onRing, planeNormal } from './ring.js';

const link = (a, b, kind = 'req') => ({ a, b, kind, oneWay: false });
const TREE = {
  classes: [{ id: 'k1' }, { id: 'k2' }],
  perks: [
    { id: 'root', cls: null }, { id: 'a', cls: 'k1' }, { id: 'a2', cls: 'k1' }, { id: 'a3', cls: 'k1' },
    { id: 'side', cls: 'k1' }, { id: 'b', cls: 'k2' }, { id: 'b2', cls: 'k2' },
  ],
  links: [
    link('root', 'a'), link('a', 'a2'), link('a2', 'a3'), link('root', 'side', 'cross'), link('side', 'a3', 'cross'),
    link('root', 'b'), link('a2', 'b2'), link('b', 'b2'),
  ],
};
let n = 0;
const test = (name, fn) => { fn(); n++; console.log(`ok ${name}`); };
const close = (x, y, msg) => x.forEach((v, i) => assert.ok(Math.abs(v - y[i]) < 1e-9, `${msg}: ${x} vs ${y}`));

test('a branch is the perks further out in the same class', () => {
  assert.deepEqual([...branchOf(TREE, 'a')].sort(), ['a2', 'a3']);
  assert.deepEqual([...branchOf(TREE, 'a2')], ['a3']);
  assert.deepEqual([...branchOf(TREE, 'a3')], []);
});

test('another class hanging off the branch is not carried', () => {
  assert.ok(!branchOf(TREE, 'a').has('b2'));
  assert.deepEqual([...branchOf(TREE, 'b')], ['b2']);
});

test('a dashed line only counts when no solid route exists', () => {
  assert.deepEqual([...branchOf(TREE, 'side')], []);
});

test('The Engine has no branch', () => assert.equal(branchOf(TREE, 'root').size, 0));

test('every first-tier perk of the real tree carries only its own class', () => {
  const path = fileURLToPath(new URL('../../../../src/main/resources/data/dungeontrain/perks/tree.json', import.meta.url));
  const tree = JSON.parse(readFileSync(path, 'utf8'));
  const cls = new Map(tree.perks.map(p => [p.id, p.cls]));
  for (const p of tree.perks.filter(q => q.tier === 1)) {
    for (const id of branchOf(tree, p.id)) assert.equal(cls.get(id), p.cls, `${p.id} carries ${id}`);
  }
});

test('the turn points the moved star where it went and keeps the branch\'s distances', () => {
  const from = [1, 0.2, -0.5], to = [-0.3, 0.9, 0.4];
  const turn = turnBetween(from, to);
  const got = turn(from), len = Math.hypot(...from), lenTo = Math.hypot(...to);
  close(got.map(v => v / len), to.map(v => v / lenTo), 'direction');
  const child = [0.7, -0.1, 0.6];
  assert.ok(Math.abs(Math.hypot(...turn(child)) - Math.hypot(...child)) < 1e-12);
});

test('no move, a centre point or opposite directions turn nothing', () => {
  const p = [0.3, 0.4, 0.5];
  close(turnBetween([1, 0, 0], [2, 0, 0])(p), p, 'same direction');
  close(turnBetween([0, 0, 0], [1, 0, 0])(p), p, 'from centre');
  close(turnBetween([1, 0, 0], [-1, 0, 0])(p), p, 'opposite');
});

test('the tier 1 ring: same distance, on the tilted plane, same compass direction', () => {
  const tilt = 30 * Math.PI / 180, lean = 0.7, radius = 0.5;
  const n0 = planeNormal(tilt, lean);
  assert.ok(Math.abs(Math.acos(n0[1]) - tilt) < 1e-12, 'plane is tilted by tilt');
  for (const from of [[1, 0.3, 0], [-0.2, -0.5, 0.9], [0.4, 0, -0.4], [-1, 2, -0.1]]) {
    const p = onRing(from, radius, tilt, lean);
    assert.ok(Math.abs(Math.hypot(...p) - radius) < 1e-12, 'distance');
    assert.ok(Math.abs(p[0] * n0[0] + p[1] * n0[1] + p[2] * n0[2]) < 1e-12, 'on the plane');
    assert.ok(Math.abs(Math.atan2(p[2], p[0]) - Math.atan2(from[2], from[0])) < 1e-9, 'compass direction');
  }
});

test('the ring rises towards its lean and is lowest opposite it', () => {
  const tilt = 30 * Math.PI / 180;
  const up = onRing([1, 0, 0], 1, tilt, 0), down = onRing([-1, 0, 0], 1, tilt, 0);
  assert.ok(Math.abs(up[1] - Math.sin(tilt)) < 1e-12 && Math.abs(down[1] + Math.sin(tilt)) < 1e-12);
  close(onRing([0, 0, 1], 1, tilt, 0), [0, 0, 1], 'level across the lean');
});

console.log(`${n} passed`);
