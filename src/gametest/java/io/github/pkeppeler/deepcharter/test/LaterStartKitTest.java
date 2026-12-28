package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.github.pkeppeler.deepcharter.colony.ColonyKit;
import io.github.pkeppeler.deepcharter.hangar.HangarPrices;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.pad.PadTuning;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.start.LaterStart;
import io.github.pkeppeler.deepcharter.start.Stage;
import io.github.pkeppeler.deepcharter.start.StageKits;
import io.github.pkeppeler.deepcharter.start.StartData;
import io.github.pkeppeler.deepcharter.start.TestArrivalLines;
import io.github.pkeppeler.deepcharter.start.TestLaterStart;
import io.github.pkeppeler.deepcharter.suit.SuitTrack;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.test.support.balance.Dives;
import io.github.pkeppeler.deepcharter.test.support.balance.Prices;
import io.github.pkeppeler.deepcharter.test.support.balance.StageFile;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeTuning;
import io.github.pkeppeler.deepcharter.wreck.WreckTuning;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.stream.LongStream;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.block.Blocks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * What the later starts hand out (#2345), read from the committed file: nothing a crew could not own there, and always
 * something to save for. {@code BalanceModelTest} holds the file to the model. No world is built here: the {@code
 * LaterStart...ClientTest} classes start each stage in one.
 */
public class LaterStartKitTest {
    /** Each pilot's first dives in a stage, by the end of which the crew can pay for something. */
    private static final int DIVES = 3;

    private static final Logger LOGGER = LoggerFactory.getLogger(LaterStartKitTest.class);

    @GameTest
    public void noKitHoldsWhatACrewCouldNotOwn(GameTestHelper helper) {
        for (Stage stage : Stage.values()) {
            for (int crew = 1; crew <= StageKits.CREW; crew++) {
                int badgers = 0;
                // Those who join later too.
                for (int number = 1; number <= StageKits.CREW + 2; number++) {
                    StageKits.Rig rig = StageKits.rig(stage, crew, number);
                    Chassis chassis = rig.chassis();
                    badgers += chassis.equals(Chassis.BADGER) ? 1 : 0;
                    for (Map.Entry<ComponentTrack, Integer> part : rig.parts().entrySet()) {
                        ComponentTrack track = part.getKey();
                        expect(
                                helper,
                                chassis.takes(track)
                                        && track.source() == ComponentTrack.Source.SOLD
                                        && part.getValue() <= Math.min(track.maxTier(), chassis.tierCap()),
                                "at %s player %s of %s has a %s of tier %s in a %s, which nobody can buy",
                                stage,
                                number,
                                crew,
                                track.id(),
                                part.getValue(),
                                chassis.id());
                    }
                }
                expect(
                        helper,
                        badgers <= 1,
                        "at %s a world that %s started has %s Badgers, and it holds one",
                        stage,
                        crew,
                        badgers);
            }
        }
        helper.succeed();
    }

    /** A crew of two or three, and whoever joins later, are the crew of four's pods in order. */
    @GameTest
    public void everyOtherCrewIsTheCrewOfFourInOrder(GameTestHelper helper) {
        for (Stage stage : Stage.values()) {
            StageKits.Kit four = StageKits.of(stage, StageKits.CREW);
            for (int crew = 1; crew <= StageKits.CREW + 2; crew++) {
                expect(
                        helper,
                        crew == 1 || StageKits.of(stage, crew).equals(four),
                        "at %s a crew of %s has money or minutes of its own",
                        stage,
                        crew);
                for (int number = 2; number <= StageKits.CREW + 2; number++) {
                    StageKits.Rig expected = four.pods().get(Math.min(number, StageKits.CREW) - 1);
                    expect(
                            helper,
                            StageKits.rig(stage, crew, number).equals(expected),
                            "at %s player %s of a world that %s started has something else",
                            stage,
                            number,
                            crew);
                }
            }
        }
        helper.succeed();
    }

    /**
     * The cheapest thing somebody of the crew can still buy is paid for by the time each has dived three times, at
     * what the model says a dive earns in the deepest layer their pod works. Once everything is
     * bought, that is a pad's plate.
     */
    @GameTest
    public void somethingIsWorthBuyingWithinThreeDives(GameTestHelper helper) {
        for (int crew : new int[] {1, StageKits.CREW}) {
            for (Stage stage : Stage.values()) {
                StageKits.Kit kit = StageKits.of(stage, crew);
                double money = kit.dollars();
                long cheapest = PadTuning.DEFAULT.platePrice();
                boolean wanted = false;
                for (StageKits.Rig rig : kit.pods()) {
                    // The Mole works layer 2 at most, the Prospector 3 and the Badger 4: the best tier each takes.
                    int layer = Math.min(stage.layer(), rig.chassis().tierCap());
                    money += DIVES * Dives.of(layer).net();
                    OptionalLong next = next(rig);
                    if (next.isPresent()) {
                        cheapest = wanted ? Math.min(cheapest, next.getAsLong()) : next.getAsLong();
                        wanted = true;
                    }
                }
                LOGGER.info(
                        "[later-start] {} for {}: ${} after three dives each, the next thing costs ${}{}",
                        stage,
                        crew,
                        Math.round(money),
                        cheapest,
                        wanted ? "" : " (a pad's plate)");
                expect(
                        helper,
                        money >= cheapest,
                        "at %s a crew of %s has $%.0f after three dives each, and the cheapest thing left costs $%s",
                        stage,
                        crew,
                        money,
                        cheapest);
            }
        }
        helper.succeed();
    }

    /**
     * At {@code wreck_found} there is one thing to do, and it costs a cable and the restore: the cash and one dive of
     * the first pod pay for both, or the start is stuck.
     */
    @GameTest
    public void theWreckThatIsFoundIsPaidForAfterOneDive(GameTestHelper helper) {
        long asked = Consumable.TOW_CABLE.price() + HangarPrices.restoring(Chassis.PROSPECTOR);
        for (int crew : new int[] {1, StageKits.CREW}) {
            StageKits.Kit kit = StageKits.of(Stage.WRECK_FOUND, crew);
            StageKits.Rig rig = kit.pods().getFirst();
            double brings = StageFile.firstDives(1, rig.chassis(), rig.parts(), Stage.WRECK_FOUND, Prices.AS_THEY_ARE)
                    .getFirst()
                    .net();
            LOGGER.info(
                    "[later-start] {} has ${} and a dive brings ${}: the Prospector takes ${}",
                    crew,
                    kit.dollars(),
                    Math.round(brings),
                    asked);
            expect(
                    helper,
                    kit.dollars() + brings >= asked,
                    "a crew of %s has $%s and brings home $%.0f, and the Prospector takes $%s",
                    crew,
                    kit.dollars(),
                    brings,
                    asked);
        }
        helper.succeed();
    }

    /** The stage ids that worlds have been saved with: none is ever taken out of here. */
    private static final List<String> SAVED_IDS =
            List.of("layer_2", "wreck_found", "layer_3", "layer_4", "layer_4_bottom", "layer_5");

    /**
     * A world saved at each stage goes on: its data reads, whoever joins it later gets a kit, and a shaft that was
     * half dug is as wide as it was (#2624). The text is what version 1 has written since #2345.
     */
    @GameTest
    public void aWorldSavedAtAnyStageGoesOn(GameTestHelper helper) throws CommandSyntaxException {
        for (String id : SAVED_IDS) {
            CompoundTag saved = TagParser.parseCompoundFully("""
                    {version: 1, started: {stage: "%s", crew: 1, charter: [I; 1, 2, 3, 4], players: [[I; 5, 6, 7, 8]],
                    unfitted: [], shaft: [I; 0, 64, 0], dug: 100, badger: 1b, refused: [], reached: []}}""".formatted(id));
            StartData data =
                    StartData.TYPE.codec().parse(NbtOps.INSTANCE, saved).getOrThrow();
            StartData.Started started = data.started()
                    .orElseThrow(() -> failure(helper, "a world saved at %s reads as not started late", id));
            expect(
                    helper,
                    data.isReadable()
                            && started.stage().getSerializedName().equals(id)
                            && started.dug() == 100
                            && started.players().size() == 1,
                    "a world saved at %s reads as %s",
                    id,
                    started);
            // Whoever joins next, and the pods the shaft was begun for.
            StageKits.rig(started.stage(), started.crew(), 2);
            int width = StageKits.of(started.stage(), started.crew()).pods().stream()
                    .mapToInt(rig -> rig.chassis().boreWidth())
                    .max()
                    .orElseThrow();
            int was = switch (started.stage()) {
                case LAYER_2, WRECK_FOUND -> 2;
                case LAYER_3 -> 3;
                case LAYER_4, LAYER_4_BOTTOM, LAYER_5 -> 4;
            };
            expect(helper, width == was, "at %s the shaft was %s wide and goes on %s wide", id, was, width);
        }
        helper.succeed();
    }

    /** The cheapest part, suit tier or bigger pod its pilot does not have, but for a second Badger. */
    private static OptionalLong next(StageKits.Rig rig) {
        LongStream.Builder prices = LongStream.builder();
        for (ComponentTrack track : ComponentTrack.values()) {
            int held = rig.parts().getOrDefault(track, 0);
            if (track.source() == ComponentTrack.Source.SOLD
                    && rig.chassis().takes(track)
                    && held < Math.min(track.maxTier(), rig.chassis().tierCap())) {
                prices.add(UpgradeTuning.DEFAULT.priceOver(track, held + 1, held));
            }
        }
        for (SuitTrack track : SuitTrack.values()) {
            if (rig.suit().tier(track) < track.maxTier()) {
                prices.add(track.price(rig.suit().tier(track) + 1));
            }
        }
        if (rig.chassis().equals(Chassis.MOLE)) {
            prices.add(HangarTuning.DEFAULT.restoreCost(Chassis.PROSPECTOR).money());
        }
        return prices.build().min();
    }

    /** A start of a newer build is not undone: the world counts as started, and the command refuses. */
    @GameTest
    public void aStartOfANewerBuildIsKeptAndNotRepeated(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        UnreadableChecks.assertSavedDataNoThrow(
                helper,
                "later start",
                server,
                StartData.TYPE,
                Map.of(
                        "the mark",
                        () -> expect(helper, LaterStart.began(server), "an unreadable start reads as none"),
                        "the command",
                        () -> expect(
                                helper,
                                LaterStart.begin(server, Stage.LAYER_2).isPresent(),
                                "a world is started over an unreadable start")));
        helper.succeed();
    }

    /** Every stage is a line of the lang file, and the ids that worlds, logs and the kit file keep never change. */
    @GameTest
    public void theStagesKeepTheirNames(GameTestHelper helper) {
        List<String> ids =
                Arrays.stream(Stage.values()).map(Stage::getSerializedName).toList();
        expect(
                helper,
                ids.equals(List.of("layer_2", "wreck_found", "layer_3", "layer_4", "layer_4_bottom", "layer_5")),
                "the stages are %s",
                ids);
        for (Stage stage : Stage.values()) {
            expect(
                    helper,
                    !stage.title().getString().contains("deepcharter."),
                    "%s has no name in the lang file",
                    stage);
        }
        helper.succeed();
    }

    /** A locator is told of with its own reach, and no locator not at all. */
    @GameTest
    public void theFinderIsToldOfAsFarAsItReaches(GameTestHelper helper) {
        WreckTuning tuning = WreckTuning.DEFAULT;
        for (int tier = 0; tier <= tuning.locatorRanges().size(); tier++) {
            boolean finds = tier > 0;
            String said =
                    TestArrivalLines.finder(tier).map(Component::getString).orElse("");
            expect(
                    helper,
                    finds
                            ? said.contains(" " + tuning.locatorRange(tier) + " m")
                                    && said.contains("unowned") != tuning.locatorFindsAny(tier)
                            : said.isEmpty(),
                    "a locator of tier %s is told of as: %s",
                    tier,
                    said);
        }
        helper.succeed();
    }

    /** A tick that fails after the mouth is dug paints again: air is then no ground of the pad's. */
    @GameTest
    public void aDugMouthIsNotPaintedAgain(GameTestHelper helper) {
        BlockPos mouth = new BlockPos(3, 2, 3);
        BlockPos gap = mouth.offset(2, 0, 0);
        BlockPos.betweenClosed(mouth.offset(-2, 0, -2), mouth.offset(2, 0, 2))
                .forEach(pos -> helper.setBlock(pos, Blocks.STONE));
        helper.setBlock(gap, Blocks.AIR);
        TestLaterStart.pave(helper.getLevel(), helper.absolutePos(mouth), 3);
        helper.assertBlockPresent(ColonyKit.HAZARD_BAND, mouth.offset(-2, 0, 0));
        helper.assertBlockPresent(ColonyKit.LUME_BAND, mouth.offset(2, 0, 2));
        helper.assertBlockPresent(Blocks.STONE, mouth.offset(1, 0, 0));
        helper.setBlock(mouth, Blocks.AIR);
        TestLaterStart.pave(helper.getLevel(), helper.absolutePos(mouth), 3);
        helper.assertBlockPresent(Blocks.AIR, gap);
        helper.succeed();
    }
}
