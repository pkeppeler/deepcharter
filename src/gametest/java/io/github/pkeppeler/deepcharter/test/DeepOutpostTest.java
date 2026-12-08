package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.outpost.BlockRatings;
import io.github.pkeppeler.deepcharter.outpost.DepthRatings;
import io.github.pkeppeler.deepcharter.outpost.OutpostBuilder;
import io.github.pkeppeler.deepcharter.outpost.OutpostData;
import io.github.pkeppeler.deepcharter.outpost.OutpostData.Outpost;
import io.github.pkeppeler.deepcharter.outpost.OutpostHabitability;
import io.github.pkeppeler.deepcharter.outpost.OutpostHabitability.Status;
import io.github.pkeppeler.deepcharter.outpost.OutpostKit;
import io.github.pkeppeler.deepcharter.outpost.OutpostRegistry;
import io.github.pkeppeler.deepcharter.outpost.RatingAxis;
import io.github.pkeppeler.deepcharter.outpost.RatingTuning;
import io.github.pkeppeler.deepcharter.outpost.Ratings;
import io.github.pkeppeler.deepcharter.suit.SuitState;
import io.github.pkeppeler.deepcharter.suit.SuitState.Mode;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.SettlingRooms;
import io.github.pkeppeler.deepcharter.test.support.SuitScenes;
import io.github.pkeppeler.deepcharter.test.support.SuitScenes.Hall;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for #1063: the outpost kit works at the floor of layer 3, the first layer that asks a rating, as it
 * does at layer 1's. A hall there is judged against layer 3's row: as built, the crust and rock the kit leaves in its
 * pit and hatch fall short, so it leaks and the suit keeps running inside; patched with rated blocks, it holds. A
 * charter still has one outpost a layer.
 */
public class DeepOutpostTest {
    private static final String SAMPLE = "deepcharter:campaign_sample";
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 400;
    private static final int LAYER = 3;

    /** The key of {@code message}, or its text when it is not translatable. */
    private static String keyOf(Component message) {
        return message.getContents() instanceof TranslatableContents translatable
                ? translatable.getKey()
                : message.getString();
    }

