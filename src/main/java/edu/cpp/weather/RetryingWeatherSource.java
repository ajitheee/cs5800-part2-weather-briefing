package edu.cpp.weather;

import java.io.IOException;

record RetryingWeatherSource(WeatherSource delegate) implements WeatherSource {
    @Override
    public Briefing.Weather fetch(Briefing.Request request) throws IOException, InterruptedException {
        try {
            return delegate.fetch(request);
        } catch (IOException firstFailure) {
            Thread.sleep(250);
            return delegate.fetch(request);
        }
    }
}
