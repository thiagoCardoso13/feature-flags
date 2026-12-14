package com.thiago.flags;

import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.sql.DataSource;
import org.postgresql.PGConnection;
import org.postgresql.PGNotification;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Tells connected SDKs that an environment changed. It listens to PostgreSQL, so a change made
 * through one server instance reaches the clients of all of them.
 */
@Component
public class ChangeStream implements SmartLifecycle {
    private static final Logger LOG = LoggerFactory.getLogger(ChangeStream.class);

    private final DataSource dataSource;
    private final FlagStore store;
    private final ConcurrentHashMap<String, Set<SseEmitter>> subscribers = new ConcurrentHashMap<>();
    private final ExecutorService senders = Executors.newVirtualThreadPerTaskExecutor();
    private volatile Thread listener;

    ChangeStream(DataSource dataSource, FlagStore store) {
        this.dataSource = dataSource;
        this.store = store;
    }

    /** A new subscriber is told the current version at once, to catch up after a reconnect. */
    SseEmitter subscribe(String environment) {
        var emitter = new SseEmitter(0L);
        Set<SseEmitter> group = subscribers.computeIfAbsent(environment, e -> new CopyOnWriteArraySet<>());
        Runnable remove = () -> group.remove(emitter);
        emitter.onCompletion(remove);
        emitter.onTimeout(remove);
        emitter.onError(error -> remove.run());
        group.add(emitter);
        send(group, emitter, version(environment));
        return emitter;
    }

    int subscriberCount() {
        return subscribers.values().stream().mapToInt(Set::size).sum();
    }

    @Scheduled(fixedRate = 20_000)
    void heartbeat() {
        subscribers.values().forEach(group -> group.forEach(
                emitter -> send(group, emitter, SseEmitter.event().comment("keep-alive"))));
    }

    private void listen() {
        while (!Thread.currentThread().isInterrupted()) {
            try (Connection connection = dataSource.getConnection()) {
                try (Statement statement = connection.createStatement()) {
                    statement.execute("LISTEN " + FlagStore.CHANNEL);
                }
                // Anything committed while we were not listening is covered by this.
                List.copyOf(subscribers.keySet()).forEach(this::announce);
                PGConnection postgres = connection.unwrap(PGConnection.class);
                while (!Thread.currentThread().isInterrupted()) {
                    PGNotification[] notifications = postgres.getNotifications(500);
                    if (notifications != null) {
                        for (PGNotification notification : notifications) {
                            announce(notification.getParameter());
                        }
                    }
                }
                try (Statement statement = connection.createStatement()) {
                    statement.execute("UNLISTEN *");
                }
            } catch (SQLException e) {
                LOG.warn("Lost the database listener, reconnecting: {}", e.getMessage());
                try {
                    Thread.sleep(2_000);
                } catch (InterruptedException interrupted) {
                    return;
                }
            }
        }
    }

    private void announce(String environment) {
        Set<SseEmitter> group = subscribers.getOrDefault(environment, Set.of());
        if (!group.isEmpty()) {
            var event = version(environment);
            group.forEach(emitter -> send(group, emitter, event));
        }
    }

    private Set<SseEmitter.DataWithMediaType> version(String environment) {
        long version = store.environments().stream()
                .filter(e -> e.key().equals(environment))
                .mapToLong(FlagStore.Environment::version)
                .findFirst().orElse(0);
        return SseEmitter.event().name("version").data(version).build();
    }

    private void send(Set<SseEmitter> group, SseEmitter emitter, SseEmitter.SseEventBuilder event) {
        send(group, emitter, event.build());
    }

    private void send(Set<SseEmitter> group, SseEmitter emitter, Set<SseEmitter.DataWithMediaType> event) {
        senders.execute(() -> {
            try {
                emitter.send(event);
            } catch (IOException | IllegalStateException e) {
                group.remove(emitter);
            }
        });
    }

    @Override
    public void start() {
        listener = new Thread(this::listen, "flags-listen");
        listener.setDaemon(true);
        listener.start();
    }

    /** Runs before the web server waits for open requests, which streams would hold up. */
    @Override
    public void stop() {
        Thread thread = listener;
        listener = null;
        thread.interrupt();
        try {
            thread.join(2_000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        subscribers.values().forEach(group -> group.forEach(SseEmitter::complete));
        subscribers.clear();
    }

    @Override
    public boolean isRunning() {
        return listener != null;
    }

    @Override
    public int getPhase() {
        return Integer.MAX_VALUE;
    }
}
