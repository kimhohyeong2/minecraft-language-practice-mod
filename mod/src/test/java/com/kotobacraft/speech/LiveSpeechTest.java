package com.kotobacraft.speech;

import com.kotobacraft.core.config.KotobaConfig;
import com.kotobacraft.core.lexicon.ChallengePrompt;
import com.kotobacraft.core.lexicon.LexiconLoader;
import com.kotobacraft.core.lexicon.PromptBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "KOTOBA_LIVE_E2E", matches = "1")
class LiveSpeechTest {
    @Test
    void balancedPromptsRoundTripThroughLocalEngine() throws Exception {
        var entries = LexiconLoader.load(List.of()).lexicon();
        var apple = entries.get("minecraft:apple");
        var client = new SpeechClient(null);
        assertTrue(client.health().join().modelsReady);
        for (ChallengePrompt p : List.of(PromptBuilder.japanese(entries.get("minecraft:diamond"), false),
                PromptBuilder.japanese(apple, false), PromptBuilder.japanese(apple, true),
                PromptBuilder.english(apple, false), PromptBuilder.english(apple, true))) {
            byte[] wav = client.tts(p.language(), p.ttsText(), 175).join();
            var request = EvaluateRequest.of(p, Base64.getEncoder().encodeToString(wav), new KotobaConfig());
            var result = client.evaluate(request).join();
            System.out.printf("%s %s => %s (%s), pronunciation %.4f, pitch %.4f, %d ms%n", request.mode,
                    p.ttsText(), result.recognizedRaw, result.tier, result.pronunciationScore, result.pitchScore, result.latencyMs);
            assertTrue(result.passed, result.feedbackKo);
            assertEquals(1, result.pronunciationScore);
            assertEquals(24, result.f0CurveNormalized.size());
        }
    }
}
