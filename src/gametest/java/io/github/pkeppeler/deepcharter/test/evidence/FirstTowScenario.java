package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.hangar.HangarScreen;
import io.github.pkeppeler.deepcharter.client.pod.PodScreen;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.Buildings;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.TownLights;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapters;
import io.github.pkeppeler.deepcharter.handbook.HandbookProgressData;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.hangar.TowJobSite;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.test.support.Aim;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.HangarConsole;
import io.github.pkeppeler.deepcharter.test.support.SlotClicks;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import io.github.pkeppeler.deepcharter.transmission.Transmissions;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Evidence scenario "first-tow" for #2204: the console offers the job, the player takes it, takes the free tug, flies
 * it down the railed shaft to the wreck, takes the cable from the tug's screen, gets out, hooks tug then wreck, boards,
 * climbs out, and docks in the bay for the pay and the Pay Office's fuse. The clicks and keys are real input.
 *
 * <p>SHORTCUT: the tug is carried between the bay and the shaft's mouth, and the player is turned and placed rather
 * than walked.
 */
public class FirstTowScenario extends EvidenceScenario {
    private static final Logger LOGGER = LoggerFactory.getLogger(FirstTowScenario.class);
    private static final int TICKS_PER_FRAME = 4;
    /** The recorder plays 15 frames a second: this many for {@link #TICKS_PER_FRAME} ticks is the game's own speed. */
    private static final int FRAMES_PER_SHOT = 3;

    private static final int TYPING_FRAMES = 30;
    private static final int HOLD_FRAMES = 8;
    private static final int WAIT_TICKS = 600;
    /** A sink faster than this, in blocks a tick, and the pilot taps the rotor. */
    private static final double SOFT_SINK = 0.4;

    private static final int MAX_FLIGHT_TICKS = 2400;
    /** Blocks over the ground the tug is put at over the bore, and climbs to with the wreck. */
    private static final int OVER_THE_BORE = 4;

    private static final int OVER_THE_BAY = 3;
    /** The smallest GUI. */
    private static final int SMALLEST_WIDTH = 320;

    private static final int SMALLEST_HEIGHT = 240;
    private static final double OFF_SCREEN = -10_000;

    @Override
    protected String name() {
        return "first-tow";
    }

