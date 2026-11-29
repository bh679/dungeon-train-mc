// The 3D Engine Star editor page: loads tree.json from the local server (serve.py), draws it with render.js,
// moves the selected star with the gizmo, and saves only the moved stars (PUT /perks/positions).

import { EDGE, RADIUS, ROOT, classIndex, place, unplace } from './layout.js';
import { CORE, STYLES, camera, draw, fromWorld, toWorld } from './render.js';
import { beginDrag, drawGizmo, dragTo, layoutGizmo, pickHandle } from './gizmo.js';
import { branchOf, turnBetween } from './branch.js';

const API = '/api/dp-relay/perks/';
const SNAP_UNITS = 5, SIZE = 800, MAX_LIFT = 400, TURN_MS = 90000;
const SKY = { night: '#0b1022', day: '#78a7ff' };
const $ = id => document.getElementById(id);

let tree = null, saved = null, base = null, index = new Map();
let undo = [];
let view = { mode: 'orbit', yaw: 0.6, pitch: 0.45, dist: 5, pan: [0, 0, 0] };
let spin = 0, selected = null, hovered = null, hotHandle = null;
let drag = null, frame = { screen: new Map() }, gizmo = null, lastTime = 0;

const canvas = $('cv'), g = canvas.getContext('2d');
const perk = id => tree.perks.find(p => p.id === id);
const changedIds = () => tree.perks.filter((p, i) => {
  const o = saved.perks[i];
  return p.x !== o.x || p.y !== o.y || (p.lift || 0) !== (o.lift || 0);
}).map(p => p.id);

function message(text, kind = '') {
  $('msg').textContent = text;
  $('msg').className = kind;
}

async function load() {
  try {
    const r = await fetch(API + 'tree', { cache: 'no-store' });
    const body = await r.json();
    if (!r.ok || !body.ok) throw new Error(body.error || r.statusText);
    const { savedAt, ...rest } = body.tree;
    tree = rest; saved = rest; base = savedAt; index = classIndex(tree); undo = [];
    message(`Loaded tree.json v${tree.v}: ${tree.perks.length} stars`);
    refresh();
  } catch (e) {
    message(`Couldn't load tree.json from the local server (${e.message}). Run scripts/perks/editor/serve.py.`, 'bad');
  }
}

/** Replace some perks' position fields, {id: {x, y, lift}} (a new tree; the old one goes on the undo stack). */
function setMany(changes, pushUndo = true) {
  const clamp = (v, lo, hi) => Math.round(Math.min(hi, Math.max(lo, v)) * 10) / 10;
  const next = tree.perks.map(p => {
    const f = changes[p.id];
    if (!f) return p;
    const lift = clamp(f.lift ?? p.lift ?? 0, -MAX_LIFT, MAX_LIFT);
    const { lift: _old, ...rest } = p;
    return { ...rest, x: clamp(f.x ?? p.x, 0, SIZE), y: clamp(f.y ?? p.y, 0, SIZE), ...(lift ? { lift } : {}) };
  });
  if (pushUndo) undo = [...undo.slice(-99), tree];
  tree = { ...tree, perks: next };
  refresh();
}

const setFields = (id, fields, pushUndo = true) => setMany({ [id]: fields }, pushUndo);

/** The selected star's branch, carried along when it moves (empty with "Move branch" off). */
const branch = () => (selected && $('carry').checked ? branchOf(tree, selected) : new Set());

function refresh() {
  const n = changedIds().length;
  $('changes').textContent = n ? `${n} star${n === 1 ? '' : 's'} moved, not saved` : 'No unsaved moves';
  $('save').disabled = false;
  const p = selected && perk(selected);
  $('panel').hidden = !p;
  if (!p) return;
  const cls = tree.classes.find(c => c.id === p.cls);
  $('selName').textContent = p.name;
  $('selCls').textContent = `${cls ? cls.name : 'No class'}, tier ${p.tier}`;
  for (const k of ['x', 'y', 'lift']) if (document.activeElement !== $(`in-${k}`)) $(`in-${k}`).value = (p[k] || 0).toFixed(1);
  const w = toWorld(place(p, index), 0);
  $('selWorld').textContent = `3D (blocks): ${w.map(v => v.toFixed(2)).join(', ')}`;
  const size = branchOf(tree, selected).size;
  $('selBranch').textContent = size ? `Branch: ${size} star${size === 1 ? '' : 's'} further out in its class` : 'No branch';
}

