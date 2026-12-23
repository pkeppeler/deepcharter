package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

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
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ContractShown;
import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import io.github.pkeppeler.deepcharter.transmission.TransmissionPayload;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.gui.components.AbstractWidget;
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
                    Role.CREW, "ACME", List.of(), 0, List.of(), 0, List.of(), 0, false, false, Optional.empty()));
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
     * and ended in "...", the text after it survives, and a short name is left whole. ("..." and not one ellipsis character, which the terminal font may lack.)
     */
    private static void aLongCharterNameIsCutAndTheLineKeepsItsEnd(ClientGameTestContext context) {
        context.runOnClient(client -> {
            TerminalView view = new TerminalView(
                    BlockPos.ZERO, ContractTerminal.TYPE.id(), Optional.empty(), List.of(), PodChoice.NONE);
            ContractScreen screen = (ContractScreen) TerminalScreens.create(view);
            screen.init(GUI_WIDTH, GUI_HEIGHT);
            String name = "W".repeat(LONG_NAME);
            screen.show(new ContractState(
                    Role.DIRECTOR, name, List.of(), 0, List.of(), 0, List.of(), 7, false, false, Optional.empty()));
            String line = screen.statusLine().getString();
            require(
                    line.startsWith("DIRECTOR OF W") && line.contains("...") && !line.contains(name),
                    "a 32-letter name is cut and ended in '...', got '" + line + "'");
            require(
                    line.contains(". APPLICATIONS WAITING: 7."),
                    "the text after the name survives the cut, got '" + line + "'");
            require(
                    CrtText.width(client.font, line) <= GUI_WIDTH - 2 * MARGIN,
                    "the cut line fits the content width, '" + line + "' is " + CrtText.width(client.font, line));
            require(screen.statusLine().getString().equals(line), "the second read of the line is the same");
            screen.show(new ContractState(
                    Role.CREW, "ACME", List.of(), 0, List.of(), 0, List.of(), 0, true, false, Optional.empty()));
            require(
                    screen.statusLine().getString().equals("CREW OF ACME. OUTPOSTS SHARED."),
                    "a crew member is told the outposts are shared, got '"
                            + screen.statusLine().getString() + "'");
            screen.show(new ContractState(
                    Role.CREW, "ACME", List.of(), 0, List.of(), 0, List.of(), 0, false, false, Optional.empty()));
            require(
                    screen.statusLine().getString().equals("CREW OF ACME. OUTPOSTS PRIVATE."),
                    "a crew member is told the outposts are private, got '"
                            + screen.statusLine().getString() + "'");
            screen.show(new ContractState(
                    Role.DIRECTOR, "ACME", List.of(), 0, List.of(), 0, List.of(), 7, false, false, Optional.empty()));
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
                        Optional.empty()));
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
                                                widget.getMessage().getString().startsWith("SHARE OUTPOSTS")),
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
                                        .filter("APPROVAL OFF SIGNS %d ON.".formatted(applicants.size())::equals)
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
                context.computeOnClient(client -> ContractShown.hasButton(screen(context), "SHARE OUTPOSTS: OFF")),
                "a new charter's Director sees the sharing button off");
        context.clickScreenButton("SHARE OUTPOSTS: OFF");
        awaitState(context, open -> ContractShown.hasButton(open, "SHARE OUTPOSTS: ON"));
        require(outpostsShared(two, charter), "the press opens the outposts on the server");
        context.clickScreenButton("SHARE OUTPOSTS: ON");
        awaitState(context, open -> ContractShown.hasButton(open, "SHARE OUTPOSTS: OFF"));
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
    }
}
