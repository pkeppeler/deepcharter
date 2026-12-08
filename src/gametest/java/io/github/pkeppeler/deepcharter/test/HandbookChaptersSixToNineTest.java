package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import com.google.gson.JsonObject;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterData;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.colony.ColonyTuning;
import io.github.pkeppeler.deepcharter.handbook.Directives;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapter;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapters;
import io.github.pkeppeler.deepcharter.handbook.HandbookProgress;
import io.github.pkeppeler.deepcharter.handbook.HandbookProgressData;
import io.github.pkeppeler.deepcharter.handbook.HandbookTriggers;
import io.github.pkeppeler.deepcharter.handbook.HandbookTuning;
import io.github.pkeppeler.deepcharter.handbook.HandbookVisibility;
import io.github.pkeppeler.deepcharter.hangar.HangarEvents;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.layer.BreachEvents;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.market.OreProcessor;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.repair.RepairStation;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice;
import io.github.pkeppeler.deepcharter.scanner.ScannerRegistry;
import io.github.pkeppeler.deepcharter.terminal.RepairState;
import io.github.pkeppeler.deepcharter.terminal.TerminalBlock;
import io.github.pkeppeler.deepcharter.terminal.TerminalEvents;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.UseEntity;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeEvents;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeTerminal;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for #84: chapters 6 to 9 and their directives are pinned, their text is the lore canon word for word, and a
 * scripted run by a two-player charter completes the four chapters in order, the directives fired from the events of the game.
 * Each trigger has its negatives: the wrong actor, the wrong charter, no charter, and the wrong thing done.
 */
public class HandbookChaptersSixToNineTest {
    /** The column the layer 1 and layer 2 parts stage at; {@code TestSiteTable} claims it. */
    private static final int SITE = 13_000;

    private static final BlockPos TERMINAL = new BlockPos(0, 1, 0);

    /** Chapter 6's craft step, under the id it had in chapter 1 (#1431). */
    private static final String CRAFT_SCANNER = "deepcharter:handbook/welcome/craft_scanner";

    /**
     * The permanent ids of chapters 6 to 9: a world's saved progress names these directives. Chapter 6's first step
     * kept the id it had in chapter 1 when it moved here (#1431, ADR 0133).
     */
    private static final Map<String, List<String>> PINNED = Map.of(
            "deepcharter:seeing_below",
                    List.of(
                            CRAFT_SCANNER,
                            "deepcharter:handbook/seeing_below/install_scanner",
                            "deepcharter:handbook/seeing_below/find_ore"),
            "deepcharter:staying_safe",
                    List.of(
                            "deepcharter:handbook/staying_safe/repair_hull",
                            "deepcharter:handbook/staying_safe/fit_hopper",
                            "deepcharter:handbook/staying_safe/fuse_brick",
                            "deepcharter:handbook/staying_safe/line_slab",
                            "deepcharter:handbook/staying_safe/reach_deep_claim"),
            "deepcharter:first_breach", List.of("deepcharter:handbook/first_breach/breach_workings"),
            "deepcharter:company_property",
                    List.of(
                            "deepcharter:handbook/company_property/find_prospector",
                            "deepcharter:handbook/company_property/tow_prospector",
                            "deepcharter:handbook/company_property/restore_prospector",
                            "deepcharter:handbook/company_property/reach_workings_floor"));

    private static final List<String> ORDER = List.of(
            "deepcharter:seeing_below",
            "deepcharter:staying_safe",
            "deepcharter:first_breach",
            "deepcharter:company_property");

    /** The canon (docs/lore/handbook.md on PR 34), markdown stripped. */
    private static final Map<String, String> CANON = new LinkedHashMap<>();

    static {
        String base = "deepcharter.handbook.chapter.deepcharter.";
        CANON.put(base + "seeing_below.title", "Seeing Below");
        CANON.put(
                base + "seeing_below.text.1",
                "Your scanner shows a slice of the ground around your pod, so you can find ore before you dig for it. Better scanners see farther and show more. The cockpit window shows the middle of the wider scans; the full view shows all of a scan. Tiers 4 and 5 wait for a pod not yet found. Hazards that can't be seen with the eye will show on higher-tier scanners. You can craft your first scanner unit before you reach this chapter, so your early runs need not be blind. Where the cells are small, each ore shows as a dot of its own colour. A tier 2 scanner glints at finds buried in the rock, and a tier 3 names them; dig sideways for them and sell them at the ore processor, or keep them for their set. Stand a plinth on the colony's pad and place one of each of a layer's six finds on it, for good: the whole charter shares it, and a whole set pays a reward the handbook's Notes describe. Small sealed caves hold Company deep crates; a tier 2 scanner glints cyan at them. Dig to one, and break the crate open; slips and spare units lie inside. A survey slip from a deep crate marks a find on your scanner, whatever its tier.");
        CANON.put(base + "seeing_below.margin", "If a shape on the scanner moves, it isn't ore. —R.");
        CANON.put(
                "deepcharter.handbook.directive.welcome.craft_scanner",
                "Craft a scanner unit from iron, copper and redstone.");
        CANON.put("deepcharter.handbook.directive.seeing_below.install_scanner", "Install a scanner.");
        CANON.put("deepcharter.handbook.directive.seeing_below.find_ore", "Find ore with the scanner.");
        CANON.put(base + "staying_safe.title", "Staying Safe on the Claim");
        CANON.put(
                base + "staying_safe.text.1",
                "The Claim is the friendliest ground we have, but it isn't harmless. Watch for undiggable rock, lava you can see, gas pockets you can't, hard landings and your colleagues. Two of your charter's pods that meet faster than a safe landing both lose hull. In a shared bore, go down one side and up the other. Your hull takes the damage, so repair it at the colony. When it runs low, a falling whoop sounds at any depth, faster as it empties. Accidents happen! The Continuity Plan returns you to work at no cost to you.");
        CANON.put(base + "staying_safe.margin", "Not listed: what's in the Workings. —R.");
        CANON.put("deepcharter.handbook.directive.staying_safe.repair_hull", "Repair your hull at the colony.");
        CANON.put("deepcharter.handbook.directive.staying_safe.reach_deep_claim", "Reach the Deep Claim.");
        // #1667: the lava loop, a step at a time, before the Deep Claim where lava starts.
        CANON.put("deepcharter.handbook.directive.staying_safe.fit_hopper", "Fit a spoil hopper to your pod.");
        CANON.put(
                "deepcharter.handbook.directive.staying_safe.fuse_brick",
                "Fuse spoil into slag brick at the ore processor.");
        CANON.put("deepcharter.handbook.directive.staying_safe.line_slab", "Line a slab with slag brick.");
        CANON.put(base + "first_breach.title", "Your First Breach");
        CANON.put(
                base + "first_breach.text.1",
                "At the floor of the Claim you'll meet a breach: a hard crust between layers. Any drill can get through, slowly, and it's hard on the hull and the heat. Top up your fuel and repair your hull first. On the other side are the Old Workings, Prosperity's original mine levels and a proud part of our heritage.");
        CANON.put(base + "first_breach.margin", "Every breach is a door. We didn't put the doors there. —R.");
        CANON.put("deepcharter.handbook.directive.first_breach.breach_workings", "Breach into the Old Workings.");
        CANON.put(base + "company_property.title", "Recovering Company Property");
        CANON.put(
                base + "company_property.text.1",
                "Somewhere in the Old Workings lies the Prospector, a two-seat pod that went missing some years ago. Find her, tow her home and restore her, and she's yours to fly. Restoring her costs $2,500 and one Einsteinium. Her crew left theirs in the locker in her bay, so take it before you tow her; the repair station's Supplies tab sells more. Towing takes a tow cable: six iron around a lead. A lead takes five string, and the salvage cloth in lockers and crates spins into string. She has a navigator's seat, so bring a friend! Once she's restored, park her and your Mole within 24 blocks of the hangar console, with nobody aboard, and press Move Parts: your better parts move over to her, and the ones they replace go back to the Mole. Then take her down to the floor of the Workings. You've earned it.");
        CANON.put(
                base + "company_property.text.2",
                "The Prospector isn't the only pod the Company misses. In CY 20 the Badger's crew of three walked down"
                        + " into the Fungal Hollows and left her in the Quiet, the deepest and stillest of its halls. She"
                        + " seats three, with a place for an operator, and bores four wide. Find her, tow her home and"
                        + " restore her, and she's yours: the hangar console lists her price. Personnel asks that you bring"
                        + " back the pod, not the crew.");
        CANON.put(base + "company_property.text.1.margin", "If you hear the song and there's no radio, leave. —R.");
        CANON.put(
                base + "company_property.margin",
                "Ines's pod. Read her log, then decide if you still want the job. —R.");
        CANON.put("deepcharter.handbook.directive.company_property.find_prospector", "Find the Prospector.");
        CANON.put(
                "deepcharter.handbook.directive.company_property.tow_prospector", "Tow the Prospector to the colony.");
        CANON.put("deepcharter.handbook.directive.company_property.restore_prospector", "Restore the Prospector.");
        CANON.put(
                "deepcharter.handbook.directive.company_property.reach_workings_floor",
                "Reach the floor of the Old Workings.");
    }

