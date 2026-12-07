package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.layer.HandBreak;
import io.github.pkeppeler.deepcharter.layer.HandDepth;
import io.github.pkeppeler.deepcharter.layer.HandDrill;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import java.util.Objects;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for a level whose dimension type is given inline, as a data pack or another mod can add one (#1824):
 * the type has no registry key, so it is outside the chain. {@code deepcharter:inline_type} in the test preset is one.
 * A band at any of its rows, or a hand tool slowed or refused there, would show the chain read it as a layer.
 */
public class InlineDimensionTypeTest {
    private static final ResourceKey<Level> INLINE =
            ResourceKey.create(Registries.DIMENSION, Identifier.fromNamespaceAndPath("deepcharter", "inline_type"));
    /** The row above the preset's eight rows of stone. */
    // fixed-pos: the preset gives the inline level eight rows of stone, and the level is in no layer
    private static final int GROUND = 8;
    /** How many ticks of the level, with a player in it, the mod's per-level work must run without a throw. */
    private static final int TICKS = 40;

    private static ServerLevel inline(GameTestHelper helper) {
        ServerLevel level = Objects.requireNonNull(
                helper.getLevel().getServer().getLevel(INLINE), "the test preset holds deepcharter:inline_type");
        if (level.dimensionTypeRegistration().unwrapKey().isPresent()) {
            throw failure(helper, "deepcharter:inline_type has a keyed dimension type, so it tests nothing");
        }
        return level;
    }

    /**
     * A player stands in the inline level for {@value #TICKS} ticks: every per-level tick hook (the breach crossing,
     * the creatures, the readouts) and the chunk-load hooks run there and none throws; before #1824 the crossing
     * threw on the first tick and took the server down. The chain answers "outside" for every row.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aLevelWithAnInlineDimensionTypeTicksWithAPlayerInItAndNothingThrows(GameTestHelper helper) {
        ServerLevel level = inline(helper);
        // level-height: every row of the inline level, which is in no band, and one past each end
        for (int y = level.getMinY() - 1; y <= level.getMaxY() + 1; y++) {
            if (LayerChain.bandAt(level, y).isPresent()
                    || LayerChain.layerAt(level, y).isPresent()) {
                throw failure(helper, "the chain puts row %d of the inline level in a band", y);
            }
        }
        if (LayerChain.isCampaign(level)) {
            throw failure(helper, "the inline level reads as the campaign world");
        }
        BlockPos stand = new BlockPos(41700, GROUND, 41700);
        MockPlayer mock = MockPlayers.join(helper, "inline-type");
        mock.teleportTo(level, Vec3.atBottomCenterOf(stand), 0f, 0f);
        boolean[] ready = {false};
        long[] from = {0};
        FarChunks.awaitEntityTicking(helper, level, stand, () -> {
            ready[0] = true;
            from[0] = level.getGameTime();
        });
        TestTicks.each(helper, () -> {
            if (!ready[0]) {
                return;
            }
            if (mock.player().level() != level) {
                throw failure(
                        helper,
                        "the player left the inline level for %s",
                        mock.player().level().dimension());
            }
            if (level.getGameTime() - from[0] >= TICKS) {
                helper.succeed();
            }
        });
    }

    /**
     * #1647's hand rule outside the chain: rock in the inline level breaks at vanilla speed by pick and by drill, is
     * never pod-only, counts as layer 1 and draws no slowdown line, at every row.
     */
    @GameTest
    public void handDepthAndHandBreakLeaveTheInlineLevelAtVanillaSpeed(GameTestHelper helper) {
        ServerLevel level = inline(helper);
        ServerPlayer player = MockPlayers.join(helper, "inline-hand").player();
        player.setGameMode(GameType.SURVIVAL);
        ItemStack drill = new ItemStack(BuiltInRegistries.ITEM.getValue(HandDrill.HAND_DRILL.itemId()));
        BlockState rock = LayerBlocks.GREEN_SHALE.defaultBlockState();
        // level-height: every row of the inline level, which is in no band
        for (int y = level.getMinY(); y <= level.getMaxY(); y++) {
            BlockPos pos = new BlockPos(41700, y, 41700);
            if (HandDepth.rowsBelowFirstZone(level, y).isPresent() || HandDepth.slowdown(level, pos, rock) != 1.0) {
                throw failure(helper, "rock at row %d of the inline level hardens with depth", y);
            }
            if (HandBreak.layerOf(level, pos) != 1 || HandBreak.isPodOnly(level, pos, rock)) {
                throw failure(
                        helper,
                        "rock at row %d of the inline level counts as layer %d (pod-only: %s)",
                        y,
                        HandBreak.layerOf(level, pos),
                        HandBreak.isPodOnly(level, pos, rock));
            }
            for (ItemStack tool : new ItemStack[] {new ItemStack(Items.IRON_PICKAXE), drill}) {
                player.setItemInHand(InteractionHand.MAIN_HAND, tool);
                if (HandBreak.progress(player, level, pos, rock).isPresent()
                        || HandBreak.slowed(player, level, pos, rock)) {
                    throw failure(
                            helper,
                            "%s on rock at row %d of the inline level is not vanilla: %s",
                            tool.getHoverName().getString(),
                            y,
                            HandBreak.progress(player, level, pos, rock));
                }
            }
        }
        helper.succeed();
    }
}
