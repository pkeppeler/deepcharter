package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.creature.hush.HushShape;
import io.github.pkeppeler.deepcharter.layer.BadgerShrine;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodGrowth;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.ThrownKit;
import io.github.pkeppeler.deepcharter.repair.ThrownKitTuning;
import io.github.pkeppeler.deepcharter.suit.SuitReserve;
import io.github.pkeppeler.deepcharter.suit.SuitTuning;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * The Badger's shrine in the real Quiet, as the scenarios of its fight stage and record it ({@link HushScenario},
 * {@link HushCutFreeScenario}, {@link HushRipplesScenario}).
 */
final class HushShrineStage {
    private static final int SETTLE_TICKS = 60;
    private static final int TICKS_PER_FRAME = 5;

    /** A hotbar slot with nothing in it: the first holds the handbook every new player is handed. */
    private static final int EMPTY_SLOT = 8;

    private static final int LIGHT_RADIUS = 16;
    /** Past everything the shrine's scenes show: it is all within the cave about it. */
    static final int RENDER_CHUNKS = 3;

    private static final int LONGEST_TICKS = 1200;

    private final EvidenceScenario scenario;
    Vec3 middle = Vec3.ZERO;
    UUID badger = new UUID(0, 0);
    UUID tower = new UUID(0, 0);

    HushShrineStage(EvidenceScenario scenario) {
        this.scenario = scenario;
    }

    /**
     * The shrine as the world makes it. SHORTCUT: the crew's bore and its pod are set down beside it, and
     * it has no charter, whose transmissions would cover the view.
     */
    void build(ClientGameTestContext context, TestSingleplayerContext game) {
        middle = game.getServer().computeOnServer(HushScenario::shrine);
        HushScenario.look(game, at(-5, 11), middle.add(1, 13, -2));
        ClientWait.arrived(context, game.getServer());
        ClientWait.lightSettled(
                context,
                game.getServer(),
                BadgerShrine.LAYER,
                (int) middle.x + HushScenario.POD_EAST,
                (int) middle.z,
                LIGHT_RADIUS);
        context.waitTicks(SETTLE_TICKS); // tick-wait: the shrine's chunks tick, and its wreck with them
        game.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.setGameMode(GameType.SURVIVAL);
            player.getInventory().clearContent();
            player.setHealth(player.getMaxHealth());
            ServerLevel level = player.level();
            PodEntity wreck = HushScenario.wreck(level, middle);
            if (!PodGrowth.holds(wreck)) {
                throw new AssertionError("the shrine's wreck should be grown in");
            }
            badger = wreck.getUUID();
            PodEntity pod = TestEntities.create(PodRegistry.PROSPECTOR, level);
            pod.setPos(at(HushScenario.POD_EAST + 0.5, 0.5));
            pod.setFuel(100f);
            level.addFreshEntity(pod);
            tower = pod.getUUID();
        });
        context.waitTicks(20); // tick-wait: the pod reaches the client
        context.runOnClient(client -> {
            client.gui.hud.getChat().clearMessages(false);
            // The crew has no charter here, so the objective line would send it to the contract terminal.
            ObjectiveHud.toggle();
            Objects.requireNonNull(client.player, "the player is in the world")
                    .getInventory()
                    .setSelectedSlot(EMPTY_SLOT);
        });
        HushScenario.look(game, at(-5, 11), middle.add(1, 13, -2));
        context.waitTicks(5); // tick-wait: the server's line that the objective is hidden reaches the client
        context.runOnClient(client -> client.gui.hud.setOverlayMessage(Component.empty(), false));
    }

    /** Whether the skin is drawn down west of the wreck, where the decoys are thrown, and not over the player. */
    boolean isOnDecoy(PodEntity wreck) {
        HushShape.Lobe lobe = HushScenario.lobe(wreck);
        return lobe.x() < middle.x - 6 && lobe.depth() > 18;
    }

    /** SHORTCUT: the player opens an air canister, which the repair station sells, without holding one. */
    static void breathe(TestSingleplayerContext game) {
        game.getServer().runOnServer(server -> {
            var _ = SuitReserve.topUp(
                    server.getPlayerList().getPlayers().getFirst(), SuitTuning.DEFAULT.canisterSeconds());
        });
    }

    Vec3 at(double east, double south) {
        return middle.add(east, 0, south);
    }

    static void toss(TestSingleplayerContext game, Consumable item) {
        game.getServer().runOnServer(server -> {
            var refused =
                    ThrownKit.throwFrom(server.getPlayerList().getPlayers().getFirst(), item, ThrownKitTuning.DEFAULT);
            if (refused.isPresent()) {
                throw new AssertionError("the throw was refused: " + refused.get());
            }
        });
    }

    /** Records {@code ticks} ticks. */
    void hold(ClientGameTestContext context, int ticks) {
        for (int tick = 0; tick < ticks; tick += TICKS_PER_FRAME) {
            context.waitTicks(TICKS_PER_FRAME - 1); // tick-wait: the recording's pace
            scenario.frame(context);
        }
    }

    /** Records, doing {@code act} on the server each frame, until {@code done}. */
    void until(
            ClientGameTestContext context,
            TestSingleplayerContext game,
            String what,
            BiConsumer<ServerPlayer, PodEntity> act,
            Predicate<PodEntity> done) {
        for (int tick = 0; tick < LONGEST_TICKS; tick += TICKS_PER_FRAME) {
            boolean there = game.getServer().computeOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity wreck = TestEntities.require(player.level(), badger, PodEntity.class);
                act.accept(player, wreck);
                return done.test(wreck);
            });
            if (there) {
                return;
            }
            context.waitTicks(TICKS_PER_FRAME - 1); // tick-wait: the recording's pace
            scenario.frame(context);
        }
        throw new AssertionError("waited " + LONGEST_TICKS + " ticks in vain: " + what);
    }
}
