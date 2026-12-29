package io.github.pkeppeler.deepcharter.pod;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.PartLabel;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeTuning;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.UnaryOperator;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;

/**
 * What a pod is made of and whose it is: the owner charter and serial (such as {@code MOLE-0001}), and the parts installed in
 * it. Both live in one versioned attachment that is saved, synced to every client that tracks the pod, and carried across a
 * breach with the pod.
 *
 * <p>Parts change the pod through {@link PodStats#MODIFY} and nothing else: a part's effect is added in
 * {@link PodStats#BASE}, at the part's tier or the chassis' tier cap if that is lower, so the cap limits the part and never
 * what other features add to the same stat. A part stamped with another charter than the pod's owner is
 * void (SPEC section 6): it stays installed and does nothing. A pod with no owner has no charter whose parts count, so all
 * of its parts are void.
 *
 * <p>A pod is piloted by the owner charter's members, and by a player in no charter whose own Mole it is
 * ({@link #mayUse}, {@link PodEvents#CAN_MOUNT}). Anyone can refuel it ({@link PodFuel} asks nobody). Towing asks
 * {@link #mayAccess} ({@link PodTowing}). A pod with no owner, such as one spawned by a command, is anyone's.
 *
 * <p>The listeners run on every tick and on the client, so they never throw on an unreadable state: they log once, read it
 * as a pod with no parts, and refuse every pilot, because the owner is unknown. {@link #register} and {@link #install} are explicit changes and do throw.
 */
public final class PodComponents {
    public static final int VERSION = 1;

