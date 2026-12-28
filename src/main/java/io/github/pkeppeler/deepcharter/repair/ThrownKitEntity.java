package io.github.pkeppeler.deepcharter.repair;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.creature.DrawSources;
import io.github.pkeppeler.deepcharter.pod.ChargeSite;
import io.github.pkeppeler.deepcharter.pod.PodCharge;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.Prediction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * A thrown flare, decoy or charge (#985), an explosive dropped from a flying pod or set by hand ({@link
 * LooseCharges}), or one of these or a flare or decoy fired by an operator (#923, #2469), in the air and where it
 * lies. It flies as a snowball does. A flare or a decoy
 * lands on the top face of a block; any other face or a creature turns it back, and it drops to the floor. A charge
 * sticks to any face it reaches but the underside of a block, a wall as well as a floor (#1656), and blasts into that
 * face. What it does then depends on what it is:
 *
 * <ul>
 *   <li>a <b>flare</b> stands a {@link FlareLightBlock} where it landed, schedules the block's burn-out and registers
 *       with {@link DrawSources}, then is gone; one that finds no room to stand (water, a solid block, an unloaded
 *       neighbour) drowns and is given back to the thrower;
 *   <li>a <b>decoy</b> lies there and sounds every {@code pulseTicks} for {@code noiseTicks}, a source in {@link
 *       DrawSources}, then is gone;
 *   <li>a <b>thrown charge</b> sticks there with a fuse, sparking, and blasts as the pod's blasting charge does ({@link
 *       PodCharge}): the 3 x 3 face round the block it struck, {@code depth} deep along the throw (smaller than a
 *       seated charge's), clears Company rock and natural rock (only where the volume holds Company rock, the pod's own
 *       rule);
 *   <li>a <b>loose charge</b> (dynamite, plastic explosives, a blasting or a shaped charge, dropped or set by hand)
 *       sticks there and burns the pod's own fuse at the site {@link LooseCharges#siteFor} builds, so the joints widen
 *       and the blast is the pod's. A dropped one checks the pod's refusals where it lands and, refused, fizzles: the
 *       dropper is told why and gets it back. One set by hand was checked as it was set.
 * </ul>
 *
 * <p>A charge's blast hurts a pod in reach by distance, and a person in reach too, never fatally. Friendly fire is
 * deliberate: the thrower and their own charter's crew are hurt (the fuse and the GET CLEAR bar warn them), anyone else
 * only where the server allows PvP; a pod of another charter is never hurt.
 *
 * <p>Not saved: a throw that its chunk unloads on is spent, as the pod's fuse is. A flare's block is saved and burns
 * out on its own.
 */
public final class ThrownKitEntity extends ThrowableItemProjectile {
    private static final int SPARK_EVERY_TICKS = 4;
    private static final int TICKS_PER_SECOND = 20;
    /** Ticks between two warnings to a crew in the blast of their own operator's charge. */
    private static final int WARN_EVERY_TICKS = 5;
    /** The hull a pod keeps through the blast of a charge it fired itself. */
    private static final float HULL_LEFT = 1f;
    /** How much of its speed a thrown item keeps when it turns back from a wall or a creature. */
    private static final double TURN_BACK_KEEPS = 0.3;
    /** How far off the face it struck a turned back item is put, so that it does not strike it again at once. */
    private static final double OFF_THE_FACE = 0.1;
    /** How far the decoy's ring carries: over 1 it is heard farther off, not louder. */
    private static final float DECOY_VOLUME = 3f;
    /**
     * How far over a flying pod's feet a dropped charge starts, inside the pod's box, so that it never starts inside
     * the block under it.
     */
    private static final double DROP_START_ABOVE_FEET = 0.05;
    /** Blocks a tick a dropped charge leaves the pod at, downward, on top of the pod's own fall. */
    private static final double DROP_SPEED = 0.1;
    /** Blocks of the climb left that round down rather than up, so a pod a hair short reads the whole block. */
    private static final double CLEAR_SLACK = 1e-6;

    /** Whether a launcher fired it, so that the client flies it as the server does. */
    private static final EntityDataAccessor<Boolean> FIRED =
            SynchedEntityData.defineId(ThrownKitEntity.class, EntityDataSerializers.BOOLEAN);

    private static final int BUBBLES = 4;

