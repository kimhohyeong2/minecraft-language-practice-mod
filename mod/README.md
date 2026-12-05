# KotobaCraft mod (Fabric, Minecraft 26.2 + 26.3)

One shared Java source tree (`src/`), built per Minecraft version with **Stonecutter 0.10.1** into two jars.

## Build

```sh
export JAVA_HOME=/path/to/java-25   # Java 25 (e.g. the runtime PrismLauncher downloaded)
./gradlew :26.2:build      # -> versions/26.2/build/libs/kotobacraft-0.1.0+mc26.2.jar
./gradlew :26.3:build      # -> versions/26.3/build/libs/kotobacraft-0.1.0+mc26.3.jar
./gradlew :26.3:runClient  # dev client (or :26.2:runClient / :26.x:runServer)
```

Use the wrapper (Gradle **9.8.2**), not system Gradle 9.5.1: Stonecutter 0.10.1 needs Gradle ≥ 9.7 and
Fabric Loom 1.19.7 (`net.fabricmc.fabric-loom`, the non-remapping plugin for unobfuscated MC) needs Gradle ≥ 9.8.

| | 26.2 | 26.3 |
|---|---|---|
| Fabric Loader | 0.19.3 | 0.19.5 |
| Fabric API | 0.161.1+26.2 | 0.169.0+26.3 |
| per-version props | `versions/26.2/gradle.properties` | `versions/26.3/gradle.properties` |

## Layout

- `com.kotobacraft.core.*` – pure Java (unit-tested): config, SRS mastery/cooldown math, player state, challenge queue,
  rewards/fever, lexicon loader + prompt builder.
- `com.kotobacraft.speech.*` – `SpeechClient` (java.net.http → sidecar `127.0.0.1:28765` per CONTRACTS.md), `SidecarLauncher`.
- `com.kotobacraft.audio.*` – `AudioRecorder` (javax.sound 16 kHz mono PCM16, 400 ms pre-roll, RMS VAD / PTT),
  `PitchTracker` (live F0), `WavCodec`, `TtsPlayer`, `MockEvaluator` (offline fallback).
- `com.kotobacraft.server.*` – trigger manager (inventory-diff pickup, hold/use refreshers), consequences, random events, JSON persistence (`<world>/kotobacraft/players/<uuid>.json`).
- `com.kotobacraft.network.KotobaPayloads` – S2C `challenge_start/challenge_end/state_sync`, C2S `challenge_result/client_settings`.
- `src/client/...` – HUD card, 言霊図鑑 (J), 言霊設定 (K), keys H/V/J/K, voice attempt state machine.
- Seed lexicon: `src/main/resources/assets/kotobacraft/data/lexicon_ja_en.json`; overlaid at runtime by
  `config/kotobacraft/lexicon_ja_en.json`, `externalLexiconPath` (default `../data/lexicon_ja_en.json`) and `-Dkotobacraft.lexicon=`.

## 26.2 vs 26.3 differences handled

- `InputConstants.Type.KEYSYM` (26.2) was renamed `KEYBOARD` (26.3) → use the type-less `KeyMapping(name, key, category)` ctor.
- Key codes differ (GLFW `KEY_H=72` vs SDL `KEY_H=11`) → always use `InputConstants.KEY_*` constants; each jar is compiled against its own version.
- Render backend package moved (`com.mojang.blaze3d` → `com.mojang.renderpearl`) → UI uses only `GuiGraphicsExtractor.fill/text/item`, no pipelines/textures.
- `Entity.hurtMarked` and `Player.drop(ItemStack, boolean)` are gone in 26.3 → use `needsSync` / `spawnAtLocation`.
- No Stonecutter `//? if` conditionals were required; the code uses the common API surface of both versions.
