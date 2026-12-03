/**
 * Edge hardening shared by every relay response: security headers, opt-in CORS and a
 * per-client rate limit.
 *
 * The Android app talks to the relay directly (not from a browser), so it needs no CORS at
 * all. Browsers are only allowed when their exact origin is listed in ALLOWED_ORIGINS
 * (comma-separated); everything else gets no Access-Control-Allow-Origin header.
 */

export const SECURITY_HEADERS: Record<string, string> = {
  "X-Content-Type-Options": "nosniff",
  "X-Frame-Options": "DENY",
  "Referrer-Policy": "no-referrer",
  "Cache-Control": "no-store",
  "Content-Security-Policy": "default-src 'none'; frame-ancestors 'none'",
  "Cross-Origin-Resource-Policy": "same-origin",
  "Strict-Transport-Security": "max-age=31536000; includeSubDomains",
};

export function parseAllowedOrigins(raw: string | undefined): string[] {
  return (raw || "")
    .split(",")
    .map((o) => o.trim().replace(/\/+$/, ""))
    .filter((o) => /^https:\/\/[a-z0-9.-]+(:\d+)?$/i.test(o));
}

/** CORS headers for [origin], or none when it is not explicitly allowed. */
export function corsHeadersFor(origin: string | null, allowed: string[]): Record<string, string> {
  if (!origin || !allowed.includes(origin.replace(/\/+$/, ""))) return {};
  return {
    "Access-Control-Allow-Origin": origin,
    "Access-Control-Allow-Methods": "GET,POST,OPTIONS",
    "Access-Control-Allow-Headers": "Authorization,Content-Type,X-Zeus-Token",
    "Access-Control-Max-Age": "600",
    Vary: "Origin",
  };
}

/** Copy [res] with the security (and any CORS) headers applied; keeps the body streaming. */
export function withEdgeHeaders(res: Response, extra: Record<string, string>): Response {
  const out = new Response(res.body, res);
  for (const [k, v] of Object.entries(SECURITY_HEADERS)) {
    if (!out.headers.has(k)) out.headers.set(k, v);
  }
  out.headers.delete("Access-Control-Allow-Origin");
  for (const [k, v] of Object.entries(extra)) out.headers.set(k, v);
  return out;
}

/**
 * Fixed one-minute window per key. A Worker isolate is short-lived and not shared between
 * Cloudflare locations, so this is a best-effort first line; a Cloudflare WAF rate-limit rule
 * on the route gives a hard, global limit.
 */
export class RateLimiter {
  private hits = new Map<string, { window: number; count: number }>();

  constructor(private readonly perMinute: number, private readonly now: () => number = Date.now) {}

  /** Returns 0 when allowed, otherwise the seconds to wait. */
  check(key: string): number {
    if (this.perMinute <= 0) return 0;
    const t = this.now();
    const window = Math.floor(t / 60_000);
    if (this.hits.size > 10_000) {
      for (const [k, v] of this.hits) if (v.window !== window) this.hits.delete(k);
    }
    const entry = this.hits.get(key);
    const count = entry && entry.window === window ? entry.count + 1 : 1;
    this.hits.set(key, { window, count });
    if (count <= this.perMinute) return 0;
    return Math.max(1, 60 - Math.floor((t % 60_000) / 1000));
  }
}

export function clientKey(req: Request): string {
  return req.headers.get("CF-Connecting-IP") || req.headers.get("X-Forwarded-For")?.split(",")[0].trim() || "unknown";
}
