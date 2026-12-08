import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { afterEach, beforeEach, test } from 'node:test';
import { parseSyncArgs, syncDocs } from './sync.mjs';

let root;
let docsDir;
let siteRoot;

function write(file, content) {
  fs.mkdirSync(path.dirname(file), { recursive: true });
  fs.writeFileSync(file, content);
}

function read(file) {
  return fs.readFileSync(file, 'utf8');
}

beforeEach(() => {
  root = fs.mkdtempSync(path.join(os.tmpdir(), 'sync-docs-test-'));
  docsDir = path.join(root, 'docs');
  siteRoot = path.join(root, 'site');
  write(path.join(docsDir, 'README.md'), '# Docs\n\n## Tools\n\n- [Overview](tools/overview.md)\n- [Files](tools/files.md)\n');
  write(
    path.join(docsDir, 'tools/overview.md'),
    '# Tool reference\n\nThe server exposes 1 tools in 1 categories.\n\n| Category | Tools |\n|---|---|\n| [Files](files.md) | `android_read_file` |\n',
  );
  write(path.join(docsDir, 'tools/files.md'), '# Files\n\nThe files tools, see the [overview](overview.md).\n');
  write(path.join(docsDir, 'agents/PROJECT.md'), '# Rules for agents\n');
  write(path.join(docsDir, 'assets/logo.png'), 'png');
  write(path.join(siteRoot, 'src/content/docs/index.mdx'), 'home');
  write(path.join(root, 'outside.txt'), 'outside');
});

afterEach(() => {
  fs.rmSync(root, { recursive: true, force: true });
});

test('syncDocs writes the pages, the assets, the sidebar and the tool counts, and keeps the home page', () => {
  const result = syncDocs({ docsDir, ref: 'main', siteRoot });
  assert.deepEqual(result, { pages: 2, groups: 1, stats: { tools: 1, categories: 1 } });
  assert.match(read(path.join(siteRoot, 'src/content/docs/tools/files.md')), /\[overview\]\(\/tools\/overview\/\)/);
  assert.equal(fs.existsSync(path.join(siteRoot, 'src/content/docs/agents')), false);
  assert.equal(read(path.join(siteRoot, 'src/content/docs/index.mdx')), 'home');
  assert.equal(read(path.join(siteRoot, 'public/assets/logo.png')), 'png');
  assert.deepEqual(JSON.parse(read(path.join(siteRoot, 'src/generated/sidebar.json'))), [
    {
      label: 'Tools',
      items: [
        { label: 'Overview', slug: 'tools/overview' },
        { label: 'Files', slug: 'tools/files' },
      ],
    },
  ]);
  assert.deepEqual(JSON.parse(read(path.join(siteRoot, 'src/generated/stats.json'))), { tools: 1, categories: 1 });
  assert.equal(fs.existsSync(path.join(siteRoot, '.sync-staging')), false);
});

test('syncDocs replaces the pages of a previous sync and deletes nothing outside the site', () => {
  write(path.join(siteRoot, 'src/content/docs/old/page.md'), 'old');
  write(path.join(siteRoot, 'public/assets/old.png'), 'old');
  syncDocs({ docsDir, ref: 'main', siteRoot });
  assert.equal(fs.existsSync(path.join(siteRoot, 'src/content/docs/old')), false);
  assert.equal(fs.existsSync(path.join(siteRoot, 'public/assets/old.png')), false);
  assert.equal(read(path.join(root, 'outside.txt')), 'outside');
  assert.equal(read(path.join(docsDir, 'tools/files.md')), '# Files\n\nThe files tools, see the [overview](overview.md).\n');
});

test('syncDocs leaves the previous content untouched when a page has an error', () => {
  syncDocs({ docsDir, ref: 'main', siteRoot });
  const before = read(path.join(siteRoot, 'src/content/docs/tools/files.md'));
  write(path.join(docsDir, 'tools/files.md'), '# Files\n\nA [broken](missing.md) link.\n');
  assert.throws(() => syncDocs({ docsDir, ref: 'main', siteRoot }), /points to a page that does not exist/);
  assert.equal(read(path.join(siteRoot, 'src/content/docs/tools/files.md')), before);
  assert.equal(fs.existsSync(path.join(siteRoot, 'src/generated/sidebar.json')), true);
  assert.equal(fs.existsSync(path.join(siteRoot, '.sync-staging')), false);
});

