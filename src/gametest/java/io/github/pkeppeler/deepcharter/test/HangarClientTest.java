package io.github.pkeppeler.deepcharter.test;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.RecipeConsoleScreen;
import io.github.pkeppeler.deepcharter.client.hangar.HangarScreen;
import io.github.pkeppeler.deepcharter.client.terminal.RepairScreen;
import io.github.pkeppeler.deepcharter.client.ui.CrtButton;
import io.github.pkeppeler.deepcharter.hangar.HangarParts;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.hangar.HangarView;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.terminal.PodChoice;
import io.github.pkeppeler.deepcharter.terminal.RepairMenu;
import io.github.pkeppeler.deepcharter.terminal.TerminalFeature;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.HangarConsole;
import io.github.pkeppeler.deepcharter.test.support.HangarDrawn;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * Client GameTest for #222, #1595, #1681, #1627, #1944 and #1951: the hangar console shows the price of every action,
 * the state of the player's Mole, the parts a Mole takes while the player has none, the switch of whom Assemble builds
 * for while a crewmate has no Mole, and the Move Parts and rescue tug rows,
 * no two buttons overlapping, inside the screen, at the GUI size of an 854 by 480 window (about 427 by 240) and at 320
 * by 240, the smallest GUI.
 */
public class HangarClientTest implements FabricClientGameTest {
    private static final String MISSING = "[ ]";
    private static final String HELD = "[X]";
    private static final String FITTED = "[+]";
    /** A GUI too small for the recipe console over the screen. */
    private static final int NO_ROOM_WIDTH = 240;

    private static final int NO_ROOM_HEIGHT = 160;
    /** The longest player name, in the widest letter. */
    private static final HangarView.Crewmate WIDEST =
            new HangarView.Crewmate(UUID.fromString("00000000-0000-0000-0000-000000000001"), "WWWWWWWWWWWWWWWW");

