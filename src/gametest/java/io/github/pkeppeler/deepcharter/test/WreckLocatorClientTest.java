package io.github.pkeppeler.deepcharter.test;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.theme.CockpitLook;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.client.wreck.WreckLocatorHud;
import io.github.pkeppeler.deepcharter.client.wreck.WreckLocatorKeys;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.wreck.WreckHold;
import io.github.pkeppeler.deepcharter.wreck.WreckLocator;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;

/**
 * Client GameTest for the wreck locator's panel (#1676). A seated pilot whose Mole has a scanner and a tier 1 locator,
 * with their charter's wreck 30 blocks east, 40 north and 12 down, sees a small panel beside the scanner that reads NE,
 * 50 m across and 12 m down. On the cockpit's two smallest GUIs it stays inside the GUI and clear of everything else
 * the HUD keeps clear of. The locator's key, pressed through the real input path, folds it to its title tab and opens
 * it again, and the title names the key as the player's bindings have it. With the wreck gone the panel says nothing is
 * in reach.
 */
public class WreckLocatorClientTest implements FabricClientGameTest {
    private static final int[][] GUIS = {{320, 240}, {427, 240}};

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        AtomicReference<UUID> wreckId = new AtomicReference<>();
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SURVIVAL);
                PodEntity pod = TestEntities.create(PodRegistry.POD, player.level());
                pod.setPos(player.position());
                pod.setNoGravity(true);
                player.level().addFreshEntity(pod);
                ScannerPods.fit(server, player, pod, ComponentTrack.SCANNER, 1);
                ScannerPods.fit(server, player, pod, ComponentTrack.LOCATOR, 1);
                PodEntity wreck = TestEntities.create(PodRegistry.POD, player.level());
                wreck.setPos(pod.getBlockX() + 30.5, pod.getBlockY() - 12, pod.getBlockZ() - 39.5);
                wreck.setNoGravity(true);
                PodComponents.register(
                        wreck,
                        Charters.charterOfOrThrow(server, player.getUUID())
                                .orElseThrow()
                                .id());
                wreck.setHull(0f);
                player.level().addFreshEntity(wreck);
                wreckId.set(wreck.getUUID());
                if (!player.startRiding(pod)) {
                    throw new AssertionError("the player could not mount the new pod");
                }
            });
            ClientWait.until(
                    context,
                    "the locator's reading of the charter's own wreck",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod
                            && WreckLocator.reading(pod)
                                    .map(reading -> reading.found() && reading.whose() == WreckLocator.Whose.OWN)
                                    .orElse(false));
            context.waitTicks(5);

            String open = context.computeOnClient(WreckLocatorClientTest::text);
            for (String wanted : List.of("YOURS", "MOLE", "NE", "50 m", "12 m")) {
                if (!open.contains(wanted)) {
                    throw new AssertionError("the open panel reads " + wanted + ", it reads: " + open);
                }
            }
            String key = context.computeOnClient(
                    client -> WreckLocatorKeys.TOGGLE.getTranslatedKeyMessage().getString());
            if (!open.contains(key)) {
                throw new AssertionError("the panel's title names the key " + key + ", it reads: " + open);
            }
            int openHeight = expectClear(context, true);

            context.getInput().pressKey(WreckLocatorKeys.TOGGLE);
            ClientWait.until(context, "the panel folded", client -> !WreckLocatorHud.expanded());
            String folded = context.computeOnClient(WreckLocatorClientTest::text);
            if (folded.contains("50 m") || !folded.contains(key)) {
                throw new AssertionError("the folded tab is the title alone, with the key, it reads: " + folded);
            }
            int foldedHeight = expectClear(context, false);
            if (foldedHeight >= openHeight) {
                throw new AssertionError(
                        "the folded tab (" + foldedHeight + " px) is shorter than the panel (" + openHeight + " px)");
            }

            context.getInput().pressKey(WreckLocatorKeys.TOGGLE);
            ClientWait.until(context, "the panel open again", client -> WreckLocatorHud.expanded());

            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                // Its own wreck only: the town's derelict may stand near the start, and the locator leaves it out.
                Objects.requireNonNull(player.level().getEntity(wreckId.get()), "the charter's wreck")
                        .discard();
            });
            ClientWait.until(
                    context,
                    "the locator finding nothing",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod
                            && WreckLocator.reading(pod)
                                    .map(reading -> !reading.found())
                                    .orElse(false));
            context.waitTicks(5);
            String none = context.computeOnClient(WreckLocatorClientTest::text);
            if (!none.contains("NO SIGNAL") || !none.contains("128 m")) {
                throw new AssertionError(
                        "with nothing in reach the panel says so and names its reach, it reads: " + none);
            }
            expectClear(context, true);

            checkHalsMole(context);

            // Tier 2 on nobody's wreck: the two widest item names there are at once, and a third kind.
            List<Item> widest = context.computeOnClient(client -> BuiltInRegistries.ITEM.stream()
                    .filter(item -> item != Items.STICK && new ItemStack(item).getMaxStackSize() == 64)
                    // What a player can have: not the test mod's, which have no names.
                    .filter(item ->
                            !BuiltInRegistries.ITEM.getKey(item).getNamespace().endsWith("_test"))
                    .sorted(Comparator.comparingInt((Item item) -> client.font.width(new ItemStack(item)
                                    .getHoverName()
                                    .getString()
                                    .toUpperCase(Locale.ROOT)))
                            .reversed())
                    .limit(2)
                    .toList());
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity pod = TestEntities.vehicle(player, PodEntity.class);
                ScannerPods.fit(server, player, pod, ComponentTrack.LOCATOR, 2);
                PodEntity wreck = TestEntities.create(PodRegistry.POD, player.level());
                wreck.setPos(pod.getBlockX() - 30.5, pod.getBlockY(), pod.getBlockZ() + 40.5);
                wreck.setNoGravity(true);
                wreck.setHull(0f);
                player.level().addFreshEntity(wreck);
                wreck.cargo().setAt(wreck, HoldReason.BY_HAND, 0, new ItemStack(widest.getFirst(), 64));
                wreck.cargo().setAt(wreck, HoldReason.BY_HAND, 1, new ItemStack(widest.getLast(), 64));
                wreck.cargo().setAt(wreck, HoldReason.BY_HAND, 2, new ItemStack(Items.STICK));
            });
            ClientWait.until(
                    context,
                    "tier 2 reading the wreck's hold",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod
                            && WreckLocator.reading(pod)
                                    .flatMap(WreckLocator.Reading::hold)
                                    .map(hold -> hold.best().size() == WreckHold.SHOWN && hold.more() == 1)
                                    .orElse(false));
            context.waitTicks(5);
            String held = context.computeOnClient(WreckLocatorClientTest::text);
            String first = context.computeOnClient(client ->
                    new ItemStack(widest.getFirst()).getHoverName().getString().toUpperCase(Locale.ROOT));
            for (String wanted : List.of("UNOWNED", "MOLE", "HOLD: 64 " + first, " +")) {
                if (!held.contains(wanted)) {
                    throw new AssertionError("the tier 2 panel reads " + wanted + ", it reads: " + held);
                }
            }
            expectClear(context, true);
            context.runOnClient(client -> DeepCharter.LOGGER.info(
                    "Tier 2 panel at 320 x 240: {}, clear of {}",
                    WreckLocatorHud.box(client, 320, 240),
                    HudKeepClear.rects(client, 320, 240)));
        }
    }

    /** MOLE-0117 (#2760) goes by its name, on the smallest GUI with the longest numbers a locator gives. */
    private static void checkHalsMole(ClientGameTestContext context) {
        WreckLocator.Reading longest = new WreckLocator.Reading(
                true, -180, -181, -180, false, WreckLocator.Whose.MOLE_0117, Optional.empty(), Optional.empty());
        // The pod takes a reading of its own each second: the panel is read between two.
        String named = context.computeOnClient(client -> {
            PodEntity pod = (PodEntity)
                    Objects.requireNonNull(ClientSession.player(client).getVehicle(), "the player's pod");
            pod.setAttached(WreckLocator.STATE, Versioned.of(longest));
            expectClear(client, true);
            return text(client);
        });
        for (String wanted : List.of("MOLE-0117", "NW 255 m", "DOWN 181 m")) {
            if (!named.contains(wanted)) {
                throw new AssertionError("the panel reads " + wanted + ", it reads: " + named);
            }
        }
        if (named.contains("UNOWNED")) {
            throw new AssertionError("MOLE-0117 is nobody's to take, and is not called unowned: " + named);
        }
    }

    private static String text(Minecraft client) {
        return WreckLocatorHud.lines(client).stream().map(Component::getString).collect(Collectors.joining(" | "));
    }

    /**
     * The panel's box on each of the cockpit's smallest GUIs: inside the GUI, clear of everything else the HUD keeps
     * clear of, no bigger than the scanner's bezel. Returns its height on the smallest.
     */
    private static int expectClear(ClientGameTestContext context, boolean open) {
        return context.computeOnClient(client -> expectClear(client, open));
    }

    private static int expectClear(Minecraft client, boolean open) {
        int smallest = -1;
        for (int[] gui : GUIS) {
            Optional<HudKeepClear.Rect> panel = WreckLocatorHud.box(client, gui[0], gui[1]);
            if (panel.isEmpty()) {
                throw new AssertionError("the panel shows on " + gui[0] + " x " + gui[1]);
            }
            HudKeepClear.Rect box = panel.get();
            if (box.x() < 0 || box.y() < 0 || box.right() > gui[0] || box.bottom() > gui[1]) {
                throw new AssertionError("the panel " + box + " leaves the GUI " + gui[0] + " x " + gui[1]);
            }
            // The vanilla crosshair is 15 pixels square in the middle of the GUI.
            if (box.bottom() > gui[1] / 2 - 7 && box.x() < gui[0] / 2 + 8 && box.right() > gui[0] / 2 - 7) {
                throw new AssertionError("the panel " + box + " covers the crosshair of " + gui[0] + " x " + gui[1]);
            }
            for (HudKeepClear.Rect other : HudKeepClear.rects(client, gui[0], gui[1])) {
                if (!other.what().equals(box.what()) && other.overlaps(box)) {
                    throw new AssertionError("the " + (open ? "open" : "folded") + " panel " + box + " covers the "
                            + other.what() + " " + other + " on " + gui[0] + " x " + gui[1]);
                }
            }
            CockpitLook look = CockpitLook.current();
            if (box.width() > look.ribbon().cap().width()
                    || box.height() > look.ribbon().cap().height()) {
                throw new AssertionError("the panel " + box + " is bigger than the scanner's bezel "
                        + look.ribbon().cap().width() + " x "
                        + look.ribbon().cap().height());
            }
            if (smallest < 0) {
                smallest = box.height();
            }
        }
        return smallest;
    }
}
