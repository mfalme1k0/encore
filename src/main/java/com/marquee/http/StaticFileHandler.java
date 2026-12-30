package com.marquee.http;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** Serves static files from the classpath (e.g. {@code /static/style.css}). */
public final class StaticFileHandler implements HttpHandler {

    private final String contextPath;
    private final String classpathPrefix;

    public StaticFileHandler(String contextPath, String classpathPrefix) {
        this.contextPath = contextPath.endsWith("/") ? contextPath : contextPath + "/";
        this.classpathPrefix = classpathPrefix.endsWith("/") ? classpathPrefix : classpathPrefix + "/";
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();

        // Strip the context path so /static/style.css -> static/style.css
        String relative;
        if (path.startsWith(contextPath)) {
            relative = path.substring(contextPath.length() - 1); // keep leading slash
        } else {
            relative = path;
        }

        if (relative.contains("..")) {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
            return;
        }

        String resource = classpathPrefix + relative.replaceFirst("^/", "");

        try (InputStream in = StaticFileHandler.class.getResourceAsStream("/" + resource)) {
            if (in == null) {
                exchange.sendResponseHeaders(404, -1);
                exchange.close();
                return;
            }

            byte[] bytes = in.readAllBytes();

            String contentType = contentTypeFor(relative);
            exchange.getResponseHeaders().set("Content-Type", contentType);
            exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");

            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        }
    }

    private static String contentTypeFor(String path) {
        if (path.endsWith(".css")) {
            return "text/css; charset=utf-8";
        }
        if (path.endsWith(".js")) {
            return "application/javascript; charset=utf-8";
        }
        if (path.endsWith(".png")) {
            return "image/png";
        }
        if (path.endsWith(".jpg") || path.endsWith(".jpeg")) {
            return "image/jpeg";
        }
        return "application/octet-stream";
    }
}
