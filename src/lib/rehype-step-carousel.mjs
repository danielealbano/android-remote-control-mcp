// Turns the screenshot walkthroughs of the docs into carousels, and the ways to do the same thing into tabs.
//
// In docs/ a walkthrough is a plain numbered list that starts at 1, has at least two items, is not inside another
// list and holds exactly one image in each item, which GitHub shows as an illustrated list. On the site that list
// becomes the track of a carousel, scrolling sideways one step at a time, followed by its controls.
//
// When every subsection (h3) of a section (an h2) holds a walkthrough, and there are at least two, such as "From a
// computer" and "From the phone", those subsections become the panels of a tab group, one tab per subsection named
// after it, so the page shows one way at a time.
//
// The controls and the tabs are hidden until src/lib/step-carousel.mjs and src/lib/step-tabs.mjs wire them up in
// the browser, so without JavaScript every walkthrough shows, each with its heading, and its track still scrolls.

const element = (tagName, properties = {}, children = []) => ({ type: 'element', tagName, properties, children });
const text = (value) => ({ type: 'text', value });
const isElement = (node, tagName) => node?.type === 'element' && (tagName === undefined || node.tagName === tagName);
const elementChildren = (node) => (node.children ?? []).filter((child) => child.type === 'element');
const classes = (node) => [node.properties?.className ?? []].flat();
const isHeading = (node, level) => isElement(node, `h${level}`);

function findAll(node, test, found = []) {
  for (const child of node.children ?? []) {
    if (test(child)) found.push(child);
    findAll(child, test, found);
  }
  return found;
}

function textOf(node) {
  if (node.type === 'text') return node.value;
  return (node.children ?? []).map(textOf).join('');
}

// The heading a node is or holds, for headings that another plugin has already wrapped in an element.
function headingOf(node, level) {
  if (isHeading(node, level)) return node;
  return isElement(node) ? findAll(node, (n) => isHeading(n, level))[0] : undefined;
}

export function isStepList(node) {
  if (!isElement(node, 'ol')) return false;
  const start = node.properties?.start;
  if (start !== undefined && Number(start) !== 1) return false;
  const items = elementChildren(node);
  return items.length >= 2 && items.every((item) => isElement(item, 'li') && findAll(item, (n) => isElement(n, 'img')).length === 1);
}

function arrow(path) {
  return element(
    'svg',
    { viewBox: '0 0 24 24', width: '20', height: '20', ariaHidden: 'true', fill: 'none', stroke: 'currentColor', strokeWidth: '2', strokeLinecap: 'round', strokeLinejoin: 'round' },
    [element('path', { d: path })],
  );
}

export function toCarousel(list, label) {
  const items = elementChildren(list);
  for (const image of findAll(list, (node) => isElement(node, 'img'))) {
    image.properties = { ...image.properties, loading: 'lazy', decoding: 'async' };
  }
  for (const item of items) {
    item.properties = { ...item.properties, className: [...classes(item), 'step-carousel-slide'] };
  }
  const track = {
    ...list,
    properties: { ...list.properties, className: [...classes(list), 'step-carousel-track'], tabIndex: 0, ariaLabel: `${label}, ${items.length} steps` },
  };
  return element('div', { className: ['step-carousel'], dataStepCarousel: '', role: 'region', ariaRoleDescription: 'carousel', ariaLabel: label }, [
    track,
    // The controls repeat what the steps say, so the search index of the site leaves them out.
    element('div', { className: ['step-carousel-controls'], hidden: true, dataPagefindIgnore: '' }, [
      element('button', { type: 'button', className: ['step-carousel-prev'], ariaLabel: 'Previous step' }, [arrow('M15 18l-6-6 6-6')]),
      element('p', { className: ['step-carousel-counter'], ariaLive: 'polite' }, [text(`Step 1 of ${items.length}`)]),
      element('button', { type: 'button', className: ['step-carousel-next'], ariaLabel: 'Next step' }, [arrow('M9 18l6-6-6-6')]),
      element(
        'div',
        { className: ['step-carousel-dots'] },
        items.map((_, index) => element('button', { type: 'button', className: ['step-carousel-dot'], ariaLabel: `Step ${index + 1}` })),
      ),
    ]),
  ]);
}

// Each carousel is named after the section and subsection it is in, such as "ChatGPT: From a computer".
function carousels(children) {
  let section = '';
  let subsection = '';
  return children.map((node) => {
    const h2 = headingOf(node, 2);
    const h3 = h2 ? undefined : headingOf(node, 3);
    if (h2) {
      section = textOf(h2).trim();
      subsection = '';
      return node;
    }
    if (h3) {
      subsection = textOf(h3).trim();
      return node;
    }
    if (!isStepList(node)) return node;
    return toCarousel(node, [section, subsection].filter(Boolean).join(': ') || 'Steps');
  });
}

const hasCarousel = (nodes) => nodes.some((node) => isElement(node) && classes(node).includes('step-carousel'));

export function toTabs(section, subsections, group) {
  const tabs = subsections.map(({ heading }, index) =>
    element(
      'button',
      {
        type: 'button',
        role: 'tab',
        id: `step-tab-${group}-${index}`,
        ariaControls: `step-panel-${group}-${index}`,
        ariaSelected: index === 0 ? 'true' : 'false',
        tabIndex: index === 0 ? 0 : -1,
        className: ['step-tabs-tab'],
      },
      [text(textOf(heading).trim())],
    ),
  );
  const panels = subsections.map(({ nodes }, index) =>
    element('div', { role: 'tabpanel', id: `step-panel-${group}-${index}`, ariaLabelledby: `step-tab-${group}-${index}`, className: ['step-tabs-panel'] }, nodes),
  );
  return element('div', { className: ['step-tabs'], dataStepTabs: '' }, [
    element('div', { role: 'tablist', ariaLabel: section || 'Ways', className: ['step-tabs-list'], hidden: true, dataPagefindIgnore: '' }, tabs),
    ...panels,
  ]);
}

// Turns the subsections of a section into tabs when there are at least two and every one holds a carousel.
function tabs(children) {
  const out = [];
  let section = '';
  let group = 0;
  let index = 0;
  while (index < children.length) {
    const node = children[index];
    const h2 = headingOf(node, 2);
    if (h2) section = textOf(h2).trim();
    if (!headingOf(node, 3)) {
      out.push(node);
      index += 1;
      continue;
    }
    const run = [];
    while (index < children.length && headingOf(children[index], 3)) {
      const heading = headingOf(children[index], 3);
      const nodes = [children[index]];
      index += 1;
      while (index < children.length && !headingOf(children[index], 2) && !headingOf(children[index], 3)) {
        nodes.push(children[index]);
        index += 1;
      }
      run.push({ heading, nodes });
    }
    // Only a run of walkthroughs becomes tabs; any subsection without one keeps the run as plain sections.
    if (run.length >= 2 && run.every(({ nodes }) => hasCarousel(nodes))) {
      out.push(toTabs(section, run, group));
      group += 1;
    } else {
      for (const { nodes } of run) out.push(...nodes);
    }
  }
  return out;
}

export default function rehypeStepCarousel() {
  return (tree) => {
    tree.children = tabs(carousels(tree.children ?? []));
  };
}
