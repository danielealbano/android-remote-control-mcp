import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { test } from 'node:test';
import { sourcesHash } from './sources-hash.mjs';

function project() {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), 'sources-hash-'));
  fs.mkdirSync(path.join(root, 'src', 'lib'), { recursive: true });
  fs.writeFileSync(path.join(root, 'src', 'lib', 'a.mjs'), 'export const a = 1;\n');
  fs.writeFileSync(path.join(root, 'astro.config.mjs'), 'export default {};\n');
  return root;
}

test('sourcesHash changes with the content of a source, not with its time', () => {
  const root = project();
  const first = sourcesHash(root);
  const file = path.join(root, 'src', 'lib', 'a.mjs');
  fs.utimesSync(file, new Date(2030, 0, 1), new Date(2030, 0, 1));
  assert.equal(sourcesHash(root), first);
  fs.writeFileSync(file, 'export const a = 2;\n');
  assert.notEqual(sourcesHash(root), first);
  fs.rmSync(root, { recursive: true, force: true });
});

test('sourcesHash changes when a source is added, removed or renamed, and ignores missing entries', () => {
  const root = project();
  const first = sourcesHash(root);
  fs.writeFileSync(path.join(root, 'src', 'lib', 'b.mjs'), '');
  const added = sourcesHash(root);
  assert.notEqual(added, first);
  fs.renameSync(path.join(root, 'src', 'lib', 'b.mjs'), path.join(root, 'src', 'lib', 'c.mjs'));
  assert.notEqual(sourcesHash(root), added);
  fs.rmSync(path.join(root, 'src', 'lib', 'c.mjs'));
  assert.equal(sourcesHash(root), first);
  fs.rmSync(root, { recursive: true, force: true });
});
