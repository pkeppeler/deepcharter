package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.client.pod.LiningKeys;
import io.github.pkeppeler.deepcharter.client.pod.PodStatusHud;
import io.github.pkeppeler.deepcharter.client.pod.SeatedHotbar;
import io.github.pkeppeler.deepcharter.client.pod.SlagSlotHud;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnSprites;
import io.github.pkeppeler.deepcharter.test.support.LiningStocks;
import io.github.pkeppeler.deepcharter.test.support.OpenGround;
import io.github.pkeppeler.deepcharter.test.support.PodReadout;
import io.github.pkeppeler.deepcharter.test.support.RingPosts;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;

/**
 * Client GameTest for hand lining (#313): the pilot presses the lining key from the seat and the HUD shows the stock, then the
 * lining while it runs, then the out-of-brick line when the rack empties before the slab is done.
 */
public class PodLiningClientTest implements FabricClientGameTest {
    private static final int RACK = 3;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            OpenGround.prepare(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity pod = TestEntities.create(PodRegistry.POD, player.level());
                pod.setPos(player.position());
                player.level().addFreshEntity(pod);
                if (!player.startRiding(pod)) {
                    throw new AssertionError("the player could not mount the new pod");
                }
                PodLining.modify(pod, state -> LiningStocks.state(0, RACK, 0, false, false));
                // On open ground every side is a way out, and with no lava near the key lays nothing there (#2792).
                RingPosts.stand(pod, Blocks.STONE.defaultBlockState());
            });
            ClientWait.until(
                    context,
                    "the rack's bricks in the slot by the hotbar",
                    client -> SlagSlotHud.reading(client)
                            .filter(reading ->
                                    reading.bricks() == RACK && reading.key().isPresent())
                            .isPresent());
            context.waitTicks(2);
            // #2274: the slot is drawn where the popups are told it is, clear of the hotbar.
            context.runOnClient(client -> {
                int width = client.getWindow().getGuiScaledWidth();
                int height = client.getWindow().getGuiScaledHeight();
                HudKeepClear.Rect slot = SlagSlotHud.rect(client, width, height)
                        .orElseThrow(() -> new AssertionError("The seated rack should have a slot"));
                boolean drawn =
                        DrawnSprites.of(graphics ->
                                        client.gui.hud.extractRenderState(graphics, client.getDeltaTracker()))
                                .stream()
                                .anyMatch(sprite -> sprite.sprite().equals(SlagSlotHud.RIGHT_SPRITE)
                                        && sprite.box().x() == slot.x() - 1);
                if (!drawn
                        || slot.overlaps(SeatedHotbar.bar(width, height))
                        || slot.right() > width
                        || !HudKeepClear.rects(client, width, height).contains(slot)) {
                    throw new AssertionError("The slag slot should be drawn at " + slot
                            + ", clear of the hotbar, and listed for popups; drawn " + drawn);
                }
            });
            List<String> before = context.computeOnClient(client -> keys(
                    PodReadout.texts(client, TestEntities.vehicle(ClientSession.player(client), PodEntity.class))));
            if (before.contains("hud.deepcharter.pod.spoil")) {
                throw new AssertionError("A pod with no spoil hopper shows no spoil, but its lines are " + before);
            }

            context.getInput().pressKey(LiningKeys.LINE);
            ClientWait.until(
                    context,
                    "the lining line on the pod HUD",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod
                            && PodStatusHud.liningLine(pod).isPresent());
            ClientWait.until(
                    context,
                    "the out-of-brick line on the pod HUD",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod
                            && PodStatusHud.outOfBrickLine(pod).isPresent());

            boolean lineGone = context.computeOnClient(client -> PodStatusHud.liningLine(
                            TestEntities.vehicle(ClientSession.player(client), PodEntity.class))
                    .isEmpty());
            List<String> lines = context.computeOnClient(client -> keys(
                    PodReadout.texts(client, TestEntities.vehicle(ClientSession.player(client), PodEntity.class))));
            if (!lineGone
                    || context.computeOnClient(client -> SlagSlotHud.reading(client))
                            .isPresent()) {
                throw new AssertionError(
                        "Once the rack is empty the lining line ends and the slot goes, but lining gone " + lineGone
                                + ", lines " + lines);
            }
            long placed = singleplayer.getServer().computeOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity pod = TestEntities.vehicle(player, PodEntity.class);
                return pod.level()
                        .getBlockStates(pod.getBoundingBox().inflate(1.5))
                        .filter(state -> state.is(SlagBrick.BLOCK))
                        .count();
            });
            if (placed != RACK) {
                throw new AssertionError("The three bricks of the rack should stand round the pod, found " + placed);
            }

            // With a hopper fitted the readout shows the spoil.
            singleplayer
                    .getServer()
                    .runOnServer(server -> ScannerPods.fit(
                            server,
                            server.getPlayerList().getPlayers().getFirst(),
                            TestEntities.vehicle(
                                    server.getPlayerList().getPlayers().getFirst(), PodEntity.class),
                            ComponentTrack.SPOIL_HOPPER,
                            1));
            ClientWait.until(
                    context,
                    "the spoil on the pod HUD",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod
                            && keys(PodReadout.texts(client, pod)).contains("hud.deepcharter.pod.spoil"));
        }
    }

    private static List<String> keys(List<Component> lines) {
        return lines.stream()
                .map(line -> line.getContents() instanceof TranslatableContents contents
                        ? contents.getKey()
                        : line.getString())
                .toList();
    }
}
