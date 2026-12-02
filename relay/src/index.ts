import {
  ALLOWED_FORMATS,
  checkMagic,
  constantTimeEqual,
  isTokenConfigured,
  readBodyWithCap,
  sanitizeFormat,
  validateDownloadUrl,
} from "./validate";

export interface Env {
  DB: D1Database;
  CACHE: KVNamespace;
  BACKUPS?: R2Bucket;
  AI: Ai;
  ZEUS_TOKEN?: string;
  GEMINI_API_KEY?: string;
  GROQ_API_KEY?: string;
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

const CORS_HEADERS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET,POST,OPTIONS",
  "Access-Control-Allow-Headers": "Authorization,Content-Type,X-Zeus-Token",
};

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
    if (req.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: CORS_HEADERS });
    }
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
      if (!q) return jsonResponse({ query: "", results: [], warnings: ["Empty query"] });
      const warnings: string[] = [];
      const [motwRes, gutRes] = await Promise.allSettled([searchMotw(q), searchGutendex(q)]);
      const results: Array<Record<string, unknown>> = [];
      if (motwRes.status === "fulfilled") results.push(...motwRes.value);
      else warnings.push("Memory of the World timed out or unreachable");
      if (gutRes.status === "fulfilled") results.push(...gutRes.value);
      else warnings.push("Gutendex timed out");
      const formatOrder: Record<string, number> = { pdf: 0, epub: 1, mobi: 2, azw3: 3 };
      results.sort((a, b) => {
        const fa = formatOrder[String(a.format || "").toLowerCase()] ?? 99;
        const fb = formatOrder[String(b.format || "").toLowerCase()] ?? 99;
        return fa - fb;
      });
      return jsonResponse({ query: q, results, warnings });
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

    return jsonResponse({ detail: "Not found" }, 404);
  },
};
