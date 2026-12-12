package edu.cpp.weather;

import java.io.IOException;

@FunctionalInterface
interface WeatherSource {
    Briefing.Weather fetch(Briefing.Request request) throws IOException, InterruptedException;
}
