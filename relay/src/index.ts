import {
  ALLOWED_FORMATS,
  checkMagic,
  constantTimeEqual,
  isTokenConfigured,
  readBodyWithCap,
  sanitizeFormat,
  validateDownloadUrl,
  scoreCandidate,
  queryVariants,
} from "./validate";
import { RateLimiter, clientKey, corsHeadersFor, parseAllowedOrigins, withEdgeHeaders } from "./security";

export interface Env {
  DB: D1Database;
  CACHE: KVNamespace;
  BACKUPS?: R2Bucket;
  AI: Ai;
  ZEUS_TOKEN?: string;
  GEMINI_API_KEY?: string;
  GROQ_API_KEY?: string;
  /** Comma-separated https origins allowed to call from a browser (default: none). */
  ALLOWED_ORIGINS?: string;
  /** Requests per client IP per minute (default 120; "0" disables). */
  RATE_LIMIT_PER_MIN?: string;
}

interface TransferCreateBody {
  idempotency_key: string;
  source: string;
  title: string;
  authors?: string[];
  language?: string;
  year?: string;
  format: string;
  download_url: string;
}

interface SyncRecord {
  record_type: string;
  record_id: string;
  edition_id?: string;
  payload_json: string;
  base_version?: number;
  version?: number;
  updated_at_ms: number;
  deleted_at_ms?: number | null;
}

// CORS is applied per request in the exported fetch (opt-in allowlist, see ./security).
const CORS_HEADERS: Record<string, string> = {};
let limiter: RateLimiter | null = null;

function jsonResponse(data: unknown, status = 200): Response {
  return new Response(JSON.stringify(data), {
    status,
    headers: { "Content-Type": "application/json", ...CORS_HEADERS },
  });
}

function checkAuth(req: Request, env: Env): boolean {
  // Fail closed: no token configured (or the legacy public default) means
  // nobody is authenticated. There is intentionally no built-in fallback.
  if (!isTokenConfigured(env.ZEUS_TOKEN)) return false;
  const expected = (env.ZEUS_TOKEN || "").trim();
  const auth = req.headers.get("Authorization") || "";
  const xToken = req.headers.get("X-Zeus-Token") || "";
  let candidate = "";
  if (auth.toLowerCase().startsWith("bearer ")) {
    candidate = auth.slice(7).trim();
  } else if (xToken) {
    candidate = xToken.trim();
  }
  return candidate.length > 0 && constantTimeEqual(candidate, expected);
}

const WORKERS_AI_MODEL = "@cf/meta/llama-3-8b-instruct";
const MAX_TRANSFER_BYTES_R2 = 200 * 1024 * 1024;
const MAX_TRANSFER_BYTES_KV = 24 * 1024 * 1024; // KV values are capped at 25 MiB
const MAX_BACKUP_BYTES = 100 * 1024 * 1024;
const MAX_JSON_BYTES = 1024 * 1024;

async function parseJsonBody<T>(req: Request, maxBytes = MAX_JSON_BYTES): Promise<T | null> {
  const len = Number(req.headers.get("content-length") || "0");
  if (len > maxBytes) return null;
  try {
    const text = await req.text();
    if (text.length > maxBytes) return null;
    return JSON.parse(text) as T;
  } catch {
    return null;
  }
}

async function sha256Hex(buffer: ArrayBufferLike): Promise<string> {
  const copy = new Uint8Array(buffer.byteLength);
  copy.set(new Uint8Array(buffer));
  const hash = await crypto.subtle.digest("SHA-256", copy.buffer);
  return Array.from(new Uint8Array(hash))
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("");
}

// Magic-byte/format validation lives in ./validate (checkMagic).

async function fetchSlumStatus(env: Env): Promise<Record<string, unknown>> {
  const cacheKey = "slum:snapshot";
  try {
    const resp = await fetch("https://open-slum.org/", {
      headers: { "User-Agent": "ZeusReader/1.0" },
      signal: AbortSignal.timeout(5000),
    });
    if (resp.ok) {
      const html = await resp.text();
      // Extract known provider names and status indicators cleanly
      const known = [
        { name: "Anna's Archive", host: "annas-archive.org", role: "catalogue_search" },
        { name: "Library Genesis", host: "libgen.li", role: "catalogue_search" },
        { name: "Z-Library", host: "z-library.sk", role: "catalogue_search" },
        { name: "Sci-Hub", host: "sci-hub.ru", role: "catalogue_search" },
        { name: "Memory of the World", host: "library.memoryoftheworld.org", role: "catalogue_and_delivery" },
        { name: "Ocean of PDF", host: "oceanofpdf.com", role: "catalogue_and_delivery" },
      ];
      const lowerHtml = html.toLowerCase();
      const providers = known.map((p) => ({
        name: p.name,
        // Only claim UP when the provider's full name actually appears on the
        // status page; per-domain health is not scraped, so report "unknown"
        // instead of inventing an "up".
        overall_status: lowerHtml.includes(p.name.toLowerCase()) ? "UP" : "UNKNOWN",
        domains: [{ host: p.host, role: p.role, health: "unknown" }],
      }));
      const snapshot = {
        fetched_at_utc: new Date().toISOString(),
        stale: false,
        providers,
      };
      await env.CACHE.put(cacheKey, JSON.stringify(snapshot), { expirationTtl: 86400 });
      return snapshot;
    }
  } catch {
    // Fall back to KV cache
  }
  const cached = await env.CACHE.get(cacheKey);
  if (cached) {
    const parsed = JSON.parse(cached) as Record<string, unknown>;
    return { ...parsed, stale: true };
  }
  return {
    fetched_at_utc: new Date().toISOString(),
    stale: true,
    providers: [
      {
        name: "Memory of the World",
        overall_status: "UNKNOWN",
        domains: [{ host: "library.memoryoftheworld.org", role: "catalogue_and_delivery", health: "unknown" }],
      },
    ],
  };
}

