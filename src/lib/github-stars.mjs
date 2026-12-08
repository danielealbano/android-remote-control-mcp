// The star count of the repository, shown in the header next to the GitHub link.
export const REPO = 'danielealbano/android-remote-control-mcp';
export const REPO_URL = `https://github.com/${REPO}`;
export const REPO_API_URL = `https://api.github.com/repos/${REPO}`;
export const BUILD_FETCH_TIMEOUT_MS = 10_000;
export const STORAGE_KEY = 'arc-mcp-stars';

// Counts as GitHub shows them: 895 stays 895, 3971 becomes 4k, 64636 becomes 64.6k and 1250000 becomes 1.3m.
export function formatStars(count) {
  if (!Number.isInteger(count) || count < 0) return '';
  if (count < 1000) return String(count);
  const [value, unit] = count < 999_950 ? [count / 1000, 'k'] : [count / 1_000_000, 'm'];
  return `${value.toFixed(1).replace(/\.0$/, '')}${unit}`;
}

function readCount(response) {
  return response.ok ? response.json().then((repo) => (Number.isInteger(repo?.stargazers_count) ? repo.stargazers_count : null)) : null;
}

let cached = null;

// Reads the count once per build, with the token of the workflow when there is one, since unauthenticated
// requests share a small rate limit, gives up after BUILD_FETCH_TIMEOUT_MS, and gives null when GitHub cannot be
// reached so the build never fails.
export function fetchStarCount(fetchImpl = fetch, token = process.env.GITHUB_TOKEN) {
  cached ??= Promise.resolve()
    .then(() =>
      fetchImpl(REPO_API_URL, {
        headers: { Accept: 'application/vnd.github+json', ...(token ? { Authorization: `Bearer ${token}` } : {}) },
        signal: AbortSignal.timeout(BUILD_FETCH_TIMEOUT_MS),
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
// page reads the current one from GitHub once per visit, sharing that one request between every copy of the header
// on the page, and keeps the build's count when that fails or when the browser refuses to store it.
export function refreshStarCount({ storage, fetchImpl, show }) {
  let saved = null;
  try {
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
        storage.setItem(STORAGE_KEY, String(count));
      } catch {
        // A browser that refuses storage still shows the count, it just asks again on the next page.
      }
      show(count);
      return count;
    })
    .catch(() => null);
}
