export const GITHUB_REPO_SLUG =
  (process.env.NEXT_PUBLIC_GITHUB_REPO_SLUG || "").trim().replace(/^\/+|\/+$/g, "") ||
  "yusixian/yorozuya";

export const GITHUB_REPO_URL = `https://github.com/${GITHUB_REPO_SLUG}`;
export const GITHUB_RELEASES_URL = `${GITHUB_REPO_URL}/releases`;
export const GITHUB_ISSUES_URL = `${GITHUB_REPO_URL}/issues`;
