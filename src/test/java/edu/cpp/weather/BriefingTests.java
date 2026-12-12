package edu.cpp.weather;

import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;

import static org.junit.jupiter.api.Assertions.*;

class BriefingTests {
    private static final Briefing.Request REQUEST = new Briefing.Request(34.05, -118.25, Briefing.Activity.CYCLING);
    private static final Briefing.DailyForecast RAINY_DAY =
            new Briefing.DailyForecast("2030-01-01", "America/Los_Angeles", 8.0, 21.0, 3.5);

    @Test
    void submitsPollsAndProcessesWeatherFromHttpProvider() throws Exception {
        var provider = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        provider.createContext("/forecast", exchange -> {
            try (exchange) {
                String query = exchange.getRequestURI().getQuery();
                if (!query.contains("latitude=34.05") || !query.contains("timezone=auto")
                        || !query.contains("daily=temperature_2m_min,temperature_2m_max,rain_sum,showers_sum")) {
                    exchange.sendResponseHeaders(400, -1);
                    return;
                }
                byte[] body = """
                        {"timezone":"America/Los_Angeles","utc_offset_seconds":-28800,
                        "current":{"temperature_2m":18.5,"wind_speed_10m":37,
                        "precipitation":0,"time":"2030-01-01T10:00","interval":900},
                        "daily":{"time":["2030-01-01"],"temperature_2m_min":[8],
                        "temperature_2m_max":[21],"rain_sum":[2.5],"showers_sum":[1]}}
                        """.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        provider.start();
        var jobs = new LinkedBlockingQueue<Briefing.Job>();
        var repository = new BriefingRepository.InMemory();
        var api = new BriefingHttp(new BriefingService(repository, jobs::add), query -> List.of()).start(0);
        try (var client = HttpClient.newHttpClient()) {
            var base = URI.create("http://127.0.0.1:" + api.getAddress().getPort());
            var created = request(client, base.resolve("/api/briefings"),
                    """
                    {"latitude":34.05,"longitude":-118.25,"activity":"CYCLING"}
                    """);
            assertEquals(202, created.statusCode());
            var location = base.resolve(created.headers().firstValue("Location").orElseThrow());
            assertTrue(request(client, location, null).body().contains("QUEUED"));
            var job = jobs.remove();
            var endpoint = URI.create("http://127.0.0.1:" + provider.getAddress().getPort() + "/forecast");
            var result = new GenerateBriefing(job, new OpenMeteoAdapter(client, endpoint)).execute();
            repository.complete(result);
            var ready = request(client, location, null);
            assertEquals(200, ready.statusCode());
            var json = JsonParser.parseString(ready.body()).getAsJsonObject();
            assertEquals("READY", json.get("status").getAsString());
            var weather = json.getAsJsonObject("weather");
            assertEquals(18.5, weather.get("temperatureC").getAsDouble());
            assertEquals("2030-01-01T18:00", weather.get("modelTimeUtc").getAsString());
            assertEquals(900, weather.get("precipitationIntervalSeconds").getAsInt());
            var today = weather.getAsJsonObject("today");
            assertEquals("2030-01-01", today.get("date").getAsString());
            assertEquals("America/Los_Angeles", today.get("timezone").getAsString());
            assertEquals(8.0, today.get("lowC").getAsDouble());
            assertEquals(21.0, today.get("highC").getAsDouble());
            assertEquals(3.5, today.get("rainMm").getAsDouble());
            assertTrue(json.get("advice").getAsString().contains("sheltered"));
            assertEquals(404, request(client, base.resolve("/api/briefings/" + UUID.randomUUID()), null).statusCode());
            assertEquals(400, request(client, base.resolve("/api/briefings"), "{oops}").statusCode());
        } finally {
            api.stop(0);
            provider.stop(0);
        }
    }

    @Test
    void reportsBrokerFailure() throws Exception {
        var api = new BriefingHttp(new BriefingService(new BriefingRepository.InMemory(), job -> {
            throw new IOException("Broker unavailable");
        }), query -> List.of()).start(0);
        try (var client = HttpClient.newHttpClient()) {
            var uri = URI.create("http://127.0.0.1:" + api.getAddress().getPort() + "/api/briefings");
            assertEquals(503, request(client, uri,
                    """
                    {"latitude":34.05,"longitude":-118.25,"activity":"WALKING"}
                    """).statusCode());
        } finally {
            api.stop(0);
        }
    }

    @Test
    void returnsDisambiguatedPlacesAndRejectsShortSearches() throws Exception {
        var provider = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        provider.createContext("/search", exchange -> {
            try (exchange) {
                int status = java.net.URLDecoder.decode(exchange.getRequestURI().getRawQuery(),
                        StandardCharsets.UTF_8).startsWith("name=San Jose&")
                        ? 200 : 503;
                byte[] body = """
                        {"results":[{"name":"San Jose","admin1":"California","country":"United States",
                        "latitude":37.34,"longitude":-121.89},
                        {"name":"San José","country":"Costa Rica","latitude":9.93,"longitude":-84.08}]}
                        """.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(status, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        provider.start();
        try (var client = HttpClient.newHttpClient()) {
            var endpoint = URI.create("http://127.0.0.1:" + provider.getAddress().getPort() + "/search");
            var service = new BriefingService(new BriefingRepository.InMemory(), job -> {});
            var api = new BriefingHttp(service, new OpenMeteoPlaceSearch(client, endpoint)).start(0);
            try {
                var url = "http://127.0.0.1:" + api.getAddress().getPort() + "/api/places?q=";
                var matches = request(client, URI.create(url + "San%20Jose"), null);
                assertEquals(200, matches.statusCode());
                var places = JsonParser.parseString(matches.body()).getAsJsonArray();
                assertEquals(2, places.size());
                assertEquals("California", places.get(0).getAsJsonObject().get("region").getAsString());
                assertEquals(-121.89, places.get(0).getAsJsonObject().get("longitude").getAsDouble());
                assertEquals("Costa Rica", places.get(1).getAsJsonObject().get("country").getAsString());
                assertEquals(400, request(client, URI.create(url + "X"), null).statusCode());
                assertEquals(503, request(client, URI.create(url + "Other"), null).statusCode());
            } finally {
                api.stop(0);
            }
        } finally {
            provider.stop(0);
        }
    }

    @Test
    void validatesCoordinates() {
        assertDoesNotThrow(REQUEST::validate);
        assertThrows(IllegalArgumentException.class,
                new Briefing.Request(91.0, 0.0, Briefing.Activity.WALKING)::validate);
        assertThrows(IllegalArgumentException.class,
                new Briefing.Request(null, 0.0, Briefing.Activity.WALKING)::validate);
    }

    @Test
    void keepsFirstTerminalResultOnRedelivery() {
        var repository = new BriefingRepository.InMemory();
        UUID id = UUID.randomUUID();
        repository.add(Briefing.Result.queued(id));
        var weather = new Briefing.Weather(20, 5, 0, "2030-01-01T10:00", 900, RAINY_DAY);
        var ready = Briefing.Result.ready(id, weather, "Dry");
        repository.complete(ready);
        repository.complete(Briefing.Result.failed(id, "Duplicate"));
        assertEquals(ready, repository.find(id).orElseThrow());
    }

    @Test
    void producesFailedBriefingWhenProviderCannotRespond() throws Exception {
        var command = new GenerateBriefing(new Briefing.Job(UUID.randomUUID(), REQUEST), ignored -> {
            throw new IOException("Upstream unavailable");
        });
        assertEquals(Briefing.Status.FAILED, command.execute().status());
    }

    @Test
    void choosesWalkingAdviceForForecastRainEvenWhenRecentlyDry() {
        var weather = new Briefing.Weather(18, 20, 0, "2030-01-01T10:00", 900, RAINY_DAY);
        assertTrue(ActivityAdvice.forActivity(Briefing.Activity.WALKING).advise(weather).contains("rain layer"));
    }

    private static HttpResponse<String> request(HttpClient client, URI uri, String json) throws Exception {
        var builder = HttpRequest.newBuilder(uri).timeout(java.time.Duration.ofSeconds(5));
        if (json != null) {
            builder.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(json));
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
}
