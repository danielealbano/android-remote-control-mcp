// The star count of the repository, shown in the header next to the GitHub icon.
export const REPO = 'danielealbano/android-remote-control-mcp';
export const REPO_URL = `https://github.com/${REPO}`;
export const REPO_API_URL = `https://api.github.com/repos/${REPO}`;

// 895 stays 895, 1234 becomes 1.2k and 12345 becomes 12k, as GitHub shows its counters.
export function formatStars(count) {
  if (!Number.isInteger(count) || count < 0) return '';
  if (count < 1000) return String(count);
  const thousands = count / 1000;
  return `${thousands < 10 ? Math.floor(thousands * 10) / 10 : Math.floor(thousands)}k`;
}

let cached = null;

// Reads the count once per build, with the token of the workflow when there is one, since unauthenticated
// requests share a small rate limit, and gives null when GitHub cannot be reached so the build never fails.
export function fetchStarCount(fetchImpl = fetch, token = process.env.GITHUB_TOKEN) {
  cached ??= fetchImpl(REPO_API_URL, {
    headers: { Accept: 'application/vnd.github+json', ...(token ? { Authorization: `Bearer ${token}` } : {}) },
  })
    .then((response) => (response.ok ? response.json() : null))
    .then((repo) => (Number.isInteger(repo?.stargazers_count) ? repo.stargazers_count : null))
    .catch(() => null);
  return cached;
}

export function resetStarCountCache() {
  cached = null;
}
