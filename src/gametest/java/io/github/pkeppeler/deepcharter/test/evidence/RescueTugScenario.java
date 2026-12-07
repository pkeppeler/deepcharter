package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.hangar.HangarScreen;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeScreen;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarParts;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.terminal.PodChoice;
import io.github.pkeppeler.deepcharter.terminal.TerminalFeature;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import io.github.pkeppeler.deepcharter.test.TugUpgradeClientTest;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.HangarConsole;
import io.github.pkeppeler.deepcharter.test.support.TerminalParts;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.UseEntity;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "m2-rescue-tug" for #1627: the hangar console sells a rescue tug, shown with the row's tip at the
 * smallest GUI, and the player buys one. It stands in the bay, beside a Mole for scale. The player flies it down a dug
 * shaft to a wrecked Mole, gets out, sees the tug in the 2 x 2 shaft, hooks the wreck with a tow cable, the tug first,
 * and climbs out of the shaft with the wreck below. Back in the bay the tug docks and is used up, with its line on the
 * action bar, leaving the wreck by the console, and the console restores it.
 *
 * <p>SHORTCUT: the colony has no dug shaft by the bay, so the tug is carried to one in the sky, a rock with a 2-wide
 * shaft and a tunnel at its foot, cut open behind an invisible wall; and back over the bay after the climb.
 */
public class RescueTugScenario extends EvidenceScenario {
    private static final int TICKS_PER_FRAME = 3;
    private static final int TYPING_FRAMES = 30;
    private static final int HOLD_FRAMES = 8;
    private static final int WAIT_TICKS = 400;
    private static final long ACCOUNT = 1_000;
    /** The rock with the shaft stands this far east of the hangar anchor, in the sky. */
    private static final int SHAFT_EAST = 64;

    private static final int FLOOR_Y = SKY_SLAB_Y;
    private static final int ROCK_HEIGHT = 10;
    /** A sink faster than this, in blocks a tick, and the pilot taps the rotor: the drop must land soft. */
    private static final double SOFT_SINK = 0.4;

    private static final int MAX_FALL_TICKS = 300;
    private static final int MAX_CLIMB_TICKS = 600;
    /** Blocks over the rock's top the tug climbs before it is carried home, so the wreck is out of the shaft too. */
    private static final int OVER_THE_TOP = 10;
    /** Blocks over the bay's floor the tug is carried to, from where it sinks onto the floor and docks. */
    private static final int OVER_THE_BAY = 3;
    /** Blocks east and south of a pod the player stands to film it. */
    private static final double BESIDE = 3.5;
    /** Blocks from the middle of the tug and the Mole the camera stands, side on. */
    private static final double SIDE_ON = 5;
    /** Blocks south of the rock's corner the camera stands to see into the shaft through its invisible wall. */
    private static final double OUTSIDE_SOUTH = 5.5;
    /** The smallest GUI. */
    private static final int SMALLEST_WIDTH = 320;

    private static final int SMALLEST_HEIGHT = 240;
    /** Far off the window, so no row is hovered and no tip covers the still. */
    private static final double OFF_SCREEN = -10_000;

