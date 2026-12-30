package com.marquee.handler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.google.gson.JsonParser;
import com.marquee.db.DatabaseInitializer;
import com.marquee.db.DatabaseManager;
import com.marquee.db.transactions.TransactionManager;
import com.marquee.http.Router;
import com.marquee.logging.RecordingLogger;
import com.marquee.repository.FilmRepository;
import com.marquee.repository.GenreRepository;
import com.marquee.repository.ScreeningRepository;
import com.marquee.repository.SqliteFilmRepository;
import com.marquee.repository.SqliteGenreRepository;
import com.marquee.repository.SqliteScreeningRepository;
import com.marquee.service.FilmService;
import com.marquee.service.GenreService;
import com.marquee.service.ScreeningService;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration tests for the HTML film list page, content negotiation,
 * and static CSS serving. JSON behaviour is locked by JsonLockTest and is
 * not repeated here.
 */
class FilmHtmlIntegrationTest {

    @TempDir
    Path tempDirectory;

    private HttpServer server;
    private DatabaseInitializer databaseInitializer;
    private HttpClient client;
    private URI baseUri;

    @BeforeEach
    void startApi() throws Exception {
        DatabaseManager databaseManager = new DatabaseManager(tempDirectory.resolve("html-test.db"));
        databaseInitializer = new DatabaseInitializer(databaseManager);
        databaseInitializer.initialize();
        databaseInitializer.seed();
        TransactionManager transactionManager = new TransactionManager(databaseManager);
        FilmRepository filmRepository = new SqliteFilmRepository(databaseManager, transactionManager);
        GenreRepository genreRepository = new SqliteGenreRepository(databaseManager, transactionManager);
        ScreeningRepository screeningRepository = new SqliteScreeningRepository(databaseManager, transactionManager);

        RecordingLogger logger = new RecordingLogger();
        Router router = new Router(logger);
        new FilmHandler(new FilmService(filmRepository, genreRepository, logger)).registerRoutes(router);
        new GenreHandler(new GenreService(genreRepository, logger)).registerRoutes(router);
        new ScreeningHandler(new ScreeningService(screeningRepository, filmRepository, logger)).registerRoutes(router);

        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/static", new com.marquee.http.StaticFileHandler("/static", "static"));
        server.createContext("/", router);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.start();
        client = HttpClient.newHttpClient();
        baseUri = URI.create("http://localhost:" + server.getAddress().getPort());
    }

    @AfterEach
    void stopApi() {
        server.stop(0);
    }

    @Test
    void filmsListWithTextHtmlAcceptReturnsHtml() throws Exception {
        HttpResponse<String> response = send("GET", "/films", null, "text/html");
        assertEquals(200, response.statusCode());
        assertEquals("text/html; charset=utf-8",
                response.headers().firstValue("Content-Type").orElse(null));
        assertTrue(response.headers().firstValue("Vary").orElse("").contains("Accept"));
        assertTrue(response.body().contains("<!DOCTYPE html>"));
        assertTrue(response.body().contains("The Invisible Fight"));
        assertTrue(response.body().contains("/static/style.css"));
    }

    @Test
    void filmsListNoAcceptHeaderReturnsJson() throws Exception {
        HttpResponse<String> response = send("GET", "/films", null, null);
        assertEquals(200, response.statusCode());
        assertEquals("application/json; charset=utf-8",
                response.headers().firstValue("Content-Type").orElse(null));
        assertTrue(response.headers().firstValue("Vary").orElse("").contains("Accept"));
        assertTrue(response.body().contains("\"films\""));
        assertTrue(response.body().contains("\"The Invisible Fight\""));
    }

    @Test
    void filmsListStarStarAcceptReturnsJson() throws Exception {
        HttpResponse<String> response = send("GET", "/films", null, "*/*");
        assertEquals(200, response.statusCode());
        assertEquals("application/json; charset=utf-8",
                response.headers().firstValue("Content-Type").orElse(null));
        assertTrue(response.body().contains("\"films\""));
    }

    @Test
    void filmsListBrowserAcceptHeaderReturnsHtml() throws Exception {
        String browserAccept = "text/html,application/xhtml+xml,application/xml;q=0.9,"
                + "image/avif,image/webp,*/*;q=0.8";
        HttpResponse<String> response = send("GET", "/films", null, browserAccept);
        assertEquals(200, response.statusCode());
        assertEquals("text/html; charset=utf-8",
                response.headers().firstValue("Content-Type").orElse(null));
        assertTrue(response.body().contains("<!DOCTYPE html>"));
    }

    @Test
    void cssRouteReturnsStylesheet() throws Exception {
        HttpResponse<String> response = send("GET", "/static/style.css", null, null);
        assertEquals(200, response.statusCode());
        assertTrue(response.headers().firstValue("Content-Type").orElse("").startsWith("text/css"));
        assertTrue(response.body().contains("body"));
    }

    @Test
    void cssRouteMissingFileReturns404() throws Exception {
        HttpResponse<String> response = send("GET", "/static/nonexistent.css", null, null);
        assertEquals(404, response.statusCode());
    }

