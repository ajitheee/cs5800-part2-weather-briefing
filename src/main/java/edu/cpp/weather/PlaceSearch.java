package edu.cpp.weather;

import java.io.IOException;
import java.util.List;

@FunctionalInterface
interface PlaceSearch {
    List<Place> find(String query) throws IOException, InterruptedException;

    record Place(String name, String region, String country, double latitude, double longitude) {}
}
