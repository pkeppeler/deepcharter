package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.hangar.HangarView;
import io.github.pkeppeler.deepcharter.pod.HullPaint;
import io.github.pkeppeler.deepcharter.pod.PodCoat;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.PodChoice;
import io.github.pkeppeler.deepcharter.terminal.TerminalRefusal;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import io.github.pkeppeler.deepcharter.terminal.TerminalViewPayload;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.HangarViews;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Server GameTests for #1601 (ADR 0130): each pod wears its own paint. A registered pod wears its serial's stock paint
 * until a pilot picks one at the hangar console, where the first pick is free and a repaint costs its fee; the pick is
 * kept with the pod through a save, and the console's pod switch and screen get the paint and the price. An unowned pod
 * and a wreck take no paint, and an unreadable coat neither throws nor gives a coat away.
 */
public class PodCoatTest {
    private static final AtomicInteger PLAYERS = new AtomicInteger();
    private static final String ATTACHMENTS_KEY = "fabric:attachments";
    private static final String COAT_KEY = "deepcharter:pod_coat";
    /** Ticks the pod needs, once its chunk ticks, to fall through the shaft and cross. */
    private static final int CROSSING_TICKS = 200;

    /** A powered console with the charter's pod parked at it. */
    private record Scene(
            MockPlayer mock,
            CharterId charter,
            BlockPos console,
            PodEntity pod,
            List<String> refusals,
            AtomicReference<@Nullable HullPaint> switchShows) {
        ServerPlayer player() {
            return mock.player();
        }
    }

    /** The paint ids and their wire order are saved and sent, so they are pinned here, literally. */
    @GameTest
    public void thePaintIdsAndTheStockRuleArePinned(GameTestHelper helper) {
        List<String> ids = List.of("sand", "rust", "cobalt", "moss", "ochre", "plum");
        HullPaint[] paints = HullPaint.values();
        expect(helper, paints.length == ids.size(), "the paints are %s, the pins %s", List.of(paints), ids);
        for (int i = 0; i < paints.length; i++) {
            expect(
                    helper,
                    paints[i].id().equals(ids.get(i))
                            && HullPaint.byId(ids.get(i)).equals(Optional.of(paints[i])),
                    "paint %s should be '%s' at place %s",
                    paints[i],
                    ids.get(i),
                    i);
        }
        expect(helper, HullPaint.byId("teal").isEmpty(), "an id no paint has reads as none");
        // The serial's hash steps by one with its last digit: three Moles in a row wear three paints.
        Map<String, HullPaint> stock = Map.of(
                "MOLE-0001", HullPaint.PLUM,
                "MOLE-0002", HullPaint.SAND,
                "MOLE-0003", HullPaint.RUST,
                "PROSPECTOR-0001", HullPaint.MOSS,
                "TUG-0001", HullPaint.SAND);
        stock.forEach((serial, paint) -> expect(
                helper,
                HullPaint.stockFor(serial) == paint,
                "%s should wear %s from the day it is made, wears %s",
                serial,
                paint,
                HullPaint.stockFor(serial)));
        helper.succeed();
    }

