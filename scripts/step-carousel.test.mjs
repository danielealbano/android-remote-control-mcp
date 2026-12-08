import assert from 'node:assert/strict';
import { before, test } from 'node:test';
import { createMarkdownProcessor } from '@astrojs/markdown-remark';
import rehypeStepCarousel from '../src/lib/rehype-step-carousel.mjs';
import { keyTarget, stepIndex, stepLabel } from '../src/lib/step-carousel.mjs';
import { hashTarget, tabKeyTarget } from '../src/lib/step-tabs.mjs';

let processor;

before(async () => {
  processor = await createMarkdownProcessor({ rehypePlugins: [rehypeStepCarousel], syntaxHighlight: false });
});

const render = async (markdown) => (await processor.render(markdown)).code;
const count = (html, text) => html.split(text).length - 1;

const walkthrough = ['1. Open the page.', '', '   ![The page](/assets/a.png)', '', '2. Choose Add.', '', '   ![The menu](/assets/b.png)', ''].join('\n');

test('a numbered list with one image in each item becomes a carousel named after its headings', async () => {
  const html = await render(`## ChatGPT\n\n### From a computer\n\n${walkthrough}`);
  assert.match(html, /<div class="step-carousel" data-step-carousel="" role="region" aria-roledescription="carousel" aria-label="ChatGPT: From a computer">/);
  assert.match(html, /<ol class="step-carousel-track" tabindex="0" aria-label="ChatGPT: From a computer, 2 steps">/);
  assert.equal(count(html, '<li class="step-carousel-slide">'), 2);
  assert.equal(count(html, 'loading="lazy" decoding="async"'), 2);
  assert.match(html, /<div class="step-carousel-controls" hidden data-pagefind-ignore="">/);
  assert.match(html, /<button type="button" class="step-carousel-prev" aria-label="Previous step"><svg/);
  assert.match(html, /<p class="step-carousel-counter" aria-live="polite">Step 1 of 2<\/p>/);
  assert.match(html, /<button type="button" class="step-carousel-next" aria-label="Next step"><svg/);
  assert.equal(count(html, 'class="step-carousel-dot"'), 2);
  assert.match(html, /aria-label="Step 2"/);
  assert.ok(html.indexOf('Open the page.') < html.indexOf('/assets/a.png'), 'the text of a step stays above its image');
});

test('the name of a carousel follows the last section, drops a subsection of an earlier section, and falls back to Steps', async () => {
  const sectionOnly = await render(`## Gemini\n\n${walkthrough}`);
  assert.match(sectionOnly, /aria-label="Gemini"/);
  const reset = await render(`## ChatGPT\n\n### From the phone\n\n${walkthrough}\n## Gemini\n\n${walkthrough}`);
  assert.match(reset, /aria-label="ChatGPT: From the phone"/);
  assert.match(reset, /aria-label="Gemini"/);
  const none = await render(walkthrough);
  assert.match(none, /aria-label="Steps"/);
});

test('lists that are not walkthroughs stay plain lists', async () => {
  const cases = [
    '1. One step.\n2. Another step.\n',
    '1. Only one step.\n\n   ![The page](/assets/a.png)\n',
    '1. Two images.\n\n   ![A](/assets/a.png) ![B](/assets/b.png)\n\n2. One image.\n\n   ![C](/assets/c.png)\n',
    '1. No image.\n\n2. One image.\n\n   ![C](/assets/c.png)\n',
    '- A bullet.\n\n  ![A](/assets/a.png)\n\n- Another bullet.\n\n  ![B](/assets/b.png)\n',
    // A list that does not start at 1 keeps the numbers GitHub shows, so it stays a list.
    '3. Third step.\n\n   ![A](/assets/a.png)\n\n4. Fourth step.\n\n   ![B](/assets/b.png)\n',
  ];
  for (const markdown of cases) {
    const html = await render(markdown);
    assert.equal(count(html, 'step-carousel'), 0, markdown);
    assert.equal(count(html, 'loading="lazy"'), 0, markdown);
  }
});

test('a walkthrough nested in another list stays a plain list', async () => {
  const nested = ['- Outer item', '', walkthrough.split('\n').map((line) => (line ? `  ${line}` : line)).join('\n')].join('\n');
  const html = await render(nested);
  assert.equal(count(html, 'step-carousel'), 0);
});

const ways = (section, ...names) => [`## ${section}`, '', ...names.flatMap((name) => [`### ${name}`, '', walkthrough])].join('\n');

test('two or more subsections in a row that each hold a walkthrough become tabs named after them', async () => {
  const html = await render(`${ways('ChatGPT', 'From a computer', 'From the phone')}\n${ways('Gemini', 'From a computer', 'From the phone')}`);
  assert.equal(count(html, 'data-step-tabs=""'), 2);
  assert.match(html, /<div role="tablist" aria-label="ChatGPT" class="step-tabs-list" hidden data-pagefind-ignore="">/);
  assert.match(html, /<div role="tablist" aria-label="Gemini" class="step-tabs-list" hidden data-pagefind-ignore="">/);
  assert.match(
    html,
    /<button type="button" role="tab" id="step-tab-0-0" aria-controls="step-panel-0-0" aria-selected="true" tabindex="0" class="step-tabs-tab">From a computer<\/button>/,
  );
  assert.match(
    html,
    /<button type="button" role="tab" id="step-tab-0-1" aria-controls="step-panel-0-1" aria-selected="false" tabindex="-1" class="step-tabs-tab">From the phone<\/button>/,
  );
  assert.match(html, /<div role="tabpanel" id="step-panel-1-1" aria-labelledby="step-tab-1-1" class="step-tabs-panel"><h3[^>]*>From the phone<\/h3>/);
  assert.match(html, /aria-label="Gemini: From the phone"/);
  assert.equal(count(html, 'data-step-carousel=""'), 4);
  assert.ok(html.indexOf('<h2') < html.indexOf('role="tablist"'), 'the section heading stays above its tabs');
});

