// The 3D Engine Star editor page: loads tree.json from the local server (serve.py), draws it with render.js,
// moves the selected star with the gizmo, and saves only the moved stars (PUT /perks/positions).

import { EDGE, RADIUS, ROOT, classIndex, place, unplace } from './layout.js';
import { CORE, STYLES, camera, draw, fromWorld, project, toWorld } from './render.js';
import { beginDrag, drawGizmo, dragTo, layoutGizmo, pickHandle } from './gizmo.js';
import { branchOf, turnBetween } from './branch.js';
import { meanRadius, onRing, tierOne } from './ring.js';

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
const sameAt3d = (a, b) => (a == null && b == null) || (a != null && b != null && a.every((v, i) => v === b[i]));
const changedIds = () => tree.perks.filter((p, i) => {
  const o = saved.perks[i];
  return p.x !== o.x || p.y !== o.y || (p.lift || 0) !== (o.lift || 0) || !sameAt3d(p.at3d, o.at3d);
}).map(p => p.id);

/** A perk's position fields, as Save sends them (at3d null = placed from the flat map). */
const fieldsOf = p => ({ x: p.x, y: p.y, lift: p.lift || 0, at3d: p.at3d ?? null });

/**
 * The fields that put {@code p} at unit position {@code u}: its own 3D place when it has one (the flat map
 * stays put), else flat-map x/y plus lift.
 */
const fieldsAt = (p, u) => (p.at3d ? { at3d: u.map(v => v * EDGE) } : unplace(p, index, u));

function message(text, kind = '') {
  $('msg').textContent = text;
  $('msg').className = kind;
}

/** Load tree.json. With {@code keepMoves}, the stars moved here and not yet saved are put back on top. */
async function load(keepMoves = false) {
  try {
    const kept = keepMoves && tree ? Object.fromEntries(changedIds().map(id => {
      const p = perk(id);
      return [id, fieldsOf(p)];
    })) : {};
    const r = await fetch(API + 'tree', { cache: 'no-store' });
    const body = await r.json();
    if (!r.ok || !body.ok) throw new Error(body.error || r.statusText);
    const { savedAt, ...rest } = body.tree;
    tree = rest; saved = rest; base = savedAt; index = classIndex(tree); undo = []; ringBase = null;
    $('rebase').hidden = true;
    const known = Object.fromEntries(Object.entries(kept).filter(([id]) => perk(id)));
    if (Object.keys(known).length) setMany(known, false);
    const n = Object.keys(known).length;
    openRing();
    message(n ? `Reloaded tree.json with your ${n} unsaved move${n === 1 ? '' : 's'} on top. Save when ready.`
      : `Loaded tree.json v${tree.v}: ${tree.perks.length} stars`, n ? 'good' : '');
    refresh();
  } catch (e) {
    message(`Couldn't load tree.json from the local server (${e.message}). Run scripts/perks/editor/serve.py.`, 'bad');
  }
}

/** Replace some perks' position fields, {id: {x, y, lift}} (a new tree; the old one goes on the undo stack). */
function setMany(changes, pushUndo = true) {
  stopViewing();
  const clamp = (v, lo, hi) => Math.round(Math.min(hi, Math.max(lo, v)) * 10) / 10;
  const next = tree.perks.map(p => {
    const f = changes[p.id];
    if (!f) return p;
    const lift = clamp(f.lift ?? p.lift ?? 0, -MAX_LIFT, MAX_LIFT);
    const own = 'at3d' in f ? f.at3d : p.at3d;
    const { lift: _old, at3d: _oldAt3d, ...rest } = p;
    return {
      ...rest, x: clamp(f.x ?? p.x, 0, SIZE), y: clamp(f.y ?? p.y, 0, SIZE), ...(lift ? { lift } : {}),
      ...(own ? { at3d: own.map(v => clamp(v, -MAX_LIFT, MAX_LIFT)) } : {}),
    };
  });
  if (pushUndo) undo = [...undo.slice(-99), tree];
  tree = { ...tree, perks: next };
  refresh();
}

const setFields = (id, fields, pushUndo = true) => setMany({ [id]: fields }, pushUndo);

/** The tree the Tier 1 ring is being tried on (null when no ring is open): each change re-applies from it. */
let ringBase = null;

function ringParams() {
  return {
    radius: Number($('ringRadius').value) / EDGE,
    tilt: Number($('ringTilt').value) * Math.PI / 180,
    lean: Number($('ringLean').value) * Math.PI / 180,
  };
}