async function searchMotw(query: string): Promise<Array<Record<string, unknown>>> {
  const url = `https://library.memoryoftheworld.org/search/titles/${encodeURIComponent(query)}`;
  const resp = await fetch(url, {
    headers: { Accept: "application/json", "User-Agent": "ZeusReader/1.0" },
    signal: AbortSignal.timeout(6000),
  });
  if (!resp.ok) return [];
  const data = (await resp.json()) as { _items?: Array<Record<string, unknown>> };
  const items = data._items || [];
  const out: Array<Record<string, unknown>> = [];
  for (const item of items.slice(0, 12)) {
    const title = String(item.title || "Untitled");
    const authors = Array.isArray(item.authors) ? item.authors.map(String) : [];
    const langs = Array.isArray(item.languages) ? item.languages.map(String) : [];
    const pubdate = String(item.pubdate || "").slice(0, 4);
    const baseurl = String(item.baseurl || "/files/anybody").replace(/^\/+|\/+$/g, "");
    const formats = Array.isArray(item.formats) ? (item.formats as Array<Record<string, unknown>>) : [];
    for (const f of formats) {
      const fmt = String(f.format || "epub").toLowerCase();
      if (!["epub", "pdf", "mobi", "azw3"].includes(fmt)) continue;
      const dirPath = String(f.dir_path || "").replace(/^\/+|\/+$/g, "");
      const fileName = String(f.file_name || "");
      if (!fileName) continue;
      const downloadUrl = `https://library.memoryoftheworld.org/${baseurl}/${dirPath}/${encodeURIComponent(fileName)}`.replace(
        /([^:]\/)\/+/g,
        "$1"
      );
      out.push({
        source: "Memory of the World",
        title,
        authors,
        language: langs[0] || "",
        year: pubdate,
        format: fmt,
        byte_size: typeof f.size === "number" ? f.size : null,
        download_url: downloadUrl,
        idempotency_key: `motw:${title}:${fmt}:${fileName}`.toLowerCase(),
      });
    }
  }
  return out;
}

async function searchGutendex(query: string): Promise<Array<Record<string, unknown>>> {
  const url = `https://gutendex.com/books/?search=${encodeURIComponent(query)}`;
  const resp = await fetch(url, {
    headers: { "User-Agent": "ZeusReader/1.0" },
    signal: AbortSignal.timeout(6000),
  });
  if (!resp.ok) return [];
  const data = (await resp.json()) as { results?: Array<Record<string, unknown>> };
  const results = data.results || [];
  const out: Array<Record<string, unknown>> = [];
  for (const b of results.slice(0, 10)) {
    const title = String(b.title || "Untitled");
    const authors = Array.isArray(b.authors)
      ? (b.authors as Array<Record<string, unknown>>).map((a) => String(a.name || ""))
      : [];
    const langs = Array.isArray(b.languages) ? b.languages.map(String) : [];
    const formats = (b.formats || {}) as Record<string, string>;
    const epubUrl = formats["application/epub+zip"];
    if (epubUrl) {
      out.push({
        source: "Project Gutenberg (Gutendex)",
        title,
        authors: authors.filter(Boolean),
        language: langs[0] || "en",
        year: "",
        format: "epub",
        byte_size: null,
        download_url: epubUrl,
        idempotency_key: `gutenberg:${b.id}:epub`,
      });
    }
  }
  return out;
}


