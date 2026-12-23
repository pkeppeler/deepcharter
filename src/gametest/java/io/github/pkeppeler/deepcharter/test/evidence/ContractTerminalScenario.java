package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.charter.terminal.ContractTerminal;
import io.github.pkeppeler.deepcharter.client.charter.terminal.ContractScreen;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ContractShown;
import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;

/**
 * Evidence scenario "m2-contract-terminal" for #72 and #2197: on a dedicated server two charters stand, one open and
 * one asking for approval. The client applies to the closed one, withdraws, and joins the open one with one press.
 * They then leave, found a charter of their own, turn approval on, and approve the other player out of five waiting.
 * Stills of the list with both kinds of charter, the pending application, the client as crew, the new Director's
 * screen, the five applications, the approval, the crew list (#2213) with one, five and more members than fit, the
 * armed removal, the same at 320 wide, and the line a removed player reads.
 */
public class ContractTerminalScenario extends EvidenceScenario {
    private static final String OTHERS = "Riggs and Sons";
    private static final String CHARTER = "Deep Diggers";
    private static final String CLOSED = "Closed Shop";
    private static final List<String> HOPEFULS = List.of("Ada", "Brennan", "Colm", "Dario");
    private static final String MOCK_NAME = "MockPilot";
    private static final int TICKS_PER_FRAME = 3;
    private static final int TYPING_FRAMES = 30;
    private static final int HOLD_FRAMES = 8;
    private static final List<String> LATE_HIRES =
            List.of("WWWWWWWWWWWWWWWW", "Esme", "Farid", "Greta", "Hollis", "Ines");
    private static final String LONG_CHARTER = "Consolidated Deep Workings Union";
    /** A window and GUI scale that make the narrowest GUI the game draws: 320 x 240. */
    private static final int NARROW_WINDOW_WIDTH = 640;

    private static final int NARROW_WINDOW_HEIGHT = 480;
    private static final int NARROW_GUI_SCALE = 2;

