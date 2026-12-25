package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.repair.RepairStationScreen;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.test.RepairStationClientTest;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import java.util.Locale;
import java.util.Objects;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.AABB;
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
    /** Where the blast is watched from, off the pod's middle: in front of the cut, a little above and aside. */
    private static final Vec3 BLAST_EYE = new Vec3(-2.5, 2, 6.5);

    /** Blocks over the pod that the rider's head takes. */
    private static final double HEADROOM = 1.5;

    private static final int BLAST_LIFT = 20;
    /** Rock down to this far under the pod's middle, so that it rests: from a flying pod the dynamite only drops. */
    private static final int FLOOR_DEPTH = 3;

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
            clearTransmissions(context);
            context.waitTicks(TICKS_PER_FRAME); // tick-wait: the next frame is drawn without them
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
            clearTransmissions(context);
            context.waitTicks(TICKS_PER_FRAME); // tick-wait: the next frame is drawn without them
            screenshot(context, "station-bottom");
            context.setScreen(() -> null);

            // Pilot the pod and bury it in rock, so that the blast shows.
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity pod = scene.pod();
                // Up in open air: where the pod stands, a station block is at the rider's head, and nothing shows.
                move(server, pod, pod.position().add(0, BLAST_LIFT, 0));
                BlockPos middle = BlockPos.containing(pod.getBoundingBox().getCenter());
                for (BlockPos cell : BlockPos.betweenClosed(
                        middle.offset(-ROCK_RADIUS, -FLOOR_DEPTH, -ROCK_RADIUS),
                        middle.offset(ROCK_RADIUS, ROCK_RADIUS, ROCK_RADIUS))) {
                    // Not in the pod or at the rider's head: a head in rock blacks the whole screen out.
                    boolean seat =
                            pod.getBoundingBox().expandTowards(0, HEADROOM, 0).intersects(new AABB(cell));
                    // Cut away towards the camera above the floor, so that the blast round the pod is in sight.
                    boolean front = cell.getZ() > middle.getZ() && cell.getY() >= pod.getBoundingBox().minY;
                    if (!seat
                            && !front
                            && server.overworld().getBlockState(cell).isAir()) {
                        server.overworld().setBlock(cell, Blocks.STONE.defaultBlockState(), 3);
                    }
                }
                player.startRiding(pod, true, false);
                // It is night by now.
                player.addEffect(new MobEffectInstance(
                        MobEffects.NIGHT_VISION, MobEffectInstance.INFINITE_DURATION, 0, false, false, false));
            });
            // Watched from outside: from inside the rock a blast is a dark screen.
            Vec3 aim = singleplayer
                    .getServer()
                    .computeOnServer(server -> scene.pod().getBoundingBox().getCenter());
            context.runOnClient(client -> watch(client, aim.add(BLAST_EYE), aim));
            context.waitTicks(TICKS_PER_FRAME * 2);
            hold(context);
            clearTransmissions(context);
            int packed = singleplayer.getServer().computeOnServer(server -> rockRound(server, aim));
            use(singleplayer, Consumable.DYNAMITE);
            ClientWait.until(
                    context,
                    "the dynamite breaking the rock",
                    () -> singleplayer.getServer().computeOnServer(server -> rockRound(server, aim)) < packed,
                    () -> packed + " blocks of rock still stand");
            context.waitTicks(1); // tick-wait: the burst is in the air
            ClientChecks.withHudHidden(context, () -> screenshot(context, "blast"));
            hold(context);
            context.runOnClient(client -> client.setCameraEntity(Objects.requireNonNull(client.player)));

            // Carried far from the colony, then back with the transmitter.
            singleplayer.getServer().runOnServer(server -> {
                PodEntity pod = scene.pod();
                // The rest of the rock is cleared away, so that the transmitter's landing at the spawn is free.
                BlockPos middle = BlockPos.containing(pod.getBoundingBox().getCenter());
                for (BlockPos cell : BlockPos.betweenClosed(
                        middle.offset(-ROCK_RADIUS, -FLOOR_DEPTH, -ROCK_RADIUS),
                        middle.offset(ROCK_RADIUS, ROCK_RADIUS, ROCK_RADIUS))) {
                    if (server.overworld().getBlockState(cell).is(Blocks.STONE)) {
                        server.overworld().setBlock(cell, Blocks.AIR.defaultBlockState(), 3);
                    }
                }
                Vec3 far = pod.position().add(AWAY_BLOCKS, 0, 0);
                int ground = server.overworld()
                        .getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (int) far.x, (int) far.z);
                move(server, pod, new Vec3(far.x, ground, far.z));
            });
            context.waitTicks(TICKS_PER_FRAME * 4);
            hold(context);
            use(singleplayer, Consumable.MATTER_TRANSMITTER);
            for (int i = 0; i < HOLD_FRAMES * 2; i++) {
                context.waitTicks(TICKS_PER_FRAME);
                frame(context);
            }
            clearTransmissions(context);
            context.waitTicks(TICKS_PER_FRAME); // tick-wait: the next frame is drawn without them
            screenshot(context, "arrived");
        }
    }

    private static void move(MinecraftServer server, PodEntity pod, Vec3 to) {
        pod.teleport(new TeleportTransition(
                server.overworld(), to, Vec3.ZERO, pod.getYRot(), pod.getXRot(), TeleportTransition.DO_NOTHING));
    }

    /** The blocks of packed rock round {@code middle}. */
    private static int rockRound(MinecraftServer server, Vec3 middle) {
        AABB packed = AABB.ofSize(middle, 2 * ROCK_RADIUS, 2 * ROCK_RADIUS, 2 * ROCK_RADIUS);
        return (int) BlockPos.betweenClosedStream(packed)
                .filter(cell -> server.overworld().getBlockState(cell).is(Blocks.STONE))
                .count();
    }

    /** The view moved to {@code eye}, looking at {@code target}, without the player leaving the pod. */
    private static void watch(Minecraft client, Vec3 eye, Vec3 target) {
        // Night vision goes with the entity the view is from, and it is night.
        ArmorStand camera = new ArmorStand(EntityTypes.ARMOR_STAND, Objects.requireNonNull(client.level));
        camera.setInvisible(true);
        camera.forceAddEffect(
                new MobEffectInstance(MobEffects.NIGHT_VISION, MobEffectInstance.INFINITE_DURATION), null);
        Vec3 look = target.subtract(eye);
        float yaw = (float) Math.toDegrees(Math.atan2(-look.x, look.z));
        float pitch = (float) -Math.toDegrees(Math.atan2(look.y, look.horizontalDistance()));
        camera.snapTo(eye.x, eye.y - camera.getEyeHeight(), eye.z, yaw, pitch);
        camera.setYHeadRot(yaw);
        camera.yHeadRotO = yaw;
        client.setCameraEntity(camera);
    }

    /** Every transmission and toast, put away so none covers a still. */
    private static void clearTransmissions(ClientGameTestContext context) {
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            client.gui.toastManager().clear();
        });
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