    /**
     * The wire sends a paint by its place and refuses a place no paint has, in every codec that carries one, and the
     * console's view refuses a paint offer it does not know.
     */
    @GameTest
    public void theWireSendsAPaintByPlaceAndRefusesAnUnknownOne(GameTestHelper helper) {
        ByteBuf plum = Unpooled.buffer();
        HullPaint.STREAM_CODEC.encode(plum, HullPaint.PLUM);
        expect(
                helper,
                plum.readableBytes() == 1 && plum.getByte(0) == 5,
                "plum is sent as the single byte 5, sent %s bytes starting %s",
                plum.readableBytes(),
                plum.getByte(0));
        ByteBuf coat = Unpooled.buffer();
        PodCoat.STREAM.encode(coat, new PodCoat(Optional.of(HullPaint.PLUM)));
        expect(
                helper,
                coat.readableBytes() == 2 && coat.getByte(0) == 1 && coat.getByte(1) == 5,
                "a picked coat is sent as present, then the paint's place");
        ByteBuf option = Unpooled.buffer();
        PodChoice.Option.STREAM_CODEC.encode(
                option, new PodChoice.Option(new UUID(1L, 2L), "MOLE-0001", Optional.of(HullPaint.PLUM)));
        byte[] optionBytes = new byte[option.readableBytes()];
        option.readBytes(optionBytes);
        expect(helper, optionBytes[optionBytes.length - 1] == 5, "an option's paint is its last byte, 5 for plum");
        for (byte[] badPaint : List.of(new byte[] {6}, new byte[] {-1, -1, -1, -1, 15})) {
            refused(helper, "the paint", () -> HullPaint.STREAM_CODEC.decode(Unpooled.wrappedBuffer(badPaint)));
            refused(helper, "a coat", () -> PodCoat.STREAM.decode(Unpooled.wrappedBuffer(new byte[] {1}, badPaint)));
            refused(
                    helper,
                    "an option",
                    () -> PodChoice.Option.STREAM_CODEC.decode(
                            Unpooled.wrappedBuffer(Arrays.copyOf(optionBytes, optionBytes.length - 1), badPaint)));
        }
        HangarView repaint =
                HangarViews.of(HangarView.MoleState.NONE, HangarView.PaintOffer.REPAINT, HangarView.Job.NONE);
        ByteBuf view = Unpooled.buffer();
        HangarView.STREAM_CODEC.encode(view, repaint);
        expect(
                helper,
                HangarView.STREAM_CODEC.decode(view).equals(repaint),
                "the console's view crosses the wire with its paint offer");
        for (byte[] badOffer : List.of(new byte[] {5}, new byte[] {-1, -1, -1, -1, 15})) {
            refused(
                    helper,
                    "a console view",
                    () -> HangarView.STREAM_CODEC.decode(Unpooled.wrappedBuffer(new byte[] {0, 0}, badOffer)));
        }
        helper.succeed();
    }

    /** Decoding a paint place no paint has must throw (which disconnects the client), never clamp. */
    private static void refused(GameTestHelper helper, String what, Runnable decode) {
        try {
            decode.run();
        } catch (RuntimeException expected) {
            return;
        }
        throw failure(helper, "%s with no such paint should be refused on the wire", what);
    }

    /** The pick stays with the pod through a wreck's restore: the same pod, its coat untouched. */
    @GameTest
    public void thePickSurvivesAWrecksRestore(GameTestHelper helper) {
        PodEntity pod = helper.spawn(PodRegistry.POD, new Vec3(1.5, 2, 1.5));
        try {
            PodComponents.register(pod, new CharterId(UUID.randomUUID()));
            HullPaint picked = otherThan(HullPaint.stockFor(
                    PodComponents.registration(pod).orElseThrow().serial()));
            PodCoat.paint(pod, picked);
            pod.setHull(0f);
            expect(helper, Wrecks.isWreck(pod), "a pod at hull 0 is a wreck");
            Wrecks.restore(pod, 10f);
            expect(
                    helper,
                    !Wrecks.isWreck(pod) && PodCoat.paintOf(pod).equals(Optional.of(picked)),
                    "the restored pod still wears its pick %s, wears %s",
                    picked,
                    PodCoat.paintOf(pod));
            expect(helper, !PodCoat.firstPickFree(pod), "a restore gives no second free coat");
            helper.succeed();
        } finally {
            pod.discard();
        }
    }

