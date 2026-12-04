package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.ore.FindKind;
import io.github.pkeppeler.deepcharter.ore.FindRegistry;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice.Cell;
import io.github.pkeppeler.deepcharter.scanner.ScannerRegistry;
import io.github.pkeppeler.deepcharter.scanner.SurveyMarks;
import io.github.pkeppeler.deepcharter.scanner.SurveySlipItem;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Server GameTests for the survey slip (#1653): it marks one undug find on its reader's scanner and is used up. */
public class SurveySlipTest {
    @GameTest
    public void aReadSlipMarksTheNearestFindAndIsUsedUp(GameTestHelper helper) {
        MockPlayer mock = MockPlayers.join(helper, "Surveyor");
        ServerPlayer reader = mock.player();
        reader.setGameMode(GameType.SURVIVAL);
        try {
            BlockPos stand = helper.absolutePos(new BlockPos(1, 2, 1));
            reader.teleportTo(stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5);
            BlockPos at = stand.relative(Direction.EAST, 3).below(2);
            BlockState find =
                    FindRegistry.block(FindKind.COLONY_RELICS).in(LayerBlocks.GREEN_SHALE.defaultBlockState());
            helper.getLevel().setBlock(at, find, 3);

            InteractionResult result = read(reader, 2);
            Set<Long> marks = SurveyMarks.of(reader);
            if (!result.consumesAction() || !marks.contains(at.asLong())) {
                throw failure(helper, "reading the slip should mark the find at %s, got %s and %s", at, result, marks);
            }
            if (reader.getMainHandItem().getCount() != 1) {
                throw failure(
                        helper,
                        "a read slip should be used up: %s left of 2",
                        reader.getMainHandItem().getCount());
            }
            ScanSlice slice = ScanSlice.scan(helper.getLevel(), stand, Direction.EAST, 1, Chassis.MOLE, marks);
            if (!(slice.cell(3, -2) instanceof Cell.Find)) {
                throw failure(helper, "a tier 1 scanner should show the marked find, got %s", slice.cell(3, -2));
            }

            read(reader, 1);
            if (SurveyMarks.of(reader).stream()
                            .filter(mark -> mark == at.asLong())
                            .count()
                    != 1) {
                throw failure(helper, "a second slip should not mark the same find again");
            }

            helper.getLevel().setBlock(at, Blocks.AIR.defaultBlockState(), 3);
            helper.getLevel().setBlock(at.below(), find, 3);
            read(reader, 1);
            Set<Long> after = SurveyMarks.of(reader);
            if (after.contains(at.asLong()) || !after.contains(at.below().asLong())) {
                throw failure(helper, "a dug find's mark should go and the new find be marked: %s", after);
            }
        } finally {
            mock.leave();
        }
        helper.succeed();
    }

    /**
     * A seated reader's slip measures from the pod, as the scanner's ruler does, not from the seat above it: a find 4
     * south of the pod and 2 below it reads "4 m south and 2 m down".
     */
    @GameTest
    public void aSeatedReadersSlipMeasuresFromThePod(GameTestHelper helper) {
        MockPlayer mock = MockPlayers.join(helper, "SeatedSurveyor");
        ServerPlayer reader = mock.player();
        reader.setGameMode(GameType.SURVIVAL);
        BlockPos stand = helper.absolutePos(new BlockPos(1, 2, 1));
        PodEntity pod = TestEntities.create(PodRegistry.POD, helper.getLevel());
        // On a block corner, as a pod that drove there stands: the seat is then in a block beside the pod's own.
        pod.setPos(stand.getX(), stand.getY(), stand.getZ());
        helper.getLevel().addFreshEntity(pod);
        reader.teleportTo(stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5);
        if (!reader.startRiding(pod)) {
            mock.leave();
            pod.discard();
            throw failure(helper, "the reader could not take the seat");
        }
        BlockPos at = pod.blockPosition().relative(Direction.SOUTH, 4).below(2);
        helper.getLevel()
                .setBlock(at, FindRegistry.block(FindKind.FOSSILS).in(LayerBlocks.GREEN_SHALE.defaultBlockState()), 3);
        read(reader, 1);
        helper.runAfterDelay(5, () -> {
            try {
                boolean right = mock.chatMessages().stream()
                        .anyMatch(message -> message.getContents() instanceof TranslatableContents contents
                                && contents.getKey().equals("deepcharter.scanner.survey_slip.marked")
                                && contents.getArgs()[1].equals(4)
                                && contents.getArgs()[3].equals(2));
                if (!right) {
                    throw failure(helper, "the slip should read 4 m south and 2 m down, said %s", mock.chatMessages());
                }
                helper.succeed();
            } finally {
                mock.leave();
                pod.discard();
            }
        });
    }

    /** The line names the kind, the distance and the way, not which find. */
    @GameTest
    public void theSlipsLineNamesTheKindDistanceAndWay(GameTestHelper helper) {
        Component line = SurveySlipItem.line(BlockPos.ZERO, new BlockPos(-30, -12, 5), FindKind.FOSSILS);
        if (!(line.getContents() instanceof TranslatableContents contents)
                || !contents.getKey().equals("deepcharter.scanner.survey_slip.marked")) {
            throw failure(helper, "the slip's line is %s", line);
        }
        Object[] args = contents.getArgs();
        boolean right = args[0] instanceof Component kind
                && kind.getContents() instanceof TranslatableContents named
                && named.getKey().equals(FindKind.FOSSILS.nameKey())
                && args[1].equals(30)
                && args[2] instanceof Component way
                && way.getString()
                        .equals(Component.translatable("deepcharter.scanner.survey_slip.west")
                                .getString())
                && args[3].equals(12);
        if (!right) {
            throw failure(helper, "the line should name a fossil 30 m west and 12 m down, got %s", line);
        }
        helper.succeed();
    }

    private static InteractionResult read(ServerPlayer reader, int count) {
        reader.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ScannerRegistry.SURVEY_SLIP, count));
        return ScannerRegistry.SURVEY_SLIP.use(reader.level(), reader, InteractionHand.MAIN_HAND);
    }
}
