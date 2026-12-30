# ADR 0008: HTML error pages via content negotiation

## Context

Error responses originally returned only JSON. With content negotiation for the web UI, error responses should also respect the `Accept` header and return HTML when requested.

## Decision

Extend content negotiation to error responses:

- `Responses.error()` → `sendError()` → `ContentNegotiation.negotiate()`
- `text/html` preference → render `error.html` template with `code`, `message`, `details`
- No `Accept` or `*/*` → JSON error envelope (unchanged)
- `Vary: Accept` header set on all error responses
- Status code preserved in both formats
- `Allow` header preserved on 405 HTML responses

Security: No stack traces, exception class names, SQL, or internal package names in either format. HTML template uses Thymeleaf's auto-escaping (`th:text`).

## Alternatives considered

- Always JSON errors: simpler, but breaks HTML UX for browser users
- Separate error pages per status: more templates, no DRY
- Redirect to `/error` page: loses status code, adds complexity

## Consequences

- `error.html` template under `templates/error.html` with `error.code`, `error.message`, `error.details`
- Template uses Thymeleaf auto-escaping; no internal details leaked
- Template fallback: if template rendering fails during 500, falls back to JSON 500
- `Allow` header preserved on 405 HTML responses
- JSON error envelope unchanged (byte-for-byte compatible with `JsonLockTest`)
- Test coverage: 400, 404 (unknown resource, unknown route), 405 (with Allow header), 500 (with template fail fallback)