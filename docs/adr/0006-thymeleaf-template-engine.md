# ADR 0006: Thymeleaf for server-rendered HTML

## Context

The web UI requires server-rendered HTML pages for film list, film detail, and screenings list. A template engine is needed to render HTML from server-side data.

## Decision

Use Thymeleaf 3.1 as the template engine, loaded from the classpath:

- Templates under `src/main/resources/templates/` with `.html` suffix
- `ClassLoaderTemplateResolver` with prefix `templates/`, suffix `.html`
- Template mode: HTML, UTF-8 encoding, cache disabled in development
- Templates use standard Thymeleaf attributes: `th:text`, `th:each`, `th:href`, `th:if`, `th:unless`
- Template variables exposed via `TemplateRenderer` as a map or single `model` variable

## Alternatives considered

- JSP: requires servlet container, not compatible with `com.sun.net.httpserver`
- FreeMarker: similar capability, but Thymeleaf's natural templating works better with static HTML files
- String concatenation / manual HTML: no separation of concerns, error-prone
- Mustache / Handlebars: logic-less, would require more controller-side formatting

## Consequences

- Templates live on classpath under `templates/` with `.html` suffix
- `TemplateRenderer` encapsulates engine setup and rendering
- Auto-escaping via `th:text` prevents XSS by default
- URL building uses `@{/path}` syntax with `StandardLinkBuilder` (context path = "")
- Templates can be previewed as static HTML in browser (natural templating)
- Cache disabled (`setCacheable(false)`) for development; production may enable it
- No Spring dependency; works with `com.sun.net.httpserver`