/** Strip tags/entities from a small HTML fragment. */
function stripTags(html: string): string {
  return html
    .replace(/<[^>]+>/g, " ")
    .replace(/&amp;/g, "&")
    .replace(/&quot;/g, '"')
    .replace(/&#39;|&apos;/g, "'")
    .replace(/\s+/g, " ")
    .trim();
}

/**
 * Ocean of PDF (oceanofpdf.com): WordPress shadow library.
 * Search is `/?s=<title author>`; results link to book pages under
 * /authors/<author>/pdf-epub-<slug>-download.../. Book pages either expose
 * direct file links or gate the download behind an interactive button --
 * gated candidates point at the book page and are flagged needs_browser so
 * the transfer flow offers "Continue in browser" instead of saving HTML.
 */
async function searchOceanOfPdf(query: string, author: string): Promise<Array<Record<string, unknown>>> {
  const q = `${query} ${author}`.trim();
  const resp = await fetch(`https://oceanofpdf.com/?s=${encodeURIComponent(q)}`, {
    headers: { "User-Agent": "ZeusReader/1.0", Accept: "text/html" },
    signal: AbortSignal.timeout(8000),
  });
  if (!resp.ok) return [];
  const html = await resp.text();
  interface Hit { title: string; authors: string[]; language: string; formats: string[]; pageUrl: string }
  const hits: Hit[] = [];
  const seen = new Set<string>();
  const articleChunks = html.split(/<article/i);
  for (const chunk of articleChunks) {
    const m = chunk.match(/<a[^>]+href="(https:\/\/oceanofpdf\.com\/authors\/[^"]*-download[^"]*)"[^>]*>([\s\S]*?)<\/a>/i);
    if (!m) continue;
    const pageUrl = m[1].split("#")[0];
    if (seen.has(pageUrl)) continue;
    seen.add(pageUrl);
    const rawTitle = stripTags(m[2]);
    const formats = [...rawTitle.matchAll(/\[(PDF|EPUB)\]/gi)].map((x) => x[1].toLowerCase());
    const title = rawTitle.replace(/\[(PDF|EPUB)\]/gi, "").replace(/\s+Download\s*$/i, "").trim();
    if (!title) continue;
    const text = stripTags(chunk);
    const authorMatch = text.match(/Author:\s*([^\n]+?)(?:\s{2,}|Language:|Genre:|$)/);
    const langMatch = text.match(/Language:\s*([^\n]+?)(?:\s{2,}|Genre:|$)/);
    hits.push({
      title,
      authors: authorMatch ? [authorMatch[1].trim()] : [],
      language: langMatch ? langMatch[1].trim() : "",
      formats: formats.length ? [...new Set(formats)] : ["epub", "pdf"],
      pageUrl,
    });
    if (hits.length >= 8) break;
  }

  const out: Array<Record<string, unknown>> = [];
  for (const [idx, hit] of hits.entries()) {
    let direct = new Map<string, string>();
    if (idx < 5) {
      try {
        const page = await fetch(hit.pageUrl, {
          headers: { "User-Agent": "ZeusReader/1.0", Accept: "text/html" },
          signal: AbortSignal.timeout(8000),
        });
        if (page.ok) {
          const pageHtml = await page.text();
          for (const a of pageHtml.matchAll(/<a[^>]+href="([^"]+)"[^>]*>/gi)) {
            const href = a[1];
            const path = href.split("?")[0].toLowerCase();
            const fmt = path.endsWith(".epub") ? "epub" : path.endsWith(".pdf") ? "pdf" : "";
            if (fmt && !direct.has(fmt)) direct.set(fmt, href);
          }
        }
      } catch {
        direct = new Map();
      }
    }
    if (direct.size) {
      for (const [fmt, url] of direct) {
        out.push({
          source: "Ocean of PDF",
          title: hit.title,
          authors: hit.authors,
          language: hit.language,
          year: "",
          format: fmt,
          byte_size: null,
          download_url: url,
          needs_browser: false,
          idempotency_key: `ocean:${hit.pageUrl}:${fmt}`,
        });
      }
    } else {
      for (const fmt of hit.formats) {
        out.push({
          source: "Ocean of PDF",
          title: hit.title,
          authors: hit.authors,
          language: hit.language,
          year: "",
          format: fmt,
          byte_size: null,
          download_url: hit.pageUrl,
          needs_browser: true,
          idempotency_key: `ocean:${hit.pageUrl}:${fmt}`,
        });
      }
    }
  }
  return out;
}

/** Ask Cloudflare Workers AI (server-side) to fix a mistyped title/author. */
async function correctQueryWithAi(
  env: Env,
  query: string,
  author: string
): Promise<{ q: string; author: string } | null> {
  const prompt =
    "A user typed a possibly misspelled book search. Reply with ONLY a JSON object " +
    '{"title": "Correct Title", "author": "Correct Author"} fixing spelling. ' +
    `Typed title: ${JSON.stringify(query)}. Typed author: ${JSON.stringify(author)}.`;
  const reply = await runWorkersAi(env, prompt);
  if (!reply) return null;
  const match = reply.match(/\{[\s\S]*\}/);
  if (!match) return null;
  try {
    const parsed = JSON.parse(match[0]) as { title?: unknown; author?: unknown };
    const title = String(parsed.title || "").trim();
    if (!title) return null;
    return { q: title, author: String(parsed.author || "").trim() };
  } catch {
    return null;
  }
}

async function runWorkersAi(env: Env, prompt: string): Promise<string> {
  if (env.GEMINI_API_KEY) {
    try {
      const resp = await fetch(
        `https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash-lite:generateContent?key=${env.GEMINI_API_KEY}`,
        {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ contents: [{ parts: [{ text: prompt }] }] }),
        }
      );
      if (resp.ok) {
        const j = (await resp.json()) as { candidates?: Array<{ content?: { parts?: Array<{ text?: string }> } }> };
        const txt = j.candidates?.[0]?.content?.parts?.[0]?.text?.trim();
        if (txt) return txt;
      }
    } catch {
      // fall through to Workers AI
    }
  }
  for (const model of [WORKERS_AI_MODEL, "@cf/mistral/mistral-7b-instruct-v0.1"] as const) {
    try {
      const res = (await env.AI.run(model, {
        messages: [{ role: "user", content: prompt }],
        max_tokens: 512,
      })) as { response?: string };
      const out = (res.response || "").trim();
      if (out) return out;
    } catch {
      // try next model
    }
  }
  return "";
}


