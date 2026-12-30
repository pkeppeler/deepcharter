package io.github.pkeppeler.deepcharter.pod;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.layer.BreachEvents;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeTuning;
import io.netty.buffer.ByteBuf;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

/**
 * A powered pod with a lights part, its lamps not switched off (#2820), holds one vanilla light block in its own column
 * and moves it with the pod; a ledger sweep removes the ones a crash leaves (ADR 0024).
 */
public final class PodLights {
    /** Where a pod's light is, and in what dimension. */
    private record Lit(ServerLevel level, BlockPos pos, int lightLevel) {
        GlobalPos global() {
            return GlobalPos.of(level.dimension(), pos);
        }
    }

    /** The light each pod holds now. Server thread only; weak, so a pod that vanished without an event does not leak. */
    private static final Map<PodEntity, Lit> LIT = new WeakHashMap<>();

    public static final int VERSION = 1;

    /** How the crew has left the switch on the pod's screen (#2820). */
    public record Switch(boolean off) {
        public static final Switch ON = new Switch(false);
        public static final MapCodec<Switch> BODY = RecordCodecBuilder.mapCodec(instance ->
                instance.group(Codec.BOOL.fieldOf("off").forGetter(Switch::off)).apply(instance, Switch::new));
        public static final StreamCodec<ByteBuf, Switch> STREAM = ByteBufCodecs.BOOL.map(Switch::new, Switch::off);
    }

