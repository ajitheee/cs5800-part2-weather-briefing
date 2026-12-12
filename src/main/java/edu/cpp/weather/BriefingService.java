package edu.cpp.weather;

import java.io.IOException;
import java.util.Optional;
import java.util.UUID;

final class BriefingService {
    @FunctionalInterface
    interface Publisher {
        void publish(Briefing.Job job) throws IOException;
    }

    private final BriefingRepository repository;
    private final Publisher publisher;

    BriefingService(BriefingRepository repository, Publisher publisher) {
        this.repository = repository;
        this.publisher = publisher;
    }

    Briefing.Result submit(Briefing.Request request) throws IOException {
        if (request == null) throw new IllegalArgumentException("Provide a JSON request object.");
        request.validate();
        UUID id = UUID.randomUUID();
        Briefing.Result queued = Briefing.Result.queued(id);
        repository.add(queued);
        try {
            publisher.publish(new Briefing.Job(id, request));
        } catch (IOException failure) {
            repository.remove(id);
            throw failure;
        }
        return queued;
    }

    Optional<Briefing.Result> find(UUID id) { return repository.find(id); }
}
