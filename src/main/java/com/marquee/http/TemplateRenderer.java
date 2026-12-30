package com.marquee.http;

import com.sun.net.httpserver.HttpExchange;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Renders Thymeleaf templates loaded from the classpath.
 * <p>
 * Templates live on the classpath under {@code templates/} with {@code .html}
 * suffix. The model object is exposed to the template as a map of variables:
 * if it is a {@link java.util.Map} its entries are used directly; otherwise a
 * single variable named {@code model} holds the object.
 */
public final class TemplateRenderer {

    private final TemplateEngine engine;

    public TemplateRenderer() {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setTemplateMode("HTML");
        resolver.setCharacterEncoding(StandardCharsets.UTF_8.name());
        resolver.setCacheable(false);

        this.engine = new TemplateEngine();
        this.engine.setTemplateResolver(resolver);
        this.engine.setLinkBuilder(new org.thymeleaf.linkbuilder.StandardLinkBuilder() {
            @Override
            protected String computeContextPath(
                    org.thymeleaf.context.IExpressionContext context,
                    String base,
                    Map<String, Object> parameters) {
                return ""; // the app is served from the root
            }
        });
    }

    /**
     * Renders the named template with the given model and writes it to the
     * exchange as {@code text/html; charset=utf-8}.
     */
    public void render(HttpExchange exchange, Object model, String viewName) throws IOException {
        Context context = new Context();
        context.setVariable("model", model);
        if (model instanceof Map<?, ?> map) {
            map.forEach((key, value) -> context.setVariable(String.valueOf(key), value));
        }

        String html = engine.process(viewName, context);
        byte[] bytes = html.getBytes(StandardCharsets.UTF_8);

        exchange.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
        exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        exchange.sendResponseHeaders(200, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    /** Converts a model object to a map of template variables. */
    static Map<String, Object> asVariables(Object model) {
        Map<String, Object> vars = new LinkedHashMap<>();
        if (model instanceof Map<?, ?> map) {
            map.forEach((key, value) -> vars.put(String.valueOf(key), value));
        } else {
            vars.put("model", model);
        }
        return vars;
    }

    /**
     * Renders an error template with the given model and HTTP status code.
     */
    public void renderError(HttpExchange exchange, Object model, int statusCode) throws IOException {
        Context context = new Context();
        context.setVariable("model", model);
        if (model instanceof Map<?, ?> map) {
            map.forEach((key, value) -> context.setVariable(String.valueOf(key), value));
        }

        String html = engine.process("error", context);
        byte[] bytes = html.getBytes(StandardCharsets.UTF_8);

        exchange.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
        exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        exchange.sendResponseHeaders(statusCode, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}
