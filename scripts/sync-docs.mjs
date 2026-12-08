// Copies the docs/ folder of a checkout of the main branch into the Starlight project.
// Usage: node scripts/sync-docs.mjs <path-to-docs> [--ref <git-ref>]
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { syncDocs } from './sync.mjs';

const siteRoot = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');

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

try {
  const { docsDir, ref } = parseArgs(process.argv.slice(2));
  const result = syncDocs({ docsDir: path.resolve(docsDir), ref, siteRoot });
  console.log(
    `Synced ${result.pages} pages in ${result.groups} groups, ${result.stats.tools} tools in ` +
      `${result.stats.categories} categories, from ${path.resolve(docsDir)} (links to the repository use ${ref})`,
  );
} catch (error) {
  console.error(`sync-docs: ${error.message}`);
  process.exit(1);
}
