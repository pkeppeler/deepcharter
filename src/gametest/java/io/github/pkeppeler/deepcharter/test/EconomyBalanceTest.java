package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.economy.Cost;
import io.github.pkeppeler.deepcharter.economy.Economy;
import io.github.pkeppeler.deepcharter.economy.EconomyEntry;
import io.github.pkeppeler.deepcharter.economy.Gain;
import io.github.pkeppeler.deepcharter.economy.LooseEntries;
import io.github.pkeppeler.deepcharter.economy.Often;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.test.support.balance.Dives;
import io.github.pkeppeler.deepcharter.test.support.balance.Entries;
import io.github.pkeppeler.deepcharter.test.support.balance.LeftOut;
import io.github.pkeppeler.deepcharter.test.support.balance.Limits;
import io.github.pkeppeler.deepcharter.test.support.balance.Probe;
import io.github.pkeppeler.deepcharter.test.support.balance.Rule;
import io.github.pkeppeler.deepcharter.test.support.balance.Rules;
import io.github.pkeppeler.deepcharter.test.support.balance.Sources;
import io.github.pkeppeler.deepcharter.test.support.balance.Stakes;
import java.lang.reflect.Constructor;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Every thing with a price has a place in the balance model, and the place is true (#2315, ADR 0229). The first tests
 * hold the game's own entries; the rest break each rule on purpose with an entry that is not the game's. No world is
 * built.
 */
public class EconomyBalanceTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(EconomyBalanceTest.class);

    private static final String WHERE = "support/balance/Rules.java";
    private static final String COMMAND = "tools/gametest.sh 'economy_balance_test*'";

    private static Map<EconomyEntry, Rule> rules(GameTestHelper helper) {
        Map<EconomyEntry, Rule> rules = new LinkedHashMap<>();
        List<String> without = new ArrayList<>();
        for (EconomyEntry entry : Economy.entries()) {
            try {
                rules.put(entry, Rules.of(entry));
            } catch (IllegalStateException none) {
                without.add(none.getMessage());
            }
        }
        expect(helper, without.isEmpty(), "%s", String.join("\n", without));
        return rules;
    }

    @GameTest
    public void everyPriceTheModelCountsMovesItTheRightWay(GameTestHelper helper) {
        List<String> problems = new ArrayList<>();
        rules(helper).forEach((entry, rule) -> {
            if (rule instanceof Rule.Counted) {
                Probe.problem(entry).ifPresent(problems::add);
            }
        });
        expect(helper, problems.isEmpty(), "%s", String.join("\n", problems));
        helper.succeed();
    }

    @GameTest
    public void whatTheModelLeavesOutIsSmall(GameTestHelper helper) {
        Map<EconomyEntry, Rule> rules = rules(helper);
        List<String> problems = new ArrayList<>(LeftOut.problems(LeftOut.of(rules), Limits.read()));
        problems.addAll(LeftOut.uneven(rules));
        expect(helper, problems.isEmpty(), "%s", String.join("\n", problems));
        helper.succeed();
    }

    @GameTest
    public void everyLossIsPricedInMinutesOfDiggingInEachLayerWhereItHappens(GameTestHelper helper) {
        rules(helper).forEach((entry, rule) -> {
            if (rule instanceof Rule.Loss loss) {
                Map<Integer, Double> minutes = Stakes.minutes(entry, loss);
                LOGGER.info("[economy] {} costs {} minutes of digging, by layer", entry, minutes);
                expect(
                        helper,
                        !minutes.isEmpty()
                                && minutes.values().stream().allMatch(each -> each > 0 && Double.isFinite(each)),
                        "losing %s costs %s minutes of digging: no price for a mistake",
                        entry,
                        minutes);
            }
        });
        helper.succeed();
    }

    @GameTest
    public void aNewPriceWithNoRuleFailsAndSaysWhatToDo(GameTestHelper helper) {
        for (Cost.Kind kind : List.of(Cost.Kind.LASTING, Cost.Kind.CHOICE, Cost.Kind.AFTER_LOSS)) {
            EconomyEntry entry = LooseEntries.charge("jetpack", kind, Often.NO_LIMIT, 700);
            try {
                Rule rule = Rules.of(entry);
                throw failure(helper, "a new %s thing got the rule %s", kind, rule);
            } catch (IllegalStateException none) {
                expectSays(
                        helper,
                        String.valueOf(none.getMessage()),
                        "deepcharter:jetpack",
                        "$700",
                        kind == Cost.Kind.LASTING ? "support/balance/Buy.java" : WHERE,
                        COMMAND);
            }
        }
        helper.succeed();
    }

    /** What always counts is caught by the probe: nothing in the model reads a price that is new. */
    @GameTest
    public void aCountedPriceThatIsWiredToNothingFails(GameTestHelper helper) {
        for (EconomyEntry entry : List.of(
                LooseEntries.ware("moon_rock", 900),
                LooseEntries.payout("lottery", Often.NO_LIMIT, 50),
                LooseEntries.rate("parking", Cost.Kind.RUNNING, 5))) {
            expect(helper, Rules.of(entry) instanceof Rule.Counted, "%s is not counted", entry);
            Optional<String> problem = Probe.problem(entry);
            expect(helper, problem.isPresent(), "%s is wired to nothing and passes", entry);
            expectSays(helper, problem.orElseThrow(), entry.id().toString(), "wired to nothing", WHERE, COMMAND);
        }
        helper.succeed();
    }

    @GameTest
    public void whatIsLeftOutOverTheLimitFails(GameTestHelper helper) {
        Limits limits = Limits.read();
        Rule.Aside inLayerOne = new Rule.Aside(1, 1);
        Map<EconomyEntry, Rule> tooMuch = new LinkedHashMap<>();
        tooMuch.put(LooseEntries.charge("gold_paint", Cost.Kind.CHOICE, Often.NO_LIMIT, 5_000), inLayerOne);
        tooMuch.put(LooseEntries.charge("statue", Cost.Kind.CHOICE, Often.ONCE_A_CHARTER, 50_000), inLayerOne);
        // A dollar at a time is as much as a player can use of it on a dive.
        tooMuch.put(LooseEntries.rate("polish", Cost.Kind.CHOICE, 1), new Rule.Aside(1, 5_000));
        tooMuch.put(LooseEntries.payout("tip", Often.NO_LIMIT, 1), inLayerOne);
        tooMuch.put(LooseEntries.payout("inheritance", Often.ONCE_A_CHARTER, 50_000), inLayerOne);
        tooMuch.forEach((entry, rule) -> {
            List<String> problems = LeftOut.problems(LeftOut.of(Map.of(entry, rule)), limits);
            expect(helper, problems.size() == 1, "%s passes as left out: %s", entry, problems);
            expectSays(helper, problems.getFirst(), entry.id().toString(), WHERE, COMMAND);
        });
        // Two payments that are each small enough are not when they add up.
        long most = (long) (limits.onceIncomeDives() * 0.6 * Dives.of(1).net());
        EconomyEntry one = LooseEntries.payout("one", Often.ONCE_A_CHARTER, most);
        EconomyEntry two = LooseEntries.payout("two", Often.ONCE_A_CHARTER, most);
        expect(
                helper,
                LeftOut.problems(LeftOut.of(Map.of(one, inLayerOne)), limits).isEmpty(),
                "one small payment fails");
        expect(
                helper,
                LeftOut.problems(LeftOut.of(Map.of(one, inLayerOne, two, inLayerOne)), limits)
                                .size()
                        == 1,
                "small payments that add up to more than the limit pass");
        helper.succeed();
    }

    /** Out of reach is a fact about the pods: a rule cannot say it of a thing that a pod takes, or of no purchase. */
    @GameTest
    public void onlyWhatNoBuiltPodTakesIsOutOfReach(GameTestHelper helper) {
        int found = 0;
        for (Map.Entry<EconomyEntry, Rule> each : rules(helper).entrySet()) {
            boolean out = each.getValue() instanceof Rule.OutOfReach;
            found += out ? 1 : 0;
            expect(
                    helper,
                    out == Rules.nobodyCanBuy(each.getKey()),
                    "%s has the rule %s, and the pods say otherwise",
                    each.getKey(),
                    each.getValue());
            expect(helper, !Rules.soldTooEarly(each.getKey()), "%s is for a layer that is not built", each.getKey());
        }
        expect(helper, found > 0, "no part is out of reach, so this checks nothing");
        for (Constructor<?> constructor : Rule.OutOfReach.class.getDeclaredConstructors()) {
            expect(helper, Modifier.isPrivate(constructor.getModifiers()), "%s can be stated", constructor);
        }
        expectRefused(helper, "a drill that a Mole takes", () -> Rules.outOfReach(Entries.of("part/drill_1")));
        expectRefused(helper, "a thing no pilot buys", () -> Rules.outOfReach(Entries.of("hangar/tug")));
        helper.succeed();
    }

    @GameTest
    public void aRuleThatWouldHideAnyPriceIsRefused(GameTestHelper helper) {
        expectRefused(helper, "none of it in a dive", () -> new Rule.Aside(1, 0));
        expectRefused(helper, "less than none in a dive", () -> new Rule.Aside(1, -1));
        expectRefused(helper, "no number in a dive", () -> new Rule.Aside(1, Double.NaN));
        expectRefused(helper, "a layer above the first", () -> new Rule.Aside(0, 1));
        expectRefused(helper, "a layer not built", () -> new Rule.Aside(CampaignBands.lastLayer() + 1, 1));
        expectRefused(helper, "a loss in a layer not built", () -> new Rule.Loss(CampaignBands.lastLayer() + 1));
        expectRefused(helper, "a thousandth of it in a dive", () -> new Rule.Aside(1, 1e-3));
        for (Constructor<?> constructor : Rule.Even.class.getDeclaredConstructors()) {
            expect(
                    helper,
                    Modifier.isPrivate(constructor.getModifiers()),
                    "%s: what is given up can be stated",
                    constructor);
        }
        EconomyEntry hands = Entries.of("order/founders_hands");
        EconomyEntry iron = OreType.IRONIUM.sale();
        expectRefused(helper, "a thing is even with itself", () -> Rules.evenOrder(iron));
        expectRefused(helper, "a bounty is a work order", () -> Rules.evenOrder(Entries.of("tow_job")));
        expectRefused(helper, "a restore takes ironium", () -> Sources.evenRestore(Chassis.PROSPECTOR, iron));
        expectRefused(helper, "a Mole's restore takes a catalyst", () -> Sources.evenRestore(Chassis.MOLE, iron));
        expectRefused(helper, "a bounty is bought", () -> Sources.evenPurchase(Entries.of("tow_job")));
        expectRefused(helper, "the shop sells ironium", () -> Sources.evenPurchase(iron));
        // What is even for a thing found is not for a thing paid, and one order's ore is not another payment's.
        EconomyEntry einsteinium = OreType.EINSTEINIUM.sale();
        EconomyEntry prize = LooseEntries.payout("prize", Often.NO_LIMIT, 2_000);
        for (Rule rule : List.of(
                Sources.evenRestore(Chassis.PROSPECTOR, einsteinium),
                Sources.evenPurchase(einsteinium),
                Rules.evenOrder(hands))) {
            for (EconomyEntry entry : List.of(prize, einsteinium)) {
                List<String> problems = LeftOut.uneven(Map.of(entry, rule));
                expect(helper, problems.size() == 1, "%s passes as %s", entry, rule);
                expectSays(helper, problems.getFirst(), entry.id().toString(), WHERE, COMMAND);
            }
        }
        // The order's ore sells for $600: too little for a pay of $1,000, and more than anyone would give for $100.
        for (long dollars : new long[] {1_000, 100}) {
            EconomyEntry pay = LooseEntries.payout("order/founders_hands", Often.NO_LIMIT, dollars);
            List<String> problems = LeftOut.uneven(Map.of(pay, Rules.evenOrder(hands)));
            expect(helper, problems.size() == 1, "$%s for ore worth $600 passes as even", dollars);
            expectSays(helper, problems.getFirst(), "not even", "deepcharter:ore/bronzium", WHERE, COMMAND);
        }
        helper.succeed();
    }

    private static void expectRefused(GameTestHelper helper, String what, Runnable claim) {
        try {
            claim.run();
        } catch (IllegalArgumentException refused) {
            return;
        }
        throw failure(helper, "a rule may say: %s", what);
    }

    /** More of what already sells has no new price, so each way to get it needs a place too. */
    @GameTest
    public void aNewSourceOfWhatSellsFails(GameTestHelper helper) {
        expect(helper, Sources.problems(Map.of()).isEmpty(), "what the model leaves out fails with no source at all");
        Gain.Ware dearest = OreType.LAWRENCIUM.sale();
        for (String source : List.of(
                "killing deepcharter:drifter",
                "the recipe deepcharter:lawrencium",
                Sources.FEATURE + "deepcharter:new_vein",
                // A zone the model digs, but its rock holds none.
                Sources.FEATURE + "deepcharter:fill_topsoil_claims")) {
            List<String> problems = Sources.problems(Map.of(dearest, Map.of(source, 1)));
            expect(helper, problems.size() == 1, "%s from %s passes: %s", dearest, source, problems);
            expectSays(
                    helper,
                    problems.getFirst(),
                    dearest.id().toString(),
                    source,
                    "support/balance/Sources.java",
                    "tools/gametest.sh 'obtainable_items_test*'");
        }
        String locker = "the loot table deepcharter:chests/wreck_locker";
        Gain.Ware catalyst = OreType.EINSTEINIUM.sale();
        Gain.Ware rest = OreType.CICATRIUM.sale();
        for (Gain.Ware ware : List.of(catalyst, rest)) {
            expect(
                    helper,
                    Sources.problems(Map.of(ware, Map.of(locker, 1))).isEmpty(),
                    "one %s in a locker is too much",
                    ware);
            expect(
                    helper,
                    Sources.problems(Map.of(ware, Map.of(locker, 64))).size() == 1,
                    "64 %s in a locker pass",
                    ware);
        }
        String fill = Sources.FEATURE + "deepcharter:fill_garden";
        expect(helper, Sources.problems(Map.of(rest, Map.of(fill, 1))).isEmpty(), "one a block is what the model digs");
        expect(helper, Sources.problems(Map.of(rest, Map.of(fill, 3))).size() == 1, "three a block pass as one");
        helper.succeed();
    }

    /** A thing that sells and is no item of the walk has no sources to check, so it is told. */
    @GameTest
    public void aThingThatSellsAndIsNowhereFails(GameTestHelper helper) {
        Set<Gain.Ware> all = new HashSet<>();
        Economy.entries().forEach(entry -> {
            if (entry instanceof Gain.Ware ware) {
                all.add(ware);
            }
        });
        expect(helper, Sources.unseen(all).isEmpty(), "a thing that was found is told as unseen");
        all.remove(OreType.IRONIUM.sale());
        List<String> problems = Sources.unseen(all);
        expect(helper, problems.size() == 1, "what sells and was not found is told as %s", problems);
        expectSays(helper, problems.getFirst(), "deepcharter:ore/ironium", "ObtainableItemsTest");
        helper.succeed();
    }

    private static void expectSays(GameTestHelper helper, String message, String... words) {
        for (String word : words) {
            expect(helper, message.contains(word), "the message does not say '%s': %s", word, message);
        }
    }
}