    private static String directive(String chapter, String name) {
        return HandbookChaptersOneToFiveTest.directive(chapter, name);
    }

    private static Identifier id(String id) {
        return Identifier.parse(id);
    }

    /** Every directive of the chapters before {@code chapters + 1}, and any {@code extra}. */
    private static Set<String> through(int chapters, String... extra) {
        Set<String> directives = new LinkedHashSet<>();
        List<String> order = new ArrayList<>(HandbookChaptersOneToFiveTest.ORDER);
        order.addAll(ORDER);
        for (int index = 0; index < chapters; index++) {
            directives.addAll(
                    HandbookChaptersOneToFiveTest.PINNED.getOrDefault(order.get(index), PINNED.get(order.get(index))));
        }
        directives.addAll(List.of(extra));
        return directives;
    }

    /** A Y inside zone {@code index} of the layer (0 is the top third, 2 the bottom). */
    private static double zoneY(ServerLevel level, int layer, int index) {
        LayerChain.Band band = TestLayers.band(level, layer);
        Zones.Span span = Zones.span(band.minY(), band.height(), index);
        return span.low() + span.size() / 2.0;
    }

    private static PodEntity podIn(GameTestHelper helper, ServerLevel level, EntityType<PodEntity> type, Vec3 at) {
        PodEntity pod = TestEntities.create(type, level, EntitySpawnReason.TRIGGERED);
        expect(helper, pod != null, "the pod should be made");
        pod.setPos(at);
        expect(helper, level.addFreshEntity(pod), "the world should accept the pod at %s", at);
        return pod;
    }

    private static void poll(PodEntity pod) {
        pod.tickCount = 0;
        PodEvents.AFTER_TICK.invoker().afterTick(pod);
    }

    private static Set<Identifier> completed(MinecraftServer server, MockPlayer mock) {
        return HandbookChaptersOneToFiveTest.completed(server, mock.player());
    }

    private static void expectNothingNew(
            GameTestHelper helper, MinecraftServer server, String step, MockPlayer mock, Set<Identifier> before) {
        expect(
                helper,
                before.equals(completed(server, mock)),
                "after %s nothing should complete for %s, it has %s from %s",
                step,
                mock.player().getGameProfile().name(),
                completed(server, mock),
                before);
    }

    /**
     * The credit for towing the Prospector home, with the reason when it is missing (#669: it was missing twice on CI and never
     * locally). It names each condition of {@code HandbookTriggers.towedProspector} that is false, then the values behind them.
     */
    private static void expectTowCredited(
            GameTestHelper helper,
            MinecraftServer server,
            ServerPlayer pilot,
            PodEntity towed,
            PodEntity tower,
            ColonySite.Placed colony,
            Vec3 positionBeforePoll) {
        Identifier tow = id(directive("company_property", "tow_prospector"));
        if (HandbookProgress.completedFor(server, pilot.getUUID()).contains(tow)) {
            return;
        }
        List<String> falseConditions = new ArrayList<>();
        if (PodTowing.tower(towed).isEmpty()) {
            falseConditions.add("no tower (PodTowing.tower(towed) is empty)");
        }
        int half = ColonyTuning.DEFAULT.padSize() / 2;
        if (!HandbookTriggers.inColony(towed, colony)) {
            falseConditions.add("the towed pod is not in the colony");
        }
        boolean playerRides = tower.getPassengers().stream().anyMatch(rider -> rider instanceof ServerPlayer);
        if (!playerRides) {
            falseConditions.add("no ServerPlayer passenger on the tower");
        }
        throw helper.assertionException(
                "polling the towed Prospector credited nobody. False conditions: %s. Towed at %s before the poll and %s after it (the poll runs follow too), in %s (isTowed=%s), "
                        + "pad centre %s (half %s, ground %s, clear height %s), tower at %s (seen by the world=%s, "
                        + "on a ticking chunk=%s), riders %s, pilot alive=%s in %s",
                falseConditions.isEmpty()
                        ? "none of the three (so the listener did not run, or ran earlier)"
                        : falseConditions,
                positionBeforePoll,
                towed.position(),
                towed.level().dimension().identifier(),
                PodTowing.isTowed(towed),
                colony.center(),
                half,
                colony.groundY(),
                ColonyTuning.DEFAULT.clearHeight(),
                tower.position(),
                server.overworld().getEntity(tower.getUUID()) != null,
                server.overworld().isPositionEntityTicking(tower.blockPosition()),
                tower.getPassengers(),
                pilot.isAlive(),
                pilot.level().dimension().identifier());
    }

    private static Set<String> with(Set<String> base, String... more) {
        Set<String> directives = new LinkedHashSet<>(base);
        directives.addAll(List.of(more));
        return directives;
    }

    /**
     * Takes away the gold ore a test set over its pod. The scripted run's scanner reads blocks well past its own
     * structure, so ore left in a neighbour's would be ore it finds.
     */
    private static void clearGoldOre(GameTestHelper helper) {
        AABB bounds = helper.getBounds();
        for (BlockPos pos : BlockPos.betweenClosed(
                (int) Math.floor(bounds.minX),
                (int) Math.floor(bounds.minY),
                (int) Math.floor(bounds.minZ),
                (int) Math.ceil(bounds.maxX) - 1,
                (int) Math.ceil(bounds.maxY) - 1,
                (int) Math.ceil(bounds.maxZ) - 1)) {
            if (helper.getLevel().getBlockState(pos).is(Blocks.GOLD_ORE)) {
                // room-carver: removes a block this test placed itself in the overworld test structure, not layer rock
                helper.getLevel().setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
            }
        }
    }

    private static MockPlayer charterMember(GameTestHelper helper, String name) {
        MockPlayer mock = MockPlayers.join(helper, name);
        HandbookChaptersOneToFiveTest.foundCharter(helper, helper.getLevel().getServer(), mock);
        return mock;
    }

    @GameTest
    public void chaptersSixToNineAndTheirDirectivesArePinnedAfterTheFirstFive(GameTestHelper helper) {
        Map<String, HandbookChapter> chapters =
                HandbookChaptersOneToFiveTest.shipped(helper.getLevel().getServer());
        List<String> keys = new ArrayList<>(chapters.keySet());
        expect(
                helper,
                keys.size() == 9 && keys.subList(5, 9).equals(ORDER),
                "chapters 6 to 9 should be %s, after the first five; the handbook has %s",
                ORDER,
                keys);
        int order = 6;
        for (String chapter : ORDER) {
            HandbookChapter shipped =
                    Objects.requireNonNull(chapters.get(chapter), () -> "no shipped chapter " + chapter);
            List<String> directives = HandbookChaptersOneToFiveTest.directivesOf(shipped);
            List<String> pinned =
                    Objects.requireNonNull(PINNED.get(chapter), () -> "no pinned directives for " + chapter);
            expect(
                    helper,
                    shipped.order() == order && directives.equals(pinned),
                    "chapter %s should be number %s with directives %s, got %s with %s",
                    chapter,
                    order,
                    pinned,
                    shipped.order(),
                    directives);
            order++;
        }
        helper.succeed();
    }

