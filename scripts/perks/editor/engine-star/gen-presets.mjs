// Builds the 3D editor's layout presets (presets/*.json + presets/index.json) from this checkout's tree.json.
//   node scripts/perks/editor/engine-star/gen-presets.mjs            (write)
//   node scripts/perks/editor/engine-star/gen-presets.mjs --check    (CI: fail if the committed files differ)
//
// Two families, nine each (three tier-1 rings, three tier-1 spheres, three freeform):
// - linked: the 3D shape comes from the flat map (x/y + class tilt + lift), so the 2D menu, sky and nap
//   change to match. Checked so no two stars crowd each other on the flat map.
// - own3d: every star gets its own 3D place (at3d); the flat map is left exactly as it is.
// A preset is star fields only ({id: {x, y, lift, at3d}}). The editor's Presets list loads one as unsaved
// moves; nothing reaches tree.json until it's saved there. Every layout is built with layout.js's own maths.

import { existsSync, mkdirSync, readFileSync, writeFileSync as writeFile } from 'node:fs';

const CHECK = process.argv.includes('--check');
const stale = [];
/** Write a generated file, or with --check note it when the committed copy differs. */
function writeFileSync(path, text) {
  if (!CHECK) return writeFile(path, text);
  if (!existsSync(path) || readFileSync(path, 'utf8') !== text) stale.push(path.replace(/.*?(scripts|src)\//, '$1/'));
}
import { fileURLToPath } from 'node:url';
import { CENTRE, EDGE, ROOT, classIndex, place, unplace } from './layout.js';
import { onRing, planeNormal } from './ring.js';

const HERE = fileURLToPath(new URL('.', import.meta.url));
const TREE = `${HERE}../../../../src/main/resources/data/dungeontrain/perks/tree.json`;
const OUT = `${HERE}presets/`;
// The design base: tree.json's perks, classes and links, with today's flat map frozen in layout-basis.json
// (tree.json itself now holds the bands layout, which would otherwise feed back into every design).
const BASIS = JSON.parse(readFileSync(`${HERE}layout-basis.json`, 'utf8')).perks;
const live = JSON.parse(readFileSync(TREE, 'utf8'));
const unknown = live.perks.filter(p => !BASIS[p.id]).map(p => p.id);
if (unknown.length) throw new Error(`no basis position for ${unknown.join(', ')}: add them to layout-basis.json`);
const tree = { ...live, perks: live.perks.map(({ lift, at3d, ...p }) => ({ ...p, x: BASIS[p.id][0], y: BASIS[p.id][1] })) };
const index = classIndex(tree);
const perkById = new Map(tree.perks.map(p => [p.id, p]));
const deg = d => d * Math.PI / 180;
const MIN_FLAT_GAP = 22;  // map units between any two stars on the flat map (today's map: 39)
const MIN_3D_GAP = 16;    // map units between any two stars in 3D (a tier-3 star is ~9 across)
const EDGE_MARGIN = 12;   // keep the flat map this far inside its 800 square
const R1 = 85 / EDGE;     // tier-1 distance from The Engine, as asked (85 map units)

// ---------- vectors ----------
const add = (a, b, k = 1) => a.map((v, i) => v + b[i] * k);
const scale = (a, k) => a.map(v => v * k);
const dot = (a, b) => a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
const cross = (a, b) => [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]];
const norm = a => Math.hypot(a[0], a[1], a[2]);
const unit = a => scale(a, 1 / (norm(a) || 1));
const UP = [0, 1, 0];
const fromAngles = (azimuth, elevation) => [Math.cos(elevation) * Math.cos(azimuth), Math.sin(elevation), Math.cos(elevation) * Math.sin(azimuth)];
const wrap = a => Math.atan2(Math.sin(a), Math.cos(a));
/** A unit tangent to {@code a}, square to {@code hint} (default: as horizontal as possible). */
function tangentOf(a, hint = UP) {
  const t = cross(hint, a);
  return norm(t) < 1e-6 ? unit(cross([1, 0, 0], a)) : unit(t);
}
function rotate(v, k, angle) {
  const c = Math.cos(angle), s = Math.sin(angle);
  return add(add(scale(v, c), scale(cross(k, v), s)), scale(k, dot(k, v) * (1 - c)));
}

/** Sibling-spread multiplier {@link build} widens until a preset stops crowding (fan and orbit read it). */
let SPREAD = 1;
/** Step-length multiplier, widened the same way (a step out that's mostly upward barely moves on the flat map). */
let STEP = 1;

// ---------- each class as a tree from its tier-1 perk ----------
const classes = tree.classes.map(c => c.id);
const tierOne = new Map(tree.perks.filter(p => p.tier === 1 && p.id !== ROOT).map(p => [p.cls, p.id]));
const flatAzimuth = p => Math.atan2(p.y - CENTRE, p.x - CENTRE);

function classTree(cls) {
  const start = tierOne.get(cls);
  const dist = new Map([[start, 0]]), hops = new Map([[start, 0]]), parent = new Map();
  const open = [start];
  while (open.length) {
    open.sort((a, b) => dist.get(a) - dist.get(b));
    const at = open.shift();
    for (const l of tree.links) {
      if (l.a !== at && l.b !== at) continue;
      const other = l.a === at ? l.b : l.a;
      if (perkById.get(other)?.cls !== cls) continue;
      const d = dist.get(at) + (l.kind === 'cross' ? 100 : 1);
      if (!dist.has(other) || d < dist.get(other)) {
        dist.set(other, d); hops.set(other, hops.get(at) + 1); parent.set(other, at);
        if (!open.includes(other)) open.push(other);
      }
    }
  }
  const orphans = tree.perks.filter(p => p.cls === cls && !dist.has(p.id)).map(p => p.id);
  if (orphans.length) throw new Error(`${cls}: no route from its tier-1 perk to ${orphans.join(', ')}`);
  const children = new Map();
  for (const [kid, par] of parent) children.set(par, [...(children.get(par) || []), kid]);
  for (const [par, kids] of children) { // keep today's left-to-right order round each parent
    const pa = flatAzimuth(perkById.get(par));
    kids.sort((a, b) => wrap(flatAzimuth(perkById.get(a)) - pa) - wrap(flatAzimuth(perkById.get(b)) - pa));
  }
  return { root: start, hops, children };
}
const trees = new Map(classes.map(c => [c, classTree(c)]));
function leafCount(t, id) {
  const kids = t.children.get(id) || [];
  return kids.length ? kids.reduce((s, k) => s + leafCount(t, k), 0) : 1;
}
/** Visit a class tree as a radial tree: each node gets its depth and its share of the leaf slots. */
function walk(cls, visit) {
  const t = trees.get(cls), total = leafCount(t, t.root);
  const go = (id, from, to) => {
    visit(id, t.hops.get(id), (from + to) / 2, total);
    let at = from;
    for (const kid of t.children.get(id) || []) { const n = leafCount(t, kid); go(kid, at, at + n); at += n; }
  };
  go(t.root, -total / 2, total / 2);
}

/**
 * One class as a fan: tier 1 at {@code axis}·r1, each step down the class further out by {@code step},
 * siblings spread across {@code tangent} by their share of leaves (a radial tree: no crossings inside a lobe).
 * {@code twist} turns each depth further round {@code twistAxis}; {@code rise} tips each depth towards
 * {@code riseDir}.
 */
function fan(cls, axis, tangent, o) {
  const { r1 = R1, step, perLeaf = deg(11), maxSpread = deg(75), twist = 0, twistAxis = UP, rise = 0, riseDir = UP } = o;
  const out = {};
  walk(cls, (id, hops, slotAt, total) => {
    const angle = slotAt * Math.min(perLeaf * SPREAD, maxSpread * SPREAD / Math.max(1, total));
    let dir = unit(add(scale(axis, Math.cos(angle)), scale(tangent, Math.sin(angle))));
    if (twist) dir = rotate(dir, twistAxis, twist * hops);
    if (rise) dir = unit(add(dir, scale(riseDir, rise * hops)));
    out[id] = scale(dir, r1 + step * STEP * hops);
  });
  return out;
}

/** One class along its own orbit: deeper perks further round the circle square to {@code normal}. */
function orbit(cls, start, normal, o) {
  const { r1 = R1, step, arc, perLeaf = deg(7) } = o;
  const out = {};
  walk(cls, (id, hops, slotAt) => {
    const along = rotate(start, normal, arc * STEP * hops);
    const dir = unit(add(scale(along, Math.cos(slotAt * perLeaf * SPREAD)), scale(normal, Math.sin(slotAt * perLeaf * SPREAD))));
    out[id] = scale(dir, r1 + step * STEP * hops);
  });
  return out;
}

/** Classes in today's compass order round The Engine, and even directions for them in that order. */
const byCompass = [...classes].sort((a, b) => flatAzimuth(perkById.get(tierOne.get(a))) - flatAzimuth(perkById.get(tierOne.get(b))));
const firstAzimuth = flatAzimuth(perkById.get(tierOne.get(byCompass[0])));
const evenAzimuths = (offset = 0) => new Map(byCompass.map((c, i) => [c, firstAzimuth + offset + i * 2 * Math.PI / byCompass.length]));

/** 11 points spread perfectly evenly over a sphere (the Thomson problem, relaxed by repulsion). */
function evenSphere(count) {
  const golden = Math.PI * (3 - Math.sqrt(5));
  let pts = Array.from({ length: count }, (_, i) => {
    const y = 1 - 2 * (i + 0.5) / count, r = Math.sqrt(1 - y * y);
    return [Math.cos(golden * i) * r, y, Math.sin(golden * i) * r];
  });
  for (let it = 0; it < 4000; it++) {
    pts = pts.map((p, i) => {
      let f = [0, 0, 0];
      pts.forEach((q, j) => { if (i !== j) { const d = add(p, q, -1), l = norm(d); f = add(f, d, 1 / (l * l * l)); } });
      return unit(add(p, f, 0.002));
    });
  }
  return pts;
}
/** Hand points to classes keeping today's compass order (by each point's own compass angle). */
function byCompassOrder(points) {
  const sorted = [...points].sort((a, b) => Math.atan2(a[2], a[0]) - Math.atan2(b[2], b[0]));
  return new Map(byCompass.map((c, i) => [c, sorted[i]]));
}

// ---------- turning a 3D design into fields, with checks ----------
const flatFields = (id, u) => unplace(perkById.get(id), index, u);
const fitsMap = f => Math.abs(f.x - CENTRE) <= CENTRE - EDGE_MARGIN && Math.abs(f.y - CENTRE) <= CENTRE - EDGE_MARGIN && Math.abs(f.lift) <= 380;
const r1 = v => Math.round(v * 10) / 10;

function gaps(perks) {
  const ids = Object.keys(perks);
  let flat = Infinity, flatPair = null, solid = Infinity, solidPair = null;
  const at = new Map([[ROOT, [0, 0, 0]], ...ids.map(id => [id, place({ ...perkById.get(id), ...perks[id] }, index)])]);
  const xy = new Map([[ROOT, [CENTRE, CENTRE]], ...ids.map(id => [id, [perks[id].x ?? perkById.get(id).x, perks[id].y ?? perkById.get(id).y]])]);
  const all = [...at.keys()];
  for (let i = 0; i < all.length; i++) for (let j = i + 1; j < all.length; j++) {
    const a = all[i], b = all[j];
    const df = Math.hypot(xy.get(a)[0] - xy.get(b)[0], xy.get(a)[1] - xy.get(b)[1]);
    if (df < flat) { flat = df; flatPair = [a, b]; }
    const ds = norm(add(at.get(a), at.get(b), -1)) * EDGE;
    if (ds < solid) { solid = ds; solidPair = [a, b]; }
  }
  return { flat, flatPair, solid, solidPair };
}

/**
 * A preset from a design (cls, shrink) → {id: unit position}. Linked: x/y/lift from the 3D place, and a
 * class's lobe (not its tier-1 distance) shrinks until it fits the map square. Own 3D: at3d only.
 */
function build(family, name, title, description, design, grow = 1) {
  let best = null;
  search: for (const step of [1, 1.2, 1.4]) {
    for (const spread of [1, 1.15, 1.3, 1.5, 1.75, 2]) {
      SPREAD = spread * grow; STEP = step * grow;
      let p;
      try { p = buildOnce(family, name, title, description, design); } catch { continue; }
      if (spread > 1) p.notes = [...p.notes, `siblings spread ${Math.round(spread * 100)}%`];
      if (step > 1) p.notes = [...p.notes, `steps ${Math.round(step * 100)}% long`];
      if (better(p, best)) best = p;
      if (!p.problems.length) break search;
    }
  }
  SPREAD = 1; STEP = 1;
  if (!best) throw new Error(`${name}: no spread fits the map`);
  return best;
}

/** Fewer problems wins; then the roomier of the two gaps (each against its own minimum). */
function better(p, best) {
  if (!best) return true;
  if (p.problems.length !== best.problems.length) return p.problems.length < best.problems.length;
  const room = q => Math.min(q.gaps.flat / MIN_FLAT_GAP, q.gaps.solid / MIN_3D_GAP);
  return room(p) > room(best);
}

function buildOnce(family, name, title, description, design) {
  const perks = {}, notes = [];
  for (const cls of classes) {
    if (family === 'own3d') {
      for (const [id, u] of Object.entries(design(cls, 1))) perks[id] = { at3d: u.map(v => r1(v * EDGE)) };
      continue;
    }
    let shrink = 1;
    for (let attempt = 0; ; attempt++) {
      const f = Object.fromEntries(Object.entries(design(cls, shrink)).map(([id, u]) => [id, flatFields(id, u)]));
      if (Object.values(f).every(fitsMap)) {
        for (const [id, v] of Object.entries(f)) perks[id] = { x: r1(v.x), y: r1(v.y), lift: r1(v.lift), at3d: null };
        if (shrink < 1) notes.push(`${tree.classes.find(c => c.id === cls).name} lobe shrunk to ${Math.round(shrink * 100)}% to fit the map`);
        break;
      }
      if (attempt > 40) throw new Error(`${name}: ${cls} doesn't fit the map`);
      shrink *= 0.95;
    }
  }
  return finish(family, name, title, description, perks, notes);
}

function finish(family, name, title, description, perks, notes = []) {
  const missing = tree.perks.filter(p => p.id !== ROOT && !perks[p.id]).map(p => p.id);
  if (missing.length) throw new Error(`${name}: no place for ${missing.join(', ')}`);
  const tooFar = Object.entries(perks).filter(([, f]) => [f.lift ?? 0, ...(f.at3d ?? [])].some(v => Math.abs(v) > 400));
  if (tooFar.length) throw new Error(`${name}: ${tooFar.map(([id]) => id).join(', ')} past the ±400 lift/at3d limit`);
  const g = gaps(perks);
  const problems = [];
  if (g.flat < MIN_FLAT_GAP) problems.push(`flat map: ${g.flatPair.join(' and ')} ${g.flat.toFixed(1)} apart`);
  if (g.solid < MIN_3D_GAP) problems.push(`3D: ${g.solidPair.join(' and ')} ${g.solid.toFixed(1)} apart`);
  return { family, name, title, description, notes, problems, gaps: { flat: r1(g.flat), solid: r1(g.solid) }, perks };
}

/** Linked sphere designs: turn the whole arrangement to whichever way gives the roomiest flat map. */
function bestTurn(make) {
  let best = null;
  for (let a = 0; a < 12; a++) for (let b = 0; b < 6; b++) {
    const k = unit(fromAngles(a * Math.PI / 6, 0)), angle = b * deg(12);
    try {
      const p = make(u => rotate(u, k, angle));
      if (!best || (p.problems.length < best.problems.length) || (p.problems.length === best.problems.length && p.gaps.flat > best.gaps.flat)) best = p;
    } catch { /* that turn doesn't fit the map */ }
  }
  return best;
}

const presets = [];

// =============== linked: the flat map follows ===============
// Ring 41° disc (as asked): lobes flat in the ring's plane, a tilted galaxy; paths run straight out.
{
  const tilt = deg(41), lean = deg(90), n = planeNormal(tilt, lean), az = evenAzimuths();
  presets.push(build('linked', 'linked-ring-41-disc', 'Ring 41°: tilted disc',
    'Tier 1 on an 85-unit ring tilted 41°, classes evenly round it in today\'s order. Each lobe fans out flat in the ring\'s plane: one tilted disc, every path straight out from The Engine.',
    (cls, k) => { const a = unit(onRing(fromAngles(az.get(cls), 0), 1, tilt, lean)); return fan(cls, a, unit(cross(n, a)), { step: 0.2 * k, perLeaf: deg(9) }); }));
}
// Ring 25° spiral: each step out turns a little round the ring's axis: spiral arms.
{
  const tilt = deg(25), lean = deg(45), n = planeNormal(tilt, lean), az = evenAzimuths();
  presets.push(build('linked', 'linked-ring-25-spiral', 'Ring 25°: spiral galaxy',
    'Tier 1 on an 85-unit ring tilted 25°. Each class curls round as it goes out, so the lobes become spiral arms. One arm per class, no crossings.',
    (cls, k) => { const a = unit(onRing(fromAngles(az.get(cls), 0), 1, tilt, lean)); return fan(cls, a, unit(cross(n, a)), { step: 0.21 * k, perLeaf: deg(8), twist: deg(10), twistAxis: n }); }));
}
// Ring 33° petals: lobes in the plane but each tipped a touch above or below it in turn, like petals. The
// ring leans whichever way keeps the flat map roomiest.
{
  let best = null;
  for (let leanDeg = 0; leanDeg < 360; leanDeg += 15) {
    const tilt = deg(33), lean = deg(leanDeg), n = planeNormal(tilt, lean), az = evenAzimuths();
    const p = build('linked', 'linked-ring-33-petals', 'Ring 33°: petals',
      'Tier 1 on an 85-unit ring tilted 33°. The lobes fan out in the plane, each tipped a little above or below it in turn, like the petals of a flower: neighbours separate at a glance.',
      (cls, k) => {
        const i = byCompass.indexOf(cls), a = unit(onRing(fromAngles(az.get(cls), 0), 1, tilt, lean));
        return fan(cls, a, unit(cross(n, a)), { step: 0.2 * k, perLeaf: deg(9), rise: i % 2 ? 0.08 : -0.08, riseDir: n });
      });
    if (better(p, best)) best = p;
  }
  presets.push(best);
}
// Sphere: perfectly even.
const EVEN = evenSphere(classes.length);
presets.push(bestTurn(turn => {
  const at = byCompassOrder(EVEN.map(turn));
  return build('linked', 'linked-sphere-even', 'Sphere: perfectly even',
    'Tier 1 spread perfectly evenly over an 85-unit sphere (11 points as far apart as they can be), the whole sphere turned to the angle that keeps the flat map roomiest. Each lobe fans straight out, flat to the ground.',
    (cls, k) => fan(cls, at.get(cls), tangentOf(at.get(cls)), { step: 0.19 * k, perLeaf: deg(9) }));
}));
// Sphere: dome overhead (upper half only, heights alternating).
{
  const az = evenAzimuths(), elev = [12, 38, 20, 46, 14, 32, 24, 42, 10, 28, 18];
  const at = new Map(byCompass.map((c, i) => [c, fromAngles(az.get(c), deg(elev[i]))]));
  presets.push(build('linked', 'linked-sphere-dome', 'Sphere: dome overhead',
    'Tier 1 on the upper half of an 85-unit sphere only, heights alternating so neighbours don\'t line up. Lobes fan out flat. Nothing under the floor: standing at The Engine, every class is in view.',
    (cls, k) => fan(cls, at.get(cls), tangentOf(at.get(cls)), { step: 0.2 * k, perLeaf: deg(9) })));
}
// Sphere: bands by playstyle, bands staggered round the compass so they never sit over each other.
/** The bands layout (the game's default) has each class spread a little wider than the search alone gives. */
const BANDS_GROW = 1.12;
const BANDS = { c0: 'up', c3: 'up', c4: 'up', calchemist: 'up', c5: 'mid', cbuilder: 'mid', c6: 'mid', c7: 'down', c9: 'down', c8: 'down', cwarlock: 'down' };
const bandAngles = { up: 40, mid: 0, down: -36 };
function bandPoints(offsets) {
  const at = new Map();
  for (const band of ['up', 'mid', 'down']) {
    const members = byCompass.filter(c => BANDS[c] === band);
    members.forEach((c, i) => at.set(c, fromAngles(firstAzimuth + offsets[band] + i * 2 * Math.PI / members.length, deg(bandAngles[band]))));
  }
  return at;
}
{
  let best = null;
  for (let mid = 0; mid < 360; mid += 15) for (let down = 0; down < 360; down += 15) {
    const at = bandPoints({ up: 0, mid: deg(mid), down: deg(down) });
    const p = build('linked', 'linked-sphere-bands', 'Sphere: bands by playstyle',
      'Tier 1 on an 85-unit sphere in three bands: thinkers and talkers on top (Archivist, Lover, Trader, Alchemist), makers round the middle (Hoarder, Builder, Crafter), fighters below (Tank, Knight, Speedster, Warlock), each band turned so none sits over another on the flat map.',
      (cls, k) => fan(cls, at.get(cls), tangentOf(at.get(cls)), { step: 0.19 * k, perLeaf: deg(9) }), BANDS_GROW);
    if (better(p, best)) best = p;
  }
  presets.push(best);
}
if (false) {
  const at = bandPoints({ up: 0, mid: deg(60), down: deg(45) });
  presets.push(build('linked', 'linked-sphere-bands', 'Sphere: bands by playstyle',
    'Tier 1 on an 85-unit sphere in three bands: thinkers and talkers on top (Archivist, Lover, Trader, Alchemist), makers round the middle (Hoarder, Builder, Crafter), fighters below (Tank, Knight, Speedster, Warlock), staggered so no band sits over another.',
    (cls, k) => fan(cls, at.get(cls), tangentOf(at.get(cls)), { step: 0.19 * k, perLeaf: deg(9) })));
}
// Free (linked): today's 2D map kept exactly; only heights change, so the menu, sky and nap don't move.
function heightsOnly(name, title, description, height) {
  const perks = {};
  for (const p of tree.perks) {
    if (p.id === ROOT) continue;
    const u = place({ ...p, lift: 0, at3d: undefined }, index);
    perks[p.id] = { x: p.x, y: p.y, lift: r1((height(p) - u[1]) * EDGE), at3d: null };
  }
  return finish('linked', name, title, description, perks);
}
presets.push(heightsOnly('linked-free-bowl', 'Free: today\'s map as steps',
  'Today\'s 2D map exactly (menu, sky and nap don\'t move); only heights change: tier 1 just below eye level, tier 2 above it, tier 3 higher again. Like standing on the bottom step of an amphitheatre.',
  p => ({ 1: -0.06, 2: 0.14, 3: 0.32 })[p.tier] ?? 0));
presets.push(heightsOnly('linked-free-funnel', 'Free: today\'s map as a funnel',
  'Today\'s 2D map exactly; height grows with distance from The Engine, so the whole map rises round you like the inside of a funnel and the far tier 3s look down at you.',
  p => Math.hypot(p.x - CENTRE, p.y - CENTRE) / EDGE * 0.55 - 0.08));
presets.push(heightsOnly('linked-free-wave', 'Free: today\'s map as a wave',
  'Today\'s 2D map exactly; heights rise and fall twice round the compass, so alternating halves of the map lift and dip and each class sits on its own swell.',
  p => Math.sin(2 * flatAzimuth(p)) * Math.hypot(p.x - CENTRE, p.y - CENTRE) / EDGE * 0.45));

// =============== own 3D: the flat map stays as it is ===============
// Ring 41°: lobes stand straight up out of the tilted ring, like flames.
{
  const tilt = deg(41), lean = deg(90), n = planeNormal(tilt, lean), az = evenAzimuths();
  presets.push(build('own3d', 'own3d-ring-41-flames', 'Ring 41°: flames',
    'Tier 1 on an 85-unit ring tilted 41°; each lobe rises square out of the ring\'s plane like a flame. From The Engine the classes stand side by side round you and never hide each other. 2D map unchanged.',
    cls => { const a = unit(onRing(fromAngles(az.get(cls), 0), 1, tilt, lean)); return fan(cls, a, n, { step: 0.22, perLeaf: deg(9), rise: 0.16, riseDir: n }); }));
}
// Ring 20° crown: fans upward, opening out.
{
  const tilt = deg(20), lean = deg(200), az = evenAzimuths();
  presets.push(build('own3d', 'own3d-ring-20-crown', 'Ring 20°: crown',
    'Tier 1 on an 85-unit ring tilted 20°; each class fans upwards and outwards, so the whole map is a crown above and round you. 2D map unchanged.',
    cls => { const a = unit(onRing(fromAngles(az.get(cls), 0), 1, tilt, lean)); return fan(cls, a, unit(cross(a, tangentOf(a))), { step: 0.21, perLeaf: deg(9), rise: 0.22 }); }));
}
// Ring 30° helix: spiral arms that also climb.
{
  const tilt = deg(30), lean = deg(45), n = planeNormal(tilt, lean), az = evenAzimuths();
  presets.push(build('own3d', 'own3d-ring-30-helix', 'Ring 30°: rising spiral',
    'Tier 1 on an 85-unit ring tilted 30°; each class curls round and climbs as it goes out, a spiral galaxy pulled into a gentle helix. 2D map unchanged.',
    cls => { const a = unit(onRing(fromAngles(az.get(cls), 0), 1, tilt, lean)); return fan(cls, a, unit(cross(n, a)), { step: 0.22, perLeaf: deg(8), twist: deg(14), twistAxis: n, rise: 0.12, riseDir: n }); }));
}
// Sphere: perfectly even, lobes straight out.
{
  const at = byCompassOrder(EVEN);
  presets.push(build('own3d', 'own3d-sphere-even', 'Sphere: perfectly even',
    'Tier 1 spread perfectly evenly over an 85-unit sphere (11 points as far apart as they can be); each lobe fans straight out. A full ball of stars round you, some underfoot. 2D map unchanged.',
    cls => fan(cls, at.get(cls), tangentOf(at.get(cls)), { step: 0.21 })));
}
// Sphere: dome, lobes arcing upward.
{
  const az = evenAzimuths(), elev = [8, 36, 18, 48, 12, 30, 22, 44, 10, 26, 16];
  const at = new Map(byCompass.map((c, i) => [c, fromAngles(az.get(c), deg(elev[i]))]));
  presets.push(build('own3d', 'own3d-sphere-dome', 'Sphere: dome overhead',
    'Tier 1 on the upper half of an 85-unit sphere; lobes fan out and arc upward, closing into a dome over your head. Look up and turn to read it all; nothing underfoot. 2D map unchanged.',
    cls => fan(cls, at.get(cls), tangentOf(at.get(cls)), { step: 0.21, rise: 0.14 })));
}
// Sphere: bands by playstyle, lobes straight out.
{
  const at = bandPoints({ up: 0, mid: deg(30), down: deg(45) });
  presets.push(build('own3d', 'own3d-sphere-bands', 'Sphere: bands by playstyle',
    'Tier 1 on an 85-unit sphere in three bands: thinkers and talkers on top, makers round the middle, fighters below. Lobes fan straight out. Easy to remember where a kind of perk lives. 2D map unchanged.',
    cls => fan(cls, at.get(cls), tangentOf(at.get(cls)), { step: 0.21 })));
}
// Free: fountain.
{
  const az = evenAzimuths();
  presets.push(build('own3d', 'own3d-free-fountain', 'Free: fountain',
    'Tier 1 low and close round The Engine; each class arcs up and out as it gets deeper, like water from a fountain, so the tier 3s crown the sky above you. Climbing a class is climbing. 2D map unchanged.',
    cls => { const a = fromAngles(az.get(cls), deg(-14)); return fan(cls, a, tangentOf(a), { step: 0.2, perLeaf: deg(10), rise: 0.45 }); }));
}
// Free: zodiac belt at eye level.
{
  const az = evenAzimuths(Math.PI / 11);
  presets.push(build('own3d', 'own3d-free-belt', 'Free: zodiac belt',
    'Every class in a band round you at eye level, evenly spaced like the zodiac, each lobe fanning upright and straight out. Turn on the spot to read the whole map; nothing overhead or underfoot. 2D map unchanged.',
    cls => { const a = fromAngles(az.get(cls), 0); return fan(cls, a, UP, { step: 0.22, perLeaf: deg(7) }); }));
}
// Free: orbits: each class follows its own tilted circle round The Engine, like an atom.
{
  const az = evenAzimuths();
  let best = null;
  for (let base = -90; base < 90; base += 10) for (const per of [11, 16, 23, 33]) {
    const p = build('own3d', 'own3d-free-orbits', 'Free: orbits',
      'Each class follows its own tilted orbit round The Engine, deeper perks further round the circle and a little further out, like electrons round an atom. Each path is one smooth curve. 2D map unchanged.',
      cls => {
        const i = byCompass.indexOf(cls), a = fromAngles(az.get(cls), deg(i % 2 ? 10 : -10));
        return orbit(cls, a, unit(rotate(tangentOf(a), a, deg(base + i * per))), { step: 0.15, arc: deg(26) });
      });
    if (better(p, best)) best = p;
  }
  presets.push(best);
}
if (false) {
  const az = evenAzimuths();
  presets.push(build('own3d', 'own3d-free-orbits', 'Free: orbits',
    'Each class follows its own tilted orbit round The Engine, deeper perks further round the circle and a little further out, like electrons round an atom. Each path is one smooth curve. 2D map unchanged.',
    cls => {
      const i = byCompass.indexOf(cls), a = fromAngles(az.get(cls), deg(i % 2 ? 10 : -10));
      const normal = unit(rotate(tangentOf(a), a, deg(-60 + i * 11)));
      return orbit(cls, a, normal, { step: 0.15, arc: deg(26) });
    }));
}

// ---------- the alternatives the game ships (Options → Star layout) ----------
// 3D points only (map units round The Engine): they change the 3D Engine Star and nothing else.
const SHIPPED = { petals: 'linked-ring-33-petals', even: 'linked-sphere-even', dome: 'linked-sphere-dome',
  steps: 'linked-free-bowl', wave: 'linked-free-wave' };
const LAYOUTS = `${HERE}../../../../src/main/resources/assets/dungeontrain/engine_star/layouts.json`;
{
  const out = { about: 'Engine Star layouts players can pick in Options (client/enginestar/EngineStarLayouts). Each perk\'s 3D place, [east, up, south] in tree.json map units round The Engine. Made by scripts/perks/editor/engine-star/gen-presets.mjs; a perk missing here falls back to its tree.json place.', layouts: {} };
  for (const [id, name] of Object.entries(SHIPPED)) {
    const preset = presets.find(p => p.name === name);
    out.layouts[id] = Object.fromEntries(Object.entries(preset.perks).map(([pid, f]) => {
      const u = place({ ...perkById.get(pid), ...f, at3d: f.at3d ?? undefined }, index);
      return [pid, u.map(v => r1(v * EDGE))];
    }));
  }
  if (!CHECK) mkdirSync(`${HERE}../../../../src/main/resources/assets/dungeontrain/engine_star`, { recursive: true });
  writeFileSync(LAYOUTS, JSON.stringify(out) + '\n');
}

// ---------- write ----------
// The editor lists only the layouts the game offers: the default (bands, what tree.json holds) and the five
// Options alternatives. The other designs stay here, ready to promote, but aren't written.
const EDITOR = [['linked-sphere-bands', 'bands'], ...Object.entries(SHIPPED).map(([id, name]) => [name, id])];
const listed = EDITOR.map(([name, choice]) => ({ ...presets.find(p => p.name === name), choice }));
if (!CHECK) mkdirSync(OUT, { recursive: true });
for (const p of listed) writeFileSync(`${OUT}${p.name}.json`, JSON.stringify(p, null, 1) + '\n');
writeFileSync(`${OUT}index.json`, JSON.stringify(listed.map(({ family, name, title, description, notes, problems, choice }) => ({ family, name, title, description, notes, problems, choice })), null, 1) + '\n');
for (const p of presets) {
  console.log(`${p.name.padEnd(24)} flat gap ${String(p.gaps.flat).padStart(5)}  3D gap ${String(p.gaps.solid).padStart(5)}${p.problems.length ? '  !! ' + p.problems.join('; ') : ''}${p.notes.length ? '  (' + p.notes.join('; ') + ')' : ''}`);
}
if (CHECK) {
  if (stale.length) {
    console.error(`out of date (rerun gen-presets.mjs): ${stale.join(', ')}`);
    process.exit(1);
  }
  console.log('presets and layouts.json up to date');
}