/** Put every tier-1 star on the ring, swinging each one's branch with it (if Move branch is on). */
function applyRing() {
  stopViewing();
  if (!ringBase) { ringBase = tree; undo = [...undo.slice(-99), tree]; }
  const { radius, tilt, lean } = ringParams();
  if (!(radius > 0)) return message('Ring radius must be above 0', 'bad');
  const base0 = ringBase, idx = classIndex(base0), changes = {};
  for (const p of tierOne(base0)) {
    const from = place(p, idx), to = onRing(from, radius, tilt, lean);
    changes[p.id] = fieldsAt(p, to);
    if (moveAlone()) continue;
    const turn = turnBetween(from, to);
    for (const id of branchOf(base0, p.id)) {
      const q = base0.perks.find(k => k.id === id);
      changes[id] = fieldsAt(q, turn(place(q, idx)));
    }
  }
  tree = base0;
  setMany(changes, false);
  $('ringDone').hidden = false;
  message('Tier 1 ring applied. Adjust, then Done (Undo goes back to before the ring).');
}

function openRing() {
  const ids = tierOne(tree).map(p => p.id), positions = new Map(tree.perks.map(p => [p.id, place(p, index)]));
  $('ringRadius').value = Math.round(meanRadius(positions, ids) * EDGE);
  $('ringTiltOut').textContent = `${$('ringTilt').value}°`;
  $('ringLeanOut').textContent = `${$('ringLean').value}°`;
}

/** Modifier keys held now: Shift flips "Move without children", Cmd (Ctrl off Mac) flips "Move relative to centre". */
const held = { shift: false, cmd: false };
const moveAlone = () => $('alone').checked !== held.shift;
const moveRelative = () => $('relative').checked !== held.cmd;
for (const type of ['keydown', 'keyup']) {
  window.addEventListener(type, e => { held.shift = e.shiftKey; held.cmd = e.metaKey || e.ctrlKey; });
}
window.addEventListener('blur', () => { held.shift = false; held.cmd = false; });

/** The selected star's branch, carried along when it moves (empty when it moves alone). */
const branch = () => (selected && !moveAlone() ? branchOf(tree, selected) : new Set());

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
  $('own3d').checked = !!p.at3d;
  for (const k of ['x', 'y', 'lift']) $(`in-${k}`).title = p.at3d && k === 'lift' ? 'Not used: this star has its own 3D place' : '';
  const size = branchOf(tree, selected).size;
  $('selBranch').textContent = size ? `Branch: ${size} star${size === 1 ? '' : 's'} further out in its class` : 'No branch';
}

async function save() {
  const ids = changedIds();
  if (!ids.length) return message('Nothing to save');
  const perks = Object.fromEntries(ids.map(id => {
    const p = perk(id);
    return [id, fieldsOf(p)];
  }));
  try {
    const r = await fetch(API + 'positions', {
      method: 'PUT', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ base, perks }),
    });
    const body = await r.json();
    if (!body.ok) {
      $('rebase').hidden = r.status !== 409;
      return message(`Not saved: ${body.detail || body.error}${r.status === 409 ? '. Your moves are still here: Reload, keeping my moves.' : ''}`, 'bad');
    }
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
    frame = draw(g, viewTree ?? tree, { cam, spin, state: $('state').value, styleId: $('style').value, selected, hovered, now: Date.now(), view: view.mode, branch: branch() });
    gizmo = !viewTree && selected && selected !== ROOT && frame.world.get(selected) ? layoutGizmo(frame.world.get(selected), spin, cam, window.devicePixelRatio || 1, moveRelative()) : null;
    drawGizmo(g, gizmo, drag?.gizmo?.handle ?? hotHandle);
    if (ringBase) drawRingGuide(cam);
    if (view.mode === 'eye') crosshair();
  }
  requestAnimationFrame(tick);
}

/** The open Tier 1 ring as a faint circle, so its plane reads while it's adjusted. */
function drawRingGuide(cam) {
  const { radius, tilt, lean } = ringParams();
  const px = window.devicePixelRatio || 1;
  g.strokeStyle = 'rgba(120,255,240,0.8)';
  g.lineWidth = 2 * px;
  g.setLineDash([8 * px, 6 * px]);
  g.beginPath();
  let pen = false;
  for (let i = 0; i <= 96; i++) {
    const a = i / 96 * Math.PI * 2;
    const at = project(toWorld(onRing([Math.cos(a), 0, Math.sin(a)], radius, tilt, lean), spin), cam);
    if (!at) { pen = false; continue; }
    if (pen) g.lineTo(at.x, at.y); else g.moveTo(at.x, at.y);
    pen = true;
  }
  g.stroke();
  g.setLineDash([]);
}

function crosshair() {
  const x = canvas.width / 2, y = canvas.height / 2;
  const px = window.devicePixelRatio || 1;
  g.strokeStyle = 'rgba(255,255,255,0.7)'; g.lineWidth = 2 * px;
  g.beginPath(); g.moveTo(x - 8 * px, y); g.lineTo(x + 8 * px, y); g.moveTo(x, y - 8 * px); g.lineTo(x, y + 8 * px); g.stroke();
}

