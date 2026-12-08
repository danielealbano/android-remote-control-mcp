// Copies the docs/ folder of a release, or of main, into the Starlight project.
// Usage: node scripts/sync-docs.mjs <path-to-docs> [--ref <git-ref>] [--edit-docs <path-to-docs-of-main>]
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { parseSyncArgs, syncDocs } from './sync.mjs';

const siteRoot = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');

try {
  const { docsDir, ref, editDocsDir } = parseSyncArgs(process.argv.slice(2));
  const result = syncDocs({ docsDir, ref, siteRoot, editDocsDir });
  console.log(
    `Synced ${result.pages} pages in ${result.groups} groups, ${result.stats.tools} tools in ` +
      `${result.stats.categories} categories, from ${docsDir} (links to the repository use ${ref})`,
  );
} catch (error) {
  console.error(`sync-docs: ${error.message}`);
  process.exit(1);
}
