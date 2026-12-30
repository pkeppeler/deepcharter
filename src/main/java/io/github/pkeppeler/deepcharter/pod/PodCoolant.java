package io.github.pkeppeler.deepcharter.pod;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.layer.HandBreak;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.WeakHashMap;
import java.util.function.Function;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

/**
 * The coolant system (#1666), a rung of the lava ladder beside lining, the liner, the heat shield and the radiator:
 * nozzles that quench lava touching the hull, and by tier the lava a few slabs ahead of the drill, before it opens
 * them. Each lava cell quenched spends one of a canister's {@link PodCoolantTuning#quenchesPerCanister}; the canisters
 * are bought at the fuel pump (the user's decision of 2026-11-28: apart from fuel, so lava defence and fuel time do
 * not compete) and the rack holds as many as the tier says.
 *
 * <p>At the hull: lava must touch the pod for its tier's {@link PodCoolantTuning.Tier#primeTicks} first, which is the
 * burn a contact still costs. Then lava in the pod's own cells boils off to air, and lava in the cells around them sets
 * to the layer's own rock ({@link #rockAt}), which the drill bores like any. Ahead: while the pod drills, lava in the
 * slabs ahead and the ring around them sets to rock. Where rock would shut in a crew below ({@link
 * PodLining#overACrew}) the lava boils off to air instead, at the hull and ahead. A wreck quenches nothing. The coolant
 * left is a synced attachment, so the HUD and the pump screen read it.
 */
public final class PodCoolant {
    public static final int VERSION = 1;

    /**
     * The coolant in the pod's rack.
     *
     * @param quenches lava cells it can still quench, 0 or more; read through {@link #quenches}, which caps it at the
     *                 fitted tier's rack
     */
    public record State(int quenches) {
        public static final State EMPTY = new State(0);
        /**
         * Quenches outside 0 to the biggest rack fail to decode, so a bad save is {@code Unreadable} (logged, kept,
         * never spent) rather than a rack that holds more than any part.
         */
        public static final MapCodec<State> BODY = RecordCodecBuilder.mapCodec(instance -> instance.group(
                        Codec.intRange(0, mostQuenches()).fieldOf("quenches").forGetter(State::quenches))
                .apply(instance, State::new));
        /** The wire refuses what the server never sends: a count outside 0 to the biggest rack. */
        public static final StreamCodec<ByteBuf, State> STREAM = ByteBufCodecs.VAR_INT.map(
                quenches -> {
                    if (quenches < 0 || quenches > mostQuenches()) {
                        throw new DecoderException("a coolant rack holds 0 to " + mostQuenches() + ", got " + quenches);
                    }
                    return new State(quenches);
                },
                State::quenches);

        public State {
            if (quenches < 0 || quenches > mostQuenches()) {
                throw new IllegalArgumentException(
                        "a coolant rack holds 0 to " + mostQuenches() + " quenches, got " + quenches);
            }
        }
    }

    /** The quenches the biggest rack holds: the top of a saved or synced count. */
    static int mostQuenches() {
        return capacityAt(ComponentTrack.COOLANT.maxTier());
    }