    @Override
    protected Pacing pacing() {
        return new Pacing(TICKS_PER_FRAME, TYPING_FRAMES, HOLD_FRAMES);
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            BlockPos console = singleplayer.getServer().computeOnServer(FirstTowScenario::setUp);
            // The Company issues the player's Mole once they stand in town.
            film(context, 80);
            screenshot(context, "the-offer-in-chat");
            BlockPos breaker = singleplayer
                    .getServer()
                    .computeOnServer(server ->
                            TownLights.breaker(server, Building.PAY_OFFICE).orElseThrow());
            Vec3 atDoor = Vec3.atBottomCenterOf(breaker.west(2).north(2));
            Vec3 doorAim = Vec3.atCenterOf(breaker.west(2).south()).add(0, 0.6, 0);
            int width = context.computeOnClient(client -> client.getWindow().getScreenWidth());
            int height = context.computeOnClient(client -> client.getWindow().getScreenHeight());
            teleportLooking(singleplayer, atDoor, atDoor.add(0, 1.62, 0), doorAim);
            ClientWait.arrived(context, singleplayer.getServer());
            context.runOnClient(client -> client.gui.toastManager().clear());
            context.getInput().resizeWindow(2 * SMALLEST_WIDTH, 2 * SMALLEST_HEIGHT);
            context.runOnClient(client -> TransmissionOverlay.reset());
            context.waitTicks(20);
            context.getInput().pressKey(options -> options.keyUse);
            context.waitTicks(5); // tick-wait: the door's line reaches the action bar
            // Not an evidence frame: a narrow window lays the GUI out differently, so it is kept apart.
            context.takeScreenshot("first-tow-the-shut-door-at-320");
            context.getInput().resizeWindow(width, height);
            Vec3 atConsole = Vec3.atBottomCenterOf(console.west(2));
            teleportLooking(singleplayer, atConsole, atConsole.add(0, 1.62, 0), Vec3.atCenterOf(console));
            ClientWait.arrived(context, singleplayer.getServer());
            // With their own Mole wrecked the console says the job waits.
            singleplayer
                    .getServer()
                    .runOnServer(server -> mole(server).damageHull(mole(server).maxHull()));
            context.waitTicks(5); // tick-wait: the console's view reads the record
            film(context, 200);
            context.runOnClient(client -> {
                TransmissionOverlay.reset();
                client.gui.toastManager().clear();
            });
            openConsole(context, console);
            context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
            still(context, "job-waiting");
            context.clickScreenButton("RESTORE: $100");
            await(context, singleplayer, server -> !Wrecks.isWreck(mole(server)));
            context.waitTicks(10);
            context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
            still(context, "the-job-offered");
            HangarScreen offered = context.computeOnClient(client -> ClientSession.screen(client, HangarScreen.class));
            context.runOnClient(client -> offered.resize(SMALLEST_WIDTH, SMALLEST_HEIGHT));
            still(context, "the-job-offered-at-320");
            context.runOnClient(client -> offered.resize(
                    client.getWindow().getGuiScaledWidth(), client.getWindow().getGuiScaledHeight()));
            context.clickScreenButton("TAKE THE JOB");
            long taken = gameTime(singleplayer);
            await(context, singleplayer, server -> !wreck(server).isEmpty());
            context.waitTicks(10);
            context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
            still(context, "the-job-taken-the-tug-is-free");
            HangarScreen held = context.computeOnClient(client -> ClientSession.screen(client, HangarScreen.class));
            context.runOnClient(client -> held.resize(SMALLEST_WIDTH, SMALLEST_HEIGHT));
            still(context, "the-job-taken-at-320");
            context.runOnClient(client -> held.resize(
                    client.getWindow().getGuiScaledWidth(), client.getWindow().getGuiScaledHeight()));
            UUID wreckId = singleplayer.getServer().computeOnServer(FirstTowScenario::jobWreck);
            context.clickScreenButton("TUG: FREE");
            await(context, singleplayer, server -> !tugs(server).isEmpty());
            context.setScreen(() -> null);
            context.runOnClient(client -> TransmissionOverlay.reset());
            UUID tugId = singleplayer.getServer().computeOnServer(FirstTowScenario::boughtTug);
            film(context, 40);
            screenshot(context, "the-line-on-foot-after-the-free-tug");

            // The shaft's mouth, seen from the yard.
            BlockPos mouthBlock = singleplayer
                    .getServer()
                    .computeOnServer(server -> site(server).mouth());
            Vec3 mouth = Vec3.atBottomCenterOf(mouthBlock.above());
            Vec3 viewpoint = mouth.add(6, 1, 5);
            teleportLooking(singleplayer, viewpoint, viewpoint.add(0, 1.62, 0), mouth);
            ClientWait.arrived(context, singleplayer.getServer());
            context.runOnClient(client -> TransmissionOverlay.reset());
            context.waitTicks(20);
            still(context, "the-railed-shaft-in-the-yard");
            // Boarded in the bay by a right-click, then carried over the shaft.
            Vec3 bayTug = singleplayer
                    .getServer()
                    .computeOnServer(server -> pod(server, tugId).position());
            Vec3 beside = bayTug.add(2.0, 0, 0);
            teleportLooking(singleplayer, beside, beside.add(0, 1.62, 0), bayTug.add(0, 0.8, 0));
            ClientWait.arrived(context, singleplayer.getServer());
            useAt(context, singleplayer, tugId);
            await(context, singleplayer, server -> player(server).getVehicle() == pod(server, tugId));
            film(context, 40);
            screenshot(context, "the-line-seated-in-the-bay");
            singleplayer.getServer().runOnServer(server -> pod(server, tugId).setPos(mouth.add(0, OVER_THE_BORE, 0)));
            ClientWait.arrived(context, singleplayer.getServer());
            context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
            still(context, "over-the-shaft");
            long down = gameTime(singleplayer);

            double floor = singleplayer.getServer().computeOnServer(server ->
                    (double) site(server).floor().getY());
            for (int ticks = 0; ticks < MAX_FLIGHT_TICKS; ticks++) {
                boolean landed = singleplayer.getServer().computeOnServer(server -> {
                    PodEntity tug = pod(server, tugId);
                    return tug.getY() <= floor + 0.05 && tug.onGround();
                });
                if (landed) {
                    break;
                }
                double sink = singleplayer
                        .getServer()
                        .computeOnServer(server -> pod(server, tugId).getDeltaMovement().y);
                if (sink < -SOFT_SINK) {
                    context.getInput().holdKey(options -> options.keyJump);
                } else {
                    context.getInput().releaseKey(options -> options.keyJump);
                }
                context.waitTicks(1); // tick-wait: the rotor is tapped each tick, so the drop lands soft
                if (ticks % TICKS_PER_FRAME == 0) {
                    shot(context);
                }
                if (ticks == 40) {
                    screenshot(context, "braking-in-the-fall");
                    singleplayer.getServer().runOnServer(FirstTowScenario::transmit);
                }
                if (ticks == 120) {
                    screenshot(context, "braking-with-a-transmission-up");
                }
            }
            context.getInput().releaseKey(options -> options.keyJump);
            await(context, singleplayer, server -> pod(server, tugId).onGround());

            LOGGER.info("[first-tow] down the shaft in {} ticks", gameTime(singleplayer) - down);
            // Out without the cable first: the line says how to get it from outside.
            context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
            film(context, 60);
            context.runOnClient(client -> TransmissionOverlay.reset());
            screenshot(context, "seated-at-the-foot-of-the-shaft");
            context.getInput().holdKey(options -> options.keyShift);
            await(context, singleplayer, server -> player(server).getVehicle() == null);
            context.getInput().releaseKey(options -> options.keyShift);
            film(context, 40);
            screenshot(context, "out-without-the-cable");
            context.getInput().holdKey(options -> options.keyShift);
            useAt(context, singleplayer, tugId);
            ClientWait.screen(context, PodScreen.class);
            context.getInput().releaseKey(options -> options.keyShift);
            PodScreen screen = context.computeOnClient(client -> ClientSession.screen(client, PodScreen.class));
            Slot cable = context.computeOnClient(client -> screen.getMenu().slots.stream()
                    .filter(slot -> slot.getItem().is(PodRegistry.TOW_CABLE))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("the tug's screen shows no tow cable")));
            still(context, "the-cable-in-the-tugs-hold");
            SlotClicks.shiftClick(context, screen, cable);
            await(context, singleplayer, server -> player(server).getInventory().countItem(PodRegistry.TOW_CABLE) > 0);
            context.setScreen(() -> null);
            film(context, 20);
            int slot = hotbarSlot(singleplayer, PodRegistry.TOW_CABLE);
            context.getInput().pressKey(options -> options.keyHotbarSlots[slot]);

