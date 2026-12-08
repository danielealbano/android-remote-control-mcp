import assert from 'node:assert/strict';
import { before, test } from 'node:test';
import { createMarkdownProcessor } from '@astrojs/markdown-remark';
import rehypeStepCarousel from '../src/lib/rehype-step-carousel.mjs';
import { keyTarget, stepIndex, stepLabel } from '../src/lib/step-carousel.mjs';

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
  assert.match(html, /<div class="step-carousel-controls" hidden>/);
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
