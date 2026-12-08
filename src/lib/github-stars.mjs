// The star count of the repository, shown in the header next to the GitHub link.
export const REPO = 'danielealbano/android-remote-control-mcp';
export const REPO_URL = `https://github.com/${REPO}`;
export const REPO_API_URL = `https://api.github.com/repos/${REPO}`;
export const BUILD_FETCH_TIMEOUT_MS = 10_000;
export const STORAGE_KEY = 'arc-mcp-stars';

const oneDecimal = (value) => value.toFixed(1).replace(/\.0$/, '');

// Counts as GitHub shows them: 895 stays 895, 3971 becomes 4k and 64636 becomes 64.6k, while from 100k GitHub shows
// whole thousands, so 252531 becomes 253k. No repository has a million stars to compare with, so millions keep one
// decimal like the thousands below 100k, and 1250000 becomes 1.3m.
export function formatStars(count) {
  if (!Number.isInteger(count) || count < 0) return '';
  if (count < 1000) return String(count);
  if (count < 100_000) return `${oneDecimal(count / 1000)}k`;
  if (count < 999_500) return `${Math.round(count / 1000)}k`;
  return `${oneDecimal(count / 1_000_000)}m`;
}

function readCount(response) {
  return response.ok ? response.json().then((repo) => (Number.isInteger(repo?.stargazers_count) ? repo.stargazers_count : null)) : null;
}

let cached = null;

// Reads the count once per build, with the token of the workflow when there is one, since unauthenticated
// requests share a small rate limit, gives up after timeoutMs, and gives null when GitHub cannot be reached, answers
// an error such as the rate limit, or sends no count, so the build never fails.
export function fetchStarCount(fetchImpl = fetch, token = process.env.GITHUB_TOKEN, timeoutMs = BUILD_FETCH_TIMEOUT_MS) {
  cached ??= Promise.resolve()
    .then(() =>
      fetchImpl(REPO_API_URL, {
        headers: { Accept: 'application/vnd.github+json', ...(token ? { Authorization: `Bearer ${token}` } : {}) },
        signal: AbortSignal.timeout(timeoutMs),
      }),
    )
    .then(readCount)
    .catch(() => null);
  return cached;
}

export function resetStarCountCache() {
  cached = null;
}

// In the browser, the count of the build can be weeks old, since the site is published with each release, so the
// page reads the current one from GitHub and stores it for the rest of the visit, sharing that one request between
// every copy of the header on the page. It keeps the count of the build when GitHub cannot be reached, answers an
// error such as the rate limit, or sends no count, and when the browser refuses storage it still shows the count it
// read, asking GitHub again on the next page.
export function refreshStarCount({ getStorage, fetchImpl, show }) {
  let storage = null;
  let saved = null;
  try {
    storage = getStorage();
    saved = storage.getItem(STORAGE_KEY);
  } catch {
    saved = null;
  }
  if (saved !== null && Number.isInteger(Number(saved))) {
    show(Number(saved));
    return Promise.resolve(Number(saved));
  }
  return Promise.resolve()
    .then(() => fetchImpl(REPO_API_URL, { headers: { Accept: 'application/vnd.github+json' } }))
    .then(readCount)
    .then((count) => {
      if (count === null) return null;
      try {
        storage?.setItem(STORAGE_KEY, String(count));
      } catch {
        // Covered by the comment above: the count is shown and the next page asks again.
      }
      show(count);
      return count;
    })
    .catch(() => null);
}