    /** A breach crossing in place (ADR 0061), with a piloted pod: it arrives wearing its pick. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + CROSSING_TICKS)
    public void thePickCrossesABreach(GameTestHelper helper) {
        double x = 1900.5;
        double z = 1900.5;
        ServerLevel one = TestLayers.level(helper, 1);
        BlockPos column = BlockPos.containing(x, 0, z);
        RoomCarver.carvePocketBelow(one, 1, column.getX() - 1, column.getX() + 1, column.getZ() - 1, column.getZ() + 1);
        RoomCarver.carve(
                one,
                column.offset(-1, 0, -1).atY(TestLayers.band(one, 1).minY()),
                column.offset(1, 0, 1).atY(TestLayers.band(one, 1).minY() + 10),
                Blocks.AIR.defaultBlockState(),
                Block.UPDATE_ALL);
        MockPlayer mock = MockPlayers.join(helper, "coat-crossing");
        mock.teleportTo(one, TestLayers.vec(1, x, 8, z), 0, 0);
        PodEntity[] pod = {null};
        HullPaint[] picked = {null};
        FarChunks.awaitEntityTicking(helper, one, BlockPos.containing(x, TestLayers.worldY(1, 8), z), () -> {
            pod[0] = TestEntities.create(PodRegistry.POD, one);
            pod[0].setPos(x, TestLayers.worldY(1, 8), z);
            one.addFreshEntity(pod[0]);
            PodComponents.register(pod[0], new CharterId(UUID.randomUUID()));
            picked[0] = otherThan(HullPaint.stockFor(
                    PodComponents.registration(pod[0]).orElseThrow().serial()));
            PodCoat.paint(pod[0], picked[0]);
            if (!mock.player().startRiding(pod[0], true, false)) {
                throw failure(helper, "the mock could not board the pod");
            }
        });
        helper.succeedWhen(() -> {
            if (pod[0] == null) {
                throw failure(helper, "waiting for the chunk to tick entities");
            }
            if (!TestLayers.isIn(mock.player(), 2)) {
                throw failure(
                        helper,
                        "the rider is still in %s",
                        mock.player().level().dimension());
            }
            if (!(mock.player().getVehicle() instanceof PodEntity arrived)) {
                throw failure(
                        helper,
                        "the rider is on %s after crossing, not a pod",
                        mock.player().getVehicle());
            }
            expect(
                    helper,
                    PodCoat.paintOf(arrived).equals(Optional.of(picked[0])) && !PodCoat.firstPickFree(arrived),
                    "the pod arrives wearing its pick %s, wears %s",
                    picked[0],
                    PodCoat.paintOf(arrived));
        });
    }

    /** A registered pod wears its stock paint; an unowned pod wears none. */
    @GameTest
    public void aPodWearsItsSerialsStockPaintUntilAPick(GameTestHelper helper) {
        PodEntity unowned = helper.spawn(PodRegistry.POD, new Vec3(1.5, 2, 1.5));
        PodEntity owned = helper.spawn(PodRegistry.POD, new Vec3(4.5, 2, 1.5));
        try {
            expect(helper, PodCoat.paintOf(unowned).isEmpty(), "an unowned pod wears no paint");
            PodComponents.register(owned, new CharterId(UUID.randomUUID()));
            String serial = PodComponents.registration(owned).orElseThrow().serial();
            expect(
                    helper,
                    PodCoat.paintOf(owned).equals(Optional.of(HullPaint.stockFor(serial))),
                    "%s should wear its stock paint, wears %s",
                    serial,
                    PodCoat.paintOf(owned));
            expect(helper, PodCoat.firstPickFree(owned), "a new pod's first pick is free");
            HullPaint other = otherThan(PodCoat.paintOf(owned).orElseThrow());
            PodCoat.paint(owned, other);
            expect(helper, PodCoat.paintOf(owned).equals(Optional.of(other)), "the pick is worn");
            expect(helper, !PodCoat.firstPickFree(owned), "once picked, the next is a repaint");
            helper.succeed();
        } finally {
            unowned.discard();
            owned.discard();
        }
    }

