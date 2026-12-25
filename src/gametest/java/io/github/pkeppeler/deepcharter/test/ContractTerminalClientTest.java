package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterRefusal;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.charter.terminal.ContractState;
import io.github.pkeppeler.deepcharter.charter.terminal.ContractState.Role;
import io.github.pkeppeler.deepcharter.charter.terminal.ContractTerminal;
import io.github.pkeppeler.deepcharter.charter.terminal.ContractTerminalTuning;
import io.github.pkeppeler.deepcharter.charter.terminal.ContractView;
import io.github.pkeppeler.deepcharter.client.charter.terminal.ContractScreen;
import io.github.pkeppeler.deepcharter.client.handbook.ClientHandbook;
import io.github.pkeppeler.deepcharter.client.terminal.TerminalScreens;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.ui.CrtText;
import io.github.pkeppeler.deepcharter.terminal.PodChoice;
import io.github.pkeppeler.deepcharter.terminal.TerminalBlock;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks.Box;
import io.github.pkeppeler.deepcharter.test.support.ClientCursor;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ContractShown;
import io.github.pkeppeler.deepcharter.test.support.DrawnSprites;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import io.github.pkeppeler.deepcharter.transmission.TransmissionPayload;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

/**
 * Client GameTest for #72: the real client uses the contract terminal on a dedicated server with a mock player as the other
 * person. The client founds a charter by typing a name, the mock applies and is turned down, applies again and is approved,
 * the client (as Director) leaves, applies to the charter the mock now directs, is approved, and leaves as crew. Refusals show
 * their message on the screen.
 */
public class ContractTerminalClientTest implements FabricClientGameTest {
    private static final String CHARTER = "Riggs and Sons";
    private static final String MOCK_NAME = "MockPilot";
    private static final int GUI_WIDTH = 427;
    private static final int GUI_HEIGHT = 240;
    private static final int SMALL_WIDTH = 320;
    /** The content margin of ContractScreen. */
    private static final int MARGIN = 24;

