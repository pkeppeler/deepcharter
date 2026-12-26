package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.client.pod.CockpitHud;
import io.github.pkeppeler.deepcharter.client.pod.OperatorHud;
import io.github.pkeppeler.deepcharter.client.pod.PodStatusHud;
import io.github.pkeppeler.deepcharter.client.theme.HudLook;
import io.github.pkeppeler.deepcharter.client.theme.SonarLook;
import io.github.pkeppeler.deepcharter.creature.Limpet;
import io.github.pkeppeler.deepcharter.pod.HullArm;
import io.github.pkeppeler.deepcharter.pod.HullSpot;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLimpetTuning;
import io.github.pkeppeler.deepcharter.pod.PodLimpets;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.pod.PodSeats;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.repair.ThrownKitEntity;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.LauncherScene;
import io.github.pkeppeler.deepcharter.test.support.LimpetScene;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Client GameTest for #921, one player alone in a flooded cavern of layer 4. In the pilot's seat of a Badger with a
 * radiator the gauges say a limpet is on, when it cracks the seal and that a sprint heats it off, all of it inside the
 * narrowest GUI, and it is drawn on the hull. From the operator's seat the panel is the arm's, the mark stands on the
 * limpet the arm takes next, the attack button alone takes them off one by one, and with none left the panel is the
 * launcher's again. On foot one click of the crosshair has one off a hull turned askew.
 */
