package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterData;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.handbook.HandbookTriggers;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.PodChoice;
import io.github.pkeppeler.deepcharter.terminal.TerminalActionPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalBlockEntity;
import io.github.pkeppeler.deepcharter.terminal.TerminalClosedPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalEvents;
import io.github.pkeppeler.deepcharter.terminal.TerminalFeature;
import io.github.pkeppeler.deepcharter.terminal.TerminalRefusal;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import io.github.pkeppeler.deepcharter.terminal.TerminalViewPayload;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TerminalTestTypes;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.transmission.TransmissionData;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for the terminal framework (#59): validated actions, the power a terminal needs, and the rest of the
 * terminal rules (access, unreadable data, unbreakable blocks, registration). What the fuse does is {@link
 * TownPowerTest}.
 *
 * <p>The power is one per world. A test that needs it off or on swaps in its own for its duration and puts the world's
 * back at the end. Each such test does all its work inside its first tick, so no two of them overlap. Test handlers
 * live on the test-only types of {@link TerminalTestTypes}, never on a colony terminal.
 */
public class TerminalFrameworkTest {
    private static final List<TerminalType> COLONY = List.of(
            TerminalTypes.FUEL_PUMP,
            TerminalTypes.ORE_PROCESSOR,
            TerminalTypes.UPGRADE_TERMINAL,
            TerminalTypes.REPAIR_STATION);
    private static final Identifier UNKNOWN = Identifier.fromNamespaceAndPath("deepcharter_test", "unknown");
    private static final TagKey<Block> TERMINALS =
            TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath("deepcharter", "terminals"));

    private static final List<String> OPENED_LOG = new ArrayList<>();

    static {
        TerminalEvents.OPENED.register((server, type, player, pos) ->
                OPENED_LOG.add(type.id() + "/" + player.getGameProfile().name()));
    }

    /** Runs {@code body} with the town's power off, and puts the world's own power back after. */
    private static void unpowered(MinecraftServer server, Runnable body) {
        WorldData.swap(server)
                .with(TownPower.TYPE, new TownPower())
                .with(CharterData.TYPE, new CharterData())
                .with(TransmissionData.TYPE, new TransmissionData())
                .run(body);
    }

    private static BlockPos place(GameTestHelper helper, TerminalType type, int x) {
        BlockPos relative = new BlockPos(x, 1, 0);
        helper.setBlock(relative, type.block().defaultBlockState());
        return helper.absolutePos(relative);
    }

    /** A mock player, in survival, founding a charter of their own. */
    private static MockPlayer charterMember(GameTestHelper helper, String name) {
        MockPlayer mock = outsider(helper, name);
        MinecraftServer server = helper.getLevel().getServer();
        if (Charters.found(
                        server,
                        mock.player().getUUID(),
                        name + " " + UUID.randomUUID().toString().substring(0, 8))
                .isPresent()) {
            throw failure(helper, "founding a charter for %s should succeed", name);
        }
        return mock;
    }

    /** A mock player, in survival, on no charter. */
    private static MockPlayer outsider(GameTestHelper helper, String name) {
        MockPlayer mock = MockPlayers.join(helper, name);
        mock.player().setGameMode(GameType.SURVIVAL);
        return mock;
    }

    /** Puts the player {@code distance} blocks from the middle of {@code pos}, with their eyes level with it. */
    private static void stand(GameTestHelper helper, MockPlayer mock, BlockPos pos, double distance) {
        Vec3 centre = Vec3.atCenterOf(pos);
        mock.teleportTo(
                helper.getLevel(),
                new Vec3(centre.x + distance, centre.y - mock.player().getEyeHeight(), centre.z),
                0,
                0);
    }

    private static void expectRefused(
            GameTestHelper helper, TerminalRefusal expected, Optional<TerminalRefusal> actual, String what) {
        if (!actual.equals(Optional.of(expected))) {
            throw failure(helper, "%s should be refused with %s, got %s", what, expected, actual);
        }
    }

    private static void expectDone(GameTestHelper helper, Optional<TerminalRefusal> refusal, String what) {
        if (refusal.isPresent()) {
            throw failure(helper, "%s should succeed, was refused: %s", what, refusal.get());
        }
    }

    @GameTest
    public void thePowerServesASecondCharter(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        TerminalType type = TerminalTestTypes.POWERED;
        unpowered(server, () -> {
            MockPlayer first = charterMember(helper, "FirstCharter");
            MockPlayer second = charterMember(helper, "SecondCharter");
            Charter secondCharter =
                    Charters.charterOfOrThrow(server, second.player().getUUID()).orElseThrow();
            BlockPos terminal = place(helper, type, 0);
            stand(helper, first, terminal, 2);
            stand(helper, second, terminal, 3);

            int before = TerminalTestTypes.pings();
            expectRefused(
                    helper,
                    TerminalRefusal.NO_POWER,
                    Terminals.act(second.player(), terminal, TerminalTestTypes.PING, new CompoundTag()),
                    "the second charter's action before the fuse is in");

            if (!Terminals.powerOn(first.player()) || Terminals.powerOn(second.player())) {
                throw failure(helper, "the power goes on once");
            }

            expectDone(
                    helper,
                    Terminals.act(second.player(), terminal, TerminalTestTypes.PING, new CompoundTag()),
                    "the second charter's action after the first put the fuse in");
            if (TerminalTestTypes.pings() != before + 1
                    || !TerminalTestTypes.lastPinger().equals(Optional.of(Optional.of(secondCharter)))) {
                throw failure(
                        helper,
                        "the action should run once, for the second charter: pings %s -> %s, charter %s",
                        before,
                        TerminalTestTypes.pings(),
                        TerminalTestTypes.lastPinger());
            }
        });
        helper.succeed();
    }

    @GameTest
    public void actionsAreValidated(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        TerminalType type = TerminalTestTypes.POWERED;
        unpowered(server, () -> {
            MockPlayer member = charterMember(helper, "Member");
            MockPlayer outsider = outsider(helper, "Outsider");
            BlockPos terminal = place(helper, type, 0);
            CompoundTag none = new CompoundTag();
            int before = TerminalTestTypes.pings();

            stand(helper, member, terminal, 2);
            expectRefused(
                    helper,
                    TerminalRefusal.NO_POWER,
                    Terminals.act(member.player(), terminal, TerminalTestTypes.PING, none),
                    "an action at a terminal with no power");
            expectRefused(
                    helper,
                    TerminalRefusal.NO_POWER,
                    Terminals.open(member.player(), terminal),
                    "opening a terminal with no power");
            if (!Terminals.powerOn(member.player())) {
                throw failure(helper, "the power should go on");
            }

            stand(helper, member, terminal, 5.5);
            expectDone(
                    helper,
                    Terminals.act(member.player(), terminal, TerminalTestTypes.PING, none),
                    "an action from inside the range");
            expectDone(helper, Terminals.open(member.player(), terminal), "opening from inside the range");
            if (TerminalTestTypes.pings() != before + 1) {
                throw failure(helper, "the action should have run once");
            }

            stand(helper, member, terminal, 6.5);
            expectRefused(
                    helper,
                    TerminalRefusal.TOO_FAR,
                    Terminals.act(member.player(), terminal, TerminalTestTypes.PING, none),
                    "an action from too far");
            expectRefused(
                    helper, TerminalRefusal.TOO_FAR, Terminals.open(member.player(), terminal), "opening from too far");

            stand(helper, outsider, terminal, 2);
            expectRefused(
                    helper,
                    TerminalRefusal.NOT_ON_A_CHARTER,
                    Terminals.act(outsider.player(), terminal, TerminalTestTypes.PING, none),
                    "an action from a player on no charter");
            expectRefused(
                    helper,
                    TerminalRefusal.NOT_ON_A_CHARTER,
                    Terminals.open(outsider.player(), terminal),
                    "opening by a player on no charter");

            stand(helper, member, terminal, 2);
            expectRefused(
                    helper,
                    TerminalRefusal.NO_SUCH_ACTION,
                    Terminals.act(member.player(), terminal, UNKNOWN, none),
                    "an action nobody registered");
            expectRefused(
                    helper,
                    TerminalRefusal.ACTION_REFUSED,
                    Terminals.act(member.player(), terminal, TerminalTestTypes.DENY, none),
                    "an action whose handler refuses");
            expectRefused(
                    helper,
                    TerminalRefusal.NO_SUCH_TERMINAL,
                    Terminals.act(member.player(), terminal.above(3), TerminalTestTypes.PING, none),
                    "an action at a position with no terminal");
            expectRefused(
                    helper,
                    TerminalRefusal.NO_SUCH_TERMINAL,
                    Terminals.open(member.player(), terminal.above(3)),
                    "opening a position with no terminal");

            if (TerminalTestTypes.pings() != before + 1) {
                throw failure(
                        helper,
                        "no refused action may have run its handler, pings went from %s to %s",
                        before,
                        TerminalTestTypes.pings());
            }
        });
        helper.succeed();
    }

    /** #2431: the view that answers a refused press says why, whatever refused it; one that ends the page closes it. */
    @GameTest
    public void everyRefusalIsToldOnceOnThePageOrClosesIt(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer[] pressed = new MockPlayer[2];
        BlockPos terminal = place(helper, TerminalTestTypes.POWERED, 0);
        unpowered(server, () -> {
            MockPlayer member = charterMember(helper, "Refused");
            pressed[0] = member;
            member.announceChannel(TerminalViewPayload.TYPE);
            member.announceChannel(TerminalClosedPayload.TYPE);
            // A second player at the same terminal, who presses nothing.
            MockPlayer beside = charterMember(helper, "Bystander");
            pressed[1] = beside;
            beside.announceChannel(TerminalViewPayload.TYPE);
            beside.announceChannel(TerminalClosedPayload.TYPE);
            stand(helper, beside, terminal, 2);
            CompoundTag none = new CompoundTag();
            stand(helper, member, terminal, 2);
            Terminals.act(member.player(), terminal, TerminalTestTypes.PING, none);
            if (!Terminals.powerOn(member.player())) {
                throw failure(helper, "the power should go on");
            }
            Terminals.act(member.player(), terminal, UNKNOWN, none);
            Terminals.act(member.player(), terminal, TerminalTestTypes.DENY, none);
            expectDone(helper, Terminals.act(member.player(), terminal, TerminalTestTypes.PING, none), "a ping");
            stand(helper, member, terminal, 6.5);
            Terminals.act(member.player(), terminal, TerminalTestTypes.PING, none);
        });
        List<Component> refusals = List.of(
                TerminalRefusal.NO_POWER.message(),
                TerminalRefusal.NO_SUCH_ACTION.message(),
                Component.literal("denied for the test"),
                TerminalRefusal.TOO_FAR.message());
        // The mock reads what it was sent on the ticks after.
        helper.runAfterDelay(5, () -> {
            MockPlayer member = pressed[0];
            // The powering of the town may say things of its own on the bar.
            List<Component> bar = member.actionBarMessages().stream()
                    .filter(refusals::contains)
                    .toList();
            if (!bar.equals(refusals)) {
                throw failure(helper, "the bar should tell each refusal once, got %s", member.actionBarMessages());
            }
            if (!pressed[1].payloadsOf(TerminalViewPayload.class).isEmpty()
                    || !pressed[1].payloadsOf(TerminalClosedPayload.class).isEmpty()) {
                throw failure(helper, "only the one who pressed is answered, the other got a view or a closed page");
            }
            List<TerminalView> views = member.payloadsOf(TerminalViewPayload.class).stream()
                    .map(TerminalViewPayload::view)
                    .toList();
            List<Optional<Component>> told =
                    views.stream().map(TerminalView::refusal).toList();
            // One view for each press: the ping that was done says nothing, and out of reach there is none.
            if (!told.equals(List.of(
                    Optional.of(refusals.get(0)),
                    Optional.of(refusals.get(1)),
                    Optional.of(refusals.get(2)),
                    Optional.empty()))) {
                throw failure(helper, "each answer should carry its own refusal, got %s", told);
            }
            for (TerminalView view : views) {
                if (view.opens()) {
                    throw failure(helper, "the answer to a press opens no page, got %s", view);
                }
                if (!roundTrip(view).equals(view)) {
                    throw failure(helper, "the view should survive the wire, got %s", roundTrip(view));
                }
            }
            List<TerminalClosedPayload> closed = member.payloadsOf(TerminalClosedPayload.class);
            if (!closed.equals(List.of(new TerminalClosedPayload(terminal)))) {
                throw failure(helper, "only the press from out of reach closes the page, got %s", closed);
            }
            helper.succeed();
        });
    }

    @GameTest
    public void aSpoofedPositionOnAnotherBlockIsNoTerminal(GameTestHelper helper) {
        MockPlayer member = charterMember(helper, "Spoofer");
        BlockPos chest = helper.absolutePos(new BlockPos(0, 1, 0));
        helper.setBlock(new BlockPos(0, 1, 0), Blocks.CHEST.defaultBlockState());
        stand(helper, member, chest, 2);
        expectRefused(
                helper,
                TerminalRefusal.NO_SUCH_TERMINAL,
                Terminals.open(member.player(), chest),
                "opening a chest as a terminal");
        expectRefused(
                helper,
                TerminalRefusal.NO_SUCH_TERMINAL,
                Terminals.act(member.player(), chest, TerminalTestTypes.PING, new CompoundTag()),
                "an action at a chest");
        helper.succeed();
    }

    @GameTest
    public void aTerminalThatNeedsNoPowerWorksForAnyoneFromTheStart(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        TerminalType type = TerminalTestTypes.OPEN;
        unpowered(server, () -> {
            MockPlayer outsider = outsider(helper, "Newcomer");
            BlockPos terminal = place(helper, type, 0);
            stand(helper, outsider, terminal, 2);
            int before = TerminalTestTypes.pings();
            OPENED_LOG.clear();

            if (type.needsPower() || type.access() != TerminalType.Access.ANYONE || !Terminals.canServe(server, type)) {
                throw failure(helper, "the open terminal needs no power, and is online for anyone");
            }
            expectDone(helper, Terminals.open(outsider.player(), terminal), "a player on no charter opening it");
            expectDone(
                    helper,
                    Terminals.act(outsider.player(), terminal, TerminalTestTypes.PING, new CompoundTag()),
                    "a player on no charter acting at it");
            if (TerminalTestTypes.pings() != before + 1
                    || !TerminalTestTypes.lastPinger().equals(Optional.of(Optional.empty()))
                    || !OPENED_LOG.equals(List.of(type.id() + "/Newcomer"))) {
                throw failure(
                        helper,
                        "the action runs with no charter and the open is announced once: pings %s -> %s, charter %s, opened %s",
                        before,
                        TerminalTestTypes.pings(),
                        TerminalTestTypes.lastPinger(),
                        OPENED_LOG);
            }

            stand(helper, outsider, terminal, 6.5);
            expectRefused(
                    helper,
                    TerminalRefusal.TOO_FAR,
                    Terminals.open(outsider.player(), terminal),
                    "opening it from too far");
        });
        helper.succeed();
    }

    @GameTest
    public void blockUseOpensTheTerminalOnTheServer(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        WorldData.with(server, TownPower.TYPE, TownPowers.on(), () -> {
            MockPlayer member = charterMember(helper, "User");
            BlockPos pump = place(helper, TerminalTypes.FUEL_PUMP, 0);
            stand(helper, member, pump, 2);
            OPENED_LOG.clear();

            BlockState blockState = helper.getLevel().getBlockState(pump);
            blockState.useWithoutItem(
                    helper.getLevel(),
                    member.player(),
                    new BlockHitResult(Vec3.atCenterOf(pump), Direction.UP, pump, false));
            if (!OPENED_LOG.equals(List.of(TerminalTypes.FUEL_PUMP.id() + "/User"))) {
                throw failure(
                        helper, "using the block should open the terminal for the player, opened: %s", OPENED_LOG);
            }
            stand(helper, member, pump, 6.5);
            OPENED_LOG.clear();
            blockState.useWithoutItem(
                    helper.getLevel(),
                    member.player(),
                    new BlockHitResult(Vec3.atCenterOf(pump), Direction.UP, pump, false));
            if (!OPENED_LOG.isEmpty()) {
                throw failure(helper, "using the block from too far must not open it: %s", OPENED_LOG);
            }
        });
        helper.succeed();
    }

    @GameTest
    public void unreadablePowerDataRefusesInsteadOfThrowing(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer member = charterMember(helper, "Unlucky");
        MockPlayer outsider = outsider(helper, "Newcomer");
        BlockPos pump = place(helper, TerminalTypes.FUEL_PUMP, 0);
        BlockPos open = place(helper, TerminalTestTypes.OPEN, 1);
        stand(helper, member, pump, 2);
        stand(helper, outsider, open, 2);
        OPENED_LOG.clear();

        Map<String, Runnable> paths = new LinkedHashMap<>();
        paths.put(
                "open",
                () -> expectRefused(
                        helper,
                        TerminalRefusal.STATE_UNREADABLE,
                        Terminals.open(member.player(), pump),
                        "opening with unreadable power data"));
        paths.put(
                "use",
                () -> helper.getLevel()
                        .getBlockState(pump)
                        .useWithoutItem(
                                helper.getLevel(),
                                member.player(),
                                new BlockHitResult(Vec3.atCenterOf(pump), Direction.UP, pump, false)));
        paths.put("handbook power credit", () -> HandbookTriggers.creditPast(server, member.player()));
        paths.put("terminal that needs no power", () -> {
            int opened = OPENED_LOG.size();
            expectDone(
                    helper,
                    Terminals.open(outsider.player(), open),
                    "a terminal that needs no power state still opens");
            if (OPENED_LOG.size() != opened + 1) {
                throw failure(helper, "the terminal that needs no power state opens once");
            }
        });
        UnreadableChecks.assertSavedDataNoThrow(helper, "town power", server, TownPower.TYPE, paths);
        if (OPENED_LOG.stream()
                .anyMatch(entry -> entry.startsWith(TerminalTypes.FUEL_PUMP.id().toString()))) {
            throw failure(helper, "a refused request opens nothing");
        }
        helper.succeed();
    }

    @GameTest
    public void unreadableCharterDataRefusesInsteadOfThrowing(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer member = charterMember(helper, "Stranded");
        BlockPos pump = place(helper, TerminalTypes.FUEL_PUMP, 0);
        BlockPos open = place(helper, TerminalTestTypes.OPEN, 1);
        stand(helper, member, pump, 2);
        Map<String, Runnable> paths = new LinkedHashMap<>();
        paths.put(
                "open",
                () -> expectRefused(
                        helper,
                        TerminalRefusal.STATE_UNREADABLE,
                        Terminals.open(member.player(), pump),
                        "opening with unreadable charter data"));
        paths.put(
                "action at a terminal for anyone",
                () -> expectRefused(
                        helper,
                        TerminalRefusal.STATE_UNREADABLE,
                        Terminals.act(member.player(), open, TerminalTestTypes.PING, new CompoundTag()),
                        "an action at a terminal for anyone, which still needs the charter lookup"));
        paths.put(
                "use",
                () -> helper.getLevel()
                        .getBlockState(pump)
                        .useWithoutItem(
                                helper.getLevel(),
                                member.player(),
                                new BlockHitResult(Vec3.atCenterOf(pump), Direction.UP, pump, false)));
        UnreadableChecks.assertSavedDataNoThrow(
                helper, "terminals on unreadable charters", server, CharterData.TYPE, paths);
        helper.succeed();
    }

    @GameTest
    public void terminalsHaveABlockEntityOfTheirType(GameTestHelper helper) {
        for (TerminalType type : TerminalTypes.all()) {
            BlockPos pos = place(helper, type, 0);
            if (!(helper.getLevel().getBlockEntity(pos) instanceof TerminalBlockEntity entity)
                    || entity.type() != type) {
                throw failure(
                        helper,
                        "%s should have a terminal block entity of its type, got %s",
                        type.id(),
                        String.valueOf(helper.getLevel().getBlockEntity(pos)));
            }
        }
        helper.succeed();
    }

    @GameTest
    public void terminalsCannotBeBrokenInSurvival(GameTestHelper helper) {
        MockPlayer mock = MockPlayers.join(helper, "Breaker");
        ServerPlayer player = mock.player();
        player.setGameMode(GameType.SURVIVAL);
        for (TerminalType type : TerminalTypes.all()) {
            BlockPos pos = place(helper, type, 0);
            ServerLevel level = helper.getLevel();
            BlockState state = level.getBlockState(pos);
            if (state.getDestroySpeed(level, pos) >= 0 || state.getDestroyProgress(player, level, pos) != 0F) {
                throw failure(
                        helper,
                        "%s must be unbreakable in survival: speed %s, progress %s",
                        type.id(),
                        state.getDestroySpeed(level, pos),
                        state.getDestroyProgress(player, level, pos));
            }
            if (state.getBlock().getExplosionResistance() < Blocks.BEDROCK.getExplosionResistance()) {
                throw failure(
                        helper,
                        "%s must survive explosions, resistance %s",
                        type.id(),
                        state.getBlock().getExplosionResistance());
            }
        }
        helper.succeed();
    }

    @GameTest
    public void theWitherAndTheDragonCannotBreakTerminals(GameTestHelper helper) {
        for (TerminalType type : TerminalTypes.all()) {
            BlockState state = type.block().defaultBlockState();
            if (type.id().getNamespace().equals("deepcharter")
                    && (!state.is(TERMINALS)
                            || !state.is(BlockTags.WITHER_IMMUNE)
                            || !state.is(BlockTags.DRAGON_IMMUNE))) {
                throw failure(
                        helper, "%s must be in deepcharter:terminals, wither_immune and dragon_immune", type.id());
            }
        }
        helper.succeed();
    }

    @GameTest
    public void theColonyTerminalsNeedPower(GameTestHelper helper) {
        for (TerminalType type : COLONY) {
            if (!type.needsPower()) {
                throw failure(helper, "%s should need the town's power", type.id());
            }
        }
        if (!TerminalTypes.all().subList(0, COLONY.size()).equals(COLONY)) {
            throw failure(helper, "the colony terminals are registered first, in order: %s", TerminalTypes.all());
        }
        for (TerminalType type : TerminalTypes.all()) {
            if (TerminalTypes.get(type.id()).orElse(null) != type
                    || TerminalTypes.of(type.block()).orElse(null) != type) {
                throw failure(helper, "%s should be found by id and by block", type.id());
            }
        }
        helper.succeed();
    }

    @GameTest
    public void aBadRegistrationThrowsAndRegistersNothing(GameTestHelper helper) {
        int before = TerminalTypes.all().size();
        List<Runnable> bad = List.of(
                () -> TerminalTypes.register(TerminalTypes.FUEL_PUMP.id()),
                () -> TerminalTypes.registerAlwaysOnline(TerminalTypes.FUEL_PUMP.id(), TerminalType.Access.ANYONE));
        for (int i = 0; i < bad.size(); i++) {
            boolean threw = false;
            try {
                bad.get(i).run();
            } catch (IllegalArgumentException expected) {
                threw = true;
            }
            if (!threw) {
                throw failure(helper, "bad registration %s should throw IllegalArgumentException", i);
            }
        }
        if (TerminalTypes.all().size() != before) {
            throw failure(helper, "a refused registration must leave nothing behind");
        }
        helper.succeed();
    }

    @GameTest
    public void anOversizedActionPayloadDoesNotDecode(GameTestHelper helper) {
        BlockPos pos = helper.absolutePos(BlockPos.ZERO);
        CompoundTag small = new CompoundTag();
        small.putString("part", "deepcharter:pump_motor");
        CompoundTag big = new CompoundTag();
        big.putString("junk", "x".repeat(TerminalActionPayload.MAX_ARGS_BYTES * 4));
        if (!decodes(helper, pos, small)) {
            throw failure(helper, "a small args compound should decode");
        }
        if (decodes(helper, pos, big)) {
            throw failure(helper, "args of more than %s bytes should not decode", TerminalActionPayload.MAX_ARGS_BYTES);
        }
        helper.succeed();
    }

    private static boolean decodes(GameTestHelper helper, BlockPos pos, CompoundTag args) {
        RegistryFriendlyByteBuf buf =
                new RegistryFriendlyByteBuf(Unpooled.buffer(), helper.getLevel().registryAccess());
        BlockPos.STREAM_CODEC.encode(buf, pos);
        ByteBufCodecs.optional(UUIDUtil.STREAM_CODEC).encode(buf, Optional.of(UUID.randomUUID()));
        Identifier.STREAM_CODEC.encode(buf, Identifier.fromNamespaceAndPath("deepcharter_test", "any_action"));
        ByteBufCodecs.COMPOUND_TAG.encode(buf, args);
        try {
            TerminalActionPayload payload = TerminalActionPayload.CODEC.decode(buf);
            return payload.args().equals(args);
        } catch (RuntimeException tooBig) {
            return false;
        }
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 100)
    public void aPodIsParkedWithinEightBlocksOfTheMiddleOfTheTerminalAndIsServedNearestFirst(GameTestHelper helper) {
        BlockPos terminal = helper.absolutePos(new BlockPos(2, 1, 2));
        Vec3 centre = Vec3.atCenterOf(terminal);
        // Two of the pods stand past the structure, where a chunk that does not take entities yet hides them.
        List<BlockPos> past =
                List.of(BlockPos.containing(centre.add(0, 0, -7.9)), BlockPos.containing(centre.add(-8.1, 0, 0)));
        FarChunks.awaitAllEntityTicking(helper, helper.getLevel(), past, () -> {
            MinecraftServer server = helper.getLevel().getServer();
            MockPlayer member = charterMember(helper, "Parker");
            MockPlayer other = charterMember(helper, "Stranger");
            Charter ours =
                    Charters.charterOfOrThrow(server, member.player().getUUID()).orElseThrow();
            List<PodEntity> pods = new ArrayList<>();
            try {
                PodEntity far = pod(helper, centre.add(5, 0, 0), ours);
                PodEntity near = pod(helper, centre.add(0, 0, 3), ours);
                PodEntity edge = pod(helper, centre.add(0, 0, -7.9), ours);
                PodEntity outside = pod(helper, centre.add(-8.1, 0, 0), ours);
                PodEntity foreign = pod(
                        helper,
                        centre.add(1, 0, 0),
                        Charters.charterOfOrThrow(server, other.player().getUUID())
                                .orElseThrow());
                pods.addAll(List.of(far, near, edge, outside, foreign));

                List<PodEntity> parked = Terminals.parkedPods(helper.getLevel(), terminal);
                if (!parked.equals(List.of(foreign, near, far, edge))) {
                    throw failure(
                            helper,
                            "pods parked at a terminal are those within 8 blocks, nearest first: expected the foreign pod, the near, the far and the edge pod, got %s",
                            parked.stream()
                                    .map(pod -> pod.position().subtract(centre))
                                    .toList());
                }
                List<PodEntity> ownedByTheMember = Terminals.parkedPods(helper.getLevel(), terminal, Optional.of(ours));
                if (!ownedByTheMember.equals(List.of(near, far, edge))) {
                    throw failure(
                            helper,
                            "a charter is served only the pods PodComponents.mayAccess allows it, nearest first, got %s",
                            ownedByTheMember.stream()
                                    .map(pod -> pod.position().subtract(centre))
                                    .toList());
                }
                if (!Terminals.parkedPods(helper.getLevel(), terminal, Optional.empty())
                        .equals(List.of())) {
                    throw failure(helper, "a player on no charter may use no pod that a charter owns");
                }
                helper.succeed();
            } finally {
                pods.forEach(PodEntity::discard);
            }
        });
    }

    @GameTest
    public void aTerminalViewCarriesItsTypesFeatureOnTheWire(GameTestHelper helper) {
        BlockPos pos = new BlockPos(1, 2, 3);
        TerminalView withFeature = new TerminalView(
                pos,
                TerminalTestTypes.OPEN.id(),
                Optional.of(new TerminalTestTypes.Note("hello")),
                List.of(),
                PodChoice.NONE);
        TerminalView decoded = roundTrip(withFeature);
        if (!decoded.equals(withFeature)
                || !decoded.feature(TerminalTestTypes.Note.class)
                        .equals(Optional.of(new TerminalTestTypes.Note("hello")))) {
            throw failure(
                    helper, "a view should keep its feature across the wire, got %s from %s", decoded, withFeature);
        }
        if (decoded.feature(TerminalFeature.class).isEmpty()
                || decoded.feature(TerminalTestTypes.Note.class).isEmpty()) {
            throw failure(helper, "the feature should be readable by its class");
        }
        TerminalView without =
                new TerminalView(pos, TerminalTypes.FUEL_PUMP.id(), Optional.empty(), List.of(), PodChoice.NONE);
        if (!roundTrip(without).equals(without)) {
            throw failure(
                    helper, "a view of a type with no feature should round-trip with none, got %s", roundTrip(without));
        }
        ByteBuf bytes = Unpooled.buffer();
        TerminalView.STREAM_CODEC.encode(bytes, without);
        TerminalView.STREAM_CODEC.encode(bytes, withFeature);
        if (!TerminalView.STREAM_CODEC.decode(bytes).equals(without)
                || !TerminalView.STREAM_CODEC.decode(bytes).equals(withFeature)
                || bytes.isReadable()) {
            throw failure(helper, "a view of a type with no feature should leave the next view in the buffer readable");
        }
        boolean refused = false;
        try {
            roundTrip(new TerminalView(
                    pos,
                    TerminalTestTypes.POWERED.id(),
                    Optional.of(new TerminalTestTypes.Note("x")),
                    List.of(),
                    PodChoice.NONE));
        } catch (IllegalStateException unregistered) {
            refused = true;
        }
        if (!refused) {
            throw failure(helper, "a feature on a type that registered none must fail loudly, not be dropped");
        }
        helper.succeed();
    }

    private static TerminalView roundTrip(TerminalView view) {
        ByteBuf buffer = Unpooled.buffer();
        TerminalView.STREAM_CODEC.encode(buffer, view);
        TerminalView decoded = TerminalView.STREAM_CODEC.decode(buffer);
        if (buffer.isReadable()) {
            throw new IllegalStateException("the view left bytes unread");
        }
        return decoded;
    }

    private static PodEntity pod(GameTestHelper helper, Vec3 at, Charter owner) {
        ServerLevel level = helper.getLevel();
        PodEntity pod = TestEntities.create(PodRegistry.POD, level);
        pod.setPos(at);
        level.addFreshEntity(pod);
        PodComponents.register(pod, owner.id());
        return pod;
    }
}
