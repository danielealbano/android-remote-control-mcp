import assert from 'node:assert/strict';
import { test } from 'node:test';
import {
  EDIT_BASE_URL,
  REPO_URL,
  createFenceTracker,
  extractDescription,
  extractTitle,
  isPublishedPage,
  parseToc,
  resolveLink,
  rewriteLinks,
  toRoute,
  toSidebar,
  toStarlightPage,
  toolStats,
  validateToc,
} from './sync-lib.mjs';

const published = new Set(['getting-started/install.md', 'guides/privacy-mode.md', 'tools/files.md']);
const options = { fileRel: 'guides/privacy-mode.md', published, ref: 'v1.14.0' };

test('isPublishedPage leaves out the TOC, the agent docs, the plans and non-markdown files', () => {
  assert.equal(isPublishedPage('guides/privacy-mode.md'), true);
  assert.equal(isPublishedPage('README.md'), false);
  assert.equal(isPublishedPage('agents/PROJECT.md'), false);
  assert.equal(isPublishedPage('plans/1_plan.md'), false);
  assert.equal(isPublishedPage('assets/notes.md'), false);
  assert.equal(isPublishedPage('guides/chart.png'), false);
});

test('toRoute maps a page to its site route', () => {
  assert.equal(toRoute('getting-started/install.md'), '/getting-started/install/');
});

test('the fence tracker closes a fence only with the same character and at least the same length', () => {
  const inFence = createFenceTracker();
  const lines = ['text', '````md', '```', 'still code', '~~~~', '````', 'text'];
  assert.deepEqual(lines.map(inFence), [false, true, true, true, true, true, false]);
});

test('parseToc reads the groups, their pages and labels in order and ignores code blocks', () => {
  const toc = [
    '# Documentation',
    'Intro text with a [link](guides/privacy-mode.md).',
    '## Getting started',
    '- [Install](getting-started/install.md)',
    '````',
    '```',
    '## Not a group',
    '- [Not a page](nope.md)',
    '````',
    '## Guides',
    '- [Privacy Mode](./guides/privacy-mode.md#top)',
    '## Empty group',
  ].join('\r\n');
  assert.deepEqual(parseToc(toc), [
    { label: 'Getting started', pages: ['getting-started/install.md'], labels: ['Install'] },
    { label: 'Guides', pages: ['guides/privacy-mode.md'], labels: ['Privacy Mode'] },
  ]);
});

test('parseToc refuses a page listed before any group', () => {
  assert.throws(() => parseToc('- [Install](getting-started/install.md)'), /before any "## " group heading/);
});

test('validateToc reports pages missing from the TOC, unknown entries and duplicates', () => {
  const groups = [{ label: 'A', pages: ['guides/privacy-mode.md', 'guides/privacy-mode.md', 'guides/gone.md', 'agents/PROJECT.md'] }];
  const errors = validateToc(groups, ['guides/privacy-mode.md', 'tools/files.md']);
  assert.deepEqual(errors.sort(), [
    '"tools/files.md" is not listed in docs/README.md',
    'TOC entry "agents/PROJECT.md" is not a publishable page',
    'TOC entry "guides/gone.md" does not exist',
    'TOC lists "guides/privacy-mode.md" 2 times',
  ]);
});

test('validateToc accepts a TOC that lists every page once', () => {
  assert.deepEqual(validateToc([{ label: 'A', pages: ['tools/files.md'] }], ['tools/files.md']), []);
});

test('extractTitle takes the first heading and returns the rest as the body', () => {
  assert.deepEqual(extractTitle('\n# Privacy Mode\n\nBody text.\n', 'x.md'), { title: 'Privacy Mode', body: 'Body text.\n' });
});

test('extractTitle handles a byte order mark and CRLF line endings', () => {
  assert.deepEqual(extractTitle('﻿# Privacy Mode\r\n\r\nBody text.\r\n', 'x.md'), { title: 'Privacy Mode', body: 'Body text.\n' });
});

