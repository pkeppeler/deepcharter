package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.TerminalAnswers.expectDone;
import static io.github.pkeppeler.deepcharter.test.support.TerminalAnswers.expectRefused;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.layer.LayerItems;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.CrawlerTuning;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.wreck.CrawlerData;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for the Crawler (#713): its four seats, its size, a drill held to tier 4, its hull and its lean
 * toward heat, against a Badger with the same parts and in real lava, and its restore. What its fitter does is {@code
 * FitterSeatTest}'s. Its box is a Badger's, so what {@code ShippedChassisTest} proves of that box holds for it.
 */
public class CrawlerChassisTest {
    private static final AtomicInteger CHARTERS = new AtomicInteger();
    private static final long PRICE = 200_000;
    /** Ticks in lava, fewer than it takes to flow. */
    private static final int BURN = 15;

    @GameTest
    public void theCrawlerIsAFourByThreeBoxAndTakesADrillUpToTierFour(GameTestHelper helper) {
        CharterId charter = charter(helper);
        PodEntity crawler = helper.spawn(PodRegistry.CRAWLER, new Vec3(4, 2, 4));
        try {
            expect(
                    helper,
                    crawler.getBbWidth() == 3.9f && crawler.getBbHeight() == 2.9f,
                    "the Crawler's hitbox is 3.9 x 2.9, it is %s x %s",
                    crawler.getBbWidth(),
                    crawler.getBbHeight());
            PodComponents.register(crawler, charter);
            for (Map.Entry<ComponentTrack, Integer> works : Map.of(
                            ComponentTrack.HULL, 5, ComponentTrack.RADIATOR, 5, ComponentTrack.DRILL, 4)
                    .entrySet()) {
                ComponentTrack track = works.getKey();
                PodComponents.install(
                        crawler, ComponentItems.mint(helper.getLevel().getServer(), track, track.maxTier(), charter));
                expect(
                        helper,
                        PodComponents.effectiveTier(crawler, track) == works.getValue(),
                        "the best %s works at tier %s, it works at %s",
                        track.id(),
                        works.getValue(),
                        PodComponents.effectiveTier(crawler, track));
            }
            String serial = PodComponents.registration(crawler).orElseThrow().serial();
            expect(helper, serial.startsWith("CRAWLER-"), "a Crawler's serial starts with CRAWLER, it is %s", serial);
            helper.succeed();
        } finally {
            crawler.discard();
        }
    }

    @GameTest
    public void fourPlayersTakeItsFourSeatsAndAFifthFindsNone(GameTestHelper helper) {
        PodEntity pod = helper.spawn(PodRegistry.CRAWLER, new Vec3(4, 2, 4));
        List<MockPlayer> crew = new ArrayList<>();
        for (PodSeat seat : PodSeat.values()) {
            crew.add(MockPlayers.join(helper, "Crawler" + seat));
        }
        MockPlayer fifth = MockPlayers.join(helper, "CrawlerStowaway");
        try {
            for (PodSeat seat : PodSeat.values()) {
                MockPlayer rider = crew.get(seat.ordinal());
                expect(helper, rider.player().startRiding(pod), "the %s's seat takes a rider", seat);
                expect(
                        helper,
                        PodSeat.find(pod, rider.player()).equals(Optional.of(seat)),
                        "rider %s aboard is the %s",
                        seat.ordinal(),
                        seat);
            }
            expect(helper, !fifth.player().startRiding(pod), "a fifth player cannot board a Crawler");
            helper.succeed();
        } finally {
            pod.ejectPassengers();
            pod.discard();
        }
    }

    /** With the same hull part and the same radiator as a Badger's, at every tier a Badger takes too. */
    @GameTest
    public void itsHullIsThickerAndTakesLessHeatWithTheSameParts(GameTestHelper helper) {
        CharterId charter = charter(helper);
        PodEntity crawler = helper.spawn(PodRegistry.CRAWLER, new Vec3(4, 2, 4));
        PodEntity badger = helper.spawn(PodRegistry.BADGER, new Vec3(4, 6, 4));
        try {
            for (int tier = 0; tier <= Chassis.BADGER.tierCap(); tier++) {
                for (PodEntity pod : List.of(crawler, badger)) {
                    if (tier == 0) {
                        PodComponents.register(pod, charter);
                        continue;
                    }
                    for (ComponentTrack track : List.of(ComponentTrack.HULL, ComponentTrack.RADIATOR)) {
                        PodComponents.install(
                                pod, ComponentItems.mint(helper.getLevel().getServer(), track, tier, charter));
                    }
                }
                expect(
                        helper,
                        Math.abs(crawler.maxHull() - CrawlerTuning.DEFAULT.hullTimes() * badger.maxHull()) < 0.01f,
                        "with a tier %s hull part a Crawler has %s hull and a Badger %s",
                        tier,
                        crawler.maxHull(),
                        badger.maxHull());
                float share = PodComponents.radiatorRatio(crawler) / PodComponents.radiatorRatio(badger);
                expect(
                        helper,
                        Math.abs(share - CrawlerTuning.DEFAULT.heatShare()) < 1e-4f,
                        "with a tier %s radiator a Crawler takes %s of a Badger's heat",
                        tier,
                        share);
            }
            helper.succeed();
        } finally {
            crawler.discard();
            badger.discard();
        }
    }

    /** The hangar says "twice the hull" and "a third less harm", so the tuning has to be that. */
    @GameTest
    public void theLeansAreWhatTheHangarSays(GameTestHelper helper) {
        CrawlerTuning tuning = CrawlerTuning.DEFAULT;
        expect(
                helper,
                tuning.hullTimes() == 2f && Math.abs(tuning.heatShare() - 2 / 3f) < 0.01f,
                "reword screen.deepcharter.hangar.about.restore_crawler: the leans are %s",
                tuning);
        helper.succeed();
    }

    /** The lean, felt: a bare Crawler standing in lava loses its share of what lava takes from any other bare pod. */
    @GameTest(maxTicks = 100)
    public void lavaTakesItsShareOfABareCrawler(GameTestHelper helper) {
        for (int x = 2; x <= 5; x++) {
            for (int z = 2; z <= 5; z++) {
                helper.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
            }
        }
        PodEntity pod = helper.spawn(PodRegistry.CRAWLER, new Vec3(4, 2, 4));
        float[] before = {0f};
        helper.startSequence()
                .thenIdle(5)
                .thenExecute(() -> {
                    helper.setBlock(new BlockPos(3, 2, 3), Blocks.LAVA);
                    before[0] = pod.hull();
                })
                .thenIdle(BURN)
                .thenExecute(() -> {
                    float whole = LayerTuning.DEFAULT.lavaHullPerSecond() * BURN / 20f;
                    float share = (before[0] - pod.hull()) / whole;
                    pod.discard();
                    helper.setBlock(new BlockPos(3, 2, 3), Blocks.AIR);
                    // A tick more or less of the burn is 7 percent of it.
                    expect(
                            helper,
                            Math.abs(share - CrawlerTuning.DEFAULT.heatShare()) < 0.08f,
                            "lava took %s of what it takes from another bare pod",
                            share);
                })
                .thenSucceed();
    }

    /** A Crawler that a crew finds restores for $200,000 from the account, never on debt, and 1 Nervium; a
     * second one never does. */
    @GameTest(maxTicks = FoundingMoleHangarTest.MAX_TICKS)
    public void restoringACrawlerTakesTheMoneyAndTheNervium(GameTestHelper helper) {
        FoundingMoleHangarTest.inTheHangar(
                helper,
                before -> FoundingMoleHangarTest.withFreshWorld(helper, () -> {
                    FoundingMoleHangarTest.foundTheHangar(helper);
                    MockPlayer owner = FoundingMoleHangarTest.member(helper, "CrawlerRestorer");
                    BlockPos console = FoundingMoleHangarTest.console(helper, owner);
                    PodEntity wreck = helper.spawn(PodRegistry.CRAWLER, new Vec3(6, 2, 6));
                    wreck.damageHull(wreck.maxHull());
                    FoundingMoleHangarTest.deposit(
                            helper, owner, PRICE - 1 - FoundingMoleHangarTest.balance(helper, owner));
                    expectRefused(
                            helper,
                            FoundingMoleHangarTest.act(owner.player(), console, HangarTerminal.RESTORE_WRECK),
                            "restoring a Crawler a dollar and the Nervium short");
                    expectTold(helper, owner, "missing_money_and_catalyst.crawler");
                    FoundingMoleHangarTest.give(owner.player(), LayerItems.NERVIUM, 1);
                    expectRefused(
                            helper,
                            FoundingMoleHangarTest.act(owner.player(), console, HangarTerminal.RESTORE_WRECK),
                            "restoring a Crawler a dollar short");
                    expectTold(helper, owner, "insufficient_funds");
                    expect(
                            helper,
                            FoundingMoleHangarTest.count(owner.player(), LayerItems.NERVIUM) == 1,
                            "a restore refused for a dollar takes the Nervium");
                    owner.player().getInventory().clearContent();
                    expect(
                            helper,
                            Wrecks.isWreck(wreck) && FoundingMoleHangarTest.balance(helper, owner) == PRICE - 1,
                            "a refused restore spends nothing and leaves the wreck: balance %s",
                            FoundingMoleHangarTest.balance(helper, owner));
                    FoundingMoleHangarTest.deposit(helper, owner, 1);
                    expectRefused(
                            helper,
                            FoundingMoleHangarTest.act(owner.player(), console, HangarTerminal.RESTORE_WRECK),
                            "restoring a Crawler with no Nervium");
                    expectTold(helper, owner, "missing_catalyst.crawler");
                    expect(
                            helper,
                            Wrecks.isWreck(wreck) && FoundingMoleHangarTest.balance(helper, owner) == PRICE,
                            "a refused restore spends nothing");
                    FoundingMoleHangarTest.give(owner.player(), LayerItems.NERVIUM, 2);
                    WorldData.with(
                            helper.getLevel().getServer(),
                            CrawlerData.TYPE,
                            CrawlerData.CODEC
                                    .parse(NbtOps.INSTANCE, UnreadableChecks.futureData())
                                    .getOrThrow(),
                            () -> expectRefused(
                                    helper,
                                    FoundingMoleHangarTest.act(owner.player(), console, HangarTerminal.RESTORE_WRECK),
                                    "restoring a Crawler while nobody can tell who has had one"));
                    expectDone(
                            helper,
                            FoundingMoleHangarTest.act(owner.player(), console, HangarTerminal.RESTORE_WRECK),
                            "restoring the Crawler");
                    expect(
                            helper,
                            !Wrecks.isWreck(wreck)
                                    && FoundingMoleHangarTest.balance(helper, owner) == 0
                                    && FoundingMoleHangarTest.count(owner.player(), LayerItems.NERVIUM) == 1,
                            "it is whole, the money and one Nervium are gone: balance %s, %s in the pack",
                            FoundingMoleHangarTest.balance(helper, owner),
                            FoundingMoleHangarTest.count(owner.player(), LayerItems.NERVIUM));
                    wreck.discard();
                    PodEntity another = helper.spawn(PodRegistry.CRAWLER, new Vec3(6, 2, 6));
                    another.damageHull(another.maxHull());
                    FoundingMoleHangarTest.deposit(helper, owner, PRICE);
                    expectRefused(
                            helper,
                            FoundingMoleHangarTest.act(owner.player(), console, HangarTerminal.RESTORE_WRECK),
                            "restoring a second Crawler");
                    another.discard();
                    FoundingMoleHangarTest.clearFloor(helper);
                    helper.succeed();
                }));
    }

    private static void expectTold(GameTestHelper helper, MockPlayer player, String refusal) {
        player.readSent();
        expect(
                helper,
                !player.actionBarMessages().isEmpty()
                        && player.actionBarMessages().getLast().getContents() instanceof TranslatableContents said
                        && said.getKey().equals("deepcharter.hangar.refusal." + refusal),
                "they are told %s, not %s",
                player.actionBarMessages(),
                refusal);
    }

    private static CharterId charter(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        UUID founder = UUID.randomUUID();
        if (Charters.found(server, founder, "Crawler " + CHARTERS.incrementAndGet())
                .isPresent()) {
            throw failure(helper, "founding a charter should succeed");
        }
        return Charters.charterOfOrThrow(server, founder).orElseThrow().id();
    }
}