            Vec3 chamber = singleplayer
                    .getServer()
                    .computeOnServer(
                            server -> Vec3.atBottomCenterOf(site(server).floor()));
            Vec3 stand = chamber.add(0, 0, 2.2);
            Vec3 wreckAt = singleplayer
                    .getServer()
                    .computeOnServer(server -> pod(server, wreckId).position());
            teleportLooking(singleplayer, stand, stand.add(0, 1.62, 0), wreckAt.add(0, 1.0, 0));
            ClientWait.arrived(context, singleplayer.getServer());
            context.runOnClient(client -> TransmissionOverlay.reset());
            film(context, 40);
            screenshot(context, "the-wreck-in-its-chamber");
            useAt(context, singleplayer, tugId);
            await(
                    context,
                    singleplayer,
                    server -> PodTowing.pickedPodId(player(server)).isPresent());
            useAt(context, singleplayer, wreckId);
            await(context, singleplayer, server -> PodTowing.isTowed(pod(server, wreckId)));
            film(context, 40);
            context.runOnClient(client -> TransmissionOverlay.reset());
            screenshot(context, "hooked-on-foot");
            // The cable stays in the hand: a plain right-click on the towing tug boards it.
            useAt(context, singleplayer, tugId);
            await(context, singleplayer, server -> player(server).getVehicle() == pod(server, tugId));
            context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
            long up = gameTime(singleplayer);