canvas.addEventListener('pointerdown', e => {
  if (!tree) return;
  held.shift = e.shiftKey; held.cmd = e.metaKey || e.ctrlKey;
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
  if (!drag) { held.shift = e.shiftKey; held.cmd = e.metaKey || e.ctrlKey; }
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
  const changes = { [selected]: fieldsAt(perk(selected), to) };
  for (const [id, u] of drag.carried) changes[id] = fieldsAt(perk(id), turn(u));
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

// ---------- layouts (presets/*.json, made by gen-presets.mjs): the ones the game offers ----------
// Bands is the default, what tree.json holds, and is edited here. The other five are the Options > Star layout
// alternatives: shown view-only, as the game draws them (the 3D Engine Star only; the 2D map stays on bands).
let presetList = [];
/** The tree drawn instead of the editable one while an alternative layout is being viewed (null = editing). */
let viewTree = null;

async function loadPresetList() {
  try {
    const r = await fetch('presets/index.json', { cache: 'no-store' });
    if (!r.ok) throw new Error(r.statusText);
    presetList = await r.json();
    $('preset').innerHTML = '';
    for (const p of presetList) {
      $('preset').append(new Option(p.choice === 'bands' ? `${p.title} (default: the saved tree)` : `${p.title} (Options alternative, view only)`, p.name));
    }
    $('preset').value = presetList.find(p => p.choice === 'bands')?.name ?? '';
  } catch (e) {
    $('presetAbout').textContent = `No layouts found (${e.message}). Make them with gen-presets.mjs.`;
  }
}

function stopViewing() {
  if (!viewTree) return;
  viewTree = null;
  $('preset').value = presetList.find(p => p.choice === 'bands')?.name ?? '';
  $('presetAbout').textContent = 'Back on the default (bands): the saved tree, editable.';
}

/** Show a layout: bands is the editable tree itself; any other is drawn over it, view only. */
async function usePreset(name) {
  const info = presetList.find(p => p.name === name);
  if (!info || !tree) return;
  if (info.choice === 'bands') {
    viewTree = null;
    $('presetAbout').textContent = `${info.description} This is the default and what tree.json holds now: edit it here and Save.`;
    message('Showing the default layout (the saved tree, with your unsaved moves if any)');
    return;
  }
  try {
    const r = await fetch(`presets/${name}.json`, { cache: 'no-store' });
    if (!r.ok) throw new Error(r.statusText);
    const preset = await r.json();
    viewTree = { ...tree, perks: tree.perks.map(p => {
      const f = preset.perks[p.id];
      if (!f) return p;
      const { lift, at3d, ...rest } = p;
      return { ...rest, x: f.x ?? p.x, y: f.y ?? p.y, ...(f.lift ? { lift: f.lift } : {}), ...(f.at3d ? { at3d: f.at3d } : {}) };
    }) };
    selected = null; refresh();
    $('presetAbout').textContent = `${info.description} In game: Options > Train > Star layout. Only the 3D star changes; the 2D map stays on bands. View only: pick the default to edit.`;
    message(`Viewing "${info.title}" as the game draws it (view only)`);
  } catch (e) {
    message(`Couldn't load layout ${name} (${e.message})`, 'bad');
  }
}

function stepPreset(by) {
  if (!presetList.length) return;
  const at = presetList.findIndex(p => p.name === $('preset').value);
  const next = presetList[((at < 0 ? (by > 0 ? -1 : 0) : at) + by + presetList.length) % presetList.length];
  $('preset').value = next.name;
  usePreset(next.name);
}

$('preset').onchange = e => usePreset(e.target.value);
$('presetPrev').onclick = () => stepPreset(-1);
$('presetNext').onclick = () => stepPreset(1);
loadPresetList();
$('own3d').onchange = e => {
  if (!selected) return;
  const p = perk(selected);
  // ticking starts its own 3D place where it is now; unticking drops it, so it goes back to where its spot on
  // the flat map puts it (the flat map never moves either way)
  setFields(selected, { at3d: e.target.checked ? place(p, index).map(v => v * EDGE) : null });
};
$('rebase').onclick = () => load(true);
for (const id of ['ringRadius', 'ringTilt', 'ringLean']) {
  $(id).addEventListener('input', () => {
    $('ringTiltOut').textContent = `${$('ringTilt').value}°`;
    $('ringLeanOut').textContent = `${$('ringLean').value}°`;
    if (ringBase) applyRing();
  });
}
$('ringApply').onclick = applyRing;
$('ringDone').onclick = () => { ringBase = null; $('ringDone').hidden = true; message('Tier 1 ring kept (not saved yet)'); };
$('undo').onclick = () => {
  if (!undo.length) return;
  tree = undo[undo.length - 1]; undo = undo.slice(0, -1); ringBase = null; $('ringDone').hidden = true; refresh();
};
$('revert').onclick = () => {
  if (tree === saved) return;
  undo = [...undo, tree]; tree = saved; ringBase = null; $('ringDone').hidden = true; refresh(); message('Back to the saved tree');
};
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

