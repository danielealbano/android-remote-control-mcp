// Copies the docs/ folder of a release, or of main on request, into the Starlight project of this branch.
import fs from 'node:fs';
import path from 'node:path';
import { isPublishedPage, parseToc, toolStats, toSidebar, toStarlightPage, validateToc } from './sync-lib.mjs';

export const USAGE = 'usage: node scripts/sync-docs.mjs <path-to-docs> [--ref <git-ref>] [--edit-docs <path-to-docs-of-main>]';

// Reads the command line of sync-docs.mjs, resolving the paths against cwd.
export function parseSyncArgs(argv, cwd = process.cwd()) {
  const args = { docsDir: null, ref: 'main', editDocsDir: null };
  for (let i = 0; i < argv.length; i += 1) {
    if (argv[i] === '--ref' || argv[i] === '--edit-docs') {
      const value = argv[i + 1];
      if (value === undefined || value === '' || value.startsWith('--')) throw new Error(`${argv[i]} needs a value\n${USAGE}`);
      if (argv[i] === '--ref') args.ref = value;
      else args.editDocsDir = path.resolve(cwd, value);
      i += 1;
    } else if (args.docsDir === null) {
      args.docsDir = path.resolve(cwd, argv[i]);
    } else {
      throw new Error(`unexpected argument "${argv[i]}"\n${USAGE}`);
    }
  }
  if (args.docsDir === null) throw new Error(USAGE);
  return args;
}

// Pages that belong to the site itself and are kept when the synced content is replaced.
export const SITE_PAGES = ['index.mdx'];
// Pages of docs/ that would replace a page of the site itself.
export const RESERVED_PAGES = ['index.md', '404.md'];

function listFiles(dir, base = dir) {
  if (!fs.existsSync(dir)) return [];
  return fs.readdirSync(dir, { withFileTypes: true }).flatMap((entry) => {
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) return listFiles(full, base);
    return [path.relative(base, full).split(path.sep).join('/')];
  });
}

function paths(siteRoot) {
  return {
    content: path.join(siteRoot, 'src/content/docs'),
    generated: path.join(siteRoot, 'src/generated'),
    assets: path.join(siteRoot, 'public/assets'),
    staging: path.join(siteRoot, '.sync-staging'),
  };
}

// The pages of the site itself refer to the assets of docs/ as /assets/<file>, so every one of them must exist.
function checkSitePageAssets(contentDir, assets) {
  const errors = [];
  for (const page of SITE_PAGES) {
    const file = path.join(contentDir, page);
    if (!fs.existsSync(file)) continue;
    // A site path starts right after a quote, a parenthesis or a space, so /assets/ inside another URL is not one.
    for (const match of fs.readFileSync(file, 'utf8').matchAll(/(?<=["'(\s])\/(assets\/[^"'()\s#?<>{}`]+)/g)) {
      if (!assets.has(match[1])) errors.push(`${page} refers to /${match[1]}, which docs/assets does not have`);
    }
  }
  if (errors.length) throw new Error(errors.join('\n'));
}

// Builds everything in a staging folder first, so a docs folder with an error leaves the content of the
// site as it was, and only then replaces the synced files, which all live inside siteRoot. With editDocsDir,
// the docs/ folder of main, only the pages that exist there get an "Edit this page" link.
export function syncDocs({ docsDir, ref, siteRoot, editDocsDir = null }) {
  const out = paths(siteRoot);
  if (editDocsDir !== null && !fs.statSync(editDocsDir, { throwIfNoEntry: false })?.isDirectory()) {
    throw new Error(`${editDocsDir} is not a folder: --edit-docs needs the docs/ folder of main`);
  }
  const tocPath = path.join(docsDir, 'README.md');
  if (!fs.existsSync(tocPath)) throw new Error(`${tocPath} not found: the docs folder needs a README.md table of contents`);

  const files = listFiles(docsDir);
  const pages = files.filter(isPublishedPage).sort();
  for (const reserved of RESERVED_PAGES) {
    if (pages.includes(reserved)) throw new Error(`docs/${reserved} would replace a page of the site itself, rename it`);
  }
  const assets = new Set(files.filter((rel) => rel.startsWith('assets/')));
  const groups = parseToc(fs.readFileSync(tocPath, 'utf8'));
  const errors = validateToc(groups, pages);
  if (errors.length) throw new Error(`docs/README.md does not match the pages:\n  ${errors.join('\n  ')}`);
  const overviewPath = path.join(docsDir, 'tools/overview.md');
  if (!fs.existsSync(overviewPath)) throw new Error('docs/tools/overview.md not found: the home page shows its tool counts');
  const stats = toolStats(fs.readFileSync(overviewPath, 'utf8'));
  checkSitePageAssets(out.content, assets);

  fs.rmSync(out.staging, { recursive: true, force: true });
  try {
    const published = new Set(pages);
    for (const rel of pages) {
      const editable = editDocsDir === null || fs.existsSync(path.join(editDocsDir, rel));
      const page = toStarlightPage(fs.readFileSync(path.join(docsDir, rel), 'utf8'), { fileRel: rel, published, ref, assets, editable });
      const file = path.join(out.staging, 'content', rel);
      fs.mkdirSync(path.dirname(file), { recursive: true });
      fs.writeFileSync(file, page);
    }
    const assetsDir = path.join(docsDir, 'assets');
    if (fs.existsSync(assetsDir)) fs.cpSync(assetsDir, path.join(out.staging, 'assets'), { recursive: true });
    fs.mkdirSync(path.join(out.staging, 'generated'), { recursive: true });
    fs.writeFileSync(path.join(out.staging, 'generated/sidebar.json'), `${JSON.stringify(toSidebar(groups), null, 2)}\n`);
    fs.writeFileSync(path.join(out.staging, 'generated/stats.json'), `${JSON.stringify(stats, null, 2)}\n`);
  } catch (error) {
    fs.rmSync(out.staging, { recursive: true, force: true });
    throw error;
  }

  fs.mkdirSync(out.content, { recursive: true });
  for (const entry of fs.readdirSync(out.content)) {
    if (!SITE_PAGES.includes(entry)) fs.rmSync(path.join(out.content, entry), { recursive: true, force: true });
  }
  for (const entry of fs.readdirSync(path.join(out.staging, 'content'))) {
    fs.renameSync(path.join(out.staging, 'content', entry), path.join(out.content, entry));
  }
  fs.rmSync(out.generated, { recursive: true, force: true });
  fs.renameSync(path.join(out.staging, 'generated'), out.generated);
  fs.rmSync(out.assets, { recursive: true, force: true });
  if (fs.existsSync(path.join(out.staging, 'assets'))) {
    fs.mkdirSync(path.dirname(out.assets), { recursive: true });
    fs.renameSync(path.join(out.staging, 'assets'), out.assets);
  }
  fs.rmSync(out.staging, { recursive: true, force: true });
  return { pages: pages.length, groups: groups.length, stats };
}
