package edu.cpp.weather;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.Strictness;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

record BriefingHttp(BriefingService service, PlaceSearch places) {
    private static final Gson JSON = new GsonBuilder().setStrictness(Strictness.STRICT).create();
    private static final String COLLECTION = "/api/briefings";

    HttpServer start(int port) throws IOException {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        server.createContext("/", this::handle);
        server.start();
        return server;
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            String path = exchange.getRequestURI().getPath();
            String method = exchange.getRequestMethod();
            if (path.equals("/")) {
                if (!method.equals("GET")) { methodNotAllowed(exchange, "GET"); return; }
                serveHome(exchange);
            } else if (path.equals("/health")) {
                if (!method.equals("GET")) { methodNotAllowed(exchange, "GET"); return; }
                send(exchange, 200, Map.of("status", "UP"));
            } else if (path.equals("/api/places")) {
                if (!method.equals("GET")) { methodNotAllowed(exchange, "GET"); return; }
                searchPlaces(exchange);
            } else if (path.equals(COLLECTION)) {
                if (!method.equals("POST")) { methodNotAllowed(exchange, "POST"); return; }
                create(exchange);
            } else if (path.startsWith(COLLECTION + "/")) {
                if (!method.equals("GET")) { methodNotAllowed(exchange, "GET"); return; }
                find(exchange, path.substring(COLLECTION.length() + 1));
            } else {
                error(exchange, 404, "Route not found.");
            }
        }
    }

    private void searchPlaces(HttpExchange exchange) throws IOException {
        String raw = exchange.getRequestURI().getRawQuery();
        String query = raw != null && raw.startsWith("q=")
                ? URLDecoder.decode(raw.substring(2), StandardCharsets.UTF_8).strip() : "";
        if (query.length() < 2 || query.length() > 100) {
            error(exchange, 400, "Enter a city, town, or postal code between 2 and 100 characters.");
            return;
        }
        java.util.List<PlaceSearch.Place> matches;
        try {
            matches = places.find(query);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            error(exchange, 503, "Place search is temporarily unavailable. Try again shortly.");
            return;
        } catch (IOException unavailable) {
            error(exchange, 503, "Place search is temporarily unavailable. Try again shortly.");
            return;
        }
        send(exchange, 200, matches);
    }

    private static void serveHome(HttpExchange exchange) throws IOException {
        try (var resource = BriefingHttp.class.getResourceAsStream("/index.html")) {
            if (resource == null) {
                error(exchange, 500, "Weather Briefing page is unavailable.");
                return;
            }
            byte[] body = resource.readAllBytes();
            exchange.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
        }
    }

    private void create(HttpExchange exchange) throws IOException {
        String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
        if (contentType == null || !contentType.split(";", 2)[0].trim().equalsIgnoreCase("application/json")) {
            error(exchange, 415, "Use application/json.");
            return;
        }
        byte[] body = exchange.getRequestBody().readNBytes(4097);
        if (body.length > 4096) { error(exchange, 413, "Request exceeds 4 KiB."); return; }
        Briefing.Result result;
        try {
            var request = JSON.fromJson(new String(body, StandardCharsets.UTF_8), Briefing.Request.class);
            result = service.submit(request);
        } catch (JsonParseException | IllegalArgumentException invalid) {
            error(exchange, 400, invalid instanceof JsonParseException ? "Invalid JSON request." : invalid.getMessage());
            return;
        } catch (IOException unavailable) {
            error(exchange, 503, "The message broker is temporarily unavailable.");
            return;
        }
        exchange.getResponseHeaders().set("Location", COLLECTION + "/" + result.id());
        send(exchange, 202, result);
    }

    private void find(HttpExchange exchange, String id) throws IOException {
        UUID uuid;
        try {
            uuid = UUID.fromString(id);
            if (!uuid.toString().equalsIgnoreCase(id)) throw new IllegalArgumentException();
        } catch (IllegalArgumentException invalid) {
            error(exchange, 404, "Briefing not found.");
            return;
        }
        var result = service.find(uuid);
        if (result.isPresent()) send(exchange, 200, result.get());
        else error(exchange, 404, "Briefing not found.");
    }

    private static void methodNotAllowed(HttpExchange exchange, String allowed) throws IOException {
        exchange.getResponseHeaders().set("Allow", allowed);
        error(exchange, 405, "Method not allowed.");
    }
    private static void error(HttpExchange exchange, int status, String message) throws IOException {
        send(exchange, status, Map.of("error", message));
    }
    private static void send(HttpExchange exchange, int status, Object payload) throws IOException {
        byte[] body = JSON.toJson(payload).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(status, exchange.getRequestMethod().equals("HEAD") ? -1 : body.length);
        if (!exchange.getRequestMethod().equals("HEAD")) exchange.getResponseBody().write(body);
    }
}
