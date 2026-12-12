package edu.cpp.weather;

import java.util.UUID;

final class Briefing {
    enum Activity { WALKING, CYCLING }
    enum Status { QUEUED, READY, FAILED }

    record Request(Double latitude, Double longitude, Activity activity) {
        void validate() {
            if (latitude == null || longitude == null || activity == null
                    || !Double.isFinite(latitude) || !Double.isFinite(longitude)
                    || Math.abs(latitude) > 90 || Math.abs(longitude) > 180) {
                throw new IllegalArgumentException("Provide valid latitude, longitude, and activity (WALKING or CYCLING).");
            }
        }
    }
    record Job(UUID id, Request request) {}
    record Weather(double temperatureC, double windKmh, double precipitationMm,
                   String modelTimeUtc, int precipitationIntervalSeconds, DailyForecast today) {}
    record DailyForecast(String date, String timezone, double lowC, double highC, double rainMm) {}
    record Result(UUID id, Status status, Weather weather, String advice, String error) {
        static Result queued(UUID id) { return new Result(id, Status.QUEUED, null, null, null); }
        static Result ready(UUID id, Weather weather, String advice) {
            return new Result(id, Status.READY, weather, advice, null);
        }
        static Result failed(UUID id, String error) {
            return new Result(id, Status.FAILED, null, null, error);
        }
    }
}
