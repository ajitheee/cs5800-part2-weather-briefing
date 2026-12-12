package edu.cpp.weather;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.google.gson.annotations.SerializedName;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;

record OpenMeteoPlaceSearch(HttpClient client, URI endpoint) implements PlaceSearch {
    private static final Gson JSON = new Gson();

    @Override
    public List<Place> find(String query) throws IOException, InterruptedException {
        URI uri = URI.create(endpoint + "?name=" + URLEncoder.encode(query, StandardCharsets.UTF_8)
                + "&count=8&language=en");
        var response = client.send(HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(5)).build(),
                HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) throw new IOException("Place provider returned " + response.statusCode());
        try {
            var payload = JSON.fromJson(response.body(), Payload.class);
            if (payload == null || payload.error()) throw new IOException("Invalid place response");
            if (payload.results() == null) return List.of();
            return Arrays.stream(payload.results()).filter(PlaceResult::valid)
                    .map(place -> new Place(place.name(), place.region(), place.country(),
                            place.latitude(), place.longitude())).toList();
        } catch (JsonParseException invalid) {
            throw new IOException("Invalid place response", invalid);
        }
    }

    private record Payload(boolean error, PlaceResult[] results) {}

    private record PlaceResult(String name, @SerializedName("admin1") String region, String country,
                               Double latitude, Double longitude) {
        boolean valid() {
            return name != null && !name.isBlank() && latitude != null && longitude != null
                    && Math.abs(latitude) <= 90 && Math.abs(longitude) <= 180;
        }
    }
}
