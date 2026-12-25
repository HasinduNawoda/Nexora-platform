// Cloudflare Worker entry point.
//
// - Requests to /api/* are forwarded server-to-server to BACKEND_ORIGIN
//   (must be configured as an https:// Worker env/secret).
// - Everything else is served as a static asset (the built React app),
//   via the ASSETS binding configured in wrangler.jsonc, with strict security headers.

// Update this if the site is ever moved to a different domain.
const SITE_ORIGIN = "https://nexora.hasindunawoda78.workers.dev";
const MAX_API_BODY_BYTES = 11 * 1024 * 1024; // 11 MB edge cap above backend 10 MB multipart limit
const SITEMAP_CACHE_SECONDS = 300;

function resolveBackendOrigin(rawOrigin?: string): string | null {
  if (!rawOrigin) return null;
  try {
    const parsed = new URL(rawOrigin.trim());
    if (parsed.protocol !== "https:") {
      return null;
    }
    return parsed.origin;
  } catch {
    return null;
  }
}

const DOCUMENT_CSP = [
  "default-src 'self'",
  "script-src 'self'",
  "style-src 'self' https://fonts.googleapis.com",
  "font-src 'self' https://fonts.gstatic.com data:",
  "img-src 'self' https://res.cloudinary.com data: blob:",
  "media-src 'self' https://res.cloudinary.com blob:",
  "frame-src https://www.youtube.com https://www.youtube-nocookie.com",
  "connect-src 'self'",
  "object-src 'none'",
  "base-uri 'self'",
  "frame-ancestors 'none'",
].join("; ");

function applySecurityHeaders(headers: Headers, includeCsp: boolean): void {
  headers.set("Strict-Transport-Security", "max-age=31536000; includeSubDomains");
  headers.set("X-Content-Type-Options", "nosniff");
  headers.set("X-Frame-Options", "DENY");
  headers.set("Referrer-Policy", "strict-origin-when-cross-origin");
  headers.set("Permissions-Policy", "camera=(), microphone=(), geolocation=()");
  if (includeCsp) {
    headers.set("Content-Security-Policy", DOCUMENT_CSP);
  }
}

interface BackendArticle {
  slug: string;
  status: "DRAFT" | "PUBLISHED";
  date: string; // ISO date
}

interface WorkerEnv {
  ASSETS: Fetcher;
  BACKEND_ORIGIN?: string;
  ORIGIN_VERIFY_SECRET?: string;
}