    /**
     * #1431: the craft step moved from chapter 1 to chapter 6 under its old id, so saved progress needs no carry. A
     * crew that crafted the scanner in chapter 1 finds it done in chapter 6 and is on the fitting; a crew that had done
     * the rest of chapter 1 but not the scanner has finished chapter 1; and a crew past chapter 5 with no scanner is on
     * it.
     */
    @GameTest
    public void savedProgressFromBeforeTheMoveReadsTheCraftStepInChapterSix(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        String chapterTwo = "deepcharter:handbook/back_online/repair_fuel_pump";
        Set<String> oldChapterOne = new LinkedHashSet<>(through(1));
        oldChapterOne.add(CRAFT_SCANNER);
        expectCurrentStep(helper, server, oldChapterOne, chapterTwo, "chapter 1 done with the scanner");
        expectCurrentStep(helper, server, through(1), chapterTwo, "chapter 1 without the scanner");
        expectCurrentStep(
                helper,
                server,
                through(5, CRAFT_SCANNER),
                "deepcharter:handbook/seeing_below/install_scanner",
                "a scanner crafted before chapter 6");
        expectCurrentStep(helper, server, through(5), CRAFT_SCANNER, "chapter 5 done with no scanner");
        helper.succeed();
    }

    private static void expectCurrentStep(
            GameTestHelper helper, MinecraftServer server, Set<String> completed, String expected, String what) {
        Set<Identifier> done = new LinkedHashSet<>();
        completed.forEach(directive -> done.add(id(directive)));
        // the test pack's sample chapter counts as done
        HandbookChapters.directivesOrEmpty(server).stream()
                .filter(directive -> directive.getPath().startsWith("handbook/sample/"))
                .forEach(done::add);
        String current = HandbookChapters.current(server, done)
                .map(entry -> entry.id().toString())
                .orElse("none");
        expect(helper, current.equals(expected), "%s should leave the crew on %s, got %s", what, expected, current);
    }

    /**
     * The margin note that teaches the warning in the dark (#861) is beside the Prospector's paragraph, on the page a player reads once the
     * breach into the Old Workings is made, which is where the wrecks are, and not before.
     */
    @GameTest
    public void theSongsMarginNoteOpensWithTheProspectorsChapterAfterTheBreachAndNotBefore(GameTestHelper helper) {
        JsonObject lang = HandbookChaptersOneToFiveTest.lang();
        String key = "deepcharter.handbook.chapter.deepcharter.company_property.text.1.margin";
        expect(helper, lang.has(key), "the language file should have %s", key);
        expect(
                helper,
                lang.get(key).getAsString().equals("If you hear the song and there's no radio, leave. —R."),
                "the margin note should be verbatim, got %s",
                lang.get(key).getAsString());
        expect(
                helper,
                lang.has("deepcharter.handbook.chapter.deepcharter.company_property.text.1"),
                "the margin is beside a text page, which needs a text.1");
        List<List<Identifier>> chapters = new ArrayList<>();
        for (String chapter : ORDER) {
            chapters.add(Objects.requireNonNull(PINNED.get(chapter)).stream()
                    .map(Identifier::parse)
                    .toList());
        }
        int prospector = ORDER.indexOf("deepcharter:company_property");
        Set<Identifier> done = new LinkedHashSet<>();
        for (int i = 0; i < prospector - 1; i++) {
            done.addAll(chapters.get(i));
        }
        expect(
                helper,
                HandbookVisibility.of(chapters, done).get(prospector) != HandbookVisibility.FULL,
                "the Prospector's chapter (and its text pages) open before the breach into the Workings is made");
        done.addAll(chapters.get(prospector - 1));
        expect(
                helper,
                HandbookVisibility.of(chapters, done).get(prospector) == HandbookVisibility.FULL,
                "the Prospector's chapter did not open once the breach into the Workings was made");
        helper.succeed();
    }

    /** The chapter text, its margin notes and its directive lines are the canon, word for word, and the end page follows unchanged. */
    @GameTest
    public void theTextOfChaptersSixToNineIsTheCanonWordForWord(GameTestHelper helper) {
        JsonObject lang = HandbookChaptersOneToFiveTest.lang();
        CANON.forEach((key, text) -> {
            expect(helper, lang.has(key), "the language file should have %s", key);
            expect(
                    helper,
                    lang.get(key).getAsString().equals(text),
                    "%s should be the canon %s, got %s",
                    key,
                    text,
                    lang.get(key).getAsString());
        });
        // The end page and its margin note shipped with chapters 1 to 5 and stay as they were.
        expect(
                helper,
                lang.get("deepcharter.handbook.appendix.restricted")
                        .getAsString()
                        .equals("Further documentation is restricted to Senior Personnel."),
                "the end page should still read as the canon");
        expect(
                helper,
                lang.get("deepcharter.handbook.appendix.margin")
                        .getAsString()
                        .equals("Nobody's ever been promoted. —R."),
                "the end page's margin note should still read as the canon");
        expect(
                helper,
                lang.get("deepcharter.handbook.appendix.heading").getAsString().equals("END OF CHAPTERS"),
                "the end page's heading should be unchanged");
        helper.succeed();
    }

