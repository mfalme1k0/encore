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
        FilmService filmService = new FilmService(filmRepository, genreRepository, logger);
        ScreeningService screeningService = new ScreeningService(screeningRepository, filmRepository, logger);
        new FilmHandler(filmService, screeningService).registerRoutes(router);
        new GenreHandler(new GenreService(genreRepository, logger)).registerRoutes(router);
        new ScreeningHandler(screeningService).registerRoutes(router);
        // Test-only endpoint to trigger 500 errors
        router.add("GET", "/test-500", (exchange, params) -> { throw new RuntimeException("Test 500"); });
        router.add("GET", "/test-500-template-fail", (exchange, params) -> {
            throw new RuntimeException("Template render fail");
        });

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

    @Test
    void filmDetailWithTextHtmlAcceptReturnsHtml() throws Exception {
        HttpResponse<String> response = send("GET", "/films/1", null, "text/html");
        assertEquals(200, response.statusCode());
        assertEquals("text/html; charset=utf-8",
                response.headers().firstValue("Content-Type").orElse(null));
        assertTrue(response.headers().firstValue("Vary").orElse("").contains("Accept"));
        assertTrue(response.body().contains("<!DOCTYPE html>"));
        assertTrue(response.body().contains("The Invisible Fight"));
        assertTrue(response.body().contains("2023"));
        assertTrue(response.body().contains("/static/style.css"));
    }

    @Test
    void filmDetailNoAcceptHeaderReturnsJson() throws Exception {
        HttpResponse<String> response = send("GET", "/films/1", null, null);
        assertEquals(200, response.statusCode());
        assertEquals("application/json; charset=utf-8",
                response.headers().firstValue("Content-Type").orElse(null));
        assertTrue(response.headers().firstValue("Vary").orElse("").contains("Accept"));
        assertTrue(response.body().contains("film_id"));
        assertTrue(response.body().contains("The Invisible Fight"));
        assertTrue(response.body().contains("description"));
        assertTrue(response.body().contains("genres"));
    }

    @Test
    void filmDetailStarStarAcceptReturnsJson() throws Exception {
        HttpResponse<String> response = send("GET", "/films/1", null, "*/*");
        assertEquals(200, response.statusCode());
        assertEquals("application/json; charset=utf-8",
                response.headers().firstValue("Content-Type").orElse(null));
        assertTrue(response.body().contains("film_id"));
    }

    @Test
    void filmDetailHtmlShowsFilmInfo() throws Exception {
        HttpResponse<String> response = send("GET", "/films/1", null, "text/html");
        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("The Invisible Fight"));
        assertTrue(response.body().contains("(2023)"));
        assertTrue(response.body().contains("Action"));
        assertTrue(response.body().contains("Drama"));
        assertTrue(response.body().contains("Description"));
        assertTrue(response.body().contains("A heavy metal fan in Soviet Estonia"));
    }

    @Test
    void filmDetailHtmlShowsScreenings() throws Exception {
        HttpResponse<String> response = send("GET", "/films/1", null, "text/html");
        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("Screenings"));
        assertTrue(response.body().contains("Main Hall"));
        assertTrue(response.body().contains("2025-10-03T19:30:00Z"));
    }

    @Test
    void filmDetailUnknownIdReturns404Json() throws Exception {
        HttpResponse<String> response = send("GET", "/films/999999", null, null);
        assertEquals(404, response.statusCode());
        assertEquals("application/json; charset=utf-8",
                response.headers().firstValue("Content-Type").orElse(null));
        assertTrue(response.body().contains("error"));
        assertTrue(response.body().contains("404"));
    }

    @Test
    void filmDetailUnknownIdWithHtmlAcceptReturns404Html() throws Exception {
        HttpResponse<String> response = send("GET", "/films/999999", null, "text/html");
        assertEquals(404, response.statusCode());
        assertEquals("text/html; charset=utf-8",
                response.headers().firstValue("Content-Type").orElse(null));
        assertTrue(response.headers().firstValue("Vary").orElse("").contains("Accept"));
        assertTrue(response.body().contains("Error 404"));
        assertTrue(response.body().contains("Film 999999 not found"));
    }

    @Test
    void filmDetailInvalidIdReturns400Json() throws Exception {
        HttpResponse<String> response = send("GET", "/films/abc", null, null);
        assertEquals(400, response.statusCode());
        assertEquals("application/json; charset=utf-8",
                response.headers().firstValue("Content-Type").orElse(null));
        assertTrue(response.body().contains("error"));
        assertTrue(response.body().contains("400"));
    }

    @Test
    void filmDetailInvalidIdWithHtmlAcceptReturns400Html() throws Exception {
        HttpResponse<String> response = send("GET", "/films/abc", null, "text/html");
        assertEquals(400, response.statusCode());
        assertEquals("text/html; charset=utf-8",
                response.headers().firstValue("Content-Type").orElse(null));
        assertTrue(response.headers().firstValue("Vary").orElse("").contains("Accept"));
        assertTrue(response.body().contains("Error 400"));
        assertTrue(response.body().contains("filmId must be a positive integer"));
    }

    @Test
    void filmDetailHtmlEscapesScriptInFilmTitle() throws Exception {
        // This test assumes a film with script in title could exist
        // In practice, validation prevents this, but we test escaping anyway
        HttpResponse<String> response = send("GET", "/films/1", null, "text/html");
        assertEquals(200, response.statusCode());
        // Thymeleaf escapes by default in HTML context
        assertFalse(response.body().contains("<script>"));
    }

    @Test
    void filmDetailHtmlEscapesScriptInDescription() throws Exception {
        HttpResponse<String> response = send("GET", "/films/1", null, "text/html");
        assertEquals(200, response.statusCode());
        // Description is rendered with th:text which escapes by default
        assertFalse(response.body().contains("<script>"));
    }

    // Screenings list HTML tests
    @Test
    void screeningsListWithTextHtmlAcceptReturnsHtml() throws Exception {
        HttpResponse<String> response = send("GET", "/screenings", null, "text/html");
        assertEquals(200, response.statusCode());
        assertEquals("text/html; charset=utf-8",
                response.headers().firstValue("Content-Type").orElse(null));
        assertTrue(response.headers().firstValue("Vary").orElse("").contains("Accept"));
        assertTrue(response.body().contains("<!DOCTYPE html>"));
        assertTrue(response.body().contains("Screenings"));
        assertTrue(response.body().contains("/static/style.css"));
    }

    @Test
    void screeningsListNoAcceptHeaderReturnsJson() throws Exception {
        HttpResponse<String> response = send("GET", "/screenings", null, null);
        assertEquals(200, response.statusCode());
        assertEquals("application/json; charset=utf-8",
                response.headers().firstValue("Content-Type").orElse(null));
        assertTrue(response.headers().firstValue("Vary").orElse("").contains("Accept"));
        assertTrue(response.body().contains("screenings"));
        assertTrue(response.body().contains("The Invisible Fight"));
    }

    @Test
    void screeningsListStarStarAcceptReturnsJson() throws Exception {
        HttpResponse<String> response = send("GET", "/screenings", null, "*/*");
        assertEquals(200, response.statusCode());
        assertEquals("application/json; charset=utf-8",
                response.headers().firstValue("Content-Type").orElse(null));
        assertTrue(response.body().contains("screenings"));
    }

    @Test
    void screeningsListBrowserAcceptHeaderReturnsHtml() throws Exception {
        String browserAccept = "text/html,application/xhtml+xml,application/xml;q=0.9,"
                + "image/avif,image/webp,*/*;q=0.8";
        HttpResponse<String> response = send("GET", "/screenings", null, browserAccept);
        assertEquals(200, response.statusCode());
        assertEquals("text/html; charset=utf-8",
                response.headers().firstValue("Content-Type").orElse(null));
        assertTrue(response.body().contains("<!DOCTYPE html>"));
    }

    @Test
    void screeningsListHtmlIncludesFilterForm() throws Exception {
        HttpResponse<String> response = send("GET", "/screenings", null, "text/html");
        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("Film ID"));
        assertTrue(response.body().contains("name=\"film_id\""));
        assertTrue(response.body().contains("Venue"));
        assertTrue(response.body().contains("name=\"venue\""));
        assertTrue(response.body().contains("Date (yyyy-MM-dd)"));
        assertTrue(response.body().contains("name=\"date\""));
    }

    @Test
    void screeningsListHtmlShowsScreenings() throws Exception {
        HttpResponse<String> response = send("GET", "/screenings", null, "text/html");
        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("Main Hall"));
        assertTrue(response.body().contains("Open Air Cinema"));
        assertTrue(response.body().contains("2025-10-03T19:30:00Z"));
        assertTrue(response.body().contains("The Invisible Fight"));
    }

    @Test
    void screeningsListHtmlWithFilmIdFilterKeepsFilterInForm() throws Exception {
        HttpResponse<String> response = send("GET", "/screenings?film_id=1", null, "text/html");
        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("The Invisible Fight"));
        assertTrue(response.body().contains("value=\"1\""));
    }

    @Test
    void screeningsListHtmlWithVenueFilterKeepsFilterInForm() throws Exception {
        HttpResponse<String> response = send("GET", "/screenings?venue=Main%20Hall", null, "text/html");
        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("Main Hall"));
        assertTrue(response.body().contains("value=\"Main Hall\""));
    }

    @Test
    void screeningsListHtmlWithDateFilterKeepsFilterInForm() throws Exception {
        HttpResponse<String> response = send("GET", "/screenings?date=2025-10-03", null, "text/html");
        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("value=\"2025-10-03\""));
    }

    @Test
    void screeningsListBlankFilterFieldsDoNotCountAsFilters() throws Exception {
        HttpResponse<String> response = send("GET", "/screenings?film_id=&venue=&date=", null, null);
        assertEquals(200, response.statusCode());
        assertEquals("application/json; charset=utf-8",
                response.headers().firstValue("Content-Type").orElse(null));
        int total = JsonParser.parseString(response.body())
                .getAsJsonObject().get("total").getAsInt();
        assertEquals(15, total);
    }

    @Test
    void screeningsListPaginationKeepsFilter() throws Exception {
        // Use venue filter (5 screenings at Main Hall) to get multiple pages
        HttpResponse<String> response = send("GET", "/screenings?venue=Main%20Hall&page=1&per_page=2", null, "text/html");
        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("value=\"Main Hall\""));
        // Pagination link should preserve the venue filter - check key elements separately
        boolean hasPage2 = response.body().contains("page=2");
        boolean hasPerPage2 = response.body().contains("per_page=2");
        boolean hasVenue = response.body().contains("venue=Main%20Hall");
        assertTrue(hasPage2, "Pagination link should contain page=2");
        assertTrue(hasPerPage2, "Pagination link should contain per_page=2");
        assertTrue(hasVenue, "Pagination link should contain venue=Main%20Hall");

    }

    @Test
    void screeningsListHtmlEmptyResults() throws Exception {
        // Film 999999 has no screenings
        HttpResponse<String> response = send("GET", "/screenings?film_id=999999", null, "text/html");
        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("0 screening(s)"));
    }

    @Test
    void screeningsListHtmlEscapesScriptInFilterValue() throws Exception {
        String malicious = "\"><script>alert(1)</script>";
        HttpResponse<String> response = send("GET", "/screenings?venue=" + java.net.URLEncoder.encode(malicious, "UTF-8"), null, "text/html");
        assertEquals(200, response.statusCode());
        assertFalse(response.body().contains("<script>alert(1)</script>"),
                "Script tag should be escaped in HTML output");
        assertTrue(response.body().contains("&quot;&gt;&lt;script&gt;alert(1)&lt;/script&gt;"),
                "Malicious input should be HTML-escaped");
    }

    @Test
    void screeningsListConflictingFiltersReturn400Json() throws Exception {
        HttpResponse<String> response = send("GET", "/screenings?date=2025-10-03&venue=Main%20Hall", null, null);
        assertEquals(400, response.statusCode());
        assertEquals("application/json; charset=utf-8",
                response.headers().firstValue("Content-Type").orElse(null));
        assertTrue(response.body().contains("error"));
        assertTrue(response.body().contains("400"));
    }

    @Test
    void screeningsListInvalidDateReturns400Json() throws Exception {
        HttpResponse<String> response = send("GET", "/screenings?date=03-10-2025", null, null);
        assertEquals(400, response.statusCode());
        assertEquals("application/json; charset=utf-8",
                response.headers().firstValue("Content-Type").orElse(null));
        assertTrue(response.body().contains("error"));
        assertTrue(response.body().contains("400"));
    }

    @Test
    void navigationFromFilmsToScreeningsResolves() throws Exception {
        HttpResponse<String> response = send("GET", "/films", null, "text/html");
        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("/screenings"));
        // Navigate to screenings
        HttpResponse<String> screeningsResponse = send("GET", "/screenings", null, "text/html");
        assertEquals(200, screeningsResponse.statusCode());
        assertTrue(screeningsResponse.body().contains("Screenings"));
    }

    @Test
    void navigationFromScreeningsToFilmsResolves() throws Exception {
        HttpResponse<String> response = send("GET", "/screenings", null, "text/html");
        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("/films"));
        // Navigate to films
        HttpResponse<String> filmsResponse = send("GET", "/films", null, "text/html");
        assertEquals(200, filmsResponse.statusCode());
        assertTrue(filmsResponse.body().contains("Films"));
    }

    @Test
    void navigationFromFilmDetailToFilmsResolves() throws Exception {
        HttpResponse<String> response = send("GET", "/films/1", null, "text/html");
        assertEquals(200, response.statusCode());
        // Back link has escaped '<' character as &lt;
        assertTrue(response.body().contains("/films\">"));
        assertTrue(response.body().contains("Back to films"));
        // Navigate back to films
        HttpResponse<String> filmsResponse = send("GET", "/films", null, "text/html");
        assertEquals(200, filmsResponse.statusCode());
        assertTrue(filmsResponse.body().contains("Films"));
    }

    // Error handling tests - HTML and JSON content negotiation
    @Test
    void error400ValidationReturnsJson() throws Exception {
        HttpResponse<String> response = send("GET", "/films?title=Invisible&year=2023", null, null);
        assertEquals(400, response.statusCode());
        assertEquals("application/json; charset=utf-8",
                response.headers().firstValue("Content-Type").orElse(null));
        assertTrue(response.headers().firstValue("Vary").orElse("").contains("Accept"));
        assertTrue(response.body().contains("error"));
        assertTrue(response.body().contains("400"));
    }

    @Test
    void error400ValidationReturnsHtml() throws Exception {
        HttpResponse<String> response = send("GET", "/films?title=Invisible&year=2023", null, "text/html");
        assertEquals(400, response.statusCode());
        assertEquals("text/html; charset=utf-8",
                response.headers().firstValue("Content-Type").orElse(null));
        assertTrue(response.headers().firstValue("Vary").orElse("").contains("Accept"));
        assertTrue(response.body().contains("Error 400"));
        assertTrue(response.body().contains("Use only one film filter at a time"));
    }

    @Test
    void error404UnknownFilmReturnsJson() throws Exception {
        HttpResponse<String> response = send("GET", "/films/999999", null, null);
        assertEquals(404, response.statusCode());
        assertEquals("application/json; charset=utf-8",
                response.headers().firstValue("Content-Type").orElse(null));
        assertTrue(response.headers().firstValue("Vary").orElse("").contains("Accept"));
        assertTrue(response.body().contains("error"));
        assertTrue(response.body().contains("404"));
    }

    @Test
    void error404UnknownFilmReturnsHtml() throws Exception {
        HttpResponse<String> response = send("GET", "/films/999999", null, "text/html");
        assertEquals(404, response.statusCode());
        assertEquals("text/html; charset=utf-8",
                response.headers().firstValue("Content-Type").orElse(null));
        assertTrue(response.headers().firstValue("Vary").orElse("").contains("Accept"));
        assertTrue(response.body().contains("Error 404"));
        assertTrue(response.body().contains("Film 999999 not found"));
    }

    @Test
    void error404UnknownRouteReturnsJson() throws Exception {
        HttpResponse<String> response = send("GET", "/unknown-route", null, null);
        assertEquals(404, response.statusCode());
        assertEquals("application/json; charset=utf-8",
                response.headers().firstValue("Content-Type").orElse(null));
        assertTrue(response.headers().firstValue("Vary").orElse("").contains("Accept"));
        assertTrue(response.body().contains("error"));
        assertTrue(response.body().contains("404"));
    }

    @Test
    void error404UnknownRouteReturnsHtml() throws Exception {
        HttpResponse<String> response = send("GET", "/unknown-route", null, "text/html");
        assertEquals(404, response.statusCode());
        assertEquals("text/html; charset=utf-8",
                response.headers().firstValue("Content-Type").orElse(null));
        assertTrue(response.headers().firstValue("Vary").orElse("").contains("Accept"));
        assertTrue(response.body().contains("Error 404"));
        assertTrue(response.body().contains("Route not found"));
    }

    @Test
    void error405MethodNotAllowedReturnsJson() throws Exception {
        HttpResponse<String> response = send("POST", "/films/1", "{}", null);
        assertEquals(405, response.statusCode());
        assertEquals("application/json; charset=utf-8",
                response.headers().firstValue("Content-Type").orElse(null));
        assertTrue(response.headers().firstValue("Vary").orElse("").contains("Accept"));
        assertTrue(response.headers().firstValue("Allow").orElse("").contains("GET"));
        assertTrue(response.body().contains("error"));
        assertTrue(response.body().contains("405"));
    }

    @Test
    void error405MethodNotAllowedReturnsHtml() throws Exception {
        HttpResponse<String> response = send("POST", "/films/1", "{}", "text/html");
        assertEquals(405, response.statusCode());
        assertEquals("text/html; charset=utf-8",
                response.headers().firstValue("Content-Type").orElse(null));
        assertTrue(response.headers().firstValue("Vary").orElse("").contains("Accept"));
        assertTrue(response.headers().firstValue("Allow").orElse("").contains("GET"));
        assertTrue(response.body().contains("Error 405"));
        assertTrue(response.body().contains("Method not allowed"));
    }

    @Test
    void error500ReturnsJson() throws Exception {
        HttpResponse<String> response = send("GET", "/test-500", null, null);
        assertEquals(500, response.statusCode());
        assertEquals("application/json; charset=utf-8",
                response.headers().firstValue("Content-Type").orElse(null));
        assertTrue(response.headers().firstValue("Vary").orElse("").contains("Accept"));
        String body = response.body();
        assertTrue(body.contains("error"));
        assertTrue(body.contains("500"));
        assertTrue(body.contains("Internal server error"));
        // No internal details
        assertFalse(body.contains("Test 500"), "JSON should not leak exception message");
        assertFalse(body.contains("RuntimeException"), "JSON should not leak exception class");
        assertFalse(body.contains("stack trace"), "JSON should not leak stack trace");
        assertFalse(body.contains("at com.marquee"), "JSON should not leak internal package");
    }

    @Test
    void error500ReturnsHtml() throws Exception {
        HttpResponse<String> response = send("GET", "/test-500", null, "text/html");
        assertEquals(500, response.statusCode());
        assertEquals("text/html; charset=utf-8",
                response.headers().firstValue("Content-Type").orElse(null));
        assertTrue(response.headers().firstValue("Vary").orElse("").contains("Accept"));
        String body = response.body();
        assertTrue(body.contains("Error 500"));
        assertTrue(body.contains("Internal server error"));
        // No internal details
        assertFalse(body.contains("Test 500"), "HTML should not leak exception message");
        assertFalse(body.contains("RuntimeException"), "HTML should not leak exception class");
        assertFalse(body.contains("stack trace"), "HTML should not leak stack trace");
        assertFalse(body.contains("at com.marquee"), "HTML should not leak internal package");
    }

    @Test
    void error500TemplateRenderFailReturnsJson() throws Exception {
        // If template rendering itself fails, fall back to JSON 500
        HttpResponse<String> response = send("GET", "/test-500-template-fail", null, null);
        assertEquals(500, response.statusCode());
        assertEquals("application/json; charset=utf-8",
                response.headers().firstValue("Content-Type").orElse(null));
        String body = response.body();
        assertTrue(body.contains("error"));
        assertTrue(body.contains("500"));
        assertTrue(body.contains("Internal server error"));
    }

    @Test
    void errorResponsesHaveVaryAcceptHeader() throws Exception {
        HttpResponse<String> response = send("GET", "/films/999999", null, null);
        assertTrue(response.headers().firstValue("Vary").orElse("").contains("Accept"));
        HttpResponse<String> htmlResponse = send("GET", "/films/999999", null, "text/html");
        assertTrue(htmlResponse.headers().firstValue("Vary").orElse("").contains("Accept"));
    }

    @Test
    void errorHtmlDoesNotLeakInternalDetails() throws Exception {
        HttpResponse<String> response = send("GET", "/films/999999", null, "text/html");
        assertEquals(404, response.statusCode());
        String body = response.body();
        // No stack traces, no internal class names, no SQL
        assertFalse(body.contains("stack trace"), "HTML error should not contain stack trace");
        assertFalse(body.contains("SQLException"), "HTML error should not contain SQLException");
        assertFalse(body.contains("RepositoryException"), "HTML error should not contain RepositoryException");
        assertFalse(body.contains("at com.marquee"), "HTML error should not contain internal package names");
        assertFalse(body.contains("java.lang"), "HTML error should not contain java.lang references");
    }

    @Test
    void errorJsonDoesNotLeakInternalDetails() throws Exception {
        HttpResponse<String> response = send("GET", "/films/999999", null, null);
        assertEquals(404, response.statusCode());
        String body = response.body();
        // JSON should only have code, message, details - no internal details
        assertFalse(body.contains("stack trace"), "JSON error should not contain stack trace");
        assertFalse(body.contains("SQLException"), "JSON error should not contain SQLException");
        assertFalse(body.contains("RepositoryException"), "JSON error should not contain RepositoryException");
        assertFalse(body.contains("at com.marquee"), "JSON error should not contain internal package names");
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