async function save() {
  const ids = changedIds();
  if (!ids.length) return message('Nothing to save');
  const perks = Object.fromEntries(ids.map(id => {
    const p = perk(id);
    return [id, { x: p.x, y: p.y, lift: p.lift || 0 }];
  }));
  try {
    const r = await fetch(API + 'positions', {
      method: 'PUT', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ base, perks }),
    });
    const body = await r.json();
    if (!body.ok) return message(`Not saved: ${body.detail || body.error}`, 'bad');
    saved = tree; base = body.savedAt;
    message(`Saved ${ids.length} star${ids.length === 1 ? '' : 's'} to tree.json${body.sky ? '; nap sky regenerated' : ''}. Review with git diff.`, 'good');
    refresh();
  } catch (e) {
    message(`Not saved: the local server didn't answer (${e.message})`, 'bad');
  }
}

function resize() {
  const r = canvas.getBoundingClientRect(), dpr = window.devicePixelRatio || 1;
  canvas.width = Math.round(r.width * dpr); canvas.height = Math.round(r.height * dpr);
}

function mouse(e) {
  const r = canvas.getBoundingClientRect(), dpr = canvas.width / r.width;
  return [(e.clientX - r.left) * dpr, (e.clientY - r.top) * dpr];
}

function starAt(m) {
  let best = null, bestD = Infinity;
  for (const p of tree.perks) {
    const at = frame.screen.get(p.id);
    if (!at || p.id === ROOT) continue;
    const reach = Math.max(9 * (window.devicePixelRatio || 1), CORE[p.tier] * 1.8 * at.s);
    if (Math.hypot(at.x - m[0], at.y - m[1]) < reach && at.dist < bestD) { bestD = at.dist; best = p.id; }
  }
  return best;
}

function tick(time) {
  if ($('spin').checked && !drag) spin = (spin + (time - lastTime) / TURN_MS * Math.PI * 2) % (Math.PI * 2);
  if ($('spin').checked) $('spinAngle').value = Math.round(spin * 180 / Math.PI);
  lastTime = time;
  g.setTransform(1, 0, 0, 1, 0, 0);
  g.fillStyle = SKY[$('sky').value];
  g.fillRect(0, 0, canvas.width, canvas.height);
  if (tree) {
    const cam = camera(view, canvas);
    frame = draw(g, tree, { cam, spin, state: $('state').value, styleId: $('style').value, selected, hovered, now: Date.now(), view: view.mode, branch: branch() });
    gizmo = selected && selected !== ROOT && frame.world.get(selected) ? layoutGizmo(frame.world.get(selected), spin, cam, window.devicePixelRatio || 1) : null;
    drawGizmo(g, gizmo, drag?.gizmo?.handle ?? hotHandle);
    if (view.mode === 'eye') crosshair();
  }
  requestAnimationFrame(tick);
}

function crosshair() {
  const x = canvas.width / 2, y = canvas.height / 2;
  const px = window.devicePixelRatio || 1;
  g.strokeStyle = 'rgba(255,255,255,0.7)'; g.lineWidth = 2 * px;
  g.beginPath(); g.moveTo(x - 8 * px, y); g.lineTo(x + 8 * px, y); g.moveTo(x, y - 8 * px); g.lineTo(x, y + 8 * px); g.stroke();
}

canvas.addEventListener('pointerdown', e => {
  if (!tree) return;
  const m = mouse(e);
  canvas.setPointerCapture(e.pointerId);
  if (e.button === 1) {
    e.preventDefault();
    drag = { pan: true, m, start: view.pan, cam: camera(view, canvas) };
    canvas.style.cursor = 'move';
    return;
  }
  if (e.button !== 0) return;
  const handle = pickHandle(gizmo, m);
  if (handle) {
    const d = beginDrag(gizmo, handle, camera(view, canvas), m);
    if (d) {
      const carried = [...branch()].map(id => [id, place(perk(id), index)]);
      drag = { gizmo: d, before: tree, from: place(perk(selected), index), carried };
      return;
    }
  }
  const hit = starAt(m);
  if (hit) { selected = hit; refresh(); drag = null; return; }
  drag = { orbit: true, m, yaw: view.yaw, pitch: view.pitch };
});

