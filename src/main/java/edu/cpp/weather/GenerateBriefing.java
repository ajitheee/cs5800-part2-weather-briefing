package edu.cpp.weather;

import java.io.IOException;

record GenerateBriefing(Briefing.Job job, WeatherSource source) {
    Briefing.Result execute() throws InterruptedException {
        try {
            Briefing.Weather weather = source.fetch(job.request());
            String advice = ActivityAdvice.forActivity(job.request().activity()).advise(weather);
            return Briefing.Result.ready(job.id(), weather, advice);
        } catch (IOException unavailable) {
            return Briefing.Result.failed(job.id(), "Weather data is temporarily unavailable.");
        }
    }
}