async function processTransfer(env: Env, jobId: string): Promise<void> {
  const job = await env.DB.prepare("SELECT * FROM transfer_jobs WHERE job_id = ?")
    .bind(jobId)
    .first<{ download_url: string; format: string; state: string }>();
  if (!job || job.state === "Cancelled") return;
  const fmt = sanitizeFormat(job.format) || "epub";
  const setJob = async (state: string, progress: number, extra: Record<string, unknown> = {}) => {
    const cols = Object.keys(extra);
    const sql =
      `UPDATE transfer_jobs SET state = ?, progress_percent = ?, updated_at_ms = ?` +
      (cols.length ? `, ${cols.map((c) => `${c} = ?`).join(", ")}` : "") +
      ` WHERE job_id = ?`;
    await env.DB.prepare(sql)
      .bind(state, progress, Date.now(), ...cols.map((c) => extra[c]), jobId)
      .run();
  };
  try {
    await setJob("Downloading", 10);
    const check = validateDownloadUrl(job.download_url);
    if (!check.ok) {
      await setJob("Failed", 0, { error_message: check.reason || "Invalid download URL" });
      return;
    }
    const dlResp = await fetch(job.download_url, {
      headers: { "User-Agent": "ZeusReader/1.0" },
      redirect: "follow",
      signal: AbortSignal.timeout(120000),
    });
    if (!dlResp.ok) {
      const needsBrowser = dlResp.status === 403 || dlResp.status === 429;
      await setJob(needsBrowser ? "NeedsBrowser" : "Failed", 0, {
        browser_url: needsBrowser ? job.download_url : null,
        error_message: `Provider returned HTTP ${dlResp.status}`,
      });
      return;
    }
    const cap = env.BACKUPS ? MAX_TRANSFER_BYTES_R2 : MAX_TRANSFER_BYTES_KV;
    const buf = await readBodyWithCap(dlResp, cap);
    if (buf === null) {
      await setJob("Failed", 0, { error_message: `File exceeds ${cap} byte relay limit` });
      return;
    }
    const magic = checkMagic(new Uint8Array(buf), fmt);
    if (!magic.ok) {
      await setJob("NeedsBrowser", 0, {
        browser_url: job.download_url,
        error_message: magic.reason || "Interactive verification required",
      });
      return;
    }
    if ((await env.DB.prepare("SELECT state FROM transfer_jobs WHERE job_id = ?").bind(jobId).first<{ state: string }>())?.state === "Cancelled") {
      return;
    }
    const sha256 = await sha256Hex(buf);
    const r2Key = `books/${jobId}.${fmt}`;
    if (env.BACKUPS) {
      await env.BACKUPS.put(r2Key, buf);
    } else {
      // No R2 bucket: KV is a cache, not durable storage (25 MiB value cap,
      // TTL below). The job row keeps r2_key so /file can serve it while it lasts.
      await env.CACHE.put(r2Key, buf, { expirationTtl: 86400 * 7 });
    }
    await setJob("ReadyOnServer", 100, { file_sha256: sha256, byte_size: buf.byteLength, r2_key: r2Key });
  } catch (e) {
    await setJob("Failed", 0, { error_message: e instanceof Error ? e.message.slice(0, 300) : "Download failed" });
  }
}

export default {
  async fetch(req: Request, env: Env, ctx: ExecutionContext): Promise<Response> {
    const cors = corsHeadersFor(req.headers.get("Origin"), parseAllowedOrigins(env.ALLOWED_ORIGINS));
    if (req.method === "OPTIONS") {
      return withEdgeHeaders(new Response(null, { status: 204 }), cors);
    }
    if (!limiter) {
      const per = Number.parseInt(env.RATE_LIMIT_PER_MIN ?? "120", 10);
      limiter = new RateLimiter(Number.isFinite(per) ? per : 120);
    }
    const wait = limiter.check(clientKey(req));
    if (wait > 0) {
      return withEdgeHeaders(jsonResponse({ detail: "Too many requests, slow down." }, 429), {
        ...cors,
        "Retry-After": String(wait),
      });
    }
    try {
      return withEdgeHeaders(await handle(req, env, ctx), cors);
    } catch {
      // Never leak stack traces or internal messages to the caller.
      return withEdgeHeaders(jsonResponse({ detail: "Internal error" }, 500), cors);
    }
  },
};

