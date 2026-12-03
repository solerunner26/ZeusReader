import { describe, expect, it } from "vitest";
import { RateLimiter, corsHeadersFor, parseAllowedOrigins, withEdgeHeaders } from "../src/security";

describe("edge security", () => {
  it("adds security headers and strips wildcard CORS", () => {
    const res = withEdgeHeaders(
      new Response("{}", { headers: { "Access-Control-Allow-Origin": "*" } }),
      {},
    );
    expect(res.headers.get("X-Content-Type-Options")).toBe("nosniff");
    expect(res.headers.get("X-Frame-Options")).toBe("DENY");
    expect(res.headers.get("Cache-Control")).toBe("no-store");
    expect(res.headers.get("Access-Control-Allow-Origin")).toBeNull();
  });

  it("allows CORS only for listed https origins", () => {
    const allowed = parseAllowedOrigins("https://app.example.com/, http://insecure.example.com, *");
    expect(allowed).toEqual(["https://app.example.com"]);
    expect(corsHeadersFor("https://evil.example.com", allowed)).toEqual({});
    expect(corsHeadersFor(null, allowed)).toEqual({});
    expect(corsHeadersFor("https://app.example.com", allowed)["Access-Control-Allow-Origin"]).toBe(
      "https://app.example.com",
    );
  });

  it("rate limits per client per minute", () => {
    let t = 0;
    const rl = new RateLimiter(2, () => t);
    expect(rl.check("a")).toBe(0);
    expect(rl.check("a")).toBe(0);
    expect(rl.check("a")).toBeGreaterThan(0);
    expect(rl.check("b")).toBe(0);
    t = 60_000;
    expect(rl.check("a")).toBe(0);
  });
});