            context.getInput().holdKey(options -> options.keyJump);
            boolean shot = false;
            double out = mouth.y + OVER_THE_BORE;
            for (int ticks = 0; ticks < MAX_FLIGHT_TICKS; ticks += TICKS_PER_FRAME) {
                double y = singleplayer
                        .getServer()
                        .computeOnServer(server -> pod(server, tugId).getY());
                if (y >= out) {
                    break;
                }
                film(context, TICKS_PER_FRAME);
                if (!shot && y > mouth.y + 2) {
                    context.runOnClient(client -> {
                        TransmissionOverlay.reset();
                        Objects.requireNonNull(client.player).setXRot(45f);
                    });
                    context.waitTicks(1); // tick-wait: one frame for the camera to tilt
                    screenshot(context, "climbing-out-with-the-wreck-in-tow");
                    shot = true;
                }
            }
            context.getInput().releaseKey(options -> options.keyJump);
            LOGGER.info("[first-tow] up the shaft in {} ticks", gameTime(singleplayer) - up);
            if (singleplayer
                            .getServer()
                            .computeOnServer(server -> pod(server, tugId).getY())
                    < out - 1) {
                throw new AssertionError("the tug did not climb out of the bore");
            }

            // Home: carried over the bay with the wreck on its line, it sinks onto the floor and docks.
            singleplayer.getServer().runOnServer(server -> {
                Vec3 bay = Vec3.atBottomCenterOf(
                        Colony.anchor(server, ColonyAnchor.HANGAR).orElseThrow());
                pod(server, tugId).setPos(bay.add(0, OVER_THE_BAY, 0));
                pod(server, wreckId).setPos(bay.add(2, OVER_THE_BAY, 2));
            });
            // Filmed until the tug has docked and the job has paid.
            for (int ticks = 0;
                    ticks < WAIT_TICKS
                            && singleplayer
                                    .getServer()
                                    .computeOnServer(
                                            server -> server.overworld().getEntity(wreckId) != null);
                    ticks += TICKS_PER_FRAME) {
                film(context, TICKS_PER_FRAME);
            }
            await(context, singleplayer, server -> server.overworld().getEntity(wreckId) == null);
            context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
            film(context, 20);
            screenshot(context, "job-done-and-the-fuse-lines");
            // Outside the hangar's door, looking back at the bay, so the lines are read against the town.
            Vec3 door = singleplayer
                    .getServer()
                    .computeOnServer(server -> Vec3.atBottomCenterOf(
                            Colony.anchor(server, ColonyAnchor.HANGAR).orElseThrow()));
            teleportLooking(singleplayer, door.add(4, 0, -2), door.add(4, 1.62, -2), door.add(-2, 1.5, -2));
            ClientWait.arrived(context, singleplayer.getServer());
            film(context, 100);
            screenshot(context, "home-the-pay-and-the-fuse");
            Vec3 away = Vec3.atBottomCenterOf(breaker.west(2).north(8));
            teleportLooking(singleplayer, away, away.add(0, 1.62, 0), doorAim);
            ClientWait.arrived(context, singleplayer.getServer());
            film(context, 60);
            screenshot(context, "the-arrow-to-the-breaker");
            int fuseSlot = hotbarSlot(singleplayer, Building.PAY_OFFICE.fuse());
            context.getInput().pressKey(options -> options.keyHotbarSlots[fuseSlot]);
            Vec3 atBreaker = Vec3.atBottomCenterOf(breaker.north(2).west());
            teleportLooking(
                    singleplayer,
                    atBreaker,
                    atBreaker.add(0, 1.62, 0),
                    Vec3.atCenterOf(breaker).add(-0.5, 0.4, 0));
            ClientWait.arrived(context, singleplayer.getServer());
            context.waitTicks(20);
            context.getInput().pressKey(options -> options.keyUse);
            await(context, singleplayer, server -> Buildings.isAwake(server, Building.PAY_OFFICE));
            BlockPos centre = singleplayer
                    .getServer()
                    .computeOnServer(
                            server -> Colony.placed(server).orElseThrow().center());
            Vec3 street = Vec3.atBottomCenterOf(centre.offset(-13, 1, 7));
            teleportLooking(singleplayer, street, street.add(0, 1.62, 0), Vec3.atCenterOf(centre.offset(-11, 2, 14)));
            ClientWait.arrived(context, singleplayer.getServer());
            film(context, 100);
            screenshot(context, "the-store-lit");
            LOGGER.info("[first-tow] job taken to delivered in {} ticks", gameTime(singleplayer) - taken);
        }
    }

    /** Records {@code ticks} of play at the game's own speed. */
    private void film(ClientGameTestContext context, int ticks) {
        for (int done = 0; done < ticks; done += TICKS_PER_FRAME) {
            context.waitTicks(TICKS_PER_FRAME); // tick-wait: the picture moves on between two shots
            shot(context);
        }
    }

    private void shot(ClientGameTestContext context) {
        for (int i = 0; i < FRAMES_PER_SHOT; i++) {
            frame(context);
        }
    }

    private static int hotbarSlot(TestSingleplayerContext singleplayer, Item item) {
        return singleplayer.getServer().computeOnServer(server -> {
            Inventory inventory = player(server).getInventory();
            for (int i = 0; i < Inventory.getSelectionSize(); i++) {
                if (inventory.getItem(i).is(item)) {
                    return i;
                }
            }
            throw new AssertionError(item + " is not on the hotbar");
        });
    }

    private static void transmit(MinecraftServer server) {
        CharterId charter = Charters.charterOfOrThrow(server, player(server).getUUID())
                .orElseThrow()
                .id();
        Transmissions.fire(server, charter, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "t02"));
    }

    // The player's own Mole in the bay.
    private static PodEntity mole(MinecraftServer server) {
        return Hangar.moleOf(server, player(server).getUUID())
                .orElseThrow(() -> new AssertionError("no Mole in the bay"));
    }

    private static BlockPos setUp(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        TownPowers.switchOn(server);
        if (Charters.found(server, player.getUUID(), "Night Shift").isPresent()) {
            throw new AssertionError("founding should succeed");
        }
        player.setPermanentlyInvulnerable(true);
        UUID id = player.getUUID();
        Charter charter = Charters.charterOfOrThrow(server, id).orElseThrow();
        // The test pack's sample chapter stands before chapter 1 and is no step of the game's.
        HandbookChapters.all(server).stream()
                .filter(chapter -> chapter.key().identifier().getPath().equals("sample"))
                .flatMap(chapter -> chapter.value().directives().stream())
                .forEach(entry -> HandbookProgressData.get(server).complete(charter.id(), entry.id()));
        Charters.recordDeepestPoint(server, charter.id(), 200);
        TestMoney.deposit(server, charter.id(), 500);
        player.getInventory().clearContent();
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "time set noon");
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "weather clear");
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "gamerule advance_time false");
        BlockPos console = HangarConsole.find(server).orElseThrow(() -> new AssertionError("the colony has no hangar"));
        Vec3 at = Vec3.atBottomCenterOf(console.west(2));
        player.teleportTo(server.overworld(), at.x, at.y, at.z, Set.of(), -90f, 0f, true);
        return console;
    }

    private static TowJobSite site(MinecraftServer server) {
        return TowJobSite.all(server).stream()
                .filter(found -> !found.level()
                        .getEntitiesOfClass(PodEntity.class, new AABB(found.floor()).inflate(3), Wrecks::isWreck)
                        .isEmpty())
                .findFirst()
                .orElseThrow(() -> new AssertionError("no shaft holds a wreck"));
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }

    private static long gameTime(TestSingleplayerContext singleplayer) {
        return singleplayer
                .getServer()
                .computeOnServer(server -> server.overworld().getGameTime());
    }

    /** Looks at the pod and presses the use key, as a player right-clicks it. */
    private static void useAt(ClientGameTestContext context, TestSingleplayerContext singleplayer, UUID pod) {
        Vec3 target = singleplayer
                .getServer()
                .computeOnServer(server -> pod(server, pod).getBoundingBox().getCenter());
        context.runOnClient(client -> {
            var self = Objects.requireNonNull(client.player);
            Aim aim = Aim.from(self.getEyePosition(), target);
            self.setYRot(aim.yaw());
            self.setXRot(aim.pitch());
        });
        context.waitTicks(3); // tick-wait: the crosshair picks what is looked at on the next frame
        context.getInput().pressKey(options -> options.keyUse);
    }

    /** The wreck the charter's tow job lays: the one in all the shafts. */
    private static UUID jobWreck(MinecraftServer server) {
        List<PodEntity> wrecks = wreck(server);
        if (wrecks.size() != 1) {
            throw new AssertionError("the job lays one wreck, found " + wrecks);
        }
        return wrecks.getFirst().getUUID();
    }

    private static UUID boughtTug(MinecraftServer server) {
        return HangarData.readable(server)
                .flatMap(data -> data.tugOf(player(server).getUUID()))
                .orElseThrow(() -> new AssertionError("no tug on record"))
                .pod();
    }

    private static List<PodEntity> wreck(MinecraftServer server) {
        // entity-query: the shafts are round the player at the console, so their chunks tick
        return TowJobSite.all(server).stream()
                .flatMap(found -> found
                        .level()
                        .getEntitiesOfClass(PodEntity.class, new AABB(found.floor()).inflate(3), Wrecks::isWreck)
                        .stream())
                .toList();
    }

    private static List<PodEntity> tugs(MinecraftServer server) {
        BlockPos anchor = Colony.anchor(server, ColonyAnchor.HANGAR).orElseThrow();
        // entity-query: the bay is round the player at the console, so its chunks tick
        return server.overworld()
                .getEntitiesOfClass(
                        PodEntity.class,
                        new AABB(anchor).inflate(HangarTuning.DEFAULT.bayRadius() + 2),
                        pod -> pod.getType() == PodRegistry.TUG);
    }

    private static PodEntity pod(MinecraftServer server, UUID id) {
        return (PodEntity) Objects.requireNonNull(server.overworld().getEntity(id), () -> "no pod " + id);
    }

    private void openConsole(ClientGameTestContext context, BlockPos console) {
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(console)));
        ClientWait.screen(context, HangarScreen.class);
        HangarScreen screen = context.computeOnClient(client -> ClientSession.screen(client, HangarScreen.class));
        typeOut(context, () -> screen.typewriter().done());
    }

    private static void await(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, Predicate<MinecraftServer> condition) {
        for (int tick = 0; tick < WAIT_TICKS; tick++) {
            if (singleplayer.getServer().computeOnServer(condition::test)) {
                return;
            }
            context.waitTicks(1); // tick-wait: polls the server once a tick
        }
        throw new AssertionError("the server did not reach the awaited state in " + WAIT_TICKS + " ticks");
    }
}
