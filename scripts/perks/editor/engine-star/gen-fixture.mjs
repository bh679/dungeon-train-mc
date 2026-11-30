// Writes layout-fixture.json's "expected" from layout.js. Run after a deliberate change to the layout
// maths (in BOTH layout.js and EngineStarLayout.java): node scripts/perks/editor/engine-star/gen-fixture.mjs
import { readFileSync, writeFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { layout, classAnchor } from './layout.js';

const path = fileURLToPath(new URL('./layout-fixture.json', import.meta.url));
const fixture = JSON.parse(readFileSync(path, 'utf8'));
const positions = layout(fixture.tree);
const round = v => v.map(n => Math.round(n * 1e9) / 1e9);
const perks = {};
for (const [id, u] of positions) perks[id] = round(u);
const classes = {};
for (const c of fixture.tree.classes) classes[c.id] = round(classAnchor(fixture.tree, positions, c.id));
writeFileSync(path, JSON.stringify({ ...fixture, expected: { perks, classes } }, null, 1) + '\n');
