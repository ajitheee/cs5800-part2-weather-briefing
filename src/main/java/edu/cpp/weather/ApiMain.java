package edu.cpp.weather;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CountDownLatch;

public final class ApiMain {
    public static void main(String[] args) throws Exception {
        Map<String, String> env = System.getenv();
        int port = Integer.parseInt(env.getOrDefault("WEATHER_PORT", "8088"));
        try (var broker = new RabbitBroker(env.getOrDefault("AMQP_URL", "amqp://guest:guest@127.0.0.1:5672"));
             var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build()) {
            BriefingRepository repository = new BriefingRepository.InMemory();
            broker.consume(RabbitBroker.RESULTS, Briefing.Result.class, result -> {
                if (result.id() == null || result.status() == null || result.status() == Briefing.Status.QUEUED) {
                    throw new IllegalArgumentException("Invalid worker result");
                }
                repository.complete(result);
            });
            var service = new BriefingService(repository, job -> broker.publish(RabbitBroker.JOBS, job));
            var placeSearch = new OpenMeteoPlaceSearch(client,
                    URI.create("https://geocoding-api.open-meteo.com/v1/search"));
            var server = new BriefingHttp(service, placeSearch).start(port);
            Runtime.getRuntime().addShutdownHook(new Thread(() -> server.stop(0)));
            System.out.println("Weather Briefing API listening on http://127.0.0.1:" + server.getAddress().getPort());
            new CountDownLatch(1).await();
        }
    }
}