canvas.addEventListener('pointermove', e => {
  if (!tree) return;
  const m = mouse(e);
  if (!drag) {
    hotHandle = pickHandle(gizmo, m);
    hovered = hotHandle ? null : starAt(m);
    canvas.style.cursor = hotHandle ? 'move' : hovered ? 'pointer' : 'grab';
    return;
  }
  if (drag.pan) {
    // slide in the plane the camera faces, so the point under the cursor stays under it (at the pan point's depth)
    const c = drag.cam, depth = view.mode === 'eye' ? 2 : view.dist;
    const dx = -(m[0] - drag.m[0]) * depth / c.focal, dy = (m[1] - drag.m[1]) * depth / c.focal;
    view = { ...view, pan: [0, 1, 2].map(i => drag.start[i] + c.r[i] * dx + c.u[i] * dy) };
    return;
  }
  if (drag.orbit) {
    const k = view.mode === 'eye' ? -0.004 : 0.008;
    view = { ...view, yaw: drag.yaw - (m[0] - drag.m[0]) * k, pitch: Math.max(-1.55, Math.min(1.55, drag.pitch + (m[1] - drag.m[1]) * k)) };
    return;
  }
  const step = $('snap').checked ? SNAP_UNITS / EDGE * RADIUS : 0;
  const w = dragTo(drag.gizmo, camera(view, canvas), m, step);
  if (!w) return;
  const to = fromWorld(w, spin);
  const turn = turnBetween(drag.from, to);
  const changes = { [selected]: unplace(perk(selected), index, to) };
  for (const [id, u] of drag.carried) changes[id] = unplace(perk(id), index, turn(u));
  setMany(changes, false);
});

canvas.addEventListener('auxclick', e => e.preventDefault());
canvas.addEventListener('mousedown', e => { if (e.button === 1) e.preventDefault(); }); // no autoscroll
canvas.addEventListener('pointerup', () => {
  if (drag && drag.gizmo && drag.before !== tree) undo = [...undo.slice(-99), drag.before];
  drag = null;
});

canvas.addEventListener('wheel', e => {
  e.preventDefault();
  if (view.mode === 'orbit') view = { ...view, dist: Math.max(1, Math.min(20, view.dist * Math.exp(e.deltaY * 0.001))) };
}, { passive: false });

for (const k of ['x', 'y', 'lift']) {
  $(`in-${k}`).addEventListener('change', e => {
    const v = Number(e.target.value);
    if (!selected || !Number.isFinite(v)) return refresh();
    setFields(selected, { [k]: v });
  });
}

$('vOrbit').onclick = () => { view = { ...view, mode: 'orbit', pitch: 0.45 }; };
$('vEye').onclick = () => { view = { ...view, mode: 'eye', pitch: 0, pan: [0, 0, 0] }; };
$('centre').onclick = () => { view = { ...view, pan: [0, 0, 0] }; };
$('spinAngle').oninput = e => { $('spin').checked = false; spin = Number(e.target.value) * Math.PI / 180; };
$('save').onclick = save;
$('undo').onclick = () => { if (undo.length) { tree = undo[undo.length - 1]; undo = undo.slice(0, -1); refresh(); } };
$('revert').onclick = () => { if (tree !== saved) { undo = [...undo, tree]; tree = saved; refresh(); message('Back to the saved tree'); } };
$('reload').onclick = () => (changedIds().length && !confirm('Drop unsaved moves and reload tree.json?') ? null : load());

window.addEventListener('keydown', e => {
  if (e.target.tagName === 'INPUT' || e.target.tagName === 'SELECT') return;
  const mod = e.metaKey || e.ctrlKey;
  if (mod && e.key === 's') { e.preventDefault(); save(); }
  else if (mod && e.key === 'z') { e.preventDefault(); $('undo').click(); }
  else if (e.key === 'Escape') { selected = null; refresh(); }
  else if (e.key === 'f' || e.key === 'F') $('centre').click();
});
window.addEventListener('beforeunload', e => { if (tree && changedIds().length) e.preventDefault(); });
window.addEventListener('resize', resize);

for (const s of Object.keys(STYLES)) $('style').append(new Option(s[0].toUpperCase() + s.slice(1), s));
resize();
load();
requestAnimationFrame(tick);