    /** A pod's owner charter and its serial number. */
    public record Registration(CharterId owner, String serial) {
        public static final Codec<Registration> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        CharterId.CODEC.fieldOf("owner").forGetter(Registration::owner),
                        Codec.STRING.fieldOf("serial").forGetter(Registration::serial))
                .apply(instance, Registration::new));
        public static final StreamCodec<ByteBuf, Registration> STREAM_CODEC = StreamCodec.composite(
                CharterId.STREAM_CODEC,
                Registration::owner,
                ByteBufCodecs.STRING_UTF8,
                Registration::serial,
                Registration::new);
    }

    /** The attachment's value: who owns the pod (unowned until {@link #register}) and the part installed on each track. */
    public record State(Optional<Registration> registration, Map<ComponentTrack, PartLabel> parts) {
        public static final State EMPTY = new State(Optional.empty(), Map.of());
        /** A saved tier beyond its track's best decodes to an error, so it reads as unreadable and never reaches a stats listener. */
        public static final MapCodec<State> BODY = RecordCodecBuilder.<State>mapCodec(instance -> instance.group(
                                Registration.CODEC
                                        .optionalFieldOf("registration")
                                        .forGetter(State::registration),
                                Codec.unboundedMap(ComponentTrack.CODEC, PartLabel.CODEC)
                                        .fieldOf("parts")
                                        .forGetter(State::parts))
                        .apply(instance, State::new))
                .flatXmap(State::validated, DataResult::success);

        public static final StreamCodec<ByteBuf, State> STREAM = StreamCodec.composite(
                ByteBufCodecs.optional(Registration.STREAM_CODEC),
                State::registration,
                ByteBufCodecs.map(
                        ignored -> new EnumMap<>(ComponentTrack.class),
                        ComponentTrack.STREAM_CODEC,
                        PartLabel.STREAM_CODEC),
                State::parts,
                State::new);

        public State {
            parts = Map.copyOf(parts);
        }

        private DataResult<State> validated() {
            for (Map.Entry<ComponentTrack, PartLabel> part : parts.entrySet()) {
                if (part.getValue().tier() > part.getKey().maxTier()) {
                    return DataResult.error(() -> "a " + part.getKey().id() + " part has tier "
                            + part.getValue().tier() + ", the best is "
                            + part.getKey().maxTier());
                }
            }
            return DataResult.success(this);
        }

        private State with(ComponentTrack track, PartLabel label) {
            Map<ComponentTrack, PartLabel> changed = new EnumMap<>(ComponentTrack.class);
            changed.putAll(parts);
            changed.put(track, label);
            return new State(registration, changed);
        }
    }

    public static final AttachmentType<Versioned<State>> STATE = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "pod_components"),
            builder -> builder.persistent(Versioned.codec(VERSION, State.BODY))
                    .initializer(() -> Versioned.of(State.EMPTY))
                    .syncWith(Versioned.streamCodec(VERSION, State.STREAM), AttachmentSyncPredicate.all()));

    /** The lore mark of a pod, saved and not synced: only the server reads it. */
    public static final AttachmentType<Versioned<PodLore>> LORE = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "pod_lore"),
            builder -> builder.persistent(Versioned.codec(PodLore.VERSION, PodLore.BODY, PodLore.BEFORE))
                    .initializer(() -> Versioned.of(PodLore.NONE)));

    /** The stats of each track. The other tracks move none: they are read through {@link #effectiveTier}. */
    private static final Map<ComponentTrack, List<PartAxis>> AXES = new EnumMap<>(ComponentTrack.class);

    static {
        AXES.put(ComponentTrack.DRILL, List.of(PartAxis.DRILL_TIME));
        AXES.put(ComponentTrack.HULL, List.of(PartAxis.MAX_HULL));
        AXES.put(ComponentTrack.ENGINE, List.of(PartAxis.ENGINE_POWER, PartAxis.HORIZONTAL_SPEED));
        AXES.put(ComponentTrack.FUEL_TANK, List.of(PartAxis.TANK_LITRES));
        AXES.put(ComponentTrack.CARGO_BAY, List.of(PartAxis.CARGO_SLOTS));
    }

    private PodComponents() {}

    public static void init() {
        PodStats.MODIFY.register(PodStats.BASE, PodComponents::applyParts);
        PodEvents.CAN_MOUNT.register(PodComponents::canMount);
    }

    /** The pod's owner and serial, or empty for a pod nobody owns. */
    public static Optional<Registration> registration(PodEntity pod) {
        return read(pod).registration();
    }

    /** The part installed on {@code track}, void or not. */
    public static Optional<PartLabel> partOf(PodEntity pod, ComponentTrack track) {
        return Optional.ofNullable(read(pod).parts().get(track));
    }

    /** The part of {@code track} on the pod, if it is stamped for {@code charter}. */
    public static Optional<PartLabel> partOf(PodEntity pod, ComponentTrack track, CharterId charter) {
        return partOf(pod, track).filter(label -> label.charter().equals(charter));
    }

    /**
     * The tier the pod gets from {@code track}: 0 for no part or a void one, and never above the chassis' cap. The scanner,
     * lights and radiator read this to know what they do.
     */
    public static int effectiveTier(PodEntity pod, ComponentTrack track) {
        State state = read(pod);
        PartLabel label = state.parts().get(track);
        if (label == null || !counts(state, label)) {
            return 0;
        }
        return cappedTier(pod, track, label);
    }

    /**
     * What the pod multiplies heat damage by: its radiator's share, 1.0 (stock) for none or a void or unreadable part
     * and lower for a better one, and its chassis' ({@link PodCrawler#heatShare}). All heat reads
     * it: lava, gas, a cutter in Company rock and a skid on a hot crust.
     */
    public static float radiatorRatio(PodEntity pod) {
        return UpgradeTuning.DEFAULT.ratio(ComponentTrack.RADIATOR, effectiveTier(pod, ComponentTrack.RADIATOR))
                * PodCrawler.heatShare(pod.chassis());
    }

    /** The one place a chassis' tier cap applies: the tier a counted part works at. */
    private static int cappedTier(PodEntity pod, ComponentTrack track, PartLabel label) {
        return Math.min(label.tier(), pod.chassis().cap(track));
    }

    /**
     * Server only: makes {@code owner} the pod's owner and gives the pod the next serial of its chassis. A pod is registered
     * once, so a second call throws.
     */
    public static void register(PodEntity pod, CharterId owner) {
        requireUnregistered(pod);
        String serial = Serials.get(requireServer(pod)).next(pod.chassis().id().toUpperCase(Locale.ROOT));
        change(pod, state -> new State(Optional.of(new Registration(owner, serial)), state.parts()));
        PodEvents.REGISTERED.invoker().onRegistered(pod, owner);
    }

    /**
     * Server only: makes {@code owner} the owner of a registered pod, which keeps its serial and parts (#2196). A pod
     * that is unregistered, unreadable or the owner's already is left alone. The hull keeps its share of the maximum:
     * a part that counts for one charter and not the other would otherwise mend the pod on the way back.
     */
    public static void transfer(PodEntity pod, CharterId owner) {
        requireServer(pod);
        registration(pod).filter(now -> !now.owner().equals(owner)).ifPresent(now -> {
            float hull = pod.hull();
            float maxHull = PodStats.of(pod).maxHull();
            change(pod, state -> new State(Optional.of(new Registration(owner, now.serial())), state.parts()));
            // A wreck has no hull to keep, and stays one.
            if (hull > 0f) {
                pod.setHull(hull * PodStats.of(pod).maxHull() / maxHull);
            }
        });
    }

    /**
     * Server only: marks the pod as the wreck of lore that {@code serial} is kept for ({@link
     * Serials#FAMOUS_PROSPECTOR}, {@link Serials#FAMOUS_HAULER}), for {@link #registerLoreWreck}.
     */
    public static void markLore(PodEntity pod, String serial) {
        requireServer(pod);
        Versioned.modifyOrThrow(pod, LORE, lore -> new PodLore(Optional.of(serial)));
    }

    /**
     * The serial kept for a wreck marked by {@link #markLore} that no restore has registered yet. Unreadable lore
     * reads as none (logged once).
     */
    public static Optional<String> loreSerial(PodEntity pod) {
        return Versioned.readable(pod, LORE).flatMap(PodLore::serial);
    }

    /** True for the story Prospector's wreck, which the Notes lead to, until a restore registers it. */
    public static boolean isFamousProspector(PodEntity pod) {
        return loreSerial(pod).filter(Serials.FAMOUS_PROSPECTOR::equals).isPresent();
    }

    /**
     * Server only: registers the marked wreck to {@code owner} under the serial kept for it and clears the mark. Throws
     * for a pod that is no marked wreck or is registered already, and on a second claim of the number on any pod.
     */
    public static void registerLoreWreck(PodEntity pod, CharterId owner) {
        MinecraftServer server = requireServer(pod);
        String serial = Versioned.orThrow(pod, LORE)
                .serial()
                .orElseThrow(() ->
                        new IllegalStateException("pod " + pod.getUUID() + " is a wreck that no serial is kept for"));
        requireUnregistered(pod);
        Serials.get(server).claim(serial);
        change(pod, state -> new State(Optional.of(new Registration(owner, serial)), state.parts()));
        Versioned.modifyOrThrow(pod, LORE, lore -> PodLore.NONE);
        PodEvents.REGISTERED.invoker().onRegistered(pod, owner);
    }

    private static void requireUnregistered(PodEntity pod) {
        if (Versioned.orThrow(pod, STATE).registration().isPresent()) {
            throw new IllegalStateException("pod " + pod.getUUID() + " is already registered");
        }
    }

    /**
     * Server only: installs the part in the stack, over the part of its track that is there, and returns that one. The stack is
     * left alone: whoever installs it takes it. A stack that is not a labelled part throws.
     *
     * <p>A part of another charter installs and then does nothing. Fuel and hull follow the change, see {@link #change}.
     */
    public static Optional<PartLabel> install(PodEntity pod, ItemStack stack) {
        requireServer(pod);
        ComponentTrack track = ComponentItems.trackOf(stack)
                .orElseThrow(() -> new IllegalArgumentException("not a pod part: " + stack));
        PartLabel label = ComponentItems.labelOf(stack)
                .orElseThrow(() -> new IllegalArgumentException("pod part has no label: " + stack));
        track.requirePartTier(label.tier());
        Optional<PartLabel> replaced =
                Optional.ofNullable(Versioned.orThrow(pod, STATE).parts().get(track));
        change(pod, state -> state.with(track, label));
        return replaced;
    }

    /**
     * As {@link #install}, and the part it replaces drops as an item at the pod. A tier 1 unit ({@code PartFitting})
     * and a tier 1 purchase fit through it: the only part either replaces is a void one of another charter, which is
     * not theirs to use up. A purchase over the charter's own part trades it in instead (#1661), with a plain {@link
     * #install}.
     */
    public static Optional<PartLabel> installAndDropReplaced(PodEntity pod, ItemStack stack) {
        Optional<PartLabel> replaced = install(pod, stack);
        ComponentTrack track = ComponentItems.trackOf(stack).orElseThrow();
        replaced.ifPresent(label -> dropPart(pod, track, label));
        return replaced;
    }

    /**
     * Server only: drops every part fitted to {@code pod} as an item at it, and returns their labels. For a path that
     * removes a pod and keeps its parts; the pod is left holding them, so the caller removes it.
     */
    public static List<PartLabel> dropParts(PodEntity pod) {
        List<PartLabel> dropped = new ArrayList<>();
        for (ComponentTrack track : ComponentTrack.values()) {
            partOf(pod, track).ifPresent(label -> {
                dropPart(pod, track, label);
                dropped.add(label);
            });
        }
        return dropped;
    }

    /** Server only: drops the part as an item at the pod. It stays until it is picked up: a part is never restocked. */
    public static void dropPart(PodEntity pod, ComponentTrack track, PartLabel label) {
        ItemEntity item = new ItemEntity(
                pod.level(),
                pod.getX(),
                pod.getY() + pod.getBbHeight(),
                pod.getZ(),
                ComponentItems.stackOf(track, label));
        item.setUnlimitedLifetime();
        pod.level().addFreshEntity(item);
    }

    /**
     * One track's part that {@link #moveBetterParts} moved, and the part it displaced on the target, which went back
     * to the source in its place (empty when the target had the stock part or none).
     */
    public record Moved(ComponentTrack track, PartLabel part, Optional<PartLabel> displaced) {}

    /**
     * The tracks on which {@code from} holds a part of {@code charter} that is better for {@code to} than the part
     * there: no part (the stock one or none), a void part of another charter, or a part of the charter of a lower tier.
     * Server only; changes nothing. Equal tiers stay where they are, and so does a part the target's chassis cannot
     * take.
     */
    private static List<Moved> betterParts(PodEntity from, PodEntity to, CharterId charter) {
        State source = Versioned.orThrow(from, STATE);
        State target = Versioned.orThrow(to, STATE);
        List<Moved> moves = new ArrayList<>();
        for (ComponentTrack track : ComponentTrack.values()) {
            PartLabel part = source.parts().get(track);
            // A part the target cannot take (the passive listener on a pod with no navigator seat, #1028) stays.
            if (part == null || !part.charter().equals(charter) || !to.chassis().takes(track)) {
                continue;
            }
            Optional<PartLabel> there = Optional.ofNullable(target.parts().get(track));
            // A part that only the smaller pod works in full stays: the bigger one is held to less on its track (#713).
            int cap = to.chassis().cap(track);
            if (part.tier() > cap && cap < from.chassis().cap(track)) {
                continue;
            }
            boolean better = there.map(own -> !own.charter().equals(charter) || own.tier() < part.tier())
                    .orElse(true);
            if (better) {
                moves.add(new Moved(track, part, there));
            }
        }
        return List.copyOf(moves);
    }

    /**
     * Server only: moves every part {@link #betterParts} names from {@code from} to {@code to}, and puts the part each
     * one displaces on {@code from} in its place, so no part drops or is lost and each keeps its charter and serial
     * (#1681). A track the target holds as well or better stays as it is on both pods, so {@code from} keeps its stock
     * parts where nothing came back. Fuel and hull follow on both pods, as for any change. Returns what moved.
     */
    public static List<Moved> moveBetterParts(PodEntity from, PodEntity to, CharterId charter) {
        requireServer(from);
        requireServer(to);
        if (from == to) {
            throw new IllegalArgumentException("a pod cannot move parts to itself: " + from.getUUID());
        }
        List<Moved> moves = betterParts(from, to, charter);
        if (moves.isEmpty()) {
            return moves;
        }
        change(to, state -> {
            Map<ComponentTrack, PartLabel> parts = new EnumMap<>(ComponentTrack.class);
            parts.putAll(state.parts());
            moves.forEach(move -> parts.put(move.track(), move.part()));
            return new State(state.registration(), parts);
        });
        change(from, state -> {
            Map<ComponentTrack, PartLabel> parts = new EnumMap<>(ComponentTrack.class);
            parts.putAll(state.parts());
            for (Moved move : moves) {
                move.displaced().ifPresentOrElse(own -> parts.put(move.track(), own), () -> parts.remove(move.track()));
            }
            return new State(state.registration(), parts);
        });
        return moves;
    }

    /**
     * Changes the state, and keeps what the pod holds while its stats move: a new tank keeps the litres (the stored percent is
     * rescaled, ADR 0010), and a bigger hull keeps the damage taken. Registering an owner can change the stats too, because
     * it makes the parts installed before it count.
     */
    private static void change(PodEntity pod, UnaryOperator<State> change) {
        PodStats before = PodStats.of(pod);
        Versioned.modifyOrThrow(pod, STATE, change);
        PodStats after = PodStats.of(pod);
        rescaleFuel(pod, before, after);
        if (pod.hull() > 0f) {
            // A pod with no hull left is a wreck (#67), and a part must not repair it. setHull holds the result to the
            // new maximum.
            pod.setHull(pod.hull() + Math.max(0f, after.maxHull() - before.maxHull()));
        }
        // A bay bears a share of its ore's weight, so the same ore weighs another amount in another bay.
        pod.cargo().weighAgain(pod);
    }

    /**
     * Keeps the litres in the tank when the tank size moves from {@code before} to {@code after}: the stored percent is of the new
     * size (ADR 0010). Does nothing when the size is the same. Server only, like every change to a pod.
     *
     * <p>{@code before} and {@code after} must both be this pod's {@code PodStats.of(pod)}, taken before and after the change.
     */
    public static void rescaleFuel(PodEntity pod, PodStats before, PodStats after) {
        Objects.requireNonNull(before, "before");
        Objects.requireNonNull(after, "after");
        if (after.tankLitres() != before.tankLitres()) {
            float full = PodTuning.DEFAULT.shell().fullFuel();
            pod.setFuel(Math.min(full, pod.fuel() * before.tankLitres() / after.tankLitres()));
        }
    }

    /** The stats a part of {@code track} moves; none for a track read through {@link #effectiveTier}. */
    public static List<PartAxis> axes(ComponentTrack track) {
        return AXES.getOrDefault(track, List.of());
    }

    /**
     * What {@code axis} reads on a pod that nothing else modifies, with a part of {@code track} at {@code tier} (0: the
     * stock part). The upgrade terminal and the spec sheets show a tier's figure from it, through {@link #withPart}, as
     * {@code applyParts} scales the stat on a pod.
     */
    public static float axisAt(ComponentTrack track, PartAxis axis, int tier) {
        return axis.read(withPart(PodStats.base(), track, tier));
    }

    private static PodStats applyParts(PodEntity pod, PodStats stats) {
        PodStats result = stats;
        for (ComponentTrack track : AXES.keySet()) {
            result = withPart(result, track, effectiveTier(pod, track));
        }
        return result.withOreWeightShare(result.oreWeightShare()
                * UpgradeTuning.DEFAULT.oreWeightShare(effectiveTier(pod, ComponentTrack.CARGO_BAY)));
    }

    /**
     * {@code stats} with a working part of {@code track} at {@code tier} applied, as {@link #applyParts} does for a fitted one: tier 0
     * (no part) and a track that moves no stat leave it as it is. The tier is the one the part works at, so the caller has already
     * held it to the chassis' cap.
     */
    static PodStats withPart(PodStats stats, ComponentTrack track, int tier) {
        List<PartAxis> axes = AXES.get(track);
        if (axes == null || tier == 0) {
            return stats;
        }
        PodStats result = stats;
        for (PartAxis axis : axes) {
            // An engine's speed has a table of its own; every other stat follows the track's.
            result = axis.scale(
                    result,
                    axis == PartAxis.HORIZONTAL_SPEED
                            ? UpgradeTuning.DEFAULT.engineSpeed(tier)
                            : UpgradeTuning.DEFAULT.ratio(track, tier));
        }
        return result;
    }

    private static boolean canMount(PodEntity pod, Entity passenger) {
        if (!(passenger instanceof ServerPlayer player)) {
            return !unreadable(pod);
        }
        if (mayUse(player, pod)) {
            return true;
        }
        MinecraftServer server = player.level().getServer();
        // Denied: say whose pod it is, unless the pod's own state is what cannot be read. In chat, not the action bar:
        // a 32-letter charter name and a serial cannot fit the bar on the narrowest GUI (#1769).
        if (!unreadable(pod)) {
            Registration registration = read(pod).registration().orElseThrow();
            player.sendSystemMessage(Component.translatable(
                    "message.deepcharter.pod.not_crew",
                    registration.serial(),
                    Charters.readableFind(server, registration.owner())
                            .orElseThrow()
                            .name()));
        }
        return false;
    }

    /**
     * Whether {@code player} may board the pod and use its hold, jettison and consumables: the one place those ask.
     * {@link #mayAccess} for their charter, or, for a player in no charter, their own issued Mole (#2213), so one who
     * left or was removed while away from town can still drive it home. Saved charters this build cannot read leave no
     * owner to check against: a readable pod is open.
     */
    public static boolean mayUse(ServerPlayer player, PodEntity pod) {
        MinecraftServer server = player.level().getServer();
        if (!Charters.isReadable(server)) {
            return !unreadable(pod);
        }
        Optional<Charter> charter = Charters.readableCharterOf(server, player.getUUID());
        boolean ownMole = charter.isEmpty()
                && !unreadable(pod)
                && PodEvents.HELD_BY.invoker().isHeldBy(pod, player.getUUID());
        return ownMole || mayAccess(pod, charter);
    }

    /**
     * The one rule of who may act on a pod (mount it, sell its cargo, fit its parts) for {@code charter}, the acting player's
     * charter if they are on one. Features ask this and never reimplement it.
     * <ul>
     *   <li>Components the build cannot read: no. Who owns the pod is unknown, and unknown is not everyone.</li>
     *   <li>An unowned pod: anyone.</li>
     *   <li>An owner that is gone or dormant cannot crew its pods, so they must not stay locked: anyone.</li>
     *   <li>Otherwise only the owner charter.</li>
     * </ul>
     * Saved charters this build cannot read leave no owner to check against: the owner check is skipped (logged once).
     */
    public static boolean mayAccess(PodEntity pod, Optional<Charter> charter) {
        if (unreadable(pod)) {
            return false;
        }
        return ownerCharter(pod)
                .map(owner ->
                        charter.map(acting -> acting.id().equals(owner.id())).orElse(false))
                .orElse(true);
    }

    /** The charter that owns the pod. Empty when the pod is unowned or the owner is gone or dormant (anyone's); never throws on unreadable data; throws on a client-side pod, which has no charter registry. */
    public static Optional<Charter> ownerCharter(PodEntity pod) {
        Optional<Registration> registration = read(pod).registration();
        if (registration.isEmpty()) {
            return Optional.empty();
        }
        if (!(pod.level() instanceof ServerLevel level)) {
            throw new IllegalStateException(
                    "ownerCharter reads the charter registry, which only a server-side pod has: " + pod.getUUID());
        }
        return Charters.readableFind(level.getServer(), registration.get().owner())
                .filter(owner -> !owner.dormant());
    }

    /** True when the pod's components are unreadable; logs once, through {@link Versioned#readable}. */
    private static boolean unreadable(PodEntity pod) {
        return Versioned.readable(pod, STATE).isEmpty();
    }

    private static boolean counts(State state, PartLabel label) {
        return state.registration()
                .map(registration -> registration.owner().equals(label.charter()))
                .orElse(false);
    }

    /** The pod's state, or the empty one when it was never set or is unreadable (logged once). Never throws: listeners call it. */
    private static State read(PodEntity pod) {
        return Versioned.readable(pod, STATE).orElse(State.EMPTY);
    }

    private static MinecraftServer requireServer(PodEntity pod) {
        MinecraftServer server = pod.level().getServer();
        if (pod.level().isClientSide() || server == null) {
            throw new IllegalStateException("pod components change on the server only");
        }
        return server;
    }
}
