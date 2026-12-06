package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.ore.FindKind;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice.Cell;
import io.github.pkeppeler.deepcharter.scanner.ScannerRegistry;
import io.github.pkeppeler.deepcharter.scanner.SurveyMarks;
import io.github.pkeppeler.deepcharter.scanner.SurveySlipItem;
import io.github.pkeppeler.deepcharter.test.support.AbsoluteWrites;
import io.github.pkeppeler.deepcharter.test.support.FindBlocks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentUtils;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Server GameTests for the survey slip (#1653): it marks one undug find on its reader's scanner and is used up. */
public class SurveySlipTest {
    @GameTest
    public void aReadSlipMarksTheNearestFindAndIsUsedUp(GameTestHelper helper) {
        AbsoluteWrites.restoreOnFinish(helper);
        MockPlayer mock = MockPlayers.join(helper, "Surveyor");
        ServerPlayer reader = mock.player();
        reader.setGameMode(GameType.SURVIVAL);
        try {
            BlockPos stand = helper.absolutePos(new BlockPos(1, 2, 1));
            reader.teleportTo(stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5);
            BlockPos at = stand.relative(Direction.EAST, 3).below(2);
            BlockState find = FindBlocks.of(FindKind.COLONY_RELICS).in(LayerBlocks.GREEN_SHALE.defaultBlockState());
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
            ScanSlice slice = ScanSlice.scan(
                    helper.getLevel(), stand, Direction.EAST, 1, Chassis.MOLE, marks, ScanSlice.FindReach.NONE);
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

    /** More than {@link SurveyMarks#MAX} marks on disk: one past the cap reads as unreadable data, never throws. */
    @GameTest
    public void aSaveHoldingTooManyMarksReadsAsUnreadable(GameTestHelper helper) {
        ListTag marks = new ListTag();
        for (GlobalPos mark : tooManyMarks()) {
            marks.add(GlobalPos.CODEC.encodeStart(NbtOps.INSTANCE, mark).getOrThrow());
        }
        CompoundTag saved = new CompoundTag();
        saved.putInt(Versioned.VERSION_KEY, SurveyMarks.VERSION);
        saved.put("marks", marks);
        Versioned<SurveyMarks> read;
        try {
            read = SurveyMarks.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();
        } catch (RuntimeException e) {
            throw failure(helper, "a save holding %d marks should read as unreadable, it threw %s", marks.size(), e);
        }
        if (!(read instanceof Versioned.Unreadable<SurveyMarks>)) {
            throw failure(helper, "a save holding %d marks should read as unreadable, read %s", marks.size(), read);
        }
        helper.succeed();
    }

    /** More than {@link SurveyMarks#MAX} marks on the wire: the list codec refuses them before any are built. */
    @GameTest
    public void theWireRefusesTooManyMarks(GameTestHelper helper) {
        List<GlobalPos> marks = tooManyMarks();
        ByteBuf buf = Unpooled.buffer();
        ByteBufCodecs.VAR_INT.encode(buf, marks.size());
        for (GlobalPos mark : marks) {
            GlobalPos.STREAM_CODEC.encode(buf, mark);
        }
        try {
            SurveyMarks decoded = SurveyMarks.STREAM.decode(buf);
            throw failure(helper, "the wire should refuse %d marks, it decoded %s", marks.size(), decoded);
        } catch (DecoderException refused) {
            helper.succeed();
        }
    }

    private static List<GlobalPos> tooManyMarks() {
        List<GlobalPos> marks = new ArrayList<>();
        for (int i = 0; i <= SurveyMarks.MAX; i++) {
            marks.add(GlobalPos.of(Level.OVERWORLD, new BlockPos(i, 0, 0)));
        }
        return marks;
    }

    /** The slip's tooltip says what reading it does and how far it reaches. */
    @GameTest
    public void theSlipsTooltipSaysWhatReadingItDoes(GameTestHelper helper) {
        Optional<Component> line = SurveySlipItem.tooltip(new ItemStack(ScannerRegistry.SURVEY_SLIP));
        boolean told = line.map(Component::getContents)
                .filter(contents -> contents instanceof TranslatableContents translatable
                        && translatable.getKey().equals("item.deepcharter.survey_slip.tooltip")
                        && List.of(translatable.getArgs()).equals(List.of(SurveySlipItem.REACH)))
                .isPresent();
        if (!told) {
            throw failure(helper, "the survey slip's tooltip should say what reading it does, it says %s", line);
        }
        if (SurveySlipItem.tooltip(new ItemStack(ScannerRegistry.SCANNER_UNIT)).isPresent()) {
            throw failure(helper, "only a survey slip should get the slip's tooltip line");
        }
        helper.succeed();
    }

    /**
     * A seated reader's slip measures from the pod and along its facing, as the scanner's ruler does, not from the seat
     * above it: its line is the one the pod's own position gives.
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
                .setBlock(at, FindBlocks.of(FindKind.FOSSILS).in(LayerBlocks.GREEN_SHALE.defaultBlockState()), 3);
        String expected = SurveySlipItem.line(pod.blockPosition(), pod.getDirection(), at, FindKind.FOSSILS)
                .getString();
        read(reader, 1);
        helper.runAfterDelay(5, () -> {
            try {
                boolean right = mock.chatMessages().stream()
                        .anyMatch(message -> message.getString().equals(expected));
                if (!right) {
                    throw failure(helper, "the slip should read '%s', said %s", expected, mock.chatMessages());
                }
                helper.succeed();
            } finally {
                mock.leave();
                pod.discard();
            }
        });
    }

    /**
     * The line names the find's kind, not the find, and where it lies in the scanner's own words: facing east, a find
     * 30 west, 5 south and 12 down is 30 m behind, 5 m right and 12 m down.
     */
    @GameTest
    public void theSlipsLineNamesTheKindAndWhereInTheScannersWords(GameTestHelper helper) {
        expectLine(
                helper,
                new BlockPos(-30, -12, 5),
                Component.translatable("screen.deepcharter.scanner_view.behind", 30),
                Component.translatable("deepcharter.scanner.survey_slip.right", 5),
                Component.translatable("screen.deepcharter.scanner_view.down", 12));
        // A way the find is 0 m is left out: straight behind and below reads "4 M behind, 6 M down".
        expectLine(
                helper,
                new BlockPos(-4, -6, 0),
                Component.translatable("screen.deepcharter.scanner_view.behind", 4),
                Component.translatable("screen.deepcharter.scanner_view.down", 6));
        helper.succeed();
    }

    /** The line for a fossil at {@code at} from the origin, facing east, against the parts it should name. */
    private static void expectLine(GameTestHelper helper, BlockPos at, Component... where) {
        String line = SurveySlipItem.line(BlockPos.ZERO, Direction.EAST, at, FindKind.FOSSILS)
                .getString();
        String expected = Component.translatable(
                        "deepcharter.scanner.survey_slip.marked",
                        Component.translatable(FindKind.FOSSILS.nameKey()),
                        ComponentUtils.formatList(List.of(where), Component.literal(", ")))
                .getString();
        if (!line.equals(expected)) {
            throw failure(helper, "the line should read '%s', got '%s'", expected, line);
        }
    }

    /**
     * A mark lasts until its find is dug (#1653): with {@link SurveyMarks#MAX} undug finds marked, a slip is refused
     * and kept, with a line that names the cause and the fix; digging one marked find frees a mark for the next slip.
     */
    @GameTest
    public void aFullScannerRefusesTheSlipUntilAMarkedFindIsDug(GameTestHelper helper) {
        MockPlayer mock = MockPlayers.join(helper, "FullSurveyor");
        ServerPlayer reader = mock.player();
        reader.setGameMode(GameType.SURVIVAL);
        BlockPos stand = helper.absolutePos(new BlockPos(1, 2, 1));
        reader.teleportTo(stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5);
        BlockState find = FindBlocks.of(FindKind.CLAIM_TOOLS).in(LayerBlocks.GREEN_SHALE.defaultBlockState());
        List<BlockPos> finds = new ArrayList<>();
        for (int i = 0; i <= SurveyMarks.MAX; i++) {
            BlockPos at = stand.below(2).relative(Direction.EAST, i % 4).relative(Direction.SOUTH, i / 4);
            helper.getLevel().setBlock(at, find, 3);
            finds.add(at);
        }
        try {
            for (int i = 0; i < SurveyMarks.MAX; i++) {
                if (!read(reader, 1).consumesAction()) {
                    throw failure(helper, "slip %d of %d should mark a find", i + 1, SurveyMarks.MAX);
                }
            }
            InteractionResult refused = read(reader, 1);
            if (refused.consumesAction() || reader.getMainHandItem().getCount() != 1) {
                throw failure(
                        helper,
                        "with %d marks the slip should be refused and kept, got %s and %d slips",
                        SurveyMarks.MAX,
                        refused,
                        reader.getMainHandItem().getCount());
            }
            Set<Long> marked = SurveyMarks.of(reader);
            BlockPos dug = finds.stream()
                    .filter(at -> marked.contains(at.asLong()))
                    .findFirst()
                    .orElseThrow(() -> failure(helper, "no find is marked"));
            helper.getLevel().setBlock(dug, LayerBlocks.GREEN_SHALE.defaultBlockState(), 3);
            if (!read(reader, 1).consumesAction() || SurveyMarks.of(reader).size() != SurveyMarks.MAX) {
                throw failure(helper, "a dug find's mark should free a slot: %s", SurveyMarks.of(reader));
            }
        } catch (RuntimeException e) {
            mock.leave();
            throw e;
        }
        helper.runAfterDelay(3, () -> {
            try {
                if (!saidOnActionBar(mock, "deepcharter.scanner.survey_slip.full")) {
                    throw failure(helper, "the refusal should say the scanner is full: %s", mock.actionBarMessages());
                }
                helper.succeed();
            } finally {
                mock.leave();
            }
        });
    }

    /** Marks saved by another version: a slip is not read, is kept, and says so (m2-rules). */
    @GameTest
    public void unreadableMarksLeaveTheSlipUnused(GameTestHelper helper) {
        MockPlayer mock = MockPlayers.join(helper, "OldSurveyor");
        ServerPlayer reader = mock.player();
        reader.setGameMode(GameType.SURVIVAL);
        UnreadableChecks.makeUnreadable(reader, ScannerRegistry.SURVEY_MARKS);
        try {
            InteractionResult result = read(reader, 1);
            if (result.consumesAction() || reader.getMainHandItem().getCount() != 1) {
                throw failure(helper, "an unreadable mark list should leave the slip unused, got %s", result);
            }
        } catch (RuntimeException e) {
            mock.leave();
            throw e;
        }
        helper.runAfterDelay(3, () -> {
            try {
                if (!saidOnActionBar(mock, "deepcharter.scanner.survey_slip.unreadable")) {
                    throw failure(helper, "the slip should say its marks are from another version");
                }
                helper.succeed();
            } finally {
                mock.leave();
            }
        });
    }

    private static boolean saidOnActionBar(MockPlayer mock, String key) {
        return mock.actionBarMessages().stream()
                .anyMatch(line -> line.getContents() instanceof TranslatableContents contents
                        && contents.getKey().equals(key));
    }

    private static InteractionResult read(ServerPlayer reader, int count) {
        reader.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ScannerRegistry.SURVEY_SLIP, count));
        return ScannerRegistry.SURVEY_SLIP.use(reader.level(), reader, InteractionHand.MAIN_HAND);
    }
}