test('a single walkthrough, or a run with a subsection that has none, keeps plain subsections', async () => {
  const single = await render(ways('Claude.ai', 'From a computer'));
  assert.equal(count(single, 'data-step-tabs'), 0);
  assert.equal(count(single, 'data-step-carousel=""'), 1);
  const mixed = await render(`${ways('ChatGPT', 'From a computer')}\n### Notes\n\nNo walkthrough here.\n`);
  assert.equal(count(mixed, 'data-step-tabs'), 0);
  assert.match(mixed, /<h3[^>]*>Notes<\/h3>/);
});

test('headings already wrapped by another plugin still name carousels and tabs', () => {
  const h = (tagName, properties, children) => ({ type: 'element', tagName, properties, children });
  const t = (value) => ({ type: 'text', value });
  const list = () =>
    h('ol', {}, [h('li', {}, [h('p', {}, [t('One')]), h('p', {}, [h('img', { src: '/a.png', alt: 'A' }, [])])]), h('li', {}, [h('p', {}, [t('Two')]), h('p', {}, [h('img', { src: '/b.png', alt: 'B' }, [])])])]);
  const wrapped = (level, title) => h('div', { className: ['sl-heading-wrapper'] }, [h(`h${level}`, {}, [t(title)])]);
  const tree = { type: 'root', children: [wrapped(2, 'Gemini'), wrapped(3, 'From a computer'), list(), wrapped(3, 'From the phone'), list()] };
  rehypeStepCarousel()(tree);
  const tabs = tree.children[1];
  assert.equal(tabs.properties.dataStepTabs, '');
  assert.deepEqual(
    tabs.children[0].children.map((tab) => tab.children[0].value),
    ['From a computer', 'From the phone'],
  );
  assert.equal(tabs.children[2].children[1].properties.ariaLabel, 'Gemini: From the phone');
});

test('stepIndex rounds the scroll position to the nearest step and stays within the steps', () => {
  assert.equal(stepIndex(0, 500, 5), 0);
  assert.equal(stepIndex(240, 500, 5), 0);
  assert.equal(stepIndex(260, 500, 5), 1);
  assert.equal(stepIndex(2000, 500, 5), 4);
  assert.equal(stepIndex(9000, 500, 5), 4);
  assert.equal(stepIndex(-30, 500, 5), 0);
  assert.equal(stepIndex(300, 0, 5), 0);
  assert.equal(stepIndex(300, 500, 0), 0);
});

test('stepLabel counts the steps from one', () => {
  assert.equal(stepLabel(0, 7), 'Step 1 of 7');
  assert.equal(stepLabel(6, 7), 'Step 7 of 7');
});

test('stepLabel names the items of a carousel that are not steps', () => {
  assert.equal(stepLabel(1, 3, 'Demo'), 'Demo 2 of 3');
});

test('keyTarget moves with the arrow keys, jumps with Home and End, stays within the steps and ignores other keys', () => {
  assert.equal(keyTarget('ArrowRight', 2, 5), 3);
  assert.equal(keyTarget('ArrowLeft', 2, 5), 1);
  assert.equal(keyTarget('Home', 3, 5), 0);
  assert.equal(keyTarget('End', 1, 5), 4);
  assert.equal(keyTarget('ArrowRight', 4, 5), 4);
  assert.equal(keyTarget('ArrowLeft', 0, 5), 0);
  assert.equal(keyTarget('Enter', 2, 5), null);
  assert.equal(keyTarget('ArrowDown', 2, 5), null);
});

test('tabKeyTarget moves with the arrow keys, wrapping at both ends, jumps with Home and End and ignores other keys', () => {
  assert.equal(tabKeyTarget('ArrowRight', 0, 2), 1);
  assert.equal(tabKeyTarget('ArrowRight', 1, 2), 0);
  assert.equal(tabKeyTarget('ArrowLeft', 0, 3), 2);
  assert.equal(tabKeyTarget('ArrowLeft', 2, 3), 1);
  assert.equal(tabKeyTarget('Home', 2, 3), 0);
  assert.equal(tabKeyTarget('End', 0, 3), 2);
  assert.equal(tabKeyTarget('Enter', 1, 3), null);
});

test('hashTarget names the id of a hash and ignores empty and malformed ones', () => {
  assert.equal(hashTarget('#from-the-phone'), 'from-the-phone');
  assert.equal(hashTarget('#caf%C3%A9'), 'café');
  assert.equal(hashTarget(''), null);
  assert.equal(hashTarget('#'), null);
  assert.equal(hashTarget('#%'), null);
});
