// Pure helpers used by sync-docs.mjs to turn the docs/ folder of the main branch into Starlight content.
import path from 'node:path';

export const REPO_URL = 'https://github.com/danielealbano/android-remote-control-mcp';

// Folders of docs/ that are never published: rules for agents, implementation plans, and the assets,
// which are copied to public/assets instead of being treated as pages.
export const UNPUBLISHED_DIRS = ['agents/', 'plans/', 'assets/'];

export const DESCRIPTION_MAX_LENGTH = 160;

export function isPublishedPage(rel) {
  return rel.endsWith('.md') && rel !== 'README.md' && !UNPUBLISHED_DIRS.some((dir) => rel.startsWith(dir));
}

export function toSlug(rel) {
  return rel.replace(/\.md$/, '');
}

export function toRoute(rel) {
  return `/${toSlug(rel)}/`;
}

// The table of contents is docs/README.md: every "## " heading is a sidebar group and every
// "- [Label](page.md)" list item below it is a page of that group, in order, shown in the sidebar
// with the text of its link.
export function parseToc(markdown) {
  const groups = [];
  let inFence = false;
  for (const line of markdown.split('\n')) {
    if (/^\s*(```|~~~)/.test(line)) {
      inFence = !inFence;
      continue;
    }
    if (inFence) continue;
    const heading = line.match(/^##\s+(.+?)\s*$/);
    if (heading) {
      groups.push({ label: heading[1], pages: [], labels: [] });
      continue;
    }
    const item = line.match(/^[-*]\s+\[([^\]]+)\]\(([^)\s#]+)(?:#[^)]*)?\)/);
    if (item) {
      if (groups.length === 0) throw new Error(`TOC entry "${item[2]}" comes before any "## " group heading`);
      groups[groups.length - 1].pages.push(path.posix.normalize(item[2]));
      groups[groups.length - 1].labels.push(item[1]);
    }
  }
  return groups.filter((group) => group.pages.length > 0);
}

export function extractTitle(markdown, rel) {
  const lines = markdown.replace(/^﻿/, '').split('\n');
  const first = lines.findIndex((line) => line.trim() !== '');
  const match = first === -1 ? null : lines[first].match(/^#\s+(.+?)\s*$/);
  if (!match) throw new Error(`${rel}: the first line must be the page title as a "# " heading`);
  return { title: match[1], body: lines.slice(first + 1).join('\n').replace(/^\n+/, '') };
}

function plainText(text) {
  return text
    .replace(/!\[[^\]]*\]\([^)]*\)/g, '')
    .replace(/\[([^\]]+)\]\([^)]*\)/g, '$1')
    .replace(/`([^`]*)`/g, '$1')
    .replace(/[*_]{1,2}([^*_]+)[*_]{1,2}/g, '$1')
    .replace(/<[^>]+>/g, '')
    .replace(/\s+/g, ' ')
    .trim();
}

// The meta description is the first prose paragraph of the page, cut at a word boundary.
export function extractDescription(body) {
  const blocks = [];
  let current = [];
  let inFence = false;
  for (const line of body.split('\n')) {
    if (/^\s*(```|~~~)/.test(line)) inFence = !inFence;
    if (inFence || /^\s*(```|~~~)/.test(line)) {
      if (current.length) blocks.push(current);
      current = [];
      continue;
    }
    if (line.trim() === '') {
      if (current.length) blocks.push(current);
      current = [];
    } else {
      current.push(line);
    }
  }
  if (current.length) blocks.push(current);
  const prose = blocks.find((block) => !/^\s*([|#>!<*-]|\d+\.)/.test(block[0]));
  if (!prose) return '';
  const text = plainText(prose.join(' '));
  if (text.length <= DESCRIPTION_MAX_LENGTH) return text;
  const cut = text.slice(0, DESCRIPTION_MAX_LENGTH - 3);
  return `${cut.slice(0, cut.lastIndexOf(' '))}...`;
}

// Maps a link found in docs/<fileRel> to where it lives on the site: published pages become site
// routes, assets become /assets/ paths, and anything else in the repository becomes a GitHub link.
export function resolveLink(target, { fileRel, published, ref }) {
  if (/^([a-z][a-z0-9+.-]*:|#|\/)/i.test(target)) return target;
  const hashIndex = target.indexOf('#');
  const pathPart = hashIndex === -1 ? target : target.slice(0, hashIndex);
  const anchor = hashIndex === -1 ? '' : target.slice(hashIndex);
  if (pathPart === '') return target;
  const joined = path.posix.normalize(path.posix.join(path.posix.dirname(fileRel), pathPart));
  if (joined.startsWith('../')) {
    const repoPath = path.posix.normalize(path.posix.join('docs', joined));
    if (repoPath.startsWith('../')) throw new Error(`${fileRel}: link "${target}" points outside the repository`);
    return `${REPO_URL}/blob/${ref}/${repoPath}${anchor}`;
  }
  if (joined === 'README.md') return `/${anchor}`;
  if (joined.startsWith('assets/')) return `/${joined}${anchor}`;
  if (isPublishedPage(joined)) {
    if (!published.has(joined)) throw new Error(`${fileRel}: link "${target}" points to a page that does not exist`);
    return `${toRoute(joined)}${anchor}`;
  }
  return `${REPO_URL}/blob/${ref}/docs/${joined}${anchor}`;
}

export function rewriteLinks(body, options) {
  let inFence = false;
  return body
    .split('\n')
    .map((line) => {
      if (/^\s*(```|~~~)/.test(line)) {
        inFence = !inFence;
        return line;
      }
      if (inFence) return line;
      return line
        .replace(/(\]\()([^)\s]+)((?:\s+"[^"]*")?\))/g, (_, open, target, close) => `${open}${resolveLink(target, options)}${close}`)
        .replace(/(\s(?:src|href)=")([^"]+)(")/g, (_, open, target, close) => `${open}${resolveLink(target, options)}${close}`);
    })
    .join('\n');
}

export function toStarlightPage(markdown, options) {
  const { title, body } = extractTitle(markdown, options.fileRel);
  const description = extractDescription(body);
  const frontmatter = ['---', `title: ${JSON.stringify(title)}`];
  if (description) frontmatter.push(`description: ${JSON.stringify(description)}`);
  frontmatter.push('---', '');
  return `${frontmatter.join('\n')}\n${rewriteLinks(body, options)}`;
}

// Every published page must be listed exactly once in the table of contents, and every entry of the
// table of contents must be a published page, so a page is never left out of the sidebar by mistake.
export function validateToc(groups, pages) {
  const errors = [];
  const listed = new Map();
  for (const group of groups) {
    for (const page of group.pages) {
      if (!isPublishedPage(page)) errors.push(`TOC entry "${page}" is not a publishable page`);
      else if (!pages.includes(page)) errors.push(`TOC entry "${page}" does not exist`);
      listed.set(page, (listed.get(page) ?? 0) + 1);
    }
  }
  for (const [page, count] of listed) if (count > 1) errors.push(`TOC lists "${page}" ${count} times`);
  for (const page of pages) if (!listed.has(page)) errors.push(`"${page}" is not listed in docs/README.md`);
  return errors;
}

export function toSidebar(groups) {
  return groups.map((group) => ({
    label: group.label,
    items: group.pages.map((page, i) => ({ label: group.labels[i], slug: toSlug(page) })),
  }));
}