    /**
     * The scripted run: two players on one charter do what each chapter asks, and the chapters complete one after the other, for both
     * of them at each step. The scanner is fitted from the unit chapter 1 crafted and the hull repaired at the repair station, through the
     * real terminal actions; the breach crossing and the restore are the events those features fire (a real crossing is
     * {@code BreachCrossingTest}'s, a real restore is the next test's), and the pods and the players are really in the layers.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aTwoPlayerCharterCompletesChaptersSixToNineInOrder(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerLevel one = TestLayers.level(server, 1);
        ServerLevel two = TestLayers.level(server, 2);
        AtomicInteger ready = new AtomicInteger();
        Runnable arrived = () -> {
            if (ready.incrementAndGet() == 2) {
                runTheChapters(helper, server, one, two);
            }
        };
        FarChunks.awaitEntityTicking(
                helper, one, BlockPos.containing(SITE + 0.5, zoneY(one, 1, 2), SITE + 0.5), arrived);
        FarChunks.awaitEntityTicking(
                helper, two, BlockPos.containing(SITE + 0.5, zoneY(two, 2, 2), SITE + 0.5), arrived);
    }

    private static void runTheChapters(
            GameTestHelper helper, MinecraftServer server, ServerLevel one, ServerLevel two) {
        WorldData.with(
                server,
                RepairState.TYPE,
                HandbookChaptersOneToFiveTest.repairedFor(
                        TerminalTypes.FUEL_PUMP,
                        TerminalTypes.ORE_PROCESSOR,
                        TerminalTypes.UPGRADE_TERMINAL,
                        TerminalTypes.REPAIR_STATION),
                () -> {
                    List<PodEntity> pods = new ArrayList<>();
                    BlockPos terminal = helper.absolutePos(TERMINAL);
                    MockPlayer director = MockPlayers.join(helper, "Director");
                    MockPlayer crew = MockPlayers.join(helper, "Crew");
                    MockPlayer drifter = MockPlayers.join(helper, "Drifter");
                    MockPlayer rival = charterMember(helper, "Rival");
                    try {
                        ServerPlayer first = director.player();
                        ServerPlayer second = crew.player();
                        for (MockPlayer mock : List.of(director, crew, drifter)) {
                            mock.player().setGameMode(GameType.SURVIVAL);
                        }
                        HandbookChaptersOneToFiveTest.foundCharter(helper, server, director);
                        CharterId charter = Charters.charterOfOrThrow(server, first.getUUID())
                                .orElseThrow()
                                .id();
                        expect(
                                helper,
                                Charters.apply(server, second.getUUID(), charter)
                                                .isEmpty()
                                        && Charters.approve(server, first.getUUID(), second.getUUID())
                                                .isEmpty()
                                        && Charters.deposit(server, charter, 20_000)
                                                .isEmpty(),
                                "the second player should join the charter, which is then funded");
                        List<ServerPlayer> both = List.of(first, second);
                        // Chapters 1 to 5 are done by their own test; here they are done so that chapter 6 is the one
                        // the crew is on.
                        for (Item item : List.of(
                                HandbookChaptersOneToFiveTest.ours("fungal_stalk"),
                                Items.CRAFTING_TABLE,
                                Items.STONE_AXE,
                                HandbookChaptersOneToFiveTest.ours("scrap_iron"),
                                Items.CHARCOAL,
                                Items.IRON_INGOT,
                                Items.TORCH)) {
                            HandbookChaptersOneToFiveTest.give(first, item);
                        }
                        for (String directive : through(5)) {
                            if (!directive.contains("/welcome/")) {
                                Directives.fire(first, id(directive));
                            }
                        }
                        HandbookChaptersOneToFiveTest.expectCompleted(
                                helper, server, "chapters 1 to 5", both, through(5));
                        HandbookChaptersOneToFiveTest.expectRoadAt(helper, server, first, 5);
                        HandbookChaptersOneToFiveTest.stand(helper, director, terminal);
                        HandbookChaptersOneToFiveTest.stand(helper, crew, terminal);

                        // Chapter 6: a scanner unit is crafted and fitted to the Mole, then finds ore.
                        PodEntity mole = helper.spawn(PodRegistry.POD, 2, 1, 2);
                        pods.add(mole);
                        PodComponents.register(mole, charter);
                        mole.setPos(Vec3.atBottomCenterOf(terminal).add(2, 0, 2));
                        TerminalBlock.place(
                                helper.getLevel(),
                                terminal,
                                TerminalTypes.UPGRADE_TERMINAL.block().defaultBlockState(),
                                3);
                        CompoundTag args = new CompoundTag();
                        args.putString(UpgradeTerminal.TRACK_KEY, ComponentTrack.HULL.id());
                        args.putInt(UpgradeTerminal.TIER_KEY, 2); // tier 1 is crafted and not sold (#536)
                        // Tier 2 is sold over the crafted tier 1 (#1610).
                        PodComponents.install(mole, ComponentItems.mint(server, ComponentTrack.HULL, 1, charter));
                        HandbookChaptersOneToFiveTest.expectDone(
                                helper, Terminals.act(first, terminal, UpgradeTerminal.BUY, args), "buying a hull");
                        HandbookChaptersOneToFiveTest.expectCompleted(
                                helper, server, "buying a part that is not a scanner", both, through(5));
                        // The scanner is crafted here, beside the fitting, not in chapter 1 (#1431).
                        HandbookChaptersOneToFiveTest.give(first, ScannerRegistry.SCANNER_UNIT);
                        HandbookChaptersOneToFiveTest.expectCompleted(
                                helper, server, "crafting a scanner unit", both, through(5, CRAFT_SCANNER));
                        first.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ScannerRegistry.SCANNER_UNIT));
                        expect(
                                helper,
                                UseEntity.on(first, mole.level(), InteractionHand.MAIN_HAND, mole)
                                        .consumesAction(),
                                "the scanner unit should fit the Mole");
                        HandbookChaptersOneToFiveTest.expectCompleted(
                                helper,
                                server,
                                "fitting a scanner",
                                both,
                                through(5, CRAFT_SCANNER, directive("seeing_below", "install_scanner")));
                        BlockPos ore = mole.blockPosition().above(2);
                        helper.getLevel().setBlock(ore, Blocks.GOLD_ORE.defaultBlockState(), 3);
                        poll(mole);
                        HandbookChaptersOneToFiveTest.expectCompleted(
                                helper,
                                server,
                                "a scanner nobody is flying",
                                both,
                                through(5, CRAFT_SCANNER, directive("seeing_below", "install_scanner")));
                        expect(helper, first.startRiding(mole, true, false), "the player should board the Mole");
                        // room-carver: removes a block this test placed itself in the overworld test structure, not
                        // layer rock
                        helper.getLevel().setBlock(ore, Blocks.AIR.defaultBlockState(), 3);
                        poll(mole);
                        HandbookChaptersOneToFiveTest.expectCompleted(
                                helper,
                                server,
                                "flying a scanner with no ore in view",
                                both,
                                through(5, CRAFT_SCANNER, directive("seeing_below", "install_scanner")));
                        helper.getLevel().setBlock(ore, Blocks.GOLD_ORE.defaultBlockState(), 3);
                        poll(mole);
                        HandbookChaptersOneToFiveTest.expectCompleted(helper, server, "chapter 6", both, through(6));
                        // room-carver: removes a block this test placed itself in the overworld test structure, not
                        // layer rock
                        helper.getLevel().setBlock(ore, Blocks.AIR.defaultBlockState(), 3);
                        HandbookChaptersOneToFiveTest.expectRoadAt(helper, server, second, 6);

                        // Chapter 7: the hull is repaired at the station, and the crew reaches the Deep Claim.
                        first.stopRiding();
                        HandbookChaptersOneToFiveTest.stand(helper, director, terminal);
                        TerminalBlock.place(
                                helper.getLevel(),
                                terminal,
                                TerminalTypes.REPAIR_STATION.block().defaultBlockState(),
                                3);
                        mole.damageHull(mole.maxHull() / 2);
                        HandbookChaptersOneToFiveTest.expectDone(
                                helper,
                                Terminals.act(first, terminal, RepairStation.REPAIR_TOTAL, new CompoundTag()),
                                "repairing the hull");
                        HandbookChaptersOneToFiveTest.expectCompleted(
                                helper,
                                server,
                                "the hull repair",
                                both,
                                through(6, directive("staying_safe", "repair_hull")));

                        // The lava loop (#1667): fit the hopper, fuse a brick, line a slab. Each deed's neighbour does
                        // nothing: a hull bought, ore sold, and a pod with brick that has laid none.
                        UpgradeEvents.FITTED.invoker().onFitted(server, first, mole, ComponentTrack.HULL, 1);
                        TerminalEvents.ACTED
                                .invoker()
                                .onActed(server, TerminalTypes.ORE_PROCESSOR, first, OreProcessor.SELL_CARGO);
                        PodLining.modify(mole, state -> new PodLining.State(0, 4, 0, false, false));
                        expect(helper, first.startRiding(mole, true, false), "the player should board the Mole");
                        poll(mole);
                        HandbookChaptersOneToFiveTest.expectCompleted(
                                helper,
                                server,
                                "the lava loop's neighbours",
                                both,
                                through(6, directive("staying_safe", "repair_hull")));
                        first.stopRiding();
                        first.setItemInHand(
                                InteractionHand.MAIN_HAND,
                                new ItemStack(HandbookChaptersOneToFiveTest.ours("spoil_hopper_unit")));
                        expect(
                                helper,
                                UseEntity.on(first, mole.level(), InteractionHand.MAIN_HAND, mole)
                                        .consumesAction(),
                                "the spoil hopper unit should fit the Mole");
                        TerminalEvents.ACTED
                                .invoker()
                                .onActed(server, TerminalTypes.ORE_PROCESSOR, first, OreProcessor.FUSE_SPOIL);
                        PodLining.modify(mole, state -> new PodLining.State(0, 3, 1, false, false));
                        expect(helper, first.startRiding(mole, true, false), "the player should board the Mole");
                        poll(mole);
                        first.stopRiding();
                        Set<String> lavaLoop = through(
                                6,
                                directive("staying_safe", "repair_hull"),
                                directive("staying_safe", "fit_hopper"),
                                directive("staying_safe", "fuse_brick"),
                                directive("staying_safe", "line_slab"));
                        HandbookChaptersOneToFiveTest.expectCompleted(helper, server, "the lava loop", both, lavaLoop);
                        HandbookTriggers.pollPlayer(server, first);
                        HandbookChaptersOneToFiveTest.expectCompleted(
                                helper, server, "standing on the surface", both, lavaLoop);
                        director.teleportTo(one, new Vec3(SITE + 0.5, zoneY(one, 1, 0), SITE + 0.5), 0, 0);
                        HandbookTriggers.pollPlayer(server, first);
                        HandbookChaptersOneToFiveTest.expectCompleted(
                                helper, server, "the top of the Claim", both, lavaLoop);
                        director.teleportTo(one, new Vec3(SITE + 0.5, zoneY(one, 1, 2), SITE + 0.5), 0, 0);
                        HandbookTriggers.pollPlayer(server, first);
                        HandbookChaptersOneToFiveTest.expectCompleted(helper, server, "chapter 7", both, through(7));
                        HandbookChaptersOneToFiveTest.expectRoadAt(helper, server, second, 7);

                        // Chapter 8: the first breach, from the Claim into the Old Workings.
                        BreachEvents.CROSSED.invoker().onCrossed(first, two, one, 2, 1);
                        BreachEvents.CROSSED.invoker().onCrossed(first, two, two, 2, 3);
                        PodEntity carried =
                                podIn(helper, one, PodRegistry.POD, new Vec3(SITE + 0.5, zoneY(one, 1, 2), SITE + 0.5));
                        pods.add(carried);
                        BreachEvents.CROSSED.invoker().onCrossed(carried, one, two, 1, 2);
                        BreachEvents.CROSSED.invoker().onCrossed(drifter.player(), one, two, 1, 2);
                        HandbookChaptersOneToFiveTest.expectCompleted(
                                helper,
                                server,
                                "a crossing that is not the first descent by a player of the charter",
                                both,
                                through(7));
                        BreachEvents.CROSSED.invoker().onCrossed(first, one, two, 1, 2);
                        director.teleportTo(two, new Vec3(SITE + 0.5, zoneY(two, 2, 0), SITE + 0.5), 0, 0);
                        HandbookChaptersOneToFiveTest.expectCompleted(helper, server, "chapter 8", both, through(8));
                        HandbookChaptersOneToFiveTest.expectRoadAt(helper, server, second, 8);

                        // Chapter 9: find the Prospector in the Workings, tow it to the colony, restore it, and take it
                        // to the floor.
                        director.teleportTo(two, new Vec3(SITE + 0.5, zoneY(two, 2, 2), SITE + 0.5), 0, 0);
                        double near = HandbookTuning.DEFAULT.findProspectorBlocks() / 2.0;
                        double far = HandbookTuning.DEFAULT.findProspectorBlocks() + 6.0;
                        PodEntity farWreck = podIn(
                                helper,
                                two,
                                PodRegistry.PROSPECTOR,
                                new Vec3(SITE + 0.5 + far, zoneY(two, 2, 2), SITE + 0.5));
                        PodEntity workingProspector = podIn(
                                helper,
                                two,
                                PodRegistry.PROSPECTOR,
                                new Vec3(SITE + 0.5 + near, zoneY(two, 2, 2), SITE + 0.5));
                        PodEntity moleWreck = podIn(
                                helper,
                                two,
                                PodRegistry.POD,
                                new Vec3(SITE + 0.5, zoneY(two, 2, 2), SITE + 0.5 + near));
                        pods.addAll(List.of(farWreck, workingProspector, moleWreck));
                        farWreck.damageHull(farWreck.maxHull());
                        moleWreck.damageHull(moleWreck.maxHull());
                        HandbookTriggers.pollPlayer(server, first);
                        HandbookChaptersOneToFiveTest.expectCompleted(
                                helper,
                                server,
                                "a far wreck, a working Prospector and a wrecked Mole",
                                both,
                                through(8));
                        PodEntity wreck = podIn(
                                helper,
                                two,
                                PodRegistry.PROSPECTOR,
                                new Vec3(SITE + 0.5 - near, zoneY(two, 2, 2), SITE + 0.5));
                        pods.add(wreck);
                        wreck.damageHull(wreck.maxHull());
                        expect(helper, Wrecks.isWreck(wreck), "the Prospector should be a wreck");
                        HandbookTriggers.pollPlayer(server, first);
                        HandbookChaptersOneToFiveTest.expectCompleted(
                                helper,
                                server,
                                "coming upon the wreck",
                                both,
                                through(8, directive("company_property", "find_prospector")));

                        director.teleportTo(
                                server.overworld(),
                                Vec3.atBottomCenterOf(
                                        Colony.placed(server).orElseThrow().center()),
                                0,
                                0);
                        ColonySite.Placed colony = Colony.placed(server).orElseThrow();
                        Vec3 pad = Vec3.atBottomCenterOf(colony.center());
                        PodEntity tower = helper.spawn(PodRegistry.POD, 2, 1, 2);
                        PodEntity wreckHome = helper.spawn(PodRegistry.PROSPECTOR, 4, 1, 4);
                        PodEntity otherTower = helper.spawn(PodRegistry.POD, 6, 1, 2);
                        PodEntity moleHome = helper.spawn(PodRegistry.POD, 8, 1, 2);
                        PodEntity unhitched = helper.spawn(PodRegistry.PROSPECTOR, 6, 1, 6);
                        pods.addAll(List.of(tower, wreckHome, otherTower, moleHome, unhitched));
                        wreckHome.damageHull(wreckHome.maxHull());
                        moleHome.damageHull(moleHome.maxHull());
                        Set<String> found = through(8, directive("company_property", "find_prospector"));
                        tower.setPos(pad);
                        wreckHome.setPos(pad.add(2, 0, 0));
                        PodTowing.attach(tower, wreckHome);
                        poll(wreckHome);
                        HandbookChaptersOneToFiveTest.expectCompleted(
                                helper, server, "a Prospector towed by a pod with nobody at the controls", both, found);
                        expect(helper, first.startRiding(tower, true, false), "the player should board the tower");
                        otherTower.setPos(pad.add(0, 0, 4));
                        moleHome.setPos(pad.add(0, 0, 6));
                        PodTowing.attach(otherTower, moleHome);
                        expect(
                                helper,
                                second.startRiding(otherTower, true, false),
                                "the crew should board the other tower");
                        poll(moleHome);
                        unhitched.setPos(pad.add(0, 0, -3));
                        poll(unhitched);
                        wreckHome.setPos(pad.add(60, 0, 0));
                        poll(wreckHome);
                        HandbookChaptersOneToFiveTest.expectCompleted(
                                helper,
                                server,
                                "a Mole towed home, a Prospector that is not towed, and one towed far from the colony",
                                both,
                                found);
                        wreckHome.setPos(pad.add(2, 0, 0));
                        expect(
                                helper,
                                rival.player().startRiding(wreckHome, true, false),
                                "the rival should board the towed Prospector");
                        Vec3 beforePoll = wreckHome.position();
                        poll(wreckHome);
                        expectTowCredited(helper, server, first, wreckHome, tower, colony, beforePoll);
                        Set<String> towed = with(found, directive("company_property", "tow_prospector"));
                        HandbookChaptersOneToFiveTest.expectCompleted(helper, server, "towing home", both, towed);
                        expect(
                                helper,
                                !completed(server, rival).contains(id(directive("company_property", "tow_prospector"))),
                                "a rider of the towed Prospector, of another charter, did not tow it: %s",
                                completed(server, rival));
                        rival.player().stopRiding();
                        second.stopRiding();

                        // The hangar restores it, and it is the charter's to fly.
                        HangarEvents.RESTORED.invoker().onRestored(server, first, mole);
                        HandbookChaptersOneToFiveTest.expectCompleted(helper, server, "restoring a Mole", both, towed);
                        HangarEvents.RESTORED.invoker().onRestored(server, drifter.player(), wreckHome);
                        first.stopRiding();
                        HandbookChaptersOneToFiveTest.expectCompleted(
                                helper, server, "a restore by a player on no charter", both, towed);
                        HangarEvents.RESTORED.invoker().onRestored(server, second, wreckHome);
                        Set<String> restored = with(towed, directive("company_property", "restore_prospector"));
                        HandbookChaptersOneToFiveTest.expectCompleted(
                                helper, server, "restoring the Prospector", both, restored);
                        expect(
                                helper,
                                completed(server, drifter).isEmpty(),
                                "a player on no charter completes nothing (#1585), got %s",
                                completed(server, drifter));

                        // The floor of the Workings counts only from a Prospector's seat.
                        director.teleportTo(two, new Vec3(SITE + 0.5, zoneY(two, 2, 2), SITE + 0.5), 0, 0);
                        HandbookTriggers.pollPlayer(server, first);
                        PodEntity workingMole =
                                podIn(helper, two, PodRegistry.POD, new Vec3(SITE + 0.5, zoneY(two, 2, 2), SITE + 0.5));
                        pods.add(workingMole);
                        expect(helper, first.startRiding(workingMole, true, false), "the player should board the Mole");
                        HandbookTriggers.pollPlayer(server, first);
                        first.stopRiding();
                        workingProspector.setPos(SITE + 0.5, zoneY(two, 2, 0), SITE + 0.5);
                        director.teleportTo(two, new Vec3(SITE + 0.5, zoneY(two, 2, 0), SITE + 0.5), 0, 0);
                        expect(
                                helper,
                                first.startRiding(workingProspector, true, false),
                                "the player should board the Prospector");
                        HandbookTriggers.pollPlayer(server, first);
                        HandbookChaptersOneToFiveTest.expectCompleted(
                                helper,
                                server,
                                "on foot, in a Mole and in a Prospector high in the Workings",
                                both,
                                restored);
                        first.stopRiding();
                        workingProspector.setPos(SITE + 0.5, zoneY(two, 2, 2), SITE + 0.5);
                        director.teleportTo(two, new Vec3(SITE + 0.5, zoneY(two, 2, 2), SITE + 0.5), 0, 0);
                        expect(
                                helper,
                                first.startRiding(workingProspector, true, false),
                                "the player should board the Prospector");
                        HandbookTriggers.pollPlayer(server, first);
                        HandbookChaptersOneToFiveTest.expectCompleted(helper, server, "chapter 9", both, through(9));
                        HandbookChaptersOneToFiveTest.expectRoadAt(helper, server, second, 9);
                        helper.succeed();
                    } finally {
                        pods.forEach(PodEntity::discard);
                        director.leave();
                        crew.leave();
                        drifter.leave();
                        rival.leave();
                    }
                });
    }

    /**
     * The handbook credits a tow from the towed pod's position before {@code PodTowing.follow} moves it (#679). Here the pod sits
     * on the pad's edge with its tower away at the test site, so one {@code follow} drags it off the pad: the credit exists only if the
     * handbook's listener ran first.
     */
    @GameTest
    public void aTowAtTheEdgeOfThePadIsCreditedBeforeTheLineDragsThePodOffIt(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer pilot = charterMember(helper, "Tower");
        PodEntity tower = null;
        PodEntity towed = null;
        try {
            ColonySite.Placed colony = Colony.placed(server).orElseThrow();
            Vec3 pad = Vec3.atBottomCenterOf(colony.center());
            int half = ColonyTuning.DEFAULT.padSize() / 2;
            tower = helper.spawn(PodRegistry.POD, 2, 1, 2);
            towed = helper.spawn(PodRegistry.PROSPECTOR, 4, 1, 4);
            // Hitch them at the test site, where both are loaded: the pad's chunks may not be loaded in a full run.
            PodTowing.attach(tower, towed);
            towed.setPos(pad.add(half - 0.5, 0, -0.5));
            expect(helper, pilot.player().startRiding(tower, true, false), "the player should board the tower");
            Vec3 beforePoll = towed.position();
            expect(helper, HandbookTriggers.inColony(towed, colony), "the towed pod should start on the pad");
            poll(towed);
            expect(
                    helper,
                    !HandbookTriggers.inColony(towed, colony),
                    "the test's premise broke: follow no longer drags the pod off the pad, from %s to %s",
                    beforePoll,
                    towed.position());
            expectTowCredited(helper, server, pilot.player(), towed, tower, colony, beforePoll);
            helper.succeed();
        } finally {
            if (towed != null) {
                towed.discard();
            }
            if (tower != null) {
                tower.discard();
            }
            pilot.leave();
        }
    }

