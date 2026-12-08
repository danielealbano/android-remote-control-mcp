// Copies the docs/ folder of a checkout of the main branch into the Starlight project.
// Usage: node scripts/sync-docs.mjs <path-to-docs> [--ref <git-ref>]
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { isPublishedPage, parseToc, toSidebar, toStarlightPage, validateToc } from './sync-lib.mjs';

const siteRoot = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const contentDir = path.join(siteRoot, 'src/content/docs');
const generatedDir = path.join(siteRoot, 'src/generated');
const assetsOutDir = path.join(siteRoot, 'public/assets');
// Pages that belong to the site itself and are kept when the synced content is replaced.
const SITE_PAGES = ['index.mdx'];

function parseArgs(argv) {
  const args = { docsDir: null, ref: 'main' };
  for (let i = 0; i < argv.length; i += 1) {
    if (argv[i] === '--ref') args.ref = argv[++i];
    else if (!args.docsDir) args.docsDir = argv[i];
    else throw new Error(`unexpected argument "${argv[i]}"`);
  }
  if (!args.docsDir || !args.ref) throw new Error('usage: node scripts/sync-docs.mjs <path-to-docs> [--ref <git-ref>]');
  return args;
}

function listMarkdown(dir, base = dir) {
  return fs.readdirSync(dir, { withFileTypes: true }).flatMap((entry) => {
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) return listMarkdown(full, base);
    return entry.name.endsWith('.md') ? [path.relative(base, full).split(path.sep).join('/')] : [];
  });
}

function cleanGenerated() {
  fs.mkdirSync(contentDir, { recursive: true });
  for (const entry of fs.readdirSync(contentDir)) {
    if (!SITE_PAGES.includes(entry)) fs.rmSync(path.join(contentDir, entry), { recursive: true, force: true });
  }
  fs.rmSync(generatedDir, { recursive: true, force: true });
  fs.rmSync(assetsOutDir, { recursive: true, force: true });
}

function main() {
  const { docsDir: docsArg, ref } = parseArgs(process.argv.slice(2));
  const docsDir = path.resolve(docsArg);
  const tocPath = path.join(docsDir, 'README.md');
  if (!fs.existsSync(tocPath)) throw new Error(`${tocPath} not found: the docs folder needs a README.md table of contents`);

  const pages = listMarkdown(docsDir).filter(isPublishedPage).sort();
  for (const reserved of ['index.md', '404.md']) {
    if (pages.includes(reserved)) throw new Error(`docs/${reserved} would replace a page of the site itself, rename it`);
  }
  const groups = parseToc(fs.readFileSync(tocPath, 'utf8'));
  const errors = validateToc(groups, pages);
  if (errors.length) throw new Error(`docs/README.md does not match the pages:\n  ${errors.join('\n  ')}`);

  cleanGenerated();
  const published = new Set(pages);
  for (const rel of pages) {
    const page = toStarlightPage(fs.readFileSync(path.join(docsDir, rel), 'utf8'), { fileRel: rel, published, ref });
    const out = path.join(contentDir, rel);
    fs.mkdirSync(path.dirname(out), { recursive: true });
    fs.writeFileSync(out, page);
  }
  const assetsDir = path.join(docsDir, 'assets');
  if (fs.existsSync(assetsDir)) fs.cpSync(assetsDir, assetsOutDir, { recursive: true });
  fs.mkdirSync(generatedDir, { recursive: true });
  fs.writeFileSync(path.join(generatedDir, 'sidebar.json'), `${JSON.stringify(toSidebar(groups), null, 2)}\n`);
  console.log(`Synced ${pages.length} pages in ${groups.length} groups from ${docsDir} (links to the repository use ${ref})`);
}

try {
  main();
} catch (error) {
  console.error(`sync-docs: ${error.message}`);
  process.exit(1);
}
