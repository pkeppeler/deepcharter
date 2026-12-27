package io.github.pkeppeler.deepcharter.repair;

import io.github.pkeppeler.deepcharter.creature.DrawSources;
import io.github.pkeppeler.deepcharter.pod.ChargeSite;
import io.github.pkeppeler.deepcharter.pod.PodCharge;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import java.util.Locale;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The operator's charge launcher (#923, CREATURES section 8): from the operator's seat a right click with an
 * explosive, a flare or a decoy in hand fires it along the operator's look. It flies as a thrown thing does ({@link
 * ThrownKitEntity}). An explosive sticks to the first floor or wall it reaches and is a loose charge from there
 * ({@link LooseCharges}): the same site, fuse, blast and price as one dropped or set by hand. A flare or a decoy
 * (#2469) is the thrown one from there: it lands on a floor, turns back off a wall, a roof or anyone in its way, and
 * lights or rings by the thrown kit's rules.
 *
 * <p>{@link #aim} works out the flight before the shot, the same on both sides, so the operator's panel says where a
 * charge would land and why it would be refused, and the server refuses it for that reason and keeps the charge. A
 * charge that would land with the pod in its blast is refused: a launcher clears what is far off, and what is near is
 * the pilot's to set. The shot does not carry the pod's own speed, so it goes where the panel says while the pod moves.
 */
public final class ChargeLauncher {
    /**
     * A thrown thing's fall and air drag each tick, vanilla's ({@code ThrowableProjectile}); in water a fired round
     * drags by {@link LauncherTuning#waterKeeps}. {@code ChargeLauncherTest} holds a real flight to them.
     */
    private static final double GRAVITY = 0.03;

    private static final double AIR_KEEPS = 0.99f;
    /** Ticks of flight looked ahead: more than a charge takes to fall out of reach. */
    private static final int LOOK_AHEAD_TICKS = 200;
    /** How far inside the hull's face a charge starts, so that a block flush with the hull still stops it. */
    private static final double INSIDE_THE_HULL = 0.05;
    /** The most a flight's margin for a strike grows to, and how slowly: vanilla's for a thrown thing. */
    private static final float STRIKE_MARGIN = 0.3f;

    private static final float MARGIN_TICKS = 20f;

    /** Why a charge would not be fired. */
    public enum Refusal {
        /** Its blast would reach the pod it was fired from. */
        TOO_CLOSE("launch_too_close"),
        /** It would hit the underside of a block, where no charge sticks. */
        ROOF("launch_roof"),
        /** Someone or something no charge harms is in its way: it would turn back off them and blast there. */
        IN_THE_WAY("launch_in_the_way"),
        /** Nothing for it to stick to in reach. */
        NO_TARGET("launch_no_target"),
        /** The chunk it would land in ticks no entities yet. Only the server knows it. */
        UNREADY("launch_unready"),
        /** A flare would land where it has no dry room to stand, and go out. */
        NO_FOOTING("launch_no_footing"),
        /** A flare or a decoy reaches no floor in reach. */
        NO_FLOOR("launch_no_floor"),
        NO_DENSESTONE("charge_no_company_rock_hand"),
        OPENS_LAVA("charge_opens_lava_hand"),
        NO_ROCK("charge_no_rock_hand");

        private final String reason;

        Refusal(String reason) {
            this.reason = reason;
        }

        /** What the operator's bar says of it; {@code reach} is the reach of the shot it refuses. */
        private Optional<Component> line(long reach, boolean water) {
            String key = "message.deepcharter.repair." + reason + (water ? "_water" : "");
            return Optional.of(
                    this == NO_TARGET || this == NO_FLOOR
                            ? Component.translatable(key, reach)
                            : Component.translatable(key));
        }

        /** Whether it refuses a shot that reaches nothing. */
        public boolean forReach() {
            return this == NO_TARGET || this == NO_FLOOR;
        }

        /** Whether it refuses a shot for its reach, and {@code reach} is shorter than dry air's: the water's. */
        public boolean cutByWater(long reach) {
            return forReach() && reach < Math.round(LauncherTuning.DEFAULT.reachBlocks());
        }

        /** The panel's word for it, the last part of a {@code hud.deepcharter.operator.} key. */
        public String key() {
            return name().toLowerCase(Locale.ROOT);
        }

        private static Refusal of(String whyNot) {
            return switch (whyNot) {
                case "charge_no_company_rock" -> NO_DENSESTONE;
                case "charge_opens_lava" -> OPENS_LAVA;
                case "charge_no_rock" -> NO_ROCK;
                default -> throw new IllegalStateException(whyNot + " is no refusal of a charge's site");
            };
        }
    }

    /**
     * Where a charge fired now would go.
     *
     * @param at      where it lands, or strikes a creature, or was last seen in reach
     * @param strikes whether a creature is in an explosive's way: it is fired whatever lies behind, unless it would
     *                drop back into the pod's reach
     * @param refusal why it would not be fired, empty when it would
     * @param slowed  whether water dragged the flight, from a dry muzzle or a wet one
     */
    public record Aim(Vec3 at, boolean strikes, Optional<Refusal> refusal, boolean slowed) {
        public Aim(Vec3 at, boolean strikes, Optional<Refusal> refusal) {
            this(at, strikes, refusal, false);
        }

        /* ** Whether water is what a refusal for reach comes of, so that it names the water; {@code reach} is the
        /* shot's. */
        public boolean waterStopped(long reach) {
            return refusal.filter(why -> why.forReach() && (slowed || why.cutByWater(reach)))
                    .isPresent();
        }
    }

    private ChargeLauncher() {}

    /** Whether the launcher fires {@code item}: an explosive, a flare or a decoy. A thrown charge is thrown by hand. */
    public static boolean takes(Consumable item) {
        return LooseCharges.isLoose(item) || item == Consumable.THROWN_FLARE || item == Consumable.THROWN_DECOY;
    }

    /** Whether a use of {@code item} by {@code player} fires it: from the operator's seat. */
    static boolean fires(Player player, Consumable item) {
        return takes(item) && player.getVehicle() instanceof PodEntity pod && PodSeat.isOperator(pod, player);
    }

    /**
     * Where {@code item} would go, fired from {@code pod} along {@code operator}'s look. Both sides; loads no chunk.
     */
    public static Aim aim(PodEntity pod, Player operator, Consumable item) {
        boolean explosive = LooseCharges.isLoose(item);
        LauncherTuning tuning = LauncherTuning.DEFAULT;
        Level level = pod.level();
        Vec3 from = muzzle(pod, operator);
        double reach = reach(level, from);
        Vec3 at = from;
        Vec3 speed = launchSpeed(operator);
        boolean wet = false;
        boolean slowed = false;
        // Where it struck something on its way, or null.
        Vec3 strike = null;
        for (int tick = 0; tick < LOOK_AHEAD_TICKS; tick++) {
            slowed |= wet;
            speed = speed.add(0, -GRAVITY, 0).scale(wet ? tuning.waterKeeps() : AIR_KEEPS);
            Vec3 next = at.add(speed);
            if (next.distanceTo(from) > reach) {
                // The last step is cut at the reach, so a wall just inside it still counts.
                next = at.add(speed.normalize().scale(Math.max(0, reach - at.distanceTo(from))));
            }
            if (!LoadedBlocks.isLoaded(level, BlockPos.containing(next))) {
                break;
            }
            BlockHitResult hit =
                    level.clip(new ClipContext(at, next, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, operator));
            boolean lands = hit.getType() == HitResult.Type.BLOCK;
            Vec3 end = lands ? hit.getLocation() : next;
            // A charge that has struck something is followed to where it drops; a flare or a decoy turns back off
            // everything in its way but its own pod.
            EntityHitResult struck =
                    strike == null || !explosive ? struck(level, pod, operator, at, end, margin(tick + 1)) : null;
            if (struck != null) {
                if (explosive && !PodCharge.isCreature(struck.getEntity())) {
                    return new Aim(struck.getLocation(), false, Optional.of(Refusal.IN_THE_WAY));
                }
                // It turns back off the creature and drops: that is where it blasts, so the flight goes on from here.
                strike = struck.getLocation();
                at = strike;
                wet = touchesWater(level, at);
                speed = ThrownKitEntity.turnedBack(speed);
                continue;
            }
            if (lands && !explosive) {
                if (hit.getDirection() == Direction.UP) {
                    return new Aim(
                            end,
                            false,
                            item == Consumable.THROWN_FLARE
                                            && ThrownKitEntity.flareSpot(
                                                            level,
                                                            hit.getBlockPos().above())
                                                    .isEmpty()
                                    ? Optional.of(Refusal.NO_FOOTING)
                                    : Optional.empty());
                }
                // The flight reads the water where it struck, before it is put off the face.
                wet = touchesWater(level, end);
                at = ThrownKitEntity.offTheFace(end, hit.getDirection());
                speed = ThrownKitEntity.turnedBack(speed, hit.getDirection());
                continue;
            }
            if (lands) {
                if (strike == null) {
                    return new Aim(end, false, refusal(pod, item, hit));
                }
                return new Aim(
                        strike,
                        true,
                        hit.getDirection() != Direction.DOWN && reaches(site(item, hit), pod)
                                ? Optional.of(Refusal.TOO_CLOSE)
                                : Optional.empty());
            }
            if (next.distanceTo(from) >= reach - 1e-6) {
                break;
            }
            at = next;
            wet = touchesWater(level, at);
        }
        if (!explosive) {
            return new Aim(at, false, Optional.of(Refusal.NO_FLOOR), slowed);
        }
        return strike != null
                ? new Aim(strike, true, Optional.empty())
                : new Aim(at, false, Optional.of(Refusal.NO_TARGET), slowed);
    }

    /** Whether a round at {@code at} is in water as the flight reads it: any water its box reaches into. */
    private static boolean touchesWater(Level level, Vec3 at) {
        AABB box = RepairRegistry.THROWN_KIT.getDimensions().makeBoundingBox(at).deflate(0.001);
        for (BlockPos cell : BlockPos.betweenClosed(
                BlockPos.containing(box.getMinPosition()), BlockPos.containing(box.getMaxPosition()))) {
            FluidState fluid = level.getFluidState(cell);
            if (fluid.is(FluidTags.WATER) && cell.getY() + fluid.getHeight(level, cell) >= box.minY) {
                return true;
            }
        }
        return false;
    }

    private static double reach(Level level, Vec3 muzzle) {
        LauncherTuning tuning = LauncherTuning.DEFAULT;
        return touchesWater(level, muzzle) ? tuning.waterReach() : tuning.reachBlocks();
    }

    /**
     * The blocks a shot from {@code pod} may reach, as the refusals name it: less from a submerged muzzle. Both sides.
     */
    public static long reachBlocks(PodEntity pod, Player operator) {
        return Math.round(reach(pod.level(), muzzle(pod, operator)));
    }

    /**
     * What a charge flying from {@code at} to {@code end} strikes first, or null: the flight's own rule ({@code
     * Projectile.canHitEntity}), so a crewmate, an animal or another pod counts as a creature does.
     */
    private static @Nullable EntityHitResult struck(
            Level level, PodEntity pod, Player operator, Vec3 at, Vec3 end, float margin) {
        return ProjectileUtil.getEntityHitResult(
                level,
                operator,
                at,
                end,
                new AABB(at, end).inflate(1),
                entity -> entity.canBeHitByProjectile() && entity.getRootVehicle() != pod,
                margin);
    }

    /**
     * How near a flight passes something and strikes it in its {@code age}th tick, from 1 ({@code
     * ProjectileUtil.computeMargin}). As it grows, a step can start inside the margin of what the last one just missed,
     * and vanilla then finds no strike: the charge flies on through, and the aim says so.
     */
    private static float margin(int age) {
        return Math.clamp((age - 2) / MARGIN_TICKS, 0f, STRIKE_MARGIN);
    }

    private static ChargeSite site(Consumable charge, BlockHitResult hit) {
        return LooseCharges.siteFor(charge, hit.getBlockPos(), hit.getDirection(), ThrownKitTuning.DEFAULT);
    }

    private static Optional<Refusal> refusal(PodEntity pod, Consumable charge, BlockHitResult hit) {
        if (hit.getDirection() == Direction.DOWN) {
            return Optional.of(Refusal.ROOF);
        }
        ChargeSite site = site(charge, hit);
        if (reaches(site, pod)) {
            return Optional.of(Refusal.TOO_CLOSE);
        }
        return PodCharge.whyNot(pod.level(), LooseCharges.kindOf(charge), site).map(Refusal::of);
    }

    /** Whether a blast at {@code site} costs {@code pod} hull. */
    static boolean reaches(ChargeSite site, PodEntity pod) {
        return PodCharge.reachShare(site.volume(), pod.getBoundingBox(), RepairTuning.DEFAULT.chargeReach()) > 0;
    }

    private static Vec3 launchSpeed(Player operator) {
        return operator.getLookAngle().scale(LauncherTuning.DEFAULT.speed());
    }

    /** Where a charge leaves the hull: on the operator's line of sight, just inside the pod's box. */
    public static Vec3 muzzle(PodEntity pod, Player operator) {
        Vec3 eye = operator.getEyePosition();
        Vec3 look = operator.getLookAngle();
        AABB hull = pod.getBoundingBox();
        double across = hull.getXsize() + hull.getYsize() + hull.getZsize();
        // From outside back to the eye, so the first face met is the one the shot leaves by. An eye outside the box
        // (a cab turned in a tight bore) fires from the eye.
        return hull.contains(eye)
                ? hull.clip(eye.add(look.scale(across)), eye)
                        .map(face -> face.subtract(look.scale(INSIDE_THE_HULL)))
                        .orElse(eye)
                : eye;
    }

    /**
     * Why the server would not fire at {@code aim}: the aim's own refusal, or a chunk that ticks no entities, where a
     * charge would hang still and never land.
     */
    public static Optional<Refusal> refusal(ServerLevel level, Aim aim) {
        return aim.refusal()
                .or(() -> level.isPositionEntityTicking(BlockPos.containing(aim.at()))
                        ? Optional.empty()
                        : Optional.of(Refusal.UNREADY));
    }

    /**
     * Whether a flare landing at {@code aim} lights the pod where it stands now, by the creatures' own rule
     * ({@link DrawSources#flareReaches}): the Retained and the Tallies test the light at the pod. Both sides.
     */
    public static boolean coversPod(PodEntity pod, Aim aim) {
        return ThrownKitEntity.flareSpot(pod.level(), BlockPos.containing(aim.at()))
                .filter(spot -> DrawSources.flareReaches(
                        spot, ThrownKitTuning.DEFAULT.flare().keepOffBlocks(), pod.position()))
                .isPresent();
    }

    /**
     * Server only: fires {@code item} for {@code operator} of {@code pod}. Empty when it is away (the caller uses it
     * up), or why it was not fired.
     */
    static Optional<Component> fire(PodEntity pod, ServerPlayer operator, Consumable item) {
        ServerLevel level = operator.level();
        Aim aim = aim(pod, operator, item);
        Optional<Refusal> refusal = refusal(level, aim);
        if (refusal.isPresent()) {
            long reach = reachBlocks(pod, operator);
            return refusal.get().line(reach, aim.waterStopped(reach));
        }
        Vec3 from = muzzle(pod, operator);
        level.addFreshEntity(ThrownKitEntity.launched(level, pod, operator, item, from, launchSpeed(operator)));
        level.playSound(null, from.x, from.y, from.z, DeepSound.POD_LAUNCHER_FIRE.event(), SoundSource.PLAYERS, 1f, 1f);
        DrawSources.BANG.invoker().onBang(level, from);
        // action-bar: message.deepcharter.repair.launch_fired message.deepcharter.repair.launch_flare_away
        // action-bar: message.deepcharter.repair.launch_decoy_away
        operator.sendOverlayMessage(away(item));
        return Optional.empty();
    }

    /** What the operator's bar says of a shot that is away. */
    private static Component away(Consumable item) {
        if (item == Consumable.THROWN_FLARE) {
            return Component.translatable("message.deepcharter.repair.launch_flare_away");
        }
        if (item == Consumable.THROWN_DECOY) {
            return Component.translatable(
                    "message.deepcharter.repair.launch_decoy_away",
                    PodCharge.seconds(ThrownKitTuning.DEFAULT.decoy().noiseTicks()));
        }
        return Component.translatable(
                "message.deepcharter.repair.launch_fired", PodCharge.seconds(RepairTuning.DEFAULT.dropFuseTicks()));
    }

    /** The wait after a shot, on everything the launcher takes, shown on the hotbar as vanilla shows any. */
    static void reload(ServerPlayer operator) {
        for (Consumable item : Consumable.values()) {
            if (takes(item)) {
                operator.getCooldowns()
                        .addCooldown(new ItemStack(RepairRegistry.item(item)), LauncherTuning.DEFAULT.reloadTicks());
            }
        }
    }
}