    public static final AttachmentType<Versioned<State>> STATE = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "pod_coolant"),
            builder -> builder.persistent(Versioned.codec(VERSION, State.BODY))
                    .initializer(() -> Versioned.of(State.EMPTY))
                    .syncWith(Versioned.streamCodec(VERSION, State.STREAM), AttachmentSyncPredicate.all()));

    /** The layers with a rock block of their own ({@link LayerBlocks#layerGround}). */
    private static final int ROCK_LAYERS = 3;

    /** Ticks lava has touched each pod in a row, server side. A pod with no entry is not touching. */
    private static final Map<PodEntity, Integer> CONTACT = new WeakHashMap<>();

    private PodCoolant() {}

    public static void init() {
        PodEvents.AFTER_TICK.register(PodCoolant::quenchAhead);
    }

    /** The tier of the pod's coolant system: 0 for none, a void part or an unreadable one. */
    public static int tier(PodEntity pod) {
        return PodComponents.effectiveTier(pod, ComponentTrack.COOLANT);
    }

    /** The quenches the pod's rack holds when full: 0 with no coolant system. */
    public static int capacity(PodEntity pod) {
        int tier = tier(pod);
        return tier == 0 ? 0 : capacityAt(tier);
    }

    /** The quenches a full rack of {@code tier} holds, 1 or more. */
    public static int capacityAt(int tier) {
        PodCoolantTuning tuning = PodCoolantTuning.DEFAULT;
        return tuning.tier(tier).canisters() * tuning.quenchesPerCanister();
    }

    /**
     * The quenches the pod can spend now: what its rack holds, capped at the fitted tier's rack (a part traded down
     * keeps no more than it holds), 0 with no part or an unreadable state (logged once). Never throws.
     */
    public static int quenches(PodEntity pod) {
        return Math.min(
                capacity(pod),
                Versioned.readable(pod, STATE).map(State::quenches).orElse(0));
    }

    /** The canisters the rack holds, a part-used one as its share: what the HUD and the pump write. */
    public static float canisters(PodEntity pod) {
        return quenches(pod) / (float) PodCoolantTuning.DEFAULT.quenchesPerCanister();
    }

    /** True when the pod's coolant state can be read and changed. */
    public static boolean isReadable(PodEntity pod) {
        return Versioned.readable(pod, STATE).isPresent();
    }

    /** Server only: sets the quenches in the rack, capped at its capacity. An unreadable state is left alone. */
    public static void setQuenches(PodEntity pod, int quenches) {
        if (isReadable(pod)) {
            pod.setAttached(STATE, Versioned.of(new State(Mth.clamp(quenches, 0, capacity(pod)))));
        }
    }

    /**
     * Called by the lava hazard each tick, with whether lava touches the pod. Once it has touched for the tier's prime,
     * the nozzles quench the hull's cells, as far as the coolant goes. True when they fired: the caller looks again.
     */
    public static boolean onLava(PodEntity pod, boolean touching) {
        if (!touching) {
            CONTACT.remove(pod);
            return false;
        }
        int tier = tier(pod);
        if (tier == 0 || quenches(pod) == 0) {
            return false;
        }
        int contact = CONTACT.merge(pod, 1, Integer::sum);
        if (contact <= PodCoolantTuning.DEFAULT.tier(tier).primeTicks()) {
            return false;
        }
        AABB box = pod.getBoundingBox();
        List<BlockPos> inside = cells(
                Mth.floor(box.minX),
                Mth.floor(box.minY),
                Mth.floor(box.minZ),
                Mth.ceil(box.maxX) - 1,
                Mth.ceil(box.maxY) - 1,
                Mth.ceil(box.maxZ) - 1);
        List<BlockPos> around = cells(
                Mth.floor(box.minX) - 1,
                Mth.floor(box.minY) - 1,
                Mth.floor(box.minZ) - 1,
                Mth.ceil(box.maxX),
                Mth.ceil(box.maxY),
                Mth.ceil(box.maxZ));
        around.removeAll(inside);
        int spent = quench(pod, inside, Blocks.AIR, 1, quenches(pod));
        spent += quench(pod, around, rockAt(pod), 1, quenches(pod) - spent);
        if (spent == 0 && LiningStrain.quench(pod)) {
            // A cracked brick's spit (#715) is no block: one quench puts it out.
            spent = 1;
            playQuench(pod);
        }
        spend(pod, spent);
        CONTACT.remove(pod);
        return spent > 0;
    }

    /**
     * While a pod with a reach ahead drills, sets the lava of the slabs ahead and the ring around them to rock, or to
     * air over a crew below.
     */
    private static void quenchAhead(PodEntity pod) {
        if (pod.level().isClientSide() || pod.tickCount % PodCoolantTuning.DEFAULT.aheadEveryTicks() != 0) {
            return;
        }
        int tier = tier(pod);
        if (tier == 0 || !pod.drilling() || Wrecks.isWreck(pod) || quenches(pod) == 0) {
            return;
        }
        int slabs = PodCoolantTuning.DEFAULT.tier(tier).slabsAhead();
        if (slabs == 0) {
            return;
        }
        spend(
                pod,
                quench(
                        pod,
                        ahead(PodFootprint.of(pod), pod.drillDirection(), slabs),
                        rockAt(pod),
                        PodCoolantTuning.DEFAULT.aheadCost(),
                        quenches(pod)));
    }

    /**
     * The cells of the {@code slabs} slabs of the bore ahead of {@code foot} along {@code direction}, the one the drill
     * bores first, nearest first, each slab with the ring of cells around it across the bore: the cells the drill will
     * open and those that would flood them.
     */
    public static List<BlockPos> ahead(PodFootprint foot, Direction direction, int slabs) {
        List<BlockPos> cells = new ArrayList<>();
        int lowX = foot.lowX();
        int lowZ = foot.lowZ();
        int width = foot.width();
        int height = foot.height();
        for (int slab = 1; slab <= slabs; slab++) {
            if (direction == Direction.DOWN) {
                int y = foot.feetY() - slab;
                cells.addAll(cells(lowX - 1, y, lowZ - 1, lowX + width, y, lowZ + width));
            } else if (direction.getAxis() == Direction.Axis.X) {
                int x = direction.getAxisDirection() == Direction.AxisDirection.POSITIVE
                        ? lowX + width - 1 + slab
                        : lowX - slab;
                cells.addAll(cells(x, foot.feetY() - 1, lowZ - 1, x, foot.feetY() + height, lowZ + width));
            } else {
                int z = direction.getAxisDirection() == Direction.AxisDirection.POSITIVE
                        ? lowZ + width - 1 + slab
                        : lowZ - slab;
                cells.addAll(cells(lowX - 1, foot.feetY() - 1, z, lowX + width, foot.feetY() + height, z));
            }
        }
        return cells;
    }

    private static List<BlockPos> cells(int x0, int y0, int z0, int x1, int y1, int z1) {
        List<BlockPos> cells = new ArrayList<>();
        for (BlockPos pos : BlockPos.betweenClosed(x0, y0, z0, x1, y1, z1)) {
            cells.add(pos.immutable());
        }
        return cells;
    }

    /**
     * The rock quenched lava sets to: the layer's own ground where the pod is (layer 3's basalt below the layers
     * built, layer 1's shale on the surface and outside the chain). Never a rock of a deeper layer: basalt is rated for
     * layer 3 shells, so quenching layer 1 lava must not mint it. Never throws.
     */
    public static Block rockAt(PodEntity pod) {
        int layer = HandBreak.layerOf(pod.level(), pod.blockPosition());
        return LayerBlocks.layerGround(Math.min(layer, ROCK_LAYERS));
    }

    /**
     * Turns the lava among {@code cells} into {@code into}, {@code cost} quenches a cell, while {@code budget} lasts,
     * and returns the quenches spent. A cell that must stay open for a crew below ({@link PodLining#overACrew}) boils
     * off to air. A cell whose chunk or neighbours are not loaded is left alone (a change there
     * would load a chunk).
     */
    private static int quench(PodEntity pod, List<BlockPos> cells, Block into, int cost, int budget) {
        Level level = pod.level();
        LoadedBlocks loaded = new LoadedBlocks(level);
        int spent = 0;
        Function<BlockPos, OptionalInt> overACrew = null;
        OptionalInt opened = OptionalInt.empty();
        for (BlockPos pos : cells) {
            if (spent + cost > budget) {
                break;
            }
            // The cheap read first: canChange looks up five chunks, and most cells hold no lava.
            if (loaded.getBlockState(pos).is(Blocks.LAVA) && loaded.canChange(pos)) {
                Block left = into;
                // Rock over a crew would plug their way up (#2743).
                if (into != Blocks.AIR) {
                    if (overACrew == null) {
                        overACrew = PodLining.overACrew(pod);
                    }
                    OptionalInt crew = overACrew.apply(pos);
                    if (crew.isPresent()) {
                        left = Blocks.AIR;
                        opened = PodLining.higher(opened, crew);
                    }
                }
                level.setBlockAndUpdate(pos, left.defaultBlockState());
                spent += cost;
            }
        }
        if (spent > 0) {
            playQuench(pod);
        }
        opened.ifPresent(feet -> PodLining.tellCrewBelow(pod, true, feet));
        return spent;
    }

    /**
     * Cools a row of fresh crust (#931) as the pod breaks through it, for {@code cost} quenches whatever its width.
     * True when it did. Only while half the rack stays: the coolant is first of all what saves the pod from lava.
     */
    static boolean coolCrust(PodEntity pod, int cost) {
        int left = quenches(pod) - cost;
        if (tier(pod) == 0 || !isReadable(pod) || left < 0 || 2 * left < capacity(pod)) {
            return false;
        }
        spend(pod, cost);
        playQuench(pod);
        return true;
    }

    private static void playQuench(PodEntity pod) {
        pod.level()
                .playSound(
                        null,
                        pod.getX(),
                        pod.getY(),
                        pod.getZ(),
                        DeepSound.POD_COOLANT_QUENCH.event(),
                        SoundSource.NEUTRAL);
    }

    private static void spend(PodEntity pod, int spent) {
        if (spent > 0) {
            Versioned.readable(pod, STATE)
                    .ifPresent(found -> setQuenches(pod, Math.min(found.quenches(), capacity(pod)) - spent));
        }
    }
}