    /**
     * A player who is on no charter, and one on another charter, complete nothing for the charter whose pod, terminal
     * or crossing it was not: each event credits the charter of the player who did the deed (#843), and nothing if
     * there is none (#1585).
     */
    @GameTest
    public void eachTriggerCreditsOnlyTheCharterOfThePlayerWhoDidTheDeed(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer member = charterMember(helper, "Member");
        MockPlayer rival = charterMember(helper, "Rival");
        MockPlayer drifter = MockPlayers.join(helper, "Drifter");
        PodEntity pod = null;
        PodEntity foreignParts = null;
        try {
            drifter.player().setGameMode(GameType.SURVIVAL);
            Set<Identifier> memberBefore = Set.copyOf(completed(server, member));
            pod = helper.spawn(PodRegistry.POD, 2, 1, 2);
            Charter charter =
                    Charters.charterOfOrThrow(server, member.player().getUUID()).orElseThrow();
            ScannerPods.fit(server, member.player(), pod, 1);
            helper.getLevel().setBlock(pod.blockPosition().above(2), Blocks.GOLD_ORE.defaultBlockState(), 3);
            UpgradeEvents.BOUGHT.invoker().onBought(server, drifter.player(), pod, ComponentTrack.SCANNER, 1);
            TerminalEvents.ACTED
                    .invoker()
                    .onActed(server, TerminalTypes.REPAIR_STATION, drifter.player(), RepairStation.REPAIR_TOTAL);
            BreachEvents.CROSSED
                    .invoker()
                    .onCrossed(drifter.player(), TestLayers.level(server, 1), TestLayers.level(server, 2), 1, 2);
            HangarEvents.RESTORED.invoker().onRestored(server, drifter.player(), pod);
            HandbookTriggers.pollPlayer(server, drifter.player());
            expect(helper, drifter.player().startRiding(pod, true, false), "the drifter should board the pod");
            poll(pod);
            expectNothingNew(helper, server, "a drifter on no charter", member, memberBefore);
            expect(
                    helper,
                    completed(server, drifter).isEmpty(),
                    "a player on no charter completes nothing (#1585), got %s",
                    completed(server, drifter));
            drifter.player().stopRiding();

            // A scanner that another charter stamped does nothing on the member's pod, so the member finds no ore
            // with it.
            rival.player().setGameMode(GameType.SURVIVAL);
            PodEntity foreign = helper.spawn(PodRegistry.POD, 4, 1, 4);
            foreignParts = foreign;
            PodComponents.register(foreign, charter.id());
            PodComponents.install(
                    foreign,
                    ComponentItems.mint(
                            server,
                            ComponentTrack.SCANNER,
                            1,
                            Charters.charterOfOrThrow(server, rival.player().getUUID())
                                    .orElseThrow()
                                    .id()));
            helper.getLevel().setBlock(foreign.blockPosition().above(2), Blocks.GOLD_ORE.defaultBlockState(), 3);
            expect(helper, member.player().startRiding(foreign, true, false), "the member should board the pod");
            poll(foreign);
            // Boarding a Mole is chapter 3's deed, so the check is for ore alone.
            expect(
                    helper,
                    !completed(server, member).contains(id(directive("seeing_below", "find_ore"))),
                    "a scanner stamped by another charter should find no ore, the member has %s",
                    completed(server, member));
            member.player().stopRiding();
            Set<Identifier> memberBoarded = Set.copyOf(completed(server, member));

            UpgradeEvents.BOUGHT.invoker().onBought(server, rival.player(), pod, ComponentTrack.SCANNER, 1);
            TerminalEvents.ACTED
                    .invoker()
                    .onActed(server, TerminalTypes.REPAIR_STATION, rival.player(), RepairStation.REPAIR);
            TerminalEvents.ACTED
                    .invoker()
                    .onActed(server, TerminalTypes.REPAIR_STATION, rival.player(), RepairStation.BUY);
            TerminalEvents.ACTED
                    .invoker()
                    .onActed(server, TerminalTypes.UPGRADE_TERMINAL, rival.player(), RepairStation.REPAIR);
            BreachEvents.CROSSED
                    .invoker()
                    .onCrossed(rival.player(), TestLayers.level(server, 1), TestLayers.level(server, 2), 1, 2);
            expectNothingNew(helper, server, "the rival's deeds", member, memberBoarded);
            Set<Identifier> rivals = completed(server, rival);
            for (String done : List.of(
                    directive("seeing_below", "install_scanner"),
                    directive("staying_safe", "repair_hull"),
                    directive("first_breach", "breach_workings"))) {
                expect(
                        helper,
                        rivals.contains(id(done)),
                        "the rival's own deed should complete %s for the rival's charter, which has %s",
                        done,
                        rivals);
            }
            expect(
                    helper,
                    !rivals.contains(id(directive("company_property", "restore_prospector"))),
                    "nothing restored a Prospector: %s",
                    rivals);
            helper.succeed();
        } finally {
            clearGoldOre(helper);
            if (pod != null) {
                pod.discard();
            }
            if (foreignParts != null) {
                foreignParts.discard();
            }
            member.leave();
            rival.leave();
            drifter.leave();
        }
    }