async function handle(req: Request, env: Env, ctx: ExecutionContext): Promise<Response> {
  {
    const url = new URL(req.url);
    const path = url.pathname;

    if (path === "/health" && req.method === "GET") {
      return jsonResponse({
        status: "ok",
        api_version: "1.0",
        min_supported_client_api: "1.0",
        ai_enabled: Boolean(env.AI),
        token_configured: isTokenConfigured(env.ZEUS_TOKEN),
        runtime: "cloudflare-worker",
      });
    }

    if (!checkAuth(req, env)) {
      return jsonResponse({ detail: "Invalid or missing pairing token" }, 401);
    }

    if (path === "/v1/slum/status" && req.method === "GET") {
      return jsonResponse(await fetchSlumStatus(env));
    }

    if (path === "/v1/search" && req.method === "GET") {
      const q = (url.searchParams.get("q") || "").trim();
      const author = (url.searchParams.get("author") || "").trim();
      if (!q) return jsonResponse({ query: "", results: [], warnings: ["Empty query"] });
      const warnings: string[] = [];

      const runAll = async (query: string, auth: string) => {
        const [motwRes, gutRes, oceanRes] = await Promise.allSettled([
          searchMotw(`${query} ${auth}`.trim()),
          searchGutendex(`${query} ${auth}`.trim()),
          searchOceanOfPdf(query, auth),
        ]);
        const all: Array<Record<string, unknown>> = [];
        if (motwRes.status === "fulfilled") all.push(...motwRes.value);
        else warnings.push("Memory of the World timed out or unreachable");
        if (gutRes.status === "fulfilled") all.push(...gutRes.value);
        else warnings.push("Gutendex timed out");
        if (oceanRes.status === "fulfilled") all.push(...oceanRes.value);
        else warnings.push("Ocean of PDF timed out or unreachable");
        return all
          .map((r) => ({ ...r, score: Number(scoreCandidate(query, auth, r).toFixed(3)) }))
          .sort((a, b) => Number(b.score) - Number(a.score));
      };

      let results = await runAll(q, author);
      let correctedQuery: string | null = null;
      const best = results.length ? Number(results[0].score) : 0;
      if (best < 0.45) {
        // Mistyped title/author: ask the server-side AI (Cloudflare Workers
        // AI) for a correction, then deterministic local variants. Only
        // adopt a correction when it actually finds a better match.
        const corrections: Array<{ q: string; author: string }> = [];
        const aiFix = await correctQueryWithAi(env, q, author).catch(() => null);
        if (aiFix) corrections.push(aiFix);
        corrections.push(...queryVariants(q, author));
        let bestScore = best;
        for (const corr of corrections) {
          if (corr.q === q && corr.author === author) continue;
          const alt = await runAll(corr.q, corr.author);
          const altBest = alt.length ? Number(alt[0].score) : 0;
          if (altBest > bestScore) {
            bestScore = altBest;
            results = alt;
            correctedQuery = corr.author ? `${corr.q} by ${corr.author}` : corr.q;
            if (altBest >= 0.45) break;
          }
        }
        if (correctedQuery) warnings.unshift(`Showing results for '${correctedQuery}'`);
      }
      return jsonResponse({ query: q, author, corrected_query: correctedQuery, warnings, results: results.slice(0, 30) });
    }

    if (path === "/v1/transfers" && req.method === "POST") {
      const body = await parseJsonBody<TransferCreateBody>(req);
      if (!body || !body.idempotency_key || !body.title || !body.download_url) {
        return jsonResponse({ detail: "idempotency_key, title and download_url are required" }, 400);
      }
      const fmt = sanitizeFormat(body.format || "");
      if (!fmt) return jsonResponse({ detail: `Unsupported format '${body.format}'` }, 400);
      const urlCheck = validateDownloadUrl(body.download_url);
      if (!urlCheck.ok) return jsonResponse({ detail: urlCheck.reason }, 400);

      const existing = await env.DB.prepare("SELECT * FROM transfer_jobs WHERE idempotency_key = ?")
        .bind(body.idempotency_key)
        .first<Record<string, unknown>>();
      if (existing) return jsonResponse(existing);

      const jobId = crypto.randomUUID();
      const now = Date.now();
      await env.DB.prepare(
        `INSERT INTO transfer_jobs
         (job_id, idempotency_key, source, title, authors_json, language, year, format, download_url, state, progress_percent, error_message, browser_url, file_sha256, byte_size, r2_key, created_at_ms, updated_at_ms)
         VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'Queued', 0, NULL, NULL, NULL, NULL, NULL, ?, ?)`
      )
        .bind(
          jobId,
          body.idempotency_key,
          String(body.source || "").slice(0, 200),
          String(body.title).slice(0, 500),
          JSON.stringify((body.authors || []).slice(0, 50)),
          String(body.language || "").slice(0, 32),
          String(body.year || "").slice(0, 16),
          fmt,
          body.download_url,
          now,
          now
        )
        .run();

      // Download in the background; clients poll GET /v1/transfers/{id}.
      ctx.waitUntil(processTransfer(env, jobId));
      const saved = await env.DB.prepare("SELECT * FROM transfer_jobs WHERE job_id = ?").bind(jobId).first();
      return jsonResponse(saved, 202);
    }

    if (path === "/v1/transfers" && req.method === "GET") {
      const { results } = await env.DB.prepare("SELECT * FROM transfer_jobs ORDER BY created_at_ms DESC LIMIT 50").all();
      return jsonResponse(results);
    }

    const fileMatch = path.match(/^\/v1\/transfers\/([^/]+)\/file$/);
    if (fileMatch && req.method === "GET") {
      const job = await env.DB.prepare("SELECT * FROM transfer_jobs WHERE job_id = ?")
        .bind(fileMatch[1])
        .first<{ r2_key?: string; format?: string; title?: string }>();
      if (!job || !job.r2_key || (job as { state?: string }).state !== "ReadyOnServer") {
        return jsonResponse({ detail: "File not ready" }, 404);
      }
      const safeFmt = sanitizeFormat(job.format || "epub") || "epub";
      if (env.BACKUPS) {
        const obj = await env.BACKUPS.get(job.r2_key);
        if (!obj) return jsonResponse({ detail: "File missing in R2" }, 404);
        return new Response(obj.body, {
          headers: {
            "Content-Type": "application/octet-stream",
            "Content-Disposition": `attachment; filename="book.${safeFmt}"`,
            ...CORS_HEADERS,
          },
        });
      }
      const cachedBuf = await env.CACHE.get(job.r2_key, "arrayBuffer");
      if (!cachedBuf) return jsonResponse({ detail: "File missing in cache" }, 404);
      return new Response(cachedBuf, {
        headers: {
          "Content-Type": "application/octet-stream",
          "Content-Disposition": `attachment; filename="book.${safeFmt}"`,
          ...CORS_HEADERS,
        },
      });
    }

    const cancelMatch = path.match(/^\/v1\/transfers\/([^/]+)\/cancel$/);
    if (cancelMatch && req.method === "POST") {
      const existing = await env.DB.prepare("SELECT r2_key FROM transfer_jobs WHERE job_id = ?")
        .bind(cancelMatch[1])
        .first<{ r2_key?: string }>();
      if (!existing) return jsonResponse({ detail: "Not found" }, 404);
      await env.DB.prepare("UPDATE transfer_jobs SET state = 'Cancelled', updated_at_ms = ? WHERE job_id = ?")
        .bind(Date.now(), cancelMatch[1])
        .run();
      if (existing.r2_key) {
        // Remove the stored bytes too; a cancelled job must not keep serving files.
        if (env.BACKUPS) await env.BACKUPS.delete(existing.r2_key).catch(() => undefined);
        else await env.CACHE.delete(existing.r2_key).catch(() => undefined);
      }
      const job = await env.DB.prepare("SELECT * FROM transfer_jobs WHERE job_id = ?").bind(cancelMatch[1]).first();
      return jsonResponse(job);
    }

    const retryMatch = path.match(/^\/v1\/transfers\/([^/]+)\/retry$/);
    if (retryMatch && req.method === "POST") {
      const existing = await env.DB.prepare("SELECT * FROM transfer_jobs WHERE job_id = ?")
        .bind(retryMatch[1])
        .first<Record<string, unknown>>();
      if (!existing) return jsonResponse({ detail: "Not found" }, 404);
      await env.DB.prepare("UPDATE transfer_jobs SET state = 'Queued', error_message = NULL, updated_at_ms = ? WHERE job_id = ?")
        .bind(Date.now(), retryMatch[1])
        .run();
      ctx.waitUntil(processTransfer(env, retryMatch[1]));
      const updated = await env.DB.prepare("SELECT * FROM transfer_jobs WHERE job_id = ?").bind(retryMatch[1]).first();
      return jsonResponse(updated, 202);
    }

    if (path === "/v1/sync" && req.method === "POST") {
      const body = await parseJsonBody<{ since_ms?: number; records?: SyncRecord[]; limit?: number }>(req, 8 * 1024 * 1024);
      if (!body) return jsonResponse({ detail: "Invalid JSON body" }, 400);
      const sinceMs = body.since_ms || 0;
      const limit = Math.min(Math.max(body.limit || 500, 1), 1000);
      const incoming = (body.records || []).slice(0, 1000);
      const conflicts: Array<Record<string, unknown>> = [];
      for (const rec of incoming) {
        if (!rec.record_type || !rec.record_id || typeof rec.payload_json !== "string") continue;
        const existing = await env.DB.prepare(
          "SELECT version, updated_at_ms, payload_json FROM sync_records WHERE record_type = ? AND record_id = ?"
        )
          .bind(rec.record_type, rec.record_id)
          .first<{ version: number; updated_at_ms: number; payload_json: string }>();
        if (!existing) {
          await env.DB.prepare(
            `INSERT INTO sync_records (record_type, record_id, edition_id, payload_json, version, updated_at_ms, deleted_at_ms)
             VALUES (?, ?, ?, ?, 1, ?, ?)`
          )
            .bind(rec.record_type, rec.record_id, rec.edition_id || "", rec.payload_json, rec.updated_at_ms, rec.deleted_at_ms ?? null)
            .run();
          continue;
        }
        // Version-checked writes, same contract as the Python server: a stale
        // base_version is a conflict, never a silent last-write-wins overwrite.
        if ((rec.base_version || 0) !== existing.version) {
          if (existing.payload_json !== rec.payload_json) {
            conflicts.push({
              record_type: rec.record_type,
              record_id: rec.record_id,
              server_version: existing.version,
              client_base_version: rec.base_version || 0,
              server_payload_json: existing.payload_json,
              client_payload_json: rec.payload_json,
            });
            try {
              await env.DB.prepare(
                `INSERT INTO sync_conflicts (conflict_id, record_type, record_id, server_payload_json, client_payload_json, server_version, client_base_version, resolved, created_at_ms)
                 VALUES (?, ?, ?, ?, ?, ?, ?, 0, ?)`
              )
                .bind(crypto.randomUUID(), rec.record_type, rec.record_id, existing.payload_json, rec.payload_json, existing.version, rec.base_version || 0, Date.now())
                .run();
            } catch {
              // sync_conflicts table may not exist on older deployments; the
              // conflict is still reported inline above.
            }
          }
          continue;
        }
        if (existing.payload_json === rec.payload_json) continue; // idempotent re-send
        await env.DB.prepare(
          `UPDATE sync_records SET edition_id = ?, payload_json = ?, version = ?, updated_at_ms = ?, deleted_at_ms = ?
           WHERE record_type = ? AND record_id = ?`
        )
          .bind(rec.edition_id || "", rec.payload_json, existing.version + 1, rec.updated_at_ms, rec.deleted_at_ms ?? null, rec.record_type, rec.record_id)
          .run();
      }
      const { results } = await env.DB.prepare(
        "SELECT * FROM sync_records WHERE updated_at_ms >= ? ORDER BY updated_at_ms ASC, record_type ASC, record_id ASC LIMIT ?"
      )
        .bind(sinceMs, limit + 1)
        .all();
      const page = results.slice(0, limit);
      return jsonResponse({
        server_time_ms: Date.now(),
        records: page,
        conflicts,
        warnings: [],
        next_since_ms: results.length > limit && page.length ? Number(page[page.length - 1].updated_at_ms) : null,
      });
    }

    if (path === "/v1/backups" && req.method === "POST") {
      const body = await parseJsonBody<{ mode: string; manifest_json: string; payload_b64: string }>(
        req,
        Math.ceil((MAX_BACKUP_BYTES * 4) / 3) + 1024 * 1024
      );
      if (!body || (body.mode !== "data_only" && body.mode !== "full") || !body.payload_b64) {
        return jsonResponse({ detail: "mode (data_only|full) and payload_b64 are required" }, 400);
      }
      try {
        JSON.parse(body.manifest_json || "{}");
      } catch {
        return jsonResponse({ detail: "manifest_json is not valid JSON" }, 400);
      }
      let bytes: Uint8Array;
      try {
        const binStr = atob(body.payload_b64);
        bytes = new Uint8Array(binStr.length);
        for (let i = 0; i < binStr.length; i++) bytes[i] = binStr.charCodeAt(i);
      } catch {
        return jsonResponse({ detail: "payload_b64 is not valid base64" }, 400);
      }
      if (bytes.byteLength > MAX_BACKUP_BYTES) {
        return jsonResponse({ detail: "Backup payload too large" }, 413);
      }
      const sha = await sha256Hex(bytes.buffer as ArrayBuffer);
      const backupId = crypto.randomUUID();
      const r2Key = `backups/${backupId}.bin`;
      const now = Date.now();
      if (env.BACKUPS) {
        await env.BACKUPS.put(r2Key, bytes);
      } else {
        if (bytes.byteLength > MAX_TRANSFER_BYTES_KV) {
          return jsonResponse({ detail: "Backup too large for KV fallback storage; enable R2" }, 413);
        }
        await env.CACHE.put(r2Key, bytes.buffer as ArrayBuffer, { expirationTtl: 86400 * 30 });
      }
      await env.DB.prepare(
        "INSERT INTO backups (backup_id, mode, manifest_json, sha256, byte_size, r2_key, created_at_ms) VALUES (?, ?, ?, ?, ?, ?, ?)"
      )
        .bind(backupId, body.mode, body.manifest_json, sha, bytes.byteLength, r2Key, now)
        .run();
      return jsonResponse({ backup_id: backupId, mode: body.mode, sha256: sha, byte_size: bytes.byteLength, created_at_ms: now });
    }

    if (path === "/v1/backups" && req.method === "GET") {
      const { results } = await env.DB.prepare("SELECT backup_id, mode, sha256, byte_size, created_at_ms FROM backups ORDER BY created_at_ms DESC").all();
      return jsonResponse(results);
    }

    if (path === "/v1/ai/explain-passage" && req.method === "POST") {
      const body = (await parseJsonBody<{ book_title?: string; passage_text?: string }>(req)) || {};
      const title = body.book_title || "this book";
      const text = body.passage_text || "";
      const cacheKey = `ai:explain:${await sha256Hex(new TextEncoder().encode(`${title}:${text}`).buffer)}`;
      const cached = await env.CACHE.get(cacheKey);
      if (cached) return jsonResponse({ explanation: cached, model: "workers-ai-cache" });
      const explanation =
        (await runWorkersAi(
          env,
          `Explain the following passage from "${title}" clearly in 2-4 concise sentences:\n\n${text}`
        )) || `Context note for "${title}": ${text.slice(0, 160)}`;
      await env.CACHE.put(cacheKey, explanation, { expirationTtl: 86400 * 30 });
      return jsonResponse({ explanation, model: env.GEMINI_API_KEY ? "gemini-flash-lite" : WORKERS_AI_MODEL });
    }

    if (path === "/v1/ai/suggest-tags" && req.method === "POST") {
      const body = (await parseJsonBody<{ book_title?: string; passage_text?: string }>(req)) || {};
      const text = body.passage_text || "";
      const raw = await runWorkersAi(
        env,
        `Suggest 3 to 5 short lowercase topic tags as a JSON array of strings for this passage. Output ONLY the JSON array.\n\n${text}`
      );
      let tags: string[] = [];
      try {
        const parsed = JSON.parse(raw);
        if (Array.isArray(parsed)) tags = parsed.map((t) => String(t).trim().toLowerCase()).filter(Boolean).slice(0, 5);
      } catch {
        tags = text
          .split(/\s+/)
          .map((w) => w.replace(/[^a-zA-Z]/g, "").toLowerCase())
          .filter((w) => w.length > 5)
          .slice(0, 4);
      }
      return jsonResponse({ tags, model: env.GEMINI_API_KEY ? "gemini-flash-lite" : WORKERS_AI_MODEL });
    }

    // Context-aware book translation (ZeusReader v0.11): translates a run of consecutive sentences together so
    // meaning, tone and idioms carry across them, and returns one translation per sentence (aligned).
    if (path === "/v1/ai/translate" && req.method === "POST") {
      const body = (await parseJsonBody<{ sentences?: string[]; target?: string; book_title?: string; context_before?: string }>(req)) || {};
      const sentences = (body.sentences || []).map((s) => String(s)).slice(0, 24);
      const lang = body.target === "gu" ? "Gujarati" : body.target === "hi" ? "Hindi" : "";
      if (!lang || sentences.length === 0) return jsonResponse({ detail: "sentences and target (hi|gu) are required" }, 400);
      const cacheKey = `ai:tr:v1:${body.target}:${await sha256Hex(new TextEncoder().encode(sentences.join("␞")).buffer)}`;
      const cached = await env.CACHE.get(cacheKey);
      if (cached) return jsonResponse({ translations: JSON.parse(cached), model: "workers-ai-cache" });
      const numbered = sentences.map((s, i) => `${i + 1}. ${s}`).join("\n");
      const prompt =
        `You are a literary translator. Translate the numbered sentences from the book "${body.book_title || "a book"}" into natural, fluent ${lang}.\n` +
        `Preserve the meaning, tone, emotion and idioms of the whole passage — read all sentences first and translate them as connected prose, not word by word. ` +
        `Keep names, places and technical terms recognisable. Do not add explanations.\n` +
        (body.context_before ? `Earlier context (do not translate): ${body.context_before.slice(0, 600)}\n` : "") +
        `Return ONLY a JSON array of exactly ${sentences.length} strings: the ${lang} translation of sentence 1, 2, … in order.\n\n${numbered}`;
      const raw = await runWorkersAi(env, prompt);
      let translations: string[] = [];
      try {
        const start = raw.indexOf("[");
        const end = raw.lastIndexOf("]");
        const parsed = JSON.parse(start >= 0 && end > start ? raw.slice(start, end + 1) : raw);
        if (Array.isArray(parsed)) translations = parsed.map((t) => String(t).trim());
      } catch {
        translations = [];
      }
      if (translations.length !== sentences.length || translations.some((t) => !t)) {
        return jsonResponse({ detail: "AI translation unavailable", model: "none" }, 502);
      }
      await env.CACHE.put(cacheKey, JSON.stringify(translations), { expirationTtl: 86400 * 60 });
      return jsonResponse({ translations, model: env.GEMINI_API_KEY ? "gemini-flash-lite" : WORKERS_AI_MODEL });
    }

    // Dictionary fallback for words the app's offline dictionary doesn't know:
    // English senses from the Free Dictionary API + Hindi/Gujarati words from Workers AI, cached 90 days.
    if (path === "/v1/dict" && req.method === "GET") {
      const word = (url.searchParams.get("word") || "").trim().toLowerCase();
      if (!/^[\p{L}][\p{L}'\- ]{0,40}$/u.test(word)) return jsonResponse({ detail: "Invalid word" }, 400);
      const key = `dict:v1:${word}`;
      const cached = await env.CACHE.get(key);
      if (cached) return jsonResponse(JSON.parse(cached));
      const out = await lookupWord(env, word);
      if (!out.senses.length && !out.hi && !out.gu) return jsonResponse({ detail: "Not found" }, 404);
      await env.CACHE.put(key, JSON.stringify(out), { expirationTtl: 86400 * 90 });
      return jsonResponse(out);
    }

    return jsonResponse({ detail: "Not found" }, 404);
  }
}

interface DictSense { pos: string; definition: string; example: string }

async function lookupWord(env: Env, word: string): Promise<{ word: string; senses: DictSense[]; synonyms: string[]; hi: string; gu: string; source: string }> {
  const senses: DictSense[] = [];
  const synonyms: string[] = [];
  try {
    const r = await fetch(`https://api.dictionaryapi.dev/api/v2/entries/en/${encodeURIComponent(word)}`, { signal: AbortSignal.timeout(5000) });
    if (r.ok) {
      const data = (await r.json()) as Array<{ meanings?: Array<{ partOfSpeech?: string; synonyms?: string[]; definitions?: Array<{ definition?: string; example?: string }> }> }>;
      for (const entry of data) {
        for (const m of entry.meanings || []) {
          for (const s of m.synonyms || []) if (synonyms.length < 6 && !synonyms.includes(s)) synonyms.push(s);
          for (const d of (m.definitions || []).slice(0, 3)) {
            if (d.definition) senses.push({ pos: m.partOfSpeech || "", definition: d.definition, example: d.example || "" });
          }
        }
      }
    }
  } catch {
    // fall through to AI
  }
  let hi = "";
  let gu = "";
  if (env.AI) {
    try {
      const hint = senses[0]?.definition ? ` (meaning: ${senses[0].definition})` : "";
      const raw = await runWorkersAi(
        env,
        `Give the meaning of the English word "${word}"${hint} as one or two common words in Hindi and in Gujarati. ` +
          `If no English meaning exists, also give a short English definition. ` +
          `Reply ONLY as JSON: {"hi":"...","gu":"...","en":"..."}`
      );
      const start = raw.indexOf("{");
      const end = raw.lastIndexOf("}");
      const j = JSON.parse(start >= 0 && end > start ? raw.slice(start, end + 1) : raw) as { hi?: string; gu?: string; en?: string };
      hi = (j.hi || "").slice(0, 80);
      gu = (j.gu || "").slice(0, 80);
      if (!senses.length && j.en) senses.push({ pos: "", definition: j.en.slice(0, 300), example: "" });
    } catch {
      // AI unavailable: English only
    }
  }
  return { word, senses: senses.slice(0, 6), synonyms, hi, gu, source: env.AI ? "ZeusReader relay (Free Dictionary + AI)" : "ZeusReader relay (Free Dictionary)" };
}
