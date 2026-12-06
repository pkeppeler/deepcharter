package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.EvidencePins;
import io.github.pkeppeler.deepcharter.test.support.EvidenceWorld;
import io.github.pkeppeler.deepcharter.test.support.TestColony;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "colony-pipe-run" for #1938: the ore processor's brass pipe and the Conduit's casing it runs to.
 * Stills of the casing's end from the square, of the processor's end from the apron's mouth and from behind, of the
 * whole stretch between them from above, of both from the square looking north-west, and close on the casing's end. Views are set from the
 * Conduit's and the processor's anchors, in the design tour's world.
 */
public class ColonyPipeRunScenario extends EvidenceScenario {
    private static final double EYE = 1.62;
    /** Frames recorded at each view before its still, for the chunks to render and the light to settle. */
    private static final int HOLD_FRAMES = 30;

    @Override
    protected String name() {
        return "colony-pipe-run";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder()
                .setUseConsistentSettings(false)
                .adjustSettings(state -> state.setSeed("deepcharter-design-tour"))
                .create()) {
            ClientWait.until(
                    context, "the player in the world", client -> client.player != null && client.level != null);
            EvidenceWorld.pin(context, singleplayer);
            ColonySite.Placed colony = singleplayer.getServer().computeOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setPermanentlyInvulnerable(true);
                player.getInventory().clearContent();
                player.setGameMode(GameType.CREATIVE);
                player.getAbilities().flying = true;
                player.onUpdateAbilities();
                return Colony.placed(server).orElseThrow(() -> new AssertionError("the colony was not built"));
            });
            // The Conduit's anchor is the casing's middle column on the ground; the processor's is its lower half.
            Vec3 conduit = Vec3.atBottomCenterOf(TestColony.anchor(colony, ColonyAnchor.CONDUIT));
            Vec3 processor = Vec3.atBottomCenterOf(TestColony.anchor(colony, ColonyAnchor.ORE_PROCESSOR));
            // The middle of the casing's south face, where main's stub left it, so the before and after views match;
            // the run's first cell, against that face's west column; the block behind the processor where its pipe
            // meets it.
            Vec3 casingEnd = conduit.add(0, 1, 2);
            Vec3 runStart = conduit.add(-1, 1, 2);
            Vec3 processorEnd = processor.add(0, 1, -1);
            Vec3 middle = casingEnd.add(processorEnd).scale(0.5);

            EvidencePins.handsHidden = true;
            try {
                // Below the headframe from the square's north-west corner; from the apron's mouth on the west road,
                // where a pilot sees the processor; from behind the processor; from above; from the square.
                still(context, singleplayer, casingEnd.add(-3, 1.5, 7), casingEnd.add(0, 2, 1), "pipe-at-casing");
                still(context, singleplayer, processor.add(1, 2, 8), processorEnd.add(0, 2, 0), "pipe-at-processor");
                still(
                        context,
                        singleplayer,
                        processorEnd.add(-5, 2, -3),
                        processorEnd.add(0, 1, 0),
                        "pipe-behind-processor");
                still(context, singleplayer, middle.add(0, 20, 18), middle, "pipe-run-from-above");
                still(context, singleplayer, middle.add(10, 3, 9), middle.add(0, 3, 0), "pipe-from-square");
                // Close on the casing's end, lit by night vision so the shaded face shows: the pipe meets the casing,
                // and the joint two blocks south turns it up.
                singleplayer
                        .getServer()
                        .runOnServer(server -> server.getPlayerList()
                                .getPlayers()
                                .getFirst()
                                .addEffect(new MobEffectInstance(
                                        MobEffects.NIGHT_VISION,
                                        MobEffectInstance.INFINITE_DURATION,
                                        0,
                                        false,
                                        false)));
                still(context, singleplayer, runStart.add(2.5, 0.8, 3), runStart.add(0, 0, 0.7), "pipe-casing-joint");
            } finally {
                EvidencePins.reset();
            }
        }
    }

    /** One still with no HUD, the eye at {@code eye} looking at {@code target}. */
    private void still(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, Vec3 eye, Vec3 target, String name) {
        teleportLooking(singleplayer, eye.subtract(0, EYE, 0), eye, target);
        ClientWait.arrived(context, singleplayer.getServer());
        ClientChecks.withHudHidden(context, () -> {
            tickFrames(context, HOLD_FRAMES);
            screenshot(context, name);
        });
    }
}
