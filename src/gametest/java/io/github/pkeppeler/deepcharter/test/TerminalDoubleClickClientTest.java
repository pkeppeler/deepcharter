package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.client.fuel.FuelPumpScreen;
import io.github.pkeppeler.deepcharter.client.hangar.HangarScreen;
import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeScreen;
import io.github.pkeppeler.deepcharter.fuel.FuelPump;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.test.support.ClientCursor;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.OpenGround;
import io.github.pkeppeler.deepcharter.test.support.RefusalScene;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.PartLabel;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.core.BlockPos;

/**
 * #2553: a double click on a button whose second press would mean something else than its first presses it once,
 * whether both clicks come before the server's answer or the second comes after it, and the page shows no refusal for
 * it. Two separate clicks, and two clicks on goods sold by the piece, are two presses.
 *
 * <p>A double click is given to the screen with the flag vanilla sets on a click inside its 250 ms, which a test that
 * waits for ticks cannot keep to with the real mouse: a tick, and so the answer, may come between two of its clicks.
 */
public class TerminalDoubleClickClientTest implements FabricClientGameTest {
    /** Long enough for every press sent to have been answered. */
    private static final int ANSWERED_TICKS = 20;

    private record Spot(double x, double y) {}

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            TestServerContext server = singleplayer.getServer();
            OpenGround.prepare(context, server);
            BlockPos at = server.computeOnServer(RefusalScene::stage);
            UUID mole = server.computeOnServer(RefusalScene::charterWithAPod);
            UUID pod = prospectorInPlaceOf(server, mole);

