package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;
import static io.github.pkeppeler.deepcharter.test.support.ContainerScreenFields.intField;

import com.google.gson.JsonParser;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.pod.PodScreen;
import io.github.pkeppeler.deepcharter.client.theme.PanelLook;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.LooseOreTuning;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodMenu;
import io.github.pkeppeler.deepcharter.pod.PodPress;
import io.github.pkeppeler.deepcharter.pod.PodPressTuning;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks.Box;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.FittedPods;
import io.github.pkeppeler.deepcharter.test.support.OddPods;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.PartFitting;
import io.github.pkeppeler.deepcharter.upgrade.PartUnits;
import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Client GameTest for #2361: on the pod screen no slot, label, gauge or button lies on another, on a Mole, a
 * Prospector, a Badger and a tug with every part they take, at the default window, at 400 and at the 320 x 240 GUI. The
 * line between the parts and the labels is checked with each thing it says: the intro, a refusal and what loose ore
 * costs.
 *
 * <p>All of it is inside the content, in each view of the narrow layout (#2365), and every slot shows in one of them.
 * Each thing that line can say is one line at the default window, and wraps clear of the pack in the narrow layout. A
 * hidden intro does not type.
 *
 * <p>The rows of parts are checked scrolled to each place they can be (#928), with the bar beside them, and the rest of
 * their last row as if tracks were there. The rack slots the screen has room for but does not use yet are checked the
 * same way, and more of them than that fail with what to do.
 */
public class PodScreenLayoutClientTest implements FabricClientGameTest {
    /** The default window's GUI, one too narrow for the wide layout with the panel on, the narrowest with it off. */
    private static final int[] WIDTHS = {427, 400, 320};

    private static final int HEIGHT = 240;
    private static final int SLOT = PodMenu.SLOT_SIZE;
    /** A step that types out the intro in one go. */
    private static final double TYPING_SECONDS = 3600;

    /** Ticks a hidden intro is watched: many letters' worth. */
    private static final int HIDDEN_TICKS = 20;
    /** The widest number a refusal names: more slots than the biggest bay has. */
    private static final String WIDEST_NUMBER = "120";

    private static final String REFUSALS = "deepcharter.pod.screen.refusal.";
    /** The refusals that name a number; any other argument is a part or its unit. */
    private static final Set<String> NUMBERED = Set.of(
            REFUSALS + "hold_over",
            REFUSALS + "hold_full",
            REFUSALS + "hopper_full",
            REFUSALS + "rack_full",
            REFUSALS + "rack_over",
            REFUSALS + "past_the_bay");

    /** Something the screen draws, and where. */
    private record Drawn(String what, Box box) {}

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        theRackFitsItsRoom();
        List<String> problems = new ArrayList<>();
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            ClientWait.arrived(context, singleplayer.getServer());
            for (EntityType<PodEntity> type : FittedPods.TYPES) {
                problems.addAll(problemsOn(context, singleplayer, type));
            }
            // No pod of the game has a fitter's seat yet, whose button is one more (#713).
            problems.addAll(problemsOn(context, singleplayer, OddPods.CREWED_TYPE));
        }
        require(
                problems.isEmpty(),
                problems.size() + " layout problem(s) on the pod screen:\n" + String.join("\n", problems));
    }

    private static void theRackFitsItsRoom() {
        require(
                PodLining.MOST_RACK_SLOTS <= PodMenu.RACK_ROOM,
                "the pod screen has room for " + PodMenu.RACK_ROOM + " rack slots and the rack has "
                        + PodLining.MOST_RACK_SLOTS + ": give it a second row in PodMenu, left of the strongbox's");
    }

    private static List<String> problemsOn(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, EntityType<PodEntity> type) {
        String pod = FittedPods.nameOf(type);
        singleplayer
                .getServer()
                .runOnServer(server -> server.getPlayerList()
                        .getPlayers()
                        .getFirst()
                        .getInventory()
                        .clearContent());
        int id = FittedPods.stage(context, singleplayer, type);
        PodScreen onFoot = FittedPods.openScreen(context, singleplayer, id);
        context.runOnClient(client -> onFoot.typewriter().advance(TYPING_SECONDS));
        List<String> problems = new ArrayList<>(layoutProblems(context, onFoot, pod + ", intro", "TERMINAL.", true));
        context.runOnClient(client -> onFoot.getMenu().refusedByServer(PodMenu.fittedForGood()));
        problems.addAll(layoutProblems(
                context,
                onFoot,
                pod + ", refusal",
                context.computeOnClient(client -> PodMenu.fittedForGood().getString()),
                false));
        problems.addAll(refusalProblems(context, onFoot, pod));
        closeOnBothSides(context, singleplayer);

        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.getInventory().add(OreRegistry.stack(OreType.GOLDIUM));
            // A hold from before #2267 made the bays smaller reaches a second page, which no bay sold today does.
            PodEntity old = pod(player, id);
            old.cargo().setAt(old, HoldReason.GEAR, PodMenu.HOLD_WINDOW, new ItemStack(Items.STICK));
            require(player.startRiding(old, true, false), "the pilot should board the " + pod);
        });
        ClientWait.until(
                context,
                "the pilot in the " + pod + " with ore in the pack",
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity
                        && ClientSession.player(client).getInventory().countItem(OreRegistry.item(OreType.GOLDIUM))
                                == 1);
        PodScreen seated = FittedPods.openScreen(context, singleplayer, id);
        ClientWait.until(
                context, "the hold's second page", client -> seated.getMenu().pages() > 1);
        context.waitTicks(HIDDEN_TICKS);
        int typed = context.computeOnClient(client -> seated.typewriter().revealed());
        require(
                typed == 0,
                "the intro is hidden behind the loose-ore line on the " + pod + ", yet it typed " + typed + " letters");
        problems.addAll(layoutProblems(
                context,
                seated,
                pod + ", loose ore",
                context.computeOnClient(client -> looseLine().getString()),
                false));
        // A part taken up scrolls the rows to its slot.
        context.runOnClient(client -> {
            ItemStack part = new ItemStack(ComponentItems.item(ComponentTrack.MAP_XRAY));
            seated.getMenu().setCarried(part);
        });
        problems.addAll(layoutProblems(
                context,
                seated,
                pod + ", a part on the cursor",
                context.computeOnClient(client -> looseLine().getString()),
                false));
        context.runOnClient(client -> seated.getMenu().setCarried(ItemStack.EMPTY));
        closeOnBothSides(context, singleplayer);
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            PodEntity ridden = pod(player, id);
            player.stopRiding();
            ridden.discard();
        });
        ClientWait.until(
                context,
                "the pilot out of the " + pod,
                client -> ClientSession.player(client).getVehicle() == null);
        return problems;
    }

    static PodEntity pod(ServerPlayer player, int id) {
        if (player.level().getEntity(id) instanceof PodEntity pod) {
            return pod;
        }
        throw new AssertionError("no pod " + id + " on the server");
    }

    /**
     * As {@link #close}, and waits for the server to close it too: what it puts in the pack while the pod's menu is
     * still open there goes to the screen the client has left, and the client never holds it.
     */
    private static void closeOnBothSides(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        close(context);
        ClientWait.until(
                context,
                "the pod's menu closed on the server",
                () -> singleplayer.getServer().computeOnServer(server -> {
                    ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                    return player.containerMenu == player.inventoryMenu;
                }),
                () -> "still open");
    }

    static void close(ClientGameTestContext context) {
        context.runOnClient(client -> ClientSession.player(client).closeContainer());
        ClientWait.until(context, "the pod screen closed", client -> client.gui.screen() == null);
    }

    /**
     * Each thing on {@code screen} that lies on another or leaves the content, at each width and in each view, and each
     * slot no view shows. {@code says} is on the message line, only in the parts' view when it is the {@code intro}.
     */
    private static List<String> layoutProblems(
            ClientGameTestContext context, PodScreen screen, String state, String says, boolean intro) {
        return context.computeOnClient(client -> {
            List<String> found = new ArrayList<>();
            for (int width : WIDTHS) {
                screen.resize(width, HEIGHT);
                if (narrow(screen) != width < WIDTHS[0]) {
                    found.add(state + " at " + width + ": the narrow layout is " + narrow(screen));
                }
                Set<Integer> shown = new HashSet<>();
                for (PodScreen.View view :
                        narrow(screen) ? PodScreen.View.values() : new PodScreen.View[] {PodScreen.View.PARTS}) {
                    screen.show(view);
                    String where = state + " at " + width + (narrow(screen) ? ", " + view : "");
                    noteShown(screen, shown);
                    List<Drawn> all = drawn(screen);
                    if (!(intro && view == PodScreen.View.CARGO)
                            && !said(screen).contains(upper(says))) {
                        found.add(where + ": the screen does not say '" + says + "'");
                    }
                    found.addAll(misplaced(screen, where, all));
                    if (view == PodScreen.View.PARTS) {
                        int hidden = hiddenRows(screen);
                        if (screen.scrollBar().isPresent() != hidden > 0) {
                            found.add(where + ": " + hidden + " rows of parts are hidden, the bar is "
                                    + screen.scrollBar());
                        }
                        for (int row = 1; row <= hidden; row++) {
                            scrollParts(screen, -1);
                            noteShown(screen, shown);
                            found.addAll(misplaced(screen, where + ", scrolled by " + row, drawn(screen)));
                        }
                        scrollParts(screen, hidden);
                    }
                    if (narrow(screen)) {
                        found.addAll(wrongForTheView(screen, where, view));
                    }
                }
                screen.show(PodScreen.View.PARTS);
                Set<Integer> refusing = refusingSlots(screen);
                for (Slot slot : screen.getMenu().slots) {
                    if (slot.isActive() && shown.contains(slot.index) == refusing.contains(slot.index)) {
                        found.add(state + " at " + width + ": slot " + slot.index + " shows "
                                + shown.contains(slot.index) + ", and is of a track the pod does not take "
                                + refusing.contains(slot.index));
                    }
                }
            }
            screen.resize(WIDTHS[0], HEIGHT);
            return found;
        });
    }

    /** The empty slots of the tracks that the pod's chassis does not take, which no view should show. */
    private static Set<Integer> refusingSlots(PodScreen screen) {
        PodMenu menu = screen.getMenu();
        PodEntity pod = menu.pod().orElseThrow(() -> new AssertionError("the client should track the pod"));
        return Arrays.stream(ComponentTrack.values())
                .filter(track -> !pod.chassis().takes(track))
                .map(menu::partSlot)
                .filter(slot -> !slot.hasItem())
                .map(slot -> slot.index)
                .collect(Collectors.toSet());
    }

    /** The rows of parts past those the screen has room for: on a Mole none, on a pod with a navigator's seat one. */
    private static int hiddenRows(PodScreen screen) {
        int parts = ComponentTrack.values().length - refusingSlots(screen).size();
        return Math.max(0, Math.ceilDiv(parts, PodMenu.PART_COLUMNS) - PodMenu.PART_ROWS);
    }

    private static void noteShown(PodScreen screen, Set<Integer> shown) {
        screen.getMenu().slots.stream()
                .filter(slot -> slot.isActive() && screen.shows(slot))
                .forEach(slot -> shown.add(slot.index));
    }

    /** Turns the wheel over the first part slot: a row for each notch, up for more than 0. */
    private static void scrollParts(PodScreen screen, int notches) {
        double x = intField(screen, "leftPos") + SLOT / 2.0;
        double y = intField(screen, "topPos") + PodMenu.PARTS_Y + SLOT / 2.0;
        for (int i = 0; i < Math.abs(notches); i++) {
            require(screen.mouseScrolled(x, y, 0, Math.signum(notches)), "the rows of parts should take the wheel");
        }
    }

    /** What the narrow layout shows in {@code view} that it should not, or does not show and should. */
    private static List<String> wrongForTheView(PodScreen screen, String where, PodScreen.View view) {
        boolean cargo = view == PodScreen.View.CARGO;
        boolean paged = cargo && screen.getMenu().pages() > 1;
        List<String> buttons = ClientChecks.visibleWidgets(screen).stream()
                .filter(widget -> widget instanceof Button)
                .map(widget -> widget.getMessage().getString())
                .toList();
        String said = said(screen);
        List<String> found = new ArrayList<>();
        if (!buttons.contains("PARTS") || !buttons.contains("CARGO")) {
            found.add(where + ": both tabs should show, the buttons are " + buttons);
        }
        if (buttons.contains("<") != paged || buttons.contains(">") != paged) {
            found.add(where + ": the page buttons should show " + paged + ", the buttons are " + buttons);
        }
        if (said.contains("PAGE ") != paged) {
            found.add(where + ": the page should be said " + paged);
        }
        if (cargo
                && said.contains(upper(
                        Component.translatable("screen.deepcharter.pod.intro").getString()))) {
            found.add(where + ": the intro is about the parts, and shows over the cargo");
        }
        return found;
    }

    /** Each pair of {@code all} that overlap, and each of them that leaves the content. */
    private static List<String> misplaced(PodScreen screen, String where, List<Drawn> all) {
        // The content: inside the panel's insets, or the CRT's even margin where the panel does not fit.
        int left = intField(screen, "leftPos");
        int top = intField(screen, "topPos");
        boolean panel = PanelLook.drawn();
        int right = screen.width - (panel ? PanelLook.current().content().right() : left);
        int bottom = screen.height - (panel ? PanelLook.current().content().bottom() : top);
        List<String> found = new ArrayList<>();
        for (int i = 0; i < all.size(); i++) {
            Box box = all.get(i).box();
            if (box.x() < left || box.y() < top || box.right() > right || box.bottom() > bottom) {
                found.add(where + ": " + all.get(i) + " leaves the content, which ends at " + right + ", " + bottom);
            }
            for (Drawn other : all.subList(i + 1, all.size())) {
                if (ClientChecks.overlaps(box, other.box())) {
                    found.add(where + ": " + all.get(i) + " overlaps " + other);
                }
            }
        }
        return found;
    }

    /** Whether {@code screen} has the narrow layout, which puts the slots of one view or the other out of sight. */
    static boolean narrow(PodScreen screen) {
        PodMenu menu = screen.getMenu();
        return !(screen.shows(menu.fuelSlot()) && screen.shows(menu.holdSlot(0)));
    }

    /** All the text on {@code screen}, in the order drawn, so a wrapped line reads as one. */
    static String said(PodScreen screen) {
        return upper(DrawnText.of(screen).stream().map(DrawnText.Drawn::text).collect(Collectors.joining(" ")));
    }

    private static String upper(String text) {
        return text.toUpperCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    /**
     * What the message line can say, the loose-ore line and each refusal with its widest real arguments: one line at
     * the default window, and in the narrow layout wrapped clear of everything.
     */
    private static List<String> refusalProblems(ClientGameTestContext context, PodScreen screen, String pod) {
        return context.computeOnClient(client -> {
            List<Component> lines = new ArrayList<>(refusals(client));
            lines.add(Component.translatable("screen.deepcharter.pod.intro"));
            lines.add(looseLine());
            lines.addAll(messageLines(client));
            List<String> found = new ArrayList<>();
            for (Component line : lines) {
                screen.getMenu().refusedByServer(line);
                String said = upper(line.getString());
                if (DrawnText.of(screen).stream()
                        .noneMatch(text -> upper(text.text()).equals(said))) {
                    found.add(pod + ": '" + said + "' takes more than one line at the default window");
                }
                for (int i = 1; i < WIDTHS.length; i++) {
                    screen.resize(WIDTHS[i], HEIGHT);
                    if (!said(screen).contains(said)) {
                        found.add(pod + ": the screen does not say all of '" + said + "' at " + WIDTHS[i]);
                    }
                    found.addAll(misplaced(screen, pod + " at " + WIDTHS[i], drawn(screen)));
                }
                screen.resize(WIDTHS[0], HEIGHT);
            }
            return found;
        });
    }

    /** What the message line says of a swapped part and of the brick press, at its widest. */
    private static List<Component> messageLines(Minecraft client) {
        Component part = widest(
                client,
                Arrays.stream(ComponentTrack.values())
                        .filter(ComponentTrack::hasUnit)
                        .map(track -> "item.deepcharter.part_" + track.id())
                        .toList());
        List<Component> lines = new ArrayList<>();
        lines.add(Component.translatable("screen.deepcharter.pod.swapped", part, 5, 4));
        lines.add(Component.translatable("screen.deepcharter.pod.swapped_void", part));
        // A loose part of any track goes in here, the ones with no unit included.
        Component loose = widest(
                client,
                Arrays.stream(ComponentTrack.values())
                        .map(track -> "item.deepcharter.part_" + track.id())
                        .toList());
        Component tiered = widest(
                client,
                Arrays.stream(ComponentTrack.values())
                        .filter(track -> track.maxTier() > 1)
                        .map(track -> "item.deepcharter.part_" + track.id())
                        .toList());
        lines.add(Component.translatable("message.deepcharter.upgrade.fitting.fitted", loose, 6));
        lines.add(Component.translatable("message.deepcharter.upgrade.fitting.swapped", tiered, 6, 5));
        lines.add(Component.translatable("message.deepcharter.upgrade.fitting.swapped_at_feet", tiered, 6, 5));
        // How a batch of the brick press ends or is refused (#2508).
        int batch = PodPressTuning.DEFAULT.batch();
        lines.add(Component.translatable("deepcharter.pod.press.done", batch, 48));
        lines.add(Component.translatable("deepcharter.pod.press.done_pack", batch, batch, 48));
        lines.add(Component.translatable("deepcharter.pod.press.done_full", batch, batch));
        for (PodPress.Halt halt : PodPress.Halt.values()) {
            lines.add(halt.line());
            lines.add(Component.translatable("deepcharter.pod.press.halted", batch - 1, batch, halt.line()));
        }
        return lines;
    }

    private static Component looseLine() {
        return Component.translatable(
                "screen.deepcharter.pod.loose", Math.round(LooseOreTuning.DEFAULT.weightFactor()));
    }

    /** Every refusal the pod screen can show, those of a part slot's fitting rules too, with the widest arguments. */
    private static List<Component> refusals(Minecraft client) {
        List<Component> lines = new ArrayList<>();
        for (String key : langKeys(client)) {
            if (key.startsWith(REFUSALS)) {
                lines.add(
                        NUMBERED.contains(key)
                                ? Component.translatable(key, WIDEST_NUMBER, WIDEST_NUMBER, WIDEST_NUMBER)
                                : Component.translatable(key, widest(client, nameKeys(key))));
            }
        }
        require(!lines.isEmpty(), "the lang file has no line under " + REFUSALS);
        for (PartFitting.Refusal refusal : PartFitting.Refusal.values()) {
            for (ComponentTrack track : ComponentTrack.values()) {
                if ((track.hasUnit() || refusesLoose(refusal)) && refuses(refusal, track)) {
                    lines.add(refusal.message(track, track.maxTier()));
                }
            }
        }
        return lines;
    }

    /** Whether {@code refusal} can be about a loose part, which tracks with no unit have too. */
    private static boolean refusesLoose(PartFitting.Refusal refusal) {
        return switch (refusal) {
            case NEEDS_TIER_BELOW, ALREADY_FITTED, SERIALS_UNREADABLE -> false;
            case CHARTERS_UNREADABLE,
                    NO_CHARTER,
                    TUG_TANK_ONLY,
                    NO_NAVIGATOR_SEAT,
                    NOT_REGISTERED,
                    NOT_YOUR_POD,
                    FOREIGN_PART,
                    NOT_BETTER,
                    NEEDS_PART,
                    OVER_CHASSIS_CAP -> true;
        };
    }

    /** Whether {@code refusal} can be about a part of {@code track}. */
    private static boolean refuses(PartFitting.Refusal refusal, ComponentTrack track) {
        return switch (refusal) {
            case NEEDS_TIER_BELOW, OVER_CHASSIS_CAP -> track.maxTier() > 1;
            case NO_NAVIGATOR_SEAT -> track.navigators();
            case TUG_TANK_ONLY -> track != ComponentTrack.FUEL_TANK;
            case NEEDS_PART -> track.needs().isPresent();
            case CHARTERS_UNREADABLE,
                    NO_CHARTER,
                    NOT_REGISTERED,
                    NOT_YOUR_POD,
                    FOREIGN_PART,
                    ALREADY_FITTED,
                    NOT_BETTER,
                    SERIALS_UNREADABLE -> true;
        };
    }

    /** The names a refusal {@code key} can take: the parts with no unit for the sold ones, the units for the rest. */
    private static List<String> nameKeys(String key) {
        boolean sold = key.equals(REFUSALS + "sold_part");
        return Arrays.stream(ComponentTrack.values())
                .filter(track -> track.hasUnit() != sold)
                .map(track -> sold
                        ? "item.deepcharter.part_" + track.id()
                        : PartUnits.unit(track).getDescriptionId())
                .toList();
    }

    private static Component widest(Minecraft client, List<String> keys) {
        return keys.stream()
                .<Component>map(Component::translatable)
                .max(Comparator.comparingInt(name -> client.font.width(name)))
                .orElseThrow();
    }

    private static Set<String> langKeys(Minecraft client) {
        Resource lang = client.getResourceManager()
                .getResource(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "lang/en_us.json"))
                .orElseThrow();
        try (Reader reader = lang.openAsReader()) {
            return JsonParser.parseReader(reader).getAsJsonObject().keySet();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** All that has a place of its own on the screen: slots with their frames, text, the gauge and the buttons. */
    private static List<Drawn> drawn(PodScreen screen) {
        PodMenu menu = screen.getMenu();
        int left = intField(screen, "leftPos");
        int top = intField(screen, "topPos");
        List<Drawn> all = new ArrayList<>();
        for (Slot slot : menu.slots) {
            if (slot.isActive() && screen.shows(slot)) {
                all.add(slotAt("slot " + slot.index, left + slot.x, top + slot.y));
            }
        }
        // The rest of the last row of parts, as if tracks were there.
        Arrays.stream(ComponentTrack.values())
                .map(menu::partSlot)
                .filter(screen::shows)
                .max(Comparator.<Slot>comparingInt(slot -> slot.y).thenComparingInt(slot -> slot.x))
                .ifPresent(last -> {
                    for (int x = last.x + SLOT; x < PodMenu.PART_COLUMNS * SLOT; x += SLOT) {
                        all.add(slotAt("the room for a part at " + x, left + x, top + last.y));
                    }
                });
        screen.scrollBar()
                .ifPresent(bar -> all.add(new Drawn(
                        "the parts' bar",
                        new Box(bar.left(), bar.top(), bar.right() - bar.left(), bar.bottom() - bar.top()))));
        Slot rack = menu.rackSlot(0);
        for (int i = PodLining.MOST_RACK_SLOTS; screen.shows(rack) && i < PodMenu.RACK_ROOM; i++) {
            all.add(slotAt("the room for rack slot " + (i + 1), left + rack.x + i * SLOT, top + rack.y));
        }
        for (DrawnText.Drawn text : DrawnText.of(screen)) {
            // A bare number is a stack's count or a part's tier, drawn on its slot.
            if (!text.text().matches("\\d+")) {
                all.add(new Drawn("the text '" + text.text() + "'", text.box()));
            }
        }
        screen.gaugeBox()
                .ifPresent(gauge -> all.add(new Drawn(
                        "the fuel gauge", new Box(gauge.left(), gauge.top(), gauge.width(), gauge.height()))));
        for (AbstractWidget widget : ClientChecks.visibleWidgets(screen)) {
            all.add(new Drawn(ClientChecks.describe(widget), Box.of(widget)));
        }
        return all;
    }

    /** A slot with the frame round it. */
    private static Drawn slotAt(String what, int x, int y) {
        return new Drawn(what, new Box(x - 1, y - 1, SLOT, SLOT));
    }
}
