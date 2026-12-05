package com.kotobacraft.speech;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.kotobacraft.core.config.KotobaConfig;
import com.kotobacraft.core.config.Strictness;
import com.kotobacraft.core.lexicon.ChallengePrompt;
import com.kotobacraft.core.lexicon.LexiconLoader;
import com.kotobacraft.core.lexicon.PromptBuilder;
import com.kotobacraft.core.srs.Tier;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class SpeechClientTest {
    // Response example copied from CONTRACTS.md §2.2
    static final String EVAL_RESPONSE = """
            {"passed": true, "tier": "perfect", "total_score": 0.91, "pronunciation_score": 0.94, "pitch_score": 0.86,
             "recognized_raw": "林檎", "recognized_kana": "りんご", "matched_target": "りんご",
             "mora_results": [
               {"mora": "り", "expected_pitch": "L", "measured_pitch": "L", "measured_semitone": -1.8, "ok": true},
               {"mora": "ん", "expected_pitch": "H", "measured_pitch": "H", "measured_semitone": 1.1, "ok": true},
               {"mora": "ご", "expected_pitch": "H", "measured_pitch": "H", "measured_semitone": 1.3, "ok": true}],
             "f0_curve_normalized": [-1.8, -1.2, 0.2, 1.0, 1.2, 1.3],
             "feedback_ko": "완벽해요! 'りんご'의 평판형(L-H-H) 억양까지 정확합니다.",
             "latency_ms": 142}""";
    static final String HEALTH = """
            {"ok": true, "version": "0.1.0", "asr_backend": "sherpa-onnx", "pitch_backend": "pyworld",
             "models_ready": true, "languages": ["ja", "en"]}""";

    private HttpServer server;
    private final AtomicReference<String> lastEvaluateBody = new AtomicReference<>();

    @BeforeEach
    void startMock() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/health", ex -> respond(ex, 200, "application/json", HEALTH.getBytes(StandardCharsets.UTF_8)));
        server.createContext("/evaluate", ex -> {
            lastEvaluateBody.set(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            respond(ex, 200, "application/json", EVAL_RESPONSE.getBytes(StandardCharsets.UTF_8));
        });
        server.createContext("/tts", ex -> respond(ex, 200, "audio/wav",
                com.kotobacraft.audio.WavCodec.encodePcm16(new byte[3200], 16000, 1)));
        server.createContext("/record/start", ex -> respond(ex, 200, "application/json", "{\"recording\": true}".getBytes()));
        server.createContext("/record/stop", ex -> respond(ex, 200, "application/json",
                ("{\"audio_wav_b64\": \"" + com.kotobacraft.audio.WavCodec.encodeBase64Wav(new byte[640], 16000) + "\", \"duration_ms\": 1240}").getBytes()));
        server.createContext("/broken", ex -> respond(ex, 500, "text/plain", "boom".getBytes()));
        server.start();
    }

    @AfterEach
    void stopMock() {
        server.stop(0);
    }

    private static void respond(com.sun.net.httpserver.HttpExchange ex, int code, String type, byte[] body) throws IOException {
        ex.getResponseHeaders().add("Content-Type", type);
        ex.sendResponseHeaders(code, body.length);
        ex.getResponseBody().write(body);
        ex.close();
    }

    private String base() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @Test
    void parsesContractEvaluateResponse() {
        EvaluateResponse r = SpeechClient.parseEvaluate(EVAL_RESPONSE);
        assertTrue(r.passed);
        assertEquals("perfect", r.tier);
        assertEquals(Tier.PERFECT, Tier.fromWire(r.tier, r.passed));
        assertEquals(0.94, r.pronunciationScore, 1e-9);
        assertEquals(0.86, r.pitchScore, 1e-9);
        assertEquals("りんご", r.recognizedKana);
        assertEquals(3, r.moraResults.size());
        assertEquals("ん", r.moraResults.get(1).mora);
        assertEquals("H", r.moraResults.get(1).measuredPitch);
        assertEquals(1.1, r.moraResults.get(1).measuredSemitone, 1e-9);
        assertEquals(6, r.f0CurveNormalized.size());
        assertEquals(142, r.latencyMs);
        assertTrue(r.feedbackKo.startsWith("완벽해요"));
    }

    @Test
    void parsesMinimalAndUnknownFields() {
        EvaluateResponse r = SpeechClient.parseEvaluate("{\"passed\": false, \"extra_field\": 1, \"mora_results\": null}");
        assertFalse(r.passed);
        assertEquals("fail", r.tier);
        assertNotNull(r.moraResults);
        assertEquals(Tier.FAIL, Tier.fromWire("perfect", false), "tier never contradicts passed");
        assertEquals(Tier.GOOD, Tier.fromWire(null, true));
        HealthResponse h = SpeechClient.parseHealth(HEALTH);
        assertTrue(h.ok && h.modelsReady);
        assertEquals("sherpa-onnx", h.asrBackend);
        assertEquals(List.of("ja", "en"), h.languages);
    }

    @Test
    void requestSerializesToContractKeys() {
        ChallengePrompt p = PromptBuilder.japanese(LexiconLoader.parse(com.kotobacraft.core.ConfigAndLexiconTest.CONTRACT_LEXICON).get(0), false);
        EvaluateRequest req = EvaluateRequest.of(p, "UklGRg==", new KotobaConfig());
        JsonObject o = JsonParser.parseString(SpeechClient.toJson(req)).getAsJsonObject();
        for (String k : List.of("audio_wav_b64", "language", "mode", "target_id", "expected_text", "expected_kana",
                "expected_morae", "accent_nucleus", "expected_contour", "accepted_aliases", "carrier_phrases",
                "strictness", "phoneme_threshold", "pitch_weight")) {
            assertTrue(o.has(k), "missing key " + k + " in " + o);
        }
        assertEquals("ja", o.get("language").getAsString());
        assertEquals("word", o.get("mode").getAsString());
        assertEquals("minecraft:apple", o.get("target_id").getAsString());
        assertEquals("りんご", o.get("expected_kana").getAsString());
        assertEquals(0, o.get("accent_nucleus").getAsInt());
        assertEquals("lenient", o.get("strictness").getAsString());
        assertEquals(Strictness.LENIENT.phonemeThreshold, o.get("phoneme_threshold").getAsDouble(), 1e-9);
        assertEquals(3, o.getAsJsonArray("expected_contour").size());
    }

    @Test
    void endToEndAgainstMockSidecar() throws Exception {
        SpeechClient c = new SpeechClient(base() + "/");
        HealthResponse h = c.health().get(5, TimeUnit.SECONDS);
        assertTrue(h.ok);
        assertTrue(c.isOnline());
        assertEquals("pyworld", c.lastHealth().pitchBackend);

        ChallengePrompt p = PromptBuilder.japanese(LexiconLoader.parse(com.kotobacraft.core.ConfigAndLexiconTest.CONTRACT_LEXICON).get(0), false);
        EvaluateResponse r = c.evaluate(EvaluateRequest.of(p, "UklGRg==", new KotobaConfig())).get(5, TimeUnit.SECONDS);
        assertEquals("perfect", r.tier);
        JsonObject sent = JsonParser.parseString(lastEvaluateBody.get()).getAsJsonObject();
        assertEquals("UklGRg==", sent.get("audio_wav_b64").getAsString());

        byte[] wav = c.tts("ja", "りんご", 175).get(5, TimeUnit.SECONDS);
        assertEquals(44 + 3200, wav.length);
        assertTrue(c.recordStart().get(5, TimeUnit.SECONDS));
        RecordStopResponse stop = c.recordStop().get(5, TimeUnit.SECONDS);
        assertEquals(1240, stop.durationMs);
        assertEquals(320, com.kotobacraft.audio.WavCodec.decode(java.util.Base64.getDecoder().decode(stop.audioWavB64)).samples().length);
    }

    @Test
    void httpErrorsSurfaceAsSpeechException() {
        server.removeContext("/evaluate");
        server.createContext("/evaluate", ex -> respond(ex, 500, "text/plain", "boom".getBytes()));
        SpeechClient c = new SpeechClient(base());
        ExecutionException e = assertThrows(ExecutionException.class, () -> c.evaluate(new EvaluateRequest()).get(5, TimeUnit.SECONDS));
        Throwable cause = SpeechClient.unwrap(e);
        assertInstanceOf(SpeechClient.SpeechException.class, cause);
        assertEquals(500, ((SpeechClient.SpeechException) cause).statusCode);
        assertTrue(cause.getMessage().contains("boom"));
    }

    @Test
    void offlineSidecarMarksStatusOffline() throws Exception {
        int port;
        try (ServerSocket s = new ServerSocket(0)) {
            port = s.getLocalPort();
        }
        SpeechClient c = new SpeechClient("http://127.0.0.1:" + port);
        assertThrows(ExecutionException.class, () -> c.health().get(5, TimeUnit.SECONDS));
        assertEquals(SpeechClient.Status.OFFLINE, c.status());
        assertEquals("speech sidecar not reachable", c.lastError());
    }

    @Test
    void sidecarLauncherIsGracefulWhenEngineMissing() {
        SidecarLauncher l = new SidecarLauncher();
        assertFalse(l.tryStart(java.nio.file.Path.of("/nonexistent/speech-engine"), List.of(".venv/bin/python", "-m", "x"), null));
        assertTrue(l.lastMessage().contains("not found"));
        assertFalse(l.isRunning());
    }

    @Test
    void sidecarCommandMatchesSpeechEngineLayout() {
        String root = System.getProperty("kotobacraft.projectRoot");
        org.junit.jupiter.api.Assumptions.assumeTrue(root != null);
        java.nio.file.Path engine = java.nio.file.Path.of(root, "speech-engine");
        org.junit.jupiter.api.Assumptions.assumeTrue(java.nio.file.Files.isDirectory(engine), "no speech-engine checkout");
        // Configured dir wins when valid; a bogus configured dir falls back to the default checkout.
        assertEquals(engine.toAbsolutePath().normalize(), SidecarLauncher.resolveWorkingDir(engine.toString(), "/nonexistent"));
        assertEquals(engine.toAbsolutePath().normalize(), SidecarLauncher.resolveWorkingDir("/nonexistent/x", engine.toString()));
        assertTrue(java.nio.file.Files.isRegularFile(engine.resolve(SidecarLauncher.SERVER_MODULE)));
        var config = new com.kotobacraft.core.config.KotobaConfig();
        List<String> cmd = SidecarLauncher.resolveCommand(engine, config.sidecarCommand);
        assertEquals(List.of("-m", "kotoba_speech.server"), cmd.subList(1, cmd.size()));
        if (java.nio.file.Files.exists(engine.resolve(".venv/bin/python")))
            assertEquals(engine.resolve(".venv/bin/python").toAbsolutePath().toString(), cmd.get(0));
        assertEquals("http://127.0.0.1:28765", config.sidecarUrl);
    }
}