test('extractTitle refuses a page that does not start with a "# " heading', () => {
  assert.throws(() => extractTitle('Some text\n# Title', 'guides/x.md'), /guides\/x.md: the first line must be the page title/);
});

test('extractDescription uses the first prose paragraph as plain text', () => {
  const body = '> a note\n\n| a | table |\n\n[ref]: x.md\n\nThe [app](x.md) hides **personal** data\nbefore it leaves the phone.\n\nSecond paragraph.';
  assert.equal(extractDescription(body), 'The app hides personal data before it leaves the phone.');
});

test('extractDescription keeps the content of code spans as it is', () => {
  const body = '`android_get_location` returns the position of `<app-id>`, while snake_case words stay whole.';
  assert.equal(extractDescription(body), 'android_get_location returns the position of <app-id>, while snake_case words stay whole.');
});

test('extractDescription skips code blocks and cuts long text at a word boundary, without trailing punctuation', () => {
  const long = 'word, '.repeat(40).trim();
  const description = extractDescription(`\`\`\`bash\nadb devices\n\`\`\`\n\n${long}`);
  assert.ok(description.length <= 160);
  assert.ok(description.endsWith('word...'));
});

test('extractDescription cuts text with no space at the maximum length', () => {
  const description = extractDescription('x'.repeat(200));
  assert.equal(description, `${'x'.repeat(157)}...`);
});

test('resolveLink maps pages, assets, repository files and external links', () => {
  assert.equal(resolveLink('../getting-started/install.md#option-b', options), '/getting-started/install/#option-b');
  assert.equal(resolveLink('../assets/demo.gif', options), '/assets/demo.gif');
  assert.equal(resolveLink('../../CONTRIBUTING.md', options), `${REPO_URL}/blob/v1.14.0/CONTRIBUTING.md`);
  assert.equal(resolveLink('../../channel-plugin', options), `${REPO_URL}/blob/v1.14.0/channel-plugin`);
  assert.equal(resolveLink('../agents/PROJECT.md', options), `${REPO_URL}/blob/v1.14.0/docs/agents/PROJECT.md`);
  assert.equal(resolveLink('https://example.com/a.md', options), 'https://example.com/a.md');
  assert.equal(resolveLink('#measured-detection-rates', options), '#measured-detection-rates');
});

test('resolveLink sends links to the table of contents to the home page, anchors included', () => {
  assert.equal(resolveLink('../README.md', options), '/');
  assert.equal(resolveLink('../README.md#guides', options), '/');
});

test('resolveLink maps the docs folder and the repository root to GitHub', () => {
  assert.equal(resolveLink('..', options), `${REPO_URL}/blob/v1.14.0/docs`);
  assert.equal(resolveLink('../..', options), `${REPO_URL}/tree/v1.14.0`);
});

test('resolveLink refuses links outside the repository, missing pages and pages without .md', () => {
  assert.throws(() => resolveLink('../../..', options), /points outside the repository/);
  assert.throws(() => resolveLink('../../../etc/passwd', options), /points outside the repository/);
  assert.throws(() => resolveLink('missing.md', options), /points to a page that does not exist/);
  assert.throws(() => resolveLink('../tools/files', options), /without its .md extension/);
});

test('rewriteLinks rewrites markdown, HTML and reference links but leaves code alone', () => {
  const body = [
    'See [files](../tools/files.md), `[kept](../tools/files.md)` and <img src="../assets/a.gif" alt="a">.',
    '[files-ref]: ../tools/files.md "Files"',
    '````',
    '```',
    '[kept](../tools/files.md)',
    '````',
  ].join('\n');
  assert.equal(
    rewriteLinks(body, options),
    [
      'See [files](/tools/files/), `[kept](../tools/files.md)` and <img src="/assets/a.gif" alt="a">.',
      '[files-ref]: /tools/files/ "Files"',
      '````',
      '```',
      '[kept](../tools/files.md)',
      '````',
    ].join('\n'),
  );
});

