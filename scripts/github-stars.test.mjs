import assert from 'node:assert/strict';
import { beforeEach, test } from 'node:test';
import {
  BUILD_FETCH_TIMEOUT_MS,
  REPO_API_URL,
  STORAGE_KEY,
  fetchStarCount,
  formatStars,
  refreshStarCount,
  resetStarCountCache,
} from '../src/lib/github-stars.mjs';

beforeEach(() => resetStarCountCache());

const ok = (count) => async () => ({ ok: true, json: async () => ({ stargazers_count: count }) });

function memoryStorage(initial = {}) {
  const values = { ...initial };
  return {
    values,
    getItem: (key) => (key in values ? values[key] : null),
    setItem: (key, value) => {
      values[key] = value;
    },
  };
}

test('formatStars shows counts the way GitHub does', () => {
  assert.equal(formatStars(0), '0');
  assert.equal(formatStars(895), '895');
  assert.equal(formatStars(1000), '1k');
  assert.equal(formatStars(1234), '1.2k');
  assert.equal(formatStars(3971), '4k');
  assert.equal(formatStars(9999), '10k');
  assert.equal(formatStars(64636), '64.6k');
  assert.equal(formatStars(999949), '999.9k');
  assert.equal(formatStars(999950), '1m');
  assert.equal(formatStars(1250000), '1.3m');
  assert.equal(formatStars(-1), '');
  assert.equal(formatStars(null), '');
});

test('fetchStarCount reads the count once per build with the token and a time limit', async () => {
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
  assert.ok(calls[0].options.signal instanceof AbortSignal);
  assert.equal(BUILD_FETCH_TIMEOUT_MS, 10_000);
});

test('fetchStarCount sends no token when there is none', async () => {
  let headers;
  await fetchStarCount(async (_, options) => {
    headers = options.headers;
    return { ok: true, json: async () => ({ stargazers_count: 1 }) };
  }, '');
  assert.equal('Authorization' in headers, false);
});

test('fetchStarCount gives null when GitHub fails, times out, answers an error or sends no count', async () => {
  assert.equal(await fetchStarCount(async () => { throw new Error('offline'); }, ''), null);
  resetStarCountCache();
  assert.equal(await fetchStarCount(async () => { throw new DOMException('timed out', 'TimeoutError'); }, ''), null);
  resetStarCountCache();
  assert.equal(await fetchStarCount(async () => ({ ok: false, json: async () => ({}) }), ''), null);
  resetStarCountCache();
  assert.equal(await fetchStarCount(async () => ({ ok: true, json: async () => ({ message: 'rate limited' }) }), ''), null);
});

test('refreshStarCount uses the stored count without asking GitHub', async () => {
  const shown = [];
  let fetched = false;
  const count = await refreshStarCount({
    storage: memoryStorage({ [STORAGE_KEY]: '910' }),
    fetchImpl: async () => {
      fetched = true;
      return { ok: true, json: async () => ({}) };
    },
    show: (value) => shown.push(value),
  });
  assert.equal(count, 910);
  assert.deepEqual(shown, [910]);
  assert.equal(fetched, false);
});

test('refreshStarCount asks GitHub once, stores the count and shows it', async () => {
  const storage = memoryStorage();
  const shown = [];
  const count = await refreshStarCount({ storage, fetchImpl: ok(912), show: (value) => shown.push(value) });
  assert.equal(count, 912);
  assert.deepEqual(shown, [912]);
  assert.equal(storage.values[STORAGE_KEY], '912');
});

test('refreshStarCount keeps the build count when GitHub fails or answers no count', async () => {
  const shown = [];
  const show = (value) => shown.push(value);
  assert.equal(await refreshStarCount({ storage: memoryStorage(), fetchImpl: async () => { throw new Error('offline'); }, show }), null);
  assert.equal(await refreshStarCount({ storage: memoryStorage(), fetchImpl: async () => ({ ok: false }), show }), null);
  assert.equal(await refreshStarCount({ storage: memoryStorage(), fetchImpl: async () => ({ ok: true, json: async () => ({}) }), show }), null);
  assert.deepEqual(shown, []);
});

test('refreshStarCount still shows the count when the browser refuses storage', async () => {
  const blocked = {
    getItem: () => {
      throw new DOMException('denied', 'SecurityError');
    },
    setItem: () => {
      throw new DOMException('denied', 'SecurityError');
    },
  };
  const shown = [];
  assert.equal(await refreshStarCount({ storage: blocked, fetchImpl: ok(915), show: (value) => shown.push(value) }), 915);
  assert.deepEqual(shown, [915]);
});