    @Override
    protected String name() {
        return "m2-rescue-tug";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            BlockPos console = singleplayer.getServer().computeOnServer(RescueTugScenario::setUp);
            context.waitTicks(40);
            openConsole(context, console);
            screenshot(context, "hangar-console-sells-a-tug");
            long price = HangarTuning.DEFAULT.tugPrice();
            String tugLabel = "RESCUE TUG: $" + Money.format(price);
            // At the smallest GUI, 320 by 240, with the pointer on the tug's row: its tip says what a tug is.
            HangarScreen shown = context.computeOnClient(client -> ClientSession.screen(client, HangarScreen.class));
            context.runOnClient(client -> shown.resize(SMALLEST_WIDTH, SMALLEST_HEIGHT));
            double[] row = context.computeOnClient(client -> ClientChecks.buttons(shown).stream()
                    .filter(button -> button.getMessage().getString().equals(tugLabel))
                    .findFirst()
                    .map(button -> new double[] {
                        (button.getX() + button.getWidth() / 2.0)
                                * client.getWindow().getGuiScale(),
                        (button.getY() + button.getHeight() / 2.0)
                                * client.getWindow().getGuiScale()
                    })
                    .orElseThrow(() -> new AssertionError("the console has no " + tugLabel + " row")));
            context.getInput().setCursorPos(row[0], row[1]);
            hold(context);
            screenshot(context, "the-rescue-tug-row-at-320");
            context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
            context.runOnClient(client -> shown.resize(
                    client.getWindow().getGuiScaledWidth(), client.getWindow().getGuiScaledHeight()));
            long before = singleplayer.getServer().computeOnServer(RescueTugScenario::balance);
            context.clickScreenButton(tugLabel);
            await(
                    context,
                    singleplayer,
                    server -> balance(server) == before - price && tug(server).isPresent());
            context.waitTicks(5);
            context.setScreen(() -> null);
            context.runOnClient(client -> TransmissionOverlay.reset());
            // SHORTCUT: the colony's upgrade terminal is across town, so its screen opens here on the view a tug with
            // the crafted tier 1 tank sends: the tank ladder in the tug's litres, every other track dimmed.
            TerminalView upgrade = new TerminalView(
                    console,
                    TerminalTypes.UPGRADE_TERMINAL.id(),
                    Optional.<TerminalFeature>of(TugUpgradeClientTest.tugView(1)),
                    List.of(),
                    PodChoice.NONE);
            context.setScreen(() -> new UpgradeScreen(upgrade));
            UpgradeScreen upgradeScreen =
                    context.computeOnClient(client -> ClientSession.screen(client, UpgradeScreen.class));
            ClientWait.until(
                    context,
                    "the upgrade screen typed",
                    client -> upgradeScreen.typewriter().done());
            hold(context);
            screenshot(context, "a-tug-at-the-upgrade-terminal");
            context.runOnClient(client -> upgradeScreen.resize(SMALLEST_WIDTH, SMALLEST_HEIGHT));
            ClientWait.until(
                    context,
                    "the upgrade screen typed at 320",
                    client -> upgradeScreen.typewriter().done());
            hold(context);
            screenshot(context, "a-tug-at-the-upgrade-terminal-at-320");
            // #1717: with a tier 2 tank, the tier 3 row's price takes a separator, and at 320 the row reads
            // "BUY T3  $1,125  HOLDS 15.4 L".
            TerminalView tierTwo = new TerminalView(
                    console,
                    TerminalTypes.UPGRADE_TERMINAL.id(),
                    Optional.<TerminalFeature>of(TugUpgradeClientTest.tugView(2)),
                    List.of(),
                    PodChoice.NONE);
            context.setScreen(() -> new UpgradeScreen(tierTwo));
            UpgradeScreen tierTwoScreen =
                    context.computeOnClient(client -> ClientSession.screen(client, UpgradeScreen.class));
            context.runOnClient(client -> tierTwoScreen.resize(SMALLEST_WIDTH, SMALLEST_HEIGHT));
            ClientWait.until(
                    context,
                    "the tier 2 tank's upgrade screen typed at 320",
                    client -> tierTwoScreen.typewriter().done());
            hold(context);
            screenshot(context, "a-tug-with-a-tier-2-tank-at-320");
            // The same row once the account can pay for it.
            long unaffordable = singleplayer.getServer().computeOnServer(RescueTugScenario::balance);
            singleplayer.getServer().runOnServer(RescueTugScenario::topUp);
            ClientWait.until(
                    context,
                    "the topped-up account on the client",
                    client -> ClientCharter.view()
                            .map(charter -> charter.balance() > unaffordable)
                            .orElse(false));
            context.setScreen(() -> new UpgradeScreen(tierTwo));
            UpgradeScreen affordable =
                    context.computeOnClient(client -> ClientSession.screen(client, UpgradeScreen.class));
            context.runOnClient(client -> affordable.resize(SMALLEST_WIDTH, SMALLEST_HEIGHT));
            ClientWait.until(
                    context,
                    "the affordable tier 3 row typed at 320",
                    client -> affordable.typewriter().done());
            hold(context);
            screenshot(context, "a-tug-with-a-tier-2-tank-at-320-affordable");
            context.setScreen(() -> null);
            UUID tugId = singleplayer
                    .getServer()
                    .computeOnServer(server -> tug(server).orElseThrow().getUUID());
            Vec3 bay = singleplayer
                    .getServer()
                    .computeOnServer(server -> pod(server, tugId).position());
            Vec3 beside = bay.add(BESIDE, 0, BESIDE);
            teleportLooking(singleplayer, beside, beside.add(0, 1.62, 0), bay.add(0, 0.8, 0));
            ClientWait.arrived(context, singleplayer.getServer());
            hold(context);
            screenshot(context, "a-tug-in-the-bay");

            // A Mole beside the tug in the lit bay, filmed side on, so the tug's size and its 1 x 2 shape show.
            Vec3 mole = singleplayer.getServer().computeOnServer(server -> {
                ServerLevel level = server.overworld();
                BlockPos anchor = Colony.anchor(server, ColonyAnchor.HANGAR).orElseThrow();
                Vec3 place = Hangar.freeSlot(level, anchor, Chassis.MOLE)
                        .orElseThrow(() -> new AssertionError("the bay has no place for a Mole beside the tug"));
                PodEntity forScale = TestEntities.create(PodRegistry.POD, level);
                forScale.setPos(place);
                forScale.setYRot(pod(server, tugId).getYRot());
                level.addFreshEntity(forScale);
                return place;
            });
            Vec3 between = bay.add(mole).scale(0.5);
            Vec3 across =
                    new Vec3(mole.z - bay.z, 0, bay.x - mole.x).normalize().scale(SIDE_ON);
            Vec3 camera = between.add(across);
            teleportLooking(singleplayer, camera, camera.add(0, 1.62, 0), between.add(0, 1, 0));
            ClientWait.arrived(context, singleplayer.getServer());
            hold(context);
            screenshot(context, "a-tug-beside-a-mole");
            singleplayer
                    .getServer()
                    .runOnServer(server -> server
                            .overworld()
                            .getEntitiesOfClass(PodEntity.class, new AABB(BlockPos.containing(mole)).inflate(1))
                            .stream()
                            .filter(pod -> pod.getType() == PodRegistry.POD)
                            .forEach(PodEntity::discard));

            // The pilot boards in the bay, and the tug, pilot and all, is carried to the top of the shaft, where it
            // rests on an invisible lid; a wrecked Mole lies in the tunnel at the shaft's foot.
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                if (!player.startRiding(pod(server, tugId))) {
                    throw new AssertionError("the player could not board the tug");
                }
            });
            context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
            BlockPos rock = singleplayer.getServer().computeOnServer(RescueTugScenario::stageShaft);
            Vec3 top = new Vec3(rock.getX() + 2.0, FLOOR_Y + ROCK_HEIGHT + 1, rock.getZ() + 2.0);
            UUID wreckId = singleplayer.getServer().computeOnServer(server -> {
                ServerLevel level = server.overworld();
                PodEntity tug = pod(server, tugId);
                tug.setPos(top);
                tug.setYRot(-90f);
                PodEntity wreck = TestEntities.create(PodRegistry.POD, level);
                wreck.setPos(rock.getX() + 5.0, FLOOR_Y, rock.getZ() + 2.0);
                wreck.setYRot(-90f);
                level.addFreshEntity(wreck);
                wreck.setHull(0f);
                return wreck.getUUID();
            });
            ClientWait.arrived(context, singleplayer.getServer());
            hold(context);
            screenshot(context, "over-the-shaft");

            // The lid goes, and the tug drops down the shaft, the rotor tapped each tick to land soft.
            singleplayer
                    .getServer()
                    .runOnServer(server -> TowStage.fill(
                            server.overworld(),
                            rock.getX() + 1,
                            rock.getX() + 2,
                            FLOOR_Y + ROCK_HEIGHT,
                            FLOOR_Y + ROCK_HEIGHT,
                            rock.getZ() + 1,
                            rock.getZ() + 2,
                            Blocks.AIR));
            for (int ticks = 0; ticks < MAX_FALL_TICKS; ticks++) {
                boolean landed = singleplayer.getServer().computeOnServer(server -> {
                    PodEntity tug = pod(server, tugId);
                    return tug.getY() <= FLOOR_Y + 0.05 && tug.onGround();
                });
                double sink = singleplayer
                        .getServer()
                        .computeOnServer(server -> pod(server, tugId).getDeltaMovement().y);
                if (landed) {
                    break;
                }
                if (sink < -SOFT_SINK) {
                    context.getInput().holdKey(options -> options.keyJump);
                } else {
                    context.getInput().releaseKey(options -> options.keyJump);
                }
                context.waitTicks(1); // tick-wait: the rotor is tapped each tick, so the drop lands soft
                frame(context);
            }
            context.getInput().releaseKey(options -> options.keyJump);
            hold(context);
            screenshot(context, "at-the-foot-of-the-shaft-the-wreck-ahead");

            // Out of the tug, and round to the shaft's open side: the tug in a 2 x 2 shaft, behind the invisible wall.
            singleplayer
                    .getServer()
                    .runOnServer(server ->
                            server.getPlayerList().getPlayers().getFirst().stopRiding());
            context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
            // The wall's cells before the shaft become light for this still: they light the 2 x 2, and the crosshair
            // passes through them, so no barrier outline or name hides the tug. The barrier is back after.
            singleplayer
                    .getServer()
                    .runOnServer(server -> TowStage.fill(
                            server.overworld(),
                            rock.getX() + 1,
                            rock.getX() + 2,
                            FLOOR_Y,
                            FLOOR_Y + 3,
                            rock.getZ() + 3,
                            rock.getZ() + 3,
                            Blocks.LIGHT));
            Vec3 outside = new Vec3(rock.getX() + 2.0, FLOOR_Y, rock.getZ() + OUTSIDE_SOUTH);
            teleportLooking(
                    singleplayer,
                    outside,
                    outside.add(0, 1.62, 0),
                    new Vec3(rock.getX() + 2.0, FLOOR_Y + 1, rock.getZ() + 2.0));
            ClientWait.arrived(context, singleplayer.getServer());
            hold(context);
            screenshot(context, "the-tug-in-a-2x2-shaft");
            singleplayer
                    .getServer()
                    .runOnServer(server -> TowStage.fill(
                            server.overworld(),
                            rock.getX() + 1,
                            rock.getX() + 2,
                            FLOOR_Y,
                            FLOOR_Y + 3,
                            rock.getZ() + 3,
                            rock.getZ() + 3,
                            Blocks.BARRIER));

            // In the tunnel between the tug and the wreck, with a tow cable: the tug first, then the wreck.
            Vec3 tunnel = new Vec3(rock.getX() + 3.2, FLOOR_Y, rock.getZ() + 2.0);
            teleportLooking(
                    singleplayer,
                    tunnel,
                    tunnel.add(0, 1.62, 0),
                    new Vec3(rock.getX() + 5.0, FLOOR_Y + 1, rock.getZ() + 2.0));
            ClientWait.arrived(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PodRegistry.TOW_CABLE));
                UseEntity.on(player, player.level(), InteractionHand.MAIN_HAND, pod(server, tugId));
                UseEntity.on(player, player.level(), InteractionHand.MAIN_HAND, pod(server, wreckId));
                if (!PodTowing.towerId(pod(server, wreckId)).equals(Optional.of(tugId))) {
                    throw new AssertionError("the tug did not hook the wreck");
                }
            });
            hold(context);
            screenshot(context, "the-wreck-hooked-on-foot");
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                if (!player.startRiding(pod(server, tugId))) {
                    throw new AssertionError("the player could not board the tug again");
                }
            });
            context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
            hold(context);

            // Up the shaft and out of its top, the wreck below on the line.
            context.getInput().holdKey(options -> options.keyJump);
            boolean shot = false;
            double out = FLOOR_Y + ROCK_HEIGHT + OVER_THE_TOP;
            for (int ticks = 0; ticks < MAX_CLIMB_TICKS; ticks += TICKS_PER_FRAME) {
                double y = singleplayer
                        .getServer()
                        .computeOnServer(server -> pod(server, tugId).getY());
                if (y >= out) {
                    break;
                }
                context.waitTicks(TICKS_PER_FRAME);
                frame(context);
                if (!shot && y > FLOOR_Y + ROCK_HEIGHT) {
                    screenshot(context, "climbing-out-with-the-wreck-in-tow");
                    shot = true;
                }
            }
            context.getInput().releaseKey(options -> options.keyJump);
            if (singleplayer
                            .getServer()
                            .computeOnServer(server -> pod(server, tugId).getY())
                    < out) {
                throw new AssertionError("the tug did not climb out of the shaft in " + MAX_CLIMB_TICKS + " ticks");
            }

            // Home: carried over the bay with the wreck on its line above it, it sinks onto the floor and docks.
            singleplayer.getServer().runOnServer(server -> {
                pod(server, tugId).setPos(bay.add(0, OVER_THE_BAY, 0));
                pod(server, wreckId).setPos(bay.add(0, 2 * OVER_THE_BAY, 0));
            });
            await(context, singleplayer, server -> server.overworld().getEntity(tugId) == null);
            // The pilot steps out and is told the tug is used up, while the line is still on the action bar.
            context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
            for (int i = 0; i < 2; i++) {
                context.waitTicks(TICKS_PER_FRAME);
                frame(context);
            }
            screenshot(context, "docked-the-tug-is-used-up");
            Vec3 wreckAt = singleplayer
                    .getServer()
                    .computeOnServer(server -> pod(server, wreckId).position());
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SURVIVAL);
            });
            context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
            Vec3 near = wreckAt.add(BESIDE, 0, BESIDE);
            teleportLooking(singleplayer, near, near.add(0, 1.62, 0), wreckAt.add(0, 1, 0));
            context.waitTicks(20);
            hold(context);
            screenshot(context, "the-wreck-by-the-console");

            lookAt(singleplayer, console, wreckAt.add(0, 1, 0));
            context.waitTicks(10);
            openConsole(context, console);
            long restore = HangarTuning.DEFAULT.restoreCost(Chassis.MOLE).money();
            long beforeRestore = singleplayer.getServer().computeOnServer(RescueTugScenario::balance);
            context.clickScreenButton("RESTORE WRECK");
            await(
                    context,
                    singleplayer,
                    server -> balance(server) == beforeRestore - restore && !Wrecks.isWreck(pod(server, wreckId)));
            context.waitTicks(5);
            context.setScreen(() -> null);
            context.runOnClient(client -> TransmissionOverlay.reset());
            lookAt(singleplayer, console, wreckAt.add(0, 1, 0));
            hold(context);
            screenshot(context, "the-wreck-restored");
        }
    }

    /** The player founds a charter with money, the console is repaired, and the player stands by it. */
    private static BlockPos setUp(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        if (Charters.found(server, player.getUUID(), "Tug Charter").isPresent()) {
            throw new AssertionError("founding should succeed");
        }
        if (Charters.deposit(
                        server,
                        Charters.charterOfOrThrow(server, player.getUUID())
                                .orElseThrow()
                                .id(),
                        ACCOUNT)
                .isPresent()) {
            throw new AssertionError("funding should succeed");
        }
        player.setPermanentlyInvulnerable(true);
        player.getInventory().clearContent();
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "time set noon");
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "weather clear");
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "gamerule advance_time false");
        BlockPos console = HangarConsole.find(server).orElseThrow(() -> new AssertionError("the colony has no hangar"));
        // The player stands at the console first: a part goes in only within a terminal's reach.
        Vec3 at = Vec3.atBottomCenterOf(console.west(2));
        player.teleportTo(server.overworld(), at.x, at.y, at.z, Set.of(), 90f, 0f, true);
        for (Item part : HangarParts.ALL) {
            player.getInventory().add(new ItemStack(part));
            TerminalParts.insert(player, console, part).ifPresent(refusal -> {
                throw new AssertionError("inserting " + part + ": " + refusal);
            });
        }
        return console;
    }

    /**
     * A rock in the sky east of the hangar: 8 x 4 blocks and {@link #ROCK_HEIGHT} tall on a stone bed, a 2-wide shaft
     * down it, a 2-wide tunnel 3 high east from its foot, and its south face an invisible wall. Returns its low corner.
     */
    private static BlockPos stageShaft(MinecraftServer server) {
        ServerLevel level = server.overworld();
        BlockPos anchor = Colony.anchor(server, ColonyAnchor.HANGAR)
                .orElseThrow(() -> new AssertionError("the colony has no hangar"));
        int x = anchor.getX() + SHAFT_EAST;
        int z = anchor.getZ();
        int top = FLOOR_Y + ROCK_HEIGHT;
        TowStage.fill(level, x - 2, x + 9, FLOOR_Y - 2, FLOOR_Y - 1, z - 2, z + 5, Blocks.STONE);
        TowStage.fill(level, x, x + 7, FLOOR_Y, top, z, z + 3, Blocks.STONE);
        TowStage.fill(level, x, x + 7, FLOOR_Y, top, z + 3, z + 3, Blocks.BARRIER);
        TowStage.fill(level, x + 1, x + 2, FLOOR_Y, top + 1, z + 1, z + 2, Blocks.AIR);
        TowStage.fill(level, x + 1, x + 6, FLOOR_Y, FLOOR_Y + 2, z + 1, z + 2, Blocks.AIR);
        // The lid the tug rests on until it drops down the shaft.
        TowStage.fill(level, x + 1, x + 2, top, top, z + 1, z + 2, Blocks.BARRIER);
        return new BlockPos(x, FLOOR_Y, z);
    }

    private static Optional<PodEntity> tug(MinecraftServer server) {
        BlockPos anchor = Colony.anchor(server, ColonyAnchor.HANGAR).orElseThrow();
        // entity-query: the bay is round the player at the console, so its chunks tick
        List<PodEntity> tugs = server.overworld()
                .getEntitiesOfClass(
                        PodEntity.class,
                        new AABB(anchor).inflate(HangarTuning.DEFAULT.bayRadius() + 2),
                        pod -> pod.getType() == PodRegistry.TUG);
        return tugs.stream().findFirst();
    }

    private static PodEntity pod(MinecraftServer server, UUID id) {
        return (PodEntity) Objects.requireNonNull(server.overworld().getEntity(id), () -> "no pod " + id);
    }

    /** Enough more for the tier 3 tank of a tug with a tier 2 one. */
    private static void topUp(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        if (Charters.deposit(
                        server,
                        Charters.charterOfOrThrow(server, player.getUUID())
                                .orElseThrow()
                                .id(),
                        ACCOUNT)
                .isPresent()) {
            throw new AssertionError("the top-up should succeed");
        }
    }

    private static long balance(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        return Charters.charterOfOrThrow(server, player.getUUID()).orElseThrow().account();
    }

    private void openConsole(ClientGameTestContext context, BlockPos console) {
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(console)));
        ClientWait.screen(context, HangarScreen.class);
        HangarScreen screen = context.computeOnClient(client -> ClientSession.screen(client, HangarScreen.class));
        for (int i = 0; i < TYPING_FRAMES && !screen.typewriter().done(); i++) {
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
        }
        hold(context);
    }

    /** Waits for {@code condition} on the server. A client {@code waitFor} predicate cannot ask the server. */
    private static void await(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, Predicate<MinecraftServer> condition) {
        for (int tick = 0; tick < WAIT_TICKS; tick++) {
            if (singleplayer.getServer().computeOnServer(condition::test)) {
                return;
            }
            context.waitTicks(1);
        }
        throw new AssertionError("the server did not reach the awaited state in " + WAIT_TICKS + " ticks");
    }

    /** Stands the player two blocks in front of the console (west of it), looking at {@code target}. */
    private static void lookAt(TestSingleplayerContext singleplayer, BlockPos console, Vec3 target) {
        Vec3 at = Vec3.atBottomCenterOf(console.west(2));
        teleportLooking(singleplayer, at, at.add(0, 1.62, 0), target);
    }

    private void hold(ClientGameTestContext context) {
        for (int i = 0; i < HOLD_FRAMES; i++) {
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
        }
    }
}
