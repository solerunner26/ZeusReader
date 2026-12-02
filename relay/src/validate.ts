/**
 * Pure validation helpers for the relay worker.
 * Kept free of Cloudflare bindings so they can be unit-tested with plain Node.
 */

/** The pairing token that used to be the built-in default. Public knowledge: never valid. */
export const LEGACY_PUBLIC_TOKEN = "zeus-dev-pairing-token";

export const ALLOWED_FORMATS = new Set([
  "epub",
  "pdf",
  "mobi",
  "azw",
  "azw3",
  "kf8",
  "txt",
  "html",
  "htm",
  "cbz",
  "cbr",
  "doc",
  "docx",
]);

/** Constant-time string comparison (no early exit on first mismatch). */
export function constantTimeEqual(a: string, b: string): boolean {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) {
    diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  }
  return diff === 0;
}

/** True when a configured token is present and not the legacy public default. */
export function isTokenConfigured(token: string | undefined): boolean {
  const t = (token || "").trim();
  return t.length >= 8 && t !== LEGACY_PUBLIC_TOKEN;
}

function isPrivateIpv4(host: string): boolean {
  const m = host.match(/^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$/);
  if (!m) return false;
  const [a, b] = [Number(m[1]), Number(m[2])];
  if (a === 10 || a === 127 || a === 0) return true;
  if (a === 172 && b >= 16 && b <= 31) return true;
  if (a === 192 && b === 168) return true;
  if (a === 169 && b === 254) return true; // link-local / cloud metadata
  if (a === 100 && b >= 64 && b <= 127) return true; // CGNAT
  return false;
}

export interface UrlCheck {
  ok: boolean;
  reason?: string;
}

/**
 * Guard against SSRF through /v1/transfers: HTTPS only, no embedded
 * credentials, no localhost / private / link-local hosts, default port only.
 * (Hostname-to-private-IP DNS rebinding cannot be fully excluded from a
 * Worker; downloads are additionally size-capped and magic-byte checked.)
 */
export function validateDownloadUrl(raw: string): UrlCheck {
  let url: URL;
  try {
    url = new URL(raw);
  } catch {
    return { ok: false, reason: "Invalid download URL" };
  }
  if (url.protocol !== "https:") return { ok: false, reason: "Only https download URLs are allowed" };
  if (url.username || url.password) return { ok: false, reason: "Credentials in URL are not allowed" };
  if (url.port && url.port !== "443") return { ok: false, reason: "Only the default https port is allowed" };
  const host = url.hostname.toLowerCase();
  if (!host) return { ok: false, reason: "Missing host" };
  if (host === "localhost" || host.endsWith(".localhost") || host.endsWith(".local") || host.endsWith(".internal")) {
    return { ok: false, reason: "Local hosts are not allowed" };
  }
  if (isPrivateIpv4(host)) return { ok: false, reason: "Private network hosts are not allowed" };
  if (host.startsWith("[") && (host.includes("::1") || host.toLowerCase().startsWith("[fe80"))) {
    return { ok: false, reason: "Local hosts are not allowed" };
  }
  return { ok: true };
}

export function sanitizeFormat(raw: string): string | null {
  const fmt = (raw || "").toLowerCase().replace(/^\./, "").trim();
  return ALLOWED_FORMATS.has(fmt) ? fmt : null;
}

/** Stream a response body into memory with a hard byte cap. Returns null when the cap is exceeded. */
export async function readBodyWithCap(resp: Response, maxBytes: number): Promise<ArrayBuffer | null> {
  const declared = Number(resp.headers.get("content-length") || "0");
  if (declared > maxBytes) return null;
  if (!resp.body) {
    const buf = await resp.arrayBuffer();
    return buf.byteLength > maxBytes ? null : buf;
  }
  const reader = resp.body.getReader();
  const chunks: Uint8Array[] = [];
  let total = 0;
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    if (value) {
      total += value.byteLength;
      if (total > maxBytes) {
        await reader.cancel().catch(() => undefined);
        return null;
      }
      chunks.push(value);
    }
  }
  const out = new Uint8Array(total);
  let off = 0;
  for (const c of chunks) {
    out.set(c, off);
    off += c.byteLength;
  }
  return out.buffer;
}