    @Override
    protected String name() {
        return "m2-contract-terminal";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TwoPlayerServer two = TwoPlayerServer.start(context)) {
            UUID mock = two.mock().player().getUUID();
            BlockPos terminal = two.server().computeOnServer(server -> {
                ServerPlayer real = server.getPlayerList().getPlayers().stream()
                        .filter(player -> !player.getUUID().equals(mock))
                        .findFirst()
                        .orElseThrow();
                BlockPos at = real.blockPosition().relative(Direction.EAST, 2);
                real.level().setBlock(at, ContractTerminal.TYPE.block().defaultBlockState(), 3);
                return at;
            });

            two.server().runOnServer(server -> {
                Charters.found(server, mock, OTHERS);
                UUID stranger = UUID.randomUUID();
                Charters.found(server, stranger, CLOSED);
                Charters.setOpen(server, stranger, false);
            });
            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(terminal)));
            ClientWait.screen(context, ContractScreen.class);
            awaitState(context, open -> ContractShown.offersJoin(open, OTHERS));
            ContractScreen screen =
                    context.computeOnClient(client -> ClientSession.screen(client, ContractScreen.class));
            for (int i = 0; i < TYPING_FRAMES && !screen.typewriter().done(); i++) {
                context.waitTicks(TICKS_PER_FRAME);
                clearToastsAndFrame(context);
            }
            settled(context, "contract-no-charter");

            context.clickScreenButton("APPLY: " + CLOSED.toUpperCase(Locale.ROOT));
            awaitState(context, open -> ContractShown.applied(open, CLOSED));
            settled(context, "contract-pending");
            context.clickScreenButton("WITHDRAW");
            awaitState(context, ContractShown::hasNoCharter);

            context.clickScreenButton("JOIN: " + OTHERS.toUpperCase(Locale.ROOT));
            awaitState(context, ContractShown::isCrew);
            settled(context, "contract-joined");

            context.clickScreenButton("LEAVE CHARTER");
            awaitState(context, ContractShown::hasNoCharter);
            two.server().runOnServer(server -> {
                Charters.leave(server, mock);
            });
            for (int length = 1; length <= CHARTER.length(); length++) {
                String typed = CHARTER.substring(0, length);
                context.runOnClient(
                        client -> ContractShown.nameField(ClientSession.screen(client, ContractScreen.class))
                                .setValue(typed));
                context.waitTicks(TICKS_PER_FRAME);
                clearToastsAndFrame(context);
            }
            hold(context);
            context.clickScreenButton("FOUND CHARTER");
            awaitState(context, open -> ContractShown.directs(open, CHARTER));
            settled(context, "contract-director-open");

            context.clickScreenButton("APPROVAL: OFF");
            awaitState(context, open -> ContractShown.hasButton(open, "APPROVAL: ON"));
            hold(context);
            two.server().runOnServer(server -> {
                CharterId own =
                        Charters.findByName(server, CHARTER).orElseThrow().id();
                Charters.signOn(server, mock, own);
                for (String hopeful : HOPEFULS) {
                    UUID id = UUID.randomUUID();
                    server.services().nameToIdCache().add(new NameAndId(id, hopeful));
                    Charters.signOn(server, id, own);
                }
            });
            awaitState(
                    context,
                    open -> ContractShown.applicants(open).contains(MOCK_NAME.toUpperCase(Locale.ROOT))
                            && ContractShown.applicants(open).size() == 4);
            settled(context, "contract-application");

            context.clickScreenButton("APPROVE " + MOCK_NAME.toUpperCase(Locale.ROOT));
            awaitState(context, open -> !ContractShown.applicants(open).contains(MOCK_NAME.toUpperCase(Locale.ROOT)));
            settled(context, "contract-approved");

            crewList(context, two);
            context.setScreen(() -> null);
            beingRemoved(context, two, mock);
        }
    }

    /**
     * #2213: the Director's crew list with one member, five, and more than fit with the longest names, the armed
     * removal, and the list and the Director's screen at the narrowest GUI.
     */
    private void crewList(ClientGameTestContext context, TwoPlayerServer two) {
        context.clickScreenButton("CREW LIST (1)");
        settled(context, "contract-crew-one");
        two.server().runOnServer(server -> {
            UUID director = director(server, CHARTER);
            for (UUID hopeful :
                    Charters.findByName(server, CHARTER).orElseThrow().applications()) {
                Charters.approve(server, director, hopeful);
            }
        });
        awaitState(context, open -> ContractShown.hasButton(open, "REMOVE DARIO"));
        settled(context, "contract-crew-five");

        two.server().runOnServer(server -> {
            Charters.setOpen(server, director(server, CHARTER), true);
            CharterId own = Charters.findByName(server, CHARTER).orElseThrow().id();
            for (String late : LATE_HIRES) {
                Charters.signOn(server, known(server, late), own);
            }
        });
        awaitState(context, open -> ContractShown.hasButton(open, "TURN APPROVAL ON"));
        settled(context, "contract-crew-many");
        context.clickScreenButton("REMOVE " + MOCK_NAME.toUpperCase(Locale.ROOT));
        awaitState(
                context, open -> ContractShown.hasButton(open, "CONFIRM REMOVE " + MOCK_NAME.toUpperCase(Locale.ROOT)));
        settled(context, "contract-crew-confirm");

        int width = context.computeOnClient(client -> client.getWindow().getWidth());
        int height = context.computeOnClient(client -> client.getWindow().getHeight());
        int scale = context.computeOnClient(client -> client.getWindow().getGuiScale());
        context.getInput().resizeWindow(NARROW_WINDOW_WIDTH, NARROW_WINDOW_HEIGHT);
        context.runOnClient(client -> client.getWindow().setGuiScale(NARROW_GUI_SCALE));
        context.runOnClient(client -> ClientSession.screen(client, ContractScreen.class)
                .resize(
                        client.getWindow().getGuiScaledWidth(),
                        client.getWindow().getGuiScaledHeight()));
        narrowStill(context, "contract-crew-many-narrow");
        context.clickScreenButton("BACK");
        narrowStill(context, "contract-director-narrow");
        context.getInput().resizeWindow(width, height);
        context.runOnClient(client -> client.getWindow().setGuiScale(scale));
        context.waitTicks(TICKS_PER_FRAME);
    }

    /** A still at the narrow window, outside the recording, whose frames are all the default size. */
    private static void narrowStill(ClientGameTestContext context, String name) {
        context.waitTicks(TICKS_PER_FRAME * HOLD_FRAMES);
        clearToasts(context);
        context.takeScreenshot(name);
    }

    /** The removed player's own view: the one line in chat, with the longest charter name. */
    private void beingRemoved(ClientGameTestContext context, TwoPlayerServer two, UUID mock) {
        two.server().runOnServer(server -> {
            UUID real = server.getPlayerList().getPlayers().stream()
                    .map(ServerPlayer::getUUID)
                    .filter(uuid -> !uuid.equals(mock))
                    .findFirst()
                    .orElseThrow();
            Charters.leave(server, real);
            UUID boss = known(server, "BossWithLongName");
            Charters.found(server, boss, LONG_CHARTER);
            Charters.signOn(
                    server,
                    real,
                    Charters.findByName(server, LONG_CHARTER).orElseThrow().id());
            Charters.remove(server, boss, real);
        });
        context.waitTicks(TICKS_PER_FRAME * 4);
        clearToasts(context);
        screenshot(context, "contract-removed-line");
    }

    private static UUID director(MinecraftServer server, String charter) {
        return Charters.findByName(server, charter).orElseThrow().director().orElseThrow();
    }

    /** A player who is not online, whom the server knows by {@code name}. */
    private static UUID known(MinecraftServer server, String name) {
        UUID id = UUID.randomUUID();
        server.services().nameToIdCache().add(new NameAndId(id, name));
        return id;
    }

    private void settled(ClientGameTestContext context, String name) {
        hold(context);
        clearToasts(context);
        screenshot(context, name);
    }

    private static void awaitState(ClientGameTestContext context, Predicate<ContractScreen> wanted) {
        ClientWait.until(
                context,
                "the contract screen in the wanted state",
                client -> client.gui.screen() instanceof ContractScreen open && wanted.test(open));
    }

    /** The dedicated server's join toasts ("chat messages can't be verified") would cover the screen. */
    private static void clearToasts(ClientGameTestContext context) {
        context.runOnClient(client -> client.gui.toastManager().clear());
    }

    private void clearToastsAndFrame(ClientGameTestContext context) {
        clearToasts(context);
        frame(context);
    }

    private void hold(ClientGameTestContext context) {
        for (int i = 0; i < HOLD_FRAMES; i++) {
            context.waitTicks(TICKS_PER_FRAME);
            clearToastsAndFrame(context);
        }
    }
}
