package edu.cpp.weather;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

interface BriefingRepository {
    void add(Briefing.Result result);
    void complete(Briefing.Result result);
    Optional<Briefing.Result> find(UUID id);
    void remove(UUID id);

    final class InMemory implements BriefingRepository {
        private final ConcurrentHashMap<UUID, Briefing.Result> entries = new ConcurrentHashMap<>();

        public void add(Briefing.Result result) { entries.put(result.id(), result); }

        public void complete(Briefing.Result result) {
            entries.computeIfPresent(result.id(), (id, old) ->
                    old.status() == Briefing.Status.QUEUED ? result : old);
        }

        public Optional<Briefing.Result> find(UUID id) { return Optional.ofNullable(entries.get(id)); }

        public void remove(UUID id) { entries.remove(id); }
    }
}
