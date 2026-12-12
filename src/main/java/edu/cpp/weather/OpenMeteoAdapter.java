package edu.cpp.weather;

import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

record OpenMeteoAdapter(HttpClient client, URI endpoint) implements WeatherSource {
    @Override
    public Briefing.Weather fetch(Briefing.Request request) throws IOException, InterruptedException {
        URI uri = URI.create(endpoint + "?latitude=" + request.latitude()
                + "&longitude=" + request.longitude()
                + "&current=temperature_2m,wind_speed_10m,precipitation"
                + "&daily=temperature_2m_min,temperature_2m_max,rain_sum,showers_sum"
                + "&timezone=auto&forecast_days=1");
        var response = client.send(HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(8)).build(),
                HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IOException("Weather provider returned HTTP " + response.statusCode());
        }
        try {
            var forecast = JsonParser.parseString(response.body()).getAsJsonObject();
            var current = forecast.getAsJsonObject("current");
            var daily = forecast.getAsJsonObject("daily");
            var modelTimeUtc = LocalDateTime.parse(current.get("time").getAsString())
                    .atOffset(ZoneOffset.ofTotalSeconds(forecast.get("utc_offset_seconds").getAsInt()))
                    .withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();
            var today = new Briefing.DailyForecast(daily.getAsJsonArray("time").get(0).getAsString(),
                    forecast.get("timezone").getAsString(),
                    daily.getAsJsonArray("temperature_2m_min").get(0).getAsDouble(),
                    daily.getAsJsonArray("temperature_2m_max").get(0).getAsDouble(),
                    daily.getAsJsonArray("rain_sum").get(0).getAsDouble()
                            + daily.getAsJsonArray("showers_sum").get(0).getAsDouble());
            return new Briefing.Weather(current.get("temperature_2m").getAsDouble(),
                    current.get("wind_speed_10m").getAsDouble(), current.get("precipitation").getAsDouble(),
                    modelTimeUtc.toString(), current.get("interval").getAsInt(), today);
        } catch (RuntimeException invalidPayload) {
            throw new IOException("Weather provider returned an invalid forecast", invalidPayload);
        }
    }
}
