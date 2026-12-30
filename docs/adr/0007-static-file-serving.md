# ADR 0007: Static file serving from classpath

## Context

The web UI needs an external stylesheet (`style.css`). The file should be served from the classpath, not from the filesystem, to keep deployment simple (single JAR).

## Decision

Use a dedicated `StaticFileHandler` mounted at `/static`:

- Reads resources from classpath under `static/`
- Mounted at `/static` in the HTTP context
- Sets `Content-Type` based on file extension (CSS, JS, images)
- Sets `X-Content-Type-Options: nosniff`
- Path traversal protection: normalizes path, rejects `..`, URL-encoded `..`, double-encoded `..`

## Alternatives considered

- Serve from filesystem (`src/main/resources/static`): breaks single-JAR deployment
- Embed CSS in HTML template (`<style>`): not cacheable, mixes concerns
- CDN: adds external dependency, not suitable for offline/local development

## Consequences

- `style.css` loaded from classpath under `static/` (compiled to `target/classes/static/`)
- External stylesheet referenced in templates: `<link rel="stylesheet" th:href="@{/static/style.css}">`
- Path traversal attempts (`/static/%2e%2e/`, `/static/..%2f`, etc.) return 404
- Binary files served with correct MIME types
- No framework dependency; uses JDK `HttpExchange`