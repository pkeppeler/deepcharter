package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLights;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.TerminalRefusal;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for the hangar console's reach (#1811's CI): it restores the nearest wreck within 24 blocks, which
 * reaches into a neighbouring test's structure. A wreck of another charter there is refused and left alone (ADR 0117:
 * a wreck keeps its owner's place). A wreck whose charter was never founded, or is gone, is anyone's to restore
 * ({@code PodComponents.mayAccess}), as an unowned one is: that is the rule, and why a test that leaves a wreck gives
 * it a founded charter.
 *
 * <p>Each test acts on its own wreck: it runs in a batch of its own ({@link #REFUSED_BATCH}, {@link #ANYONES_BATCH};
 * {@code TestBatchesTest} holds each to one test), and {@link #scene} fails before it spawns its wreck if a wreck the
 * player's charter may use is already in reach.
 */
public class HangarForeignWreckTest {
    /**
     * The structure, 18 by 5 on the ground, so the floor from the console to past the wreck {@link #APART} blocks east
     * fits it.
     */
    private static final String STRUCTURE = "deepcharter-test:hangar_foreign_wreck";

    /**
     * One environment per test: the console's reach crosses into the tests beside it and the restore takes the first
     * wreck in reach the charter may use, so a neighbour's anyone's wreck would be restored in place of this test's
     * (#1869). Not in {@code IsolatedBatches}, which is for world-global drains and caps.
     */
    private static final String REFUSED_BATCH = "deepcharter-test:hangar_foreign_wreck_refused";

    private static final String ANYONES_BATCH = "deepcharter-test:hangar_foreign_wreck_anyones";

    private static final AtomicInteger NAMES = new AtomicInteger();
    /** The wreck stands this many blocks east of the console, as the two tests that met in CI did. */
    private static final int APART = 15;

    private record Scene(MockPlayer mock, CharterId charter, BlockPos console, PodEntity wreck) {}

    @GameTest(environment = REFUSED_BATCH, structure = STRUCTURE)
    public void aConsoleRefusesAnotherChartersWreckAndLeavesItAlone(GameTestHelper helper) {
        UUID otherFounder = UUID.randomUUID();
        found(helper, otherFounder);
        CharterId other = Charters.charterOfOrThrow(server(helper), otherFounder)
                .orElseThrow()
                .id();
        Scene scene = scene(helper, other);
        run(helper, scene, () -> {
            long before = balance(helper, scene);
            Optional<TerminalRefusal> refusal = restore(scene);
            expect(
                    helper,
                    refusal.equals(Optional.of(TerminalRefusal.ACTION_REFUSED)),
                    "a console should refuse another charter's wreck, got %s",
                    refusal);
            expect(helper, Wrecks.isWreck(scene.wreck()), "the other charter's wreck is still a wreck");
            expect(helper, balance(helper, scene) == before, "a refused restore takes nothing");
        });
        helper.succeedWhen(() -> {
            List<String> told = scene.mock().actionBarMessages().stream()
                    .map(HangarForeignWreckTest::keyOf)
                    .toList();
            expect(
                    helper,
                    told.contains("deepcharter.hangar.refusal.not_your_wreck"),
                    "the player should be told the wreck is another charter's, was told %s",
                    told);
        });
    }

    @GameTest(environment = ANYONES_BATCH, structure = STRUCTURE)
    public void aWreckOfACharterNeverFoundedIsAnyonesToRestore(GameTestHelper helper) {
        Scene scene = scene(helper, new CharterId(UUID.randomUUID()));
        run(helper, scene, () -> {
            long before = balance(helper, scene);
            scene.wreck().setAttached(PodLights.SWITCH, Versioned.of(new PodLights.Switch(true)));
            Optional<TerminalRefusal> refusal = restore(scene);
            expect(
                    helper,
                    !Versioned.orThrow(scene.wreck(), PodLights.SWITCH).off(),
                    "another charter's restore should light the lamps");
            expect(helper, refusal.isEmpty(), "a wreck with no living owner is anyone's, got %s", refusal);
            expect(helper, !Wrecks.isWreck(scene.wreck()), "the wreck is restored");
            expect(
                    helper,
                    balance(helper, scene)
                            == before
                                    - HangarTuning.DEFAULT
                                            .restoreCost(Chassis.MOLE)
                                            .money(),
                    "the restore was paid for");
        });
        helper.succeed();
    }

    /** A powered console, a player on a charter with money, and a Mole wreck of {@code owner} 15 blocks away. */
    private static Scene scene(GameTestHelper helper, CharterId owner) {
        for (int x = 0; x <= APART + 2; x++) {
            for (int z = 0; z <= 4; z++) {
                helper.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
            }
        }
        BlockPos console = helper.absolutePos(new BlockPos(1, 2, 2));
        helper.getLevel().setBlock(console, HangarTerminal.TYPE.block().defaultBlockState(), 3);
        MockPlayer mock = MockPlayers.join(helper, "foreign-wreck-" + NAMES.incrementAndGet());
        mock.player().setGameMode(GameType.SURVIVAL);
        found(helper, mock.player().getUUID());
        CharterId charter = Charters.charterOfOrThrow(
                        server(helper), mock.player().getUUID())
                .orElseThrow()
                .id();
        if (TestMoney.deposit(server(helper), charter, 1_000).isPresent()) {
            throw failure(helper, "the deposit should succeed");
        }
        Vec3 centre = Vec3.atCenterOf(console);
        mock.teleportTo(
                helper.getLevel(),
                new Vec3(centre.x + 1, centre.y - mock.player().getEyeHeight(), centre.z),
                0,
                0);
        Optional<Charter> mine = Charters.readableFind(server(helper), charter);
        HangarData.State hangar = HangarData.get(server(helper)).state();
        // The filter of HangarTerminal.wrecksInReach, which is private and needs a terminal action's context.
        double radius = HangarTuning.DEFAULT.wreckRadius();
        List<String> others =
                helper.getLevel().getEntitiesOfClass(PodEntity.class, new AABB(console).inflate(radius)).stream()
                        .filter(pod -> Wrecks.isWreck(pod)
                                && (hangar.founded() || !hangar.derelict().equals(Optional.of(pod.getUUID())))
                                && pod.position().distanceTo(centre) <= radius
                                && PodComponents.mayAccess(pod, mine))
                        .map(pod -> pod.getUUID() + " at " + pod.blockPosition().toShortString())
                        .toList();
        expect(
                helper,
                others.isEmpty(),
                "no wreck the console could restore may be in reach before this test's is spawned, found %s",
                others);
        PodEntity wreck = helper.spawn(PodRegistry.POD, new Vec3(1 + APART + 0.5, 2, 2.5));
        PodComponents.register(wreck, owner);
        wreck.setHull(0f);
        expect(helper, Wrecks.isWreck(wreck), "a pod at hull 0 is a wreck");
        return new Scene(mock, charter, console, wreck);
    }

    /** Runs {@code body} with the console powered, then puts the world's power back and clears the wreck. */
    private static void run(GameTestHelper helper, Scene scene, Runnable body) {
        try {
            WorldData.with(server(helper), TownPower.TYPE, TownPowers.on(), body);
        } finally {
            scene.wreck().discard();
        }
    }

    private static Optional<TerminalRefusal> restore(Scene scene) {
        return Terminals.act(scene.mock().player(), scene.console(), HangarTerminal.RESTORE_WRECK, new CompoundTag());
    }

    private static void found(GameTestHelper helper, UUID founder) {
        if (Charters.found(server(helper), founder, "Foreign Wreck " + NAMES.incrementAndGet())
                .isPresent()) {
            throw failure(helper, "founding the charter should succeed");
        }
    }

    private static long balance(GameTestHelper helper, Scene scene) {
        return Charters.readableFind(server(helper), scene.charter())
                .orElseThrow()
                .account();
    }

    private static String keyOf(Component line) {
        return line.getContents() instanceof TranslatableContents contents ? contents.getKey() : "";
    }

    private static MinecraftServer server(GameTestHelper helper) {
        return helper.getLevel().getServer();
    }
}
