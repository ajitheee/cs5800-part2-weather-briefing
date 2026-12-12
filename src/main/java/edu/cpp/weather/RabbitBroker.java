package edu.cpp.weather;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.ConnectionFactory;
import com.rabbitmq.client.MessageProperties;
import com.rabbitmq.client.ShutdownSignalException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeoutException;

final class RabbitBroker implements AutoCloseable {
    static final String JOBS = "weather.briefing.jobs.v1";
    static final String RESULTS = "weather.briefing.results.v1";
    private static final Gson JSON = new Gson();

    private final Connection connection;
    private final Channel publisher;

    RabbitBroker(String uri) throws Exception {
        var factory = new ConnectionFactory();
        factory.setUri(uri);
        factory.setConnectionTimeout(3000);
        connection = factory.newConnection();
        try {
            publisher = connection.createChannel();
            publisher.queueDeclare(JOBS, true, false, false, null);
            publisher.queueDeclare(RESULTS, true, false, false, null);
            publisher.confirmSelect();
        } catch (Exception failure) {
            connection.abort();
            throw failure;
        }
    }

    synchronized void publish(String queue, Object value) throws IOException {
        try {
            publisher.basicPublish("", queue, MessageProperties.PERSISTENT_TEXT_PLAIN,
                    JSON.toJson(value).getBytes(StandardCharsets.UTF_8));
            publisher.waitForConfirmsOrDie(3000);
        } catch (ShutdownSignalException unavailable) {
            throw new IOException("Broker connection is unavailable", unavailable);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("Publishing interrupted", interrupted);
        } catch (TimeoutException timeout) {
            throw new IOException("Broker did not confirm publishing", timeout);
        }
    }

    <T> void consume(String queue, Class<T> type, Handler<T> handler) throws IOException {
        Channel channel = connection.createChannel();
        channel.basicQos(1);
        channel.basicConsume(queue, false, (tag, delivery) -> {
            long id = delivery.getEnvelope().getDeliveryTag();
            try {
                T message = JSON.fromJson(new String(delivery.getBody(), StandardCharsets.UTF_8), type);
                if (message == null) throw new IllegalArgumentException("Missing message");
                handler.handle(message);
                channel.basicAck(id, false);
            } catch (JsonParseException | IllegalArgumentException badMessage) {
                channel.basicReject(id, false);
            } catch (Exception transientFailure) {
                System.err.println("Delivery failed: " + transientFailure.getClass().getSimpleName());
                channel.basicNack(id, false, !delivery.getEnvelope().isRedeliver());
            }
        }, tag -> {});
    }

    @Override
    public void close() throws IOException { connection.close(); }

    @FunctionalInterface
    interface Handler<T> { void handle(T message) throws Exception; }
}