    /**
     * At the console the first pick is free and paints the pod; a repaint costs its fee; the same paint, an unknown
     * paint and a pick a dollar short are refused and take nothing; the view names the paint and the price.
     */
    @GameTest
    public void theFirstCoatIsFreeAndARepaintCostsItsFee(GameTestHelper helper) {
        Scene scene = scene(helper);
        run(helper, scene, s -> {
            PodEntity pod = s.pod();
            HullPaint stock = PodCoat.paintOf(pod).orElseThrow();
            expect(
                    helper,
                    viewOf(s).paint() == HangarView.PaintOffer.FREE,
                    "the console offers the parked pod its free first coat");
            long start = balance(helper, s);
            expectRefusedWith(helper, s, stock.id(), "deepcharter.hangar.refusal.paint_same", "its own stock paint");
            expectRefusedWith(helper, s, "teal", "deepcharter.hangar.refusal.no_such_paint", "a paint with no id");
            HullPaint first = otherThan(stock);
            expect(helper, paint(s, first.id()).isEmpty(), "the first pick should be done");
            expect(helper, PodCoat.paintOf(pod).equals(Optional.of(first)), "the pod wears the first pick");
            expect(
                    helper,
                    balance(helper, s) == start,
                    "the first coat is free: %s, then %s",
                    start,
                    balance(helper, s));
            expect(
                    helper,
                    viewOf(s).paint() == HangarView.PaintOffer.REPAINT,
                    "after the first coat the console shows the repaint price");
            long price = HangarTuning.DEFAULT.repaintPrice();
            HullPaint second = otherThan(first);
            Charter charter = Charters.readableFind(server(helper), s.charter()).orElseThrow();
            expect(
                    helper,
                    TestMoney.spend(server(helper), s.charter(), charter.account() - (price - 1))
                            .isEmpty(),
                    "emptying the account to a dollar short should work");
            expectRefusedWith(
                    helper,
                    s,
                    second.id(),
                    "deepcharter.hangar.refusal.insufficient_funds",
                    "a repaint a dollar short");
            expect(helper, PodCoat.paintOf(pod).equals(Optional.of(first)), "a refused repaint changes nothing");
            expect(helper, TestMoney.deposit(server(helper), s.charter(), 1).isEmpty(), "the deposit should succeed");
            expect(helper, paint(s, second.id()).isEmpty(), "the repaint should be done");
            expect(helper, PodCoat.paintOf(pod).equals(Optional.of(second)), "the pod wears the repaint");
            s.switchShows().set(second);
            expect(
                    helper,
                    balance(helper, s) == 0,
                    "the repaint took its fee of $%s, left $%s",
                    price,
                    balance(helper, s));
        });
    }

    /** The console never serves an unowned pod, and a wreck takes no paint; each refusal says why. */
    @GameTest
    public void anUnownedPodAndAWreckTakeNoPaint(GameTestHelper helper) {
        Scene scene = scene(helper);
        PodEntity stray = helper.spawn(PodRegistry.POD, new Vec3(1.5, 2, 4.5));
        run(helper, scene, s -> {
            try {
                s.pod().discard();
                expectRefusedWith(
                        helper,
                        s,
                        HullPaint.RUST.id(),
                        "deepcharter.hangar.refusal.paint_no_pod",
                        "painting an unowned pod");
                expect(helper, PodCoat.paintOf(stray).isEmpty(), "the unowned pod still wears none");
                PodComponents.register(stray, s.charter());
                stray.setHull(0f);
                expectRefusedWith(
                        helper, s, HullPaint.RUST.id(), "deepcharter.hangar.refusal.paint_wreck", "painting a wreck");
                expect(helper, PodCoat.firstPickFree(stray), "a refused wreck keeps its free first coat");
            } finally {
                stray.discard();
            }
        });
    }

