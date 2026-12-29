package io.github.pkeppeler.deepcharter.test;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.hangar.HangarScrapScreen;
import io.github.pkeppeler.deepcharter.client.hangar.HangarScreen;
import io.github.pkeppeler.deepcharter.client.hangar.HangarWriteOffScreen;
import io.github.pkeppeler.deepcharter.client.terminal.TerminalViewScreen;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarPrices;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.hangar.HangarView;
import io.github.pkeppeler.deepcharter.hangar.LossTuning;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.PodChoice;
import io.github.pkeppeler.deepcharter.terminal.TerminalFeature;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientCursor;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.HangarConsole;
import io.github.pkeppeler.deepcharter.test.support.HangarDrawn;
import io.github.pkeppeler.deepcharter.test.support.HangarPods;
import io.github.pkeppeler.deepcharter.test.support.HangarViews;
import io.github.pkeppeler.deepcharter.test.support.RealInput;
import io.github.pkeppeler.deepcharter.test.support.RefusalScene;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Client GameTest for #222, #1595, #1681, #1627, #1944 and #2196: the hangar console shows the price of every action,
 * the state of the player's Mole, the button that takes a Mole, and the Move Parts and rescue tug rows, no two buttons
 * overlapping, inside the screen, at the GUI size of an 854 by 480 window (about 427 by 240) and at 320 by 240, the
 * smallest GUI.
 */
public class HangarClientTest implements FabricClientGameTest {
    private static final long DEBT = 48_250;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            ClientWait.until(
                    context, "the client in the world", client -> client.player != null && client.level != null);
            // Each state of the player's Mole has its own status line, which must fit as the others do.
            record Shown(HangarView.MoleState mole, String key, int arguments) {}
            for (Shown shown : new Shown[] {
                new Shown(HangarView.MoleState.NONE, "screen.deepcharter.hangar.mole.none", 0),
                new Shown(HangarView.MoleState.DUE, "screen.deepcharter.hangar.mole.due", 0),
                new Shown(HangarView.MoleState.WORKING, "screen.deepcharter.hangar.mole.working", 0),
                new Shown(HangarView.MoleState.WRECKED, "screen.deepcharter.hangar.mole.wrecked", 2)
            }) {
                TerminalView view = new TerminalView(
                        BlockPos.ZERO,
                        HangarTerminal.TYPE.id(),
                        Optional.<TerminalFeature>of(
                                HangarViews.of(shown.mole(), HangarView.PaintOffer.NO_POD, HangarView.Job.NONE)),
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
            askingKeepsTheKeysOnWriteOff(context);
            // A charter in debt, so that the account and the debt take their lines.
            singleplayer.getServer().runOnServer(server -> {
                UUID player = server.getPlayerList().getPlayers().getFirst().getUUID();
                Charters.found(server, player, "Deep Debtors");
                TestMoney.borrow(
                        server,
                        Charters.charterOfOrThrow(server, player).orElseThrow().id(),
                        DEBT);
            });
            ClientWait.until(
                    context,
                    "the charter's debt",
                    client -> ClientCharter.view()
                            .filter(charter -> charter.debt() == DEBT)
                            .isPresent());
            theWriteOffSaysItsTermsBeforeThePress(context);
            aWreckUnderLayerFiveTakesTwoFuelCans(context);
            anAwaitedPressSaysHowLongItMayCome(context);
            aPodLostAboveGroundIsSaidToBe(context);
            onlyADeepWreckAsksForAFullCan(context);
            theRestoreNamesThePriceOfTheWreckBesideTheConsole(context);
            theScrapQuestionSaysWhatEndsWithThePod(context);
            oneClickScrapsNothing(context, singleplayer.getServer());
            aRefusedPressIsReadOnTheScreen(context, singleplayer.getServer());
            context.setScreen(() -> null);
        }
    }

