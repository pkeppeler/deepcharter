package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.layer.mixin.HudOverlayAccess;
import io.github.pkeppeler.deepcharter.client.theme.TowChainLook;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.HullPaint;
import io.github.pkeppeler.deepcharter.pod.PodCoat;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.test.support.ClientLight;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Client GameTest for #1961: two pods stacked, one parked on the other's roof, both under the crosshair. A real
 * right-click picks the near one: the client outlines it, and only it, and the action bar names it by serial and paint
 * and says a sneak-click picks the next. A sneak-click picks the other, and the outline moves to it. A plain click on
 * the stack then hooks the pod not picked to the picked one. Stills: before the click, after it, after the switch.
 */
public class TowCablePickClientTest implements FabricClientGameTest {
    private static final int X = 760;
    private static final int Z = 700;
    private static final int FLOOR_Y = TestLayers.worldY(TestLayers.SURFACE, 200);
    private static final double WIDTH = Chassis.MOLE.width();
    private static final double HEIGHT = Chassis.MOLE.height();

    private static final Vec3 LOW_AT = new Vec3(X + 0.5, FLOOR_Y, Z + 0.5);
    private static final Vec3 HIGH_AT = LOW_AT.add(0, HEIGHT, 0);
    /**
     * Half a block off the low pod's east face, on the floor. The person looks up into the low pod and through its
     * roof into the high one, so the crosshair line meets both, the low one first.
     */
    private static final Vec3 STAND_AT = LOW_AT.add(WIDTH / 2 + 0.5, 0, 0);
    /** Blocks above the floor, inside the high pod, that the person looks at. */
    private static final double AIM_UP = HEIGHT + 0.4;

