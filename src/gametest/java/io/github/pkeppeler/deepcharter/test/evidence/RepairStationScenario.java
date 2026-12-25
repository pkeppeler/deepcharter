package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.repair.RepairStationScreen;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.test.RepairStationClientTest;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import java.util.Locale;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "m2-repair-station" for #70: a charter repairs the hull at the station, buys dynamite at the
 * Company Store and a matter transmitter at the station, then pilots its pod, blasts the rock around it with the
 * dynamite, is carried 48 blocks away and uses the transmitter to come back. Stills of the station screen and of
 * the blast.
 */
public class RepairStationScenario extends EvidenceScenario {
    private static final int TICKS_PER_FRAME = 3;
    private static final int HOLD_FRAMES = 6;
    private static final int ROCK_RADIUS = 3;
    private static final int AWAY_BLOCKS = 48;
    private static final int HOTBAR = 9;

    @Override
    protected String name() {
        return "m2-repair-station";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            RepairStationClientTest.Scene scene =
                    singleplayer.getServer().computeOnServer(RepairStationClientTest::setUp);
            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(scene.station())));
            ClientWait.screen(context, RepairStationScreen.class);
            hold(context);
            screenshot(context, "station");

            RepairStationClientTest.clickRow(context, "REPAIR ALL");
            ClientWait.until(
                    context,
                    "the pod fully repaired",
                    () -> singleplayer
                            .getServer()
                            .computeOnServer(
                                    server -> scene.pod().hull() == scene.pod().maxHull()),
                    () -> "hull "
                            + singleplayer
                                    .getServer()
                                    .computeOnServer(server -> scene.pod().hull()));
            hold(context);
            // The explosives are the Company Store's counter (#2205); the rest of the shop is the station's.
            open(context, scene.store());
            RepairStationClientTest.clickRow(context, buy(context, Consumable.DYNAMITE));
            ClientWait.until(
                    context,
                    "one dynamite carried",
                    () -> singleplayer.getServer().computeOnServer(server -> carried(server, Consumable.DYNAMITE)) == 1,
                    () -> singleplayer.getServer().computeOnServer(server -> carried(server, Consumable.DYNAMITE))
                            + " dynamite");
            hold(context);
            open(context, scene.station());
            RepairStationClientTest.clickRow(context, buy(context, Consumable.MATTER_TRANSMITTER));
            ClientWait.until(
                    context,
                    "one matter transmitter carried",
                    () -> singleplayer
                                    .getServer()
                                    .computeOnServer(server -> carried(server, Consumable.MATTER_TRANSMITTER))
                            == 1,
                    () -> singleplayer
                                    .getServer()
                                    .computeOnServer(server -> carried(server, Consumable.MATTER_TRANSMITTER))
                            + " matter transmitters");
            hold(context);
            screenshot(context, "station-bottom");
            context.setScreen(() -> null);

            // Pilot the pod and bury it in rock, so that the blast shows.
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity pod = scene.pod();
                BlockPos middle = BlockPos.containing(pod.getBoundingBox().getCenter());
                for (BlockPos cell : BlockPos.betweenClosed(
                        middle.offset(-ROCK_RADIUS, -1, -ROCK_RADIUS),
                        middle.offset(ROCK_RADIUS, ROCK_RADIUS, ROCK_RADIUS))) {
                    if (server.overworld().getBlockState(cell).isAir()) {
                        server.overworld().setBlock(cell, Blocks.STONE.defaultBlockState(), 3);
                    }
                }
                player.startRiding(pod, true, false);
            });
            context.waitTicks(TICKS_PER_FRAME * 2);
            hold(context);
            use(singleplayer, Consumable.DYNAMITE);
            for (int i = 0; i < HOLD_FRAMES; i++) {
                context.waitTicks(TICKS_PER_FRAME);
                frame(context);
            }
            screenshot(context, "blast");

            // Carried far from the colony, then back with the transmitter.
            singleplayer.getServer().runOnServer(server -> {
                PodEntity pod = scene.pod();
                // The rest of the rock is cleared away, so that the transmitter's landing at the spawn is free.
                BlockPos middle = BlockPos.containing(pod.getBoundingBox().getCenter());
                for (BlockPos cell : BlockPos.betweenClosed(
                        middle.offset(-ROCK_RADIUS, -1, -ROCK_RADIUS),
                        middle.offset(ROCK_RADIUS, ROCK_RADIUS, ROCK_RADIUS))) {
                    if (server.overworld().getBlockState(cell).is(Blocks.STONE)) {
                        server.overworld().setBlock(cell, Blocks.AIR.defaultBlockState(), 3);
                    }
                }
                Vec3 far = pod.position().add(AWAY_BLOCKS, 0, 0);
                int ground = server.overworld()
                        .getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (int) far.x, (int) far.z);
                pod.teleport(new TeleportTransition(
                        server.overworld(),
                        new Vec3(far.x, ground, far.z),
                        Vec3.ZERO,
                        pod.getYRot(),
                        pod.getXRot(),
                        TeleportTransition.DO_NOTHING));
            });
            context.waitTicks(TICKS_PER_FRAME * 4);
            hold(context);
            use(singleplayer, Consumable.MATTER_TRANSMITTER);
            for (int i = 0; i < HOLD_FRAMES * 2; i++) {
                context.waitTicks(TICKS_PER_FRAME);
                frame(context);
            }
            screenshot(context, "arrived");
        }
    }

    private static void open(ClientGameTestContext context, BlockPos terminal) {
        context.setScreen(() -> null);
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(terminal)));
        ClientWait.screen(context, RepairStationScreen.class);
    }

    /** The label of the row that sells {@code consumable}, at its own price. */
    private static String buy(ClientGameTestContext context, Consumable consumable) {
        String name = context.computeOnClient(client -> new ItemStack(RepairRegistry.item(consumable))
                .getHoverName()
                .getString()
                .toUpperCase(Locale.ROOT));
        return Component.translatable("screen.deepcharter.repair.buy", name, Money.format(consumable.price()))
                .getString();
    }

    private static int carried(MinecraftServer server, Consumable consumable) {
        return server.getPlayerList().getPlayers().getFirst().getInventory().countItem(RepairRegistry.item(consumable));
    }

    /** Selects the bought item in the hotbar and uses it as a right click does. */
    private static void use(TestSingleplayerContext singleplayer, Consumable consumable) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            Inventory inventory = player.getInventory();
            for (int slot = 0; slot < HOTBAR; slot++) {
                if (inventory.getItem(slot).is(RepairRegistry.item(consumable))) {
                    inventory.setSelectedSlot(slot);
                }
            }
            player.gameMode.useItem(
                    player, player.level(), player.getItemInHand(InteractionHand.MAIN_HAND), InteractionHand.MAIN_HAND);
        });
    }

    private void hold(ClientGameTestContext context) {
        for (int i = 0; i < HOLD_FRAMES; i++) {
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
        }
    }
}
