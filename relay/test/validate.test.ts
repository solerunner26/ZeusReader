import { describe, expect, it } from "vitest";
import {
  checkMagic,
  constantTimeEqual,
  isTokenConfigured,
  LEGACY_PUBLIC_TOKEN,
  readBodyWithCap,
  sanitizeFormat,
  validateDownloadUrl,
  normalizeSearchText,
  textSimilarity,
  scoreCandidate,
  queryVariants,
} from "../src/validate";

describe("pairing token handling", () => {
  it("fails closed when no token is configured", () => {
    expect(isTokenConfigured(undefined)).toBe(false);
    expect(isTokenConfigured("")).toBe(false);
    expect(isTokenConfigured("short")).toBe(false);
  });

  it("rejects the legacy public default token", () => {
    expect(isTokenConfigured(LEGACY_PUBLIC_TOKEN)).toBe(false);
  });

  it("accepts a real token and compares in constant time shape", () => {
    expect(isTokenConfigured("a-very-secret-token-123")).toBe(true);
    expect(constantTimeEqual("abc", "abc")).toBe(true);
    expect(constantTimeEqual("abc", "abd")).toBe(false);
    expect(constantTimeEqual("abc", "abcd")).toBe(false);
  });
});

describe("validateDownloadUrl (SSRF guard)", () => {
  it("allows ordinary https provider URLs", () => {
    expect(validateDownloadUrl("https://library.memoryoftheworld.org/x.epub").ok).toBe(true);
    expect(validateDownloadUrl("https://www.gutenberg.org/files/1.epub").ok).toBe(true);
  });

  it("rejects http, credentials, odd ports", () => {
    expect(validateDownloadUrl("http://example.com/x.epub").ok).toBe(false);
    expect(validateDownloadUrl("https://user:pass@example.com/x.epub").ok).toBe(false);
    expect(validateDownloadUrl("https://example.com:8443/x.epub").ok).toBe(false);
  });

  it("rejects localhost and private/link-local hosts", () => {
    for (const u of [
      "https://localhost/x",
      "https://127.0.0.1/x",
      "https://10.0.0.5/x",
      "https://192.168.1.10/x",
      "https://172.16.0.9/x",
      "https://169.254.169.254/latest/meta-data",
      "https://printer.local/x",
      "https://db.internal/x",
    ]) {
      expect(validateDownloadUrl(u).ok, u).toBe(false);
    }
  });

  it("rejects garbage", () => {
    expect(validateDownloadUrl("not a url").ok).toBe(false);
    expect(validateDownloadUrl("").ok).toBe(false);
  });
});

describe("format + magic checks", () => {
  it("sanitizes formats against an allowlist", () => {
    expect(sanitizeFormat("EPUB")).toBe("epub");
    expect(sanitizeFormat(".pdf")).toBe("pdf");
    expect(sanitizeFormat("exe")).toBeNull();
    expect(sanitizeFormat("../../etc")).toBeNull();
  });

  it("accepts real epub/pdf magic and rejects disguised files", () => {
    const zip = new Uint8Array([0x50, 0x4b, 0x03, 0x04, 1, 2, 3]);
    const pdf = new TextEncoder().encode("%PDF-1.7 hello");
    const html = new TextEncoder().encode("<!DOCTYPE html><html></html>");
    const exe = new Uint8Array([0x4d, 0x5a, 0x90, 0x00]);
    expect(checkMagic(zip, "epub").ok).toBe(true);
    expect(checkMagic(pdf, "pdf").ok).toBe(true);
    expect(checkMagic(pdf, "epub").ok).toBe(false);
    expect(checkMagic(html, "epub").ok).toBe(false);
    expect(checkMagic(exe, "epub").ok).toBe(false);
  });
});

describe("readBodyWithCap", () => {
  it("returns the body when under the cap", async () => {
    const resp = new Response(new Uint8Array([1, 2, 3]));
    const buf = await readBodyWithCap(resp, 10);
    expect(buf?.byteLength).toBe(3);
  });

  it("returns null when the streamed body exceeds the cap", async () => {
    const resp = new Response(new Uint8Array(64));
    expect(await readBodyWithCap(resp, 10)).toBeNull();
  });

  it("rejects on content-length alone", async () => {
    const resp = new Response(new Uint8Array(4), { headers: { "content-length": "9999" } });
    expect(await readBodyWithCap(resp, 10)).toBeNull();
  });
});

describe("fuzzy book search", () => {
  it("normalizes punctuation and case", () => {
    expect(normalizeSearchText("  Dune: Part-Two! ")).toBe("dune part two");
  });

  it("scores exact matches highest and tolerates typos", () => {
    const good = { title: "Dune", authors: ["Frank Herbert"] };
    const wrongAuthor = { title: "Dune: The Battle of Corrin", authors: ["Brian Herbert"] };
    expect(scoreCandidate("Dune", "Frank Herbert", good)).toBeGreaterThan(
      scoreCandidate("Dune", "Frank Herbert", wrongAuthor)
    );
    expect(scoreCandidate("Dunne", "Frank Herbrt", good)).toBeGreaterThan(0.45);
    expect(textSimilarity("Dune", "Dune")).toBe(1);
  });

  it("splits 'Title by Author' into a correction variant", () => {
    expect(queryVariants("Dune by Frank Herbert")).toContainEqual({ q: "Dune", author: "Frank Herbert" });
  });
});