/** Stronger per-format magic check on top of the disguised/HTML rejection. */
export function checkMagic(bytes: Uint8Array, format: string): { ok: boolean; reason?: string } {
  if (bytes.length < 4) return { ok: false, reason: "Empty file" };
  const head = new TextDecoder("utf-8").decode(bytes.slice(0, 256)).trim().toLowerCase();
  if (head.startsWith("<!doctype html") || head.startsWith("<html")) {
    return { ok: false, reason: "HTML verification page returned instead of book binary" };
  }
  if (bytes[0] === 0x4d && bytes[1] === 0x5a) return { ok: false, reason: "Executable binary rejected" };
  if (bytes[0] === 0x7f && bytes[1] === 0x45 && bytes[2] === 0x4c && bytes[3] === 0x46) {
    return { ok: false, reason: "Executable binary rejected" };
  }
  const isZip = bytes[0] === 0x50 && bytes[1] === 0x4b && bytes[2] === 0x03 && bytes[3] === 0x04;
  const isPdf = head.startsWith("%pdf-");
  switch (format) {
    case "pdf":
      return isPdf ? { ok: true } : { ok: false, reason: "Expected PDF but magic bytes do not match" };
    case "epub":
    case "cbz":
    case "docx":
      return isZip ? { ok: true } : { ok: false, reason: `Expected ZIP-based ${format} but magic bytes do not match` };
    default:
      return { ok: true };
  }
}

/** Lowercase, drop punctuation, collapse whitespace for fuzzy matching. */
export function normalizeSearchText(value: string): string {
  return value
    .toLowerCase()
    .replace(/[^a-z0-9\s]/g, " ")
    .replace(/\s+/g, " ")
    .trim();
}

function bigramDice(a: string, b: string): number {
  if (a === b) return 1;
  if (a.length < 2 || b.length < 2) return 0;
  const grams = new Map<string, number>();
  for (let i = 0; i < a.length - 1; i++) grams.set(a.slice(i, i + 2), (grams.get(a.slice(i, i + 2)) || 0) + 1);
  let hits = 0;
  for (let i = 0; i < b.length - 1; i++) {
    const g = b.slice(i, i + 2);
    const n = grams.get(g) || 0;
    if (n > 0) {
      hits++;
      grams.set(g, n - 1);
    }
  }
  return (2 * hits) / (a.length - 1 + (b.length - 1));
}

/** Fuzzy similarity in [0,1]: bigram Dice blended with token overlap. */
export function textSimilarity(a: string, b: string): number {
  const na = normalizeSearchText(a);
  const nb = normalizeSearchText(b);
  if (!na || !nb) return 0;
  const seq = bigramDice(na, nb);
  const ta = new Set(na.split(" "));
  const tb = new Set(nb.split(" "));
  let inter = 0;
  for (const t of ta) if (tb.has(t)) inter++;
  const overlap = inter / Math.max(1, new Set([...ta, ...tb]).size);
  return 0.6 * seq + 0.4 * overlap;
}

/** Rank score for one search result against a (possibly mistyped) title + author. */
export function scoreCandidate(
  query: string,
  author: string,
  candidate: { title?: unknown; authors?: unknown }
): number {
  const titleScore = textSimilarity(query, String(candidate.title || ""));
  if (!author.trim()) return titleScore;
  const authors = Array.isArray(candidate.authors) ? candidate.authors.map(String) : [];
  const authorScore = authors.length ? Math.max(...authors.map((a) => textSimilarity(author, a))) : 0;
  return 0.72 * titleScore + 0.28 * authorScore;
}

/**
 * Deterministic local corrections tried when the first search is weak:
 * "Title by Author" splits, "Author, Title" order, punctuation/dup cleanup.
 * AI correction (Workers AI) is attempted separately by the caller.
 */
export function queryVariants(query: string, author = ""): Array<{ q: string; author: string }> {
  const out: Array<{ q: string; author: string }> = [];
  const seen = new Set<string>();
  const add = (q: string, a: string) => {
    const key = `${normalizeSearchText(q)}|${normalizeSearchText(a)}`;
    if (normalizeSearchText(q) && !seen.has(key)) {
      seen.add(key);
      out.push({ q: q.trim(), author: a.trim() });
    }
  };
  const raw = query.trim();
  const bySplit = raw.split(/\s+by\s+/i);
  if (bySplit.length === 2 && !author) add(bySplit[0], bySplit[1]);
  if (raw.includes(",") && !author) {
    const [left, right] = raw.split(",", 2);
    add(right, left);
  }
  add([...new Set(normalizeSearchText(raw).split(" "))].join(" "), author);
  add(raw.replace(/[^A-Za-z0-9\s]/g, " "), author);
  return out;
}