function xmlEscape(value: string): string {
  return value
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;")
    .replace(/'/g, "&apos;");
}

async function buildSitemap(backendOrigin: string | null, originSecret?: string): Promise<string> {
  const staticUrls = ["", "about", "privacy", "terms"];

  let articleUrls: string[] = [];
  if (backendOrigin) {
    try {
      const headers: Record<string, string> = {};
      if (originSecret) {
        headers["x-origin-verify"] = originSecret;
      }
      const res = await fetch(`${backendOrigin}/api/articles/sitemap`, { headers });
      if (res.ok) {
        const articles: BackendArticle[] = await res.json();
        articleUrls = articles
          .filter((a) => a.status === "PUBLISHED")
          .map((a) => `articles/${a.slug}`);
      }
    } catch {
      // If the backend is briefly unreachable, still serve a sitemap with
      // the static pages rather than failing the whole request.
    }
  }

  const allPaths = [...staticUrls, ...articleUrls];
  const urlEntries = allPaths
    .map((path) => `  <url><loc>${xmlEscape(`${SITE_ORIGIN}/${path}`)}</loc></url>`)
    .join("\n");

  return `<?xml version="1.0" encoding="UTF-8"?>\n<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">\n${urlEntries}\n</urlset>\n`;
}

const ROBOTS_TXT = `User-agent: *
Allow: /
Disallow: /admin

Sitemap: ${SITE_ORIGIN}/sitemap.xml
`;

export default {
  async fetch(request: Request, env: WorkerEnv): Promise<Response> {
    const url = new URL(request.url);
    const backendOrigin = resolveBackendOrigin(env.BACKEND_ORIGIN);

    if (url.pathname === "/robots.txt") {
      const headers = new Headers({
        "content-type": "text/plain; charset=utf-8",
        "cache-control": "no-store",
      });
      applySecurityHeaders(headers, false);
      return new Response(ROBOTS_TXT, { headers });
    }

    if (url.pathname === "/sitemap.xml") {
      const cache = (caches as unknown as { default?: Cache })?.default;
      const cacheKey = new Request(`${SITE_ORIGIN}/sitemap.xml`, { method: "GET" });
      if (cache) {
        const cached = await cache.match(cacheKey);
        if (cached) {
          return cached;
        }
      }
      const sitemap = await buildSitemap(backendOrigin, env.ORIGIN_VERIFY_SECRET);
      const headers = new Headers({
        "content-type": "application/xml; charset=utf-8",
        "cache-control": `public, max-age=${SITEMAP_CACHE_SECONDS}, s-maxage=${SITEMAP_CACHE_SECONDS}`,
      });
      applySecurityHeaders(headers, false);
      const sitemapRes = new Response(sitemap, { headers });
      if (cache) {
        await cache.put(cacheKey, sitemapRes.clone());
      }
      return sitemapRes;
    }

    if (url.pathname.startsWith("/api/")) {
      if (!backendOrigin) {
        const headers = new Headers({ "content-type": "application/json" });
        applySecurityHeaders(headers, false);
        return new Response(
          JSON.stringify({ error: "Backend origin is not configured over HTTPS" }),
          { status: 502, headers }
        );
      }
      const backendUrl = backendOrigin + url.pathname + url.search;
      const isBodyless = ["GET", "HEAD"].includes(request.method);

      let requestBody: ArrayBuffer | undefined;
      if (!isBodyless) {
        const declaredLength = Number(request.headers.get("content-length") || "0");
        if (Number.isFinite(declaredLength) && declaredLength > MAX_API_BODY_BYTES) {
          const headers = new Headers({ "content-type": "application/json" });
          applySecurityHeaders(headers, false);
          return new Response(
            JSON.stringify({ error: "Request payload exceeds maximum allowed size" }),
            { status: 413, headers }
          );
        }
        requestBody = await request.arrayBuffer();
        if (requestBody.byteLength > MAX_API_BODY_BYTES) {
          const headers = new Headers({ "content-type": "application/json" });
          applySecurityHeaders(headers, false);
          return new Response(
            JSON.stringify({ error: "Request payload exceeds maximum allowed size" }),
            { status: 413, headers }
          );
        }
      }

      const forwardHeaders = new Headers(request.headers);
      forwardHeaders.delete("origin");
      forwardHeaders.delete("referer");
      forwardHeaders.set("x-forwarded-proto", "https");
      const clientIp = request.headers.get("cf-connecting-ip");
      if (clientIp) {
        forwardHeaders.set("x-forwarded-for", clientIp);
        forwardHeaders.set("cf-connecting-ip", clientIp);
        forwardHeaders.set("x-real-ip", clientIp);
      } else {
        forwardHeaders.delete("cf-connecting-ip");
        forwardHeaders.delete("x-forwarded-for");
        forwardHeaders.delete("x-real-ip");
      }
      if (env.ORIGIN_VERIFY_SECRET) {
        forwardHeaders.set("x-origin-verify", env.ORIGIN_VERIFY_SECRET);
      } else {
        forwardHeaders.delete("x-origin-verify");
      }

      const response = await fetch(backendUrl, {
        method: request.method,
        headers: forwardHeaders,
        body: requestBody,
      });

      const responseHeaders = new Headers(response.headers);
      responseHeaders.delete("access-control-allow-origin");
      responseHeaders.delete("access-control-allow-credentials");
      applySecurityHeaders(responseHeaders, false);

      return new Response(response.body, {
        status: response.status,
        headers: responseHeaders,
      });
    }

    const assetResponse = await env.ASSETS.fetch(request);
    const contentType = assetResponse.headers.get("content-type") || "";
    const isHtml = contentType.includes("text/html");
    const headers = new Headers(assetResponse.headers);
    applySecurityHeaders(headers, isHtml);

    return new Response(assetResponse.body, {
      status: assetResponse.status,
      statusText: assetResponse.statusText,
      headers,
    });
  },
};