test('syncDocs refuses pages that would replace a page of the site', () => {
  for (const reserved of ['index.md', '404.md']) {
    write(path.join(docsDir, reserved), '# Reserved\n');
    assert.throws(() => syncDocs({ docsDir, ref: 'main', siteRoot }), new RegExp(`docs/${reserved} would replace a page of the site`));
    fs.rmSync(path.join(docsDir, reserved));
  }
});

test('syncDocs refuses a docs folder without a table of contents or a tool overview', () => {
  fs.rmSync(path.join(docsDir, 'tools/overview.md'));
  write(path.join(docsDir, 'README.md'), '# Docs\n\n## Tools\n\n- [Files](tools/files.md)\n');
  assert.throws(() => syncDocs({ docsDir, ref: 'main', siteRoot }), /docs\/tools\/overview.md not found/);
  fs.rmSync(path.join(docsDir, 'README.md'));
  assert.throws(() => syncDocs({ docsDir, ref: 'main', siteRoot }), /needs a README.md table of contents/);
});

test('syncDocs gives an edit link only to the pages that exist in the docs of main', () => {
  const mainDocs = path.join(root, 'main-docs');
  write(path.join(mainDocs, 'tools/overview.md'), '# Tool reference\n');
  syncDocs({ docsDir, ref: 'v1.0.0', siteRoot, editDocsDir: mainDocs });
  assert.match(read(path.join(siteRoot, 'src/content/docs/tools/overview.md')), /editUrl: "https:\/\/github.com\/.*\/edit\/main\/docs\/tools\/overview.md"/);
  assert.match(read(path.join(siteRoot, 'src/content/docs/tools/files.md')), /editUrl: false/);
});

test('syncDocs refuses a page that links to a missing asset', () => {
  write(path.join(docsDir, 'tools/files.md'), '# Files\n\nThe ![logo](../assets/missing.png) of the files tools.\n');
  assert.throws(() => syncDocs({ docsDir, ref: 'main', siteRoot }), /points to an asset that does not exist/);
});

test('syncDocs refuses a home page that refers to a missing asset', () => {
  write(path.join(siteRoot, 'src/content/docs/index.mdx'), '<img src="/assets/missing.gif" />');
  assert.throws(() => syncDocs({ docsDir, ref: 'main', siteRoot }), /index.mdx refers to \/assets\/missing.gif/);
});

test('syncDocs refuses an --edit-docs folder that does not exist', () => {
  assert.throws(() => syncDocs({ docsDir, ref: 'main', siteRoot, editDocsDir: path.join(root, 'missing') }), /is not a folder: --edit-docs/);
});

test('syncDocs ignores /assets/ inside other URLs of the home page', () => {
  write(path.join(siteRoot, 'src/content/docs/index.mdx'), '<a href="https://example.com/assets/x.gif">x</a> <img src="/assets/logo.png" />');
  assert.doesNotThrow(() => syncDocs({ docsDir, ref: 'main', siteRoot }));
});

test('parseSyncArgs reads the docs folder, the ref and the docs of main, resolving the paths', () => {
  assert.deepEqual(parseSyncArgs(['docs'], '/work'), { docsDir: '/work/docs', ref: 'main', editDocsDir: null });
  assert.deepEqual(parseSyncArgs(['docs', '--ref', 'v1.0.0', '--edit-docs', '../main/docs'], '/work'), {
    docsDir: '/work/docs',
    ref: 'v1.0.0',
    editDocsDir: '/main/docs',
  });
});

test('parseSyncArgs refuses a missing docs folder, a flag without a value and extra arguments', () => {
  assert.throws(() => parseSyncArgs([], '/work'), /usage:/);
  assert.throws(() => parseSyncArgs(['docs', '--edit-docs'], '/work'), /--edit-docs needs a value/);
  assert.throws(() => parseSyncArgs(['docs', '--ref', '--edit-docs', 'x'], '/work'), /--ref needs a value/);
  assert.throws(() => parseSyncArgs(['docs', 'other'], '/work'), /unexpected argument "other"/);
  assert.throws(() => parseSyncArgs(['docs', '--ref', ''], '/work'), /--ref needs a value/);
  assert.throws(() => parseSyncArgs(['docs', '--edit-docs', ''], '/work'), /--edit-docs needs a value/);
});

test('syncDocs refuses a page missing from the table of contents', () => {
  write(path.join(docsDir, 'tools/extra.md'), '# Extra\n\nA page nobody listed.\n');
  assert.throws(() => syncDocs({ docsDir, ref: 'main', siteRoot }), /"tools\/extra.md" is not listed in docs\/README.md/);
});
