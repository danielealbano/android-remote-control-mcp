import { test } from 'node:test';
import assert from 'node:assert/strict';

import { opensLightbox } from '../src/lib/demo-lightbox.mjs';

const click = (overrides = {}) => ({ button: 0, metaKey: false, ctrlKey: false, shiftKey: false, altKey: false, defaultPrevented: false, ...overrides });

test('opensLightbox opens the demos on a plain click', () => {
  assert.equal(opensLightbox(click()), true);
});

test('opensLightbox leaves a click with a modifier key to the link, to open the clip in a new tab or window', () => {
  for (const key of ['metaKey', 'ctrlKey', 'shiftKey', 'altKey']) assert.equal(opensLightbox(click({ [key]: true })), false, key);
});

test('opensLightbox leaves other buttons and clicks another handler took to the browser', () => {
  assert.equal(opensLightbox(click({ button: 1 })), false);
  assert.equal(opensLightbox(click({ defaultPrevented: true })), false);
});