    private static final int LONG_NAME = 32;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        aLongCharterNameIsCutAndTheLineKeepsItsEnd(context);
        theRoadHeadOffersTheWayToTownClearOfEveryButton(context);
        try (TwoPlayerServer two = TwoPlayerServer.start(context)) {
            UUID mock = two.mock().player().getUUID();
            BlockPos terminal = two.server().computeOnServer(server -> {
                ServerPlayer real = server.getPlayerList().getPlayers().stream()
                        .filter(player -> !player.getUUID().equals(mock))
                        .findFirst()
                        .orElseThrow();
                BlockPos at = real.blockPosition().relative(Direction.EAST, 2);
                TerminalBlock.place(
                        real.level(), at, ContractTerminal.TYPE.block().defaultBlockState(), 3);
                return at;
            });
            UUID real = two.server()
                    .computeOnServer(server -> server.getPlayerList().getPlayers().stream()
                            .map(ServerPlayer::getUUID)
                            .filter(uuid -> !uuid.equals(mock))
                            .findFirst()
                            .orElseThrow());

            ContractScreen screen = open(context, terminal);
            awaitState(context, ContractShown::hasNoCharter);
            require(
                    context.computeOnClient(client -> screen.statusLine().getString())
                            .contains("NO CHARTER"),
                    "a player with no charter is told so");

            aHazardMetPopsNothingOverTheRadio(context);
            goingToTownTakesTheRoadsWordsAway(context);
            refusalsShowTheirMessage(context);
            foundByTypingAName(context);
            Charter charter = two.server()
                    .computeOnServer(
                            server -> Charters.charterOfOrThrow(server, real).orElseThrow());
            require(
                    charter.name().equals(CHARTER) && charter.isDirector(real),
                    "the server has the typed charter, directed by the client, got " + charter);

            aDirectorTogglesTheOutpostSharingFromTheScreen(context, two, charter);
            aPlayerJoinsAnOpenCharterWithoutTheDirector(two, mock, charter);
            aDirectorTurnsApprovalOnFromTheScreen(context, two, charter);
            anotherPlayerAppliesAndIsDenied(context, two, mock, charter);
            anotherPlayerAppliesAndIsApproved(context, two, mock, real, charter);
            aDirectorRemovesACrewMemberFromTheScreen(context, two, mock, charter);
            aDirectorLeavesAndAMemberLeaves(context, two, mock, real);
            aFormerMemberSeesTheDormantCharterAndRevivesIt(context, two, mock, real);
        }
    }

    /**
     * #2201: a hazard's first hurt on the road binds a page (ADR 0208). It is no step, so it pops nothing over the
     * first radio lines.
     */
    private static void aHazardMetPopsNothingOverTheRadio(ClientGameTestContext context) {
        require(
                context.computeOnClient(client -> {
                    Set<Identifier> before = Set.copyOf(ClientHandbook.completed());
                    Set<Identifier> met = new HashSet<>(before);
                    met.add(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "handbook/met/hazard"));
                    boolean popped = !ClientHandbook.set(met).isEmpty();
                    ClientHandbook.set(before);
                    return !popped;
                }),
                "what a player has met is not announced");
    }

    /** #2201: the welcome that sends a player down the road is dropped by the press that takes them to town. */
    private static void goingToTownTakesTheRoadsWordsAway(ClientGameTestContext context) {
        Identifier welcome = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "t01_road");
        ContractScreen shown = context.computeOnClient(client -> ClientSession.screen(client, ContractScreen.class));
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            TerminalView view = new TerminalView(
                    BlockPos.ZERO,
                    ContractTerminal.TYPE.id(),
                    Optional.of(new ContractView(true)),
                    List.of(),
                    PodChoice.NONE);
            ContractScreen screen = (ContractScreen) TerminalScreens.create(view);
            client.gui.setScreen(screen);
            screen.show(new ContractState(
                    Role.CREW,
                    "ACME",
                    List.of(),
                    0,
                    List.of(),
                    0,
                    List.of(),
                    0,
                    false,
                    false,
                    Optional.empty(),
                    ContractState.Crew.NONE));
            TransmissionOverlay.enqueue(new TransmissionPayload(welcome, "ACME", "the Director"));
        });
        context.clickScreenButton("GO TO TOWN");
        context.runOnClient(client -> client.gui.setScreen(null));
        context.waitTicks(20); // tick-wait: a queued transmission starts on the next tick
        require(
                context.computeOnClient(client -> TransmissionOverlay.transmission()
                        .filter(on -> on.id().equals(welcome))
                        .isEmpty()),
                "the road's welcome is not shown to a player who goes to town");
        context.runOnClient(client -> client.gui.setScreen(shown));
    }

    private static ContractScreen open(ClientGameTestContext context, BlockPos terminal) {
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(terminal)));
        ClientWait.screen(context, ContractScreen.class);
        return context.computeOnClient(client -> ClientSession.screen(client, ContractScreen.class));
    }

    private static void awaitState(ClientGameTestContext context, Predicate<ContractScreen> wanted) {
        ClientWait.until(
                context,
                "the contract screen in the wanted state",
                client -> client.gui.screen() instanceof ContractScreen open && wanted.test(open));
    }

    private static ContractScreen screen(ClientGameTestContext context) {
        return context.computeOnClient(client -> ClientSession.screen(client, ContractScreen.class));
    }

    /**
     * #411: a Director of a charter with a 32-character name of wide letters would have a status line wider than the screen. The name is cut
     * and ended in "..",
     * the text after it survives, and a short name is left whole. (Dots and not one ellipsis character, which the
     * terminal font may lack.)
     */
    private static void aLongCharterNameIsCutAndTheLineKeepsItsEnd(ClientGameTestContext context) {
        context.runOnClient(client -> {
            TerminalView view = new TerminalView(
                    BlockPos.ZERO, ContractTerminal.TYPE.id(), Optional.empty(), List.of(), PodChoice.NONE);
            ContractScreen screen = (ContractScreen) TerminalScreens.create(view);
            screen.init(GUI_WIDTH, GUI_HEIGHT);
            String name = "W".repeat(LONG_NAME);
            screen.show(new ContractState(
                    Role.DIRECTOR,
                    name,
                    List.of(),
                    0,
                    List.of(),
                    0,
                    List.of(),
                    7,
                    false,
                    false,
                    Optional.empty(),
                    ContractState.Crew.NONE));
            String line = screen.statusLine().getString();
            require(
                    line.startsWith("DIRECTOR OF W") && line.contains("..") && !line.contains(name),
                    "a 32-letter name is cut and ended in '..', got '" + line + "'");
            require(
                    line.contains(". APPLICATIONS WAITING: 7."),
                    "the text after the name survives the cut, got '" + line + "'");
            require(
                    CrtText.width(client.font, line) <= GUI_WIDTH - 2 * MARGIN,
                    "the cut line fits the content width, '" + line + "' is " + CrtText.width(client.font, line));
            require(screen.statusLine().getString().equals(line), "the second read of the line is the same");
            require(
                    tooltipsOverLine(screen, line).equals(List.of(List.of(name))),
                    "the cut line's tooltip is the whole name, it reads " + tooltipsOverLine(screen, line));
            // With the last member gone the crew list says a line with no name in it: nothing is cut, so no tooltip.
            screen.show(longNamed(name, List.of(new ContractState.Member(UUID.randomUUID(), "Pat"))));
            ContractShown.button(
                            screen,
                            Component.translatable("screen.deepcharter.contract.crew", 1)
                                    .getString())
                    .onPress(new KeyEvent(InputConstants.KEY_RETURN, 0, 0));
            screen.show(longNamed(name, List.of()));
            String alone = screen.statusLine().getString();
            require(!alone.contains("WW"), "the crew list of nobody names no charter, got '" + alone + "'");
            require(
                    tooltipsOverLine(screen, alone).isEmpty(),
                    "a line that cut nothing has no tooltip, it reads " + tooltipsOverLine(screen, alone));
            screen.show(new ContractState(
                    Role.CREW,
                    "ACME",
                    List.of(),
                    0,
                    List.of(),
                    0,
                    List.of(),
                    0,
                    true,
                    false,
                    Optional.empty(),
                    ContractState.Crew.NONE));
            require(
                    screen.statusLine().getString().equals("CREW OF ACME. OUTPOSTS SHARED."),
                    "a crew member is told the outposts are shared, got '"
                            + screen.statusLine().getString() + "'");
            screen.show(new ContractState(
                    Role.CREW,
                    "ACME",
                    List.of(),
                    0,
                    List.of(),
                    0,
                    List.of(),
                    0,
                    false,
                    false,
                    Optional.empty(),
                    ContractState.Crew.NONE));
            require(
                    screen.statusLine().getString().equals("CREW OF ACME. OUTPOSTS PRIVATE."),
                    "a crew member is told the outposts are private, got '"
                            + screen.statusLine().getString() + "'");
            screen.show(new ContractState(
                    Role.DIRECTOR,
                    "ACME",
                    List.of(),
                    0,
                    List.of(),
                    0,
                    List.of(),
                    7,
                    false,
                    false,
                    Optional.empty(),
                    ContractState.Crew.NONE));
            require(
                    screen.statusLine().getString().startsWith("DIRECTOR OF ACME. APPLICATIONS WAITING: 7."),
                    "a short name is left whole, got '" + screen.statusLine().getString() + "'");
        });
    }

    /**
     * #2201: at the Haul Road's head a crew member or Director is offered the way to town, clear of every other button,
     * with the most applications a Director's screen lists.
     */
    private static void theRoadHeadOffersTheWayToTownClearOfEveryButton(ClientGameTestContext context) {
        String label = "GO TO TOWN";
        List<String> applicants = Collections.nCopies(ContractTerminalTuning.DEFAULT.applicantRows(), "MockApplicant");
        for (Role role : List.of(Role.CREW, Role.DIRECTOR)) {
            context.runOnClient(client -> {
                TerminalView view = new TerminalView(
                        BlockPos.ZERO,
                        ContractTerminal.TYPE.id(),
                        Optional.of(new ContractView(true)),
                        List.of(),
                        PodChoice.NONE);
                ContractScreen screen = (ContractScreen) TerminalScreens.create(view);
                client.gui.setScreen(screen);
                screen.show(new ContractState(
                        role,
                        "ACME",
                        List.of(),
                        0,
                        List.of(),
                        0,
                        role == Role.DIRECTOR ? applicants : List.of(),
                        role == Role.DIRECTOR ? applicants.size() : 0,
                        false,
                        false,
                        Optional.empty(),
                        ContractState.Crew.NONE));
                List<AbstractWidget> widgets = Screens.getWidgets(screen);
                require(
                        widgets.stream()
                                .anyMatch(widget ->
                                        widget.getMessage().getString().equals(label)),
                        "the " + role + " screen offers the way to town");
                require(
                        role != Role.DIRECTOR
                                || widgets.stream()
                                        .anyMatch(widget ->
                                                widget.getMessage().getString().startsWith("OUTPOSTS:")),
                        "a Director at the road head keeps the outposts toggle");
                for (AbstractWidget widget : widgets) {
                    require(
                            CrtText.width(client.font, widget.getMessage().getString()) <= widget.getWidth(),
                            "'" + widget.getMessage().getString() + "' does not fit its button on the " + role
                                    + " screen");
                }
                for (int i = 0; i < widgets.size(); i++) {
                    for (int j = i + 1; j < widgets.size(); j++) {
                        AbstractWidget a = widgets.get(i);
                        AbstractWidget b = widgets.get(j);
                        require(
                                a.getRight() <= b.getX()
                                        || b.getRight() <= a.getX()
                                        || a.getBottom() <= b.getY()
                                        || b.getBottom() <= a.getY(),
                                "'" + a.getMessage().getString() + "' and '"
                                        + b.getMessage().getString() + "' overlap on the " + role + " screen");
                    }
                }
                // The smallest screen the game draws: the way to town stands clear of what a Director is told there.
                screen.init(SMALL_WIDTH, GUI_HEIGHT);
                int told = screen.statusBottom();
                AbstractWidget way = Screens.getWidgets(screen).stream()
                        .filter(widget -> widget.getMessage().getString().equals(label))
                        .findFirst()
                        .orElseThrow();
                require(way.getY() >= told, "the way to town stands on the lines under the status on " + role);
                require(
                        CrtText.width(client.font, label) <= way.getWidth(),
                        "the way to town does not fit its button at the small size on " + role);
                require(
                        role != Role.DIRECTOR
                                || screen.detailLine()
                                        .map(Component::getString)
                                        .filter("APPROVAL OFF ADMITS %d.".formatted(applicants.size())::equals)
                                        .isPresent(),
                        "a Director at the road head is told what turning approval off does, got "
                                + screen.detailLine());
            });
        }
        context.runOnClient(client -> client.gui.setScreen(null));
    }

    private static void type(ClientGameTestContext context, String name) {
        context.runOnClient(client -> ContractShown.nameField(ClientSession.screen(client, ContractScreen.class))
                .setValue(name));
    }

    private static String refusalShown(ClientGameTestContext context) {
        return context.computeOnClient(client -> ClientSession.screen(client, ContractScreen.class)
                .refusal()
                .map(message -> message.getString())
                .orElse(""));
    }

    /** An empty name is refused by the server, and the screen shows why. */
    private static void refusalsShowTheirMessage(ClientGameTestContext context) {
        type(context, "");
        context.clickScreenButton("FOUND CHARTER");
        awaitState(context, open -> open.refusal().isPresent());
        String expected =
                context.computeOnClient(client -> Component.translatable(CharterRefusal.INVALID_NAME.translationKey())
                        .getString());
        require(
                refusalShown(context).contains(expected),
                "the blank name's refusal reads '" + expected + "', the screen shows '" + refusalShown(context) + "'");
        require(
                context.computeOnClient(client -> ContractShown.hasNoCharter(screen(context))),
                "a refused founding leaves the player on no charter");
    }

    private static void foundByTypingAName(ClientGameTestContext context) {
        type(context, CHARTER);
        context.clickScreenButton("FOUND CHARTER");
        awaitState(context, open -> ContractShown.directs(open, CHARTER));
        require(
                context.computeOnClient(client -> screen(context).refusal().isEmpty()),
                "the Director screen shows no refusal");
        require(
                context.computeOnClient(client -> screen(context).statusLine().getString())
                        .contains("DIRECTOR OF " + CHARTER),
                "the status says who directs what");
    }

    /** #752: the Director's button shows the setting and flips it on the server; the crew's status line says it too. */
    private static void aDirectorTogglesTheOutpostSharingFromTheScreen(
            ClientGameTestContext context, TwoPlayerServer two, Charter charter) {
        require(
                context.computeOnClient(client -> ContractShown.hasButton(screen(context), "OUTPOSTS: PRIVATE")),
                "a new charter's Director sees the sharing button off");
        context.clickScreenButton("OUTPOSTS: PRIVATE");
        awaitState(context, open -> ContractShown.hasButton(open, "OUTPOSTS: SHARED"));
        require(outpostsShared(two, charter), "the press opens the outposts on the server");
        context.clickScreenButton("OUTPOSTS: SHARED");
        awaitState(context, open -> ContractShown.hasButton(open, "OUTPOSTS: PRIVATE"));
        require(!outpostsShared(two, charter), "the second press closes them again");
    }

    /**
     * #2197: a new charter is open, so the mock's one request makes it crew with nothing for the Director to answer.
     */
    private static void aPlayerJoinsAnOpenCharterWithoutTheDirector(TwoPlayerServer two, UUID mock, Charter charter) {
        two.server().runOnServer(server -> {
            require(Charters.signOn(server, mock, charter.id()).isEmpty(), "the mock's join should succeed");
            require(
                    Charters.charterOfOrThrow(server, mock).orElseThrow().id().equals(charter.id()),
                    "one request makes the mock crew of an open charter");
            require(
                    Charters.findOrThrow(server, charter.id())
                            .orElseThrow()
                            .applications()
                            .isEmpty(),
                    "joining an open charter files no application");
            require(Charters.leave(server, mock).isEmpty(), "the mock leaving should succeed");
        });
    }

    private static void aDirectorTurnsApprovalOnFromTheScreen(
            ClientGameTestContext context, TwoPlayerServer two, Charter charter) {
        context.clickScreenButton("APPROVAL: OFF");
        awaitState(context, open -> ContractShown.hasButton(open, "APPROVAL: ON"));
        require(
                !two.server()
                        .computeOnServer(server -> Charters.findOrThrow(server, charter.id())
                                .orElseThrow()
                                .open()),
                "the press turns approval on at the server");

        // Turning it off from the screen signs on the player waiting; then on again for the rest of the test.
        UUID mock = two.mock().player().getUUID();
        two.server().runOnServer(server -> Charters.signOn(server, mock, charter.id()));
        awaitState(context, open -> ContractShown.applicants(open).size() == 1);
        context.clickScreenButton("APPROVAL: ON");
        awaitState(
                context,
                open -> ContractShown.hasButton(open, "APPROVAL: OFF")
                        && ContractShown.applicants(open).isEmpty());
        two.server().runOnServer(server -> {
            require(
                    Charters.charterOfOrThrow(server, mock).orElseThrow().id().equals(charter.id()),
                    "turning approval off signs on the waiting player");
            require(Charters.leave(server, mock).isEmpty(), "the mock leaving should succeed");
        });
        context.clickScreenButton("APPROVAL: OFF");
        awaitState(context, open -> ContractShown.hasButton(open, "APPROVAL: ON"));
    }

    /**
     * #2213: the crew list behind the header button; one press arms a removal under the member's name and takes no
     * second press for a moment, and the second removes them. Approval is on here, so the list offers no way to turn
     * it on; with approval off it does.
     */
    private static void aDirectorRemovesACrewMemberFromTheScreen(
            ClientGameTestContext context, TwoPlayerServer two, UUID mock, Charter charter) {
        String upper = MOCK_NAME.toUpperCase(Locale.ROOT);
        context.clickScreenButton("CREW LIST (1)");
        require(
                context.computeOnClient(client -> ContractShown.hasButton(screen(context), "REMOVE " + upper)
                        && !ContractShown.hasButton(screen(context), "TURN APPROVAL ON")),
                "the crew list names the member, and with approval on offers nothing about it");

        // A plain press says it is one: on a screen that lapsed the arming while the server still holds it, it arms
        // again and removes nobody.
        context.clickScreenButton("REMOVE " + upper);
        awaitState(context, open -> ContractShown.hasButton(open, "CONFIRM REMOVE " + upper));
        age(two, charter, ContractState.CONFIRM_DELAY_TICKS);
        show(context, two, charter, false);
        context.clickScreenButton("REMOVE " + upper);
        awaitState(context, open -> ContractShown.hasButton(open, "CONFIRM REMOVE " + upper));
        require(onRoster(two, mock), "a plain press never removes");
        // A confirming press after the server's arming has run out only arms again.
        awaitState(context, open -> ContractShown.isActive(open, "CONFIRM REMOVE " + upper));
        age(two, charter, ContractState.ARM_WINDOW_TICKS + 1);
        context.clickScreenButton("CONFIRM REMOVE " + upper);
        awaitState(
                context,
                open -> ContractShown.hasButton(open, "CONFIRM REMOVE " + upper)
                        && !ContractShown.isActive(open, "CONFIRM REMOVE " + upper));
        require(onRoster(two, mock), "a confirm after the window removes nobody");
        // Back to unarmed for the keyboard's turn.
        age(two, charter, ContractState.ARM_WINDOW_TICKS + 1);
        show(context, two, charter, false);

        // By the keys alone: Enter arms, the focus stays on the row through the rebuilds, and Enter confirms.
        context.runOnClient(client -> {
            ContractScreen open = ClientSession.screen(client, ContractScreen.class);
            open.setFocused(ContractShown.button(open, "REMOVE " + upper));
        });
        context.getInput().pressKey(InputConstants.KEY_RETURN);
        awaitState(context, open -> ContractShown.hasButton(open, "CONFIRM REMOVE " + upper));
        require(
                context.computeOnClient(client -> !ContractShown.isActive(screen(context), "CONFIRM REMOVE " + upper)),
                "the second press is not taken at once");
        require(onRoster(two, mock), "one press removes nobody");
        // Back and in again while still locked: the screen keeps what it has, and the armed row takes the keys.
        context.clickScreenButton("BACK");
        context.clickScreenButton("CREW LIST (1)");
        awaitState(context, open -> ContractShown.isActive(open, "CONFIRM REMOVE " + upper));
        require(
                context.computeOnClient(client ->
                        ContractShown.focused(screen(context)).equals(Optional.of("CONFIRM REMOVE " + upper))),
                "with nothing else focused, the armed row holds the focus");
        // The Director who has moved on stays where they are through a rebuild.
        context.runOnClient(client -> {
            ContractScreen open = ClientSession.screen(client, ContractScreen.class);
            open.setFocused(ContractShown.button(open, "BACK"));
        });
        show(context, two, charter, true);
        require(
                context.computeOnClient(
                        client -> ContractShown.focused(screen(context)).equals(Optional.of("BACK"))),
                "the armed row does not pull the focus back");
        context.runOnClient(client -> {
            ContractScreen open = ClientSession.screen(client, ContractScreen.class);
            open.setFocused(ContractShown.button(open, "CONFIRM REMOVE " + upper));
        });
        // The server counts ticks and the screen milliseconds, so a slow test client must not be relied on for both.
        two.server()
                .runOnServer(server -> ContractTerminal.ageArming(
                        Charters.findOrThrow(server, charter.id())
                                .orElseThrow()
                                .director()
                                .orElseThrow(),
                        ContractState.CONFIRM_DELAY_TICKS));
        // The aged arming reaches the screen, which may have locked again on a state from a lagging server.
        show(context, two, charter, true);
        awaitState(context, open -> ContractShown.isActive(open, "CONFIRM REMOVE " + upper));
        context.getInput().pressKey(InputConstants.KEY_RETURN);
        awaitState(context, open -> !ContractShown.hasButton(open, "CONFIRM REMOVE " + upper));
        require(!onRoster(two, mock), "the second Enter removes the member");

        two.server()
                .runOnServer(server -> require(
                        Charters.setOpen(
                                        server,
                                        Charters.findOrThrow(server, charter.id())
                                                .orElseThrow()
                                                .director()
                                                .orElseThrow(),
                                        true)
                                .isEmpty(),
                        "turning approval off"));
        two.server()
                .runOnServer(server -> require(
                        Charters.signOn(server, mock, charter.id()).isEmpty(),
                        "the removed player can join an open charter"));
        awaitState(context, open -> ContractShown.hasButton(open, "TURN APPROVAL ON"));
        context.clickScreenButton("TURN APPROVAL ON");
        awaitState(context, open -> !ContractShown.hasButton(open, "TURN APPROVAL ON"));
        context.clickScreenButton("BACK");
        require(
                context.computeOnClient(client -> ContractShown.hasButton(screen(context), "APPROVAL: ON")),
                "BACK returns to the Director's screen");
    }

    private static UUID directorOf(TwoPlayerServer two, Charter charter) {
        return two.server()
                .computeOnServer(server -> Charters.findOrThrow(server, charter.id())
                        .orElseThrow()
                        .director()
                        .orElseThrow());
    }

    private static void age(TwoPlayerServer two, Charter charter, long ticks) {
        UUID director = directorOf(two, charter);
        two.server().runOnServer(server -> ContractTerminal.ageArming(director, ticks));
    }

    /**
     * Shows the screen the server's state now, as a push would; {@code armed} false leaves the arming out, as a screen
     * that has lapsed it shows.
     */
    private static void show(ClientGameTestContext context, TwoPlayerServer two, Charter charter, boolean armed) {
        UUID director = directorOf(two, charter);
        ContractState now = two.server().computeOnServer(server -> ContractTerminal.stateOf(server, director));
        ContractState shown = armed
                ? now
                : new ContractState(
                        now.role(),
                        now.charter(),
                        now.charters(),
                        now.charterCount(),
                        now.revivable(),
                        now.revivableCount(),
                        now.applicants(),
                        now.applicantCount(),
                        now.outpostsShared(),
                        now.open(),
                        now.notice(),
                        new ContractState.Crew(now.crew().members(), Optional.empty(), 0));
        context.runOnClient(
                client -> ClientSession.screen(client, ContractScreen.class).show(shown));
    }

    private static boolean onRoster(TwoPlayerServer two, UUID player) {
        return two.server()
                .computeOnServer(
                        server -> Charters.charterOfOrThrow(server, player).isPresent());
    }

    private static boolean outpostsShared(TwoPlayerServer two, Charter charter) {
        return two.server()
                .computeOnServer(server ->
                        Charters.findOrThrow(server, charter.id()).orElseThrow().outpostsShared());
    }

    private static void anotherPlayerAppliesAndIsDenied(
            ClientGameTestContext context, TwoPlayerServer two, UUID mock, Charter charter) {
        two.server().runOnServer(server -> {
            require(Charters.signOn(server, mock, charter.id()).isEmpty(), "the mock's application should succeed");
        });
        awaitState(context, open -> ContractShown.applicants(open).equals(List.of(MOCK_NAME.toUpperCase(Locale.ROOT))));
        context.clickScreenButton("DENY " + MOCK_NAME.toUpperCase(Locale.ROOT));
        awaitState(context, open -> ContractShown.applicants(open).isEmpty());
        boolean turnedDown = two.server()
                .computeOnServer(
                        server -> Charters.charterOfOrThrow(server, mock).isEmpty()
                                && Charters.findOrThrow(server, charter.id())
                                        .orElseThrow()
                                        .applications()
                                        .isEmpty());
        require(turnedDown, "a denied applicant is on no charter and has no application");
    }

    private static void anotherPlayerAppliesAndIsApproved(
            ClientGameTestContext context, TwoPlayerServer two, UUID mock, UUID real, Charter charter) {
        two.server().runOnServer(server -> Charters.signOn(server, mock, charter.id()));
        awaitState(context, open -> ContractShown.applicants(open).equals(List.of(MOCK_NAME.toUpperCase(Locale.ROOT))));
        context.clickScreenButton("APPROVE " + MOCK_NAME.toUpperCase(Locale.ROOT));
        awaitState(context, open -> ContractShown.applicants(open).isEmpty());
        Charter after = two.server()
                .computeOnServer(
                        server -> Charters.charterOfOrThrow(server, mock).orElseThrow());
        require(
                after.id().equals(charter.id()) && !after.isDirector(mock) && after.isDirector(real),
                "the mock is crew of the client's charter");
    }

    /**
     * #168: the mock, now the only Director of the charter the client left, leaves too, and the charter is dormant. The client was crew
     * of it, so it offers REVIVE for it and no APPLY; a dormant charter the client was never in offers nothing. REVIVE makes the client
     * its Director.
     */
    private static void aFormerMemberSeesTheDormantCharterAndRevivesIt(
            ClientGameTestContext context, TwoPlayerServer two, UUID mock, UUID real) {
        String strangers = "Strangers Hold";
        two.server().runOnServer(server -> {
            require(Charters.leave(server, mock).isEmpty(), "the mock Director leaving should succeed");
            require(
                    Charters.found(server, UUID.randomUUID(), strangers).isEmpty(),
                    "the stranger's charter should be founded");
            UUID founder = Charters.findByName(server, strangers)
                    .orElseThrow()
                    .director()
                    .orElseThrow();
            require(Charters.leave(server, founder).isEmpty(), "the stranger's charter should go dormant");
        });
        awaitState(context, open -> ContractShown.hasNoCharter(open) && ContractShown.offersRevive(open, CHARTER));
        require(
                context.computeOnClient(client -> {
                    ContractScreen open = ClientSession.screen(client, ContractScreen.class);
                    return !ContractShown.offersRevive(open, strangers)
                            && !ContractShown.offers(open, strangers)
                            && !ContractShown.offers(open, CHARTER);
                }),
                "a dormant charter the player was never in is not offered, and a dormant one is not offered to apply to");

        context.clickScreenButton("REVIVE: " + CHARTER.toUpperCase(Locale.ROOT));
        awaitState(context, open -> ContractShown.directs(open, CHARTER));
        boolean directs = two.server()
                .computeOnServer(server ->
                        Charters.charterOfOrThrow(server, real).orElseThrow().isDirector(real));
        require(directs, "the former member now directs the revived charter on the server");
        context.setScreen(() -> null);
    }

    /** The Director leaves, so the mock takes over; the client applies to the mock's charter, is approved, and leaves as crew. */
    private static void aDirectorLeavesAndAMemberLeaves(
            ClientGameTestContext context, TwoPlayerServer two, UUID mock, UUID real) {
        context.clickScreenButton("LEAVE CHARTER");
        awaitState(context, open -> ContractShown.hasNoCharter(open) && ContractShown.offers(open, CHARTER));

        // Founding a name that is taken is refused with its message.
        type(context, CHARTER.toUpperCase(Locale.ROOT));
        context.clickScreenButton("FOUND CHARTER");
        awaitState(context, open -> open.refusal().isPresent());
        String taken =
                context.computeOnClient(client -> Component.translatable(CharterRefusal.NAME_TAKEN.translationKey())
                        .getString());
        require(
                refusalShown(context).contains(taken),
                "a taken name's refusal reads '" + taken + "', the screen shows '" + refusalShown(context) + "'");

        context.clickScreenButton("APPLY: " + CHARTER.toUpperCase(Locale.ROOT));
        awaitState(context, open -> ContractShown.applied(open, CHARTER));
        two.server().runOnServer(server -> {
            require(Charters.approve(server, mock, real).isEmpty(), "the mock Director's approval should succeed");
        });
        awaitState(context, ContractShown::isCrew);

        context.clickScreenButton("LEAVE CHARTER");
        awaitState(context, ContractShown::hasNoCharter);
        boolean left = two.server()
                .computeOnServer(
                        server -> Charters.charterOfOrThrow(server, real).isEmpty());
        require(left, "the member left the charter on the server");

        // #2197: a charter that is open is joined with one press of its button.
        String walkIn = "Walk In Works";
        two.server().runOnServer(server -> {
            require(Charters.found(server, UUID.randomUUID(), walkIn).isEmpty(), "founding an open charter");
        });
        awaitState(context, open -> ContractShown.offersJoin(open, walkIn));
        context.clickScreenButton("JOIN: " + walkIn.toUpperCase(Locale.ROOT));
        awaitState(context, ContractShown::isCrew);
        context.clickScreenButton("LEAVE CHARTER");
        awaitState(context, ContractShown::hasNoCharter);
        theFocusStaysOnTheSecondOfTwoButtonsThatReadAlike(context, two);
    }

    /** A Director's state of the charter {@code name} with {@code members} on its crew list. */
    private static ContractState longNamed(String name, List<ContractState.Member> members) {
        return new ContractState(
                Role.DIRECTOR,
                name,
                List.of(),
                0,
                List.of(),
                0,
                List.of(),
                0,
                false,
                false,
                Optional.empty(),
                new ContractState.Crew(members, Optional.empty(), 0));
    }

    /** The tooltips {@code screen} sets with the cursor on the start of its line {@code line}. Client thread. */
    private static List<List<String>> tooltipsOverLine(ContractScreen screen, String line) {
        Box box = DrawnText.of(screen).stream()
                .filter(drawn -> drawn.text().equals(line))
                .findFirst()
                .orElseThrow(() -> new AssertionError("the screen does not draw '" + line + "'"))
                .box();
        return DrawnSprites.of(screen, box.x() + 1, box.y() + 1).tooltips();
    }

    /**
     * The tooltip the contract screen shows with the cursor on the button {@code at} finds, its wrapped lines joined.
     * A widget's tooltip shows from the frame after the one the cursor came on, so the cursor rests there a tick.
     */
    private static String tooltipOf(ClientGameTestContext context, Function<ContractScreen, Button> at) {
        int[] middle = context.computeOnClient(client -> {
            Button button = at.apply(ClientSession.screen(client, ContractScreen.class));
            return new int[] {button.getX() + button.getWidth() / 2, button.getY() + button.getHeight() / 2};
        });
        ClientCursor.moveTo(context, middle[0], middle[1]);
        context.waitTick();
        return context.computeOnClient(client ->
                DrawnSprites.of(ClientSession.screen(client, ContractScreen.class), middle[0], middle[1])
                        .tooltips()
                        .stream()
                        .map(lines -> String.join(" ", lines))
                        .collect(Collectors.joining(" ")));
    }

    /** #2213: two long charter names cut to the same label keep the keys on their own button through a rebuild. */
    private static void theFocusStaysOnTheSecondOfTwoButtonsThatReadAlike(
            ClientGameTestContext context, TwoPlayerServer two) {
        String start = "JOIN: CONSOLIDATED";
        two.server().runOnServer(server -> {
            // Longer than a column holds in either font, and alike as far as the button reads.
            for (String name : List.of("Consolidated Deep Holdings Works", "Consolidated Deep Holdings Yards")) {
                require(Charters.found(server, UUID.randomUUID(), name).isEmpty(), "founding " + name);
            }
        });
        awaitState(context, open -> ContractShown.buttonsStarting(open, start).size() == 2);
        int second = context.computeOnClient(client -> {
            ContractScreen open = ClientSession.screen(client, ContractScreen.class);
            List<Button> alike = ContractShown.buttonsStarting(open, start);
            require(
                    alike.get(0)
                            .getMessage()
                            .getString()
                            .equals(alike.get(1).getMessage().getString()),
                    "the two long names read alike once cut");
            open.setFocused(alike.get(1));
            return alike.get(1).getY();
        });
        int alikeCount = 2;
        List<String> read = new ArrayList<>();
        for (int i = 0; i < alikeCount; i++) {
            int index = i;
            read.add(tooltipOf(
                    context, open -> ContractShown.buttonsStarting(open, start).get(index)));
        }
        require(
                read.stream()
                        .sorted()
                        .toList()
                        .equals(List.of("Consolidated Deep Holdings Works", "Consolidated Deep Holdings Yards")),
                "each cut button's tooltip is its charter's whole name, they read " + read);
        require(
                tooltipOf(context, open -> ContractShown.button(open, "JOIN: WALK IN WORKS"))
                        .isEmpty(),
                "a button that shows its name whole has no tooltip");
        String later = "Yet Another Hold";
        two.server()
                .runOnServer(server ->
                        require(Charters.found(server, UUID.randomUUID(), later).isEmpty(), "founding " + later));
        awaitState(context, open -> ContractShown.offersJoin(open, later));
        require(
                context.computeOnClient(
                        client -> screen(context).getFocused() instanceof Button button && button.getY() == second),
                "the focus stays on the second of the two buttons");
    }
}
