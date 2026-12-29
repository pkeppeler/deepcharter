package io.github.pkeppeler.deepcharter.creature.scab;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.creature.DrifterAlarm;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import java.util.List;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.control.BodyRotationControl;
import net.minecraft.world.entity.ai.control.LookControl;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * A Scab (#931, CREATURES.md section 5): a slow thing of the Sleeper's that comes out of the lava of layer 6 and
 * closes the hole a hot drill has made. {@link Scabs} sends them in twos, or threes under the alarm, and lays the
 * crust; this is the body that walks there and back. It attacks nobody, and burns who touches it. Killing it rings the
 * zone's alarm. It is not saved.
 */
public final class Scab extends PathfinderMob {
    private static final ResourceKey<EntityType<?>> KEY =
            ResourceKey.create(Registries.ENTITY_TYPE, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "scab"));

    /** Made by {@link Scabs}, never by the game's spawner. */
    public static final EntityType<Scab> TYPE = Registry.register(
            BuiltInRegistries.ENTITY_TYPE,
            KEY,
            EntityType.Builder.<Scab>of(Scab::new, MobCategory.MONSTER)
                    .sized(0.9f, 0.7f)
                    .notInPeaceful()
                    .noSave()
                    .fireImmune()
                    .clientTrackingRange(8)
                    .build(KEY));

    private static final int EMBER_TICKS = 10;
    /** Degrees a tick it turns, and rears up to a wall or down from it. */
    private static final float TURN = 15f;
    /** Ticks after which one on its way home is gone, wherever it got to. */
    private static final int HOME_TICKS = 1200;

    /** The way from the lava to the mouth. Server only. */
    private List<BlockPos> way = List.of();
    /** The cell of the way it is at or makes for. */
    private int at;

    private int sitTicks;
    private boolean home;
    private int homeTicks;

    public Scab(EntityType<? extends Scab> type, Level level) {
        super(type, level);
        setNoGravity(true);
        lookControl = new Bearing(this);
    }

    static void register() {
        FabricDefaultAttributeRegistry.register(
                TYPE,
                createMobAttributes()
                        .add(Attributes.MAX_HEALTH, ScabTuning.DEFAULT.draw().health())
                        .add(Attributes.KNOCKBACK_RESISTANCE, 1.0));
    }

    /** Sets it down at the lava's end of {@code along}, where it sits for {@code sits} ticks first. */
    void come(List<BlockPos> along, int sits) {
        way = along;
        sitTicks = sits;
        at = 0;
        setPos(Vec3.atBottomCenterOf(along.getFirst()));
    }

    /** Turns it back to the lava. */
    void goHome() {
        home = true;
    }

    /** Whether it stands at the mouth. */
    boolean arrived() {
        return !home && at == way.size() - 1 && position().distanceToSqr(Vec3.atBottomCenterOf(way.getLast())) < 0.01;
    }

    @Override
    protected void customServerAiStep(ServerLevel level) {
        super.customServerAiStep(level);
        if (level.getDifficulty() == Difficulty.PEACEFUL || way.isEmpty()) {
            discard();
            return;
        }
        if (tickCount % EMBER_TICKS == 0) {
            level.sendParticles(ParticleTypes.SMALL_FLAME, getX(), getY() + 0.4, getZ(), 3, 0.3, 0.1, 0.3, 0);
        }
        if (!home && tickCount % EMBER_TICKS == 0 && !Scabs.isSent(this)) {
            home = true;
        }
        if (home && (++homeTicks > HOME_TICKS || (at == 0 && there()))) {
            level.sendParticles(ParticleTypes.LAVA, getX(), getY(), getZ(), 4, 0.2, 0.1, 0.2, 0);
            discard();
            return;
        }
        if (!home && sitTicks > 0) {
            sitTicks--;
            return;
        }
        if (there() && at != (home ? 0 : way.size() - 1)) {
            int next = at + (home ? -1 : 1);
            if (ScabWalk.walkable(new LoadedBlocks(level), way.get(next))) {
                at = next;
            } else if (home) {
                discard();
                return;
            }
        }
        Vec3 to = Vec3.atBottomCenterOf(way.get(at)).subtract(position());
        double speed = ScabTuning.DEFAULT.draw().speed();
        setDeltaMovement(to.lengthSqr() <= speed * speed ? to : to.normalize().scale(speed));
        if (to.horizontalDistanceSqr() > 1e-4) {
            setYRot(Mth.approachDegrees(getYRot(), (float) (Mth.atan2(-to.x, to.z) * Mth.RAD_TO_DEG), TURN));
        }
        float slope = to.lengthSqr() > 1e-4 ? (float) (Mth.atan2(-to.y, to.horizontalDistance()) * Mth.RAD_TO_DEG) : 0f;
        setXRot(Mth.approachDegrees(getXRot(), slope, TURN));
    }

    /** Whether it moves: at the lava's edge and in the hole it lies still. */
    public boolean walks() {
        return position().distanceToSqr(xo, yo, zo) > 1e-5;
    }

    private boolean there() {
        return position().distanceToSqr(Vec3.atBottomCenterOf(way.get(at))) < 0.01;
    }

    /** It goes along its way and nowhere else: over a step as over the flat. */
    @Override
    public void travel(Vec3 input) {
        if (level() instanceof ServerLevel) {
            setPos(position().add(getDeltaMovement()));
        }
    }

    @Override
    public void playerTouch(Player player) {
        if (level() instanceof ServerLevel server) {
            player.hurtServer(
                    server,
                    damageSources().hotFloor(),
                    ScabTuning.DEFAULT.draw().burn());
        }
    }

    /** Whatever kills one, the zone's alarm rings: they are the Sleeper's. */
    @Override
    public void die(DamageSource source) {
        super.die(source);
        if (level() instanceof ServerLevel server) {
            DrifterAlarm.raise(server, getBlockY());
        }
    }

    @Override
    protected BodyRotationControl createBodyControl() {
        return new Whole(this);
    }

    /** Its slope is the way's, which a look at nothing would level again each tick. */
    private static final class Bearing extends LookControl {
        Bearing(Scab scab) {
            super(scab);
        }

        @Override
        public void tick() {}
    }

    /** It has no neck: the body lies the way it goes. */
    private static final class Whole extends BodyRotationControl {
        private final Scab scab;

        Whole(Scab scab) {
            super(scab);
            this.scab = scab;
        }

        @Override
        public void clientTick() {
            scab.yBodyRot = scab.getYRot();
            scab.yHeadRot = scab.getYRot();
        }
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean removeWhenFarAway(double distance) {
        return true;
    }
}
