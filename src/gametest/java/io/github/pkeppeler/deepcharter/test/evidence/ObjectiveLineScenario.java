package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.handbook.ClientReadMarks;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookMemory;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookPage;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreen;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreenTuning;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionDismissKeys;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.ColonyLayout;
import io.github.pkeppeler.deepcharter.colony.TownFuse;
import io.github.pkeppeler.deepcharter.colony.TownLights;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapters;
import io.github.pkeppeler.deepcharter.handbook.HandbookProgressData;
import io.github.pkeppeler.deepcharter.handbook.ObjectiveMemory;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.hangar.TowJobData;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFuelSlot;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ShippedHandbook;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "objective-line" for #2202: from sign-on to the first drill with the line on screen, on foot and
 * seated, in the dark town and the lit one, and the handbook that holds only what has been done.
 */
public class ObjectiveLineScenario extends EvidenceScenario {
    private static final float WEST = 90f;
    private static final float NORTH = 180f;
    private static final int SETTLE_TICKS = 40;
    private static final int FRAME_EVERY = 4;
    private static final int DRILL_TICKS = 120;
    /** A short lift: long enough to be flying, low enough to land unhurt. */
    private static final int HOP_TICKS = 10;

    /** How far under the first drill the later states are shown, and the room cleared there. */
    private static final int DEEP = 30;

    private static final int ROOM = 3;
    private static final int SMALL_WIDTH = 640;
    private static final int SMALL_HEIGHT = 480;
    private static final int WINDOW_WIDTH = 854;
    private static final int WINDOW_HEIGHT = 480;
    /** East of the hangar, past where its console restores a wreck. */
    private static final int AWAY = 40;

    private static final int TUG_OFF = 4;