    /**
     * The first press rebuilds the screen: the keys stay on Write Off, now labelled as the confirm, so the second is
     * one more Enter (#2217).
     */
    private static void askingKeepsTheKeysOnWriteOff(ClientGameTestContext context) {
        HangarView.Lost mole = HangarViews.lost(Chassis.MOLE, "MOLE-0002", true);
        HangarView before = HangarViews.losing(List.of(mole), Optional.empty());
        String cost = Money.format(HangarPrices.writeOff(mole.depth()));
        context.setScreen(() -> new HangarWriteOffScreen(view(before)));
        HangarWriteOffScreen screen =
                context.computeOnClient(client -> ClientSession.screen(client, HangarWriteOffScreen.class));
        String focused = context.computeOnClient(client -> {
            String plain = Component.translatable("screen.deepcharter.hangar.write_off_for", cost)
                    .getString();
            screen.setFocused(ClientChecks.buttons(screen).stream()
                    .filter(button -> button.getMessage().getString().equals(plain))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("no " + plain + " button")));
            screen.take(view(HangarViews.asked(before, mole, HangarView.ARM_WINDOW_TICKS)));
            return screen.getFocused() instanceof Button button
                    ? button.getMessage().getString()
                    : String.valueOf(screen.getFocused());
        });
        String confirm = context.computeOnClient(
                client -> Component.translatable("screen.deepcharter.hangar.write_off_confirm", cost)
                        .getString());
        ClientChecks.require(focused.equals(confirm), "the keys should stay on '" + confirm + "', are on " + focused);
    }

    /**
     * The write-off says the pod, its depth, the debt and what is lost before the first press, whole at both sizes with
     * the longest line the console can answer with, and turning to the next pod shows that one's (#2419).
     */
    private static void theWriteOffSaysItsTermsBeforeThePress(ClientGameTestContext context) {
        HangarView.Lost mole = lost(
                Chassis.MOLE, "MOLE-0002", true, false, new HangarView.Lies(-1234, -1234, HangarViews.DEEP, false));
        HangarView.Lost badger = lost(Chassis.BADGER, "BADGER-0001", false, true, null);
        HangarView.Lost prospector =
                lost(Chassis.PROSPECTOR, "PROSPECTOR-0001", false, false, new HangarView.Lies(10, 10, 0, true));
        List<HangarView.Lost> all = List.of(mole, badger, prospector);
        String writeOff = "$" + Money.format(HangarPrices.writeOff(HangarViews.DEEP));
        String restore = "$" + Money.format(HangarPrices.restoringOwn(HangarViews.DEEP));
        String deepest = "DEEPEST IT HAS LAIN: " + HangarViews.DEEP + " M";
        String tow = "$" + Money.format(HangarPrices.tug() + HangarPrices.restoringOwn(HangarViews.DEEP));
        Map<HangarView.Lost, List<String>> says = Map.of(
                mole,
                List.of(
                        "MOLE-0002",
                        "1 OF 3",
                        writeOff,
                        deepest,
                        "PARTS, HOLD, ROCK, BRICK",
                        "COAL",
                        "A BARE MOLE",
                        "TOWING IT PART WAY DOES NOT",
                        tow,
                        "TAKE A FULL FUEL CAN"),
                badger,
                List.of(
                        "BADGER-0001",
                        "2 OF 3",
                        writeOff,
                        "ITS PARTS AND HOLD WENT WITH IT",
                        "THE ONLY WAY BACK",
                        "A BARE BADGER"),
                prospector,
                List.of("PROSPECTOR-0001", "3 OF 3", writeOff, deepest, "IT IS HOME", restore));
        // A refusal has its own field in the view, and a press that was done a notice.
        List<List<Component>> answers = List.of(
                List.of(),
                List.of(Component.translatable("deepcharter.hangar.refusal.bay_full_pod")),
                List.of(Component.translatable("deepcharter.hangar.refusal.write_off_sunk", 1_131, "12,500")),
                List.of(Component.translatable(
                        "screen.deepcharter.hangar.write_off.done_before_bay", "PROSPECTOR-0009", "PROSPECTOR-0010")));
        for (int[] size : new int[][] {{427, 240}, {320, 240}}) {
            for (List<Component> answer : answers) {
                openAnswered(
                        context,
                        () -> new HangarWriteOffScreen(view(HangarViews.losing(all, Optional.empty()))),
                        HangarViews.losing(all, Optional.empty()),
                        answer);
                HangarWriteOffScreen screen =
                        context.computeOnClient(client -> ClientSession.screen(client, HangarWriteOffScreen.class));
                context.runOnClient(client -> screen.resize(size[0], size[1]));
                for (HangarView.Lost pod : List.of(mole, badger, prospector, mole)) {
                    // A refusal is left behind when the page turns, so each pod's press is answered again.
                    context.runOnClient(client -> answer(screen, HangarViews.losing(all, Optional.empty()), answer));
                    List<String> parts = new ArrayList<>(says.get(pod));
                    // With an answer of the console over them, these give way on the smallest GUI.
                    if (answer.isEmpty()) {
                        parts.add("DEBT $" + Money.format(DEBT));
                        if (pod == mole) {
                            parts.add("X -1234, Z -1234, " + HangarViews.DEEP + " M DOWN");
                        }
                    }
                    answer.forEach(line -> parts.add(line.getString().substring(0, 20)));
                    ClientChecks.requireNone(
                            "the write-off of " + pod.serial().orElseThrow() + " at " + size[0] + " by " + size[1]
                                    + " with " + answer,
                            context.computeOnClient(client -> termsProblem(screen, parts)));
                    boolean partWay = context.computeOnClient(client -> DrawnText.of(screen).stream()
                            .anyMatch(line -> line.text().contains("PART WAY")));
                    ClientChecks.require(
                            partWay == (pod == mole),
                            "only a wreck that lies away from home speaks of a tow part of the way: "
                                    + pod.serial().orElseThrow());
                    context.clickScreenButton(">");
                }
            }
        }
    }

    /** One full can fetches a wreck off layer 5's floor, and one under it takes two ({@code RescueTugTest}). */
    private static void aWreckUnderLayerFiveTakesTwoFuelCans(ClientGameTestContext context) {
        int floor = LayerTuning.DEFAULT.seaLevel() - CampaignBands.LAYER_5.minY();
        for (int depth : new int[] {floor - 1, floor + 2}) {
            HangarView.Lost mole =
                    lost(Chassis.MOLE, "MOLE-0002", true, false, new HangarView.Lies(-1234, -1234, depth, false));
            context.setScreen(
                    () -> new HangarWriteOffScreen(view(HangarViews.losing(List.of(mole), Optional.empty()))));
            HangarWriteOffScreen screen =
                    context.computeOnClient(client -> ClientSession.screen(client, HangarWriteOffScreen.class));
            for (int[] size : new int[][] {{427, 240}, {320, 240}}) {
                context.runOnClient(client -> screen.resize(size[0], size[1]));
                String cans = depth < floor ? "TAKE A FULL FUEL CAN" : "TAKE TWO FULL FUEL CANS";
                ClientChecks.requireNone(
                        "a wreck " + depth + " m down at " + size[0],
                        context.computeOnClient(client -> termsProblem(screen, List.of(cans))));
            }
        }
    }

    /** After the first press the screen says how long the second may still come, whole at both sizes, and only then. */
    private static void anAwaitedPressSaysHowLongItMayCome(ClientGameTestContext context) {
        HangarView.Lost mole = lost(
                Chassis.MOLE, "MOLE-0002", true, false, new HangarView.Lies(-1234, -1234, HangarViews.DEEP, false));
        HangarView before = HangarViews.losing(List.of(mole), Optional.empty());
        String tow = "$" + Money.format(HangarPrices.tug() + HangarPrices.restoringOwn(mole.depth()));
        for (int[] size : new int[][] {{427, 240}, {320, 240}}) {
            for (List<Component> answer : List.of(
                    List.<Component>of(),
                    List.<Component>of(
                            Component.translatable("deepcharter.hangar.refusal.write_off_sunk", 1_131, "12,500")),
                    List.<Component>of(Component.translatable(
                            "screen.deepcharter.hangar.write_off.done_before_bay",
                            "PROSPECTOR-0009",
                            "PROSPECTOR-0010")))) {
                for (boolean asked : new boolean[] {false, true}) {
                    HangarView losses = asked ? HangarViews.asked(before, mole, HangarView.ARM_WINDOW_TICKS) : before;
                    openAnswered(context, () -> new HangarWriteOffScreen(view(losses)), losses, answer);
                    HangarWriteOffScreen screen =
                            context.computeOnClient(client -> ClientSession.screen(client, HangarWriteOffScreen.class));
                    context.runOnClient(client -> screen.resize(size[0], size[1]));
                    String where = "asked " + asked + " at " + size[0] + " by " + size[1] + " with " + answer;
                    // The tow and its price never drop out whole: the short line stands in for the long one (#2439).
                    List<String> parts = new ArrayList<>(List.of("HOME", tow));
                    if (asked) {
                        parts.addAll(List.of("PRESS CONFIRM WITHIN ", "MOLE-0002"));
                    }
                    ClientChecks.requireNone(where, context.computeOnClient(client -> termsProblem(screen, parts)));
                    boolean said = context.computeOnClient(client -> DrawnText.of(screen).stream()
                            .anyMatch(line -> line.text().contains("PRESS CONFIRM")));
                    ClientChecks.require(said == asked, where + ": it says to confirm: " + said);
                }
            }
        }
    }

    /** A pod lost above ground is said to be that, and not lost 0 m down, whether its wreck is left or not. */
    private static void aPodLostAboveGroundIsSaidToBe(ClientGameTestContext context) {
        for (boolean gone : new boolean[] {false, true}) {
            HangarView.Lost pod = new HangarView.Lost(
                    UUID.randomUUID(),
                    Chassis.PROSPECTOR,
                    Optional.of("PROSPECTOR-0001"),
                    0,
                    false,
                    gone,
                    gone ? Optional.empty() : Optional.of(new HangarView.Lies(300, 300, 0, false)));
            context.setScreen(() -> new HangarWriteOffScreen(view(HangarViews.losing(List.of(pod), Optional.empty()))));
            HangarWriteOffScreen screen =
                    context.computeOnClient(client -> ClientSession.screen(client, HangarWriteOffScreen.class));
            String terms = context.computeOnClient(client -> said(screen));
            ClientChecks.require(
                    terms.contains("X 300, Z 300, ABOVE GROUND") != gone && !terms.contains("0 M DOWN"),
                    "a wreck above ground and away from home, gone " + gone + ", reads: " + terms);
            ClientChecks.require(
                    terms.contains("LOST ABOVE GROUND")
                            && terms.contains("NO WRECK IS LEFT") == gone
                            && !terms.contains("LOST 0 M")
                            && !terms.contains("LAIN: 0 M")
                            && !terms.contains("PART WAY"),
                    "a pod lost above ground, gone " + gone + ", reads: " + terms);
        }
    }

    /** The fuel can is asked for only where the wreck lies below layer 1's floor (#2439). */
    private static void onlyADeepWreckAsksForAFullCan(ClientGameTestContext context) {
        int floor = context.computeOnClient(client -> LayerChain.topDepth(Objects.requireNonNull(client.level), 2));
        for (int depth : new int[] {floor, floor + 1}) {
            HangarView.Lost mole =
                    lost(Chassis.MOLE, "MOLE-0002", true, false, new HangarView.Lies(300, 300, depth, false));
            context.setScreen(
                    () -> new HangarWriteOffScreen(view(HangarViews.losing(List.of(mole), Optional.empty()))));
            HangarWriteOffScreen screen =
                    context.computeOnClient(client -> ClientSession.screen(client, HangarWriteOffScreen.class));
            String terms = context.computeOnClient(client -> said(screen));
            ClientChecks.require(
                    (terms.contains("TOWED HOME") || terms.contains("TOW IT HOME"))
                            && terms.contains("FULL FUEL CAN") == (depth > floor),
                    "a wreck " + depth + " m down, layer 1's floor at " + floor + " m, reads: " + terms);
        }
    }

    /** Opens {@code screen}, and then answers it as the server does: an answer finds a page that is open. */
    private static void openAnswered(
            ClientGameTestContext context,
            Supplier<? extends TerminalViewScreen> screen,
            HangarView asks,
            List<Component> answer) {
        context.setScreen(screen::get);
        context.runOnClient(client -> answer(ClientSession.screen(client, TerminalViewScreen.class), asks, answer));
    }

    private static void answer(TerminalViewScreen screen, HangarView losses, List<Component> answer) {
        boolean refused = answer.stream()
                .anyMatch(line -> line.getContents() instanceof TranslatableContents text
                        && text.getKey().contains(".refusal."));
        TerminalView view = new TerminalView(
                BlockPos.ZERO,
                HangarTerminal.TYPE.id(),
                Optional.<TerminalFeature>of(losses),
                refused ? List.of() : answer,
                PodChoice.NONE);
        screen.take(refused ? view.refusing(answer.getFirst()) : view);
    }

    private static HangarView.Lost lost(
            Chassis chassis, String serial, boolean own, boolean gone, HangarView.@Nullable Lies lies) {
        return new HangarView.Lost(
                UUID.randomUUID(),
                chassis,
                Optional.of(serial),
                HangarViews.DEEP,
                own,
                gone,
                Optional.ofNullable(lies));
    }

    private static Optional<String> termsProblem(Screen screen, List<String> parts) {
        List<Button> buttons = ClientChecks.buttons(screen);
        List<DrawnText.Drawn> drawn = DrawnText.of(screen);
        String said = String.join(" ", drawn.stream().map(DrawnText.Drawn::text).toList());
        for (String part : parts) {
            if (!said.contains(part)) {
                return Optional.of("it does not say '" + part + "': " + said);
            }
        }
        for (Button button : buttons) {
            Optional<String> problem =
                    ClientChecks.buttonLeavesScreen(screen, button).or(() -> ClientChecks.labelClipped(button));
            if (problem.isPresent()) {
                return problem;
            }
        }
        for (DrawnText.Drawn line : drawn) {
            Optional<String> problem = ClientChecks.textLeavesScreen(
                            screen, "a line", line.box().x(), line.box().y(), line.text())
                    .or(() -> ClientChecks.textUnderButton(
                            "a line", line.box().x(), line.box().y(), line.text(), buttons));
            if (problem.isPresent()) {
                return problem;
            }
        }
        return Optional.empty();
    }

    /**
     * The console's own answers, sent by the server to the open screen: no room for the bare pod, and a pod that came
     * back while the screen was open. The list is the server's again after each (#2419).
     */
    private static void aRefusedPressIsReadOnTheScreen(ClientGameTestContext context, TestServerContext server) {
        BlockPos console = standAtTheConsole(context, server);
        UUID lost = server.computeOnServer(world -> {
            PodEntity pod = TestEntities.create(PodRegistry.PROSPECTOR, world.overworld());
            // On the street before the bay's door, clear of its places.
            pod.setPos(Vec3.atBottomCenterOf(console.east(20)));
            PodComponents.register(
                    pod,
                    Charters.charterOfOrThrow(
                                    world,
                                    world.getPlayerList()
                                            .getPlayers()
                                            .getFirst()
                                            .getUUID())
                            .orElseThrow()
                            .id());
            world.overworld().addFreshEntity(pod);
            pod.damageHull(pod.maxHull());
            HangarPods.fill(world, false);
            HangarPods.fill(world, true);
            return pod.getUUID();
        });
        context.setScreen(() -> null);
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(console)));
        ClientWait.screen(context, HangarScreen.class);
        HangarScreen hangar = context.computeOnClient(client -> ClientSession.screen(client, HangarScreen.class));
        press(context, hangar, "WRITE OFF: $");
        ClientWait.screen(context, HangarWriteOffScreen.class);
        HangarWriteOffScreen first =
                context.computeOnClient(client -> ClientSession.screen(client, HangarWriteOffScreen.class));
        press(context, first, "WRITE OFF: $");
        awaitButton(context, first, "CONFIRM: $");
        context.clickScreenButton("BACK");
        ClientWait.screen(context, HangarScreen.class);
        HangarScreen left = context.computeOnClient(client -> ClientSession.screen(client, HangarScreen.class));
        press(context, left, "WRITE OFF: $");
        ClientWait.screen(context, HangarWriteOffScreen.class);
        requireUnasked(context, "WRITE OFF: $", "BACK after the first write-off press");
        HangarWriteOffScreen screen =
                context.computeOnClient(client -> ClientSession.screen(client, HangarWriteOffScreen.class));
        press(context, screen, "WRITE OFF: $");
        // tick-wait: the server ignores a second press this soon after the first, as a double click
        context.waitTicks(HangarView.CONFIRM_DELAY_TICKS + 10);
        press(context, screen, "CONFIRM: $");
        awaitSaid(context, screen, "No room in or before the bay");
        ClientChecks.require(
                context.computeOnClient(client -> button(screen, "CONFIRM: $").isPresent()),
                "the pod is still there to give up after the refusal");
        String gone = server.computeOnServer(world -> {
            PodEntity pod = Hangar.podOf(world, lost).orElseThrow();
            Wrecks.restore(pod, pod.maxHull());
            return RefusalScene.goneBeforeWriteOff(pod);
        });
        press(context, screen, "CONFIRM: $");
        awaitSaid(context, screen, gone);
        awaitSaid(context, screen, "NO WRECK OF YOURS");
    }

    /**
     * The scrap question names the pod, what drops, where the hold goes, what restoring costs instead, and what ends:
     * the next Mole's price, or that a bigger chassis is gone for good. All of it, with every part fitted, is whole at
     * both sizes, with the console's longest answer over it and while the second press may come (#2499).
     */
    private static void theScrapQuestionSaysWhatEndsWithThePod(ClientGameTestContext context) {
        List<HangarView.Part> drill = List.of(new HangarView.Part(ComponentTrack.DRILL, 2));
        String restore = "$" + Money.format(HangarPrices.restoringOwn(HangarViews.DEEP));
        String next = "$" + Money.format(HangarPrices.newMole(HangarViews.DEEP));
        String found = "$" + Money.format(HangarPrices.restoring(Chassis.PROSPECTOR));
        // Every part is named where there is room, and counted where there is not: either way it says they drop.
        String all = "AT THE WRECK";
        String gone = "WILL BE GONE FOR GOOD: THE HANGAR SELLS NO ";
        record Shown(HangarView.Scrap wreck, List<String> says) {}
        List<Shown> shown = List.of(
                new Shown(
                        HangarViews.scrap(Chassis.MOLE, true, drill, HangarView.Place.YOURS),
                        List.of("MOLE-0001", "DRILL TIER 2", "YOUR PACK", restore, "YOUR NEXT MOLE COSTS " + next)),
                new Shown(
                        HangarViews.scrap(Chassis.MOLE, true, List.of(), HangarView.Place.MEMBERS),
                        List.of("NOTHING DROPS", "YOUR PACK", restore, "PILOT'S NEXT MOLE COSTS " + next)),
                new Shown(
                        HangarViews.scrap(Chassis.PROSPECTOR, true, HangarViews.allParts(), HangarView.Place.NONE),
                        List.of("PROSPECTOR-0001 " + gone + "PROSPECTOR", "YOUR PACK", restore)),
                new Shown(
                        HangarViews.withCrewPack(
                                HangarViews.scrap(Chassis.MOLE, true, drill, HangarView.Place.MEMBERS)),
                        List.of("ITS HOLD GOES TO YOUR PACK", "A CREW PACK GOES BACK TO ITS OWNER", restore)),
                new Shown(
                        HangarViews.scrap(Chassis.PROSPECTOR, false, drill, HangarView.Place.NONE),
                        List.of("DRILL TIER 2", found, "EINSTEINIUM", gone)),
                new Shown(
                        HangarViews.scrap(Chassis.BADGER, true, HangarViews.allParts(), HangarView.Place.NONE),
                        List.of("BADGER-0001 " + gone + "BADGER", all, restore)));
        Component answer = Component.translatable("deepcharter.hangar.refusal.scrap_not_asked");
        for (int[] size : new int[][] {{854, 480}, {427, 240}, {320, 240}}) {
            for (Shown one : shown) {
                for (int ticks : new int[] {0, HangarView.ARM_WINDOW_TICKS}) {
                    for (List<Component> notices : List.of(List.<Component>of(), List.of(answer))) {
                        HangarView asks = HangarViews.scrapping(one.wreck(), ticks);
                        openAnswered(context, () -> new HangarScrapScreen(view(asks)), asks, notices);
                        HangarScrapScreen screen = context.computeOnClient(
                                client -> ClientSession.screen(client, HangarScrapScreen.class));
                        context.runOnClient(client -> screen.resize(size[0], size[1]));
                        List<String> parts = new ArrayList<>(one.says());
                        if (ticks > 0) {
                            parts.add("PRESS CONFIRM WITHIN ");
                        }
                        // The loss is read first. A Mole, which can be bought again, is never said to be gone.
                        boolean mole = one.wreck().restore().chassis().equals(Chassis.MOLE);
                        String words = context.computeOnClient(client -> said(screen));
                        ClientChecks.require(
                                mole
                                        ? !words.contains("GONE FOR GOOD")
                                        : words.indexOf("GONE FOR GOOD") < words.indexOf("PAYS NO MONEY"),
                                "the loss of " + one.wreck().restore() + " reads: " + words);
                        ClientChecks.requireNone(
                                "the scrap of " + one.wreck().restore() + " at " + size[0] + " by " + size[1]
                                        + ", asked " + (ticks > 0) + ", with " + notices,
                                context.computeOnClient(client -> termsProblem(screen, parts)));
                    }
                }
            }
        }
        // With nothing to scrap, the screen says why and offers no press but the way back.
        context.setScreen(() -> new HangarScrapScreen(view(HangarViews.scrapping(HangarView.Scrapping.NOTHING))));
        HangarScrapScreen none =
                context.computeOnClient(client -> ClientSession.screen(client, HangarScrapScreen.class));
        String said = context.computeOnClient(client -> said(none));
        ClientChecks.require(
                said.contains("NO WRECK") && onlyBack(context, none),
                "with no wreck the question should say why and only lead back: " + said);
        // With an answer of the console over it, that is the one reason said.
        HangarView nothing = HangarViews.scrapping(HangarView.Scrapping.NOTHING);
        openAnswered(
                context,
                () -> new HangarScrapScreen(view(nothing)),
                nothing,
                List.of(Component.translatable("deepcharter.hangar.refusal.scrap_restored")));
        HangarScrapScreen refused =
                context.computeOnClient(client -> ClientSession.screen(client, HangarScrapScreen.class));
        String answered = context.computeOnClient(client -> said(refused));
        ClientChecks.require(
                answered.contains("has been restored") && !answered.contains("NO WRECK") && onlyBack(context, refused),
                "a refused question should give one reason and lead back: " + answered);
    }

    private static boolean onlyBack(ClientGameTestContext context, Screen screen) {
        return context.computeOnClient(client -> ClientChecks.buttons(screen).stream()
                .map(button -> button.getMessage().getString())
                .toList()
                .equals(List.of("BACK")));
    }

    /**
     * SCRAP destroys a pod, so the first click only opens the question: the wreck stands after it, after CANCEL, after
     * Escape and after the question's own first press, and goes with the confirm (#2499).
     */
    private static void oneClickScrapsNothing(ClientGameTestContext context, TestServerContext server) {
        BlockPos console = standAtTheConsole(context, server);
        UUID wreck = server.computeOnServer(world -> {
            PodEntity pod = TestEntities.create(PodRegistry.PROSPECTOR, world.overworld());
            pod.setPos(Vec3.atBottomCenterOf(console.east(6)));
            PodComponents.register(
                    pod,
                    Charters.charterOfOrThrow(
                                    world,
                                    world.getPlayerList()
                                            .getPlayers()
                                            .getFirst()
                                            .getUUID())
                            .orElseThrow()
                            .id());
            world.overworld().addFreshEntity(pod);
            pod.damageHull(pod.maxHull());
            return pod.getUUID();
        });
        String serial = server.computeOnServer(
                world -> PodComponents.registration(Hangar.podOf(world, wreck).orElseThrow())
                        .orElseThrow()
                        .serial());
        context.setScreen(() -> null);
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(console)));
        ClientWait.screen(context, HangarScreen.class);
        openScrap(context);
        // tick-wait: a press that scraps has reached the server and come back by now
        context.waitTicks(HangarView.CONFIRM_DELAY_TICKS);
        requireStands(server, wreck, "one click on SCRAP took the wreck apart without asking");
        context.clickScreenButton("CANCEL");
        ClientWait.screen(context, HangarScreen.class);
        openScrap(context);
        RealInput.key(context, InputConstants.KEY_ESCAPE, 0);
        ClientWait.screen(context, HangarScreen.class);
        HangarScrapScreen question = openScrap(context);
        press(context, question, "SCRAP " + serial);
        awaitButton(context, question, "CONFIRM: SCRAP " + serial);
        requireStands(server, wreck, "the question's first press took the wreck apart");
        context.clickScreenButton("CANCEL");
        ClientWait.screen(context, HangarScreen.class);
        HangarScrapScreen again = openScrap(context);
        requireUnasked(context, "SCRAP " + serial, "CANCEL after the first press");
        press(context, again, "SCRAP " + serial);
        awaitButton(context, again, "CONFIRM: SCRAP " + serial);
        RealInput.key(context, InputConstants.KEY_ESCAPE, 0);
        ClientWait.screen(context, HangarScreen.class);
        HangarScrapScreen last = openScrap(context);
        requireUnasked(context, "SCRAP " + serial, "Escape after the first press");
        leftQuestionDoesNotComeBack(context, console, last, "SCRAP " + serial);
        HangarScrapScreen fresh = openScrap(context);
        press(context, fresh, "SCRAP " + serial);
        // tick-wait: the server ignores a second press this soon after the first, as a double click
        context.waitTicks(HangarView.CONFIRM_DELAY_TICKS + 10);
        // A double click confirms once: the second would be refused, beside the news of the first (#2431).
        awaitButton(context, fresh, "CONFIRM: SCRAP " + serial);
        double[] at = context.computeOnClient(client -> {
            Button confirm = button(fresh, "CONFIRM: SCRAP " + serial).orElseThrow();
            return new double[] {confirm.getX() + confirm.getWidth() / 2.0, confirm.getY() + confirm.getHeight() / 2.0};
        });
        ClientCursor.moveTo(context, at[0], at[1]);
        context.runOnClient(client -> {
            for (int action : new int[] {
                InputConstants.PRESS, InputConstants.RELEASE, InputConstants.PRESS, InputConstants.RELEASE
            }) {
                client.mouseHandler.onButton(
                        client.getWindow().handle(), new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0), action);
            }
        });
        awaitSaid(context, fresh, serial + " scrapped");
        ClientChecks.require(
                context.computeOnClient(client -> button(fresh, "BACK").isPresent()
                        && button(fresh, "CANCEL").isEmpty()
                        && !said(fresh).contains("WRITE YOURS OFF")),
                "after a scrap there is nothing to cancel or to write off: "
                        + context.computeOnClient(client -> said(fresh)));
        // tick-wait: a second press would have been answered by now
        context.waitTicks(20);
        ClientChecks.require(
                context.computeOnClient(client -> fresh.refusal().isEmpty()), "a scrap that was done refuses nothing");
        ClientChecks.require(
                server.computeOnServer(world -> Hangar.podOf(world, wreck).isEmpty()),
                "the confirmed scrap should have taken the wreck");
        context.clickScreenButton("BACK");
        ClientWait.screen(context, HangarScreen.class);
        openScrap(context);
        ClientChecks.require(
                context.computeOnClient(client ->
                        !said(Objects.requireNonNull(client.gui.screen())).contains(serial + " scrapped")),
                "a question just opened should not carry the last scrap's line");
        context.setScreen(() -> null);
    }

    private static void awaitButton(ClientGameTestContext context, Screen screen, String label) {
        ClientWait.until(
                context, "the button " + label, client -> button(screen, label).isPresent(), client -> said(screen));
    }

    /** A question just opened offers the first press, whatever was asked before it was left. */
    private static void requireUnasked(ClientGameTestContext context, String first, String after) {
        List<String> labels = context.computeOnClient(
                client -> ClientChecks.buttons(Objects.requireNonNull(client.gui.screen())).stream()
                        .map(button -> button.getMessage().getString())
                        .toList());
        ClientChecks.require(
                labels.stream().anyMatch(label -> label.startsWith(first))
                        && labels.stream().noneMatch(label -> label.startsWith("CONFIRM")),
                after + " should leave nothing asked, the buttons are " + labels);
    }

    /**
     * Leaving a question after its first press takes the press back without an answer, so with both pages closed before
     * the server has read it, no page comes back over the game. The console's page is open again afterwards.
     */
    private static void leftQuestionDoesNotComeBack(
            ClientGameTestContext context, BlockPos console, HangarScrapScreen question, String first) {
        press(context, question, first);
        awaitButton(context, question, "CONFIRM: " + first);
        context.runOnClient(client -> {
            question.onClose();
            Objects.requireNonNull(client.gui.screen(), "leaving a question shows the console")
                    .onClose();
        });
        // tick-wait: an answer to the press taken back would have arrived by now
        context.waitTicks(20);
        String open = context.computeOnClient(client -> String.valueOf(client.gui.screen()));
        ClientChecks.require(open.equals("null"), "no page should be open after both were closed, " + open + " is");
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(console)));
        ClientWait.screen(context, HangarScreen.class);
    }

    private static HangarScrapScreen openScrap(ClientGameTestContext context) {
        HangarScreen hangar = context.computeOnClient(client -> ClientSession.screen(client, HangarScreen.class));
        press(context, hangar, "SCRAP WRECK");
        ClientWait.screen(context, HangarScrapScreen.class);
        return context.computeOnClient(client -> ClientSession.screen(client, HangarScrapScreen.class));
    }

    private static void requireStands(TestServerContext server, UUID wreck, String what) {
        ClientChecks.require(
                server.computeOnServer(world -> Hangar.podOf(world, wreck).isPresent()), what);
    }

    /** Powers the town and stands the player beside the hangar console, unhurt; where the console is. */
    private static BlockPos standAtTheConsole(ClientGameTestContext context, TestServerContext server) {
        BlockPos console = server.computeOnServer(world -> {
            TownPowers.switchOn(world);
            BlockPos at =
                    HangarConsole.find(world).orElseThrow(() -> new AssertionError("the colony has no hangar console"));
            ServerPlayer player = world.getPlayerList().getPlayers().getFirst();
            player.setPermanentlyInvulnerable(true);
            Vec3 before = Vec3.atBottomCenterOf(at.west(2));
            player.teleportTo(world.overworld(), before.x, before.y, before.z, Set.of(), 0f, 0f, true);
            return at;
        });
        ClientWait.arrived(context, server);
        return console;
    }

    private static Optional<Button> button(Screen screen, String label) {
        return ClientChecks.buttons(screen).stream()
                .filter(button ->
                        button.active && button.getMessage().getString().startsWith(label))
                .findFirst();
    }

    private static void press(ClientGameTestContext context, Screen screen, String label) {
        ClientWait.until(
                context,
                "the button " + label,
                client -> button(screen, label).isPresent(),
                client -> ClientChecks.buttons(screen).stream()
                        .map(button -> button.getMessage().getString())
                        .toList()
                        .toString());
        String whole = context.computeOnClient(
                client -> button(screen, label).orElseThrow().getMessage().getString());
        context.clickScreenButton(whole);
    }

    private static void awaitSaid(ClientGameTestContext context, Screen screen, String line) {
        ClientWait.until(
                context,
                "the screen to say '" + line + "'",
                client -> said(screen).contains(line),
                client -> said(screen));
    }

    private static String said(Screen screen) {
        return String.join(
                " ", DrawnText.of(screen).stream().map(DrawnText.Drawn::text).toList());
    }

    /** The price on the console's Restore is the one of the wreck beside it: the crew's own by its depth. */
    private static void theRestoreNamesThePriceOfTheWreckBesideTheConsole(ClientGameTestContext context) {
        for (HangarView.Restore wreck : List.of(
                new HangarView.Restore(UUID.randomUUID(), Chassis.PROSPECTOR, Optional.empty(), false, 500),
                new HangarView.Restore(
                        UUID.randomUUID(), Chassis.PROSPECTOR, Optional.of("PROSPECTOR-0004"), true, 700),
                new HangarView.Restore(
                        UUID.randomUUID(), Chassis.BADGER, Optional.of("BADGER-0002"), true, HangarViews.DEEP))) {
            context.setScreen(() -> new HangarScreen(view(HangarViews.losing(List.of(), Optional.of(wreck)))));
            long price = wreck.own()
                    ? LossTuning.DEFAULT.restoredAt(wreck.depth())
                    : HangarTuning.DEFAULT.restoreCost(wreck.chassis()).money();
            String label = "RESTORE: $" + Money.format(price);
            ClientChecks.require(
                    context.computeOnClient(
                            client -> ClientChecks.buttons(ClientSession.screen(client, HangarScreen.class)).stream()
                                    .anyMatch(button ->
                                            button.getMessage().getString().equals(label))),
                    "no '" + label + "' for " + wreck);
        }
    }

    private static TerminalView view(HangarView hangar) {
        return new TerminalView(
                BlockPos.ZERO,
                HangarTerminal.TYPE.id(),
                Optional.<TerminalFeature>of(hangar),
                List.of(),
                PodChoice.NONE);
    }

    /**
     * Every button and price or Mole status line lies inside the screen, a button holds its whole label, no price line
     * is under a button, and the prices are the hangar's: the crew's own by depth (#2419), a Prospector for money and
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
        // A wreck's own line gives the prices of bringing it home, and the price list gives way to it.
        boolean wreck = moleKey.endsWith(".wrecked");
        if (priceLines.isEmpty() && !wreck) {
            return Optional.of("the screen shows no restore prices");
        }
        String prices =
                String.join(" ", priceLines.stream().map(DrawnText.Drawn::text).toList());
        String own = "FROM $" + Money.format(HangarPrices.restoringOwn(0));
        HangarTuning.RestoreCost prospector = HangarTuning.DEFAULT.restoreCost(Chassis.PROSPECTOR);
        String einsteinium = OreRegistry.stack(OreType.EINSTEINIUM)
                .getHoverName()
                .getString()
                .toUpperCase(Locale.ROOT);
        String cicatrium =
                OreRegistry.stack(OreType.CICATRIUM).getHoverName().getString().toUpperCase(Locale.ROOT);
        if (!wreck
                && (!prices.contains(own)
                        || !prices.contains("PROSPECTOR $" + Money.format(prospector.money()))
                        || !prices.contains(einsteinium)
                        || prices.contains(cicatrium))) {
            return Optional.of("the restore prices read '" + prices + "', not your own " + own
                    + " and a Prospector for $" + Money.format(prospector.money()) + " and " + einsteinium);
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
