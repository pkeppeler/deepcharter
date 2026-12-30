package io.github.pkeppeler.deepcharter.pod;

import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.outpost.OutpostFloor;
import io.github.pkeppeler.deepcharter.pad.PadRegistry;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;

/** What a pilot is told while the drill refuses a slab: the cause, and the way on where there is one. */
final class DrillRefusals {
    /** Ticks between two tellings while the pilot holds on. */
    private static final int EVERY = 40;

    private DrillRefusals() {}

    /** Tells the pilot of {@code pod} why its drill takes none of {@code slab}, which has something in it to drill. */
    static void tell(PodEntity pod, ServerLevel level, List<BlockPos> slab) {
        if (pod.tickCount % EVERY == 0 && pod.getControllingPassenger() instanceof ServerPlayer pilot) {
            // action-bar: deepcharter.ore.company_rock_cutter_hot deepcharter.ore.company_rock_refused
            // action-bar: message.deepcharter.pad.plate.under_drill message.deepcharter.pad.plate.in_drill_way
            // action-bar: deepcharter.pod.drill.last_crust
            // action-bar: message.deepcharter.convoy.drill message.deepcharter.lymphium.drill
            // action-bar: message.deepcharter.mole_0117.drill
            // action-bar: message.deepcharter.outpost.drill_floor message.deepcharter.outpost.drill_plating
            reason(pod, level, slab).ifPresent(pilot::sendOverlayMessage);
        }
    }

    private static Optional<Component> reason(PodEntity pod, ServerLevel level, List<BlockPos> slab) {
        // A slab at the edge of the loaded chunks is refused too, and asking why must not load the next one.
        LoadedBlocks blocks = new LoadedBlocks(level);
        if (any(blocks, slab, state -> state.is(HazardBlocks.UNDIGGABLE))) {
            return Optional.of(Component.translatable(
                    PodRockBite.canBite(pod) && PodRockBite.tooHot(pod)
                            ? "deepcharter.ore.company_rock_cutter_hot"
                            : "deepcharter.ore.company_rock_refused"));
        }
        if (any(blocks, slab, state -> state.is(PadRegistry.PLATE))) {
            return Optional.of(Component.translatable("message.deepcharter.pad.plate.in_drill_way"));
        }
        if (plateOver(blocks, slab) && OutpostFloor.opensFor(level, slab)) {
            return Optional.of(Component.translatable("message.deepcharter.pad.plate.under_drill"));
        }
        if (any(blocks, slab, state -> state.is(LayerBlocks.DROWNED_POD))) {
            return Optional.of(Component.translatable("message.deepcharter.convoy.drill"));
        }
        if (any(blocks, slab, state -> state.is(LayerBlocks.MOLE_0117))) {
            return Optional.of(Component.translatable("message.deepcharter.mole_0117.drill"));
        }
        if (any(blocks, slab, state -> state.is(LayerBlocks.LYMPHIUM_NODE))) {
            return Optional.of(Component.translatable("message.deepcharter.lymphium.drill"));
        }
        if (any(blocks, slab, state -> state.is(LayerBlocks.NERVIUM_NODE))) {
            return Optional.of(Component.translatable("message.deepcharter.nervium.drill"));
        }
        if (slab.stream()
                .anyMatch(pos -> !blocks.getBlockState(pos).isAir()
                        && PodDrill.isLastFloor(level, pos, blocks.getBlockState(pos)))) {
            return Optional.of(Component.translatable("deepcharter.pod.drill.last_crust"));
        }
        return OutpostFloor.refusal(level, slab);
    }

    /** True when a pad plate lies on {@code slab}. */
    static boolean plateOver(LoadedBlocks blocks, List<BlockPos> slab) {
        return slab.stream().anyMatch(pos -> blocks.getBlockState(pos.above()).is(PadRegistry.PLATE));
    }

    private static boolean any(LoadedBlocks blocks, List<BlockPos> slab, Predicate<BlockState> what) {
        return slab.stream().anyMatch(pos -> what.test(blocks.getBlockState(pos)));
    }
}
