// Copies the docs/ folder of a release, or of main, into the Starlight project.
// Usage: node scripts/sync-docs.mjs <path-to-docs> [--ref <git-ref>] [--edit-docs <path-to-docs-of-main>]
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { syncDocs } from './sync.mjs';

const siteRoot = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const USAGE = 'usage: node scripts/sync-docs.mjs <path-to-docs> [--ref <git-ref>] [--edit-docs <path-to-docs-of-main>]';

function parseArgs(argv) {
  const args = { docsDir: null, ref: 'main', editDocsDir: null };
  for (let i = 0; i < argv.length; i += 1) {
    if (argv[i] === '--ref') args.ref = argv[++i];
    else if (argv[i] === '--edit-docs') args.editDocsDir = argv[++i];
    else if (!args.docsDir) args.docsDir = argv[i];
    else throw new Error(`unexpected argument "${argv[i]}"`);
  }
  if (!args.docsDir || !args.ref || args.editDocsDir === undefined) throw new Error(USAGE);
  return args;
}

try {
  const { docsDir, ref, editDocsDir } = parseArgs(process.argv.slice(2));
  const result = syncDocs({
    docsDir: path.resolve(docsDir),
    ref,
    siteRoot,
    editDocsDir: editDocsDir === null ? null : path.resolve(editDocsDir),
  });
  console.log(
    `Synced ${result.pages} pages in ${result.groups} groups, ${result.stats.tools} tools in ` +
      `${result.stats.categories} categories, from ${path.resolve(docsDir)} (links to the repository use ${ref})`,
  );
} catch (error) {
  console.error(`sync-docs: ${error.message}`);
  process.exit(1);
}
