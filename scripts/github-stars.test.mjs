import assert from 'node:assert/strict';
import { beforeEach, test } from 'node:test';
import { REPO_API_URL, fetchStarCount, formatStars, resetStarCountCache } from '../src/lib/github-stars.mjs';

beforeEach(() => resetStarCountCache());

test('formatStars shows counts the way GitHub does', () => {
  assert.equal(formatStars(0), '0');
  assert.equal(formatStars(895), '895');
  assert.equal(formatStars(1000), '1k');
  assert.equal(formatStars(1234), '1.2k');
  assert.equal(formatStars(9999), '9.9k');
  assert.equal(formatStars(12345), '12k');
  assert.equal(formatStars(-1), '');
  assert.equal(formatStars(null), '');
});

test('fetchStarCount reads the count once per build and sends the token when there is one', async () => {
  const calls = [];
  const fakeFetch = async (url, options) => {
    calls.push({ url, options });
    return { ok: true, json: async () => ({ stargazers_count: 895 }) };
  };
  assert.equal(await fetchStarCount(fakeFetch, 'token-1'), 895);
  assert.equal(await fetchStarCount(fakeFetch, 'token-1'), 895);
  assert.equal(calls.length, 1);
  assert.equal(calls[0].url, REPO_API_URL);
  assert.equal(calls[0].options.headers.Authorization, 'Bearer token-1');
});

test('fetchStarCount sends no token when there is none', async () => {
  let headers;
  await fetchStarCount(async (_, options) => {
    headers = options.headers;
    return { ok: true, json: async () => ({ stargazers_count: 1 }) };
  }, '');
  assert.equal('Authorization' in headers, false);
});

test('fetchStarCount gives null when GitHub fails, answers an error or sends no count', async () => {
  assert.equal(await fetchStarCount(async () => { throw new Error('offline'); }, ''), null);
  resetStarCountCache();
  assert.equal(await fetchStarCount(async () => ({ ok: false, json: async () => ({}) }), ''), null);
  resetStarCountCache();
  assert.equal(await fetchStarCount(async () => ({ ok: true, json: async () => ({ message: 'rate limited' }) }), ''), null);
});