    /**
     * The pick is saved with the pod; a pod saved before coats existed loads wearing its stock paint, its first pick
     * free.
     */
    @GameTest
    public void thePickIsSavedAndAnOlderPodLoadsInItsStockPaint(GameTestHelper helper) {
        PodEntity pod = helper.spawn(PodRegistry.POD, new Vec3(1.5, 2, 1.5));
        PodComponents.register(pod, new CharterId(UUID.randomUUID()));
        String serial = PodComponents.registration(pod).orElseThrow().serial();
        HullPaint picked = otherThan(HullPaint.stockFor(serial));
        PodCoat.paint(pod, picked);
        CompoundTag saved = save(helper, pod);
        CompoundTag attachments = saved.getCompound(ATTACHMENTS_KEY).orElseThrow();
        expect(helper, attachments.contains(COAT_KEY), "the coat is saved, saved %s", attachments.keySet());
        PodEntity loaded = load(helper, saved);
        CompoundTag older = saved.copy();
        older.getCompound(ATTACHMENTS_KEY).orElseThrow().remove(COAT_KEY);
        PodEntity old = load(helper, older);
        try {
            expect(helper, PodCoat.paintOf(loaded).equals(Optional.of(picked)), "the pick loads with the pod");
            expect(helper, !PodCoat.firstPickFree(loaded), "a loaded pick is still a pick");
            expect(
                    helper,
                    PodCoat.paintOf(old).equals(Optional.of(HullPaint.stockFor(serial))) && PodCoat.firstPickFree(old),
                    "a pod saved before coats existed wears its stock paint with its first pick free");
            helper.succeed();
        } finally {
            pod.discard();
            loaded.discard();
            old.discard();
        }
    }

    /**
     * An unreadable coat (a newer build's) never throws on the render, view and pick paths: the pod shows its stock
     * paint, no first coat is given away, and a pick at the console is refused and takes nothing.
     */
    @GameTest
    public void anUnreadableCoatShowsTheStockPaintAndRefusesAPick(GameTestHelper helper) {
        Scene scene = scene(helper);
        run(helper, scene, s -> {
            PodEntity pod = s.pod();
            UnreadableChecks.makeUnreadable(pod, PodCoat.COAT);
            UnreadableChecks.assertNoThrow(
                    helper,
                    "pod coat",
                    Map.of(
                            "paint of",
                            () -> PodCoat.paintOf(pod),
                            "first pick free",
                            () -> PodCoat.firstPickFree(pod),
                            "hangar view",
                            () -> viewOf(s)));
            String serial = PodComponents.registration(pod).orElseThrow().serial();
            expect(
                    helper,
                    PodCoat.paintOf(pod).equals(Optional.of(HullPaint.stockFor(serial))),
                    "an unreadable coat shows the stock paint");
            expect(
                    helper,
                    viewOf(s).paint() == HangarView.PaintOffer.UNREADABLE,
                    "an unreadable coat is offered no free coat");
            long start = balance(helper, s);
            expectRefusedWith(
                    helper,
                    s,
                    otherThan(HullPaint.stockFor(serial)).id(),
                    "deepcharter.hangar.refusal.coat_unreadable",
                    "painting over an unreadable coat");
            expect(helper, balance(helper, s) == start, "the refusal took nothing");
            expect(
                    helper,
                    Versioned.readable(pod, PodCoat.COAT).isEmpty(),
                    "the unreadable coat is kept as it was, not overwritten");
        });
    }

    private static Scene scene(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        for (int x = 0; x <= 7; x++) {
            for (int z = 0; z <= 7; z++) {
                helper.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
            }
        }
        BlockPos console = helper.absolutePos(new BlockPos(1, 2, 1));
        helper.getLevel().setBlock(console, HangarTerminal.TYPE.block().defaultBlockState(), 3);
        MockPlayer mock = MockPlayers.join(helper, "painter-" + PLAYERS.incrementAndGet());
        mock.player().setGameMode(GameType.SURVIVAL);
        mock.announceChannel(TerminalViewPayload.TYPE);
        if (Charters.found(server, mock.player().getUUID(), "Paint Test " + PLAYERS.incrementAndGet())
                .isPresent()) {
            throw failure(helper, "founding the charter should succeed");
        }
        CharterId charter = Charters.charterOfOrThrow(server, mock.player().getUUID())
                .orElseThrow()
                .id();
        if (TestMoney.deposit(server, charter, 100).isPresent()) {
            throw failure(helper, "the deposit should succeed");
        }
        Vec3 centre = Vec3.atCenterOf(console);
        mock.teleportTo(
                helper.getLevel(),
                new Vec3(centre.x + 1, centre.y - mock.player().getEyeHeight(), centre.z),
                0,
                0);
        PodEntity pod = helper.spawn(PodRegistry.POD, new Vec3(3.5, 2, 1.5));
        PodComponents.register(pod, charter);
        return new Scene(mock, charter, console, pod, new ArrayList<>(), new AtomicReference<>());
    }