    /**
     * The ore check reads loaded chunks only: with a gold ore in a chunk that is not loaded, the pod's scanner sees none, the directive
     * stays open, and the check does not load the chunk. The chunk is forced for one tick to put the ore in it, and then let go.
     */
    @GameTest(maxTicks = 2 * FarChunks.AWAIT_BUDGET_TICKS + 1200)
    public void theOreCheckNeverLoadsAChunkAndReadsAnUnloadedOneAsAir(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerLevel level = helper.getLevel();
        BlockPos origin = TestLayers.pos(TestLayers.SURFACE, 7_200, 64, 7_200);
        int chunkX = origin.getX() >> 4;
        int chunkZ = origin.getZ() >> 4;
        int[] phase = {0};
        FarChunks.Deadline[] unloadBy = {null};
        TestTicks.each(helper, () -> {
            switch (phase[0]) {
                case 1 -> {
                    FarChunks.release(helper, level, chunkX, chunkZ);
                    unloadBy[0] = FarChunks.deadline();
                    phase[0] = 2;
                }
                case 2 -> {
                    if (unloadBy[0].awaitUnloaded(helper, level, chunkX, chunkZ)) {
                        phase[0] = 3;
                        checkTheUnloadedChunk(helper, server, level, origin);
                    }
                }
                default -> {}
            }
        });
        FarChunks.awaitEntityTicking(helper, level, origin, () -> {
            level.setBlock(origin.relative(Direction.SOUTH, 3), Blocks.GOLD_ORE.defaultBlockState(), 3);
            phase[0] = 1;
        });
    }