    private static final HangarView.Crewmate SECOND =
            new HangarView.Crewmate(UUID.fromString("00000000-0000-0000-0000-000000000002"), "Second");

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            ClientWait.until(
                    context, "the client in the world", client -> client.player != null && client.level != null);
            // Each state of the player's Mole has its own status line, which must fit as the others do.
            // A crewmate with no Mole adds the switch of whom Assemble builds for at the end of the status, which must
            // fit too (#1951): the status then leads into the parts, and with a Mole of their own the player starts on
            // the first crewmate, the widest name.
            record Shown(
                    HangarView.MoleState mole,
                    int writeOffTicksLeft,
                    int armedTicksLeft,
                    String key,
                    int arguments,
                    List<HangarView.Crewmate> crewmates) {}
            for (Shown shown : new Shown[] {
                new Shown(HangarView.MoleState.NONE, 0, 0, "screen.deepcharter.hangar.mole.none", 0, List.of()),
                new Shown(HangarView.MoleState.WORKING, 0, 0, "screen.deepcharter.hangar.mole.working", 0, List.of()),
                new Shown(HangarView.MoleState.WRECKED, 0, 0, "screen.deepcharter.hangar.mole.wrecked", 0, List.of()),
                // Armed for five minutes, so the screen is still armed when the test has looked.
                new Shown(HangarView.MoleState.WRECKED, 0, 6_000, "screen.deepcharter.hangar.mole.armed", 2, List.of()),
                new Shown(
                        HangarView.MoleState.WRITING_OFF,
                        24_000,
                        0,
                        "screen.deepcharter.hangar.mole.writing_off",
                        1,
                        List.of()),
                new Shown(
                        HangarView.MoleState.NONE,
                        0,
                        0,
                        "screen.deepcharter.hangar.mole.for_you",
                        0,
                        List.of(WIDEST, SECOND)),
                new Shown(
                        HangarView.MoleState.WORKING,
                        0,
                        0,
                        "screen.deepcharter.hangar.mole.for_crewmate",
                        1,
                        List.of(WIDEST, SECOND))
            }) {
                TerminalView view = new TerminalView(
                        BlockPos.ZERO,
                        HangarTerminal.TYPE.id(),
                        Optional.<TerminalFeature>of(new HangarView(
                                shown.mole(),
                                shown.writeOffTicksLeft(),
                                shown.armedTicksLeft(),
                                HangarView.PaintOffer.NO_POD,
                                shown.crewmates())),
                        List.of(),
                        PodChoice.NONE);
                for (int[] size : new int[][] {{427, 240}, {320, 240}}) {
                    context.setScreen(() -> new HangarScreen(view));
                    HangarScreen screen =
                            context.computeOnClient(client -> ClientSession.screen(client, HangarScreen.class));
                    context.runOnClient(client -> screen.resize(size[0], size[1]));
                    ClientWait.until(
                            context,
                            "the hangar screen finished typing",
                            client -> screen.typewriter().done(),
                            client -> "typewriter text '" + screen.typewriter().text() + "'");
                    ClientChecks.requireNone(
                            "with the Mole " + shown.mole() + ", at " + size[0] + " by " + size[1],
                            context.computeOnClient(client -> problem(screen, shown.key(), shown.arguments())));
                }
            }
            context.setScreen(() -> null);
            forSwitch(context);
            partsNamed(context, singleplayer);
        }
    }

    /**
     * #1951: with no Mole of their own the switch starts on the player; each press moves it on, the status and the
     * Assemble button name whom the parts build for (a name too long for the button is cut short), the parts stay
     * listed, and a press past the last crewmate comes back round to the player.
     */
    private static void forSwitch(ClientGameTestContext context) {
        TerminalView view = new TerminalView(
                BlockPos.ZERO,
                HangarTerminal.TYPE.id(),
                Optional.<TerminalFeature>of(new HangarView(
                        HangarView.MoleState.NONE, 0, 0, HangarView.PaintOffer.NO_POD, List.of(WIDEST, SECOND))),
                List.of(),
                PodChoice.NONE);
        context.setScreen(() -> new HangarScreen(view));
        ClientWait.screen(context, HangarScreen.class);
        String next =
                Component.translatable("screen.deepcharter.hangar.next_pilot").getString();
        String own =
                Component.translatable("screen.deepcharter.hangar.assemble").getString();
        String forWidest = Component.translatable("screen.deepcharter.hangar.assemble_for", "W")
                .getString();
        String forSecond = Component.translatable(
                        "screen.deepcharter.hangar.assemble_for", SECOND.name().toUpperCase(Locale.ROOT))
                .getString();
        // What each press shows: the Assemble label it starts with, the status key and its argument.
        record Step(String assemble, String status, int arguments) {}
        Step[] steps = {
            new Step(own, "screen.deepcharter.hangar.mole.for_you", 0),
            new Step(forWidest, "screen.deepcharter.hangar.mole.for_crewmate", 1),
            new Step(forSecond, "screen.deepcharter.hangar.mole.for_crewmate", 1)
        };
        for (int press = 0; press <= steps.length; press++) {
            Step step = steps[press % steps.length];
            ClientChecks.requireNone("the switch after " + press + " presses", context.computeOnClient(client -> {
                HangarScreen screen = ClientSession.screen(client, HangarScreen.class);
                List<Button> buttons = ClientChecks.buttons(screen);
                List<String> labels = buttons.stream()
                        .map(button -> button.getMessage().getString())
                        .toList();
                if (!labels.contains(next)) {
                    return Optional.of("no switch reads '" + next + "' among " + labels);
                }
                Optional<Button> assemble = buttons.stream()
                        .filter(button -> button.getMessage().getString().startsWith(step.assemble()))
                        .findFirst();
                if (assemble.isEmpty()) {
                    return Optional.of("no Assemble button starts '" + step.assemble() + "' among " + labels);
                }
                if (HangarDrawn.moleLines(screen, step.status(), step.arguments())
                        .isEmpty()) {
                    return Optional.of("the status is not " + step.status() + ": " + DrawnText.of(screen));
                }
                return ClientChecks.labelClipped(assemble.get()).or(() -> partsProblem(buttons, part -> MISSING));
            }));
            context.clickScreenButton(next);
        }
        context.setScreen(() -> null);
    }

    /**
     * #1944: with no Mole and no parts held, the console names the four parts a Mole takes before any press; a part the
     * player holds is marked, as it is on the founding Mole's repair screen; and a name opens its recipe.
     */
    private static void partsNamed(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        TerminalView none = new TerminalView(
                BlockPos.ZERO,
                HangarTerminal.TYPE.id(),
                Optional.<TerminalFeature>of(
                        new HangarView(HangarView.MoleState.NONE, 0, 0, HangarView.PaintOffer.NO_POD, List.of())),
                List.of(),
                PodChoice.NONE);
        context.setScreen(() -> new HangarScreen(none));
        ClientWait.screen(context, HangarScreen.class);
        ClientChecks.requireNone(
                "the console's Mole row with no parts held",
                context.computeOnClient(client -> partsProblem(
                        ClientChecks.buttons(ClientSession.screen(client, HangarScreen.class)), part -> MISSING)));
        singleplayer
                .getServer()
                .runOnServer(server -> server.getPlayerList()
                        .getPlayers()
                        .getFirst()
                        .getInventory()
                        .add(new ItemStack(HangarParts.ROTOR_HUB)));
        ClientWait.until(
                context,
                "the rotor hub in the client's pack",
                client -> ClientSession.player(client).getInventory().countItem(HangarParts.ROTOR_HUB) > 0);
        context.setScreen(() -> new HangarScreen(none));
        ClientWait.screen(context, HangarScreen.class);
        ClientChecks.requireNone(
                "the console's Mole row with a rotor hub held",
                context.computeOnClient(client -> partsProblem(
                        ClientChecks.buttons(ClientSession.screen(client, HangarScreen.class)),
                        part -> part == HangarParts.ROTOR_HUB ? HELD : MISSING)));
        // On a window too small for the recipe console the names are text that cannot be pressed, and say so.
        HangarScreen small = context.computeOnClient(client -> ClientSession.screen(client, HangarScreen.class));
        context.runOnClient(client -> small.resize(NO_ROOM_WIDTH, NO_ROOM_HEIGHT));
        ClientChecks.requireNone(
                "the console's part names with no room for the recipe console",
                context.computeOnClient(client -> noRoomProblem(small)));
        foundingRepair(context, singleplayer);
    }

    /**
     * The founding Mole's repair is the console's own repair screen, opened as the server opens it: the same names and
     * marks, a fitted part marked apart, a name that opens its recipe and comes back to a repair menu that still takes
     * parts, and on a small window the line under the slots says where the recipes are.
     */
    private static void foundingRepair(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        BlockPos console = singleplayer.getServer().computeOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            if (Charters.found(server, player.getUUID(), "Parts Charter").isPresent()) {
                throw new AssertionError("founding a charter should succeed");
            }
            return HangarConsole.find(server).orElseThrow(() -> new AssertionError("the hangar has no console"));
        });
        Vec3 stand = Vec3.atBottomCenterOf(console.west());
        singleplayer
                .getServer()
                .runOnServer(server -> server.getPlayerList()
                        .getPlayers()
                        .getFirst()
                        .teleportTo(server.overworld(), stand.x, stand.y, stand.z, Set.of(), -90f, 0f, true));
        ClientWait.arrived(context, singleplayer.getServer());
        singleplayer.getServer().runOnServer(server -> {
            if (Terminals.open(server.getPlayerList().getPlayers().getFirst(), console)
                    .isPresent()) {
                throw new AssertionError("the unrepaired console should open its repair screen");
            }
        });
        ClientWait.screen(context, RepairScreen.class);
        RepairScreen repair = context.computeOnClient(client -> ClientSession.screen(client, RepairScreen.class));
        int menuId = context.computeOnClient(client -> repair.getMenu().containerId);
        ClientWait.until(
                context,
                "the repair screen's part names, the rotor hub in the pack",
                client -> partsProblem(
                                ClientChecks.buttons(repair), part -> part == HangarParts.ROTOR_HUB ? HELD : MISSING)
                        .isEmpty());
        // A name opens the part's recipe over the screen, and closing the console comes back to the same repair menu.
        context.clickScreenButton(label(HangarParts.TREAD_ASSEMBLY, MISSING));
        ClientWait.screen(context, RecipeConsoleScreen.class);
        context.getInput().pressKey(InputConstants.KEY_ESCAPE);
        ClientWait.until(context, "the repair screen back", client -> client.gui.screen() == repair);
        ClientWait.until(
                context,
                "the server's repair menu still open",
                () -> singleplayer
                        .getServer()
                        .computeOnServer(server ->
                                server.getPlayerList().getPlayers().getFirst().containerMenu instanceof RepairMenu menu
                                        && menu.containerId == menuId),
                () -> "the server's menu is "
                        + singleplayer
                                .getServer()
                                .computeOnServer(server ->
                                        server.getPlayerList().getPlayers().getFirst().containerMenu));
        // It still takes a part: the rotor hub shift-clicked from the pack goes into its slot and is marked fitted.
        context.runOnClient(client -> {
            LocalPlayer player = ClientSession.player(client);
            Slot pack = repair.getMenu().slots.stream()
                    .filter(slot -> slot.container == player.getInventory()
                            && slot.getItem().is(HangarParts.ROTOR_HUB))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("the rotor hub is not in the pack's slots"));
            Objects.requireNonNull(client.gameMode, "the client's game mode")
                    .handleContainerInput(menuId, pack.index, 0, ContainerInput.QUICK_MOVE, player);
        });
        ClientWait.until(
                context,
                "the rotor hub fitted and marked so",
                client -> partsProblem(
                                ClientChecks.buttons(repair), part -> part == HangarParts.ROTOR_HUB ? FITTED : MISSING)
                        .isEmpty());
        // At the smallest GUI the line under the slots stays on the screen.
        context.runOnClient(client -> repair.resize(320, 240));
        ClientChecks.requireNone(
                "the repair screen's line under the slots at 320 by 240",
                context.computeOnClient(client -> DrawnText.of(repair).stream()
                        .filter(line -> line.text().startsWith("[X] IN PACK"))
                        .findFirst()
                        .map(line -> ClientChecks.textLeavesScreen(
                                repair,
                                "the line under the slots",
                                line.box().x(),
                                line.box().y(),
                                line.text()))
                        .orElse(Optional.of(
                                "no line under the slots says what the marks mean: " + DrawnText.of(repair)))));
        context.runOnClient(client -> repair.resize(NO_ROOM_WIDTH, NO_ROOM_HEIGHT));
        ClientChecks.requireNone(
                "the repair screen's part names with no room for the recipe console",
                context.computeOnClient(client -> noRoomProblem(repair).or(() -> {
                    String hint = Component.translatable("screen.deepcharter.terminal.parts_hint_no_room")
                            .getString();
                    return DrawnText.of(repair).stream()
                                    .anyMatch(line -> line.text().equals(hint))
                            ? Optional.empty()
                            : Optional.of(
                                    "the line under the slots does not say '" + hint + "': " + DrawnText.of(repair));
                })));
        context.setScreen(() -> null);
    }

    /** Every part link cannot be pressed and its tip points to the parts catalogue: the window has no room. */
    private static Optional<String> noRoomProblem(Screen screen) {
        List<Button> buttons = ClientChecks.buttons(screen);
        if (RecipeConsoleScreen.fits(screen.width, screen.height)) {
            return Optional.of(
                    "the recipe console fits " + NO_ROOM_WIDTH + " by " + NO_ROOM_HEIGHT + ": pick a smaller size");
        }
        List<CrtButton> links = buttons.stream()
                .filter(CrtButton.class::isInstance)
                .map(CrtButton.class::cast)
                .filter(button -> !button.drawsFace())
                .toList();
        if (links.size() != HangarParts.ALL.size()) {
            return Optional.of(links.size() + " part links, not " + HangarParts.ALL.size());
        }
        for (CrtButton link : links) {
            boolean catalogue = link.about()
                    .map(about -> about.getContents() instanceof TranslatableContents key
                            && key.getKey().endsWith("_no_room"))
                    .orElse(false);
            if (link.active || !catalogue) {
                return Optional.of("the link '" + link.getMessage().getString() + "' is active " + link.active
                        + " with the tip " + link.about());
            }
        }
        return Optional.empty();
    }

    /** What is wrong with the part links among {@code buttons}, when {@code markOf} gives each part's mark. */
    private static Optional<String> partsProblem(List<Button> buttons, Function<Item, String> markOf) {
        List<String> labels =
                buttons.stream().map(button -> button.getMessage().getString()).toList();
        for (Item part : HangarParts.ALL) {
            String label = label(part, markOf.apply(part));
            Optional<Button> link = buttons.stream()
                    .filter(button -> button.getMessage().getString().equals(label))
                    .findFirst();
            if (link.isEmpty()) {
                return Optional.of("no link reads '" + label + "' among " + labels);
            }
            if (!link.get().active) {
                return Optional.of("the link '" + label + "' cannot be pressed at this window's size");
            }
        }
        return Optional.empty();
    }

    /** The label of a part's link with its mark. */
    private static String label(Item part, String mark) {
        return mark + " " + new ItemStack(part).getHoverName().getString().toUpperCase(Locale.ROOT);
    }

    /**
     * Every button and price or Mole status line lies inside the screen, a button holds its whole label, no price line
     * is under a button, and the prices are the hangar's: a Mole for money alone (#1609), a Prospector for money and
     * Einsteinium with no Company advance (#1679).
     */
    private static Optional<String> problem(HangarScreen screen, String moleKey, int moleArguments) {
        List<Button> buttons = ClientChecks.buttons(screen);
        String moveLabel =
                Component.translatable("screen.deepcharter.hangar.move_parts").getString();
        if (buttons.stream().noneMatch(button -> button.getMessage().getString().equals(moveLabel))) {
            return Optional.of("the screen has no " + moveLabel + " button (#1681)");
        }
        String tugLabel = Component.translatable(
                        "screen.deepcharter.hangar.buy_tug", Money.format(HangarTuning.DEFAULT.tugPrice()))
                .getString();
        if (buttons.stream().noneMatch(button -> button.getMessage().getString().equals(tugLabel))) {
            return Optional.of("the screen has no " + tugLabel + " button with the tug's price (#1627)");
        }
        for (int i = 0; i < buttons.size(); i++) {
            for (int j = i + 1; j < buttons.size(); j++) {
                Button a = buttons.get(i);
                Button b = buttons.get(j);
                if (a.getX() < b.getX() + b.getWidth()
                        && b.getX() < a.getX() + a.getWidth()
                        && a.getY() < b.getY() + b.getHeight()
                        && b.getY() < a.getY() + a.getHeight()) {
                    return Optional.of(ClientChecks.labelOf(a) + " overlaps " + ClientChecks.labelOf(b));
                }
            }
        }
        for (Button button : buttons) {
            Optional<String> problem = ClientChecks.buttonLeavesScreen(screen, button)
                    .or(() -> button.getY() < screen.headerBottom()
                            ? Optional.of(ClientChecks.labelOf(button) + " starts at " + button.getY()
                                    + ", above the header text that ends at " + screen.headerBottom())
                            : Optional.empty())
                    .or(() -> ClientChecks.labelClipped(button));
            if (problem.isPresent()) {
                return problem;
            }
        }
        List<DrawnText.Drawn> priceLines = HangarDrawn.priceLines(screen);
        List<DrawnText.Drawn> moleLines = HangarDrawn.moleLines(screen, moleKey, moleArguments);
        if (moleLines.isEmpty()) {
            return Optional.of("the screen shows no line for " + moleKey);
        }
        if (priceLines.isEmpty()) {
            return Optional.of("the screen shows no restore prices");
        }
        String prices =
                String.join(" ", priceLines.stream().map(DrawnText.Drawn::text).toList());
        HangarTuning.RestoreCost mole = HangarTuning.DEFAULT.restoreCost(Chassis.MOLE);
        HangarTuning.RestoreCost prospector = HangarTuning.DEFAULT.restoreCost(Chassis.PROSPECTOR);
        String einsteinium = OreRegistry.stack(OreType.EINSTEINIUM)
                .getHoverName()
                .getString()
                .toUpperCase(Locale.ROOT);
        String cicatrium =
                OreRegistry.stack(OreType.CICATRIUM).getHoverName().getString().toUpperCase(Locale.ROOT);
        if (!prices.contains("MOLE $" + Money.format(mole.money()) + ",")
                || !prices.contains("PROSPECTOR $" + Money.format(prospector.money()))
                || !prices.contains(einsteinium)
                || prices.contains(cicatrium)) {
            return Optional.of("the restore prices read '" + prices + "', not a Mole for $"
                    + Money.format(mole.money()) + " alone and a Prospector for $"
                    + Money.format(prospector.money()) + " and " + einsteinium);
        }
        if (DrawnText.of(screen).stream().anyMatch(line -> line.text().contains("ADVANCE"))) {
            return Optional.of("the screen still shows the Company's advance (#1679): " + DrawnText.of(screen));
        }
        List<DrawnText.Drawn> drawn = new ArrayList<>(priceLines);
        drawn.addAll(moleLines);
        for (DrawnText.Drawn line : drawn) {
            Optional<String> problem = ClientChecks.textLeavesScreen(
                            screen, "the price line", line.box().x(), line.box().y(), line.text())
                    .or(() -> ClientChecks.textUnderButton(
                            "the price line", line.box().x(), line.box().y(), line.text(), buttons));
            if (problem.isPresent()) {
                return problem;
            }
        }
        return Optional.empty();
    }
}