    private record Rig(UUID low, UUID high) {}

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TwoPlayerServer two = TwoPlayerServer.start(context)) {
            Rig rig = two.server().computeOnServer(server -> setUp(server.overworld(), two));
            ClientWait.until(
                    context,
                    "the client sees both pods",
                    client -> podIfPresent(client, rig.low()) != null && podIfPresent(client, rig.high()) != null);
            context.waitTicks(10);
            context.takeScreenshot("tow-pick-before");

            context.getInput().pressKey(options -> options.keyUse);
            awaitPick(context, two, rig.low(), rig.high(), "the click picks the near pod, the low one");
            requireLine(context, "message.deepcharter.towing.picked_more");
            context.waitTicks(5);
            context.takeScreenshot("tow-pick-first");

            context.getInput().holdKey(options -> options.keyShift);
            ClientWait.until(
                    context,
                    "the server sees the person sneak",
                    () -> two.server().computeOnServer(server -> real(server.overworld(), two)
                            .isShiftKeyDown()));
            context.getInput().pressKey(options -> options.keyUse);
            awaitPick(context, two, rig.high(), rig.low(), "a sneak-click picks the other pod, the high one");
            context.getInput().releaseKey(options -> options.keyShift);
            requireLine(context, "message.deepcharter.towing.picked_more");
            context.waitTicks(5);
            context.takeScreenshot("tow-pick-switched");
            two.server()
                    .runOnServer(server -> require(
                            !PodTowing.isTowed(TestEntities.require(server.overworld(), rig.low(), PodEntity.class)),
                            "picking hooks nothing"));

            ClientWait.until(
                    context,
                    "the server sees the person stand",
                    () -> two.server().computeOnServer(server -> !real(server.overworld(), two)
                            .isShiftKeyDown()));
            context.getInput().pressKey(options -> options.keyUse);
            ClientWait.until(
                    context,
                    "the client sees the low pod on a cable from the high one, and the pick gone",
                    client -> Optional.of(rig.high()).equals(PodTowing.towerId(pod(client, rig.low())))
                            && PodTowing.pickedPodId(ClientSession.player(client))
                                    .isEmpty());
            requireLine(context, "message.deepcharter.towing.attached");
            context.runOnClient(client -> require(
                    outline(client, rig.low()) == 0 && outline(client, rig.high()) == 0,
                    "with the pick gone, no pod is outlined"));
        }
    }

    /** Waits for the server and then the client to hold {@code picked}, and checks it alone is outlined. */
    private static void awaitPick(
            ClientGameTestContext context, TwoPlayerServer two, UUID picked, UUID other, String what) {
        ClientWait.until(
                context,
                what + " on the server",
                () -> two.server()
                        .computeOnServer(server -> PodTowing.pickedPodId(real(server.overworld(), two))
                                .filter(picked::equals)
                                .isPresent()),
                () -> two.server()
                        .computeOnServer(server -> "the server's pick is "
                                + PodTowing.pickedPodId(real(server.overworld(), two))));
        ClientWait.until(
                context,
                what + " on the client",
                client -> PodTowing.pickedPodId(ClientSession.player(client))
                        .filter(picked::equals)
                        .isPresent());
        context.runOnClient(client -> {
            int colour = TowChainLook.current().pickOutline();
            require(
                    outline(client, picked) == colour,
                    "the picked pod should be outlined in " + Integer.toHexString(colour) + ", got "
                            + Integer.toHexString(outline(client, picked)));
            require(outline(client, other) == 0, "the pod not picked should not be outlined");
        });
    }

    /** The action bar shows the line {@code key}, naming a pod by its serial and paint. */
    private static void requireLine(ClientGameTestContext context, String key) {
        ClientWait.until(
                context,
                "the action bar to show " + key,
                client -> overlay(client) instanceof Component line
                        && line.getContents() instanceof TranslatableContents words
                        && words.getKey().equals(key),
                client -> "the action bar shows " + overlay(client));
        context.runOnClient(client -> {
            String shown = Objects.requireNonNull(overlay(client)).getString();
            require(
                    shown.contains("MOLE-") && shown.contains("cobalt") != shown.contains("plum"),
                    "the line should name one pod by serial and paint, got '" + shown + "'");
        });
    }

    private static @Nullable Component overlay(Minecraft client) {
        return ((HudOverlayAccess) client.gui.hud).deepcharter$overlayMessage();
    }

    /** The outline colour the pod's renderer gives it this frame, 0 for none. */
    private static int outline(Minecraft client, UUID id) {
        PodEntity pod = pod(client, id);
        return client.getEntityRenderDispatcher()
                .getRenderer(pod)
                .createRenderState(pod, 1f)
                .outlineColor;
    }

    private static PodEntity pod(Minecraft client, UUID id) {
        return Objects.requireNonNull(podIfPresent(client, id), () -> "the client sees no pod " + id);
    }

    private static @Nullable PodEntity podIfPresent(Minecraft client, UUID id) {
        return ClientLight.clientLevel(client).getEntity(id) instanceof PodEntity pod ? pod : null;
    }

    private static ServerPlayer real(ServerLevel level, TwoPlayerServer two) {
        return level.getServer().getPlayerList().getPlayers().stream()
                .filter(player -> player != two.mock().player())
                .findFirst()
                .orElseThrow();
    }

    /**
     * A stone slab high above the terrain, two pods of the person's charter stacked on it (the high one held on the low
     * one's roof), painted apart, and the person beside them with a cable, looking into the stack.
     */
    private static Rig setUp(ServerLevel level, TwoPlayerServer two) {
        fill(level, FLOOR_Y - 8, FLOOR_Y - 1, Blocks.STONE);
        fill(level, FLOOR_Y, FLOOR_Y + 10, Blocks.AIR);
        ServerPlayer real = real(level, two);
        require(
                Charters.found(level.getServer(), real.getUUID(), "Tow Pick").isEmpty(),
                "the person should found a charter");
        CharterId charter = Charters.charterOfOrThrow(level.getServer(), real.getUUID())
                .orElseThrow()
                .id();
        PodEntity low = spawn(level, LOW_AT, charter, HullPaint.COBALT);
        PodEntity high = spawn(level, HIGH_AT, charter, HullPaint.PLUM);
        high.setNoGravity(true);
        Vec3 eye = STAND_AT.add(0, real.getEyeHeight(), 0);
        Vec3 toward = LOW_AT.add(0, AIM_UP, 0).subtract(eye);
        float yaw = (float) Math.toDegrees(Math.atan2(-toward.x, toward.z));
        float pitch = (float) -Math.toDegrees(Math.atan2(toward.y, Math.hypot(toward.x, toward.z)));
        real.teleportTo(level, STAND_AT.x, STAND_AT.y, STAND_AT.z, Set.of(), yaw, pitch, true);
        real.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PodRegistry.TOW_CABLE));
        return new Rig(low.getUUID(), high.getUUID());
    }

    private static PodEntity spawn(ServerLevel level, Vec3 at, CharterId charter, HullPaint paint) {
        PodEntity pod = TestEntities.create(PodRegistry.POD, level);
        pod.setPos(at);
        level.addFreshEntity(pod);
        PodComponents.register(pod, charter);
        PodCoat.paint(pod, paint);
        return pod;
    }

    private static void fill(ServerLevel level, int yFrom, int yTo, Block block) {
        for (int x = X - 6; x <= X + 6; x++) {
            for (int y = yFrom; y <= yTo; y++) {
                for (int z = Z - 6; z <= Z + 6; z++) {
                    level.setBlock(new BlockPos(x, y, z), block.defaultBlockState(), 3);
                }
            }
        }
    }
}
