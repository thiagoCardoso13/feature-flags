package com.thiago.flags.sdk;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * Keeps a copy of an environment's flags and evaluates them in memory. Evaluating never does I/O.
 *
 * <p>Changes arrive over server-sent events; polling covers the times the stream is down. If the
 * server cannot be reached, the last ruleset received keeps being used, and before the first one
 * arrives every flag returns the fallback given by the caller.
 */
public final class FlagsClient implements AutoCloseable {
    private static final System.Logger LOG = System.getLogger(FlagsClient.class.getName());
    private static final ObjectMapper JSON = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private final URI baseUrl;
    private final String sdkKey;
    private final Duration pollInterval;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final ScheduledExecutorService poller = Executors.newSingleThreadScheduledExecutor(r -> daemon(r, "flags-poll"));
    private final Thread streamThread;

    private volatile Ruleset ruleset;
    private volatile String etag;
    private volatile boolean closed;
    private volatile Stream<String> openStream;

    private FlagsClient(Builder builder) {
        this.baseUrl = URI.create(builder.url.endsWith("/") ? builder.url : builder.url + "/");
        this.sdkKey = builder.sdkKey;
        this.pollInterval = builder.pollInterval;
        refresh();
        long millis = pollInterval.toMillis();
        poller.scheduleWithFixedDelay(this::refresh, millis, millis, TimeUnit.MILLISECONDS);
        streamThread = builder.streaming ? daemon(this::listen, "flags-stream") : null;
        if (streamThread != null) {
            streamThread.start();
        }
    }

    public static Builder builder(String url, String sdkKey) {
        return new Builder(url, sdkKey);
    }

    public boolean isEnabled(String flagKey, User user, boolean fallback) {
        Evaluation evaluation = evaluate(flagKey, user);
        return evaluation.reason() == Evaluation.Reason.NOT_FOUND ? fallback : evaluation.value();
    }

    public Evaluation evaluate(String flagKey, User user) {
        Ruleset current = ruleset;
        Flag flag = current == null ? null : current.flags().get(flagKey);
        return flag == null
                ? new Evaluation(false, Evaluation.Reason.NOT_FOUND, null, null)
                : Evaluator.evaluate(flag, user);
    }

    /** True once a ruleset has been received. */
    public boolean isReady() {
        return ruleset != null;
    }

    /** Version of the ruleset in use, or -1 before the first one. */
    public long version() {
        Ruleset current = ruleset;
        return current == null ? -1 : current.version();
    }

    /** Fetches the ruleset now. Failures are logged and the current one is kept. */
    public synchronized void refresh() {
        if (closed) {
            return;
        }
        try {
            HttpRequest.Builder request = request("sdk/ruleset").timeout(Duration.ofSeconds(10));
            if (etag != null) {
                request.header("If-None-Match", etag);
            }
            HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 200) {
                ruleset = JSON.readValue(response.body(), Ruleset.class);
                etag = response.headers().firstValue("ETag").orElse(null);
            } else if (response.statusCode() != 304) {
                LOG.log(System.Logger.Level.WARNING, "Ruleset request returned {0}", response.statusCode());
            }
        } catch (IOException | RuntimeException e) {
            LOG.log(System.Logger.Level.WARNING, "Could not fetch the ruleset: {0}", e.toString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void listen() {
        long backoff = 500;
        while (!closed) {
            try {
                HttpResponse<Stream<String>> response =
                        http.send(request("sdk/stream").build(), HttpResponse.BodyHandlers.ofLines());
                try (Stream<String> lines = response.body()) {
                    openStream = lines;
                    if (response.statusCode() == 200) {
                        backoff = 500;
                        // The server sends the current version on connect, which covers any change
                        // made while the stream was down.
                        lines.filter(line -> line.startsWith("data:")).forEach(this::onVersion);
                    }
                }
            } catch (InterruptedException e) {
                return;
            } catch (IOException | RuntimeException e) {
                LOG.log(System.Logger.Level.DEBUG, "Stream interrupted: {0}", e.toString());
            }
            try {
                Thread.sleep(backoff);
            } catch (InterruptedException e) {
                return;
            }
            backoff = Math.min(backoff * 2, 30_000);
        }
    }

    private void onVersion(String line) {
        try {
            if (Long.parseLong(line.substring("data:".length()).trim()) != version()) {
                refresh();
            }
        } catch (NumberFormatException e) {
            LOG.log(System.Logger.Level.DEBUG, "Ignoring event {0}", line);
        }
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(baseUrl.resolve(path)).header("Authorization", "Bearer " + sdkKey);
    }

    @Override
    public void close() {
        closed = true;
        poller.shutdownNow();
        if (streamThread != null) {
            streamThread.interrupt();
        }
        Stream<String> stream = openStream;
        if (stream != null) {
            stream.close();
        }
    }

    private static Thread daemon(Runnable task, String name) {
        Thread thread = new Thread(task, name);
        thread.setDaemon(true);
        return thread;
    }

    public static final class Builder {
        private final String url;
        private final String sdkKey;
        private Duration pollInterval = Duration.ofSeconds(30);
        private boolean streaming = true;

        private Builder(String url, String sdkKey) {
            this.url = url;
            this.sdkKey = sdkKey;
        }

        public Builder pollInterval(Duration interval) {
            this.pollInterval = interval;
            return this;
        }

        /** Set to false to rely on polling alone. */
        public Builder streaming(boolean enabled) {
            this.streaming = enabled;
            return this;
        }

        /** Makes a first fetch before returning. It does not fail if the server is down. */
        public FlagsClient build() {
            return new FlagsClient(this);
        }
    }
}
