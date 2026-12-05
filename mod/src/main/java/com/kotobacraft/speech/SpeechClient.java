package com.kotobacraft.speech;

import com.google.gson.JsonObject;
import com.kotobacraft.core.Json;

import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * Async HTTP client for the local speech sidecar ({@code http://127.0.0.1:28765}, CONTRACTS.md §2).
 * Pure Java ({@code java.net.http}) – no Minecraft classes – so it is unit-testable against a JDK HttpServer.
 */
public final class SpeechClient {
    public enum Status { UNKNOWN, ONLINE, OFFLINE, STARTING }

    public static final class SpeechException extends RuntimeException {
        public final int statusCode;

        public SpeechException(String message, int statusCode) {
            super(message);
            this.statusCode = statusCode;
        }
    }

    private final HttpClient http;
    private volatile URI base;
    private volatile Status status = Status.UNKNOWN;
    private volatile HealthResponse lastHealth;
    private volatile String lastError = "";
    private volatile long lastCheckMs;

    public SpeechClient(String baseUrl) {
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(1500))
                .version(HttpClient.Version.HTTP_1_1)
                .build();
        setBaseUrl(baseUrl);
    }

    public void setBaseUrl(String baseUrl) {
        String b = baseUrl == null || baseUrl.isBlank() ? "http://127.0.0.1:28765" : baseUrl.trim();
        if (b.endsWith("/")) b = b.substring(0, b.length() - 1);
        this.base = URI.create(b);
    }

    public URI baseUri() { return base; }
    public Status status() { return status; }
    public boolean isOnline() { return status == Status.ONLINE; }
    public HealthResponse lastHealth() { return lastHealth; }
    public String lastError() { return lastError; }
    public long lastCheckMs() { return lastCheckMs; }
    public void markStarting() { status = Status.STARTING; }
    public void markOffline() { status = Status.OFFLINE; }

    // ---------------------------------------------------------------- endpoints

    public CompletableFuture<HealthResponse> health() {
        HttpRequest req = HttpRequest.newBuilder(base.resolve("/health")).timeout(Duration.ofMillis(2000)).GET().build();
        return http.sendAsync(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenApply(r -> parseHealth(requireOk(r).body()))
                .whenComplete((h, err) -> {
                    lastCheckMs = System.currentTimeMillis();
                    if (err == null && h != null && h.ok) {
                        status = Status.ONLINE;
                        lastHealth = h;
                        lastError = "";
                    } else {
                        if (status != Status.STARTING) status = Status.OFFLINE;
                        lastError = err != null ? describe(err) : "health ok=false";
                    }
                });
    }

    public CompletableFuture<EvaluateResponse> evaluate(EvaluateRequest request) {
        long t0 = System.nanoTime();
        HttpRequest req = HttpRequest.newBuilder(base.resolve("/evaluate"))
                .timeout(Duration.ofSeconds(20))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(toJson(request), StandardCharsets.UTF_8))
                .build();
        return http.sendAsync(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenApply(r -> {
                    EvaluateResponse e = parseEvaluate(requireOk(r).body());
                    if (e.latencyMs <= 0) e.latencyMs = (System.nanoTime() - t0) / 1_000_000L;
                    status = Status.ONLINE;
                    return e;
                })
                .whenComplete((e, err) -> { if (err != null) markFailure(err); });
    }

    /** POST /readings: kana, morae and accent for Japanese names (auto-generated lessons). */
    public CompletableFuture<com.google.gson.JsonArray> readings(java.util.List<String> texts) {
        JsonObject body = new JsonObject();
        com.google.gson.JsonArray arr = new com.google.gson.JsonArray();
        texts.forEach(arr::add);
        body.add("texts", arr);
        HttpRequest req = HttpRequest.newBuilder(base.resolve("/readings"))
                .timeout(Duration.ofSeconds(60))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(Json.COMPACT.toJson(body), StandardCharsets.UTF_8))
                .build();
        return http.sendAsync(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenApply(r -> {
                    if (r.statusCode() / 100 != 2) throw new SpeechException("HTTP " + r.statusCode() + " from /readings", r.statusCode());
                    return com.google.gson.JsonParser.parseString(r.body()).getAsJsonObject().getAsJsonArray("readings");
                });
    }

    /** Returns WAV bytes. */
    public CompletableFuture<byte[]> tts(String language, String text, int rate) {
        JsonObject body = new JsonObject();
        body.addProperty("language", language);
        body.addProperty("text", text);
        body.addProperty("rate", rate);
        HttpRequest req = HttpRequest.newBuilder(base.resolve("/tts"))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(Json.COMPACT.toJson(body), StandardCharsets.UTF_8))
                .build();
        return http.sendAsync(req, HttpResponse.BodyHandlers.ofByteArray())
                .thenApply(r -> {
                    if (r.statusCode() / 100 != 2) throw new SpeechException("HTTP " + r.statusCode() + " from /tts", r.statusCode());
                    byte[] b = r.body();
                    if (b == null || b.length < 44) throw new SpeechException("empty WAV from /tts", r.statusCode());
                    return b;
                })
                .whenComplete((b, err) -> { if (err != null) markFailure(err); });
    }

    public CompletableFuture<Boolean> recordStart() {
        HttpRequest req = HttpRequest.newBuilder(base.resolve("/record/start"))
                .timeout(Duration.ofSeconds(3))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{}"))
                .build();
        return http.sendAsync(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenApply(r -> {
                    JsonObject o = Json.COMPACT.fromJson(requireOk(r).body(), JsonObject.class);
                    return o != null && o.has("recording") && o.get("recording").getAsBoolean();
                })
                .whenComplete((b, err) -> { if (err != null) markFailure(err); });
    }

    public CompletableFuture<RecordStopResponse> recordStop() {
        HttpRequest req = HttpRequest.newBuilder(base.resolve("/record/stop"))
                .timeout(Duration.ofSeconds(5))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{}"))
                .build();
        return http.sendAsync(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenApply(r -> parseRecordStop(requireOk(r).body()))
                .whenComplete((b, err) -> { if (err != null) markFailure(err); });
    }

    // ---------------------------------------------------------------- parsing (static for tests)

    public static String toJson(EvaluateRequest r) {
        return Json.SNAKE.toJson(r);
    }

    public static HealthResponse parseHealth(String body) {
        HealthResponse h = Json.SNAKE.fromJson(body, HealthResponse.class);
        if (h == null) throw new SpeechException("empty /health body", 200);
        if (h.languages == null) h.languages = new java.util.ArrayList<>();
        return h;
    }

    public static EvaluateResponse parseEvaluate(String body) {
        EvaluateResponse e = Json.SNAKE.fromJson(body, EvaluateResponse.class);
        if (e == null) throw new SpeechException("empty /evaluate body", 200);
        return e.normalize();
    }

    public static RecordStopResponse parseRecordStop(String body) {
        RecordStopResponse r = Json.SNAKE.fromJson(body, RecordStopResponse.class);
        if (r == null || r.audioWavB64 == null || r.audioWavB64.isEmpty()) throw new SpeechException("no audio in /record/stop", 200);
        return r;
    }

    // ---------------------------------------------------------------- helpers

    private static HttpResponse<String> requireOk(HttpResponse<String> r) {
        if (r.statusCode() / 100 != 2) {
            String body = r.body() == null ? "" : r.body();
            if (body.length() > 200) body = body.substring(0, 200);
            throw new SpeechException("HTTP " + r.statusCode() + " " + r.uri().getPath() + ": " + body, r.statusCode());
        }
        return r;
    }

    private void markFailure(Throwable err) {
        Throwable c = unwrap(err);
        lastError = describe(c);
        if (c instanceof ConnectException || c instanceof java.net.http.HttpConnectTimeoutException) {
            if (status != Status.STARTING) status = Status.OFFLINE;
        }
    }

    public static Throwable unwrap(Throwable t) {
        while ((t instanceof CompletionException || t instanceof java.util.concurrent.ExecutionException) && t.getCause() != null) t = t.getCause();
        return t;
    }

    public static String describe(Throwable t) {
        Throwable c = unwrap(t);
        if (c instanceof ConnectException) return "speech sidecar not reachable";
        String m = c.getMessage();
        return c.getClass().getSimpleName() + (m == null ? "" : ": " + m);
    }
}
