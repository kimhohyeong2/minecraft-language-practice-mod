package com.kotobacraft.network;

import com.kotobacraft.KotobaCraft;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import io.netty.buffer.ByteBuf;

/** All KotobaCraft play-phase payloads (S2C = server to client, C2S = client to server). */
public final class KotobaPayloads {
    private KotobaPayloads() {}

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> typeOf(String path) {
        return new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(KotobaCraft.MOD_ID, path));
    }

    /** S2C: a challenge became active for this player. */
    public record ChallengeStart(long id, String kind, String targetId, String itemId, int count, int timeLimitMs, int level)
            implements CustomPacketPayload {
        public static final Type<ChallengeStart> TYPE = typeOf("challenge_start");
        public static final StreamCodec<ByteBuf, ChallengeStart> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_LONG, ChallengeStart::id,
                ByteBufCodecs.STRING_UTF8, ChallengeStart::kind,
                ByteBufCodecs.STRING_UTF8, ChallengeStart::targetId,
                ByteBufCodecs.STRING_UTF8, ChallengeStart::itemId,
                ByteBufCodecs.VAR_INT, ChallengeStart::count,
                ByteBufCodecs.VAR_INT, ChallengeStart::timeLimitMs,
                ByteBufCodecs.VAR_INT, ChallengeStart::level,
                ChallengeStart::new);

        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** S2C: the active challenge resolved. */
    public record ChallengeEnd(long id, String tier, int combo, int xpGained, int feverLevel, int shields, boolean itemLost,
                               boolean shieldUsed, String message) implements CustomPacketPayload {
        public static final Type<ChallengeEnd> TYPE = typeOf("challenge_end");
        public static final StreamCodec<ByteBuf, ChallengeEnd> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_LONG, ChallengeEnd::id,
                ByteBufCodecs.STRING_UTF8, ChallengeEnd::tier,
                ByteBufCodecs.VAR_INT, ChallengeEnd::combo,
                ByteBufCodecs.VAR_INT, ChallengeEnd::xpGained,
                ByteBufCodecs.VAR_INT, ChallengeEnd::feverLevel,
                ByteBufCodecs.VAR_INT, ChallengeEnd::shields,
                ByteBufCodecs.BOOL, ChallengeEnd::itemLost,
                ByteBufCodecs.BOOL, ChallengeEnd::shieldUsed,
                ByteBufCodecs.STRING_UTF8, ChallengeEnd::message,
                ChallengeEnd::new);

        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** S2C: full player learning state (JSON of {@code PlayerKotobaState}). */
    public record StateSync(String json) implements CustomPacketPayload {
        public static final Type<StateSync> TYPE = typeOf("state_sync");
        public static final StreamCodec<ByteBuf, StateSync> CODEC =
                ByteBufCodecs.stringUtf8(1 << 20).map(StateSync::new, StateSync::json);

        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** C2S: graded result for the active challenge (graded client-side by the local speech sidecar). */
    public record ChallengeResult(long id, String tier, float total, float pronunciation, float pitch, boolean phrase, String shown)
            implements CustomPacketPayload {
        public static final Type<ChallengeResult> TYPE = typeOf("challenge_result");
        public static final StreamCodec<ByteBuf, ChallengeResult> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_LONG, ChallengeResult::id,
                ByteBufCodecs.STRING_UTF8, ChallengeResult::tier,
                ByteBufCodecs.FLOAT, ChallengeResult::total,
                ByteBufCodecs.FLOAT, ChallengeResult::pronunciation,
                ByteBufCodecs.FLOAT, ChallengeResult::pitch,
                ByteBufCodecs.BOOL, ChallengeResult::phrase,
                ByteBufCodecs.STRING_UTF8, ChallengeResult::shown,
                ChallengeResult::new);

        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** C2S: gameplay-relevant client settings (JSON of {@code KotobaConfig}). */
    public record ClientSettings(String json) implements CustomPacketPayload {
        public static final Type<ClientSettings> TYPE = typeOf("client_settings");
        public static final StreamCodec<ByteBuf, ClientSettings> CODEC =
                ByteBufCodecs.stringUtf8(16_000).map(ClientSettings::new, ClientSettings::json);

        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** S2C: whether KotobaCraft is on in this world, and whether this player may switch it. */
    public record WorldStatus(boolean enabled, boolean canToggle) implements CustomPacketPayload {
        public static final Type<WorldStatus> TYPE = typeOf("world_status");
        public static final StreamCodec<ByteBuf, WorldStatus> CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, WorldStatus::enabled,
                ByteBufCodecs.BOOL, WorldStatus::canToggle,
                WorldStatus::new);

        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** C2S: switch KotobaCraft on/off for this world (singleplayer owner or operator only). */
    public record SetWorldEnabled(boolean enabled) implements CustomPacketPayload {
        public static final Type<SetWorldEnabled> TYPE = typeOf("set_world_enabled");
        public static final StreamCodec<ByteBuf, SetWorldEnabled> CODEC =
                ByteBufCodecs.BOOL.map(SetWorldEnabled::new, SetWorldEnabled::enabled);

        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public static void register() {
        PayloadTypeRegistry.clientboundPlay().register(WorldStatus.TYPE, WorldStatus.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(SetWorldEnabled.TYPE, SetWorldEnabled.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(ChallengeStart.TYPE, ChallengeStart.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(ChallengeEnd.TYPE, ChallengeEnd.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(StateSync.TYPE, StateSync.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(ChallengeResult.TYPE, ChallengeResult.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(ClientSettings.TYPE, ClientSettings.CODEC);
    }
}
