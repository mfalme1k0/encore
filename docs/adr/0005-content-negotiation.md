# ADR 0005: Content negotiation for JSON and HTML

## Context

The API originally returned only JSON. The web UI requirement adds server-rendered HTML for the same endpoints. Clients must be able to choose their preferred format without changing URLs.

## Decision

Use a single `Accept` header-based content negotiation in `Responses.send()`:

- Parse `Accept` header per RFC 7231, extracting quality factors (q-values)
- `text/html` preference → HTML (Thymeleaf template)
- No `Accept` or `*/*` → JSON
- `Vary: Accept` header set on all negotiated responses
- If nothing matches, JSON is returned (not 406)
- JSON responses are byte-for-byte unchanged regardless of `Accept` header

The negotiation logic lives in `ContentNegotiation.negotiate()`. `Responses.send()` calls it once and dispatches to either `TemplateRenderer` or JSON serializer.

## Alternatives considered

- Separate URLs for HTML (e.g. `/ui/films`): breaks REST, requires duplicate routing
- Query parameter `?format=html`: not cacheable via `Vary`, not standard
- Always return both formats: wastes bandwidth, not RESTful

## Consequences

- Single handler method serves both formats; adding a third format (e.g. CSV) needs no handler changes
- `Vary: Accept` ensures caches store separate representations
- JSON responses are byte-for-byte identical with or without `Accept` header (locked by `JsonLockTest`)
- HTML templates live on classpath under `templates/` with `.html` suffix
- Static CSS served from classpath at `/static/style.css`
- JSON error envelope unchanged; HTML errors mirror it via template