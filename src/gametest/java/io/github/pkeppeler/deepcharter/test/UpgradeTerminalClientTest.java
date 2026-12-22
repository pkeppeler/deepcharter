package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.RecipeConsoleScreen;
import io.github.pkeppeler.deepcharter.client.ui.CrtButton;
import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeScreen;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.scanner.ScannerRegistry;
import io.github.pkeppeler.deepcharter.terminal.RepairState;
import io.github.pkeppeler.deepcharter.terminal.TerminalBlock;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.UnpaidBonuses;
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
 * gains, and a row for each tier above the one fitted (never the crafted tier 1): tier 2 locked until the unit is
 * fitted (#1610), with a line that opens the unit's recipe; a tier above the Mole's cap naming the chassis that takes
 * it (#1672); a purchase trading in the part it replaces, which is used up (#1661). A part the charter cannot pay for
 * is dead.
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

            context.clickScreenButton("HULL  T0");
            ClientWait.until(
                    context, "the hull track lit", client -> UpgradeShown.isChosen(screen, ComponentTrack.HULL));
            // #1610: tier 2 waits for the crafted tier 1, whose line names the unit; #1672: tier 3 names the chassis
            // that takes it, and the tiers past it are no rows. The crafted tier 1 is no row either (#1440).
            List<String> hull = labels(context, screen);
            require(
                    hull.contains("BUY TIER 2  $500  LOCKED")
                            && hull.contains("TIER 3  $1,250  NEEDS A PROSPECTOR")
                            && hull.contains("FIT A CRAFTED HULL UNIT FIRST")
                            && hull.stream()
                                    .noneMatch(label -> label.startsWith("TIER 1")
                                            || label.startsWith("TIER 4")
                                            || label.contains("CRAFTED, NOT SOLD")),
                    "a bare hull shows tier 2 locked, tier 3 for a Prospector and the unit to fit, got " + hull);
            require(
                    !button(context, screen, "BUY TIER 2  $500  LOCKED").active
                            && !button(context, screen, "TIER 3  $1,250  NEEDS A PROSPECTOR").active,
                    "neither row can be bought");
            requireDrawn(context, screen, "SURVIVES HARDER HITS AND LANDINGS", "FITTED  STOCK PART");

            // The crafted tier 1 hull and engine go in, as their units would; the screen reopens on the new view.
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
                    fittedHull.contains("BUY TIER 2  $450  TRADES IN T1 (-$50)")
                            && fittedHull.contains("TIER 3  $1,200  NEEDS A PROSPECTOR"),
                    "a fitted hull sells tier 2, trading tier 1 in for $50 off, got " + fittedHull);
            requireDrawn(context, withHull, "FITTED  TIER 1");

            // #1661: the tier 1 is traded in, used up: nothing drops.
            context.clickScreenButton("BUY TIER 2  $450  TRADES IN T1 (-$50)");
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
                return installed && !dropped && account(server2) == ACCOUNT - 450;
            });
            require(tradedIn, "the tier 2 hull is installed, the tier 1 traded in with nothing dropped, for $450");
            requireDrawn(context, withHull, "TIER 2 IS THE BEST THIS CHASSIS WORKS");
            require(
                    labels(context, withHull).stream().noneMatch(label -> label.startsWith("BUY TIER")),
                    "a Mole at its cap has nothing more to buy on the hull, got " + labels(context, withHull));

            // #483, #1440: the scanner's tier 1 is crafted, so its next purchase is locked until the unit is fitted,
            // and the line naming the unit opens its recipe.
            context.clickScreenButton("SCANNER  T0");
            ClientWait.until(
                    context,
                    "the scanner track selected",
                    client -> UpgradeShown.isChosen(withHull, ComponentTrack.SCANNER));
            List<String> bare = labels(context, withHull);
            require(
                    bare.contains("BUY TIER 2  $500  LOCKED")
                            && bare.contains("FIT A CRAFTED SCANNER UNIT FIRST")
                            && bare.stream().noneMatch(label -> label.startsWith("BUY TIER 3")),
                    "the scanner shows tier 2 locked and what unlocks it, and nothing else for sale, got " + bare);
            require(!button(context, withHull, "BUY TIER 2  $500  LOCKED").active, "the locked tier cannot be bought");
            requireDrawn(context, withHull, "FITTED  NOTHING");
            context.clickScreenButton("FIT A CRAFTED SCANNER UNIT FIRST");
            ClientWait.screen(context, RecipeConsoleScreen.class);
            context.runOnClient(client ->
                    ClientSession.screen(client, RecipeConsoleScreen.class).onClose());
            ClientWait.until(
                    context,
                    "the upgrade screen back from the recipe",
                    client -> client.gui.screen() == withHull,
                    client -> "screen " + client.gui.screen());

            // The spoil hopper's one tier is crafted: nothing is for sale, and the line says how to get it.
            context.runOnClient(client -> UpgradeShown.reveal(withHull, ComponentTrack.SPOIL_HOPPER));
            context.clickScreenButton("SPOIL HOPPER  T0");
            ClientWait.until(
                    context,
                    "the spoil hopper track selected",
                    client -> UpgradeShown.isChosen(withHull, ComponentTrack.SPOIL_HOPPER));
            List<String> hopper = labels(context, withHull);
            require(
                    hopper.contains("CRAFT A SPOIL HOPPER UNIT AND FIT IT")
                            && hopper.stream().noneMatch(label -> label.startsWith("BUY")),
                    "the spoil hopper sells nothing and says how to get one, got " + hopper);

            singleplayer.getServer().runOnServer(server2 -> {
                ServerPlayer player = server2.getPlayerList().getPlayers().getFirst();
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ScannerRegistry.SCANNER_UNIT));
                require(
                        UseEntity.on(player, player.level(), InteractionHand.MAIN_HAND, pod(server2, scene))
                                .consumesAction(),
                        "using the crafted unit on the pod should fit it");
            });
            UpgradeScreen fitted = reopen(context, scene);
            context.clickScreenButton("SCANNER  T1");
            ClientWait.until(
                    context,
                    "the scanner track selected again",
                    client -> UpgradeShown.isChosen(fitted, ComponentTrack.SCANNER));
            List<String> after = labels(context, fitted);
            require(
                    after.contains("BUY TIER 2  $450  TRADES IN T1 (-$50)")
                            && after.stream().noneMatch(label -> label.contains("LOCKED")),
                    "a fitted scanner unlocks tier 2, got " + after);
            requireDrawn(context, fitted, "FITTED  TIER 1");
            // The gain names depth and width (#1507), wrapped between the two: "SCAN WIDTH" keeps its words together.
            List<String> drawnLines = context.computeOnClient(client -> drawn(fitted));
            String gain = String.join(" ", drawnLines);
            require(
                    gain.contains("TIER 2  SCAN DEPTH 8 -> 32 M, SCAN\u00a0WIDTH 6 -> 24 M"),
                    "the scanner's gain should name its depth and width, drew " + gain);
            context.clickScreenButton("BUY TIER 2  $450  TRADES IN T1 (-$50)");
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
                    "the server installed the tier 2 scanner over the crafted one");

            // #712: the heat shield sells tiers 2 and 3; tier 2 waits for its unit and a Mole cannot take tier 3.
            context.runOnClient(client -> UpgradeShown.reveal(fitted, ComponentTrack.HEAT_SHIELD));
            context.clickScreenButton("HEAT SHIELD  T0");
            ClientWait.until(
                    context,
                    "the heat shield track selected",
                    client -> UpgradeShown.isChosen(fitted, ComponentTrack.HEAT_SHIELD));
            List<String> shield = labels(context, fitted);
            require(
                    shield.contains("BUY TIER 2  $1,250  LOCKED")
                            && shield.contains("TIER 3  $2,500  NEEDS A PROSPECTOR"),
                    "the heat shield shows tier 2 locked and tier 3 for a Prospector, got " + shield);
            require(
                    context.computeOnClient(client -> DrawnText.of(fitted).stream()
                            .anyMatch(drawn -> drawn.text().contains("BURNS THE PACK'S BRICKS FIRST"))),
                    "the heat shield's tier 3 note says it burns the pack first");

            // A part the account cannot pay for is dead: the engine's tier 2, over its fitted tier 1, with no money.
            singleplayer
                    .getServer()
                    .runOnServer(server2 -> require(
                            Charters.spend(server2, charterOf(server2), account(server2))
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
            CrtButton unaffordable = context.computeOnClient(client -> broke.children().stream()
                    .filter(CrtButton.class::isInstance)
                    .map(CrtButton.class::cast)
                    .filter(button -> button.getMessage()
                            .getString()
                            .replaceFirst("^> ", "")
                            .startsWith("BUY TIER 2"))
                    .findFirst()
                    .orElseThrow());
            require(!unaffordable.active, "a part the account cannot pay for is dead");
            context.setScreen(() -> null);
        }
    }

    /** The player founds a charter with money, and has a repaired upgrade terminal and a pod of the charter beside them. */
    public static Scene setUp(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        require(Charters.found(server, player.getUUID(), "Upgrade Test Charter").isEmpty(), "founding should succeed");
        UnpaidBonuses.of(server, player);
        CharterId charter = Charters.charterOfOrThrow(server, player.getUUID())
                .orElseThrow()
                .id();
        require(Charters.deposit(server, charter, ACCOUNT).isEmpty(), "funding should succeed");
        RepairState state = RepairState.get(server);
        for (TerminalType type :
                List.of(TerminalTypes.FUEL_PUMP, TerminalTypes.ORE_PROCESSOR, TerminalTypes.UPGRADE_TERMINAL)) {
            type.parts()
                    .forEach(part -> state.insert(type, part).ifPresent(refusal -> {
                        throw new AssertionError("repairing " + type.id() + ": " + refusal);
                    }));
        }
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
     * The lines the screen draws itself: the chosen track's description, fitted part, next gain and note. Client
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