    @Test
    void filmsListHtmlIncludesFilterForm() throws Exception {
        HttpResponse<String> response = send("GET", "/films", null, "text/html");
        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("Search by title"));
        assertTrue(response.body().contains("name=\"title\""));
        assertTrue(response.body().contains("name=\"year\""));
        assertTrue(response.body().contains("name=\"genre\""));
        assertTrue(response.body().contains("name=\"genre_id\""));
    }

    @Test
    void filmsListHtmlShowsGenres() throws Exception {
        HttpResponse<String> response = send("GET", "/films", null, "text/html");
        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("Action"));
        assertTrue(response.body().contains("Drama"));
        assertTrue(response.body().contains("Science Fiction"));
    }

    @Test
    void filmsListHtmlWithTitleFilterKeepsFilterInForm() throws Exception {
        HttpResponse<String> response = send("GET", "/films?title=Invisible", null, "text/html");
        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("The Invisible Fight"));
        assertTrue(response.body().contains("value=\"Invisible\""));
    }

    @Test
    void filmsListBlankFilterFieldsDoNotCountAsFilters() throws Exception {
        // Blank title, blank genre - should return all films, not an error
        HttpResponse<String> response = send("GET", "/films?title=&genre=&year=&genre_id=", null, null);
        assertEquals(200, response.statusCode());
        assertEquals("application/json; charset=utf-8",
                response.headers().firstValue("Content-Type").orElse(null));
        int total = JsonParser.parseString(response.body())
                .getAsJsonObject().get("total").getAsInt();
        assertEquals(15, total);
    }

    @Test
    void filmsListPaginationKeepsFilter() throws Exception {
        HttpResponse<String> response = send("GET", "/films?title=e&page=1&per_page=1", null, "text/html");
        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("value=\"e\""));
        // Pagination link should preserve the title filter
        assertTrue(response.body().contains("page=2&amp;per_page=1&amp;title=e"));
    }

    @Test
    void staticFileHandlerBlocksUrlEncodedDotDot() throws Exception {
        HttpResponse<String> response = send("GET", "/static/%2e%2e/style.css", null, null);
        assertEquals(404, response.statusCode(),
                "URL-encoded ../ should return 404, got " + response.statusCode());
        assertFalse(response.body().contains("body"),
                "Response should not contain file content");
    }

    @Test
    void staticFileHandlerBlocksMixedEncodingDotDot() throws Exception {
        HttpResponse<String> response = send("GET", "/static/..%2fstyle.css", null, null);
        assertEquals(404, response.statusCode(),
                "Mixed encoding ../ should return 404, got " + response.statusCode());
        assertFalse(response.body().contains("body"),
                "Response should not contain file content");
    }

    @Test
    void staticFileHandlerBlocksDoubleEncodedDotDot() throws Exception {
        HttpResponse<String> response = send("GET", "/static/%252e%252e/style.css", null, null);
        assertEquals(404, response.statusCode(),
                "Double-encoded ../ should return 404, got " + response.statusCode());
        assertFalse(response.body().contains("body"),
                "Response should not contain file content");
    }

    @Test
    void staticFileHandlerBlocksDirectoryTraversalToManifest() throws Exception {
        HttpResponse<String> response = send("GET", "/static/%2e%2e/%2e%2e/META-INF/MANIFEST.MF", null, null);
        assertEquals(404, response.statusCode(),
                "Directory traversal to MANIFEST.MF should return 404, got " + response.statusCode());
        assertFalse(response.body().contains("Manifest-Version"),
                "Response should not contain manifest content");
    }

    @Test
    void staticFileHandlerBlocksDirectoryTraversalToTemplates() throws Exception {
        HttpResponse<String> response = send("GET", "/static/%2e%2e/templates/films.html", null, null);
        assertEquals(404, response.statusCode(),
                "Directory traversal to templates should return 404, got " + response.statusCode());
        assertFalse(response.body().contains("<!DOCTYPE html>"),
                "Response should not contain template content");
    }

    @Test
    void filmsListHtmlEscapesScriptInFilterValue() throws Exception {
        String malicious = "\"><script>alert(1)</script>";
        HttpResponse<String> response = send("GET", "/films?title=" + java.net.URLEncoder.encode(malicious, "UTF-8"), null, "text/html");
        assertEquals(200, response.statusCode());
        // Thymeleaf should escape the value in the attribute context
        assertFalse(response.body().contains("<script>alert(1)</script>"),
                "Script tag should be escaped in HTML output");
        assertTrue(response.body().contains("&quot;&gt;&lt;script&gt;alert(1)&lt;/script&gt;"),
                "Malicious input should be HTML-escaped");
    }

    private HttpResponse<String> send(String method, String path, String body, String accept) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(baseUri.resolve(path));
        if (accept != null) {
            builder.header("Accept", accept);
        }
        if (body == null) {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            builder.header("Content-Type", "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofString(body));
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
}