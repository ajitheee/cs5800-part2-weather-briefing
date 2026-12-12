package edu.cpp.weather;

@FunctionalInterface
interface ActivityAdvice {
    String advise(Briefing.Weather weather);

    static ActivityAdvice forActivity(Briefing.Activity activity) {
        return switch (activity) {
            case WALKING -> weather -> weather.today().rainMm() > 0
                    ? "Rain or showers are forecast today. Consider a rain layer."
                    : "The forecast shows no rain or showers today.";
            case CYCLING -> weather -> weather.windKmh() >= 30
                    ? "Wind is at least 30 km/h. Consider a more sheltered route."
                    : "Wind is below 30 km/h in the current model data.";
        };
    }
}