test('toStarlightPage writes the title, the description and the edit link as frontmatter', () => {
  const page = toStarlightPage('# Privacy Mode\n\nThe app hides "personal" data.\n', options);
  assert.equal(
    page,
    `---\ntitle: "Privacy Mode"\ndescription: "The app hides \\"personal\\" data."\neditUrl: "${EDIT_BASE_URL}guides/privacy-mode.md"\n---\n\nThe app hides "personal" data.\n`,
  );
});

test('toSidebar turns groups into Starlight sidebar groups labelled with the TOC link text', () => {
  assert.deepEqual(toSidebar([{ label: 'Tools', pages: ['tools/overview.md'], labels: ['Overview'] }]), [
    { label: 'Tools', items: [{ label: 'Overview', slug: 'tools/overview' }] },
  ]);
});

const overview = [
  'The server exposes 3 tools in 2 categories, and more.',
  '',
  '| Category | Tools |',
  '|---|---|',
  '| [Touch](touch.md) | `android_tap`, `android_swipe` |',
  '| [Apps](apps.md) | `android_open_app` |',
].join('\n');

test('toolStats counts the tools and the categories of the overview table', () => {
  assert.deepEqual(toolStats(overview), { tools: 3, categories: 2 });
});

test('toolStats refuses an overview whose sentence does not match its table', () => {
  assert.throws(() => toolStats(overview.replace('exposes 3 tools', 'exposes 4 tools')), /says 4 tools in 2 categories, but its table lists 3 tools/);
  assert.throws(() => toolStats(overview.replace('exposes 3 tools in 2 categories', 'exposes tools')), /does not say how many tools/);
  assert.throws(() => toolStats('exposes 0 tools in 0 categories'), /has no table of tool categories/);
});

test('rewriteLinks leaves footnotes alone and rewrites links in angle brackets', () => {
  const body = ['[^1]: See the docs.', 'A [page](<../tools/files.md>) here.'].join('\n');
  assert.equal(rewriteLinks(body, options), ['[^1]: See the docs.', 'A [page](</tools/files/>) here.'].join('\n'));
  assert.equal(rewriteLinks('[ref]: <../tools/files.md>', options), '[ref]: </tools/files/>');
});

test('rewriteLinks skips fences indented inside list items', () => {
  const body = ['1. Run this:', '', '    ```bash', '    [kept](missing.md)', '    ```', '2. [files](../tools/files.md)'].join('\n');
  assert.equal(
    rewriteLinks(body, options),
    ['1. Run this:', '', '    ```bash', '    [kept](missing.md)', '    ```', '2. [files](/tools/files/)'].join('\n'),
  );
});

test('rewriteLinks rewrites href attributes', () => {
  assert.equal(rewriteLinks('<a href="../tools/files.md#top">files</a>', options), '<a href="/tools/files/#top">files</a>');
});

test('resolveLink checks that an asset exists when the assets are known', () => {
  const withAssets = { ...options, assets: new Set(['assets/a.gif']) };
  assert.equal(resolveLink('../assets/a.gif', withAssets), '/assets/a.gif');
  assert.throws(() => resolveLink('../assets/missing.gif', withAssets), /points to an asset that does not exist/);
});

test('extractDescription turns reference links, entities and escapes into plain text and drops images and HTML', () => {
  const body = 'The ![logo](logo.png) [app][home] keeps <b>data</b> &amp; files \\*safe\\* on the phone.\n\n[home]: x.md';
  assert.equal(extractDescription(body), 'The app keeps data & files *safe* on the phone.');
});

test('extractDescription drops footnote references, keeps shortcut references and escaped brackets as text', () => {
  const body = 'The [app] keeps data on the phone[^1], and \\[a\\](b) stays as it is, with nothing else around it.';
  assert.equal(extractDescription(body), 'The app keeps data on the phone, and [a](b) stays as it is, with nothing else around it.');
});

test('toStarlightPage leaves out the description of a page with no prose and can drop the edit link', () => {
  const page = toStarlightPage('# Reference\n\n| a | b |\n|---|---|\n', { ...options, editable: false });
  assert.equal(page, '---\ntitle: "Reference"\neditUrl: false\n---\n\n| a | b |\n|---|---|\n');
});
