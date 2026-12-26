package io.github.pkeppeler.deepcharter.pod;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.creature.undertow.Undertow;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.sound.SoundPackets;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.OptionalInt;
import java.util.Set;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The limpets on a pod's hull (#921). Each sits on a {@link HullSpot}, knocks as it settles, and after a while cracks
 * the seal under it, which takes one level off what the hull's seals hold: the leak is {@link PodSeals}' own. Once the
 * cracks leave the seals short of the depth, the water presses in a while later and costs hull, for each that does.
 *
 * <p>All of them let go when the pod has been out of the water a few seconds, or when a sprint has made the hull hot,
 * which takes a radiator; one at a time comes off by the operator's arm ({@link HullArm}) or by a person on foot. Time
 * counts only while the pod is under water with a person aboard, so a parked pod is as its crew left it. A wreck has
 * none.
 *
 * <p>This attachment is the truth of it: it is saved, and crosses a breach with the pod. The creature on the hull is
 * its body ({@code Limpets}), made again where it is missing. Unreadable, it reads as no limpets: nothing cracks, and
 * none can settle.
 */
public final class PodLimpets {
    public static final int VERSION = 1;

    private static final int STEP_TICKS = 20;

    /** The mark of the chat line that says, at a player's first limpet, what it does and every way to be rid of it. */
    public static final Identifier FIRST_LIMPET_MARK =
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hint/first_limpet");

