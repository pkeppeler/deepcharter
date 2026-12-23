package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.charter.terminal.ContractScreen;
import io.github.pkeppeler.deepcharter.colony.HaulRoad;
import io.github.pkeppeler.deepcharter.colony.TownFuse;
import io.github.pkeppeler.deepcharter.colony.TownLights;
import io.github.pkeppeler.deepcharter.fuel.FuelRegistry;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ContractShown;
import io.github.pkeppeler.deepcharter.test.support.HaulRoadPins;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Options;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The arrival (#2201) as a new player plays it, from the first second at the road head to the lit town: sign on, search
 * the hauler, fuel and board the Mole, drill the vein, drive in and put the fuse in. The walking, the drive and every
 * click are the player's own. Three legs are cut, each a teleport: from the bay to the lip of the shaft, from the pit
 * back onto the road, and from the Mole to the breaker.
 */
public class ArrivalScenario extends EvidenceScenario {
    private static final Logger LOGGER = LoggerFactory.getLogger(ArrivalScenario.class);

    private static final float EAST = -90f;
    /** Ticks between two frames of a walk or a drive, and of a moment worth watching. */
    private static final int TRAVEL = 10;

    private static final int WATCH = 3;
    private static final int LEG_LIMIT = 3_000;

    @Override
    protected String name() {
        return "arrival";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        HaulRoadPins.built = true;
        try (TestSingleplayerContext singleplayer = context.worldBuilder()
                .setUseConsistentSettings(false)
                .adjustSettings(state -> state.setSeed("deepcharter-design-tour"))
                .create()) {
            awaitWorld(context);
            MinecraftServer server = singleplayer.getServer().computeOnServer(found -> found);
            HaulRoad road = singleplayer
                    .getServer()
                    .computeOnServer(
                            found -> HaulRoad.of(found).orElseThrow(() -> new AssertionError("there is no Haul Road")));
            singleplayer.getServer().runOnServer(found -> player(found).setGameMode(GameType.SURVIVAL));
            context.waitTicks(100); // tick-wait: the chunks round the new player draw
            long began = gameTime(singleplayer);
            watch(context, 30);
            screenshot(context, "first-second");
            signOn(context, road);
            searchTheHauler(context, road);
            screenshot(context, "hauler");
            PodEntity mole = fuelAndBoard(context, singleplayer, road);
            drill(context, singleplayer, road, mole);
            driveToTown(context, singleplayer, road, mole);
            putTheFuseIn(context, singleplayer);
            long played = gameTime(singleplayer) - began;
            LOGGER.info("[arrival] {} s of play from the first second to the lit town", played / 20);
            if (!singleplayer
                    .getServer()
                    .computeOnServer(found -> TownPower.get(server).powered())) {
                throw new AssertionError("the town is still dark at the end of the recording");
            }
            screenshot(context, "town-lit");
        } finally {
            HaulRoadPins.built = false;
        }
    }

    private void signOn(ClientGameTestContext context, HaulRoad road) {
        BlockPos terminal = road.terminal().pos();
        walkUntil(context, options -> options.keyUp, EAST, () -> playerAt(context).x >= terminal.getX() + 0.3);
        context.getInput().lookAt(terminal.above());
        watch(context, 10);
        context.getInput().pressKey(options -> options.keyUse);
        ClientWait.screen(context, ContractScreen.class);
        typeOut(context);
        context.runOnClient(client -> ContractShown.nameField(ClientSession.screen(client, ContractScreen.class))
                .setValue("Night Shift"));
        watch(context, 10);
        context.clickScreenButton("FOUND CHARTER");
        watch(context, 20);
        screenshot(context, "signed-on");
        context.runOnClient(client -> client.gui.setScreen(null));
    }

    private void searchTheHauler(ClientGameTestContext context, HaulRoad road) {
        BlockPos box = road.hauler().pos();
        walkUntil(context, options -> options.keyUp, EAST, () -> playerAt(context).x >= box.getX() + 0.4);
        context.getInput().lookAt(box);
        watch(context, 10);
        context.getInput().pressKey(options -> options.keyUse);
        watch(context, 20);
    }

    private PodEntity fuelAndBoard(ClientGameTestContext context, TestSingleplayerContext singleplayer, HaulRoad road) {
        BlockPos bay = road.stalls().getFirst().pos();
        walkUntil(context, options -> options.keyUp, EAST, () -> playerAt(context).x >= bay.getX() + 0.5);
        walkUntil(context, options -> options.keyUp, 180f, () -> playerAt(context).z <= bay.getZ() + 3.5);
        int id = singleplayer
                .getServer()
                .computeOnServer(server -> moleOf(server).getId());
        PodEntity mole = clientEntity(context, id, PodEntity.class);
        context.getInput().lookAt(bay.above());
        watch(context, 20);
        screenshot(context, "motor-pool");
        hold(context, FuelRegistry.FUEL_CAN);
        rightClick(context, mole);
        watch(context, 10);
        context.runOnClient(
                client -> ClientSession.player(client).getInventory().setSelectedSlot(emptyHotbarSlot(client)));
        rightClick(context, mole);
        ClientWait.until(
                context,
                "the player aboard",
                client -> ClientSession.player(client).getVehicle() == mole);
        watch(context, 20);
        screenshot(context, "aboard");
        return mole;
    }

    private void drill(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, HaulRoad road, PodEntity mole) {
        BlockPos shaft = road.shaft();
        cutPod(context, singleplayer, mole, shaft.getX() + 1.0, shaft.getY(), shaft.getZ() + 1.0, EAST);
        context.waitTicks(40); // tick-wait: the fall to the pit floor
        context.getInput().holdKey(options -> options.keySprint);
        for (int tick = 0; tick < LEG_LIMIT && worth(singleplayer, mole) < 100; tick += WATCH) {
            context.waitTicks(WATCH); // tick-wait: the recording's frame rate
            frame(context);
        }
        context.getInput().releaseKey(options -> options.keySprint);
        screenshot(context, "vein");
        context.getInput().holdKey(options -> options.keyJump);
        for (int tick = 0; tick < LEG_LIMIT && mole.getY() < shaft.getY() + 2; tick += WATCH) {
            context.waitTicks(WATCH); // tick-wait: the recording's frame rate
            frame(context);
        }
        context.getInput().releaseKey(options -> options.keyJump);
    }

    private void driveToTown(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, HaulRoad road, PodEntity mole) {
        BlockPos breaker = breaker(singleplayer);
        cutPod(
                context,
                singleplayer,
                mole,
                road.shaft().getX() + 10.0,
                road.shaft().getY(),
                road.roadHead().pos().getZ() + 0.5,
                EAST);
        context.getInput().lookAt(breaker.above(2));
        walkUntil(context, options -> options.keyUp, EAST, () -> mole.getX() >= breaker.getX() - 6);
        watch(context, 20);
        screenshot(context, "dark-town");
    }

    private void putTheFuseIn(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        BlockPos breaker = breaker(singleplayer);
        singleplayer.getServer().runOnServer(server -> player(server).stopRiding());
        Vec3 feet = new Vec3(breaker.getX() - 1.2, breaker.getY(), breaker.getZ() + 0.5);
        teleportLooking(singleplayer, feet, feet.add(0, 1.62, 0), Vec3.atCenterOf(breaker));
        ClientWait.arrived(context, singleplayer.getServer());
        hold(context, TownFuse.ITEM);
        ClientWait.until(
                context,
                "the crosshair on the breaker",
                client -> client.hitResult instanceof BlockHitResult hit
                        && hit.getBlockPos().equals(breaker));
        watch(context, 20);
        context.getInput().pressKey(options -> options.keyUse);
        watch(context, 20);
        context.getInput().lookAt(breaker.offset(30, 4, 0));
        watch(context, 100);
    }

    private static BlockPos breaker(TestSingleplayerContext singleplayer) {
        return singleplayer
                .getServer()
                .computeOnServer(server -> TownLights.breaker(server).orElseThrow());
    }

    /** A leg left out of the recording: the pod, its pilot aboard, is moved. */
    private static void cutPod(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            PodEntity mole,
            double x,
            double y,
            double z,
            float yaw) {
        int id = mole.getId();
        singleplayer.getServer().runOnServer(server -> podOnServer(server, id).snapTo(x, y, z, yaw, 0f));
        ClientWait.until(
                context, "the pod where it was moved", client -> mole.distanceToSqr(new Vec3(x, mole.getY(), z)) < 4);
    }

    /** Holds {@code key}, facing {@code yaw} on foot, and records until {@code there}. */
    private void walkUntil(
            ClientGameTestContext context,
            java.util.function.Function<Options, KeyMapping> key,
            float yaw,
            java.util.function.BooleanSupplier there) {
        context.runOnClient(client -> {
            var player = ClientSession.player(client);
            if (player.getVehicle() == null) {
                player.setYRot(yaw);
                player.setXRot(5f);
            }
        });
        context.getInput().holdKey(key);
        int ticks = 0;
        while (!there.getAsBoolean()) {
            context.waitTicks(1); // tick-wait: a walk is checked every tick so it stops on the spot
            if (++ticks % TRAVEL == 0) {
                frame(context);
            }
            if (ticks > LEG_LIMIT) {
                throw new AssertionError("a leg did not end, the player is at " + playerAt(context));
            }
        }
        context.getInput().releaseKey(key);
    }

    private void watch(ClientGameTestContext context, int frames) {
        for (int i = 0; i < frames; i++) {
            context.waitTicks(WATCH); // tick-wait: the recording's frame rate
            frame(context);
        }
    }

    private static Vec3 playerAt(ClientGameTestContext context) {
        return context.computeOnClient(client -> ClientSession.player(client).position());
    }

    private static void hold(ClientGameTestContext context, Item item) {
        context.runOnClient(client -> {
            var inventory = ClientSession.player(client).getInventory();
            for (int slot = 0; slot < 9; slot++) {
                if (inventory.getItem(slot).is(item)) {
                    inventory.setSelectedSlot(slot);
                    return;
                }
            }
            throw new AssertionError("no " + item + " in the hotbar");
        });
    }

    private static int emptyHotbarSlot(net.minecraft.client.Minecraft client) {
        var inventory = ClientSession.player(client).getInventory();
        for (int slot = 0; slot < 9; slot++) {
            if (inventory.getItem(slot).isEmpty()) {
                return slot;
            }
        }
        throw new AssertionError("no empty hotbar slot");
    }

    private static PodEntity moleOf(MinecraftServer server) {
        ServerPlayer player = player(server);
        Entity entity = HangarData.get(server)
                .slotOf(player.getUUID())
                // entity-query: the player stands at the bays, so their pod is loaded
                .map(slot -> server.overworld().getEntity(slot.pod()))
                .orElseThrow(() -> new AssertionError("no Mole was issued"));
        if (entity instanceof PodEntity pod) {
            return pod;
        }
        throw new AssertionError("the Mole is not loaded: " + entity);
    }

    private static long worth(TestSingleplayerContext singleplayer, PodEntity mole) {
        int id = mole.getId();
        return singleplayer
                .getServer()
                .computeOnServer(server -> podOnServer(server, id).cargo().entries().stream()
                        .flatMap(entry -> OreRegistry.typeOf(entry.stack()).stream())
                        .mapToLong(OreType::value)
                        .sum());
    }

    private static long gameTime(TestSingleplayerContext singleplayer) {
        return singleplayer
                .getServer()
                .computeOnServer(server -> server.overworld().getGameTime());
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }
}