    /** The switch's saved state, synced so the client draws the dark too. A pod with none has its lamps on. */
    public static final AttachmentType<Versioned<Switch>> SWITCH = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "pod_light_switch"),
            builder -> builder.persistent(Versioned.codec(VERSION, Switch.BODY))
                    .initializer(() -> Versioned.of(Switch.ON))
                    .syncWith(Versioned.streamCodec(VERSION, Switch.STREAM), AttachmentSyncPredicate.all()));

    /** What the pod's lamps do now, and if they cannot be switched, why. */
    public enum Lamps {
        ON,
        OFF,
        NO_PART,
        NO_POWER,
        /** The saved switch is of another version: the lamps shine, and the switch turns nothing. */
        UNREADABLE
    }

    /** The read mark of the one line on the dark a crew chose below the surface (the player's {@code ReadMarks}). */
    public static final Identifier DARK_MARK =
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hint/first_lights_off");

    private PodLights() {}

    public static void init() {
        PodEvents.AFTER_TICK.register(PodLights::afterTick);
        ServerEntityEvents.ENTITY_UNLOAD.register(PodLights::onUnload);
        ServerTickEvents.END_LEVEL_TICK.register(PodLights::sweep);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> releaseAll());
        BreachEvents.CROSSED.register(PodLights::onCrossed);
    }

    private static void afterTick(PodEntity pod) {
        if (!(pod.level() instanceof ServerLevel level)) {
            return;
        }
        int lightLevel = lightLevel(pod);
        Lit held = LIT.get(pod);
        if (held != null && lightLevel > 0 && stillHolds(held, pod, lightLevel)) {
            return;
        }
        if (held != null) {
            release(held);
            LIT.remove(pod);
        }
        if (lightLevel > 0) {
            place(pod, level, lightLevel);
        }
    }

    /**
     * Server only: a press of the screen's switch that asks for the lamps {@code on}, by {@code presser}, whom the
     * screen lets work the pod. It asks for a side and not for the other one, so two who press the same label turn the
     * switch once. It turns nothing without a lights part, power or a readable switch. Returns the line on the dark
     * when this press is the first time {@code presser} hears it, to show on the screen too.
     */
    static Optional<Component> turn(PodEntity pod, ServerPlayer presser, boolean on) {
        Lamps lamps = lamps(pod);
        if (lamps != (on ? Lamps.OFF : Lamps.ON)) {
            return Optional.empty();
        }
        pod.setAttached(SWITCH, Versioned.of(new Switch(!on)));
        if (on || LayerChain.layerAt(pod.level(), pod.getBlockY()).isEmpty()) {
            return Optional.empty();
        }
        Set<ServerPlayer> crew = new LinkedHashSet<>();
        crew.add(presser);
        for (Entity rider : pod.getPassengers()) {
            if (rider instanceof ServerPlayer player) {
                crew.add(player);
            }
        }
        Optional<Component> toPresser = Optional.empty();
        for (ServerPlayer player : crew) {
            Optional<Component> said = sayWhatTheDarkBrings(player);
            if (player == presser) {
                toPresser = said;
            }
        }
        return toPresser;
    }

    /** The one line on the dark to {@code player}, kept as a read mark: empty when heard before or unreadable. */
    private static Optional<Component> sayWhatTheDarkBrings(ServerPlayer player) {
        if (!ReadMarks.isReadable(player) || ReadMarks.isRead(player, DARK_MARK)) {
            return Optional.empty();
        }
        ReadMarks.mark(player, DARK_MARK);
        Component line = Component.translatable("deepcharter.pod.lights.dark");
        player.sendSystemMessage(line);
        return Optional.of(line);
    }

    /** A crew that switched off on the surface hears the line at the first layer it goes down into dark. */
    private static void onCrossed(Entity crossed, ServerLevel from, ServerLevel to, int fromLayer, int toLayer) {
        if (toLayer > LayerChain.SURFACE
                && crossed instanceof ServerPlayer player
                && player.getVehicle() instanceof PodEntity pod
                && lamps(pod) == Lamps.OFF) {
            sayWhatTheDarkBrings(player);
        }
    }

    /** Whether the switch is off, with a lights part or without one. An unreadable switch is not. */
    public static boolean switchedOff(PodEntity pod) {
        return Versioned.readable(pod, SWITCH).map(Switch::off).orElse(false);
    }

    /** Server only: turns the switch on, for a charter that restores a wreck that was not its own. */
    public static void lightAgain(PodEntity pod) {
        if (switchedOff(pod)) {
            pod.setAttached(SWITCH, Versioned.of(Switch.ON));
        }
    }

    /** What the lamps do now, the parts asked before the power. It reads only synced state, so the client agrees. */
    public static Lamps lamps(PodEntity pod) {
        if (partLevel(pod) <= 0) {
            return Lamps.NO_PART;
        }
        if (!PodEvents.isPowered(pod)) {
            return Lamps.NO_POWER;
        }
        return Versioned.readable(pod, SWITCH)
                .map(state -> state.off() ? Lamps.OFF : Lamps.ON)
                .orElse(Lamps.UNREADABLE);
    }

    /**
     * Whether the pod shines: powered, with a lights part that counts and its lamps not switched off. A dark pod draws
     * the Retained (ADR 0046).
     */
    public static boolean isLit(PodEntity pod) {
        return lightLevel(pod) > 0;
    }

    /** The block light the pod gives now, 0 when it is dark. The client draws the fake beam of #248 from it. */
    public static int lightLevel(PodEntity pod) {
        return switch (lamps(pod)) {
            case ON, UNREADABLE -> partLevel(pod);
            case OFF, NO_PART, NO_POWER -> 0;
        };
    }

    /**
     * The block light the pod's lights part gives while the pod has power and its lamps are on, 0 with no part that
     * counts. It says nothing of whether they are on now: {@link #lightLevel} does.
     */
    public static int partLevel(PodEntity pod) {
        int tier = PodComponents.effectiveTier(pod, ComponentTrack.LIGHTS);
        return Math.round(UpgradeTuning.DEFAULT.value(ComponentTrack.LIGHTS, tier));
    }

    /** True while the held block is still the pod's light, at the right level, in the pod's column and height. */
    private static boolean stillHolds(Lit held, PodEntity pod, int lightLevel) {
        BlockPos pos = held.pos();
        if (held.level() != pod.level()
                || held.lightLevel() != lightLevel
                || pos.getX() != pod.getBlockX()
                || pos.getZ() != pod.getBlockZ()
                || pos.getY() < Math.floor(pod.getBoundingBox().minY)
                || pos.getY() > Math.floor(pod.getBoundingBox().maxY)) {
            return false;
        }
        BlockState state = new LoadedBlocks(held.level()).getBlockState(pos);
        return state.is(Blocks.LIGHT) && state.getValue(LightBlock.LEVEL) == lightLevel;
    }

    private static void place(PodEntity pod, ServerLevel level, int lightLevel) {
        PodLightLedger ledger = PodLightLedger.get(level.getServer());
        if (!ledger.isReadable()) {
            // Pod lights are off: a light the ledger cannot record could not be cleaned up.
            return;
        }
        LoadedBlocks blocks = new LoadedBlocks(level);
        // Dark until the chunks around the pod's column are loaded: setting a block tells its four sides, and that
        // loads a chunk that is not there.
        if (!blocks.canChange(pod.blockPosition())) {
            return;
        }
        BlockPos pos = freeCell(pod, blocks);
        if (pos == null) {
            return;
        }
        Lit lit = new Lit(level, pos, lightLevel);
        // Recorded first: a save between the two steps holds the entry and not the block, which the sweep reads as a
        // block already gone.
        ledger.record(lit.global());
        // Under water (#2163) the light is waterlogged, and no neighbour's shape is updated: a source beside air that
        // the update reaches would flow.
        boolean wet = blocks.getBlockState(pos).is(Blocks.WATER);
        level.setBlock(
                pos,
                Blocks.LIGHT
                        .defaultBlockState()
                        .setValue(LightBlock.LEVEL, lightLevel)
                        .setValue(LightBlock.WATERLOGGED, wet),
                wet ? Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE : Block.UPDATE_ALL);
        LIT.put(pod, lit);
    }

    /**
     * The first free cell of the pod's column, from its middle upward and then down: air, or a still water source,
     * which takes a waterlogged light (#2163). Null when the column is solid or flowing.
     */
    private static @Nullable BlockPos freeCell(PodEntity pod, LoadedBlocks blocks) {
        int low = (int) Math.floor(pod.getBoundingBox().minY);
        int high = (int) Math.floor(pod.getBoundingBox().maxY);
        int middle = Math.clamp((int) Math.floor(pod.getY() + pod.getBbHeight() / 2.0), low, high);
        BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos(pod.getBlockX(), 0, pod.getBlockZ());
        for (int y = middle; y <= high; y++) {
            if (free(blocks.getBlockState(cell.setY(y)))) {
                return cell.immutable();
            }
        }
        for (int y = middle - 1; y >= low; y--) {
            if (free(blocks.getBlockState(cell.setY(y)))) {
                return cell.immutable();
            }
        }
        return null;
    }

    private static boolean free(BlockState state) {
        return state.isAir() || (state.is(Blocks.WATER) && state.getFluidState().isSource());
    }

    /**
     * Takes the block away if it is still a light block and it can change without loading a chunk, and forgets it in the ledger. A
     * block in or next to an unloaded chunk stays recorded, and the sweep takes it away when the chunks load.
     */
    private static void release(Lit held) {
        ServerLevel level = held.level();
        if (!new LoadedBlocks(level).canChange(held.pos())) {
            return;
        }
        clear(level, held.pos());
        PodLightLedger ledger = PodLightLedger.get(level.getServer());
        if (ledger.isReadable()) {
            ledger.forget(held.global());
        }
    }

    private static void clear(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (!state.is(Blocks.LIGHT)) {
            return;
        }
        if (state.getValue(LightBlock.WATERLOGGED)) {
            // The water it displaced comes back still: no fluid tick on place and no neighbour's shape updated.
            level.setBlock(
                    pos,
                    Blocks.WATER.defaultBlockState(),
                    Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SKIP_ON_PLACE);
        } else {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
    }

    private static void onUnload(Entity entity, ServerLevel level) {
        if (entity instanceof PodEntity pod) {
            Lit held = LIT.remove(pod);
            if (held != null) {
                release(held);
            }
        }
    }

    private static void releaseAll() {
        for (Lit held : LIT.values()) {
            release(held);
        }
        LIT.clear();
    }

    /** Takes away the recorded light blocks of this dimension that no pod holds and that can change without loading a chunk. */
    private static void sweep(ServerLevel level) {
        if (level.getGameTime() % PodLightsTuning.DEFAULT.sweepIntervalTicks() != 0) {
            return;
        }
        PodLightLedger ledger = PodLightLedger.get(level.getServer());
        if (!ledger.isReadable()) {
            return;
        }
        Set<GlobalPos> recorded = ledger.entries();
        if (recorded.isEmpty()) {
            return;
        }
        Set<GlobalPos> held = heldIn(level);
        LoadedBlocks blocks = new LoadedBlocks(level);
        for (GlobalPos entry : recorded) {
            if (entry.dimension().equals(level.dimension()) && !held.contains(entry) && blocks.canChange(entry.pos())) {
                clear(level, entry.pos());
                ledger.forget(entry);
            }
        }
    }

    private static Set<GlobalPos> heldIn(ServerLevel level) {
        return LIT.values().stream()
                .filter(lit -> lit.level() == level)
                .map(Lit::global)
                .collect(Collectors.toSet());
    }
}