    /**
     * One limpet.
     *
     * @param held     seconds it has worked at the seal
     * @param cracksAt the seconds at which the seal cracks
     */
    public record Grip(HullSpot spot, int held, int cracksAt) {
        private static final Codec<HullSpot> SPOT = Codec.STRING.comapFlatMap(
                name -> {
                    for (HullSpot spot : HullSpot.values()) {
                        if (spot.name().equals(name)) {
                            return DataResult.success(spot);
                        }
                    }
                    return DataResult.error(() -> "no spot on a hull is called " + name);
                },
                HullSpot::name);
        static final Codec<Grip> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        SPOT.fieldOf("spot").forGetter(Grip::spot),
                        Codec.INT.fieldOf("held").forGetter(Grip::held),
                        Codec.INT.fieldOf("cracksAt").forGetter(Grip::cracksAt))
                .apply(instance, Grip::new));
        static final StreamCodec<ByteBuf, Grip> STREAM = StreamCodec.composite(
                HullSpot.STREAM,
                Grip::spot,
                ByteBufCodecs.VAR_INT,
                Grip::held,
                ByteBufCodecs.VAR_INT,
                Grip::cracksAt,
                Grip::new);

        public Grip {
            if (held < 0 || cracksAt < 1) {
                throw new IllegalArgumentException(
                        "a limpet's seconds are not negative, got " + held + " of " + cracksAt);
            }
        }

        /** Whether it has cracked the seal under it. */
        public boolean cracked() {
            return held >= cracksAt;
        }
    }

    /**
     * What is on a hull.
     *
     * @param grips the limpets on the hull, the longest there first, one to a spot
     * @param heat  seconds of sprint the hull has kept the heat of
     * @param dry   seconds the pod has been out of the water
     * @param leaked seconds on end that the cracks have left the seals short of the depth
     */
    public record State(List<Grip> grips, int heat, int dry, int leaked) {
        public static final State NONE = new State(List.of(), 0, 0, 0);
        public static final MapCodec<State> BODY = RecordCodecBuilder.mapCodec(instance -> instance.group(
                        Grip.CODEC.listOf().fieldOf("grips").forGetter(State::grips),
                        Codec.INT.fieldOf("heat").forGetter(State::heat),
                        Codec.INT.fieldOf("dry").forGetter(State::dry),
                        Codec.INT.fieldOf("leaked").forGetter(State::leaked))
                .apply(instance, State::new));
        public static final StreamCodec<ByteBuf, State> STREAM = StreamCodec.composite(
                Grip.STREAM.apply(ByteBufCodecs.list()),
                State::grips,
                ByteBufCodecs.VAR_INT,
                State::heat,
                ByteBufCodecs.VAR_INT,
                State::dry,
                ByteBufCodecs.VAR_INT,
                State::leaked,
                State::new);

        public State {
            grips = List.copyOf(grips);
            Set<HullSpot> taken = EnumSet.noneOf(HullSpot.class);
            for (Grip grip : grips) {
                if (!taken.add(grip.spot())) {
                    throw new IllegalArgumentException("two limpets on one spot of a hull: " + grip.spot());
                }
            }
            if (heat < 0 || dry < 0 || leaked < 0) {
                throw new IllegalArgumentException(
                        "a hull's seconds are not negative, got " + heat + ", " + dry + ", " + leaked);
            }
        }

        /** The seals that are cracked. */
        public int cracked() {
            return PodLimpets.cracked(grips);
        }

        /** This with {@code others} on the hull. */
        private State holding(List<Grip> others) {
            return new State(others, heat, dry, leaked);
        }

        /** Whether the water presses in at the cracks, and costs hull. */
        public boolean presses() {
            return leaked >= PodLimpetTuning.DEFAULT.pressSeconds();
        }

        /** Seconds until the next seal cracks; empty when none is left to. */
        public OptionalInt nextCrack() {
            return grips.stream()
                    .filter(grip -> !grip.cracked())
                    .mapToInt(grip -> grip.cracksAt() - grip.held())
                    .min();
        }
    }

    public static final AttachmentType<Versioned<State>> STATE = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "pod_limpets"),
            builder -> builder.persistent(Versioned.codec(VERSION, State.BODY))
                    .initializer(() -> Versioned.of(State.NONE))
                    .syncWith(Versioned.streamCodec(VERSION, State.STREAM), AttachmentSyncPredicate.all()));

    /** How the last limpet goes, or all of them at once. */
    private enum Shed {
        OFF("creature.deepcharter.limpets_none"),
        DRY("creature.deepcharter.limpets_dry"),
        HOT("creature.deepcharter.limpets_hot");

        private final String key;

        Shed(String key) {
            this.key = key;
        }
    }

    private PodLimpets() {}

    public static void init() {
        ArmPayload.register();
        PodEvents.AFTER_TICK.register(PodLimpets::afterTick);
        PodEvents.HULL_DEPLETED.register(PodLimpets::clear);
    }

    /** What is on the hull. Either side; nothing for a state that cannot be read. */
    public static State of(PodEntity pod) {
        return Versioned.readable(pod, STATE).orElse(State.NONE);
    }

    private static int cracked(List<Grip> grips) {
        return (int) grips.stream().filter(Grip::cracked).count();
    }

    /** Seconds of sprint that make this pod's hull too hot for a limpet; 0 when its radiator cannot. */
    public static int heatSeconds(PodEntity pod) {
        return PodLimpetTuning.DEFAULT.heatSeconds().get(PodComponents.effectiveTier(pod, ComponentTrack.RADIATOR));
    }

    /**
     * Rows that {@code pod} has to climb straight up into dry air, through nothing but water; empty where rock comes
     * first or the air is farther than {@link PodLimpetTuning#airRows()}. Water runs down a bore, so in the deeper
     * zones the nearest air is most of the layer up. Either side.
     */
    public static OptionalInt airAbove(PodEntity pod) {
        int feet = pod.getBlockY();
        BlockPos.MutableBlockPos cell = pod.blockPosition().mutable();
        for (int rows = Mth.ceil(pod.getBbHeight()); rows <= PodLimpetTuning.DEFAULT.airRows(); rows++) {
            BlockState state = pod.level().getBlockState(cell.setY(feet + rows));
            if (!state.getCollisionShape(pod.level(), cell).isEmpty()) {
                return OptionalInt.empty();
            }
            if (state.getFluidState().isEmpty()) {
                return OptionalInt.of(rows);
            }
        }
        return OptionalInt.empty();
    }

    /**
     * The spots a limpet can still take, each with open water beside it: none on a wreck, on a hull that has the most
     * it can, or where what is there cannot be read.
     */
    public static List<HullSpot> free(PodEntity pod) {
        if (Wrecks.isWreck(pod) || Versioned.readable(pod, STATE).isEmpty()) {
            return List.of();
        }
        List<Grip> grips = of(pod).grips();
        if (grips.size() >= PodLimpetTuning.DEFAULT.most()) {
            return List.of();
        }
        List<HullSpot> free = new ArrayList<>(List.of(HullSpot.values()));
        grips.forEach(grip -> free.remove(grip.spot()));
        free.removeIf(spot -> !spot.isOpen(pod));
        return free;
    }

    /**
     * Server only: a limpet seals onto {@code spot}, which must be {@link #free}. Everyone aboard hears it and is told,
     * in full the first time.
     */
    public static void settle(PodEntity pod, HullSpot spot) {
        if (!free(pod).contains(spot)) {
            throw new IllegalStateException("no limpet can settle on the " + spot + " of pod " + pod.getUUID());
        }
        List<ServerPlayer> told = new ArrayList<>();
        for (ServerPlayer player : riders(pod)) {
            // The chat line of a first one says it in full.
            if (explain(player)) {
                told.add(player);
            }
        }
        tellBlind(pod, Component.translatable("creature.deepcharter.limpet_settles"), told);
        PodLimpetTuning tuning = PodLimpetTuning.DEFAULT;
        State state = of(pod);
        List<Grip> grips = new ArrayList<>(state.grips());
        grips.add(new Grip(spot, 0, told.isEmpty() ? tuning.crackSeconds() : tuning.firstCrackSeconds()));
        write(pod, state.holding(grips));
        knock(pod);
    }

    /**
     * Tells {@code player} once ever what limpets do, to a hull and to a suit, and every way to be rid of one. True
     * when they had not been told.
     */
    public static boolean explain(ServerPlayer player) {
        if (!ReadMarks.isReadable(player) || ReadMarks.isRead(player, FIRST_LIMPET_MARK)) {
            return false;
        }
        ReadMarks.mark(player, FIRST_LIMPET_MARK);
        player.sendSystemMessage(Component.translatable(
                "creature.deepcharter.limpet_first",
                Component.keybind("key.attack"),
                Component.keybind("key.sprint"),
                Component.keybind("key.forward")));
        return true;
    }

    /** Server only: takes the limpet off {@code spot}, if one is there, and tells the crew. True when one was. */
    public static boolean pry(PodEntity pod, HullSpot spot) {
        State state = of(pod);
        List<Grip> left =
                state.grips().stream().filter(grip -> grip.spot() != spot).toList();
        if (left.size() == state.grips().size()) {
            return false;
        }
        if (left.isEmpty()) {
            shed(pod, state, Shed.OFF);
            return true;
        }
        write(pod, state.holding(left));
        tellBlind(pod, Component.translatable("creature.deepcharter.limpets_left", left.size()), List.of());
        return true;
    }

    /** The hull is clear of all that {@code state} had, and the crew is told, and whether that mended a leak. */
    private static void shed(PodEntity pod, State state, Shed how) {
        boolean mends = state.cracked() > 0 && PodSeals.pressureAt(pod) <= PodSeals.tierSeal(pod);
        write(pod, State.NONE);
        tell(pod, Component.translatable(mends ? how.key + "_mends" : how.key));
    }

    private static void clear(PodEntity pod) {
        if (!of(pod).equals(State.NONE)) {
            write(pod, State.NONE);
        }
    }

    private static void write(PodEntity pod, State state) {
        pod.setAttached(STATE, Versioned.of(state));
    }

    private static void afterTick(PodEntity pod) {
        if (pod.tickCount % STEP_TICKS != 0) {
            return;
        }
        State state = of(pod);
        if (!state.grips().isEmpty()) {
            second(pod, state);
        }
    }

    /** One second of the limpets on {@code pod}. */
    private static void second(PodEntity pod, State state) {
        if (Wrecks.isWreck(pod) || pod.level().getDifficulty() == Difficulty.PEACEFUL) {
            write(pod, State.NONE);
            return;
        }
        PodLimpetTuning tuning = PodLimpetTuning.DEFAULT;
        boolean wet = pod.isInWater();
        int dry = wet ? 0 : state.dry() + 1;
        int hot = heatSeconds(pod);
        int heat = hot > 0 && PodSprint.hot(pod) ? state.heat() + 1 : Math.max(0, state.heat() - 1);
        if (dry >= tuning.drySeconds() || (hot > 0 && heat >= hot)) {
            shed(pod, state, dry >= tuning.drySeconds() ? Shed.DRY : Shed.HOT);
            return;
        }
        // Those on the hull lie still while the Undertow is awake round it.
        boolean works =
                wet && !Undertow.stirsRound(pod) && pod.getPassengers().stream().anyMatch(Player.class::isInstance);
        List<Grip> grips = works
                ? state.grips().stream()
                        .map(grip -> new Grip(grip.spot(), grip.held() + 1, grip.cracksAt()))
                        .toList()
                : state.grips();
        int lacking = shortBy(pod, grips);
        int leaked = !works ? state.leaked() : lacking == 0 ? 0 : state.leaked() + 1;
        State now = new State(grips, heat, dry, leaked);
        if (!now.equals(state)) {
            write(pod, now);
        }
        if (!works) {
            return;
        }
        if (now.cracked() > state.cracked()) {
            knock(pod);
            tellBlind(
                    pod,
                    Component.translatable(
                            lacking > 0
                                    ? "creature.deepcharter.limpet_cracks"
                                    : "creature.deepcharter.limpet_cracks_holds"),
                    List.of());
        }
        if (now.presses() && !state.presses()) {
            knock(pod);
            tellBlind(pod, Component.translatable("creature.deepcharter.limpet_presses"), List.of());
        }
        if (now.presses()) {
            HullLosses.take(pod, HullCause.LIMPETS, lacking * tuning.hullPerSecond());
        }
    }

    /**
     * How many of the cracks leave the seals short of the depth: a hull that holds more than the depth asks has some to
     * spare, and one that leaked before a limpet came is short by every crack.
     */
    private static int shortBy(PodEntity pod, List<Grip> grips) {
        int cracked = cracked(grips);
        int left = PodSeals.tierSeal(pod) - cracked;
        return Math.clamp(PodSeals.pressureAt(pod) - left, 0, cracked);
    }

    /** Whether the cracks cost the crew something at this depth: air, and hull once the water presses in. */
    public static boolean leaks(PodEntity pod) {
        return shortBy(pod, of(pod).grips()) > 0;
    }

    /** Whether a hand on foot has room to get at one that is on the hull. Either side. */
    public static boolean inReach(PodEntity pod) {
        return of(pod).grips().stream().anyMatch(grip -> grip.spot().hasRoom(pod));
    }

    private static List<ServerPlayer> riders(PodEntity pod) {
        return pod.getPassengers().stream()
                .filter(ServerPlayer.class::isInstance)
                .map(ServerPlayer.class::cast)
                .toList();
    }

    /** Heard through the hull by everyone aboard, at their ears, on the slider of the cab's own warnings. */
    private static void knock(PodEntity pod) {
        for (ServerPlayer player : riders(pod)) {
            SoundPackets.playTo(player, DeepSound.CREATURE_LIMPET_KNOCK, SoundSource.UI);
        }
    }

    private static void tell(PodEntity pod, Component line) {
        for (ServerPlayer player : riders(pod)) {
            // action-bar: creature.deepcharter.limpets_none creature.deepcharter.limpets_none_mends
            // action-bar: creature.deepcharter.limpets_dry creature.deepcharter.limpets_dry_mends
            // action-bar: creature.deepcharter.limpets_hot creature.deepcharter.limpets_hot_mends
            player.sendOverlayMessage(line);
        }
    }

    /**
     * Tells the riders who do not see the pod's gauges, but for {@code told}: the action bar lies over the gauges,
     * which say it already.
     */
    private static void tellBlind(PodEntity pod, Component line, List<ServerPlayer> told) {
        for (ServerPlayer player : riders(pod)) {
            if (!PodSeat.showsPodStatus(pod, player) && !told.contains(player)) {
                // action-bar: creature.deepcharter.limpet_settles creature.deepcharter.limpets_left
                // action-bar: creature.deepcharter.limpet_presses
                // action-bar: creature.deepcharter.limpet_cracks creature.deepcharter.limpet_cracks_holds
                player.sendOverlayMessage(line);
            }
        }
    }
}
