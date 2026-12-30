package com.marquee.handler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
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
 * Locks the current JSON behaviour of GET /films, GET /films/{filmId} and
 * GET /screenings: status, Content-Type and body, with no Accept header and
 * with wildcard Accept. Covers filters, pagination and error cases. These tests must keep
 * passing after content negotiation is added; JSON responses must remain
 * byte-for-byte unchanged when no Accept header or wildcard Accept is sent.
 */
class JsonLockTest {

    private static final String JSON_CONTENT_TYPE = "application/json; charset=utf-8";

    @TempDir
    Path tempDirectory;

    private HttpServer server;
    private DatabaseInitializer databaseInitializer;
    private HttpClient client;
    private URI baseUri;

    @BeforeEach
    void startApi() throws Exception {
        DatabaseManager databaseManager = new DatabaseManager(tempDirectory.resolve("json-lock-test.db"));
        databaseInitializer = new DatabaseInitializer(databaseManager);
        databaseInitializer.initialize();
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

        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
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
    void filmsListNoAcceptHeaderReturnsJson() throws Exception {
        databaseInitializer.seed();
        HttpResponse<String> response = send("GET", "/films", null, null);
        assertEquals(200, response.statusCode());
        assertEquals(JSON_CONTENT_TYPE, response.headers().firstValue("Content-Type").orElse(null));

        JsonObject body = JsonParser.parseString(response.body()).getAsJsonObject();
        assertEquals(1, body.get("page").getAsInt());
        assertEquals(10, body.get("per_page").getAsInt());
        assertEquals(15, body.get("total").getAsInt());
        JsonArray films = body.getAsJsonArray("films");
        assertEquals(10, films.size());
        // List items omit description
        assertFalse(films.get(0).getAsJsonObject().has("description"));
    }

    @Test
    void filmsListStarStarAcceptReturnsJson() throws Exception {
        databaseInitializer.seed();
        HttpResponse<String> response = send("GET", "/films", null, "*/*");
        assertEquals(200, response.statusCode());
        assertEquals(JSON_CONTENT_TYPE, response.headers().firstValue("Content-Type").orElse(null));

        JsonObject body = JsonParser.parseString(response.body()).getAsJsonObject();
        assertEquals(15, body.get("total").getAsInt());
    }

    @Test
    void filmsListWithPaginationReturnsJson() throws Exception {
        databaseInitializer.seed();
        HttpResponse<String> response = send("GET", "/films?page=2&per_page=5", null, null);
        assertEquals(200, response.statusCode());
        assertEquals(JSON_CONTENT_TYPE, response.headers().firstValue("Content-Type").orElse(null));

        JsonObject body = JsonParser.parseString(response.body()).getAsJsonObject();
        assertEquals(2, body.get("page").getAsInt());
        assertEquals(5, body.get("per_page").getAsInt());
        assertEquals(15, body.get("total").getAsInt());
        assertEquals(5, body.getAsJsonArray("films").size());
    }

    @Test
    void filmsListWithTitleFilterReturnsJson() throws Exception {
        databaseInitializer.seed();
        HttpResponse<String> response = send("GET", "/films?title=Invisible", null, null);
        assertEquals(200, response.statusCode());
        assertEquals(JSON_CONTENT_TYPE, response.headers().firstValue("Content-Type").orElse(null));

        JsonObject body = JsonParser.parseString(response.body()).getAsJsonObject();
        assertEquals(1, body.get("total").getAsInt());
        assertTrue(body.getAsJsonArray("films").get(0).getAsJsonObject().get("title").getAsString().contains("Invisible"));
    }

    @Test
    void filmsListWithYearFilterReturnsJson() throws Exception {
        databaseInitializer.seed();
        HttpResponse<String> response = send("GET", "/films?year=2023", null, null);
        assertEquals(200, response.statusCode());
        assertEquals(JSON_CONTENT_TYPE, response.headers().firstValue("Content-Type").orElse(null));

        JsonObject body = JsonParser.parseString(response.body()).getAsJsonObject();
        assertEquals(1, body.get("total").getAsInt());
        assertEquals(2023, body.getAsJsonArray("films").get(0).getAsJsonObject().get("year").getAsInt());
    }

    @Test
    void filmsListWithGenreFilterReturnsJson() throws Exception {
        databaseInitializer.seed();
        HttpResponse<String> response = send("GET", "/films?genre=Action", null, null);
        assertEquals(200, response.statusCode());
        assertEquals(JSON_CONTENT_TYPE, response.headers().firstValue("Content-Type").orElse(null));

        JsonObject body = JsonParser.parseString(response.body()).getAsJsonObject();
        assertTrue(body.get("total").getAsInt() > 0);
    }

    @Test
    void filmsListWithGenreIdFilterReturnsJson() throws Exception {
        databaseInitializer.seed();
        HttpResponse<String> response = send("GET", "/films?genre_id=1&page=1&per_page=1", null, null);
        assertEquals(200, response.statusCode());
        assertEquals(JSON_CONTENT_TYPE, response.headers().firstValue("Content-Type").orElse(null));

        JsonObject body = JsonParser.parseString(response.body()).getAsJsonObject();
        assertEquals(1, body.getAsJsonArray("films").size());
    }

    @Test
    void filmsListConflictingFiltersReturn400Json() throws Exception {
        databaseInitializer.seed();
        HttpResponse<String> response = send("GET", "/films?title=Invisible&year=2023", null, null);
        assertEquals(400, response.statusCode());
        assertEquals(JSON_CONTENT_TYPE, response.headers().firstValue("Content-Type").orElse(null));

        JsonObject body = JsonParser.parseString(response.body()).getAsJsonObject();
        assertTrue(body.has("error"));
        assertEquals(400, body.getAsJsonObject("error").get("code").getAsInt());
    }

    @Test
    void filmDetailNoAcceptHeaderReturnsJson() throws Exception {
        databaseInitializer.seed();
        HttpResponse<String> response = send("GET", "/films/1", null, null);
        assertEquals(200, response.statusCode());
        assertEquals(JSON_CONTENT_TYPE, response.headers().firstValue("Content-Type").orElse(null));

        JsonObject body = JsonParser.parseString(response.body()).getAsJsonObject();
        assertEquals(1, body.get("film_id").getAsInt());
        assertEquals("The Invisible Fight", body.get("title").getAsString());
        assertEquals(2023, body.get("year").getAsInt());
        // Detail includes description (not omitted like list view)
        assertTrue(body.has("description"));
        assertFalse(body.get("description").isJsonNull());
        // Detail includes genres
        assertTrue(body.has("genres"));
        assertTrue(body.getAsJsonArray("genres").size() > 0);
    }

    @Test
    void filmDetailStarStarAcceptReturnsJson() throws Exception {
        databaseInitializer.seed();
        HttpResponse<String> response = send("GET", "/films/1", null, "*/*");
        assertEquals(200, response.statusCode());
        assertEquals(JSON_CONTENT_TYPE, response.headers().firstValue("Content-Type").orElse(null));

        JsonObject body = JsonParser.parseString(response.body()).getAsJsonObject();
        assertEquals(1, body.get("film_id").getAsInt());
        assertEquals("The Invisible Fight", body.get("title").getAsString());
    }

    @Test
    void filmDetailMissingFilmReturns404Json() throws Exception {
        databaseInitializer.seed();
        HttpResponse<String> response = send("GET", "/films/999999", null, null);
        assertEquals(404, response.statusCode());
        assertEquals(JSON_CONTENT_TYPE, response.headers().firstValue("Content-Type").orElse(null));

        JsonObject body = JsonParser.parseString(response.body()).getAsJsonObject();
        assertTrue(body.has("error"));
        assertEquals(404, body.getAsJsonObject("error").get("code").getAsInt());
    }

    @Test
    void filmDetailStarStarAcceptMissingFilmReturns404Json() throws Exception {
        databaseInitializer.seed();
        HttpResponse<String> response = send("GET", "/films/999999", null, "*/*");
        assertEquals(404, response.statusCode());
        assertEquals(JSON_CONTENT_TYPE, response.headers().firstValue("Content-Type").orElse(null));

        JsonObject body = JsonParser.parseString(response.body()).getAsJsonObject();
        assertTrue(body.has("error"));
        assertEquals(404, body.getAsJsonObject("error").get("code").getAsInt());
    }

    @Test
    void screeningsListNoAcceptHeaderReturnsJson() throws Exception {
        databaseInitializer.seed();
        HttpResponse<String> response = send("GET", "/screenings", null, null);
        assertEquals(200, response.statusCode());
        assertEquals(JSON_CONTENT_TYPE, response.headers().firstValue("Content-Type").orElse(null));

        JsonObject body = JsonParser.parseString(response.body()).getAsJsonObject();
        assertEquals(1, body.get("page").getAsInt());
        assertEquals(10, body.get("per_page").getAsInt());
        assertEquals(15, body.get("total").getAsInt());
        assertEquals(10, body.getAsJsonArray("screenings").size());
    }

    @Test
    void screeningsListStarStarAcceptReturnsJson() throws Exception {
        databaseInitializer.seed();
        HttpResponse<String> response = send("GET", "/screenings", null, "*/*");
        assertEquals(200, response.statusCode());
        assertEquals(JSON_CONTENT_TYPE, response.headers().firstValue("Content-Type").orElse(null));

        JsonObject body = JsonParser.parseString(response.body()).getAsJsonObject();
        assertEquals(15, body.get("total").getAsInt());
    }

    @Test
    void screeningsListWithFilmIdFilterReturnsJson() throws Exception {
        databaseInitializer.seed();
        HttpResponse<String> response = send("GET", "/screenings?film_id=1", null, null);
        assertEquals(200, response.statusCode());
        assertEquals(JSON_CONTENT_TYPE, response.headers().firstValue("Content-Type").orElse(null));

        JsonObject body = JsonParser.parseString(response.body()).getAsJsonObject();
        assertEquals(1, body.get("total").getAsInt());
        assertEquals(1, body.getAsJsonArray("screenings").size());
    }

    @Test
    void screeningsListWithVenueFilterReturnsJson() throws Exception {
        databaseInitializer.seed();
        HttpResponse<String> response = send("GET", "/screenings?venue=Main%20Hall&page=1&per_page=2", null, null);
        assertEquals(200, response.statusCode());
        assertEquals(JSON_CONTENT_TYPE, response.headers().firstValue("Content-Type").orElse(null));

        JsonObject body = JsonParser.parseString(response.body()).getAsJsonObject();
        assertTrue(body.get("total").getAsInt() > 1);
        assertEquals(2, body.getAsJsonArray("screenings").size());
    }

    @Test
    void screeningsListWithDateFilterReturnsJson() throws Exception {
        databaseInitializer.seed();
        HttpResponse<String> response = send("GET", "/screenings?date=2025-10-03", null, null);
        assertEquals(200, response.statusCode());
        assertEquals(JSON_CONTENT_TYPE, response.headers().firstValue("Content-Type").orElse(null));

        JsonObject body = JsonParser.parseString(response.body()).getAsJsonObject();
        assertEquals(1, body.get("total").getAsInt());
        assertEquals(1, body.getAsJsonArray("screenings").size());
    }

    @Test
    void screeningsListConflictingFiltersReturn400Json() throws Exception {
        databaseInitializer.seed();
        HttpResponse<String> response = send("GET", "/screenings?date=2025-10-03&venue=Main%20Hall", null, null);
        assertEquals(400, response.statusCode());
        assertEquals(JSON_CONTENT_TYPE, response.headers().firstValue("Content-Type").orElse(null));

        JsonObject body = JsonParser.parseString(response.body()).getAsJsonObject();
        assertTrue(body.has("error"));
        assertEquals(400, body.getAsJsonObject("error").get("code").getAsInt());
    }

    @Test
    void screeningsListInvalidDateReturns400Json() throws Exception {
        databaseInitializer.seed();
        HttpResponse<String> response = send("GET", "/screenings?date=03-10-2025", null, null);
        assertEquals(400, response.statusCode());
        assertEquals(JSON_CONTENT_TYPE, response.headers().firstValue("Content-Type").orElse(null));

        JsonObject body = JsonParser.parseString(response.body()).getAsJsonObject();
        assertTrue(body.has("error"));
        assertEquals(400, body.getAsJsonObject("error").get("code").getAsInt());
    }

    @Test
    void emptyFilmsListReturnsJson() throws Exception {
        // No seed - empty catalogue
        HttpResponse<String> response = send("GET", "/films", null, null);
        assertEquals(200, response.statusCode());
        assertEquals(JSON_CONTENT_TYPE, response.headers().firstValue("Content-Type").orElse(null));

        JsonObject body = JsonParser.parseString(response.body()).getAsJsonObject();
        assertEquals(0, body.get("total").getAsInt());
        assertTrue(body.getAsJsonArray("films").isEmpty());
    }

    @Test
    void emptyScreeningsListReturnsJson() throws Exception {
        // No seed - empty catalogue
        HttpResponse<String> response = send("GET", "/screenings", null, null);
        assertEquals(200, response.statusCode());
        assertEquals(JSON_CONTENT_TYPE, response.headers().firstValue("Content-Type").orElse(null));

        JsonObject body = JsonParser.parseString(response.body()).getAsJsonObject();
        assertEquals(0, body.get("total").getAsInt());
        assertTrue(body.getAsJsonArray("screenings").isEmpty());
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
