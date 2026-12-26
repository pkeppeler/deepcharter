package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.fuel.CoolantPump;
import io.github.pkeppeler.deepcharter.fuel.FuelPump;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.repair.RepairStation;
import io.github.pkeppeler.deepcharter.terminal.PodPick;
import io.github.pkeppeler.deepcharter.terminal.TerminalBlock;
import io.github.pkeppeler.deepcharter.terminal.TerminalNotices;
import io.github.pkeppeler.deepcharter.terminal.TerminalRefusal;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.TerminalViewPayload;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TerminalTestTypes;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeTerminal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for #1657: with two of the charter's pods parked at a pod terminal (a fuel pump here, as every pod
 * terminal asks {@link PodPick#served}), it serves the pod the player last piloted, else the nearest; a pick switches
 * it at every pod terminal until the player pilots a pod or the pod leaves, and is refused for a pod the player may
 * not use; and every action goes to the served pod only. The ore processor, which works every parked hold, names them
 * once two are parked.
 */
public class TerminalPodPickTest {
    private static final AtomicInteger PLAYERS = new AtomicInteger();

    /** A powered pump with two of the charter's pods parked at it, {@code near} nearer than {@code far}. */
    private record Scene(MockPlayer mock, BlockPos pump, PodEntity near, PodEntity far) {
        ServerPlayer player() {
            return mock.player();
        }
    }

    private static Scene scene(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        for (int x = 0; x <= 7; x++) {
            for (int z = 0; z <= 7; z++) {
                helper.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
            }
        }
        BlockPos pump = helper.absolutePos(new BlockPos(1, 2, 1));
        helper.getLevel().setBlock(pump, TerminalTypes.FUEL_PUMP.block().defaultBlockState(), 3);
        MockPlayer mock = MockPlayers.join(helper, "pod-picker-" + PLAYERS.incrementAndGet());
        mock.player().setGameMode(GameType.SURVIVAL);
        CharterId charter = found(helper, mock);
        if (TestMoney.deposit(server, charter, 100).isPresent()) {
            throw failure(helper, "the deposit should succeed");
        }
        Vec3 centre = Vec3.atCenterOf(pump);
        mock.teleportTo(
                helper.getLevel(),
                new Vec3(centre.x + 1, centre.y - mock.player().getEyeHeight(), centre.z),
                0,
                0);
        PodEntity near = helper.spawn(PodRegistry.POD, new Vec3(3.5, 2, 1.5));
        PodEntity far = helper.spawn(PodRegistry.POD, new Vec3(6.5, 2, 1.5));
        for (PodEntity pod : new PodEntity[] {near, far}) {
            PodComponents.register(pod, charter);
            pod.setFuel(0f);
        }
        return new Scene(mock, pump, near, far);
    }

    private static CharterId found(GameTestHelper helper, MockPlayer mock) {
        MinecraftServer server = helper.getLevel().getServer();
        if (Charters.found(server, mock.player().getUUID(), "Pick Test " + PLAYERS.incrementAndGet())
                .isPresent()) {
            throw failure(helper, "founding the charter should succeed");
        }
        return Charters.charterOfOrThrow(server, mock.player().getUUID())
                .orElseThrow()
                .id();
    }

    /** Runs {@code body} with the pump powered, then puts the world's power back and clears the pods away. */
    private static void run(GameTestHelper helper, Scene scene, Consumer<Scene> body) {
        try {
            WorldData.with(helper.getLevel().getServer(), TownPower.TYPE, TownPowers.on(), () -> body.accept(scene));
            helper.succeed();
        } finally {
            scene.near().discard();
            scene.far().discard();
        }
    }

    private static Optional<UUID> served(Scene scene) {
        return PodPick.served(
                        scene.player(),
                        scene.pump(),
                        Charters.readableCharterOf(
                                scene.player().level().getServer(),
                                scene.player().getUUID()))
                .map(Entity::getUUID);
    }

    private static Optional<TerminalRefusal> select(Scene scene, BlockPos terminal, String pod) {
        CompoundTag args = new CompoundTag();
        args.putString(PodPick.POD_KEY, pod);
        return Terminals.act(scene.player(), terminal, PodPick.SELECT, args);
    }

    private static Optional<TerminalRefusal> buyOne(Scene scene) {
        CompoundTag args = new CompoundTag();
        args.putInt(FuelPump.LITRES_KEY, 1);
        return Terminals.act(scene.player(), scene.pump(), FuelPump.BUY, args);
    }

    private static void expectServed(GameTestHelper helper, Scene scene, PodEntity expected, String when) {
        if (!served(scene).equals(Optional.of(expected.getUUID()))) {
            throw failure(
                    helper,
                    "%s the pump should serve %s, served %s",
                    when,
                    expected == scene.near() ? "the nearer pod" : "the farther pod",
                    served(scene));
        }
    }

    private static void expectFuelled(GameTestHelper helper, PodEntity pod, boolean fuelled, String which) {
        if ((pod.fuel() > 0f) != fuelled) {
            throw failure(helper, "%s should %shave fuel, has %s", which, fuelled ? "" : "not ", pod.fuel());
        }
    }

    private static void expectDone(GameTestHelper helper, Optional<TerminalRefusal> refusal, String what) {
        if (refusal.isPresent()) {
            throw failure(helper, "%s should succeed, was refused: %s", what, refusal.get());
        }
    }

    private static void expectRefused(GameTestHelper helper, Optional<TerminalRefusal> refusal, String what) {
        if (!refusal.equals(Optional.of(TerminalRefusal.ACTION_REFUSED))) {
            throw failure(helper, "%s should be refused, got %s", what, refusal);
        }
    }

    /** A press of an action on a pod, with what the page needs of the scene to have it succeed. */
    private record OnPod(String name, TerminalType type, Identifier action, CompoundTag args) {}

    private static List<OnPod> actionsOnAPod() {
        CompoundTag litre = new CompoundTag();
        litre.putInt(FuelPump.LITRES_KEY, 1);
        CompoundTag hull = new CompoundTag();
        hull.putInt(RepairStation.HP_KEY, 10);
        CompoundTag part = new CompoundTag();
        part.putString(UpgradeTerminal.TRACK_KEY, ComponentTrack.HULL.id());
        part.putInt(UpgradeTerminal.TIER_KEY, 1);
        CompoundTag none = new CompoundTag();
        return List.of(
                new OnPod("fuel", TerminalTypes.FUEL_PUMP, FuelPump.BUY, litre),
                new OnPod("fill up", TerminalTypes.FUEL_PUMP, FuelPump.FILL, none),
                new OnPod("coolant", TerminalTypes.FUEL_PUMP, CoolantPump.LOAD, none),
                new OnPod("repair", TerminalTypes.REPAIR_STATION, RepairStation.REPAIR, hull),
                new OnPod("repair all", TerminalTypes.REPAIR_STATION, RepairStation.REPAIR_TOTAL, none),
                new OnPod("engine service", TerminalTypes.REPAIR_STATION, RepairStation.SERVICE_ENGINE, none),
                new OnPod("flue scrape", TerminalTypes.REPAIR_STATION, RepairStation.SCRAPE_FLUE, none),
                new OnPod("upgrade", TerminalTypes.UPGRADE_TERMINAL, UpgradeTerminal.BUY, part));
    }

    /** What a press could change on {@code pod}. */
    private static String state(PodEntity pod) {
        return pod.fuel() + " fuel, " + pod.hull() + " hull, hull part "
                + PodComponents.partOf(pod, ComponentTrack.HULL);
    }

    /** #2518: the page named a pod that has left by the press, so the press does nothing to the other one. */
    @GameTest
    public void aPressThatNamedAPodNoLongerServedIsRefusedAtEveryPodTerminal(GameTestHelper helper) {
        Scene scene = scene(helper);
        run(helper, scene, s -> {
            List<String> problems = new ArrayList<>();
            for (OnPod press : actionsOnAPod()) {
                BlockPos at = terminal(helper, s, press.type());
                for (boolean gone : new boolean[] {false, true}) {
                    s.near().setHull(s.near().maxHull() / 2);
                    s.far().setHull(s.far().maxHull() / 2);
                    Vec3 parked = s.near().position();
                    // The page showed the nearer pod; it is flown out, or the id is of a pod that is no more.
                    Optional<UUID> shown =
                            Optional.of(gone ? UUID.randomUUID() : s.near().getUUID());
                    if (!gone) {
                        s.near().setPos(parked.add(20, 0, 0));
                    }
                    String before = state(s.near()) + "; " + state(s.far()) + "; " + account(s);
                    Optional<TerminalRefusal> refused =
                            Terminals.press(s.player(), at, shown, press.action(), press.args());
                    String after = state(s.near()) + "; " + state(s.far()) + "; " + account(s);
                    if (!refused.equals(Optional.of(TerminalRefusal.POD_CHANGED)) || !after.equals(before)) {
                        problems.add(press.name() + (gone ? " of a pod that is no more" : " of a pod flown out") + ": "
                                + refused + ", " + before + " became " + after);
                    }
                    s.near().setPos(parked);
                }
            }
            expect(helper, problems.isEmpty(), "%s", String.join("\n", problems));
        });
    }

    /** The named pod is compared, never served: naming one the player may not use reaches nothing. */
    @GameTest
    public void aPressNamingAnotherPodOrNoneActsOnNothing(GameTestHelper helper) {
        Scene scene = scene(helper);
        run(helper, scene, s -> {
            CompoundTag litre = new CompoundTag();
            litre.putInt(FuelPump.LITRES_KEY, 1);
            for (Optional<UUID> shown : List.of(Optional.of(s.far().getUUID()), Optional.<UUID>empty())) {
                Optional<TerminalRefusal> refused = Terminals.press(s.player(), s.pump(), shown, FuelPump.BUY, litre);
                expect(
                        helper,
                        refused.equals(Optional.of(TerminalRefusal.POD_CHANGED)),
                        "a press naming %s with the nearer pod served got %s",
                        shown,
                        refused);
            }
            expectFuelled(helper, s.near(), false, "the nearer pod");
            expectFuelled(helper, s.far(), false, "the farther pod");
            expectDone(
                    helper,
                    Terminals.press(s.player(), s.pump(), Optional.of(s.near().getUUID()), FuelPump.BUY, litre),
                    "a press naming the served pod");
            expectFuelled(helper, s.near(), true, "the nearer pod, named and served,");
        });
    }

    /** With no pod the player may use left, the action says why in its own words, and charges nothing. */
    @GameTest
    public void aPressWithNoPodToActOnIsRefusedByTheActionItself(GameTestHelper helper) {
        Scene scene = scene(helper);
        run(helper, scene, s -> {
            UUID named = s.near().getUUID();
            s.near().setPos(s.near().position().add(20, 0, 0));
            s.far().setPos(s.far().position().add(20, 0, 0));
            long before = account(s);
            for (OnPod press : actionsOnAPod()) {
                BlockPos at = terminal(helper, s, press.type());
                for (Optional<UUID> shown : List.of(Optional.of(named), Optional.<UUID>empty())) {
                    Optional<TerminalRefusal> refused =
                            Terminals.press(s.player(), at, shown, press.action(), press.args());
                    expectRefused(helper, refused, press.name() + " naming " + shown);
                }
            }
            expect(helper, account(s) == before, "a refused press was charged");
        });
    }

    /** A page holds its button until the answer, so an action that throws is answered too. */
    @GameTest
    public void aPressWhoseActionThrowsIsStillAnswered(GameTestHelper helper) {
        Scene scene = scene(helper);
        BlockPos at = terminal(helper, scene, TerminalTestTypes.OPEN);
        scene.mock().announceChannel(TerminalViewPayload.TYPE);
        try {
            Terminals.act(scene.player(), at, TerminalTestTypes.BREAK, new CompoundTag());
            throw failure(helper, "the action's failure was swallowed");
        } catch (IllegalStateException expected) {
            expect(
                    helper,
                    String.valueOf(expected.getMessage()).equals("broken for the test"),
                    "the first failure should be the one thrown, got %s",
                    expected);
        }
        // The mock reads what it was sent on the ticks after.
        helper.runAfterDelay(5, () -> {
            List<TerminalViewPayload> answers = scene.mock().payloadsOf(TerminalViewPayload.class);
            scene.near().discard();
            scene.far().discard();
            expect(helper, answers.size() == 1, "the press got %s answers", answers.size());
            expect(helper, !answers.getFirst().view().opens(), "the answer opens no page");
            helper.succeed();
        });
    }

    /** A pod terminal cannot take the served pod in an action that did not register on a pod. */
    @GameTest
    public void anActionThatIsNotOnAPodCannotAskForTheServedPod(GameTestHelper helper) {
        Scene scene = scene(helper);
        run(helper, scene, s -> {
            BlockPos at = terminal(helper, s, TerminalTestTypes.OPEN);
            try {
                Terminals.act(s.player(), at, TerminalTestTypes.PEEK, new CompoundTag());
                throw failure(helper, "a plain action asked for the served pod and was given it");
            } catch (IllegalStateException expected) {
                expect(
                        helper,
                        String.valueOf(expected.getMessage()).contains("registerOnPod"),
                        "the failure names the way to register, said %s",
                        expected.getMessage());
            }
        });
    }

    private static BlockPos terminal(GameTestHelper helper, Scene scene, TerminalType type) {
        if (type == TerminalTypes.FUEL_PUMP) {
            return scene.pump();
        }
        BlockPos at = scene.pump().south(2);
        helper.getLevel().setBlock(at, Blocks.AIR.defaultBlockState(), 3);
        TerminalBlock.place(helper.getLevel(), at, type.block().defaultBlockState(), 3);
        return at;
    }

    private static long account(Scene scene) {
        return Charters.charterOfOrThrow(
                        scene.player().level().getServer(), scene.player().getUUID())
                .orElseThrow()
                .account();
    }

    @GameTest
    public void byDefaultTheNearerPodIsServedAndTheSwitchSendsTheFuelToTheOther(GameTestHelper helper) {
        Scene scene = scene(helper);
        run(helper, scene, s -> {
            expectServed(helper, s, s.near(), "with no pod ever piloted");
            expectDone(helper, buyOne(s), "buying a litre for the default pod");
            expectFuelled(helper, s.near(), true, "the nearer pod, served by default,");
            expectFuelled(helper, s.far(), false, "the farther pod, not served,");

            expectDone(helper, select(s, s.pump(), s.far().getUUID().toString()), "switching to the farther pod");
            expectServed(helper, s, s.far(), "after the switch");
            s.near().setFuel(0f);
            expectDone(helper, buyOne(s), "buying a litre after the switch");
            expectFuelled(helper, s.far(), true, "the farther pod, now served,");
            expectFuelled(helper, s.near(), false, "the nearer pod, no longer served,");

            expectDone(helper, select(s, s.pump(), s.near().getUUID().toString()), "switching back");
            expectServed(helper, s, s.near(), "after switching back");
        });
    }

    @GameTest
    public void theLastPilotedPodIsTheDefaultAndAPickStillWins(GameTestHelper helper) {
        Scene scene = scene(helper);
        run(helper, scene, s -> {
            s.player()
                    .setAttached(
                            PodPick.LAST_PILOTED,
                            Versioned.of(
                                    new PodPick.LastPiloted(Optional.of(s.far().getUUID()))));
            expectServed(helper, s, s.far(), "with the farther pod piloted last");
            expectDone(helper, buyOne(s), "buying a litre for the last piloted pod");
            expectFuelled(helper, s.far(), true, "the last piloted pod");
            expectFuelled(helper, s.near(), false, "the nearer pod");

            expectDone(helper, select(s, s.pump(), s.near().getUUID().toString()), "picking the nearer pod");
            expectServed(helper, s, s.near(), "after a pick over the last piloted pod");

            // The pick is the player's active pod: another pod terminal, a repair station, serves it too.
            BlockPos second = s.pump().south(2);
            helper.getLevel()
                    .setBlock(second, TerminalTypes.REPAIR_STATION.block().defaultBlockState(), 3);
            Optional<UUID> atSecond = PodPick.served(
                            s.player(),
                            second,
                            Charters.readableCharterOf(
                                    helper.getLevel().getServer(), s.player().getUUID()))
                    .map(Entity::getUUID);
            if (!atSecond.equals(Optional.of(s.near().getUUID()))) {
                throw failure(
                        helper, "a pick at the pump should hold at the repair station, which served %s", atSecond);
            }
        });
    }

    @GameTest
    public void aPickOfAPodNotParkedForThePlayerIsRefused(GameTestHelper helper) {
        Scene scene = scene(helper);
        MockPlayer stranger = MockPlayers.join(helper, "pod-stranger-" + PLAYERS.incrementAndGet());
        CharterId other = found(helper, stranger);
        PodEntity foreign = helper.spawn(PodRegistry.POD, new Vec3(1.5, 2, 4.5));
        try {
            PodComponents.register(foreign, other);
            run(helper, scene, s -> {
                expectRefused(
                        helper, select(s, s.pump(), foreign.getUUID().toString()), "picking another charter's pod");
                expectRefused(helper, select(s, s.pump(), UUID.randomUUID().toString()), "picking no pod at all");
                expectRefused(helper, select(s, s.pump(), "not-a-uuid"), "picking a malformed id");
                expectRefused(
                        helper,
                        Terminals.act(s.player(), s.pump(), PodPick.SELECT, new CompoundTag()),
                        "an empty pick");
                Vec3 parked = s.far().position();
                s.far().setPos(parked.add(20, 0, 0));
                expectRefused(helper, select(s, s.pump(), s.far().getUUID().toString()), "picking a pod out of range");
                expectServed(helper, s, s.near(), "after the refused picks");

                // A pick that leaves the terminal in use is dropped: the default stays when the pod comes back.
                s.far().setPos(parked);
                expectDone(helper, select(s, s.pump(), s.far().getUUID().toString()), "picking the farther pod");
                s.far().setFlying(true);
                expectServed(helper, s, s.near(), "with the picked pod flying off");
                s.far().setFlying(false);
                expectServed(helper, s, s.near(), "with the dropped pick's pod parked again");
            });
        } finally {
            foreign.discard();
        }
    }

    @GameTest
    public void theProcessorNamesEveryHoldItWorksOnceTwoAreParked(GameTestHelper helper) {
        Scene scene = scene(helper);
        BlockPos processor = scene.pump().south(2);
        helper.getLevel()
                .setBlock(processor, TerminalTypes.ORE_PROCESSOR.block().defaultBlockState(), 3);
        run(helper, scene, s -> {
            MinecraftServer server = helper.getLevel().getServer();
            List<Component> both = TerminalNotices.collect(
                    server,
                    s.player(),
                    Charters.readableCharterOf(server, s.player().getUUID()),
                    processor);
            String text = both.stream().map(Component::getString).collect(Collectors.joining("|"));
            for (PodEntity pod : List.of(s.near(), s.far())) {
                String serial =
                        PodComponents.registration(pod).orElseThrow().serial().toUpperCase(Locale.ROOT);
                if (!text.contains(serial)) {
                    throw failure(helper, "the processor's notice should name %s, said '%s'", serial, text);
                }
            }
            if (!both.stream().allMatch(TerminalNotices::isGood)) {
                throw failure(helper, "the processor's notice is news, not a warning: %s", both);
            }
            s.far().setFlying(true);
            List<Component> one = TerminalNotices.collect(
                    server,
                    s.player(),
                    Charters.readableCharterOf(server, s.player().getUUID()),
                    processor);
            if (one.stream()
                    .anyMatch(line -> line.getString()
                            .contains(PodComponents.registration(s.near())
                                    .orElseThrow()
                                    .serial()))) {
                throw failure(helper, "with one pod parked the processor should name none, said %s", one);
            }
        });
    }

    @GameTest
    public void anUnreadableLastPilotedPodFallsBackToTheNearest(GameTestHelper helper) {
        Scene scene = scene(helper);
        run(helper, scene, s -> {
            UnreadableChecks.makeUnreadable(s.player(), PodPick.LAST_PILOTED);
            expectServed(helper, s, s.near(), "with the last piloted pod unreadable");
            expectDone(helper, buyOne(s), "buying with the last piloted pod unreadable");
            expectFuelled(helper, s.near(), true, "the nearer pod");
        });
    }

    @GameTest
    public void pilotingAPodMakesItTheDefaultAndEndsThePick(GameTestHelper helper) {
        Scene scene = scene(helper);
        WorldData.with(
                helper.getLevel().getServer(),
                TownPower.TYPE,
                TownPowers.on(),
                () -> expectDone(
                        helper,
                        select(scene, scene.pump(), scene.near().getUUID().toString()),
                        "picking the nearer pod"));
        if (!scene.player().startRiding(scene.far(), true, false)) {
            throw failure(helper, "the player could not board the farther pod");
        }
        helper.succeedWhen(() -> {
            Optional<UUID> last =
                    Versioned.readable(scene.player(), PodPick.LAST_PILOTED).flatMap(PodPick.LastPiloted::pod);
            if (!last.equals(Optional.of(scene.far().getUUID()))) {
                throw failure(helper, "piloting the farther pod should note it, noted %s", last);
            }
            scene.player().stopRiding();
            expectServed(helper, scene, scene.far(), "after piloting the farther pod over a pick of the nearer");
            scene.near().discard();
            scene.far().discard();
        });
    }
}
