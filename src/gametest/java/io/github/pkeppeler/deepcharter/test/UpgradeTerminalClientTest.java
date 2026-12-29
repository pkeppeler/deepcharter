package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.RecipeConsoleScreen;
import io.github.pkeppeler.deepcharter.client.ui.CrtButton;
import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeScreen;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.scanner.ScannerRegistry;
import io.github.pkeppeler.deepcharter.terminal.TerminalBlock;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import io.github.pkeppeler.deepcharter.test.support.UpgradeShown;
import io.github.pkeppeler.deepcharter.test.support.UseEntity;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;

/**
 * Client GameTest for #73 and #1440: the upgrade screen says what a track does, what is fitted and what the next tier
 * gains, and a row for each tier above the one fitted: tier 1 for sale over a stock part, tier 2 locked until it is
 * bought (#1610, #2195); a tier above the Mole's cap naming the chassis that takes it (#1672); a purchase trading in
 * the part it replaces, which is used up (#1661). A pod with no scanner opens on the scanner. A part the charter cannot
 * pay for is dead and says what it lacks. A find set's track has a line that opens its unit's catalogue page.
 */
public class UpgradeTerminalClientTest implements FabricClientGameTest {
    private static final long ACCOUNT = 30_000;

    /** The terminal, and the id of the pod parked beside it. */
    public record Scene(BlockPos terminal, UUID pod) {}

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            Scene scene = singleplayer.getServer().computeOnServer(UpgradeTerminalClientTest::setUp);
            ClientWait.until(
                    context,
                    "the account at its starting balance",
                    client -> ClientCharter.view()
                            .map(charter -> charter.balance() == ACCOUNT)
                            .orElse(false),
                    client -> "charter " + ClientCharter.view());

            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(scene.terminal())));
            ClientWait.screen(context, UpgradeScreen.class);
            UpgradeScreen screen = context.computeOnClient(client -> ClientSession.screen(client, UpgradeScreen.class));
            require(
                    screen.upgrade().orElseThrow().pod().orElseThrow().cap() == 2,
                    "the screen shows the Mole's cap of 2");
            ClientWait.until(
                    context,
                    "the upgrade screen finished typing",
                    client -> screen.typewriter().done(),
                    client -> "typewriter text '" + screen.typewriter().text() + "'");
            require(
                    labels(context, screen).contains("DRILL  T0")
                            && labels(context, screen).contains("FUEL TANK  T0"),
                    "every track is listed with its installed tier, got " + labels(context, screen));
            require(
                    UpgradeShown.isChosen(screen, ComponentTrack.SCANNER),
                    "a pod with no scanner opens on the scanner track");

            context.clickScreenButton("HULL  T0");
            ClientWait.until(
                    context, "the hull track lit", client -> UpgradeShown.isChosen(screen, ComponentTrack.HULL));
            // #2195: tier 1 is for sale over the stock part; #1610: tier 2 waits for it; #1672: tier 3 names the
            // chassis that takes it, and the tiers past it are no rows.
            List<String> hull = labels(context, screen);
            require(
                    hull.contains("BUY TIER 1  $500")
                            && hull.contains("TIER 2  $1,000  NEEDS TIER 1 FIRST")
                            && hull.contains("TIER 3  $3,950  NEEDS A PROSPECTOR")
                            && hull.stream().noneMatch(label -> label.startsWith("TIER 4")),
                    "a bare hull sells tier 1, shows tier 2 locked and tier 3 for a Prospector, got " + hull);
            require(
                    button(context, screen, "BUY TIER 1  $500").active
                            && !button(context, screen, "TIER 2  $1,000  NEEDS TIER 1 FIRST").active
                            && !button(context, screen, "TIER 3  $3,950  NEEDS A PROSPECTOR").active,
                    "tier 1 alone can be bought");
            requireDrawn(context, screen, "FITTED  STOCK PART");
            require(
                    button(context, screen, "BUY TIER 1  $500")
                            .about()
                            .map(line -> line.getString().equals("SURVIVES HARDER HITS AND LANDINGS"))
                            .orElse(false),
                    "the tier row says what the hull does in its tip");

            // The tier 1 hull and engine go in, as a purchase would; the screen reopens on the new view.
            singleplayer.getServer().runOnServer(server2 -> {
                PodEntity pod = pod(server2, scene);
                CharterId charter =
                        PodComponents.registration(pod).orElseThrow().owner();
                for (ComponentTrack track : List.of(ComponentTrack.HULL, ComponentTrack.ENGINE)) {
                    PodComponents.install(pod, ComponentItems.mint(server2, track, 1, charter));
                }
            });
            UpgradeScreen withHull = reopen(context, scene);
            context.clickScreenButton("HULL  T1");
            ClientWait.until(
                    context,
                    "the hull track lit again",
                    client -> UpgradeShown.isChosen(withHull, ComponentTrack.HULL));
            List<String> fittedHull = labels(context, withHull);
            require(
                    fittedHull.contains("BUY TIER 2  $875  T1 -$125")
                            && fittedHull.contains("TIER 3  $3,950  NEEDS A PROSPECTOR"),
                    "a fitted hull sells tier 2, trading tier 1 in for $125 off, got " + fittedHull);
            requireDrawn(context, withHull, "FITTED  TIER 1");

            // #1661: the tier 1 is traded in, used up: nothing drops.
            context.clickScreenButton("BUY TIER 2  $875  T1 -$125");
            ClientWait.until(
                    context,
                    "the fitted tier 2 hull",
                    client -> drawn(withHull).contains("FITTED  TIER 2"),
                    client -> "drawn " + drawn(withHull));
            boolean tradedIn = singleplayer.getServer().computeOnServer(server2 -> {
                PodEntity pod = pod(server2, scene);
                boolean installed = PodComponents.effectiveTier(pod, ComponentTrack.HULL) == 2;
                boolean dropped = !pod.level()
                        .getEntitiesOfClass(ItemEntity.class, new AABB(scene.terminal()).inflate(20))
                        .isEmpty();
                return installed && !dropped && account(server2) == ACCOUNT - 875;
            });
            require(tradedIn, "the tier 2 hull is installed, the tier 1 traded in with nothing dropped, for $875");
            requireDrawn(context, withHull, "TIER 2 IS THE BEST THIS CHASSIS WORKS");
            require(
                    labels(context, withHull).stream().noneMatch(label -> label.startsWith("BUY TIER")),
                    "a Mole at its cap has nothing more to buy on the hull, got " + labels(context, withHull));

            // #2195: the scanner's tier 1 is the first buy, and tier 2 waits for it.
            context.clickScreenButton("SCANNER  T0");
            ClientWait.until(
                    context,
                    "the scanner track selected",
                    client -> UpgradeShown.isChosen(withHull, ComponentTrack.SCANNER));
            List<String> bare = labels(context, withHull);
            require(
                    bare.contains("BUY TIER 1  $100")
                            && bare.contains("TIER 2  $500  NEEDS TIER 1 FIRST")
                            && bare.stream().noneMatch(label -> label.startsWith("BUY TIER 3")),
                    "the scanner sells tier 1 and shows tier 2 locked, got " + bare);
            requireDrawn(context, withHull, "FITTED  NOTHING");

            singleplayer.getServer().runOnServer(server2 -> {
                ServerPlayer player = server2.getPlayerList().getPlayers().getFirst();
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ScannerRegistry.SCANNER_UNIT));
                require(
                        UseEntity.on(player, player.level(), InteractionHand.MAIN_HAND, pod(server2, scene))
                                .consumesAction(),
                        "using a held unit on the pod should fit it");
            });
            UpgradeScreen fitted = reopen(context, scene);
            context.clickScreenButton("SCANNER  T1");
            ClientWait.until(
                    context,
                    "the scanner track selected again",
                    client -> UpgradeShown.isChosen(fitted, ComponentTrack.SCANNER));
            List<String> after = labels(context, fitted);
            require(
                    after.contains("BUY TIER 2  $475  TRADES IN T1 (-$25)")
                            && after.stream().noneMatch(label -> label.contains("NEEDS TIER")),
                    "a fitted scanner unlocks tier 2, got " + after);
            requireDrawn(context, fitted, "FITTED  TIER 1");
            // The gain names depth and width (#1507), wrapped between the two: "SCAN WIDTH" keeps its words together.
            List<String> drawnLines = context.computeOnClient(client -> drawn(fitted));
            String gain = String.join(" ", drawnLines);
            require(
                    gain.contains("TIER 2  SCAN DEPTH 8 -> 32\u00a0M, SCAN\u00a0WIDTH 6 -> 24\u00a0M"),
                    "the scanner's gain should name its depth and width, drew " + gain);
            context.clickScreenButton("BUY TIER 2  $475  TRADES IN T1 (-$25)");
            ClientWait.until(
                    context,
                    "the fitted tier 2 scanner",
                    client -> drawn(fitted).contains("FITTED  TIER 2"),
                    client -> "drawn " + drawn(fitted));
            require(
                    singleplayer
                            .getServer()
                            .computeOnServer(server2 ->
                                    PodComponents.effectiveTier(pod(server2, scene), ComponentTrack.SCANNER) == 2),
                    "the server installed the tier 2 scanner over the tier 1");

            // #712: the heat shield sells tier 1, tier 2 waits for it and a Mole cannot take tier 3.
            context.runOnClient(client -> UpgradeShown.reveal(fitted, ComponentTrack.HEAT_SHIELD));
            context.clickScreenButton("HEAT SHIELD  T0");
            ClientWait.until(
                    context,
                    "the heat shield track selected",
                    client -> UpgradeShown.isChosen(fitted, ComponentTrack.HEAT_SHIELD));
            List<String> shield = labels(context, fitted);
            require(
                    shield.contains("BUY TIER 1  $1,500")
                            && shield.contains("TIER 2  $3,000  NEEDS TIER 1 FIRST")
                            && shield.contains("TIER 3  $5,250  NEEDS A PROSPECTOR"),
                    "the heat shield sells tier 1, shows tier 2 locked and tier 3 for a Prospector, got " + shield);
            require(
                    context.computeOnClient(client -> DrawnText.of(fitted).stream()
                            .anyMatch(drawn -> drawn.text().contains("BURNS THE PACK'S BRICKS FIRST"))),
                    "the heat shield's tier 3 note says it burns the pack first");

            // A part the account cannot pay for is dead: the engine's tier 2, over its fitted tier 1, with no money.
            singleplayer
                    .getServer()
                    .runOnServer(server2 -> require(
                            TestMoney.spend(server2, charterOf(server2), account(server2))
                                    .isEmpty(),
                            "emptying the account should succeed"));
            ClientWait.until(
                    context,
                    "the account emptied",
                    client -> ClientCharter.view()
                            .map(charter -> charter.balance() == 0)
                            .orElse(false),
                    client -> "charter " + ClientCharter.view());
            UpgradeScreen broke = reopen(context, scene);
            context.clickScreenButton("ENGINE  T1");
            ClientWait.until(
                    context,
                    "the engine track selected",
                    client -> UpgradeShown.isChosen(broke, ComponentTrack.ENGINE));
            require(
                    labels(context, broke).stream()
                            .anyMatch(label -> label.startsWith("T2  $1,250  SHORT $1,250  LIFTS ")),
                    "a part the account cannot pay for says what it lacks, got " + labels(context, broke));
            CrtButton unaffordable = context.computeOnClient(client -> broke.children().stream()
                    .filter(CrtButton.class::isInstance)
                    .map(CrtButton.class::cast)
                    .filter(button -> button.getMessage()
                            .getString()
                            .replaceFirst("^> ", "")
                            .startsWith("T2  $1,250  SHORT"))
                    .findFirst()
                    .orElseThrow());
            require(!unaffordable.active, "a part the account cannot pay for is dead");

            // A find set's track sells nothing: its line says which set gives the unit, and opens the unit's page.
            context.runOnClient(client -> UpgradeShown.reveal(broke, ComponentTrack.STRONGBOX));
            context.clickScreenButton("STRONGBOX  T0");
            ClientWait.until(
                    context,
                    "the strongbox track selected",
                    client -> UpgradeShown.isChosen(broke, ComponentTrack.STRONGBOX));
            String lock = labels(context, broke).stream()
                    .filter(label -> label.contains("LAYER 2"))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("no find set line in " + labels(context, broke)));
            context.clickScreenButton(lock);
            ClientWait.screen(context, RecipeConsoleScreen.class);
            context.runOnClient(client ->
                    ClientSession.screen(client, RecipeConsoleScreen.class).onClose());
            ClientWait.until(
                    context,
                    "the upgrade screen back from the unit's page",
                    client -> client.gui.screen() == broke,
                    client -> "screen " + client.gui.screen());
            aPilotAloneIsAskedTwiceForTheCrewMap(context, singleplayer, scene);
            context.setScreen(() -> null);
        }
    }

    /** #2290: with nobody else on the charter the crew map shows nothing new, so the first press only says so. */
    private static void aPilotAloneIsAskedTwiceForTheCrewMap(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, Scene scene) {
        singleplayer.getServer().runOnServer(server -> {
            PodEntity pod = pod(server, scene);
            CharterId charter = PodComponents.registration(pod).orElseThrow().owner();
            for (ComponentTrack track :
                    List.of(ComponentTrack.MAP_MEMORY, ComponentTrack.MAP_ABOVE, ComponentTrack.MAP_OUTLINES)) {
                PodComponents.install(pod, ComponentItems.mint(server, track, 1, charter));
            }
            require(TestMoney.deposit(server, charter, 5000).isEmpty(), "funding should succeed");
        });
        long funded = singleplayer.getServer().computeOnServer(UpgradeTerminalClientTest::account);
        ClientWait.until(
                context,
                "the account funded",
                client -> ClientCharter.view().orElseThrow().balance() == funded);
        UpgradeScreen screen = reopen(context, scene);
        context.runOnClient(client -> UpgradeShown.reveal(screen, ComponentTrack.MAP_CREW));
        context.clickScreenButton("CREW MAP  T0");
        ClientWait.until(
                context, "the crew map's track lit", client -> UpgradeShown.isChosen(screen, ComponentTrack.MAP_CREW));
        context.clickScreenButton("BUY TIER 1  $2,500");
        ClientWait.until(
                context,
                "the question",
                client -> labels(screen).stream().anyMatch(label -> label.startsWith("NO CREW")),
                client -> "labels " + labels(screen));
        context.waitTicks(10); // tick-wait: long enough for a purchase to be answered, if one went out
        require(
                singleplayer.getServer().computeOnServer(UpgradeTerminalClientTest::account) == funded,
                "the first press buys nothing");
        context.takeScreenshot("upgrade-crew-map-alone");
        String asks = labels(context, screen).stream()
                .filter(label -> label.startsWith("NO CREW"))
                .findFirst()
                .orElseThrow();
        context.clickScreenButton(asks);
        ClientWait.until(
                context,
                "the crew map fitted",
                client -> labels(screen).contains("CREW MAP  T1"),
                client -> "labels " + labels(screen));
        require(
                singleplayer.getServer().computeOnServer(UpgradeTerminalClientTest::account) == funded - 2500,
                "the second press buys it once");
    }

    /**
     * The player founds a charter with money, and has a powered upgrade terminal and a pod of the charter beside them.
     */
    public static Scene setUp(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        require(Charters.found(server, player.getUUID(), "Upgrade Test Charter").isEmpty(), "founding should succeed");
        CharterId charter = Charters.charterOfOrThrow(server, player.getUUID())
                .orElseThrow()
                .id();
        require(TestMoney.deposit(server, charter, ACCOUNT).isEmpty(), "funding should succeed");
        TownPowers.switchOn(server);
        BlockPos here = player.blockPosition();
        BlockPos terminal = here.relative(Direction.EAST, 2);
        TerminalBlock.place(
                server.overworld(),
                terminal,
                TerminalTypes.UPGRADE_TERMINAL.block().defaultBlockState(),
                3);
        PodEntity pod = TestEntities.create(PodRegistry.POD, server.overworld());
        BlockPos parked = here.relative(Direction.WEST, 3);
        pod.setPos(parked.getX() + 0.5, parked.getY(), parked.getZ() + 0.5);
        server.overworld().addFreshEntity(pod);
        PodComponents.register(pod, charter);
        return new Scene(terminal, pod.getUUID());
    }

    /** Closes the screen and opens the terminal again, so it shows the server's view after a change made there. */
    private static UpgradeScreen reopen(ClientGameTestContext context, Scene scene) {
        context.setScreen(() -> null);
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(scene.terminal())));
        ClientWait.screen(context, UpgradeScreen.class);
        UpgradeScreen screen = context.computeOnClient(client -> ClientSession.screen(client, UpgradeScreen.class));
        ClientWait.until(
                context,
                "the upgrade screen finished typing",
                client -> screen.typewriter().done(),
                client -> "typewriter text '" + screen.typewriter().text() + "'");
        return screen;
    }

    private static CharterId charterOf(MinecraftServer server) {
        return Charters.charterOfOrThrow(
                        server, server.getPlayerList().getPlayers().getFirst().getUUID())
                .orElseThrow()
                .id();
    }

    private static long account(MinecraftServer server) {
        return Charters.findOrThrow(server, charterOf(server)).orElseThrow().account();
    }

    private static PodEntity pod(MinecraftServer server, Scene scene) {
        return TestEntities.require(server.overworld(), scene.pod(), PodEntity.class);
    }

    private static CrtButton button(ClientGameTestContext context, UpgradeScreen screen, String label) {
        return context.computeOnClient(client -> screen.children().stream()
                .filter(CrtButton.class::isInstance)
                .map(CrtButton.class::cast)
                .filter(button ->
                        button.getMessage().getString().replaceFirst("^> ", "").equals(label))
                .findFirst()
                .orElseThrow());
    }

    /**
     * The lines the screen draws itself: the chosen track's fitted part, next gain and note. Client
     * thread.
     */
    private static List<String> drawn(UpgradeScreen screen) {
        return DrawnText.of(screen).stream().map(DrawnText.Drawn::text).toList();
    }

    private static void requireDrawn(ClientGameTestContext context, UpgradeScreen screen, String... lines) {
        List<String> drawn = context.computeOnClient(client -> drawn(screen));
        for (String line : lines) {
            require(drawn.contains(line), "the screen should draw '" + line + "', drew " + drawn);
        }
    }

    private static List<String> labels(ClientGameTestContext context, UpgradeScreen screen) {
        return context.computeOnClient(client -> labels(screen));
    }

    private static List<String> labels(UpgradeScreen screen) {
        return screen.children().stream()
                .filter(CrtButton.class::isInstance)
                .map(button -> ((CrtButton) button).getMessage().getString())
                .map(label -> label.startsWith("> ") ? label.substring(2) : label)
                .toList();
    }
}
