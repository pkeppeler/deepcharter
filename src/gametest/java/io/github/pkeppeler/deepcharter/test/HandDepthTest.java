package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.HandBreak;
import io.github.pkeppeler.deepcharter.layer.HandDepth;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for rock that hardens with depth for a hand tool (#1647, {@link HandDepth}). The pin is the user's
 * rule of 2026-12-01: an iron pick digs all the way through the first zone of layer 1, the Topsoil Claims, at vanilla
 * speed. At that zone's floor it breaks the zone's hardest block, ore (hardness 3), in 15 ticks (0.75 s) and its rock
 * (hardness 1.5) in 8 ticks (0.4 s). Below the zone the break time doubles every {@code doublingRows}.
 */
public class HandDepthTest {
    private static final int Z = 41300;
    private static final int X_PIN = 41300;
    private static final int X_DEEPER = 41400;
    private static final int X_BOTTOM = 41500;
    private static final int X_TOLD = 41600;

    /** An iron pick (speed 6) on ore, hardness 3: 6 / 3 / 30 a tick, so 15 ticks. */
    private static final int IRON_ON_ORE_TICKS = 15;
    /** An iron pick on layer rock, hardness 1.5: 6 / 1.5 / 30 a tick, so 8 ticks (7.5 rounded up). */
    private static final int IRON_ON_ROCK_TICKS = 8;

    private record Rig(ServerLevel level, MockPlayer mock, BlockPos cell) {
        ServerPlayer player() {
            return mock.player();
        }
    }

    /** A room standing on the row below {@code y}, with the cell under test and the player both at {@code y}. */
    private static Rig rig(GameTestHelper helper, int x, int y, String name) {
        ServerLevel level = TestLayers.level(helper, 1);
        RoomCarver.carve(level, x - 3, x + 6, y - 3, y - 1, Z - 4, Z + 4, Blocks.STONE);
        RoomCarver.carve(level, x - 3, x + 6, y, y + 5, Z - 4, Z + 4, Blocks.AIR);
        MockPlayer mock = MockPlayers.join(helper, name);
        mock.teleportTo(level, Vec3.atBottomCenterOf(new BlockPos(x, y, Z + 2)), 180f, 0f);
        mock.player().setGameMode(GameType.SURVIVAL);
        mock.player().setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_PICKAXE));
        return new Rig(level, mock, new BlockPos(x, y, Z));
    }

    private static BlockState ore() {
        return BuiltInRegistries.BLOCK.getValue(OreType.IRONIUM.blockId()).defaultBlockState();
    }

    /** Whole ticks to break at {@code progress} a tick, forgiving float error in the last place. */
    private static int ticks(float progress) {
        return (int) Math.ceil(1.0 / progress - 1e-4);
    }

    private static int ticksAt(Rig rig, BlockState state) {
        rig.level.setBlock(rig.cell, state, 3);
        return ticks(state.getDestroyProgress(rig.player(), rig.level, rig.cell));
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void anIronPickDigsTheFirstZoneOfLayerOneAtVanillaSpeedToItsFloor(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        int floor = HandDepth.firstZoneFloor(TestLayers.band(level, 1));
        Rig rig = rig(helper, X_PIN, floor, "hd-floor");
        boolean[] ready = {false};
        FarChunks.awaitEntityTicking(helper, rig.level, rig.cell, () -> ready[0] = true);
        TestTicks.each(helper, () -> {
            if (!ready[0] || !rig.player().onGround()) {
                return;
            }
            int ore = ticksAt(rig, ore());
            if (ore > IRON_ON_ORE_TICKS) {
                throw failure(
                        helper,
                        "an iron pick takes %d ticks on ore at the first zone's floor (Y %d), expected %d",
                        ore,
                        floor,
                        IRON_ON_ORE_TICKS);
            }
            int rock = ticksAt(rig, LayerBlocks.HARDPAN.defaultBlockState());
            if (rock > IRON_ON_ROCK_TICKS) {
                throw failure(
                        helper,
                        "an iron pick takes %d ticks on rock at the first zone's floor (Y %d), expected %d",
                        rock,
                        floor,
                        IRON_ON_ROCK_TICKS);
            }
            if (!rig.player().gameMode.destroyBlock(rig.cell)
                    || !rig.level.getBlockState(rig.cell).isAir()) {
                throw failure(helper, "an iron pick could not break rock at the first zone's floor");
            }
            helper.succeed();
        });
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void belowTheFirstZoneRockDoublesItsBreakTimeEveryDoublingRows(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        int doubling = LayerTuning.DEFAULT.handBreak().doublingRows();
        int y = HandDepth.firstZoneFloor(TestLayers.band(level, 1)) - doubling;
        Rig rig = rig(helper, X_DEEPER, y, "hd-below");
        boolean[] ready = {false};
        FarChunks.awaitEntityTicking(helper, rig.level, rig.cell, () -> ready[0] = true);
        TestTicks.each(helper, () -> {
            if (!ready[0] || !rig.player().onGround()) {
                return;
            }
            int rock = ticksAt(rig, LayerBlocks.HARDPAN.defaultBlockState());
            if (rock != 2 * IRON_ON_ROCK_TICKS - 1 && rock != 2 * IRON_ON_ROCK_TICKS) {
                throw failure(
                        helper,
                        "an iron pick takes %d ticks on rock %d rows below the first zone, expected twice 7.5",
                        rock,
                        doubling);
            }
            helper.succeed();
        });
    }

    /**
     * At the last row of rock above layer 1's crust, 125 rows below the first zone, an iron pick is about 37 times
     * slower: 278 ticks (14 s) a rock, which makes hand mining pointless there. Efficiency V and Haste II do not help.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void atLayerOnesLastRowAPickIsPointlessAndEfficiencyDoesNotHelp(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        int lastRow = TestLayers.band(level, 1).minY() + CampaignBands.crustRows();
        int rows = HandDepth.firstZoneFloor(TestLayers.band(level, 1)) - lastRow;
        int expected = ticks((float) (6.0 / 1.5 / 30 / Math.pow(2, rows / 24.0)));
        Rig rig = rig(helper, X_BOTTOM, lastRow, "hd-bottom");
        boolean[] ready = {false};
        FarChunks.awaitEntityTicking(helper, rig.level, rig.cell, () -> ready[0] = true);
        TestTicks.each(helper, () -> {
            if (!ready[0] || !rig.player().onGround()) {
                return;
            }
            int plain = ticksAt(rig, LayerBlocks.GREEN_SHALE.defaultBlockState());
            if (Math.abs(plain - expected) > 1 || plain < 20 * 12) {
                throw failure(
                        helper,
                        "an iron pick takes %d ticks %d rows down, expected %d (over 12 s)",
                        plain,
                        rows,
                        expected);
            }
            ItemStack tuned = new ItemStack(Items.IRON_PICKAXE);
            tuned.enchant(
                    rig.level
                            .registryAccess()
                            .lookupOrThrow(Registries.ENCHANTMENT)
                            .getOrThrow(Enchantments.EFFICIENCY),
                    5);
            rig.player().setItemInHand(InteractionHand.MAIN_HAND, tuned);
            rig.player().addEffect(new MobEffectInstance(MobEffects.HASTE, MobEffectInstance.INFINITE_DURATION, 1));
            int boosted = ticksAt(rig, LayerBlocks.GREEN_SHALE.defaultBlockState());
            rig.player().removeAllEffects();
            if (boosted != plain) {
                throw failure(
                        helper, "Efficiency V and Haste II made it %d ticks, not the plain pick's %d", boosted, plain);
            }
            helper.succeed();
        });
    }

    /**
     * The first swing at slowed rock says why in chat, once a session, and the action bar says how much slower: two
     * times, one doubling down.
     */
    @GameTest
    public void theFirstSlowedSwingSaysWhyAndTheActionBarSaysHowMuch(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        int doubling = LayerTuning.DEFAULT.handBreak().doublingRows();
        int y = HandDepth.firstZoneFloor(TestLayers.band(level, 1)) - doubling;
        Rig rig = rig(helper, X_TOLD, y, "hd-told");
        rig.level.setBlock(rig.cell, LayerBlocks.HARDPAN.defaultBlockState(), 3);
        for (int i = 0; i < 3; i++) {
            AttackBlockCallback.EVENT
                    .invoker()
                    .interact(rig.player(), rig.level, InteractionHand.MAIN_HAND, rig.cell, Direction.UP);
        }
        // The mock reads its chat on its own tick, so a line shows a tick or two later.
        helper.runAfterDelay(3, () -> {
            long told = rig.mock.chatMessages().stream()
                    .filter(m -> m.getContents() instanceof TranslatableContents t
                            && t.getKey().equals(HandBreak.HARDENING_KEY))
                    .count();
            if (told != 1) {
                throw failure(helper, "the hardening line came %d times, expected once", told);
            }
            boolean bar = rig.mock.actionBarMessages().stream()
                    .anyMatch(m -> m.getContents() instanceof TranslatableContents t
                            && t.getKey().equals(HandBreak.SLOWED_KEY)
                            && t.getArgs().length == 1
                            && String.valueOf(t.getArgs()[0]).equals("2"));
            if (!bar) {
                throw failure(helper, "the action bar never said 2x slower: %s", rig.mock.actionBarMessages());
            }
            helper.succeed();
        });
    }

    /**
     * The slowdown is said from 1.5 times, with one decimal under 2: the first 14 rows below the Topsoil Claims (under
     * 1.5x) slow a pick but say nothing, so the line never reads "1x slower". The figure is the one the player reads.
     */
    @GameTest
    public void theSlowdownIsSaidFromOnePointFiveWithADecimalUnderTwo(GameTestHelper helper) {
        if (!HandBreak.slowedFigure(1.5).equals("1.5")
                || !HandBreak.slowedFigure(1.94).equals("1.9")
                || !HandBreak.slowedFigure(2.0).equals("2")
                || !HandBreak.slowedFigure(37.4).equals("37")) {
            throw failure(
                    helper,
                    "the figures read %s, %s, %s and %s",
                    HandBreak.slowedFigure(1.5),
                    HandBreak.slowedFigure(1.94),
                    HandBreak.slowedFigure(2.0),
                    HandBreak.slowedFigure(37.4));
        }
        ServerLevel level = TestLayers.level(helper, 1);
        int floor = HandDepth.firstZoneFloor(TestLayers.band(level, 1));
        ServerPlayer player = MockPlayers.join(helper, "hd-figure").player();
        player.setGameMode(GameType.SURVIVAL);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_PICKAXE));
        BlockState rock = LayerBlocks.HARDPAN.defaultBlockState();
        for (int rows = 1; rows <= 14; rows++) {
            BlockPos pos = new BlockPos(X_TOLD, floor - rows, Z);
            if (HandDepth.slowdown(level, pos, rock) <= 1.0) {
                throw failure(helper, "%d rows down a pick is not slowed at all", rows);
            }
            if (HandBreak.slowed(player, level, pos, rock)) {
                throw failure(
                        helper,
                        "%d rows down (%.2fx) the game says the pick is slowed",
                        rows,
                        HandDepth.slowdown(level, pos, rock));
            }
        }
        BlockPos fifteen = new BlockPos(X_TOLD, floor - 15, Z);
        String figure = HandBreak.slowedFigure(HandDepth.slowdown(level, fifteen, rock));
        if (!HandBreak.slowed(player, level, fifteen, rock) || !figure.equals("1.5")) {
            throw failure(helper, "15 rows down the line reads %s, expected 1.5", figure);
        }
        helper.succeed();
    }
}