    /**
     * Runs {@code body} with the console powered, then puts the world's power back and clears the pod away. The
     * test passes once every refusal line the body expected has reached the player's action bar, which the mock records
     * a tick later.
     */
    private static void run(GameTestHelper helper, Scene scene, Consumer<Scene> body) {
        try {
            WorldData.with(server(helper), TownPower.TYPE, TownPowers.on(), () -> body.accept(scene));
        } finally {
            scene.pod().discard();
        }
        helper.succeedWhen(() -> {
            List<String> told = scene.mock().actionBarMessages().stream()
                    .map(line -> line.getContents() instanceof TranslatableContents contents ? contents.getKey() : "")
                    .toList();
            expect(
                    helper,
                    told.containsAll(scene.refusals()),
                    "the player should be told %s, was told %s",
                    scene.refusals(),
                    told);
            HullPaint shows = scene.switchShows().get();
            if (shows != null) {
                Optional<PodChoice.Option> shown =
                        lastView(helper, scene).pods().current();
                expect(
                        helper,
                        shown.flatMap(PodChoice.Option::paint).equals(Optional.of(shows)),
                        "the console's pod switch should name the paint the pod wears, %s, shows %s",
                        shows,
                        shown);
            }
        });
    }

    private static Optional<TerminalRefusal> paint(Scene scene, String paint) {
        CompoundTag args = new CompoundTag();
        args.putString(HangarTerminal.PAINT_KEY, paint);
        return Terminals.act(scene.player(), scene.console(), HangarTerminal.PAINT_POD, args);
    }

    /** Asks for {@code paint} and expects the console to refuse it, telling the player the line {@code key}. */
    private static void expectRefusedWith(GameTestHelper helper, Scene scene, String paint, String key, String what) {
        Optional<TerminalRefusal> refusal = paint(scene, paint);
        expect(
                helper,
                refusal.equals(Optional.of(TerminalRefusal.ACTION_REFUSED)),
                "%s should be refused, got %s",
                what,
                refusal);
        scene.refusals().add(key);
    }

    private static HangarView viewOf(Scene scene) {
        return HangarTerminal.view(
                server(scene.player()),
                scene.player(),
                Charters.readableCharterOf(
                        server(scene.player()), scene.player().getUUID()),
                scene.console());
    }

    /** The last view the console sent the player; the mock records it a tick after the action. */
    private static TerminalView lastView(GameTestHelper helper, Scene scene) {
        List<TerminalViewPayload> views = scene.mock().payloadsOf(TerminalViewPayload.class);
        if (views.isEmpty()) {
            throw failure(helper, "no view from the console yet");
        }
        return views.getLast().view();
    }

    private static long balance(GameTestHelper helper, Scene scene) {
        return Charters.readableFind(server(helper), scene.charter())
                .orElseThrow()
                .account();
    }

    /** The paint after {@code paint}, round the palette: never the same one. */
    private static HullPaint otherThan(HullPaint paint) {
        HullPaint[] paints = HullPaint.values();
        return paints[(paint.ordinal() + 1) % paints.length];
    }

    private static CompoundTag save(GameTestHelper helper, PodEntity pod) {
        TagValueOutput output = TagValueOutput.createWithContext(
                ProblemReporter.DISCARDING, helper.getLevel().registryAccess());
        pod.saveWithoutId(output);
        return output.buildResult();
    }

    private static PodEntity load(GameTestHelper helper, CompoundTag tag) {
        ServerLevel level = helper.getLevel();
        return (PodEntity) EntityType.create(
                        PodRegistry.POD,
                        TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), tag),
                        level,
                        EntitySpawnReason.LOAD)
                .orElseThrow(() -> failure(helper, "the saved pod did not load"));
    }

    private static MinecraftServer server(GameTestHelper helper) {
        return helper.getLevel().getServer();
    }

    private static MinecraftServer server(ServerPlayer player) {
        return player.level().getServer();
    }
}