    private Consumable kind = Consumable.THROWN_FLARE;
    private ThrownKitTuning tuning = ThrownKitTuning.DEFAULT;
    private boolean landed;
    private int ticksLanded;
    /** The cell above the floor a flare or a decoy landed on. */
    private BlockPos cell = BlockPos.ZERO;
    /** What a thrown charge blasts, from where it stuck. */
    private @Nullable ChargeSite site;
    /** A loose charge's fuse, from when it stuck. */
    private PodCharge.@Nullable Fuse fuse;
    /** The ticks a loose charge's fuse burns from when it sticks. */
    private int fuseTicks;
    /**
     * Whose blast a loose charge is, for the cave-in it shakes: a dropped one's is its pod's ({@link
     * PodCharge#blasterOf}), as a seated charge's is; one set by hand is its setter's charter's.
     */
    private Optional<CharterId> blaster = Optional.empty();

    /**
     * The pod whose operator fired it (#923), or null for one thrown, dropped or set by hand. Its UUID, not the entity:
     * a pod that is unloaded and comes back is a new one.
     */
    private @Nullable UUID launcher;
    /**
     * The creature a fired charge has struck, or null: it is then spent, even when it lands on nothing it can clear.
     */
    private @Nullable Component struck;

    /** One that was thrown, fired or dropped has come down. Server thread. */
    public static final Event<Landed> LANDED =
            EventFactory.createArrayBacked(Landed.class, listeners -> (level, at, by, explosive) -> {
                for (Landed listener : listeners) {
                    listener.onLanded(level, at, by, explosive);
                }
            });

    @FunctionalInterface
    public interface Landed {
        /** {@code by} is who sent it, while they are in the game; {@code explosive} is false for a flare or a decoy. */
        void onLanded(ServerLevel level, Vec3 at, @Nullable ServerPlayer by, boolean explosive);
    }

    private boolean isExplosive() {
        return kind == Consumable.THROWN_CHARGE || LooseCharges.isLoose(kind);
    }

    public ThrownKitEntity(EntityType<? extends ThrownKitEntity> type, Level level) {
        super(type, level);
    }

    ThrownKitEntity(ServerLevel level, LivingEntity owner, ItemStack stack, Consumable kind, ThrownKitTuning tuning) {
        super(RepairRegistry.THROWN_KIT, owner, level, stack);
        this.kind = kind;
        this.tuning = tuning;
    }

