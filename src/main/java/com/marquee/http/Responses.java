package com.marquee.http;

import com.marquee.exceptions.DuplicateGenreException;
import com.marquee.exceptions.FilmNotFoundException;
import com.marquee.exceptions.GenreNotFoundException;
import com.marquee.exceptions.RepositoryException;
import com.marquee.exceptions.ScreeningNotFoundException;
import com.marquee.exceptions.ValidationException;
import com.sun.net.httpserver.HttpExchange;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Shared response serialization and translation from service exceptions to HTTP. */
public final class Responses {
    private static final Logger LOGGER = Logger.getLogger(Responses.class.getName());

    private static final TemplateRenderer TEMPLATE_RENDERER = new TemplateRenderer();

    private Responses() {}

    public static void json(HttpExchange exchange, int statusCode, Object body) throws IOException {
        byte[] bytes = Json.stringify(body).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        exchange.sendResponseHeaders(statusCode, bytes.length);
        try (var responseBody = exchange.getResponseBody()) {
            responseBody.write(bytes);
        }
    }

    /**
     * Sends a response in the format negotiated from the {@code Accept} header.
     * Sets {@code Vary: Accept} on every response.
     * <ul>
     *   <li>JSON: serialises {@code data} to the JSON error/data envelope.</li>
     *   <li>HTML: renders the template named {@code viewName} with {@code data} as the model.</li>
     * </ul>
     * Missing {@code Accept}, {@code wildcard Accept}, or no supported match returns JSON.
     */
    public static void send(HttpExchange exchange, Object data, String viewName) throws IOException {
        send(exchange, data, viewName, ContentNegotiation.negotiate(exchange));
    }

    /**
     * Sends a response using an already-negotiated format.
     * Sets {@code Vary: Accept} on every response.
     */
    public static void send(HttpExchange exchange, Object data, String viewName,
                            ContentNegotiation.Format format) throws IOException {
        exchange.getResponseHeaders().set("Vary", "Accept");

        switch (format) {
            case HTML -> TEMPLATE_RENDERER.render(exchange, data, viewName);
            case JSON -> json(exchange, 200, data);
        }
    }

    public static void noContent(HttpExchange exchange) throws IOException {
        exchange.sendResponseHeaders(204, -1);
        exchange.close();
    }

    public static void error(HttpExchange exchange, int statusCode, String message, List<String> details)
            throws IOException {
        sendError(exchange, statusCode, message, details);
    }

    private static void sendError(HttpExchange exchange, int statusCode, String message, List<String> details)
            throws IOException {
        ContentNegotiation.Format format = ContentNegotiation.negotiate(exchange);

        Map<String, Object> error = new LinkedHashMap<>();
        error.put("code", statusCode);
        error.put("message", message);
        if (details != null && !details.isEmpty()) {
            error.put("details", details);
        }

        if (format == ContentNegotiation.Format.HTML) {
            Map<String, Object> model = new LinkedHashMap<>();
            model.put("error", error);
            exchange.getResponseHeaders().set("Vary", "Accept");
            TEMPLATE_RENDERER.renderError(exchange, model, statusCode);
        } else {
            exchange.getResponseHeaders().set("Vary", "Accept");
            json(exchange, statusCode, Map.of("error", error));
        }
    }

    /** Maps only known service failures; unexpected repository failures stay 500s. */
    public static void serviceError(HttpExchange exchange, RuntimeException exception) throws IOException {
        if (exception instanceof ValidationException validationException) {
            error(exchange, 400, validationException.getMessage(), validationException.getDetails());
        } else if (exception instanceof DuplicateGenreException) {
            error(exchange, 409, exception.getMessage(), List.of());
        } else if (exception instanceof FilmNotFoundException
                || exception instanceof GenreNotFoundException
                || exception instanceof ScreeningNotFoundException) {
            error(exchange, 404, exception.getMessage(), List.of());
        } else if (exception instanceof RepositoryException) {
            LOGGER.log(Level.SEVERE, "Repository operation failed", exception);
            error(exchange, 500, "Internal server error", List.of());
        } else {
            LOGGER.log(Level.SEVERE, "Unexpected request failure", exception);
            error(exchange, 500, "Internal server error", List.of());
        }
    }
}