    @Override
    protected String name() {
        return "objective-line";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            singleplayer
                    .getServer()
                    .runOnServer(server ->
                            server.getPlayerList().getPlayers().getFirst().setGameMode(GameType.SURVIVAL));
            watch(context, SETTLE_TICKS);
            screenshot(context, "00-walk-keys");
            BlockPos office = anchor(singleplayer, ColonyAnchor.CONTINUITY_OFFICE);
            still(context, singleplayer, Vec3.atBottomCenterOf(office.west(5)), WEST, "01-dark-sign-on");

            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                if (Charters.found(server, player.getUUID(), "First Dig Charter")
                        .isPresent()) {
                    throw new AssertionError("founding the charter should succeed");
                }
                // The test pack's sample chapter stands before chapter 1 and is no step of the game's.
                Charter charter =
                        Charters.charterOfOrThrow(server, player.getUUID()).orElseThrow();
                HandbookChapters.all(server).stream()
                        .filter(chapter -> chapter.key().identifier().getPath().equals("sample"))
                        .flatMap(chapter -> chapter.value().directives().stream())
                        .forEach(entry -> HandbookProgressData.get(server).complete(charter.id(), entry.id()));
            });
            watch(context, SETTLE_TICKS * 2);
            still(context, singleplayer, Vec3.atBottomCenterOf(office.west(5)), NORTH, "02-dark-take-a-fuse");
            BlockPos terminal = anchor(singleplayer, ColonyAnchor.CONTRACT_TERMINAL);
            seat(context, singleplayer, Vec3.atBottomCenterOf(terminal.south(4)), "03-dark-seated");
            stand(singleplayer);
            context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));

            singleplayer
                    .getServer()
                    .runOnServer(server -> server.getPlayerList()
                            .getPlayers()
                            .getFirst()
                            .getInventory()
                            .add(new ItemStack(TownFuse.ITEM)));
            BlockPos breaker = singleplayer
                    .getServer()
                    .computeOnServer(server -> TownLights.breaker(server).orElseThrow());
            still(context, singleplayer, Vec3.atBottomCenterOf(breaker.east(7)), WEST, "04-dark-fuse-in-hand");
            // A building's fuse too: in the dark its breaker does nothing, so the line stays with the town's power.
            BlockPos shut = singleplayer
                    .getServer()
                    .computeOnServer(server ->
                            TownLights.breaker(server, Building.BRICKWORKS).orElseThrow());
            brickworksFuse(singleplayer, true);
            still(context, singleplayer, Vec3.atBottomCenterOf(shut.south(4)), NORTH, "04b-dark-brickworks-fuse");
            singleplayer.getServer().runOnServer(server -> {
                if (!Terminals.powerOn(server.getPlayerList().getPlayers().getFirst())) {
                    throw new AssertionError("the power should go on");
                }
            });
            context.waitTicks(singleplayer.getServer().computeOnServer(TownLights::lightingTicks)
                    + SETTLE_TICKS); // tick-wait: the light runs out from the breaker over a fixed time
            still(context, singleplayer, Vec3.atBottomCenterOf(shut.south(4)), NORTH, "04c-lit-brickworks-fuse");
            brickworksFuse(singleplayer, false);
            still(context, singleplayer, Vec3.atBottomCenterOf(terminal.south(2)), WEST, "05-lit-climb-in");

            BlockPos yard = singleplayer.getServer().computeOnServer(server -> {
                return ColonyLayout.read(server)
                        .digYard()
                        .orElseThrow()
                        .middle(Colony.placed(server).orElseThrow().center())
                        .above();
            });
            BlockPos hangar = anchor(singleplayer, ColonyAnchor.HANGAR);
            still(context, singleplayer, Vec3.atBottomCenterOf(hangar.east(12)), WEST, "06-lit-at-the-hangar");
            seat(context, singleplayer, Vec3.atBottomCenterOf(yard), "07-lit-seated");
            context.getInput().holdKey(options -> options.keyJump);
            watch(context, HOP_TICKS);
            context.getInput().releaseKey(options -> options.keyJump);
            watch(context, SETTLE_TICKS);
            screenshot(context, "08-drill-line");
            context.getInput().holdKey(options -> options.keySprint);
            watch(context, DRILL_TICKS);
            context.getInput().releaseKey(options -> options.keySprint);
            screenshot(context, "09-first-drill");

            open(context, page -> page instanceof HandbookPage.ChapterText);
            screenshot(context, "10-first-page");
            context.setScreen(() -> null);
            laterStates(context, singleplayer);
        }
    }

    /** Low fuel, a full hold and the way up from the shaft; selling, buying, a wreck, hiding and a small window. */
    private void laterStates(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        Vec3 shaft = singleplayer
                .getServer()
                .computeOnServer(server -> Objects.requireNonNull(
                                server.getPlayerList().getPlayers().getFirst().getVehicle(), "she drilled seated")
                        .position());
        // The first drill goes a few metres; the states below need her well under the ground.
        Vec3 deep = shaft.subtract(0, DEEP, 0);
        stand(singleplayer);
        done(singleplayer, "fuel_is_life/fly_mole", "fuel_is_life/drill_down");
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            ObjectiveMemory.change(player, memory -> memory.withFlown().withDrilled());
            PodEntity mole = mole(server);
            BlockPos floor = BlockPos.containing(deep);
            BlockPos.betweenClosed(floor.offset(-ROOM, 0, -ROOM), floor.offset(ROOM, ROOM, ROOM))
                    .forEach(pos -> server.overworld().setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState()));
            BlockPos.betweenClosed(floor.offset(-ROOM, -1, -ROOM), floor.offset(ROOM, -1, ROOM))
                    .forEach(pos -> server.overworld().setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState()));
            mole.setPos(deep);
            player.teleportTo(server.overworld(), deep.x, deep.y, deep.z, Set.of(), NORTH, 0f, true);
        });
        ClientWait.arrived(context, singleplayer.getServer());
        singleplayer.getServer().runOnServer(server -> {
            PodEntity mole = mole(server);
            server.getPlayerList().getPlayers().getFirst().startRiding(mole);
            // A first Mole carries spare fuel in her fuel slot, which she feeds herself from when low.
            PodFuelSlot.container(mole).clearContent();
            mole.setFuel(PodTuning.DEFAULT.shell().fullFuel()
                    * PodTuning.DEFAULT.fuel().lowFuelPercent()
                    / 100);
        });
        shot(context, "11-low-fuel");
        singleplayer.getServer().runOnServer(server -> {
            PodEntity mole = mole(server);
            mole.setFuel(PodTuning.DEFAULT.shell().fullFuel());
            for (int ore = 0; ore < PodStats.of(mole).cargoSlots(); ore++) {
                mole.cargo().tryAdd(mole, HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM));
            }
        });
        shot(context, "12-hold-full");
        singleplayer.getServer().runOnServer(server -> {
            PodEntity mole = mole(server);
            mole.cargo().takeAll(mole, HoldReason.DUMPED);
            mole.cargo().tryAdd(mole, HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM));
        });
        shot(context, "13-the-way-up");

        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.stopRiding();
            PodEntity mole = mole(server);
            mole.cargo().takeAll(mole, HoldReason.DUMPED);
            mole.setPos(Vec3.atBottomCenterOf(
                    Colony.anchor(server, ColonyAnchor.HANGAR).orElseThrow()));
            player.getInventory().add(OreRegistry.stack(OreType.IRONIUM));
        });
        done(singleplayer, "fuel_is_life/return_to_colony");
        BlockPos processor = anchor(singleplayer, ColonyAnchor.ORE_PROCESSOR);
        still(context, singleplayer, Vec3.atBottomCenterOf(processor.south(4)), NORTH, "14-sell");
        done(singleplayer, "every_sale_counts/sell_ore");
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            TestMoney.deposit(
                    server,
                    Charters.charterOfOrThrow(server, player.getUUID())
                            .orElseThrow()
                            .id(),
                    500);
        });
        still(context, singleplayer, Vec3.atBottomCenterOf(processor.south(4)), NORTH, "15-at-the-terminals");
        // Nothing over the line first: Z drops a message or a popup before it hides the line.
        shot(context, "15-buy");
        press(context);
        watch(context, SETTLE_TICKS / 2);
        screenshot(context, "16-hidden");
        press(context);
        watch(context, SETTLE_TICKS / 2);
        screenshot(context, "17-shown-again");

        singleplayer.getServer().runOnServer(server -> {
            PodEntity mole = mole(server);
            mole.damageHull(mole.maxHull());
        });
        shot(context, "18-wreck");

        lostMole(context, singleplayer);
        crewStates(context, singleplayer);
    }

    /** The wreck away from the console: the line and the chat line after a respawn, and the free tug's line. */
    private void lostMole(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            BlockPos hangar = Colony.anchor(server, ColonyAnchor.HANGAR).orElseThrow();
            mole(server).setPos(Vec3.atBottomCenterOf(hangar.east(AWAY)));
            ServerPlayerEvents.AFTER_RESPAWN.invoker().afterRespawn(player, player, false);
        });
        shot(context, "19-wreck-and-chat");
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            Charter charter =
                    Charters.charterOfOrThrow(server, player.getUUID()).orElseThrow();
            server.getDataStorage()
                    .computeIfAbsent(TowJobData.TYPE)
                    .put(new TowJobData.Job(
                            charter.id(),
                            Optional.empty(),
                            false,
                            false,
                            Optional.of(0),
                            false,
                            Optional.empty(),
                            true,
                            Optional.of(UUID.randomUUID())));
        });
        // A second notice, so that the chat beside the line is the free one.
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            ObjectiveMemory.change(player, memory -> memory.withToldOfTug(false));
            ServerPlayerEvents.AFTER_RESPAWN.invoker().afterRespawn(player, player, false);
        });
        shot(context, "20-free-tug");
        context.getInput().resizeWindow(SMALL_WIDTH, SMALL_HEIGHT);
        context.waitTicks(SETTLE_TICKS); // tick-wait: the GUI lays out at the new size
        resizedStill(context, "21-wreck-320-wide");
        context.getInput().resizeWindow(WINDOW_WIDTH, WINDOW_HEIGHT);
        context.waitTicks(SETTLE_TICKS); // tick-wait: the GUI lays out at the old size again
    }

    /** A bare Mole in a crew that has fitted a scanner, and a tug with nothing it can do. */
    private void crewStates(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        done(singleplayer, "seeing_below/install_scanner");
        singleplayer.getServer().runOnServer(server -> {
            PodEntity mole = mole(server);
            Wrecks.restore(mole, mole.maxHull());
            mole.setPos(Vec3.atBottomCenterOf(
                    Colony.anchor(server, ColonyAnchor.HANGAR).orElseThrow()));
        });
        BlockPos bay = anchor(singleplayer, ColonyAnchor.HANGAR);
        still(context, singleplayer, Vec3.atBottomCenterOf(bay.east(12)), WEST, "22-bare-mole");
        ClientWait.arrived(context, singleplayer.getServer());
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            Charter charter =
                    Charters.charterOfOrThrow(server, player.getUUID()).orElseThrow();
            HandbookChapters.all(server).stream()
                    .flatMap(chapter -> chapter.value().directives().stream())
                    .filter(entry -> !entry.id().getPath().equals("handbook/staying_safe/line_slab"))
                    .forEach(entry -> HandbookProgressData.get(server).complete(charter.id(), entry.id()));
            PodEntity tug = PodRegistry.TUG.create(server.overworld(), EntitySpawnReason.COMMAND);
            if (tug == null) {
                throw new AssertionError("no tug");
            }
            tug.setPos(mole(server).position().add(0, 0, TUG_OFF));
            server.overworld().addFreshEntity(tug);
            player.startRiding(tug);
        });
        watch(context, SETTLE_TICKS);
        shot(context, "23-grounded-tug");
    }

    private static PodEntity mole(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        return Hangar.podOf(
                        server,
                        HangarData.get(server)
                                .slotOf(player.getUUID())
                                .orElseThrow()
                                .pod())
                .orElseThrow();
    }

    private static void done(TestSingleplayerContext singleplayer, String... steps) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            Charter charter =
                    Charters.charterOfOrThrow(server, player.getUUID()).orElseThrow();
            for (String step : steps) {
                HandbookProgressData.get(server)
                        .complete(
                                charter.id(), Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "handbook/" + step));
            }
        });
    }

    /** A still with nothing over the line: no transmission, no popup. */
    private void shot(ClientGameTestContext context, String name) {
        watch(context, SETTLE_TICKS);
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            client.gui.toastManager().clear();
        });
        watch(context, FRAME_EVERY * 2);
        screenshot(context, name);
    }

    private static void press(ClientGameTestContext context) {
        context.getInput().pressKey(TransmissionDismissKeys.DISMISS);
        context.waitTicks(2); // tick-wait: the key is consumed on the next client tick
    }

    private static BlockPos anchor(TestSingleplayerContext singleplayer, ColonyAnchor anchor) {
        return singleplayer
                .getServer()
                .computeOnServer(server -> Colony.anchor(server, anchor).orElseThrow());
    }

    private void watch(ClientGameTestContext context, int ticks) {
        for (int tick = 0; tick < ticks; tick++) {
            context.waitTicks(1); // tick-wait: a frame each few ticks of what happens
            if (tick % FRAME_EVERY == 0) {
                frame(context);
            }
        }
    }

    /** Puts the Brickworks fuse in the pack, or takes it out again. */
    private static void brickworksFuse(TestSingleplayerContext singleplayer, boolean carried) {
        singleplayer.getServer().runOnServer(server -> {
            var pack = server.getPlayerList().getPlayers().getFirst().getInventory();
            if (carried) {
                pack.add(new ItemStack(Building.BRICKWORKS.fuse()));
            } else {
                for (int slot = 0; slot < pack.getContainerSize(); slot++) {
                    if (pack.getItem(slot).is(Building.BRICKWORKS.fuse())) {
                        pack.setItem(slot, ItemStack.EMPTY);
                    }
                }
            }
        });
    }

    private void still(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, Vec3 feet, float yaw, String name) {
        singleplayer
                .getServer()
                .runOnServer(server -> server.getPlayerList()
                        .getPlayers()
                        .getFirst()
                        .teleportTo(server.overworld(), feet.x, feet.y, feet.z, Set.of(), yaw, 0f, true));
        watch(context, SETTLE_TICKS);
        // A message queued behind another would cover the view the still is of.
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            client.gui.toastManager().clear();
        });
        watch(context, SETTLE_TICKS);
        screenshot(context, name);
    }

    /** A Mole at {@code feet}, with the player in it. */
    private void seat(ClientGameTestContext context, TestSingleplayerContext singleplayer, Vec3 feet, String name) {
        still(context, singleplayer, feet, NORTH, name + "-on-foot");
        ClientWait.arrived(context, singleplayer.getServer());
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            PodEntity pod = PodRegistry.POD.create(server.overworld(), EntitySpawnReason.COMMAND);
            if (pod == null) {
                throw new AssertionError("no pod");
            }
            pod.setPos(feet);
            server.overworld().addFreshEntity(pod);
            player.startRiding(pod);
        });
        watch(context, SETTLE_TICKS * 2);
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            client.gui.toastManager().clear();
        });
        // Behind her, so the still shows she is under way and what is round her.
        context.getInput().pressKey(options -> options.keyTogglePerspective);
        watch(context, SETTLE_TICKS);
        screenshot(context, name);
    }

    private static void stand(TestSingleplayerContext singleplayer) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            var pod = player.getVehicle();
            player.stopRiding();
            if (pod != null) {
                pod.discard();
            }
        });
    }

    private static void open(ClientGameTestContext context, Predicate<HandbookPage> wanted) {
        context.runOnClient(client -> client.gui.toastManager().clear());
        context.setScreen(() -> new HandbookScreen(
                ShippedHandbook.pages(Minecraft.getInstance()),
                ClientReadMarks::isRead,
                id -> {},
                List.of(),
                new HandbookMemory()));
        ClientWait.screen(context, HandbookScreen.class);
        context.runOnClient(client -> {
            HandbookScreen screen = ClientSession.screen(client, HandbookScreen.class);
            List<HandbookPage> pages = ShippedHandbook.pages(client);
            screen.goTo(pages.indexOf(pages.stream().filter(wanted).findFirst().orElseThrow()));
        });
        context.waitTicks(HandbookScreenTuning.current().flipTicks() + SETTLE_TICKS); // tick-wait: the page flip
    }
}