    /** In the one tick where the chunk is known to be unloaded: the pod stands in it, the ore is 3 ahead, and nothing may load it. */
    private static void checkTheUnloadedChunk(
            GameTestHelper helper, MinecraftServer server, ServerLevel level, BlockPos origin) {
        int chunkX = origin.getX() >> 4;
        int chunkZ = origin.getZ() >> 4;
        MockPlayer pilot = charterMember(helper, "Pilot");
        PodEntity pod = null;
        try {
            pod = helper.spawn(PodRegistry.POD, 2, 1, 2);
            ScannerPods.fit(server, pilot.player(), pod, 1);
            expect(helper, pilot.player().startRiding(pod, true, false), "the player should board the pod");
            Vec3 home = pod.position();
            pod.setYRot(0f);
            expect(
                    helper,
                    pod.getDirection() == Direction.SOUTH,
                    "the pod should face south, faces %s",
                    pod.getDirection());
            pod.setPos(Vec3.atBottomCenterOf(origin));
            expect(helper, !LoadedBlocks.isLoaded(level, origin), "the pod's chunk should be unloaded");
            expect(
                    helper,
                    !ScanSlice.hasOre(new LoadedBlocks(level), pod),
                    "an ore in an unloaded chunk should not be seen");
            expect(
                    helper,
                    level.getChunkSource().getChunkNow(chunkX, chunkZ) == null,
                    "the ore check should not have loaded the chunk");
            poll(pod);
            expect(
                    helper,
                    level.getChunkSource().getChunkNow(chunkX, chunkZ) == null,
                    "no listener of the pod's tick should have loaded the chunk");
            pod.setPos(home);
            expect(
                    helper,
                    !completed(server, pilot).contains(id(directive("seeing_below", "find_ore"))),
                    "find_ore should stay open, the pilot has %s",
                    completed(server, pilot));
            helper.succeed();
        } finally {
            if (pod != null) {
                pod.discard();
            }
            pilot.leave();
        }
    }

    /**
     * #1667: a store saved before the lava loop (version 2, or version 1) holds a charter that finished chapter 7 as it
     * was, the hull repaired and the Deep Claim reached: it has done the three new steps, so chapter 7 does not reopen
     * and the chapters after it stay open. A charter that had not reached the Deep Claim still has the steps to do.
     */
    @GameTest
    public void aStoreSavedBeforeTheLavaLoopCreditsItToACharterThatFinishedChapterSeven(GameTestHelper helper) {
        List<Identifier> lavaLoop = List.of(
                id(directive("staying_safe", "fit_hopper")),
                id(directive("staying_safe", "fuse_brick")),
                id(directive("staying_safe", "line_slab")));
        for (int version : new int[] {1, 2}) {
            CharterId finished = new CharterId(UUID.randomUUID());
            CharterId shortOfTheClaim = new CharterId(UUID.randomUUID());
            HandbookProgressData saved = new HandbookProgressData();
            for (String done : through(6, directive("staying_safe", "repair_hull"))) {
                saved.complete(finished, id(done));
                saved.complete(shortOfTheClaim, id(done));
            }
            saved.complete(finished, id(directive("staying_safe", "reach_deep_claim")));
            CompoundTag tag = (CompoundTag) HandbookProgressData.CODEC
                    .encodeStart(NbtOps.INSTANCE, saved)
                    .getOrThrow();
            tag.putInt(Versioned.VERSION_KEY, version);
            HandbookProgressData loaded =
                    HandbookProgressData.CODEC.parse(NbtOps.INSTANCE, tag).getOrThrow();
            expect(
                    helper,
                    loaded.completed(finished).containsAll(lavaLoop),
                    "a version %s charter that finished chapter 7 has done the lava loop, got %s",
                    version,
                    loaded.completed(finished));
            expect(
                    helper,
                    lavaLoop.stream().noneMatch(loaded.completed(shortOfTheClaim)::contains),
                    "a version %s charter short of the Deep Claim still has the lava loop to do, got %s",
                    version,
                    loaded.completed(shortOfTheClaim));
        }
        // The carry runs once: a current store that lacks the steps still lacks them after a reload.
        CharterId current = new CharterId(UUID.randomUUID());
        HandbookProgressData saved = new HandbookProgressData();
        saved.complete(current, id(directive("staying_safe", "repair_hull")));
        saved.complete(current, id(directive("staying_safe", "reach_deep_claim")));
        Tag tag = HandbookProgressData.CODEC.encodeStart(NbtOps.INSTANCE, saved).getOrThrow();
        HandbookProgressData reloaded =
                HandbookProgressData.CODEC.parse(NbtOps.INSTANCE, tag).getOrThrow();
        expect(
                helper,
                lavaLoop.stream().noneMatch(reloaded.completed(current)::contains),
                "a store of this version gets no step free on a reload, got %s",
                reloaded.completed(current));
        helper.succeed();
    }

    /**
     * #1667: the pilot poll catches up a pod that already has its hopper (fitted before the step existed, so no fit
     * event will come again), and a pod whose liner has laid a ring has lined a slab.
     */
    @GameTest
    public void aPodWithAHopperAndALinedRingCompletesTheLavaLoopStepsOnAPoll(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer pilot = charterMember(helper, "Lava pilot");
        PodEntity pod = null;
        try {
            pod = helper.spawn(PodRegistry.POD, 2, 1, 2);
            expect(helper, pilot.player().startRiding(pod, true, false), "the player should board the pod");
            poll(pod);
            Set<Identifier> before = Set.copyOf(completed(server, pilot));
            expect(
                    helper,
                    !before.contains(id(directive("staying_safe", "fit_hopper")))
                            && !before.contains(id(directive("staying_safe", "line_slab"))),
                    "a pod with no hopper and no lining completes neither step, got %s",
                    before);
            // Installed as a pod an earlier build fitted would have it: no fit event fires.
            ScannerPods.fit(server, pilot.player(), pod, ComponentTrack.SPOIL_HOPPER, 1);
            PodLining.modify(pod, state -> new PodLining.State(0, 6, 4, false, false));
            poll(pod);
            expect(
                    helper,
                    completed(server, pilot).contains(id(directive("staying_safe", "fit_hopper")))
                            && completed(server, pilot).contains(id(directive("staying_safe", "line_slab"))),
                    "a poll of a pod with a hopper and a laid lining completes both steps, got %s",
                    completed(server, pilot));
            helper.succeed();
        } finally {
            if (pod != null) {
                pod.discard();
            }
            pilot.leave();
        }
    }

