package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.layer.BadgerShrine;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodGrowth;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.wreck.ShrineWreck;
import io.github.pkeppeler.deepcharter.wreck.WreckTuning;
import java.util.Objects;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "shrine-second-crew" for #2551: the Badger's shrine after a first crew has had her, its offering and
 * the floor under her gone; a line for who stands there while something built leaves her no room; and, once the player
 * has been away, the next Badger on the same floor, grown in, with the Hush awake at the first cut.
 */
public class ShrineSecondCrewScenario extends EvidenceScenario {
    private static final int SETTLE_TICKS = 60;
    private static final int TICKS_PER_FRAME = 5;
    private static final int LIGHT_RADIUS = 16;
    /** A hotbar slot with nothing in it: the first holds the handbook every new player is handed. */
    private static final int EMPTY_SLOT = 8;

    private Vec3 middle = Vec3.ZERO;

    @Override
    protected String name() {
        return "shrine-second-crew";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext game = context.worldBuilder().create()) {
            awaitWorld(context);
            theFirstCrewHasBeen(context, game);
            screenshot(context, "shrine-1-after-the-first-crew");
            hold(context, 30);
            builtOn(context, game);
            theNextLiesThere(context, game);
            theHushWakes(context, game);
        }
    }

    /**
     * SHORTCUT: the first crew restores its Badger here and now, and what it dug is dug at once. The player has no
     * charter, whose transmissions would cover the view, and is due a Badger as a second crew is.
     */
    private void theFirstCrewHasBeen(ClientGameTestContext context, TestSingleplayerContext game) {
        middle = game.getServer().computeOnServer(HushScenario::shrine);
        HushScenario.look(game, viewpoint(), middle.add(0, 1, 0));
        ClientWait.arrived(context, game.getServer());
        ClientWait.lightSettled(
                context, game.getServer(), BadgerShrine.LAYER, (int) middle.x, (int) middle.z, LIGHT_RADIUS);
        context.waitTicks(SETTLE_TICKS); // tick-wait: the shrine's chunks tick, and its wreck with them
        game.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.setGameMode(GameType.SURVIVAL);
            player.getInventory().clearContent();
            ServerLevel level = player.level();
            PodEntity wreck = HushScenario.wreck(level, middle);
            CharterId first = CharterId.random();
            PodComponents.register(wreck, first);
            wreck.discard();
            if (!ShrineWreck.hasHadItsBadger(server, first)) {
                throw new AssertionError("the first crew should have had its Badger");
            }
            BlockPos corner = BlockPos.containing(middle);
            BlockPos.betweenClosed(corner.offset(-2, -3, -2), corner.offset(1, -1, 1))
                    .forEach(at -> level.setBlockAndUpdate(at, Blocks.AIR.defaultBlockState()));
            BlockPos.betweenClosed(corner.offset(-2, 0, 2), corner.offset(1, 0, 2))
                    .forEach(at -> level.setBlockAndUpdate(at, Blocks.AIR.defaultBlockState()));
            level.setBlockAndUpdate(
                    corner.offset(BadgerShrine.OFFERING_U, -1, BadgerShrine.OFFERING_V),
                    Blocks.AIR.defaultBlockState());
        });
        context.runOnClient(client -> {
            client.gui.hud.getChat().clearMessages(false);
            // With no charter the objective line would send the player to the contract terminal.
            ObjectiveHud.toggle();
            Objects.requireNonNull(client.player, "the player is in the world")
                    .getInventory()
                    .setSelectedSlot(EMPTY_SLOT);
        });
        context.waitTicks(80); // tick-wait: the line that says the objective is hidden fades
        settled(context, game);
    }

    /** A bridge over the hole, a block high, and what whoever stands there reads. */
    private void builtOn(ClientGameTestContext context, TestSingleplayerContext game) {
        bridge(game, true);
        away(context, game);
        context.waitTicks(3 * WreckTuning.DEFAULT.convoyTicks()); // tick-wait: the shrine is looked at with nobody by
        HushScenario.look(game, viewpoint(), middle.add(0, 1, 0));
        ClientWait.arrived(context, game.getServer());
        settled(context, game);
        context.waitTicks(3 * WreckTuning.DEFAULT.convoyTicks()); // tick-wait: the line comes with a look
        screenshot(context, "shrine-2-built-on-says-why");
        hold(context, 20);
        bridge(game, false);
    }

    private void theNextLiesThere(ClientGameTestContext context, TestSingleplayerContext game) {
        away(context, game);
        ClientWait.until(
                context,
                "the next Badger on the shrine",
                () -> game.getServer()
                        .computeOnServer(server -> !TestLayers.level(server, BadgerShrine.LAYER)
                                .getEntitiesOfClass(PodEntity.class, AABB.ofSize(middle, 8, 8, 8))
                                .isEmpty()),
                () -> "the shrine is empty");
        HushScenario.look(game, viewpoint(), middle.add(0, 2, 0));
        ClientWait.arrived(context, game.getServer());
        settled(context, game);
        game.getServer().runOnServer(server -> {
            PodEntity wreck = HushScenario.wreck(TestLayers.level(server, BadgerShrine.LAYER), middle);
            if (!PodGrowth.holds(wreck) || PodGrowth.of(wreck).awake() || wreck.getY() != middle.y) {
                throw new AssertionError("she should lie grown in on the shrine's floor, the Hush asleep");
            }
        });
        hold(context, 20);
        screenshot(context, "shrine-3-the-next-badger");
        hold(context, 30);
    }

    private void theHushWakes(ClientGameTestContext context, TestSingleplayerContext game) {
        HushScenario.look(game, middle.add(0.5, 0, 4.6), middle.add(0, 2, 0));
        ClientWait.arrived(context, game.getServer());
        hold(context, 20);
        for (int tick = 0; tick < 1200; tick += TICKS_PER_FRAME) {
            boolean down = game.getServer().computeOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity wreck = HushScenario.wreck(player.level(), middle);
                player.attack(wreck);
                return HushScenario.lobe(wreck).depth() > 14;
            });
            hold(context, TICKS_PER_FRAME);
            if (down) {
                HushScenario.look(game, middle.add(0.5, 0, 4.6), middle.add(0.5, 14, 2));
                hold(context, TICKS_PER_FRAME);
                screenshot(context, "shrine-4-the-hush-wakes-for-the-second-crew");
                hold(context, 20);
                return;
            }
        }
        throw new AssertionError("the Hush did not come down on the cutter");
    }

    /** Planks at knee height over the hole: a crew's bridge, which the wreck has no room under. */
    private void bridge(TestSingleplayerContext game, boolean stands) {
        game.getServer().runOnServer(server -> {
            BlockPos corner = BlockPos.containing(middle);
            RoomCarver.carve(
                    TestLayers.level(server, BadgerShrine.LAYER),
                    corner.offset(-4, 0, -1),
                    corner.offset(3, 0, 0),
                    (stands ? Blocks.OAK_PLANKS : Blocks.AIR).defaultBlockState());
        });
    }

    /** Off to where nobody can see the shrine, near enough for its next wreck to be set. */
    private void away(ClientGameTestContext context, TestSingleplayerContext game) {
        Vec3 there = middle.add(0, 0, WreckTuning.DEFAULT.convoyUnseen() + 12);
        game.getServer().runOnServer(server -> {
            BlockPos at = BlockPos.containing(there);
            RoomCarver.carve(
                    TestLayers.level(server, BadgerShrine.LAYER),
                    at.offset(-1, 0, -1),
                    at.offset(1, 2, 1),
                    Blocks.AIR.defaultBlockState());
        });
        HushScenario.look(game, there, there.add(0, 1, 5));
        ClientWait.arrived(context, game.getServer());
    }

    private Vec3 viewpoint() {
        return middle.add(-6, 0, 8);
    }

    private void settled(ClientGameTestContext context, TestSingleplayerContext game) {
        ClientWait.lightSettled(
                context, game.getServer(), BadgerShrine.LAYER, (int) middle.x, (int) middle.z, LIGHT_RADIUS);
        context.waitTicks(20); // tick-wait: the view comes to rest
    }

    /** Records {@code ticks} ticks. */
    private void hold(ClientGameTestContext context, int ticks) {
        for (int tick = 0; tick < ticks; tick += TICKS_PER_FRAME) {
            context.waitTicks(TICKS_PER_FRAME - 1); // tick-wait: the recording's pace
            frame(context);
        }
    }
}
