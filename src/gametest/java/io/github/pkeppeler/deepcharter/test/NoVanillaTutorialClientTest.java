package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.TutorialToast;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState.SelectedGameMode;
import net.minecraft.client.tutorial.TutorialSteps;
import net.minecraft.world.level.GameType;

/**
 * Client GameTest for #2255: a player whose saved options are a fresh install's joins a survival world and sees no hint of
 * vanilla's tutorial, not the movement hints of the first seconds nor the tree hint after five minutes, and the saved step
 * is still theirs for another world.
 */
public class NoVanillaTutorialClientTest implements FabricClientGameTest {
    /** Past the 100 ticks after which vanilla shows its movement hint. */
    private static final int MOVEMENT_HINT_TICKS = 140;
    /** Past the 6,000 ticks (5 minutes) after which vanilla shows its tree hint. */
    private static final int TREE_HINT_TICKS = 6100;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        TutorialSteps before = context.computeOnClient(client -> client.options.tutorialStep);
        // A fresh install's value, set before the world opens as it is for a new player.
        context.runOnClient(client -> client.options.tutorialStep = TutorialSteps.MOVEMENT);
        // Survival from the start: vanilla ends the tutorial itself in any other mode.
        try (TestSingleplayerContext singleplayer = context.worldBuilder()
                .adjustSettings(settings -> settings.setGameMode(SelectedGameMode.SURVIVAL))
                .create()) {
            require(
                    singleplayer.getServer().computeOnServer(server -> server.getDefaultGameType())
                            == GameType.SURVIVAL,
                    "the world is not a survival world");
            context.waitTicks(
                    MOVEMENT_HINT_TICKS); // tick-wait: an absence has nothing to await, so it is given time to fail
            context.runOnClient(client -> {
                requireNoHint(client, "the movement hint");
                requireStep(client, TutorialSteps.MOVEMENT);

                // The step of a player who has walked and looked about. The tutorial counts its own ticks, so they need
                // no real wait.
                client.getTutorial().setStep(TutorialSteps.FIND_TREE);
                for (int tick = 0; tick < TREE_HINT_TICKS; tick++) {
                    client.getTutorial().tick();
                }
                requireNoHint(client, "the tree hint");
                requireStep(client, TutorialSteps.FIND_TREE);
            });
        } finally {
            context.runOnClient(client -> {
                client.options.tutorialStep = before;
                client.options.save();
            });
        }
    }

    private static void requireNoHint(Minecraft client, String hint) {
        require(
                client.gui.toastManager().getToast(TutorialToast.class, Toast.NO_TOKEN) == null,
                "vanilla's tutorial is showing " + hint);
    }

    private static void requireStep(Minecraft client, TutorialSteps expected) {
        TutorialSteps step = client.options.tutorialStep;
        require(step == expected, "the saved tutorial step is " + step + ", not " + expected);
    }
}
