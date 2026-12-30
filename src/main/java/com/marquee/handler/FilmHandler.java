package com.marquee.handler;

import com.marquee.http.ApiException;
import com.marquee.http.ContentNegotiation;
import com.marquee.http.Json;
import com.marquee.http.Requests;
import com.marquee.http.Responses;
import com.marquee.http.Router;
import com.marquee.model.Film;
import com.marquee.model.Page;
import com.marquee.model.Screening;
import com.marquee.service.FilmService;
import com.marquee.service.ScreeningService;
import com.sun.net.httpserver.HttpExchange;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** HTTP endpoints for films; validation and decisions are delegated to FilmService. */
public final class FilmHandler {
    private static final int DEFAULT_PAGE = 1;
    private static final int DEFAULT_PER_PAGE = 10;

    private final FilmService filmService;
    private final ScreeningService screeningService;

    public FilmHandler(FilmService filmService, ScreeningService screeningService) {
        this.filmService = Objects.requireNonNull(filmService, "filmService");
        this.screeningService = Objects.requireNonNull(screeningService, "screeningService");
    }

    public void registerRoutes(Router router) {
        router.add("GET", "/films", this::listFilms);
        router.add("POST", "/films", this::createFilm);
        router.add("GET", "/films/{filmId}", this::getFilm);
        router.add("PUT", "/films/{filmId}", this::updateFilm);
        router.add("DELETE", "/films/{filmId}", this::deleteFilm);
        router.add("POST", "/films/{filmId}/genres", this::assignGenre);
        router.add("DELETE", "/films/{filmId}/genres/{genreId}", this::removeGenre);
    }

    private void listFilms(HttpExchange exchange, Map<String, String> ignored) throws IOException {
        Map<String, String> query = Requests.queryParameters(exchange);
        rejectUnknownParameters(query, List.of("page", "per_page", "genre", "genre_id", "year", "title"));
        int page = Requests.integer(query, "page", DEFAULT_PAGE);
        int perPage = Requests.integer(query, "per_page", DEFAULT_PER_PAGE);

        // Blank form fields must not count as filters (one filter at a time).
        Map<String, String> filters = new LinkedHashMap<>();
        for (String name : List.of("title", "year", "genre", "genre_id")) {
            String value = query.get(name);
            if (value != null && !value.isBlank()) {
                filters.put(name, value);
            }
        }
        if (filters.size() > 1) {
            throw new ApiException(400, "Use only one film filter at a time");
        }

        ContentNegotiation.Format format = ContentNegotiation.negotiate(exchange);

        Page<Film> result;
        String filterName = null;
        String filterValue = null;
        if (filters.containsKey("title")) {
            filterName = "title";
            filterValue = filters.get("title");
            result = filmService.getFilmsByTitle(filterValue, page, perPage);
        } else if (filters.containsKey("year")) {
            filterName = "year";
            filterValue = filters.get("year");
            result = filmService.getFilmsByYear(Requests.integer(filters, "year", 0), page, perPage);
        } else if (filters.containsKey("genre_id")) {
            filterName = "genre_id";
            filterValue = filters.get("genre_id");
            result = filmService.getFilmsByGenreId(
                    Requests.positiveLong(filters.get("genre_id"), "genre_id"), page, perPage);
        } else if (filters.containsKey("genre")) {
            filterName = "genre";
            filterValue = filters.get("genre");
            result = filmService.getFilmsByGenreName(filterValue, page, perPage);
        } else {
            result = filmService.getAllFilms(page, perPage);
        }

        Object model;
        if (format == ContentNegotiation.Format.HTML) {
            model = new LinkedHashMap<>();
            ((Map<String, Object>) model).put("films", result.items());
            ((Map<String, Object>) model).put("page", result.page());
            ((Map<String, Object>) model).put("perPage", result.perPage());
            ((Map<String, Object>) model).put("total", result.total());
            ((Map<String, Object>) model).put("totalPages", result.totalPages());
            ((Map<String, Object>) model).put("filterName", filterName);
            ((Map<String, Object>) model).put("filterValue", filterValue);
        } else {
            List<Film> listItems = result.items().stream().map(Film::withoutDescription).toList();
            Page<Film> listView = new Page<>(result.page(), result.perPage(), result.total(), listItems);
            model = listView.toResponse("films");
        }
        Responses.send(exchange, model, "films", format);
    }

    private void createFilm(HttpExchange exchange, Map<String, String> ignored) throws IOException {
        Responses.json(exchange, 201, filmService.createFilm(Json.readBody(exchange, Film.class)));
    }

    private void getFilm(HttpExchange exchange, Map<String, String> path) throws IOException {
        long filmId = pathId(path, "filmId");
        Film film = filmService.getFilmById(filmId);
        ContentNegotiation.Format format = ContentNegotiation.negotiate(exchange);

        Object model;
        if (format == ContentNegotiation.Format.HTML) {
            Map<String, String> query = Requests.queryParameters(exchange);
            int page = Requests.integer(query, "page", DEFAULT_PAGE);
            int perPage = Requests.integer(query, "per_page", DEFAULT_PER_PAGE);
            Page<Screening> screenings = screeningService.getScreeningsByFilmId(filmId, page, perPage);
            model = new LinkedHashMap<>();
            ((Map<String, Object>) model).put("film", film);
            ((Map<String, Object>) model).put("screenings", screenings);
        } else {
            model = film;
        }
        Responses.send(exchange, model, "film", format);
    }

    private void updateFilm(HttpExchange exchange, Map<String, String> path) throws IOException {
        long filmId = pathId(path, "filmId");
        Film request = Json.readBody(exchange, Film.class);
        Responses.json(exchange, 200, filmService.updateFilm(filmId, request));
    }

    private void deleteFilm(HttpExchange exchange, Map<String, String> path) throws IOException {
        long filmId = pathId(path, "filmId");
        if (!filmService.deleteFilm(filmId)) {
            Responses.error(exchange, 404, "Film " + filmId + " not found", List.of());
            return;
        }
        Responses.noContent(exchange);
    }

    private void assignGenre(HttpExchange exchange, Map<String, String> path) throws IOException {
        long filmId = pathId(path, "filmId");
        GenreAssignmentRequest request = Json.readBody(exchange, GenreAssignmentRequest.class);
        if (request.genreId() == null || request.genreId() <= 0) {
            throw new ApiException(400, "genre_id must be a positive integer");
        }
        long genreId = request.genreId();
        if (!filmService.assignGenreToFilm(filmId, genreId)) {
            Responses.error(exchange, 409, "Genre is already assigned to this film", List.of());
            return;
        }
        Responses.json(exchange, 201, Map.of("film_id", filmId, "genre_id", genreId));
    }

    private void removeGenre(HttpExchange exchange, Map<String, String> path) throws IOException {
        long filmId = pathId(path, "filmId");
        long genreId = pathId(path, "genreId");
        // DELETE is idempotent: an absent association is already in the requested state.
        filmService.removeGenreFromFilm(filmId, genreId);
        Responses.noContent(exchange);
    }

    private static int countPresent(Map<String, String> query, String... names) {
        int count = 0;
        for (String name : names) {
            if (query.containsKey(name)) {
                count++;
            }
        }
        return count;
    }

    private static long pathId(Map<String, String> path, String name) {
        return Requests.positiveLong(path.get(name), name);
    }

    private static void rejectUnknownParameters(Map<String, String> query, List<String> accepted) {
        query.keySet().stream().filter(name -> !accepted.contains(name)).findFirst().ifPresent(name -> {
            throw new ApiException(400, "Unsupported query parameter: " + name);
        });
    }
}
