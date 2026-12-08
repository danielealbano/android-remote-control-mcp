// Turns the screenshot walkthroughs of the docs into carousels. In docs/ a walkthrough is a plain numbered list
// whose every item holds exactly one image, which GitHub shows as an illustrated list, and on the site that list
// becomes the track of a carousel, scrolling sideways one step at a time, followed by its controls. The controls are
// hidden until src/lib/step-carousel.mjs wires them up in the browser, so without JavaScript the track still scrolls.

const element = (tagName, properties = {}, children = []) => ({ type: 'element', tagName, properties, children });
const text = (value) => ({ type: 'text', value });
const isElement = (node, tagName) => node?.type === 'element' && (tagName === undefined || node.tagName === tagName);
const elementChildren = (node) => (node.children ?? []).filter((child) => child.type === 'element');
const classes = (node) => [node.properties?.className ?? []].flat();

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

// A list of at least two items, each with exactly one image, is a walkthrough.
export function isStepList(node) {
  if (!isElement(node, 'ol')) return false;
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
    element('div', { className: ['step-carousel-controls'], hidden: true }, [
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
export default function rehypeStepCarousel() {
  return (tree) => {
    let section = '';
    let subsection = '';
    tree.children = (tree.children ?? []).map((node) => {
      const heading = isElement(node, 'h2') || isElement(node, 'h3') ? node : findAll(node, (n) => isElement(n, 'h2') || isElement(n, 'h3'))[0];
      if (heading) {
        const title = textOf(heading).trim();
        if (heading.tagName === 'h2') {
          section = title;
          subsection = '';
        } else {
          subsection = title;
        }
        return node;
      }
      if (!isStepList(node)) return node;
      const label = [section, subsection].filter(Boolean).join(': ') || 'Steps';
      return toCarousel(node, label);
    });
  };
}