    /** Uses an outpost kit from {@code hall}'s owner's hand on the top of {@code clicked}, as a click does. */
    private static InteractionResult useKit(Hall hall, BlockPos clicked) {
        ItemStack kit = new ItemStack(OutpostRegistry.KIT);
        hall.player().setItemInHand(InteractionHand.MAIN_HAND, kit);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(clicked), Direction.UP, clicked, false);
        return kit.useOn(new UseOnContext(hall.player(), InteractionHand.MAIN_HAND, hit));
    }

    /**
     * The kit at height {@code y} is refused with {@code key}; nothing there needs carving, as the band decides first.
     */
    private static void expectRefusal(GameTestHelper helper, Hall hall, int y, String key, String where) {
        Optional<Component> refusal =
                OutpostBuilder.build(hall.player(), hall.level(), new BlockPos(7280, y, 7400), Direction.UP);
        expect(
                helper,
                refusal.map(DeepOutpostTest::keyOf).equals(Optional.of(key)),
                "the kit at %s (y=%d) is refused with %s, it said %s",
                where,
                y,
                key,
                refusal.map(Component::getString));
    }

    /** Every translation key in {@code line}, its arguments and its siblings, depth first. */
    private static List<String> keysIn(Component line) {
        List<String> keys = new ArrayList<>();
        if (line.getContents() instanceof TranslatableContents translatable) {
            keys.add(translatable.getKey());
            for (Object arg : translatable.getArgs()) {
                if (arg instanceof Component inner) {
                    keys.addAll(keysIn(inner));
                }
            }
        }
        line.getSiblings().forEach(sibling -> keys.addAll(keysIn(sibling)));
        return keys;
    }

    /** The leak line names slag brick as the fix, so slag brick must hold every built layer on the suit's axes. */
    @GameTest
    public void slagBrickHoldsEveryBuiltLayer(GameTestHelper helper) {
        for (int layer = 1; layer <= RatingTuning.DEFAULT.layers().size(); layer++) {
            Ratings row = DepthRatings.forLayer(layer).orElseThrow();
            List<RatingAxis> shortOn = BlockRatings.of(SlagBrick.BLOCK.defaultBlockState()).shortfalls(row).stream()
                    .filter(OutpostHabitability.AXES::contains)
                    .toList();
            expect(helper, shortOn.isEmpty(), "slag brick falls short of layer %d on %s", layer, shortOn);
        }
        helper.succeed();
    }

    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aKitAtTheLayerThreeFloorBuildsAHallThatLeaksUntilItsShellIsRated(GameTestHelper helper) {
        Hall hall = SuitScenes.stageHall(helper, LAYER, 7100, "deep-hall");
        // The sequence owns the success: the mock reads its chat a tick late, so the leak line is checked later.
        SuitScenes.hallSequence(helper, hall)
                .thenExecute(() -> SuitScenes.withFreshOutposts(hall, () -> built(helper, hall)))
                .thenExecuteAfter(2, () -> {
                    List<String> chat = hall.mock().chatMessages().stream()
                            .map(DeepOutpostTest::keyOf)
                            .toList();
                    expect(
                            helper,
                            chat.contains("message.deepcharter.outpost.built_leaks"),
                            "the builder is told the new hall leaks and how to fix it, chat held %s",
                            chat);
                    List<String> bar = hall.mock().actionBarMessages().stream()
                            .map(DeepOutpostTest::keyOf)
                            .toList();
                    expect(
                            helper,
                            bar.contains("message.deepcharter.outpost.built_leaking")
                                    && !bar.contains("message.deepcharter.outpost.built"),
                            "the action bar says the new hall leaks, not only that it is up: %s",
                            bar);
                })
                .thenSucceed();
    }

    /** Builds the layer 3 hall with the kit and checks it leaks, runs the suit, and holds once patched. */
    private static void built(GameTestHelper helper, Hall hall) {
        InteractionResult used = useKit(hall, hall.floor());
        expect(helper, used.consumesAction(), "the kit at the layer 3 floor should build, it gave %s", used);
        Outpost outpost = OutpostData.get(hall.level().getServer())
                .of(hall.charter(), LAYER)
                .orElseThrow(() -> new IllegalStateException("no outpost recorded in layer 3"));
        expect(
                helper,
                outpost.centre().equals(hall.floor())
                        && hall.level()
                                .getBlockState(hall.floor().offset(-2, 1, -4))
                                .is(TerminalTypes.FUEL_PUMP.block()),
                "the hall stands on the clicked block with its pump against the north wall: %s",
                outpost);
        Ratings row = DepthRatings.forLayer(LAYER).orElseThrow();
        Optional<Ratings> required = OutpostHabitability.requiredAt(hall.level(), outpost);
        expect(helper, required.equals(Optional.of(row)), "the hall is judged by layer 3's row, got %s", required);

        Status built = OutpostHabitability.of(hall.level(), outpost, required);
        List<String> named = keysIn(OutpostKit.leakLine(hall.level(), hall.floor())
                .orElseThrow(() -> new IllegalStateException("a layer 3 hall as built should leak")));
        expect(
                helper,
                named.containsAll(List.of(
                                "message.deepcharter.outpost.part.floor_middle",
                                "message.deepcharter.outpost.part.ceiling_hatch",
                                "block.deepcharter.slag_brick"))
                        && !named.contains("message.deepcharter.outpost.part.plating"),
                "the leak line names the floor's middle and the ceiling hatch, not the kit's plates, and slag brick: %s",
                named);
        expect(
                helper,
                !built.habitable() && built.unrated() > 0 && built.shortOn().contains(RatingAxis.PRESSURE),
                "as built, the crust and rock the kit leaves fall short of layer 3's pressure: %s",
                built);
        SuitScenes.setReserve(hall.player(), 60f, true);
        try {
            hall.standIn();
            SuitScenes.seconds(hall.player(), 1);
            SuitState leaking = SuitScenes.state(hall.player());
            expect(
                    helper,
                    leaking.mode() == Mode.LEAKING && leaking.reserve() < 60f,
                    "inside an unrated layer 3 hall the suit timer runs, it reads %s",
                    leaking);

            SuitScenes.rateShell(hall.level(), outpost, row);
            Status patched = OutpostHabitability.of(hall.level(), outpost, required);
            expect(helper, patched.habitable(), "a shell patched with slag brick holds layer 3: %s", patched);
            float before = SuitScenes.state(hall.player()).reserve();
            SuitScenes.seconds(hall.player(), 1);
            SuitState sheltered = SuitScenes.state(hall.player());
            expect(
                    helper,
                    sheltered.mode() == Mode.SHELTERED && sheltered.reserve() > before,
                    "a rated layer 3 hall shelters the suit and refills it, it reads %s",
                    sheltered);
        } finally {
            hall.player().setGameMode(GameType.SPECTATOR);
        }
    }

    /**
     * One outpost a layer still: a second kit of the charter at the layer 3 floor is refused and kept, the charter's
     * layer 1 kit still builds beside it, and layer 2's floor and the unbuilt depth take none.
     */
    @GameTest(environment = CampaignEnvironments.C, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aCharterHasOneOutpostAtEachFloorThatTakesTheKit(GameTestHelper helper) {
        Hall hall = SuitScenes.stageHall(helper, LAYER, 7160, "deep-second");
        ServerLevel level = hall.level();
        BlockPos second = SettlingRooms.kitFloor(level, LAYER, 7220);
        BlockPos layerOne = SettlingRooms.kitFloor(level, 1, 7160);
        FarChunks.awaitAllEntityTicking(
                helper,
                level,
                List.of(hall.floor(), second, layerOne),
                () -> SuitScenes.withFreshOutposts(hall, () -> {
                    hall.build();
                    Optional<Component> again = OutpostBuilder.build(hall.player(), level, second, Direction.UP);
                    expect(
                            helper,
                            again.map(DeepOutpostTest::keyOf)
                                    .equals(Optional.of("message.deepcharter.outpost.has_one")),
                            "a second kit of the charter in layer 3 is refused as has_one, it said %s",
                            again.map(Component::getString));
                    InteractionResult refused = useKit(hall, second);
                    expect(
                            helper,
                            !refused.consumesAction()
                                    && !hall.player()
                                            .getItemInHand(InteractionHand.MAIN_HAND)
                                            .isEmpty(),
                            "a refused second kit stays in the hand, the use gave %s",
                            refused);
                    // The layer 1 hall stands at the layer 3 hall's x and z: halls of different layers never overlap.
                    Optional<Component> first = OutpostBuilder.build(hall.player(), level, layerOne, Direction.UP);
                    expect(
                            helper,
                            first.isEmpty(),
                            "the charter's first layer 1 kit still builds under its layer 3 hall, it said %s",
                            first.map(Component::getString));
                    expect(
                            helper,
                            OutpostKit.leakLine(level, layerOne).isEmpty(),
                            "a layer 1 hall holds as built, so the kit says no leak");
                    OutpostData data = OutpostData.get(level.getServer());
                    expect(
                            helper,
                            data.of(hall.charter(), LAYER).isPresent()
                                    && data.of(hall.charter(), 1).isPresent()
                                    && data.all().size() == 2,
                            "one outpost in layer 1 and one in layer 3, the data holds %s",
                            data.all());
                    int crust = LayerTuning.DEFAULT.crustThickness() - 1;
                    expectRefusal(
                            helper,
                            hall,
                            TestLayers.band(level, 2).minY() + crust,
                            "message.deepcharter.outpost.served_from_above",
                            "layer 2's floor");
                    expectRefusal(
                            helper,
                            hall,
                            CampaignBands.UNBUILT.minY() + crust,
                            "message.deepcharter.outpost.not_here",
                            "the unbuilt depth, which has no band");
                    helper.succeed();
                }));
    }
}
