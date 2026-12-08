// Pure helpers used by sync-docs.mjs to turn the docs/ folder of a release, or of main on request, into Starlight content.
import path from 'node:path';

export const REPO_URL = 'https://github.com/danielealbano/android-remote-control-mcp';

// Folders of docs/ that are never published: rules for agents, implementation plans, and the assets,
// which are copied to public/assets instead of being treated as pages.
export const UNPUBLISHED_DIRS = ['agents/', 'plans/', 'assets/'];

export const DESCRIPTION_MAX_LENGTH = 160;

// The "Edit this page" link of a page points to its file on main, where changes are made, and a page that no
// longer exists on main gets none.
export const EDIT_BASE_URL = `${REPO_URL}/edit/main/docs/`;

export function splitLines(text) {
  return text.replace(/^﻿/, '').split(/\r?\n/);
}

export function isPublishedPage(rel) {
  return rel.endsWith('.md') && rel !== 'README.md' && !UNPUBLISHED_DIRS.some((dir) => rel.startsWith(dir));
}

export function toSlug(rel) {
  return rel.replace(/\.md$/, '');
}

export function toRoute(rel) {
  return `/${toSlug(rel)}/`;
}

// Tracks fenced code blocks the way CommonMark does, at any indentation so fences inside list items count:
// a fence of 3 or more backticks or tildes opens a block, which only a fence of the same character and at
// least the same length closes.
export function createFenceTracker() {
  let open = null;
  return (line) => {
    const fence = line.match(/^\s*(`{3,}|~{3,})/);
    if (open === null) {
      if (fence) {
        open = fence[1];
        return true;
      }
      return false;
    }
    if (fence && fence[1][0] === open[0] && fence[1].length >= open.length && line.trim() === fence[1]) {
      open = null;
    }
    return true;
  };
}

// The table of contents is docs/README.md: every "## " heading is a sidebar group and every
// "- [Label](page.md)" list item below it is a page of that group, in order, shown in the sidebar
// with the text of its link.
export function parseToc(markdown) {
  const groups = [];
  const inFence = createFenceTracker();
  for (const line of splitLines(markdown)) {
    if (inFence(line)) continue;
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
  const lines = splitLines(markdown);
  const first = lines.findIndex((line) => line.trim() !== '');
  const match = first === -1 ? null : lines[first].match(/^#\s+(.+?)\s*$/);
  if (!match) throw new Error(`${rel}: the first line must be the page title as a "# " heading`);
  return { title: match[1], body: lines.slice(first + 1).join('\n').replace(/^\n+/, '') };
}

// Splits a line into code spans and the text around them, so code is never treated as markdown.
function splitCodeSpans(line) {
  const parts = [];
  const pattern = /(`+)([\s\S]*?[^`])\1(?!`)/g;
  let last = 0;
  for (const match of line.matchAll(pattern)) {
    if (match.index > last) parts.push({ code: false, text: line.slice(last, match.index) });
    parts.push({ code: true, text: match[0], content: match[2] });
    last = match.index + match[0].length;
  }
  if (last < line.length) parts.push({ code: false, text: line.slice(last) });
  return parts;
}

const HTML_ENTITIES = { amp: '&', lt: '<', gt: '>', quot: '"', apos: "'", '#39': "'", nbsp: ' ' };

function plainText(text) {
  return splitCodeSpans(text)
    .map((part) => {
      if (part.code) return part.content.trim();
      // Escaped characters are set aside first, so an escaped bracket or asterisk is never read as markup.
      const escaped = [];
      return part.text
        .replace(/\\([!-/:-@[-`{-~])/g, (_, char) => `\u0000${escaped.push(char) - 1}\u0000`)
        .replace(/!\[[^\]]*\]\([^)]*\)/g, '')
        .replace(/!\[[^\]]*\]\[[^\]]*\]/g, '')
        .replace(/\[([^\]]+)\]\([^)]*\)/g, '$1')
        .replace(/\[([^\]]+)\]\[[^\]]*\]/g, '$1')
        .replace(/\[\^[^\]]+\]/g, '')
        .replace(/\[([^\]]+)\]/g, '$1')
        .replace(/\*\*([^*]+)\*\*/g, '$1')
        .replace(/\*([^*\s][^*]*?)\*/g, '$1')
        .replace(/(^|\W)__?([^_\s][^_]*?)__?(?=\W|$)/g, '$1$2')
        .replace(/<[^>]+>/g, '')
        .replace(/&(amp|lt|gt|quot|apos|#39|nbsp);/g, (_, name) => HTML_ENTITIES[name])
        .replace(/\u0000(\d+)\u0000/g, (_, index) => escaped[Number(index)]);
    })
    .join('')
    .replace(/\s+/g, ' ')
    .trim();
}

// The meta description is the first prose paragraph of the page, cut at a word boundary.
export function extractDescription(body) {
  const blocks = [];
  let current = [];
  const inFence = createFenceTracker();
  for (const line of splitLines(body)) {
    if (inFence(line) || line.trim() === '') {
      if (current.length) blocks.push(current);
      current = [];
    } else {
      current.push(line);
    }
  }
  if (current.length) blocks.push(current);
  const prose = blocks.find((block) => !/^\s*([|#>!<*-]|\d+\.|\[[^\]]+\]:)/.test(block[0]));
  if (!prose) return '';
  const text = plainText(prose.join(' '));
  if (text.length <= DESCRIPTION_MAX_LENGTH) return text;
  const cut = text.slice(0, DESCRIPTION_MAX_LENGTH - 3);
  const space = cut.lastIndexOf(' ');
  return `${(space > 0 ? cut.slice(0, space) : cut).replace(/[\s,;:.!?-]+$/, '')}...`;
}

// Maps a link found in docs/<fileRel> to where it lives on the site: published pages become site
// routes, assets become /assets/ paths, and anything else in the repository becomes a GitHub link.
export function resolveLink(target, { fileRel, published, ref, assets }) {
  const bracketed = target.match(/^<(.*)>$/);
  if (bracketed) return `<${resolveLink(bracketed[1], { fileRel, published, ref, assets })}>`;
  if (/^([a-z][a-z0-9+.-]*:|#|\/)/i.test(target)) return target;
  const hashIndex = target.indexOf('#');
  const pathPart = hashIndex === -1 ? target : target.slice(0, hashIndex);
  const anchor = hashIndex === -1 ? '' : target.slice(hashIndex);
  if (pathPart === '') return target;
  const joined = path.posix.normalize(path.posix.join(path.posix.dirname(fileRel), pathPart));
  if (joined === '..' || joined.startsWith('../') || joined === '.' || joined === './') {
    const repoPath = path.posix.normalize(path.posix.join('docs', joined)).replace(/\/$/, '');
    if (repoPath === '..' || repoPath.startsWith('../')) {
      throw new Error(`${fileRel}: link "${target}" points outside the repository`);
    }
    return repoPath === '.' ? `${REPO_URL}/tree/${ref}${anchor}` : `${REPO_URL}/blob/${ref}/${repoPath}${anchor}`;
  }
  // The table of contents is the sidebar of the site, so a link to it goes to the home page.
  if (joined === 'README.md') return '/';
  if (joined.startsWith('assets/')) {
    if (assets && !assets.has(joined)) throw new Error(`${fileRel}: link "${target}" points to an asset that does not exist`);
    return `/${joined}${anchor}`;
  }
  if (isPublishedPage(joined)) {
    if (!published.has(joined)) throw new Error(`${fileRel}: link "${target}" points to a page that does not exist`);
    return `${toRoute(joined)}${anchor}`;
  }
  if (published.has(`${joined.replace(/\/$/, '')}.md`)) {
    throw new Error(`${fileRel}: link "${target}" names a page without its .md extension, which GitHub cannot follow`);
  }
  return `${REPO_URL}/blob/${ref}/docs/${joined}${anchor}`;
}

function rewriteInlineLinks(text, options) {
  return splitCodeSpans(text)
    .map((part) =>
      part.code
        ? part.text
        : part.text
            .replace(/(\]\()(<[^>\n]*>|[^)\s]+)((?:\s+"[^"]*")?\))/g, (_, open, target, close) => `${open}${resolveLink(target, options)}${close}`)
            .replace(/(\s(?:src|href)=")([^"]+)(")/g, (_, open, target, close) => `${open}${resolveLink(target, options)}${close}`),
    )
    .join('');
}

export function rewriteLinks(body, options) {
  const inFence = createFenceTracker();
  return splitLines(body)
    .map((line) => {
      if (inFence(line)) return line;
      // A reference definition, but never a footnote ([^1]: text), whose text is not a link.
      const definition = line.match(/^( {0,3}\[(?!\^)[^\]]+\]:\s*)(<[^>]*>|\S+)(.*)$/);
      if (definition) return `${definition[1]}${resolveLink(definition[2], options)}${definition[3]}`;
      return rewriteInlineLinks(line, options);
    })
    .join('\n');
}

export function toStarlightPage(markdown, options) {
  const { title, body } = extractTitle(markdown, options.fileRel);
  const description = extractDescription(body);
  const frontmatter = ['---', `title: ${JSON.stringify(title)}`];
  if (description) frontmatter.push(`description: ${JSON.stringify(description)}`);
  // A page built from a release that no longer exists on main gets no edit link, which would be a 404.
  frontmatter.push(`editUrl: ${options.editable === false ? 'false' : JSON.stringify(`${EDIT_BASE_URL}${options.fileRel}`)}`);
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

// Counts the tools and the categories in the table of docs/tools/overview.md, one row per category with
// its tools as code spans, and checks them against the "exposes N tools in M categories" sentence of the
// page, so the numbers the site shows never drift from the reference.
export function toolStats(overview) {
  let categories = 0;
  let tools = 0;
  for (const line of splitLines(overview)) {
    if (!/^\|\s*\[[^\]]+\]\([^)]+\.md\)\s*\|/.test(line)) continue;
    categories += 1;
    tools += (line.split('|')[2].match(/`[^`]+`/g) ?? []).length;
  }
  if (categories === 0) throw new Error('tools/overview.md has no table of tool categories');
  const stated = overview.match(/exposes (\d+) tools in (\d+) categories/);
  if (!stated) throw new Error('tools/overview.md does not say how many tools it exposes, as "exposes N tools in M categories"');
  if (Number(stated[1]) !== tools || Number(stated[2]) !== categories) {
    throw new Error(
      `tools/overview.md says ${stated[1]} tools in ${stated[2]} categories, but its table lists ${tools} tools in ${categories} categories`,
    );
  }
  return { tools, categories };
}
