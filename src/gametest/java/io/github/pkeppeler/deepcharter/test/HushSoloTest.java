package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.JUMP;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.creature.DrawSources;
import io.github.pkeppeler.deepcharter.creature.hush.HushData;
import io.github.pkeppeler.deepcharter.creature.hush.HushShape;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodGrowth;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTether;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.HushArena;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.UseEntity;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The Hush fought alone, start to end (#920): one player with a Prospector and what the repair station sells (a decoy,
 * a charge, a tether) cuts the Badger free, hooks it and tows it up out of the Quiet, every step through the item or
 * the pod's own input.
 */
public class HushSoloTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(HushSoloTest.class);
    /** A hall of its own, before the first of those that {@link HushTest} shares. */
    private static final int HALL = -1;
    /** The Prospector's place, east of the wreck, under the shaft it leaves by. */
    private static final double POD_EAST = 8;
    /** The longest the whole of it may take: the three minutes the thrown kit's prices were set for. */
    private static final int FIGHT_TICKS = 3 * 60 * 20;

    private static final int IN_THE_AIR_TICKS = 40;

    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + FIGHT_TICKS + 200;

    private enum Step {
        LURE,
        CUT,
        HOOK,
        CHARGE,
        FLY
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aSoloPlayerCutsHooksAndTowsTheBadgerOutWithADecoyAndACharge(GameTestHelper helper) {
        MockPlayer[] solo = {null};
        PodEntity[] pod = {null};
        Step[] step = {Step.LURE};
        int[] since = {0};
        // The decoys thrown and the tick of the last, and the charges.
        int[] thrown = {0, 0};
        int[] spent = {0};
        HushArena.start(
                helper,
                HALL,
                arena -> {
                    // The bore the crew came down by, from the hall up into the Spore Fields.
                    BlockPos foot = arena.floor().offset((int) POD_EAST, 0, 0);
                    int top = Zones.span(TestLayers.band(arena.level(), HushShape.LAYER), HushShape.ZONE)
                                    .high()
                            + 20;
                    RoomCarver.carve(
                            arena.level(),
                            foot.offset(-2, 0, -2),
                            new BlockPos(foot.getX() + 2, top, foot.getZ() + 2),
                            Blocks.AIR.defaultBlockState());
                    pod[0] = arena.pod(PodRegistry.PROSPECTOR, POD_EAST + 0.5, 0.5);
                    solo[0] = arena.person("HushSolo", 0, 4);
                    ServerPlayer player = solo[0].player();
                    Charters.found(player.level().getServer(), player.getUUID(), "Alone In The Quiet");
                },
                arena -> {
                    ServerPlayer player = solo[0].player();
                    MinecraftServer server = arena.level().getServer();
                    int now = arena.ticks();
                    expect(helper, player.isAlive(), "the player died in step %s", step[0]);
                    expect(helper, now < FIGHT_TICKS, "three minutes were not enough: still at %s", step[0]);
                    switch (step[0]) {
                        case LURE -> {
                            lure(helper, arena, solo[0], thrown);
                            step[0] = Step.CUT;
                        }
                        case CUT -> {
                            if (isSilent(arena, now, thrown)) {
                                lure(helper, arena, solo[0], thrown);
                            }
                            player.attack(arena.badger());
                            if (!PodGrowth.holds(arena.badger())) {
                                step[0] = Step.HOOK;
                                since[0] = now;
                                solo[0].teleportTo(arena.level(), arena.at(4, 3), 90f, 0f);
                            }
                        }
                        case HOOK -> {
                            hold(player, Consumable.TETHER);
                            if (now - since[0] == 5) {
                                UseEntity.on(player, arena.level(), InteractionHand.MAIN_HAND, pod[0]);
                                expect(helper, PodTether.isClipped(player), "the tether clips on the Prospector");
                            } else if (now - since[0] == 10) {
                                UseEntity.on(player, arena.level(), InteractionHand.MAIN_HAND, arena.badger());
                                expect(helper, PodTowing.isTowed(arena.badger()), "the free wreck takes the line");
                                step[0] = Step.CHARGE;
                            }
                        }
                        case CHARGE -> {
                            if (isSilent(arena, now, thrown)) {
                                lure(helper, arena, solo[0], thrown);
                            } else if (arena.tipOverFloor() < 1) {
                                solo[0].teleportTo(arena.level(), arena.at(0, 4), 90f, 0f);
                                use(helper, player, Consumable.THROWN_CHARGE);
                                spent[0]++;
                                expect(helper, player.startRiding(pod[0]), "the player boards");
                                step[0] = Step.FLY;
                                since[0] = now;
                            }
                        }
                        case FLY -> {
                            // The fuse burns out first: the Hush has to be going up as the pod does.
                            if (now - since[0] > 90) {
                                solo[0].setInput(JUMP);
                            }
                            if (HushData.hasBeaten(
                                    server,
                                    Charters.charterOfOrThrow(server, player.getUUID())
                                            .orElseThrow()
                                            .id())) {
                                LOGGER.info(
                                        "[hush] a solo player had the Badger out in {} s with {} decoys and {} charge, {} health and"
                                                + " {} of {} hull left",
                                        now / 20,
                                        thrown[0],
                                        spent[0],
                                        player.getHealth(),
                                        pod[0].hull(),
                                        pod[0].maxHull());
                                expect(
                                        helper,
                                        player.getHealth() >= player.getMaxHealth() / 2
                                                && pod[0].hull() >= pod[0].maxHull() / 2,
                                        "played well it costs less than half: %s health, %s hull",
                                        player.getHealth(),
                                        pod[0].hull());
                                expect(helper, PodTowing.isTowed(arena.badger()), "the Badger is still in tow");
                                arena.succeed();
                            }
                        }
                    }
                });
    }

    /** No decoy sounds in this hall, and none is still in the air. */
    private static boolean isSilent(HushArena arena, int now, int[] thrown) {
        return now - thrown[1] > IN_THE_AIR_TICKS
                && DrawSources.sounding(arena.level()).stream()
                        .noneMatch(decoy -> decoy.distanceTo(arena.at(0, 0)) < 2 * HushArena.HALF);
    }

    /** Throws a decoy west, away from the wreck and the pod. */
    private static void lure(GameTestHelper helper, HushArena arena, MockPlayer solo, int[] thrown) {
        solo.teleportTo(arena.level(), arena.at(0, 4), 90f, 0f);
        use(helper, solo.player(), Consumable.THROWN_DECOY);
        thrown[0]++;
        thrown[1] = arena.ticks();
    }

    private static void hold(ServerPlayer player, Consumable item) {
        if (!player.getMainHandItem().is(RepairRegistry.item(item))) {
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(RepairRegistry.item(item)));
        }
    }

    /** Throws one {@code item} the way a click does. */
    private static void use(GameTestHelper helper, ServerPlayer player, Consumable item) {
        hold(player, item);
        var result =
                player.gameMode.useItem(player, player.level(), player.getMainHandItem(), InteractionHand.MAIN_HAND);
        if (!result.consumesAction()) {
            throw failure(helper, "the throw of %s was refused: %s", item, result);
        }
    }
}
