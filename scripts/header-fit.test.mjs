import assert from 'node:assert/strict';
import { test } from 'node:test';
import { FIT_LEVELS, fitHeader } from '../src/lib/header-fit.mjs';

function header(fitsFrom) {
  const tried = [];
  let level = null;
  const result = fitHeader({
    setLevel: (value) => {
      level = value;
      tried.push(value);
    },
    overflows: () => fitsFrom === null || Number(level) < fitsFrom,
  });
  return { result, tried, level };
}

test('fitHeader keeps every word when they fit', () => {
  assert.deepEqual(header(0), { result: '0', tried: ['0'], level: '0' });
});

test('fitHeader gives up the words of Star and GitHub before the word of the website', () => {
  assert.deepEqual(header(1), { result: '1', tried: ['0', '1'], level: '1' });
  assert.deepEqual(header(2), { result: '2', tried: ['0', '1', '2'], level: '2' });
});

test('fitHeader stays on the last level when nothing fits', () => {
  assert.deepEqual(header(null), { result: '2', tried: ['0', '1', '2'], level: '2' });
  assert.deepEqual(FIT_LEVELS, ['0', '1', '2']);
});