    /** The pod poll that watches a scanner runs on every {@code triggerPollTicks}th tick of the pod: a tick between two of them completes nothing. */
    @GameTest
    public void theScannerPollSkipsATickThatIsNotAMultipleOfThePollInterval(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer pilot = charterMember(helper, "Pilot");
        PodEntity pod = null;
        try {
            pod = helper.spawn(PodRegistry.POD, 2, 1, 2);
            ScannerPods.fit(server, pilot.player(), pod, 1);
            helper.getLevel().setBlock(pod.blockPosition().above(2), Blocks.GOLD_ORE.defaultBlockState(), 3);
            expect(helper, pilot.player().startRiding(pod, true, false), "the player should board the pod");
            Set<Identifier> before = Set.copyOf(completed(server, pilot));
            int interval = HandbookTuning.DEFAULT.triggerPollTicks();
            pod.tickCount = interval + 1;
            PodEvents.AFTER_TICK.invoker().afterTick(pod);
            expectNothingNew(helper, server, "a tick between polls", pilot, before);
            pod.tickCount = interval;
            PodEvents.AFTER_TICK.invoker().afterTick(pod);
            expect(
                    helper,
                    completed(server, pilot).contains(id(directive("seeing_below", "find_ore"))),
                    "a poll tick should find the ore, got %s",
                    completed(server, pilot));
            helper.succeed();
        } finally {
            clearGoldOre(helper);
            if (pod != null) {
                pod.discard();
            }
            pilot.leave();
        }
    }

    /** The restore at the hangar completes the directive for a Prospector only: a Mole restored completes nothing here. */
    @GameTest(maxTicks = FoundingMoleHangarTest.MAX_TICKS)
    public void restoringAProspectorAtTheHangarCompletesRestoreTheProspectorAndRestoringAMoleDoesNot(
            GameTestHelper helper) {
        FoundingMoleHangarTest.inTheHangar(
                helper,
                before -> FoundingMoleHangarTest.withFreshWorld(helper, () -> {
                    FoundingMoleHangarTest.repairTheConsole(helper);
                    MinecraftServer server = FoundingMoleHangarTest.server(helper);
                    MockPlayer owner = FoundingMoleHangarTest.member(helper, "Restorer");
                    BlockPos console = FoundingMoleHangarTest.console(helper, owner);
                    CharterId charter =
                            FoundingMoleHangarTest.charterOf(helper, owner).id();
                    PodEntity mole = helper.spawn(PodRegistry.POD, new Vec3(5.5, 2, 5.5));
                    PodComponents.register(mole, charter);
                    mole.damageHull(mole.maxHull());
                    PodEntity wreck = helper.spawn(PodRegistry.PROSPECTOR, new Vec3(7.5, 2, 5.5));
                    wreck.damageHull(wreck.maxHull());
                    FoundingMoleHangarTest.deposit(helper, owner, FoundingMoleHangarTest.RICH);
                    FoundingMoleHangarTest.give(owner.player(), FoundingMoleHangarTest.EINSTEINIUM, 1);
                    Set<Identifier> none = Set.copyOf(completed(server, owner));

                    FoundingMoleHangarTest.expectDone(
                            helper,
                            FoundingMoleHangarTest.act(owner.player(), console, HangarTerminal.RESTORE_WRECK),
                            "restoring the nearer wreck");
                    boolean moleFirst = !Wrecks.isWreck(mole);
                    if (moleFirst) {
                        expectNothingNew(helper, server, "restoring a Mole", owner, none);
                        FoundingMoleHangarTest.expectDone(
                                helper,
                                FoundingMoleHangarTest.act(owner.player(), console, HangarTerminal.RESTORE_WRECK),
                                "restoring the Prospector");
                    }
                    expect(helper, !Wrecks.isWreck(wreck), "the Prospector should be restored");
                    expect(
                            helper,
                            completed(server, owner).contains(id(directive("company_property", "restore_prospector"))),
                            "restoring the Prospector should complete its directive, got %s",
                            completed(server, owner));
                    FoundingMoleHangarTest.clearFloor(helper);
                    helper.succeed();
                }));
    }

    private static final CompoundTag FUTURE = futureVersion();

    private static CompoundTag futureVersion() {
        CompoundTag future = new CompoundTag();
        future.putInt("version", 99);
        future.putString("shape", "from a later build");
        return future;
    }

    /** Every callback of chapters 6 to 9 runs once with the saved charters, then once with the saved progress, of a version this build cannot read. */
    @GameTest
    public void theCallbacksDoNotThrowOnUnreadableCharterOrProgressData(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer pilot = charterMember(helper, "Pilot");
        PodEntity pod = null;
        PodEntity wreck = null;
        try {
            pod = helper.spawn(PodRegistry.POD, 2, 1, 2);
            ScannerPods.fit(server, pilot.player(), pod, 1);
            helper.getLevel().setBlock(pod.blockPosition().above(2), Blocks.GOLD_ORE.defaultBlockState(), 3);
            wreck = helper.spawn(PodRegistry.PROSPECTOR, 4, 1, 4);
            wreck.damageHull(wreck.maxHull());
            expect(helper, pilot.player().startRiding(pod, true, false), "the player should board the pod");
            CharterData charters = CharterData.get(server);
            HandbookProgressData progress = HandbookProgressData.get(server);
            PodEntity riddenPod = pod;
            PodEntity wrecked = wreck;
            // A crossing also runs the transmissions' listener, which does not read unreadable charters safely: it is
            // left out of that run.
            boolean[] chartersReadable = {true};
            Runnable callbacks = () -> {
                UpgradeEvents.BOUGHT.invoker().onBought(server, pilot.player(), riddenPod, ComponentTrack.SCANNER, 1);
                for (Identifier action : List.of(RepairStation.REPAIR, RepairStation.REPAIR_TOTAL)) {
                    TerminalEvents.ACTED
                            .invoker()
                            .onActed(server, TerminalTypes.REPAIR_STATION, pilot.player(), action);
                }
                if (chartersReadable[0]) {
                    BreachEvents.CROSSED
                            .invoker()
                            .onCrossed(pilot.player(), TestLayers.level(server, 1), TestLayers.level(server, 2), 1, 2);
                }
                HangarEvents.RESTORED.invoker().onRestored(server, pilot.player(), wrecked);
                HandbookTriggers.pollPlayer(server, pilot.player());
                poll(riddenPod);
                wrecked.setPos(Vec3.atBottomCenterOf(
                        Colony.placed(server).orElseThrow().center()));
                poll(wrecked);
            };
            chartersReadable[0] = false;
            try {
                WorldData.with(
                        server,
                        CharterData.TYPE,
                        CharterData.CODEC.parse(NbtOps.INSTANCE, FUTURE).getOrThrow(),
                        callbacks);
            } finally {
                clearGoldOre(helper);
                chartersReadable[0] = true;
            }
            WorldData.with(
                    server,
                    HandbookProgressData.TYPE,
                    HandbookProgressData.CODEC.parse(NbtOps.INSTANCE, FUTURE).getOrThrow(),
                    callbacks);
            expect(
                    helper,
                    CharterData.get(server) == charters && HandbookProgressData.get(server) == progress,
                    "the saved data should be back in place");
            helper.succeed();
        } finally {
            if (pod != null) {
                pod.discard();
            }
            if (wreck != null) {
                wreck.discard();
            }
            pilot.leave();
        }
    }
}
