// A hash of the sources of the site, which the build records after it runs ("postbuild" in package.json) and the
// browser test compares, so it tests a build of the current sources, while a checkout that only touches the times
// of the files does not make an up-to-date build look stale.
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

export const SOURCES = ['src', 'public', 'astro.config.mjs', 'package.json', 'package-lock.json'];
export const RECORD = '.build-sources-hash';

function files(root, entry) {
  const full = path.join(root, entry);
  if (!fs.existsSync(full)) return [];
  if (!fs.statSync(full).isDirectory()) return [entry];
  return fs.readdirSync(full).flatMap((name) => files(root, path.join(entry, name)));
}

export function sourcesHash(root, sources = SOURCES) {
  const hash = crypto.createHash('sha256');
  for (const file of sources.flatMap((entry) => files(root, entry)).sort()) {
    hash.update(file.split(path.sep).join('/'));
    hash.update('\0');
    hash.update(fs.readFileSync(path.join(root, file)));
    hash.update('\0');
  }
  return hash.digest('hex');
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  const root = fileURLToPath(new URL('../', import.meta.url));
  fs.writeFileSync(path.join(root, RECORD), `${sourcesHash(root)}\n`);
}
