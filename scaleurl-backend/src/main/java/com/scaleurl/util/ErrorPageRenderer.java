package com.scaleurl.util;

/**
 * Minimal, self-contained HTML error page for browsers that follow a dead
 * short link. No user-supplied text is rendered; the only dynamic value is the
 * configured frontend URL, which is attribute-escaped.
 */
public final class ErrorPageRenderer {

    private ErrorPageRenderer() {
    }

    public static String render(int status, String title, String message, String homeUrl) {
        return """
                <!doctype html>
                <html lang="en">
                <head>
                <meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <meta name="robots" content="noindex">
                <title>%2$s · ScaleURL</title>
                <style>
                  :root { color-scheme: light dark; }
                  * { box-sizing: border-box; }
                  body { margin: 0; min-height: 100vh; display: grid; place-items: center; padding: 24px;
                         font-family: ui-sans-serif, system-ui, -apple-system, "Segoe UI", sans-serif;
                         background: #090d18; color: #f8fafc; }
                  main { max-width: 440px; text-align: center; }
                  .code { font: 600 13px/1 ui-monospace, SFMono-Regular, Menlo, monospace; letter-spacing: .08em;
                          color: #22d3ee; border: 1px solid #1e293b; border-radius: 999px; padding: 6px 12px;
                          display: inline-block; }
                  h1 { font-size: 28px; letter-spacing: -0.02em; margin: 20px 0 10px; }
                  p { color: #94a3b8; line-height: 1.6; margin: 0 0 28px; }
                  a { display: inline-block; background: #6366f1; color: #fff; text-decoration: none;
                      padding: 10px 18px; border-radius: 10px; font-weight: 600; font-size: 14px; }
                  a:focus-visible { outline: 2px solid #22d3ee; outline-offset: 3px; }
                  .brand { margin-top: 40px; font-size: 12px; color: #64748b; }
                  @media (prefers-color-scheme: light) {
                    body { background: #f8fafc; color: #0f172a; } p { color: #64748b; }
                    .code { border-color: #e2e8f0; color: #4f46e5; } a { background: #4f46e5; }
                  }
                </style>
                </head>
                <body>
                <main>
                  <span class="code">%1$d</span>
                  <h1>%2$s</h1>
                  <p>%3$s</p>
                  <a href="%4$s">Go to ScaleURL</a>
                  <div class="brand">ScaleURL · Intelligent link management</div>
                </main>
                </body>
                </html>
                """.formatted(status, title, message, escapeAttribute(homeUrl));
    }

    private static String escapeAttribute(String value) {
        return value.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
