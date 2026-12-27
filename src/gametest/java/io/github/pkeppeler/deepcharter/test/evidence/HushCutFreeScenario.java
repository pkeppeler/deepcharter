package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodGrowth;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.server.level.ServerPlayer;

/**
 * Evidence scenario "hush-cut-free" for #920: the fight of "hush" ({@link HushScenario}) to its end. A decoy draws the
 * skin off while the wreck is cut free; a charge into its body; and the tow out through the roof.
 */
public class HushCutFreeScenario extends EvidenceScenario {
    @Override
    protected String name() {
        return "hush-cut-free";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext game = context.worldBuilder().create()) {
            awaitWorld(context);
            HushFight fight = new HushFight(this);
            withRenderDistance(context, HushFight.RENDER_CHUNKS, () -> {
                fight.stage(context, game);
                lureAndCut(context, game, fight);
                chargeAndTow(context, game, fight);
            });
        }
    }

    private void lureAndCut(ClientGameTestContext context, TestSingleplayerContext game, HushFight fight) {
        HushScenario.look(game, fight.at(0.5, 7), fight.at(-20, 7).add(0, HushScenario.EYE, 0));
        HushFight.toss(game, Consumable.THROWN_DECOY);
        HushScenario.look(game, fight.at(2.5, 5), fight.at(-12, 7).add(0, 9, 0));
        fight.until(context, game, "it lies on the decoy", (player, wreck) -> player.attack(wreck), fight::isOnDecoy);
        screenshot(context, "hush-cut-free-5-a-decoy-draws-it-off");
        HushFight.breathe(game);
        fight.until(
                context,
                game,
                "the wreck is free",
                (player, wreck) -> {
                    // SHORTCUT: nothing more comes for the player while the last strands are cut. The grip still takes
                    // them, but crushes no one: a crush shoves the server's player before the client has heard, and
                    // vanilla then logs its "standing on air" resend.
                    player.setHealth(player.getMaxHealth());
                    player.setPermanentlyInvulnerable(true);
                    player.attack(wreck);
                },
                wreck -> !PodGrowth.holds(wreck));
        fight.hold(context, 10);
        screenshot(context, "hush-cut-free-6-cut-free-in-its-grip");
        game.getServer()
                .runOnServer(
                        server -> server.getPlayerList().getPlayers().getFirst().setPermanentlyInvulnerable(false));
    }

    private void chargeAndTow(ClientGameTestContext context, TestSingleplayerContext game, HushFight fight) {
        HushScenario.look(game, fight.at(2.5, 5), fight.at(-20, 7).add(0, HushScenario.EYE, 0));
        HushFight.toss(game, Consumable.THROWN_DECOY);
        HushScenario.look(game, fight.at(2.5, 5), fight.at(-9, 7).add(0, 9, 0));
        fight.until(context, game, "it is down again", (player, wreck) -> {}, fight::isOnDecoy);
        fight.hold(context, 40);
        HushScenario.look(game, fight.at(2.5, 5), fight.at(-20, 7).add(0, HushScenario.EYE, 0));
        HushFight.toss(game, Consumable.THROWN_CHARGE);
        HushScenario.look(game, fight.at(2.5, 5), fight.at(-9, 7).add(0, 12, 0));
        fight.hold(context, 95);
        screenshot(context, "hush-cut-free-7-a-charge-drives-it-up");
        ClientWait.arrived(context, game.getServer());
        game.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            PodEntity pod = TestEntities.require(player.level(), fight.tower, PodEntity.class);
            PodTowing.attach(pod, TestEntities.require(player.level(), fight.badger, PodEntity.class));
            if (!player.startRiding(pod)) {
                throw new AssertionError("the player should board the Prospector");
            }
        });
        // The view the game gives every pilot as they board; the test client keeps its own until told.
        context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
        fight.hold(context, 20);
        context.getInput().holdKey(options -> options.keyJump);
        fight.until(
                context,
                game,
                "the Badger is out of the Quiet",
                (player, wreck) -> {},
                wreck -> !PodGrowth.of(wreck).awake());
        fight.hold(context, 20);
        screenshot(context, "hush-cut-free-8-out-of-the-quiet");
        context.getInput().releaseKey(options -> options.keyJump);
        fight.hold(context, 10);
    }
}
