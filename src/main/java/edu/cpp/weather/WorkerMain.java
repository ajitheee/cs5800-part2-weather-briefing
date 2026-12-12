package edu.cpp.weather;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;

public final class WorkerMain {
    public static void main(String[] args) throws Exception {
        String uri = System.getenv().getOrDefault("AMQP_URL", "amqp://guest:guest@127.0.0.1:5672");
        URI endpoint = URI.create(System.getenv().getOrDefault("WEATHER_API_URL",
                "https://api.open-meteo.com/v1/forecast"));
        try (var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();
             var broker = new RabbitBroker(uri)) {
            WeatherSource source = new RetryingWeatherSource(new OpenMeteoAdapter(http, endpoint));
            broker.consume(RabbitBroker.JOBS, Briefing.Job.class, job -> {
                if (job.id() == null || job.request() == null) throw new IllegalArgumentException("Invalid job");
                job.request().validate();
                broker.publish(RabbitBroker.RESULTS, new GenerateBriefing(job, source).execute());
            });
            System.out.println("Weather Briefing worker ready.");
            new CountDownLatch(1).await();
        }
    }
}
