package io.github.pkeppeler.deepcharter.creature.recovery;

import com.google.common.collect.MapMaker;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.creature.DrawSources;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.layer.CheckpointPresence;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.HullSpot;
import io.github.pkeppeler.deepcharter.pod.PodCargo;
import io.github.pkeppeler.deepcharter.pod.PodCharge;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodHolds;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.pod.PodSeats;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.PodTroubles;
import io.github.pkeppeler.deepcharter.repair.RepairTuning;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.sound.SoundPackets;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * The Recovery units (#930): sends one to a pod or a person, keeps the pod it holds in its place, and tells the crew.
 * What brings one is {@link RecoveryDraw}'s. Server thread only, but
 * for what the grip says ({@link RecoveryGrip}).
 */
public final class RecoveryUnits {
    /** Why none comes to a pod. */
    public enum Refusal {
        /** Nobody aboard who can be robbed: an empty pod, or one that a creative player or a spectator minds. */
        NOBODY,
        /** Something else has hold of it ({@link PodHolds}): one trouble at a time. */
        HELD,
        /** In another trouble that asks for the crew now ({@link PodTroubles}), or a person's like. */
        BUSY,
        /** On no charter, so there is nobody to bill. */
        NO_CHARTER,
        /** No power: a dry tank is trouble enough. */
        NO_POWER,
        WRECK,
        /** No ore in the hold, or a hold this build cannot read. */
        NO_ORE,
        /** It tows or is towed: what hangs on the cable would be held with it. */
        TOW,
        /** Another crew's pod is under it: a held pod would shut their way up. */
        OVER_A_CREW,
        /** One is on it or on its way. */
        TAKEN,
        /** In a light tower's light. */
        LIGHT,
        /** In Checkpoint's hall, where the wardens wave a crew through. */
        CHECKPOINT,
        /** A chassis with no plate known to clamp. */
        CHASSIS,
        /** On foot, with too little of the suit or of their breath left. */
        SHORT_OF_AIR
    }

    /** The unit on each pod or person that is held, by identity: a pod's copy at a crossing shares its id. */
    private static final Map<Entity, RecoveryUnit> HELD =
            new MapMaker().weakKeys().weakValues().makeMap();
    /** The unit on its way to each. */
    private static final Map<Entity, RecoveryUnit> COMING =
            new MapMaker().weakKeys().weakValues().makeMap();

    private static final PodHolds.Hold HOLD = PodHolds.register("a Recovery unit", RecoveryUnits::holds);

    /** Blocks a held body may be from where it was taken hold of. */
    private static final double SLACK_BLOCKS = 2;

    /** Farther than any part of a hull is from the unit on it, for the search round a blast. */
    private static final double HULL_BLOCKS = 6;

    private RecoveryUnits() {}

    public static void init() {
        RecoveryGrip.init();
        RecoveryDraw.init();
        PodEvents.AFTER_TICK.register(RecoveryUnits::keepInPlace);
        PodEvents.CAN_MOUNT.register((pod, passenger) -> mayBoard(passenger));
        ServerTickEvents.END_SERVER_TICK.register(RecoveryUnits::freeTheLeftBehind);
        ServerPlayerEvents.LEAVE.register(person -> unitOn(person).ifPresent(RecoveryUnit::drop));
        PodCharge.BLASTED.register((level, volume, gas) -> blasted(level, volume));
    }

    /** Why no unit comes to {@code pod} now; empty for one that it may come to. */
    // test-seam: the tests read why none comes
    public static Optional<Refusal> refusal(ServerLevel level, PodEntity pod) {
        return refusal(level, new PodMark(pod));
    }

    /** Why no unit comes to {@code person} on foot now; empty for one that it may come to. */
    // test-seam: the tests read why none comes
    public static Optional<Refusal> refusal(ServerLevel level, ServerPlayer person) {
        return refusal(level, new PersonMark(person));
    }

    static Optional<Refusal> refusal(ServerLevel level, RecoveryMark mark) {
        return mark.refusal(level)
                .or(() -> unitOn(mark.body()).isPresent() || isComing(mark.body())
                        ? Optional.of(Refusal.TAKEN)
                        : Optional.empty());
    }

    /** Whether a unit is on its way to {@code body}. */
    private static boolean isComing(Entity body) {
        return Optional.ofNullable(COMING.get(body))
                .filter(unit -> unit.comesFor(body))
                .isPresent();
    }

    /** Whether {@code pod} has somebody aboard who can be robbed. */
    static boolean isMinded(PodEntity pod) {
        Player minding = PodSeats.onWatch(pod);
        return minding != null && !minding.isCreative() && !minding.isSpectator();
    }

    /**
     * Why a unit has no business with {@code pod}, whoever is aboard and whatever it holds: asked before one is
     * sent, as it clamps, and
     * for as long as it holds.
     */
    static Optional<Refusal> barred(ServerLevel level, PodEntity pod) {
        if (Wrecks.isWreck(pod)) {
            return Optional.of(Refusal.WRECK);
        }
        if (otherHolder(pod).isPresent()) {
            return Optional.of(Refusal.HELD);
        }
        if (PodTroubles.any(pod)) {
            return Optional.of(Refusal.BUSY);
        }
        if (PodComponents.ownerCharter(pod).isEmpty()) {
            return Optional.of(Refusal.NO_CHARTER);
        }
        if (!PodEvents.isPowered(pod)) {
            return Optional.of(Refusal.NO_POWER);
        }
        if (!HullSpot.knows(pod.chassis())) {
            return Optional.of(Refusal.CHASSIS);
        }
        if (PodTowing.isTowed(pod) || PodTowing.isTowing(pod)) {
            return Optional.of(Refusal.TOW);
        }
        if (DrawSources.inTowerLight(level, pod.position())) {
            return Optional.of(Refusal.LIGHT);
        }
        if (CheckpointPresence.isIn(level, pod.blockPosition())) {
            return Optional.of(Refusal.CHECKPOINT);
        }
        return isOverACrew(level, pod) ? Optional.of(Refusal.OVER_A_CREW) : Optional.empty();
    }

    /** What else holds {@code pod}. */
    static Optional<String> otherHolder(PodEntity pod) {
        return PodHolds.holderBut(HOLD, pod);
    }

    private static boolean isOverACrew(ServerLevel level, PodEntity pod) {
        AABB box = pod.getBoundingBox();
        AABB under = new AABB(
                box.minX, box.minY - RecoveryTuning.DEFAULT.way().crewBelow(), box.minZ, box.maxX, box.minY, box.maxZ);
        // entity-query: a few rows under a pod with a crew, so in its own ticking chunks
        return !level.getEntitiesOfClass(PodEntity.class, under, other -> other != pod && hasCrew(other))
                .isEmpty();
    }

    /**
     * Sends a unit to {@code pod}, unless there is a {@link #refusal} or no open way to it; the crew hears it and is
     * told, each what their own seat can do.
     */
    // test-seam: the tests of a visit send their own
    public static Optional<RecoveryUnit> send(ServerLevel level, PodEntity pod) {
        return send(level, new PodMark(pod));
    }

    /** Sends a unit to {@code person} on foot, as to a pod. */
    // test-seam: the tests of a visit send their own
    public static Optional<RecoveryUnit> send(ServerLevel level, ServerPlayer person) {
        return send(level, new PersonMark(person));
    }

    static Optional<RecoveryUnit> send(ServerLevel level, RecoveryMark mark) {
        if (refusal(level, mark).isPresent()) {
            return Optional.empty();
        }
        Optional<List<BlockPos>> way = RecoveryWay.from(level, mark.body(), new Starts(level, mark.body()));
        if (way.isEmpty()) {
            return Optional.empty();
        }
        RecoveryUnit unit = CreatureRegistry.RECOVERY_UNIT.create(level, EntitySpawnReason.EVENT);
        if (unit == null) {
            throw new IllegalStateException("The Recovery unit could not be created in "
                    + level.dimension().identifier());
        }
        unit.come(mark, way.get());
        level.addFreshEntity(unit);
        COMING.put(mark.body(), unit);
        tellComing(mark);
        return Optional.of(unit);
    }

    /**
     * Where one may start: ticking ground, clear of everybody and out of their plain sight. For one search, which has
     * only so many looks: a line of sight for each of thousands of cells would hold the server up.
     */
    private static final class Starts implements Predicate<BlockPos> {
        /** The most cells that are looked at from where people stand. */
        private static final int MOST_LOOKS = 48;
        /** One cell in so many is, along whichever axis a way runs, so that the looks do not go into one corner. */
        private static final int LOOK_EVERY = 4;

        private final ServerLevel level;
        /** Everybody who is near enough to any cell of the search. */
        private final List<ServerPlayer> people;

        private int looks;

        Starts(ServerLevel level, Entity body) {
            this.level = level;
            RecoveryTuning.Way tuning = RecoveryTuning.DEFAULT.way();
            double reach = tuning.maxSteps() + tuning.hiddenBlocks();
            people = level.players().stream()
                    .filter(EntitySelector.NO_SPECTATORS)
                    .filter(person -> person.distanceToSqr(body) < reach * reach)
                    .toList();
        }

        @Override
        public boolean test(BlockPos cell) {
            if (!level.isPositionEntityTicking(cell)) {
                return false;
            }
            RecoveryTuning.Way tuning = RecoveryTuning.DEFAULT.way();
            Vec3 at = Vec3.atCenterOf(cell);
            double nearest = Double.MAX_VALUE;
            for (ServerPlayer person : people) {
                nearest = Math.min(nearest, person.getEyePosition().distanceToSqr(at));
            }
            if (nearest >= tuning.hiddenBlocks() * tuning.hiddenBlocks()) {
                return true;
            }
            if (nearest < tuning.clearBlocks() * tuning.clearBlocks()
                    || Math.floorMod(cell.getX() + cell.getY() + cell.getZ(), LOOK_EVERY) != 0
                    || looks >= MOST_LOOKS) {
                return false;
            }
            looks++;
            return people.stream()
                    .filter(person -> person.getEyePosition().distanceTo(at) < tuning.hiddenBlocks())
                    .noneMatch(person -> sees(level, person, at));
        }
    }

    private static boolean sees(ServerLevel level, ServerPlayer person, Vec3 at) {
        return level.clip(new ClipContext(
                                person.getEyePosition(),
                                at,
                                ClipContext.Block.COLLIDER,
                                ClipContext.Fluid.NONE,
                                person))
                        .getType()
                == HitResult.Type.MISS;
    }

    /** The unit that holds {@code body}. Server only. */
    static Optional<RecoveryUnit> unitOn(Entity body) {
        return Optional.ofNullable(HELD.get(body)).filter(unit -> unit.holds() == body);
    }

    /** Whether a unit has {@code person} in its shackle. Server only. */
    public static boolean shackles(ServerPlayer person) {
        return unitOn(person).isPresent();
    }

    private static boolean mayBoard(Entity passenger) {
        if (!(passenger instanceof ServerPlayer person) || !shackles(person)) {
            return true;
        }
        // action-bar: creature.deepcharter.recovery_shackled
        person.sendOverlayMessage(Component.translatable(
                "creature.deepcharter.recovery_shackled",
                unitOn(person).orElseThrow().blowsLeft()));
        return false;
    }

    /**
     * Takes the shackle off everybody whose unit is gone, unloaded or stands still in a chunk that does not tick. It
     * goes by the shackle itself: nothing else is sure to remember a unit that went without a word.
     */
    private static void freeTheLeftBehind(MinecraftServer server) {
        for (ServerPlayer person : server.getPlayerList().getPlayers()) {
            if (Shackle.isOn(person) && !shackles(person)) {
                Shackle.takeOff(person);
            }
        }
    }

    /** Whether {@code body} is so far from where it was held that something took it there, a teleporter say. */
    static boolean isTakenOff(Entity body, Vec3 heldAt) {
        return body.position().distanceToSqr(heldAt) > SLACK_BLOCKS * SLACK_BLOCKS;
    }

    static int seconds(int ticks) {
        return Mth.positiveCeilDiv(ticks, 20);
    }

    /**
     * Whether a unit holds {@code pod}: it stands where it is, burns nothing, and its drill key cuts the clamp in place
     * of rock. Either side.
     */
    public static boolean holds(PodEntity pod) {
        return pod.level().isClientSide()
                ? RecoveryGrip.of(pod).isPresent()
                : unitOn(pod).isPresent();
    }

    /** The operator's arm takes the clamp off {@code pod}. False when nothing holds it. */
    public static boolean pry(PodEntity pod) {
        Optional<RecoveryUnit> unit = unitOn(pod);
        if (unit.isEmpty() || !(pod.level() instanceof ServerLevel level)) {
            return false;
        }
        unit.get().letGo(level);
        return true;
    }

    /**
     * Where a unit is that holds {@code pod} at {@code spot}: on the face of the pod's box, so that a hand on foot
     * meets it before the pod, and on a side or the back with its middle at the plate. Either side.
     */
    public static Vec3 seatOn(PodEntity pod, HullSpot spot) {
        Vec3 hold = spot.hold(pod);
        return spot == HullSpot.TOP ? hold : hold.subtract(0, CreatureRegistry.RECOVERY_UNIT.getHeight() / 2, 0);
    }

    static void hold(RecoveryMark mark, RecoveryUnit unit) {
        COMING.remove(mark.body(), unit);
        HELD.put(mark.body(), unit);
    }

    static void free(RecoveryMark mark, RecoveryUnit unit) {
        COMING.remove(mark.body(), unit);
        if (HELD.remove(mark.body(), unit)) {
            mark.release();
        }
    }

    /** After the pod's own tick: it is where the clamp has it, unless the unit has to let go of it there. */
    private static void keepInPlace(PodEntity pod) {
        Optional<RecoveryUnit> unit = unitOn(pod).filter(on -> !on.check());
        if (unit.isEmpty()) {
            // A unit whose chunk unloads is gone without a word, so the pod takes the grip off itself.
            RecoveryGrip.write(pod, Optional.empty());
            return;
        }
        pod.setDeltaMovement(Vec3.ZERO);
        pod.setPos(unit.get().heldAt());
        pod.setFlying(false);
        pod.setStraining(false);
    }

    /** A blast breaks what it reaches, and what holds a pod that it reaches. */
    private static void blasted(ServerLevel level, AABB volume) {
        double reach = RepairTuning.DEFAULT.chargeReach();
        // entity-query: round a blast that has just gone off, so in ticking chunks
        for (RecoveryUnit unit : level.getEntities(
                CreatureRegistry.RECOVERY_UNIT, volume.inflate(reach + HULL_BLOCKS), RecoveryUnit::isAlive)) {
            Entity held = unit.holds();
            if (isReached(volume, unit) || (held != null && isReached(volume, held))) {
                unit.breakApart(level, Optional.empty());
            }
        }
    }

    private static boolean isReached(AABB volume, Entity body) {
        return PodCharge.reachShare(volume, body.getBoundingBox(), RepairTuning.DEFAULT.chargeReach()) > 0;
    }

    static boolean hasCrew(PodEntity pod) {
        return pod.hasPassenger(ServerPlayer.class::isInstance);
    }

    /** How many ores {@code cargo} holds. The locked slots of a strongbox are not among them. */
    static int ores(PodCargo cargo) {
        return cargo.entries().stream()
                .mapToInt(entry -> entry.stack().getCount())
                .sum();
    }

    /** The hold's slot with its cheapest ore, the first of equals; -1 with none. */
    static int cheapest(PodCargo cargo) {
        int found = -1;
        int least = Integer.MAX_VALUE;
        for (int slot = 0; slot < cargo.reach(); slot++) {
            Optional<OreType> ore = OreRegistry.typeOf(cargo.stackAt(slot));
            if (ore.isPresent() && ore.get().value() < least) {
                least = ore.get().value();
                found = slot;
            }
        }
        return found;
    }

    static List<ServerPlayer> riders(PodEntity pod) {
        return pod.getPassengers().stream()
                .filter(ServerPlayer.class::isInstance)
                .map(ServerPlayer.class::cast)
                .toList();
    }

    /** What a rider can do about one: their seat, or that of an operator who minds the pod alone. */
    private enum Answer {
        DRILL("pilot"),
        ARM("operator"),
        PING("navigator"),
        GET_OUT("rider"),
        STRIKE("foot");

        private final String key;

        Answer(String key) {
            this.key = key;
        }

        static Answer of(Entity body, ServerPlayer person) {
            return body instanceof PodEntity pod ? ofRider(pod, person) : STRIKE;
        }

        private static Answer ofRider(PodEntity pod, ServerPlayer rider) {
            return PodSeat.find(pod, rider)
                    .map(seat -> switch (seat) {
                        case PILOT -> DRILL;
                        case NAVIGATOR -> PING;
                        case OPERATOR -> ARM;
                    })
                    .orElse(GET_OUT);
        }

        /** The {@code creature.deepcharter.recovery_<line>} line for this seat, with the key that answers. */
        Component line(String line) {
            String full = "creature.deepcharter.recovery_" + line + "_" + key;
            return switch (this) {
                case DRILL -> Component.translatable(full, Component.keybind("key.sprint"));
                case ARM -> Component.translatable(full, Component.keybind("key.attack"));
                case STRIKE ->
                    Component.translatable(full, RecoveryTuning.DEFAULT.clamp().blows());
                case PING, GET_OUT -> Component.translatable(full);
            };
        }

        /** What it does and what this seat can do, for a player's first. */
        Component first() {
            return switch (this) {
                case DRILL ->
                    Component.translatable(
                            "creature.deepcharter.recovery_first_pilot",
                            Component.keybind("key.sprint"),
                            Money.format(RecoveryPrices.fee()));
                case ARM ->
                    Component.translatable(
                            "creature.deepcharter.recovery_first_operator",
                            Component.keybind("key.attack"),
                            Money.format(RecoveryPrices.fee()));
                case PING ->
                    Component.translatable(
                            "creature.deepcharter.recovery_first_navigator", Money.format(RecoveryPrices.fee()));
                case GET_OUT ->
                    Component.translatable(
                            "creature.deepcharter.recovery_first_rider", Money.format(RecoveryPrices.fee()));
                case STRIKE ->
                    Component.translatable(
                            "creature.deepcharter.recovery_first_foot",
                            RecoveryTuning.DEFAULT.clamp().blows(),
                            Money.format(RecoveryPrices.fee()));
            };
        }

        /** The mark of the chat line that says, at a player's first unit, what it does and what this seat can do. */
        Identifier mark() {
            return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hint/first_recovery_" + key);
        }
    }

    private static void tellComing(RecoveryMark mark) {
        for (ServerPlayer rider : mark.people()) {
            Answer answer = Answer.of(mark.body(), rider);
            // At their ears: it starts farther off than a sound at its place carries.
            SoundPackets.playTo(rider, DeepSound.CREATURE_RECOVERY_CHIME, SoundSource.HOSTILE, 1f);
            // action-bar: creature.deepcharter.recovery_comes_pilot creature.deepcharter.recovery_comes_operator
            // action-bar: creature.deepcharter.recovery_comes_navigator creature.deepcharter.recovery_comes_rider
            // action-bar: creature.deepcharter.recovery_comes_foot
            rider.sendOverlayMessage(answer.line("comes"));
        }
    }

    /** Tells whoever it is the first for what it does and what they can do about it. */
    static void tellFirst(RecoveryMark mark) {
        for (ServerPlayer rider : mark.people()) {
            Answer answer = Answer.of(mark.body(), rider);
            if (ReadMarks.isReadable(rider) && !ReadMarks.isRead(rider, answer.mark())) {
                ReadMarks.mark(rider, answer.mark());
                rider.sendSystemMessage(answer.first());
            }
        }
    }

    /** Everyone aboard but whoever has the pod's readout, which says it itself and lies under the action bar. */
    static void tellClamped(PodEntity pod) {
        for (ServerPlayer rider : riders(pod)) {
            if (!PodSeat.showsPodStatus(pod, rider)) {
                // action-bar: creature.deepcharter.recovery_clamps_pilot creature.deepcharter.recovery_clamps_operator
                // action-bar: creature.deepcharter.recovery_clamps_navigator creature.deepcharter.recovery_clamps_rider
                rider.sendOverlayMessage(Answer.of(pod, rider).line("clamps"));
            }
        }
    }

    static void tell(RecoveryMark mark, Component line) {
        for (ServerPlayer rider : mark.people()) {
            // action-bar: creature.deepcharter.recovery_gives_up creature.deepcharter.recovery_less
            // action-bar: creature.deepcharter.recovery_takes creature.deepcharter.recovery_foot_takes
            // action-bar: creature.deepcharter.recovery_foot_off
            // action-bar: creature.deepcharter.recovery_let_go creature.deepcharter.recovery_foot_let_go
            // action-bar: creature.deepcharter.recovery_off creature.deepcharter.recovery_broken
            // action-bar: creature.deepcharter.recovery_won_back creature.deepcharter.recovery_spilled
            rider.sendOverlayMessage(line);
        }
    }

    /**
     * Bills {@code payer} for {@code taken} from {@code body}, and gives the receipt to all of {@code robbed}, wherever
     * they are now, and, in the chat of whoever is aboard
     * {@code body} or on foot near it.
     */
    static void bill(Entity body, Optional<CharterId> payer, List<ItemStack> taken, Set<UUID> robbed) {
        Map<Item, Integer> counts = new LinkedHashMap<>();
        taken.forEach(ore -> counts.merge(ore.getItem(), ore.getCount(), Integer::sum));
        MutableComponent goods = Component.empty();
        counts.forEach((ore, count) -> {
            if (!goods.getSiblings().isEmpty()) {
                goods.append(", ");
            }
            goods.append(Component.translatable(
                    "creature.deepcharter.recovery_goods", count, new ItemStack(ore).getHoverName()));
        });
        double near = RecoveryTuning.DEFAULT.clamp().wonBackBlocks();
        if (body.level() instanceof ServerLevel level) {
            long fee = payer.map(charter -> RecoveryPrices.bill(level.getServer(), charter))
                    .orElse(0L);
            Component receipt = receipt(goods, fee);
            level.getServer().getPlayerList().getPlayers().stream()
                    .filter(person -> robbed.contains(person.getUUID())
                            || person.getVehicle() == body
                            || (person.level() == level
                                    && !person.isPassenger()
                                    && person.distanceToSqr(body) <= near * near))
                    .forEach(person -> person.sendSystemMessage(receipt));
        }
    }

    private static Component receipt(Component goods, long fee) {
        if (fee == 0) {
            return Component.translatable(
                    "creature.deepcharter.recovery_receipt_none", goods, Money.format(0), Money.format(fee));
        }
        return fee < RecoveryPrices.fee()
                ? Component.translatable(
                        "creature.deepcharter.recovery_receipt_all", goods, Money.format(0), Money.format(fee))
                : Component.translatable(
                        "creature.deepcharter.recovery_receipt", goods, Money.format(0), Money.format(fee));
    }
}
