package com.kotobacraft.server.companion;

import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;
import java.util.UUID;

/**
 * ユキ — a human companion (player model on the client) that walks/swims after its owner.
 * Invulnerable, never despawns, never targeted by mobs, picks nothing up, opens no doors, tramples no farmland.
 * Owner UUID is saved with the entity; {@link CompanionManager} discards stray duplicates.
 */
public class CompanionEntity extends PathfinderMob {
    public static final String NAME = "ユキ";
    static final double TELEPORT_DIST = 20.0;
    static final double FOLLOW_START = 6.0;
    static final double FOLLOW_STOP = 3.0;

    private UUID owner;
    private Vec3 stuckCheckPos = Vec3.ZERO;
    private int stuckTicks;

    public CompanionEntity(EntityType<? extends CompanionEntity> type, Level level) {
        super(type, level);
        setPersistenceRequired();
        setCanPickUpLoot(false);
        setCustomName(Component.literal(NAME));
        setCustomNameVisible(true);
        for (EquipmentSlot slot : EquipmentSlot.values()) setDropChance(slot, 0.0f);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20.0)
                .add(Attributes.MOVEMENT_SPEED, 0.32)
                .add(Attributes.FOLLOW_RANGE, 40.0);
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new FollowOwner());
        goalSelector.addGoal(2, new LookAtPlayerGoal(this, Player.class, 8.0f));
        goalSelector.addGoal(3, new RandomLookAroundGoal(this));
    }

    // ------------------------------------------------------------------ owner

    public UUID owner() {
        return owner;
    }

    public void setOwner(UUID owner) {
        this.owner = owner;
    }

    ServerPlayer ownerPlayer() {
        if (owner == null || !(level() instanceof ServerLevel sl)) return null;
        return sl.getServer().getPlayerList().getPlayer(owner);
    }

    @Override
    protected void addAdditionalSaveData(ValueOutput out) {
        super.addAdditionalSaveData(out);
        if (owner != null) out.store("KotobaOwner", UUIDUtil.CODEC, owner);
    }

    @Override
    protected void readAdditionalSaveData(ValueInput in) {
        super.readAdditionalSaveData(in);
        owner = in.read("KotobaOwner", UUIDUtil.CODEC).orElse(null);
        setPersistenceRequired();
    }

    // ------------------------------------------------------------------ tick

    @Override
    protected void customServerAiStep(ServerLevel level) {
        super.customServerAiStep(level);
        if (!CompanionManager.isRegistered(this)) {
            discard();
            return;
        }
        ServerPlayer p = ownerPlayer();
        if (p == null || p.level() != level) return;
        double d = distanceTo(p);
        if (tickCount % 20 == 0) {
            // Stuck: wants to follow but barely moved for 3 seconds.
            if (d > FOLLOW_START && position().distanceTo(stuckCheckPos) < 1.0) stuckTicks += 20;
            else stuckTicks = 0;
            stuckCheckPos = position();
            // Holding the owner's block is a small "building together" touch.
            ItemStack held = p.getMainHandItem();
            ItemStack want = held.getItem() instanceof BlockItem ? held.copyWithCount(1) : ItemStack.EMPTY;
            if (!ItemStack.isSameItem(getMainHandItem(), want)) setItemSlot(EquipmentSlot.MAINHAND, want);
        }
        if (d > TELEPORT_DIST || stuckTicks >= 60) {
            teleportNear(p);
            stuckTicks = 0;
        }
    }

    /** Moves next to the player on a safe spot (falls back to the player's own position). */
    public void teleportNear(ServerPlayer p) {
        BlockPos base = p.blockPosition();
        for (int i = 0; i < 12; i++) {
            int dx = random.nextIntBetweenInclusive(-2, 2);
            int dz = random.nextIntBetweenInclusive(-2, 2);
            if (Math.abs(dx) < 1 && Math.abs(dz) < 1) continue;
            for (int dy = 1; dy >= -1; dy--) {
                BlockPos pos = base.offset(dx, dy, dz);
                if (safe(pos)) {
                    moveHere(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
                    return;
                }
            }
        }
        moveHere(p.getX(), p.getY(), p.getZ());
    }

    private boolean safe(BlockPos pos) {
        Level level = level();
        BlockState below = level.getBlockState(pos.below());
        if (below.getCollisionShape(level, pos.below()).isEmpty()) return false;
        if (!level.getFluidState(pos).isEmpty() || !level.getFluidState(pos.below()).isEmpty()) return false;
        Vec3 target = new Vec3(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
        return level.noCollision(this, getBoundingBox().move(target.subtract(position())));
    }

    private void moveHere(double x, double y, double z) {
        getNavigation().stop();
        teleportTo(x, y, z);
        resetFallDistance();
        stuckCheckPos = position();
    }

    // ------------------------------------------------------------------ interaction

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (player instanceof ServerPlayer sp && owner != null && owner.equals(sp.getUUID())) {
            CompanionTalk.onInteract(sp, this);
        }
        return InteractionResult.SUCCESS;
    }

    // ------------------------------------------------------------------ safety

    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return super.hurtServer(level, source, amount);
        return false;
    }

    @Override
    public boolean isInvulnerableTo(ServerLevel level, DamageSource source) {
        return !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY);
    }

    @Override
    public boolean canBeSeenAsEnemy() {
        return false;
    }

    @Override
    public boolean removeWhenFarAway(double distSqr) {
        return false;
    }

    @Override
    public boolean canPickUpLoot() {
        return false;
    }

    @Override
    public boolean wantsToPickUp(ServerLevel level, ItemStack stack) {
        return false;
    }

    /** No fall damage and, more importantly, no farmland trampling (that happens via Block#fallOn here). */
    @Override
    protected void checkFallDamage(double dy, boolean onGround, BlockState state, BlockPos pos) {
        if (onGround) resetFallDistance();
    }

    // ------------------------------------------------------------------ follow goal

    private final class FollowOwner extends Goal {
        private ServerPlayer target;
        private int repath;

        FollowOwner() {
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            ServerPlayer p = ownerPlayer();
            if (p == null || p.level() != level() || p.isSpectator()) return false;
            if (distanceTo(p) < FOLLOW_START) return false;
            target = p;
            return true;
        }

        @Override
        public boolean canContinueToUse() {
            return target != null && target.isAlive() && target.level() == level() && distanceTo(target) > FOLLOW_STOP;
        }

        @Override
        public void start() {
            repath = 0;
        }

        @Override
        public void stop() {
            target = null;
            getNavigation().stop();
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            if (target == null) return;
            getLookControl().setLookAt(target, 10.0f, (float) getMaxHeadXRot());
            if (--repath <= 0) {
                repath = 10;
                double speed = distanceTo(target) > 10 ? 1.4 : 1.1;
                getNavigation().moveTo(target, speed);
            }
        }
    }
}