public class LimpetClientTest implements FabricClientGameTest {
    private static final int SETTLE_TICKS = 5;
    /** GUI pixels from the middle of the screen that a stroke of the mark lies at most. */
    private static final int MARK_REACH = 14;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            singleplayer.getServer().runOnServer(server -> {
                LimpetScene.build(LimpetScene.level(server));
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setPermanentlyInvulnerable(true);
                player.teleportTo(
                        LimpetScene.level(server),
                        LimpetScene.X + 5.5,
                        LimpetScene.FLOOR_Y,
                        LimpetScene.Z + 4.5,
                        Set.of(),
                        0f,
                        0f,
                        true);
            });
            ClientWait.lightSettled(
                    context,
                    singleplayer.getServer(),
                    LimpetScene.LAYER,
                    LimpetScene.X,
                    LimpetScene.Z,
                    LimpetScene.HALF);
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer
                    .getServer()
                    .runOnServer(server -> LimpetScene.pod(
                            LimpetScene.level(server),
                            PodRegistry.BADGER,
                            Map.of(ComponentTrack.HULL, 4, ComponentTrack.RADIATOR, 1),
                            server.getPlayerList().getPlayers().getFirst()));
            awaitSeat(context, PodSeat.PILOT);
            thePilotIsToldWhatAndWhatToDo(context, singleplayer);
            everyLineFitsTheNarrowestGui(context);
            theOperatorTakesThemOff(context, singleplayer);
            aShotGoesPastOneOnTheHull(context, singleplayer);
            aHandOnFootReachesPastTheHull(context, singleplayer);
        }
    }

    private static void thePilotIsToldWhatAndWhatToDo(
            ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        require(
                context.computeOnClient(LimpetClientTest::readout).stream().noneMatch(key -> key.contains("limpets")),
                "a clean hull says nothing of limpets");
        onPod(singleplayer, pod -> PodLimpets.settle(pod, HullSpot.LEFT));
        ClientWait.until(
                context,
                "the gauges' limpet and its cure",
                client -> readout(client)
                        .containsAll(
                                List.of("hud.deepcharter.pod.limpets_crack", "hud.deepcharter.pod.limpets_fix_hot")),
                client -> "readout " + readout(client));
        ClientWait.until(
                context,
                "the limpet on the hull's left side",
                client -> podOf(client)
                                .level()
                                .getEntitiesOfClass(
                                        Limpet.class,
                                        podOf(client).getBoundingBox().inflate(2),
                                        limpet -> limpet.holder() == podOf(client) && limpet.spot() == HullSpot.LEFT)
                                .size()
                        == 1);
        // Real keys: forward and sprint, in the water, are what heats the hull.
        context.getInput().holdKey(options -> options.keySprint);
        context.getInput().holdKey(options -> options.keyUp);
        try {
            ClientWait.until(
                    context,
                    "the gauges counting the heat up",
                    client -> readout(client).contains("hud.deepcharter.pod.limpets_heating"),
                    client -> "readout " + readout(client));
        } finally {
            context.getInput().releaseKey(options -> options.keyUp);
            context.getInput().releaseKey(options -> options.keySprint);
        }
        context.takeScreenshot("limpet-pilot-gauges");
    }

    /** Every form the two lines take, at their widest, beside the readout's margin of the 320 wide GUI. */
    private static void everyLineFitsTheNarrowestGui(ClientGameTestContext context) {
        context.getInput().resizeWindow(640, 480);
        try {
            context.waitTicks(3); // tick-wait: the GUI takes the new window size on the next frame
            context.takeScreenshot("limpet-pilot-gauges-320x240");
            List<String> over = context.computeOnClient(LimpetClientTest::overflowing);
            require(over.isEmpty(), "every limpet line fits the 320 wide GUI: " + over);
        } finally {
            context.getInput().resizeWindow(854, 480);
            context.waitTicks(2); // tick-wait: the GUI takes the window's size on the next frame
        }
    }

    private static List<String> overflowing(Minecraft client) {
        int width = client.getWindow().getGuiScaledWidth();
        require(width == 320, "this is measured on the 320 wide GUI, it is " + width);
        int margin = HudLook.current().podStatusMargin();
        int most = PodLimpetTuning.DEFAULT.most();
        int hot = PodLimpetTuning.DEFAULT.heatSeconds().get(1);
        String pod = "hud.deepcharter.pod.limpets_";
        List<Component> lines = List.of(
                Component.translatable(pod + "crack", most, PodLimpetTuning.DEFAULT.firstCrackSeconds()),
                Component.translatable(pod + "hold", most),
                Component.translatable(pod + "eaten", most, PodLimpetTuning.DEFAULT.pressSeconds()),
                Component.translatable(pod + "next", most, PodLimpetTuning.DEFAULT.firstCrackSeconds()),
                Component.translatable("hud.deepcharter.pod.leak_limpets"),
                Component.translatable(pod + "press", most),
                Component.translatable(pod + "dry", PodLimpetTuning.DEFAULT.drySeconds()),
                Component.translatable(pod + "heating", hot, hot),
                Component.translatable(pod + "fix_arm"),
                Component.translatable(
                        pod + "fix_hot", hot, Component.keybind("key.sprint"), Component.keybind("key.forward")),
                Component.translatable(pod + "fix_dry", PodLimpetTuning.DEFAULT.airRows()),
                Component.translatable(pod + "fix_hand", Component.keybind("key.attack")));
        return lines.stream()
                .filter(line -> margin + client.font.width(line) > width)
                .map(Component::getString)
                .toList();
    }

    private static void theOperatorTakesThemOff(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        // A lone pilot can leave the controls only of a pod at rest.
        ClientWait.until(
                context,
                "the pod at rest on the floor",
                client -> podOf(client).onGround()
                        && podOf(client).getDeltaMovement().horizontalDistance() < 0.01);
        onPod(singleplayer, pod -> {
            ServerPlayer player = (ServerPlayer) pod.getPassengers().getFirst();
            PodSeats.Swap swap = PodSeats.swap(pod, player);
            require(
                    swap == PodSeats.Swap.TO_LAUNCHER,
                    "the lone pilot should take the operator's seat, it was " + swap);
            PodLimpets.pry(pod, HullSpot.LEFT);
            PodLimpets.settle(pod, HullSpot.RIGHT);
            PodLimpets.settle(pod, HullSpot.BACK);
        });
        awaitSeat(context, PodSeat.OPERATOR);
        ClientWait.until(context, "both limpets on the client", client -> on(client) == 2);
        lookAtNext(context);
        List<String> panel = panel(context);
        require(panel.stream().anyMatch(line -> line.contains("LIMPETS ON HULL: 2, CRACK ")), "how many: " + panel);
        require(panel.stream().anyMatch(line -> line.contains("ARM READY: RIGHT SIDE")), "which one next: " + panel);
        require(panel.stream().anyMatch(line -> line.contains("PRY IT OFF")), "what to press: " + panel);
        require(markStrokes(context) >= 4, "the mark should stand on the limpet in view: " + markStrokes(context));
        context.takeScreenshot("limpet-operator-panel");

        // The one there longest goes first, though the player looks elsewhere: the arm needs no aim.
        context.getInput().pressKey(options -> options.keyAttack);
        ClientWait.until(
                context,
                "the arm at work on the right side",
                client -> HullArm.swing(podOf(client))
                        .flatMap(HullArm.Swing::spot)
                        .filter(spot -> spot == HullSpot.RIGHT)
                        .isPresent());
        require(
                panel(context).stream().anyMatch(line -> line.contains("ARM AT WORK")),
                "the panel says the arm is busy: " + panel(context));
        ClientWait.until(context, "one limpet left", client -> on(client) == 1);
        ClientWait.until(
                context,
                "the arm at rest",
                client -> HullArm.swing(podOf(client)).isEmpty());
        context.getInput().pressKey(options -> options.keyAttack);
        ClientWait.until(context, "a clear hull", client -> on(client) == 0);
        context.waitTicks(SETTLE_TICKS); // tick-wait: the panel reads the hull once a tick
        require(
                panel(context).stream().anyMatch(line -> line.contains("NO CHARGE LOADED")),
                "the panel is the launcher's again: " + panel(context));
        require(markStrokes(context) == 0, "no mark is left with nothing to take");
    }

    /** From the operator's seat, looking at a limpet on the hull, the use button is still the launcher's. */
    private static void aShotGoesPastOneOnTheHull(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        onPod(singleplayer, pod -> {
            PodLimpets.settle(pod, HullSpot.RIGHT);
            ((ServerPlayer) pod.getPassengers().getFirst())
                    .getInventory()
                    .setItem(0, new ItemStack(RepairRegistry.item(Consumable.DYNAMITE), 2));
        });
        ClientWait.until(
                context,
                "the limpet and the dynamite on the client",
                client -> on(client) == 1
                        && OperatorHud.reading(client)
                                .filter(reading -> reading.left() == 2)
                                .isPresent());
        context.waitTicks(SETTLE_TICKS); // tick-wait: the limpet's body comes to its spot
        lookAtNext(context);
        context.takeScreenshot("limpet-shot-past-it");
        context.getInput().pressKey(options -> options.keyUse);
        ClientWait.until(
                context,
                "one charge fired",
                client -> OperatorHud.reading(client)
                        .filter(reading -> reading.left() == 1)
                        .isPresent(),
                client -> "the launcher reads " + OperatorHud.reading(client));
        ClientWait.until(
                context,
                "the blast over",
                client -> ClientSession.player(client)
                        .level()
                        .getEntitiesOfClass(
                                ThrownKitEntity.class,
                                ClientSession.player(client).getBoundingBox().inflate(40))
                        .isEmpty());
        context.waitTicks(SETTLE_TICKS); // tick-wait: what the blast did reaches the client
        require(
                context.computeOnClient(client ->
                        on(client) == 1 && onHull(client, podOf(client).getId()) != null),
                "neither the shot nor its blast takes one that is sealed on");
        onPod(singleplayer, pod -> PodLimpets.pry(pod, HullSpot.RIGHT));
    }

    /** Out of the pod, turned askew so that its box is widest: the crosshair finds the limpet and one click has it. */
    private static void aHandOnFootReachesPastTheHull(
            ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        int podId = singleplayer.getServer().computeOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            PodEntity pod = TestEntities.vehicle(player, PodEntity.class);
            player.stopRiding();
            pod.setYRot(45f);
            PodLimpets.settle(pod, HullSpot.LEFT);
            Vec3 at = HullSpot.LEFT.hold(pod).add(HullSpot.LEFT.outward(45f).scale(1.6));
            // arrived-ok: a few blocks inside the room the client already holds
            player.teleportTo(LimpetScene.level(server), at.x, LimpetScene.FLOOR_Y, at.z, Set.of(), 0f, 0f, true);
            return pod.getId();
        });
        ClientWait.until(
                context,
                "the player on foot and the limpet on the turned hull",
                client -> client.player != null && !client.player.isPassenger() && sitsLeft(client, podId));
        context.waitTicks(SETTLE_TICKS); // tick-wait: the player comes to rest after the teleport
        context.runOnClient(client -> {
            LocalPlayer player = ClientSession.player(client);
            Limpet limpet = Objects.requireNonNull(onHull(client, podId));
            float[] look = LauncherScene.look(
                    player.getEyePosition(), limpet.getBoundingBox().getCenter());
            player.setYRot(look[0]);
            player.setXRot(look[1]);
        });
        context.waitTicks(SETTLE_TICKS); // tick-wait: the crosshair picks what the new look hits
        context.takeScreenshot("limpet-by-hand");
        context.getInput().pressKey(options -> options.keyAttack);
        ClientWait.until(
                context,
                "a clear hull after one click",
                client -> client.level != null
                        && client.level.getEntity(podId) instanceof PodEntity pod
                        && PodLimpets.of(pod).grips().isEmpty(),
                client -> "the crosshair is on " + client.hitResult);
    }

    /** Whether the limpet on the pod is the one on its left: the last one's body goes a moment after its grip. */
    private static boolean sitsLeft(Minecraft client, int podId) {
        Limpet limpet = onHull(client, podId);
        return limpet != null && limpet.spot() == HullSpot.LEFT;
    }

    private static @Nullable Limpet onHull(Minecraft client, int podId) {
        if (client.level == null || !(client.level.getEntity(podId) instanceof PodEntity pod)) {
            return null;
        }
        return client
                .level
                .getEntitiesOfClass(Limpet.class, pod.getBoundingBox().inflate(3), limpet -> limpet.holder() == pod)
                .stream()
                .findFirst()
                .orElse(null);
    }

    /** Fills in the mark's colour within its reach of the middle of the screen, where the look is. */
    private static long markStrokes(ClientGameTestContext context) {
        return context.computeOnClient(client -> {
            int x = client.getWindow().getGuiScaledWidth() / 2;
            int y = client.getWindow().getGuiScaledHeight() / 2;
            return DrawnText.frame(graphics -> OperatorHud.extract(graphics, client.getDeltaTracker())).fills().stream()
                    .filter(fill -> fill.color() == SonarLook.current().chargeColor())
                    .filter(fill -> Math.abs(fill.box().x() - x) <= MARK_REACH
                            && Math.abs(fill.box().y() - y) <= MARK_REACH)
                    .count();
        });
    }

    /** Turns the view to the limpet the arm takes next, as the mouse does. */
    private static void lookAtNext(ClientGameTestContext context) {
        context.runOnClient(client -> {
            LocalPlayer player = ClientSession.player(client);
            Vec3 at = HullArm.next(podOf(client)).orElseThrow().hold(podOf(client));
            float[] look = LauncherScene.look(player.getEyePosition(), at);
            player.setYRot(look[0]);
            player.setXRot(look[1]);
        });
        context.waitTicks(SETTLE_TICKS); // tick-wait: the camera takes the look
    }

    private static List<String> panel(ClientGameTestContext context) {
        return context.computeOnClient(client ->
                DrawnText.of(graphics -> OperatorHud.extract(graphics, client.getDeltaTracker())).stream()
                        .map(DrawnText.Drawn::text)
                        .toList());
    }

    private static int on(Minecraft client) {
        return PodLimpets.of(podOf(client)).grips().size();
    }

    /** The lang keys of the seated pilot's readout. */
    private static List<String> readout(Minecraft client) {
        require(CockpitHud.showsReadout(client), "the player should have the pod's gauges");
        return PodStatusHud.readout(ClientSession.player(client), podOf(client)).stream()
                .map(line ->
                        line.text().getContents() instanceof TranslatableContents contents ? contents.getKey() : "")
                .toList();
    }

    private static PodEntity podOf(Minecraft client) {
        return TestEntities.vehicle(ClientSession.player(client), PodEntity.class);
    }

    private static void onPod(TestSingleplayerContext singleplayer, Consumer<PodEntity> action) {
        singleplayer
                .getServer()
                .runOnServer(server -> action.accept(
                        TestEntities.vehicle(server.getPlayerList().getPlayers().getFirst(), PodEntity.class)));
    }

    private static void awaitSeat(ClientGameTestContext context, PodSeat seat) {
        ClientWait.until(
                context,
                "the client in the seat " + seat,
                client -> client.player != null
                        && client.player.getVehicle() instanceof PodEntity pod
                        && PodSeat.find(pod, client.player)
                                .filter(held -> held == seat)
                                .isPresent());
    }
}