            aDoubleClickOnATierBuysOne(context, server, at, pod);
            UUID tanker = server.computeOnServer(world -> {
                PodEntity made = TestEntities.create(PodRegistry.POD, world.overworld());
                made.setPos(RefusalScene.player(world).position().add(0, 0, 4));
                world.overworld().addFreshEntity(made);
                PodComponents.register(made, RefusalScene.charter(world));
                return made.getUUID();
            });
            goodsSoldByThePieceAreSoldAtEachClick(context, server, at, tanker);
            server.runOnServer(world -> RefusalScene.pod(world, tanker).discard());
            aDoubleClickOnRestoreRestoresOne(context, server, at);
            context.setScreen(() -> null);
        }
    }

    private static void aDoubleClickOnATierBuysOne(
            ClientGameTestContext context, TestServerContext server, BlockPos at, UUID pod) {
        RefusalScene.open(context, server, at, TerminalTypes.UPGRADE_TERMINAL, UpgradeScreen.class);

        // Both clicks before the answer. The page opens on the scanner, whose rows start at tier 1.
        doubleClickInOneFrame(context, spot(context, "BUY TIER 1"));
        expectTier(context, server, pod, 1, "a double click before the answer");

        // The second click after the answer, which has put the next tier's row under the pointer.
        Spot next = spot(context, "BUY TIER 2");
        click(context, next, false);
        ClientWait.until(
                context,
                "the next tier's row",
                client -> RefusalScene.button(client, "BUY TIER 3").isPresent(),
                RefusalScene::said);
        click(context, next, true);
        expectTier(context, server, pod, 2, "a double click across the answer");

        // A second click while the first is unanswered, however long after it, finds the button inactive.
        UUID bare = prospectorInPlaceOf(server, pod);
        RefusalScene.open(context, server, at, TerminalTypes.UPGRADE_TERMINAL, UpgradeScreen.class);
        Spot first = spot(context, "BUY TIER 1");
        context.runOnClient(client -> {
            require(press(first, false), "the first click should be taken");
            require(!press(first, false), "the button should be inactive until the answer");
        });
        expectTier(context, server, bare, 1, "a slow double click before the answer");

        // Two separate clicks, each after the answer, buy two tiers.
        click(context, spot(context, "BUY TIER 2"), false);
        ClientWait.until(
                context,
                "the next tier's row",
                client -> RefusalScene.button(client, "BUY TIER 3").isPresent(),
                RefusalScene::said);
        click(context, spot(context, "BUY TIER 3"), false);
        expectTier(context, server, bare, 3, "two separate clicks");
        server.runOnServer(world -> RefusalScene.pod(world, bare).discard());
    }

    /** A bare pod that takes tier 3, registered to the charter, where {@code old} stood. */
    private static UUID prospectorInPlaceOf(TestServerContext server, UUID old) {
        return server.computeOnServer(world -> {
            PodEntity gone = RefusalScene.pod(world, old);
            PodEntity pod = TestEntities.create(PodRegistry.PROSPECTOR, world.overworld());
            pod.setPos(gone.position());
            gone.discard();
            world.overworld().addFreshEntity(pod);
            PodComponents.register(pod, RefusalScene.charter(world));
            return pod.getUUID();
        });
    }

    private static void goodsSoldByThePieceAreSoldAtEachClick(
            ClientGameTestContext context, TestServerContext server, BlockPos at, UUID pod) {
        server.runOnServer(world -> RefusalScene.pod(world, pod).setFuel(0f));
        RefusalScene.open(context, server, at, TerminalTypes.FUEL_PUMP, FuelPumpScreen.class);
        twoClicks(context, spot(context, "BUY 1 L"));
        context.waitTicks(ANSWERED_TICKS);
        float litres = server.computeOnServer(world -> FuelPump.litres(RefusalScene.pod(world, pod)));
        require(Math.abs(litres - 2f) < 0.01f, "two clicks on BUY 1 L should buy 2 litres, the tank holds " + litres);
    }

    private static void aDoubleClickOnRestoreRestoresOne(
            ClientGameTestContext context, TestServerContext server, BlockPos at) {
        List<UUID> wrecks = server.computeOnServer(world -> {
            List<UUID> made = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                PodEntity wreck = TestEntities.create(PodRegistry.POD, world.overworld());
                wreck.setPos(RefusalScene.player(world).position().add(3 * i - 3, 0, 4));
                world.overworld().addFreshEntity(wreck);
                PodComponents.register(wreck, RefusalScene.charter(world));
                wreck.damageHull(wreck.maxHull());
                made.add(wreck.getUUID());
            }
            return made;
        });
        RefusalScene.open(context, server, at, HangarTerminal.TYPE, HangarScreen.class);

        doubleClickInOneFrame(context, spot(context, "RESTORE"));
        expectRestored(context, server, wrecks, 1, "a double click before the answer");

        Spot restore = spot(context, "RESTORE");
        click(context, restore, false);
        context.waitTicks(ANSWERED_TICKS);
        click(context, restore, true);
        expectRestored(context, server, wrecks, 2, "a double click across the answer");
    }

    private static Spot spot(ClientGameTestContext context, String label) {
        ClientWait.until(
                context,
                "the button " + label,
                client -> client.gui.screen() != null
                        && RefusalScene.button(client, label).isPresent(),
                RefusalScene::said);
        return context.computeOnClient(client -> {
            Button button = RefusalScene.button(client, label).orElseThrow();
            return new Spot(button.getX() + button.getWidth() / 2.0, button.getY() + button.getHeight() / 2.0);
        });
    }

    /** A double click whose two clicks are taken in one client task, so no answer can come between. */
    private static void doubleClickInOneFrame(ClientGameTestContext context, Spot at) {
        context.runOnClient(client -> {
            require(press(at, false), "the first click should be taken");
            press(at, true);
        });
    }

    /** Two clicks of the real mouse, as a player makes them. */
    private static void twoClicks(ClientGameTestContext context, Spot at) {
        ClientCursor.moveTo(context, at.x(), at.y());
        context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
        context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
    }

    private static void click(ClientGameTestContext context, Spot at, boolean doubleClick) {
        context.runOnClient(client -> press(at, doubleClick));
    }

    private static boolean press(Spot at, boolean doubleClick) {
        return RefusalScene.screen(Minecraft.getInstance())
                .mouseClicked(
                        new MouseButtonEvent(at.x(), at.y(), new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0)),
                        doubleClick);
    }

    private static void expectTier(
            ClientGameTestContext context, TestServerContext server, UUID pod, int tier, String after) {
        context.waitTicks(ANSWERED_TICKS);
        int held = server.computeOnServer(
                world -> PodComponents.partOf(RefusalScene.pod(world, pod), ComponentTrack.SCANNER)
                        .map(PartLabel::tier)
                        .orElse(0));
        String refused = context.computeOnClient(RefusalScene::refusals);
        require(
                held == tier && refused.isEmpty(),
                after + " should leave tier " + tier + " and no refusal: tier " + held + ", '" + refused + "'");
    }

    private static void expectRestored(
            ClientGameTestContext context, TestServerContext server, List<UUID> wrecks, int count, String after) {
        context.waitTicks(ANSWERED_TICKS);
        long restored = server.computeOnServer(world -> wrecks.stream()
                .filter(id -> !Wrecks.isWreck(RefusalScene.pod(world, id)))
                .count());
        String refused = context.computeOnClient(RefusalScene::refusals);
        require(
                restored == count && refused.isEmpty(),
                after + " should leave " + count + " restored and no refusal: " + restored + ", '" + refused + "'");
    }
}
