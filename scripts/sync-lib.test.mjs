import assert from 'node:assert/strict';
import { test } from 'node:test';
import {
  REPO_URL,
  extractDescription,
  extractTitle,
  isPublishedPage,
  parseToc,
  resolveLink,
  rewriteLinks,
  toRoute,
  toSidebar,
  toStarlightPage,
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

test('parseToc reads the groups and their pages in order and ignores code blocks', () => {
  const toc = [
    '# Documentation',
    'Intro text with a [link](guides/privacy-mode.md).',
    '## Getting started',
    '- [Install](getting-started/install.md)',
    '```',
    '## Not a group',
    '- [Not a page](nope.md)',
    '```',
    '## Guides',
    '- [Privacy Mode](./guides/privacy-mode.md#top)',
    '## Empty group',
  ].join('\n');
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

test('extractTitle refuses a page that does not start with a "# " heading', () => {
  assert.throws(() => extractTitle('Some text\n# Title', 'guides/x.md'), /guides\/x.md: the first line must be the page title/);
});

test('extractDescription uses the first prose paragraph as plain text', () => {
  const body = '> a note\n\n| a | table |\n\nThe [app](x.md) hides `personal` data\nbefore it leaves the phone.\n\nSecond paragraph.';
  assert.equal(extractDescription(body), 'The app hides personal data before it leaves the phone.');
});

test('extractDescription skips code blocks and cuts long text at a word boundary', () => {
  const long = 'word '.repeat(60).trim();
  const description = extractDescription(`\`\`\`bash\nadb devices\n\`\`\`\n\n${long}`);
  assert.ok(description.length <= 160);
  assert.ok(description.endsWith('word...'));
});

test('resolveLink maps pages, assets, repository files and external links', () => {
  assert.equal(resolveLink('../getting-started/install.md#option-b', options), '/getting-started/install/#option-b');
  assert.equal(resolveLink('../assets/demo.gif', options), '/assets/demo.gif');
  assert.equal(resolveLink('../../CONTRIBUTING.md', options), `${REPO_URL}/blob/v1.14.0/CONTRIBUTING.md`);
  assert.equal(resolveLink('../agents/PROJECT.md', options), `${REPO_URL}/blob/v1.14.0/docs/agents/PROJECT.md`);
  assert.equal(resolveLink('../README.md', options), '/');
  assert.equal(resolveLink('https://example.com/a.md', options), 'https://example.com/a.md');
  assert.equal(resolveLink('#measured-detection-rates', options), '#measured-detection-rates');
});

test('resolveLink refuses links to missing pages and outside the repository', () => {
  assert.throws(() => resolveLink('missing.md', options), /points to a page that does not exist/);
  assert.throws(() => resolveLink('../../../etc/passwd', options), /points outside the repository/);
});

test('rewriteLinks rewrites markdown and HTML links but leaves code blocks alone', () => {
  const body = [
    'See [files](../tools/files.md) and <img src="../assets/a.gif" alt="a">.',
    '```',
    '[kept](../tools/files.md)',
    '```',
  ].join('\n');
  assert.equal(
    rewriteLinks(body, options),
    ['See [files](/tools/files/) and <img src="/assets/a.gif" alt="a">.', '```', '[kept](../tools/files.md)', '```'].join('\n'),
  );
});

test('toStarlightPage writes the title and description as frontmatter', () => {
  const page = toStarlightPage('# Privacy Mode\n\nThe app hides "personal" data.\n', options);
  assert.equal(page, '---\ntitle: "Privacy Mode"\ndescription: "The app hides \\"personal\\" data."\n---\n\nThe app hides "personal" data.\n');
});

test('toSidebar turns groups into Starlight sidebar groups labelled with the TOC link text', () => {
  assert.deepEqual(toSidebar([{ label: 'Tools', pages: ['tools/overview.md'], labels: ['Overview'] }]), [
    { label: 'Tools', items: [{ label: 'Overview', slug: 'tools/overview' }] },
  ]);
});