    /** Loads the class so that the data id is assigned at startup, the same way on both sides. */
    static void init() {}

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(FIRED, false);
    }

    private boolean fired() {
        return entityData.get(FIRED);
    }

    /**
     * A fired round says it is dry, so that vanilla flies it by {@link #getAirDrag} in water too: its own drag there
     * ({@link LauncherTuning#waterKeeps}) is not one vanilla lets a subclass name.
     */
    @Override
    public boolean isInWater() {
        return !fired() && super.isInWater();
    }

    @Override
    protected float getAirDrag() {
        return fired() && super.isInWater() ? LauncherTuning.DEFAULT.waterKeeps() : super.getAirDrag();
    }

    /**
     * A fired flare or decoy never strikes the pod that fired it, nor anyone aboard: the landing mark leaves them out
     * ({@link ChargeLauncher#aim}), and a round turned back by a wall beside the pod must land where the mark stood.
     */
    @Override
    protected boolean canHitEntity(Entity entity) {
        boolean ownPod = launcher != null
                && !LooseCharges.isLoose(kind)
                && entity.getRootVehicle().getUUID().equals(launcher);
        return !ownPod && super.canHitEntity(entity);
    }

    /** No current moves a fired round: the landing mark does not count one. */
    @Override
    public boolean isPushedByFluid() {
        return !fired() && super.isPushedByFluid();
    }

    /** A loose charge dropped from under a flying {@code pod} by {@code pilot} (#1644), falling faster than the pod. */
    static ThrownKitEntity dropped(ServerLevel level, PodEntity pod, ServerPlayer pilot, Consumable kind) {
        ThrownKitEntity charge = loose(level, pilot, kind, RepairTuning.DEFAULT.dropFuseTicks());
        charge.blaster = PodCharge.blasterOf(pod);
        charge.setPos(pod.getX(), pod.getY() + DROP_START_ABOVE_FEET, pod.getZ());
        charge.setDeltaMovement(0, Math.min(0, pod.getDeltaMovement().y) - DROP_SPEED, 0);
        return charge;
    }

    /**
     * A loose charge, a flare or a decoy that {@code operator} fires from {@code pod}'s launcher at {@code from},
     * {@code speed} blocks a tick.
     */
    static ThrownKitEntity launched(
            ServerLevel level, PodEntity pod, ServerPlayer operator, Consumable kind, Vec3 from, Vec3 speed) {
        ThrownKitEntity charge = loose(level, operator, kind, RepairTuning.DEFAULT.dropFuseTicks());
        charge.blaster = PodCharge.blasterOf(pod);
        charge.launcher = pod.getUUID();
        charge.entityData.set(FIRED, true);
        charge.setPos(from);
        charge.setDeltaMovement(speed);
        return charge;
    }

    /**
     * A loose charge {@code person} set by hand on the face of {@code hit} (#1656), stuck there with its fuse burning
     * at {@code site}.
     */
    static ThrownKitEntity setByHand(
            ServerLevel level, ServerPlayer person, Consumable kind, BlockHitResult hit, ChargeSite site, int ticks) {
        ThrownKitEntity charge = loose(level, person, kind, ticks);
        charge.blaster = charge.setterCharter(level).map(Charter::id);
        charge.stick(hit);
        charge.light(site);
        return charge;
    }

    /** A loose charge of {@code kind} for {@code setter}, whose fuse burns {@code ticks} once it sticks. */
    private static ThrownKitEntity loose(ServerLevel level, ServerPlayer setter, Consumable kind, int ticks) {
        ThrownKitEntity charge = new ThrownKitEntity(
                level, setter, new ItemStack(RepairRegistry.item(kind)), kind, ThrownKitTuning.DEFAULT);
        charge.fuseTicks = ticks;
        return charge;
    }

    /** Lights a loose charge's fuse at {@code stuck}, the site of the face it stuck to. */
    private void light(ChargeSite stuck) {
        fuse = PodCharge.fuse(LooseCharges.kindOf(kind), stuck, fuseTicks, RepairTuning.DEFAULT, blaster);
    }

    @Override
    protected Item getDefaultItem() {
        return RepairRegistry.item(Consumable.THROWN_FLARE);
    }

    /** Whether it has come to rest. */
    public boolean landed() {
        return landed;
    }

    @Override
    public void tick() {
        if (level().isClientSide() || !landed()) {
            super.tick();
            // The wake vanilla draws behind a thrown thing, which a fired round says it is not in water to get.
            if (level().isClientSide() && fired() && super.isInWater()) {
                Vec3 speed = getDeltaMovement();
                for (int bubble = 0; bubble < BUBBLES; bubble++) {
                    level().addParticle(
                                    ParticleTypes.BUBBLE,
                                    getX() - speed.x * 0.25,
                                    getY() - speed.y * 0.25,
                                    getZ() - speed.z * 0.25,
                                    speed.x,
                                    speed.y,
                                    speed.z);
                }
            }
            return;
        }
        ServerLevel level = (ServerLevel) level();
        switch (kind) {
            case THROWN_DECOY -> sound(level);
            case THROWN_CHARGE -> burn(level);
            case DYNAMITE, PLASTIC_EXPLOSIVES, BLASTING_CHARGE, SHAPED_CHARGE -> burnLoose(level);
            case THROWN_FLARE -> discard();
            // enum-default: the thrown kinds and the loose charges have arms; a kind that lands without one has no
            // landed behaviour, and the throw is the refusal
            default -> throw new IllegalStateException(kind + " has no landed behaviour");
        }
        ticksLanded++;
    }

    /** A decoy that is gone before its time (its chunk unloaded, it was killed) falls silent with it. */
    @Override
    public void onRemoval(RemovalReason reason) {
        if (kind == Consumable.THROWN_DECOY && landed && level() instanceof ServerLevel level) {
            DrawSources.removeDecoy(level, position());
        }
        // A dropped charge gone before it landed (below the world, its chunk unloaded) never blew: it goes back to
        // the dropper, as a fizzled one does. The type is never saved, so a refund cannot come back with the chunk.
        if (LooseCharges.isLoose(kind)
                && !landed
                && level() instanceof ServerLevel
                && getOwner() instanceof ServerPlayer dropper) {
            giveBack(dropper, "charge_lost");
        }
        super.onRemoval(reason);
    }

    @Override
    protected void onHitBlock(BlockHitResult hit) {
        super.onHitBlock(hit);
        if (level().isClientSide()) {
            return;
        }
        boolean charge = kind == Consumable.THROWN_CHARGE || LooseCharges.isLoose(kind);
        if (charge ? hit.getDirection() != Direction.DOWN : hit.getDirection() == Direction.UP) {
            land((ServerLevel) level(), hit);
        } else {
            turnBack(hit.getDirection());
        }
    }

    @Override
    protected void onHitEntity(EntityHitResult hit) {
        super.onHitEntity(hit);
        if (!level().isClientSide()) {
            if (launcher != null
                    && LooseCharges.isLoose(kind)
                    && PodCharge.isCreature(hit.getEntity())
                    && hit.getEntity()
                            .hurtServer(
                                    (ServerLevel) level(),
                                    level().damageSources().thrown(this, getOwner()),
                                    LauncherTuning.DEFAULT.strikeDamage())) {
                struck = nameOf(hit.getEntity());
            }
            setDeltaMovement(turnedBack(getDeltaMovement()));
        }
    }

    /** The speed left of {@code speed} off something it strikes: a little, back the way it came, and it drops. */
    static Vec3 turnedBack(Vec3 speed) {
        return speed.multiply(-TURN_BACK_KEEPS, 0, -TURN_BACK_KEEPS);
    }

    /** Off a wall or a ceiling, it keeps a little of its speed and falls. */
    private void turnBack(Direction face) {
        setDeltaMovement(turnedBack(getDeltaMovement(), face));
        setPos(offTheFace(position(), face));
    }

    /** The speed left of {@code speed} off the {@code face} of a block: mirrored in it, and a little of it. */
    static Vec3 turnedBack(Vec3 speed, Direction face) {
        Vec3 normal = Vec3.atLowerCornerOf(face.getUnitVec3i());
        return speed.subtract(normal.scale(2 * speed.dot(normal))).scale(TURN_BACK_KEEPS);
    }

    /** Where a thing turned back off the {@code face} it struck {@code at} is put. */
    static Vec3 offTheFace(Vec3 at, Direction face) {
        return at.add(Vec3.atLowerCornerOf(face.getUnitVec3i()).scale(OFF_THE_FACE));
    }

    /** Comes to rest where {@code hit} struck. */
    private void stick(BlockHitResult hit) {
        landed = true;
        cell = hit.getBlockPos().above();
        setDeltaMovement(Vec3.ZERO);
        setNoGravity(true);
        setPos(hit.getLocation());
    }

    private void land(ServerLevel level, BlockHitResult hit) {
        stick(hit);
        LANDED.invoker().onLanded(level, position(), getOwner() instanceof ServerPlayer by ? by : null, isExplosive());
        switch (kind) {
            case THROWN_FLARE -> lightFlare(level);
            case THROWN_DECOY ->
                DrawSources.addDecoy(
                        level,
                        position(),
                        tuning.decoy().pullBlocks(),
                        level.getGameTime() + tuning.decoy().noiseTicks());
            case THROWN_CHARGE -> {
                site = LooseCharges.siteFor(kind, hit.getBlockPos(), hit.getDirection(), tuning);
                if (getOwner() instanceof ServerPlayer thrower) {
                    thrower.sendOverlayMessage(Component.translatable(
                            "message.deepcharter.repair.thrown_charge_down",
                            Mth.ceil(tuning.charge().fuseTicks() / (double) TICKS_PER_SECOND)));
                }
            }
            case DYNAMITE, PLASTIC_EXPLOSIVES, BLASTING_CHARGE, SHAPED_CHARGE -> arm(level, hit);
            // enum-default: the thrown kinds and the loose charges have arms; any other member is a kit that is never
            // in the air, and the throw is the refusal
            default -> throw new IllegalStateException(kind + " is not thrown");
        }
    }

    /**
     * A dropped charge has landed: it lights its fuse at the site it stuck to, or, where the pod's charge would be
     * refused, fizzles. The dropper is told either way, and gets a fizzled charge back.
     */
    private void arm(ServerLevel level, BlockHitResult hit) {
        ChargeSite stuck = LooseCharges.siteFor(kind, hit.getBlockPos(), hit.getDirection(), tuning);
        PodCharge.Kind blast = LooseCharges.kindOf(kind);
        Optional<String> refused = PodCharge.whyNot(level, blast, stuck);
        ServerPlayer dropper = getOwner() instanceof ServerPlayer player ? player : null;
        if (refused.isPresent()) {
            level.playSound(null, getX(), getY(), getZ(), DeepSound.LIGHT_FIZZLE.event(), SoundSource.BLOCKS, 0.4f, 1f);
            level.sendParticles(ParticleTypes.SMOKE, getX(), getY() + 0.2, getZ(), 6, 0.1, 0.1, 0.1, 0.01);
            if (dropper != null) {
                // The fizzle is played to the dropper too, who may hover out of earshot of the floor.
                level.playSound(null, dropper, DeepSound.LIGHT_FIZZLE.event(), SoundSource.BLOCKS, 0.6f, 1f);
                giveBack(dropper, refused.get());
            }
            // Landed already, so the removal does not refund it a second time.
            discard();
            return;
        }
        light(stuck);
        if (dropper != null) {
            tellLanded(dropper, stuck, hit.getLocation().y);
        }
    }

    /**
     * Gives a charge that did not blast, for {@code reason}, back to {@code setter} and says why; one that struck a
     * creature on its way is spent, and the line says what it struck and what then stopped it.
     */
    private void giveBack(ServerPlayer setter, String reason) {
        if (struck != null) {
            // action-bar: message.deepcharter.repair.spent.*
            setter.sendOverlayMessage(Component.translatable("message.deepcharter.repair.spent." + reason, struck));
            return;
        }
        // action-bar: message.deepcharter.repair.charge_no_rock_dropped
        // action-bar: message.deepcharter.repair.charge_no_company_rock_dropped
        // action-bar: message.deepcharter.repair.charge_opens_lava_dropped
        // action-bar: message.deepcharter.repair.charge_lost_dropped
        setter.sendOverlayMessage(Component.translatable("message.deepcharter.repair." + reason + "_dropped"));
        handBack(setter, new ItemStack(RepairRegistry.item(kind)));
    }

    /** Into {@code player}'s pack, or at their feet when it is full, so a charge said to be back is. */
    private static void handBack(ServerPlayer player, ItemStack stack) {
        if (!player.addItem(stack)) {
            player.drop(stack, false, Prediction.SERVER_ONLY);
        }
    }

    /** What a line calls {@code creature}: the game never names the drifters or the Retained by their entity. */
    private static Component nameOf(Entity creature) {
        String path = EntityType.getKey(creature.getType()).getPath();
        return Component.translatableWithFallback(
                "message.deepcharter.repair.struck." + path, creature.getName().getString());
    }

    /** The pod that fired it, while it is still about in this level and in reach of a blast at {@code blastSite}. */
    private Optional<PodEntity> launcherInReach(ChargeSite blastSite) {
        // entity-query: only to warn those aboard: a pod that is not loaded has nobody aboard, and the blast misses it
        return launcher != null
                        && level() instanceof ServerLevel server
                        && server.getEntity(launcher) instanceof PodEntity pod
                        && ChargeLauncher.reaches(blastSite, pod)
                ? Optional.of(pod)
                : Optional.empty();
    }

    /**
     * What its blast costs {@code pod}: nothing for another charter's, and never the last of the hull of the pod that
     * fired it. A set or dropped charge is refused to a pod it could wreck; this one was fired clear of its pod, which
     * then moved, so the crew keeps a hull of {@link #HULL_LEFT} and is not wrecked by its own shot.
     */
    private float toll(PodEntity pod, float damage, Optional<Charter> charter) {
        if (!PodComponents.mayAccess(pod, charter)) {
            return 0;
        }
        return pod.getUUID().equals(launcher) ? Math.min(damage, Math.max(0, pod.hull() - HULL_LEFT)) : damage;
    }

    /**
     * Tells everyone aboard the pod that fired it to get clear, for as long as the pod is in its blast. True while it
     * is, so that the operator's count does not write over the warning.
     */
    private boolean warnCrew(ChargeSite burning, int ticksLeft) {
        Optional<PodEntity> pod = launcherInReach(burning);
        if (pod.isPresent() && ticksLeft % WARN_EVERY_TICKS == 0) {
            for (Entity rider : pod.get().getPassengers()) {
                if (rider instanceof ServerPlayer crew) {
                    crew.sendOverlayMessage(Component.translatable(
                            "message.deepcharter.repair.launch_get_clear", PodCharge.seconds(ticksLeft)));
                }
            }
        }
        return pod.isPresent();
    }

    /**
     * Tells the setter of a dropped or fired charge that it is down, and how far a dropper has still to climb.
     */
    private void tellLanded(ServerPlayer setter, ChargeSite stuck, double floor) {
        int seconds = PodCharge.seconds(fuseTicks);
        if (launcher != null) {
            // In reach, the warning to the whole crew speaks instead ({@link #warnCrew}).
            if (launcherInReach(stuck).isEmpty()) {
                setter.sendOverlayMessage(
                        Component.translatable("message.deepcharter.repair.charge_landed_clear", seconds));
            }
            return;
        }
        double left = LooseCharges.clearDistance(kind, RepairTuning.DEFAULT)
                - (setter.getRootVehicle().getY() - floor);
        setter.sendOverlayMessage(
                left > 0
                        ? Component.translatable(
                                "message.deepcharter.repair.charge_landed",
                                LooseCharges.blocks(Mth.ceil(left - CLEAR_SLACK)),
                                seconds)
                        : Component.translatable("message.deepcharter.repair.charge_landed_clear", seconds));
    }

    /**
     * Where a flare that landed with {@code cell} over its floor would stand: that cell, or the one above if it is
     * taken. Empty where there is no dry room, which drowns it. Both sides; loads no chunk.
     */
    static Optional<BlockPos> flareSpot(Level level, BlockPos cell) {
        LoadedBlocks blocks = new LoadedBlocks(level);
        for (BlockPos spot : new BlockPos[] {cell, cell.above()}) {
            BlockState there = blocks.getBlockState(spot);
            if (blocks.canChange(spot)
                    && there.canBeReplaced()
                    && there.getFluidState().isEmpty()) {
                return Optional.of(spot);
            }
        }
        return Optional.empty();
    }

    /**
     * Stands the flare in the floor where it landed ({@link #flareSpot}). A flare that finds no room drowns: the
     * thrower is told and gets it back, so a throw into a flooded bore is a lesson, not a loss.
     */
    private void lightFlare(ServerLevel level) {
        Optional<BlockPos> stand = flareSpot(level, cell);
        if (stand.isPresent()) {
            BlockPos spot = stand.get();
            level.setBlock(spot, RepairRegistry.FLARE_LIGHT.defaultBlockState(), Block.UPDATE_ALL);
            level.scheduleTick(spot, RepairRegistry.FLARE_LIGHT, tuning.flare().burnTicks());
            DrawSources.addFlare(
                    level,
                    spot,
                    RepairRegistry.FLARE_LIGHT,
                    tuning.flare().keepOffBlocks(),
                    level.getGameTime() + tuning.flare().burnTicks());
            level.playSound(null, spot, DeepSound.LIGHT_FLARE.event(), SoundSource.BLOCKS);
        } else if (getOwner() instanceof ServerPlayer thrower) {
            level.playSound(null, cell, DeepSound.LIGHT_OUT.event(), SoundSource.BLOCKS, 0.4f, 1f);
            thrower.sendOverlayMessage(Component.translatable("message.deepcharter.repair.thrown_flare_drowned"));
            handBack(thrower, new ItemStack(RepairRegistry.item(Consumable.THROWN_FLARE)));
        }
        discard();
    }

    /** The decoy rings out, then falls silent. */
    private void sound(ServerLevel level) {
        ThrownKitTuning.Decoy decoy = tuning.decoy();
        // Its time is up, or something has silenced it: the Hush smothers what it lies on.
        if (ticksLanded >= decoy.noiseTicks() || !DrawSources.isSounding(level, position())) {
            level.sendParticles(ParticleTypes.SMOKE, getX(), getY() + 0.2, getZ(), 4, 0.1, 0.1, 0.1, 0.01);
            discard();
            return;
        }
        if (ticksLanded % decoy.pulseTicks() == 0) {
            level.playSound(
                    null, getX(), getY(), getZ(), DeepSound.TOOL_DECOY.event(), SoundSource.NEUTRAL, DECOY_VOLUME, 1f);
            level.sendParticles(ParticleTypes.NOTE, getX(), getY() + 0.5, getZ(), 1, 0.2, 0.1, 0.2, 1.0);
        }
    }

    /**
     * A loose charge burns the pod's fuse, sparking where it sticks and counting down on its setter's bar, then blasts.
     */
    private void burnLoose(ServerLevel level) {
        PodCharge.Fuse burning = Objects.requireNonNull(fuse, "a loose charge is armed as it lands or is set");
        Optional<Charter> charter = setterCharter(level);
        Optional<PodCharge.Fuse> next = PodCharge.burn(level, burning, (pod, damage) -> toll(pod, damage, charter));
        if (next.isEmpty()) {
            hurtPeople(level, burning.site().volume(), charter);
            discard();
            return;
        }
        int left = burning.ticksLeft();
        if (!warnCrew(burning.site(), left)
                && left % TICKS_PER_SECOND == 0
                && left < burning.startTicks()
                && getOwner() instanceof ServerPlayer setter) {
            setter.sendOverlayMessage(
                    Component.translatable("message.deepcharter.repair.charge_count", PodCharge.seconds(left)));
        }
        if (ticksLanded % SPARK_EVERY_TICKS == 0) {
            level.sendParticles(ParticleTypes.FLAME, getX(), getY() + 0.1, getZ(), 2, 0.1, 0.1, 0.1, 0.01);
            level.sendParticles(ParticleTypes.SMOKE, getX(), getY() + 0.3, getZ(), 1, 0.1, 0.1, 0.1, 0.01);
        }
        fuse = next.get();
    }

    /** The charge sparks and counts down, then blasts. */
    private void burn(ServerLevel level) {
        if (ticksLanded >= tuning.charge().fuseTicks()) {
            blast(level);
            discard();
            return;
        }
        if (ticksLanded % SPARK_EVERY_TICKS == 0) {
            level.sendParticles(ParticleTypes.FLAME, getX(), getY() + 0.3, getZ(), 2, 0.1, 0.1, 0.1, 0.01);
            level.sendParticles(ParticleTypes.SMOKE, getX(), getY() + 0.5, getZ(), 1, 0.1, 0.1, 0.1, 0.01);
        }
    }

    /** The pod's blast, into the face it stuck to. Who is hurt: the class Javadoc. */
    private void blast(ServerLevel level) {
        RepairTuning repair = RepairTuning.DEFAULT;
        ChargeSite blasted = Objects.requireNonNull(site, "a thrown charge's site is set as it lands");
        Optional<Charter> charter = setterCharter(level);
        PodCharge.detonate(
                level,
                blasted,
                repair.chargeDamage(),
                repair.chargeReach(),
                (pod, damage) -> toll(pod, damage, charter),
                charter.map(Charter::id));
        hurtPeople(level, blasted.volume(), charter);
    }

    /**
     * A person in reach of a blast of {@code volume} takes the same share of {@code personDamage} as a pod does of its
     * hull, and is never killed.
     */
    private void hurtPeople(ServerLevel level, AABB volume, Optional<Charter> charter) {
        RepairTuning repair = RepairTuning.DEFAULT;
        // entity-query: round a charge that a ticking projectile landed or a person set, so its chunks are
        // entity-ticking; a person in an unloaded chunk is out of the blast's reach anyway
        // A person in a pod is shielded by it, as from lava: the pod's hull takes the blast, not them too.
        List<Player> hurt = level.getEntitiesOfClass(
                Player.class,
                volume.inflate(repair.chargeReach()),
                person -> !(person.getRootVehicle() instanceof PodEntity) && isHurt(level, person, charter));
        for (Player person : hurt) {
            double share = PodCharge.reachShare(volume, person.getBoundingBox(), repair.chargeReach());
            if (share > 0) {
                float damage = (float) (tuning.charge().personDamage() * share);
                // Never lethal. No attacker is named: the vanilla PvP rule would spare the thrower from their own
                // charge, and isHurt has already decided who is hurt.
                person.hurtServer(
                        level,
                        level.damageSources().explosion(this, null),
                        Math.min(damage, Math.max(0f, person.getHealth() - 1f)));
            }
        }
    }

    /** The charter of whoever threw, dropped or set it. */
    private Optional<Charter> setterCharter(ServerLevel level) {
        return getOwner() instanceof Player thrower
                ? Charters.readableCharterOf(level.getServer(), thrower.getUUID())
                : Optional.empty();
    }

    /** Whether the blast hurts {@code person}: the thrower, a crewmate, or anyone at all when the server allows PvP. Not a spectator. */
    private boolean isHurt(ServerLevel level, Player person, Optional<Charter> thrower) {
        if (person.isSpectator()) {
            return false;
        }
        boolean crew = person == getOwner()
                || (thrower.isPresent()
                        && Charters.readableCharterOf(level.getServer(), person.getUUID())
                                .map(charter ->
                                        charter.id().equals(thrower.get().id()))
                                .orElse(false));
        return crew || level.isPvpAllowed();
    }
}
