package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.ColonyEvents;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.hangar.LostPods;
import io.github.pkeppeler.deepcharter.hangar.MoleIssue;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.pod.Serials;
import io.github.pkeppeler.deepcharter.terminal.TerminalBlock;
import io.github.pkeppeler.deepcharter.terminal.TerminalRefusal;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.HangarConsole;
import io.github.pkeppeler.deepcharter.test.support.HangarPods;
import io.github.pkeppeler.deepcharter.test.support.LogCapture;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.PlayLogLines;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.transmission.TransmissionData;
import io.github.pkeppeler.deepcharter.wreck.WreckRegistry;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for #77: the derelict Mole in the hangar, which is the first Mole issued (#2196), and the restore of
 * a wreck. {@link MoleSlotTest} has the one-Mole rule.
 *
 * <p>The hangar data, the town's power and the serials are one each per world. A test that changes them swaps in fresh
 * ones for its own duration ({@link #withFreshWorld}) and puts the world's back at the end. Each such test does all its
 * work inside one tick after the hangar's chunk ticks, so no two of them overlap. A test discards every pod it made,
 * and none of the world's.
 */
public class FoundingMoleHangarTest {
    /** Ticks after the hangar's chunk ticks within which the derelict Mole's entities must load. */
    private static final int MOLE_LOAD_TICKS = 600;

    static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + MOLE_LOAD_TICKS + 200;
    static final long RICH = 100_000;
    /** Blocks from the anchor's middle to the edge of the roof's hatch (#2279): a copy, so a changed hall fails. */
    private static final double HATCH_EDGE = 2.5;

    private static final int FLOOR = 8; // fixed-pos: the side of a square pad, not a Y
    private static final String FUTURE_HANGAR = "7741";
    private static final String FUTURE_SERIALS = "7742";

    /** The Prospector's catalyst (#1679), which a Mole restore never takes. */
    static final Item EINSTEINIUM = OreRegistry.item(OreType.EINSTEINIUM);

    static MinecraftServer server(GameTestHelper helper) {
        return helper.getLevel().getServer();
    }

    static BlockPos hangarAnchor(GameTestHelper helper) {
        return Colony.anchor(server(helper), ColonyAnchor.HANGAR)
                .orElseThrow(() -> failure(helper, "the colony was not built when the server started"));
    }

    /**
     * Waits for the hangar's chunk to tick and for its entities to load (a tick or more after the chunk ticks), then runs
     * {@code body} with the pods that stood in the hangar before it.
     */
    static void inTheHangar(GameTestHelper helper, Consumer<Set<UUID>> body) {
        inTheHangar(helper, () -> true, body);
    }

    /** As the other, once {@code also} holds too. */
    static void inTheHangar(GameTestHelper helper, BooleanSupplier also, Consumer<Set<UUID>> body) {
        boolean[] chunkTicks = {false};
        boolean[] done = {false};
        long[] chunkReadyTick = {0};
        FarChunks.awaitEntityTicking(helper, server(helper).overworld(), hangarAnchor(helper), () -> {
            chunkTicks[0] = true;
            chunkReadyTick[0] = helper.getTick();
        });
        TestTicks.each(helper, () -> {
            if (!chunkTicks[0] || done[0] || !also.getAsBoolean()) {
                return;
            }
            if (HangarPods.derelict(server(helper)).isEmpty()) {
                expect(
                        helper,
                        helper.getTick() - chunkReadyTick[0] <= MOLE_LOAD_TICKS,
                        "the derelict Mole did not load in %s ticks",
                        MOLE_LOAD_TICKS);
                return;
            }
            done[0] = true;
            discardStrayMoles(helper);
            Set<UUID> before = new HashSet<>();
            podsInTheHangar(helper).forEach(pod -> before.add(pod.getUUID()));
            try {
                body.accept(before);
            } finally {
                // Only the pods this test made: the world's own derelict Mole stays.
                podsInTheHangar(helper).stream()
                        .filter(pod -> !before.contains(pod.getUUID()))
                        .forEach(PodEntity::discard);
            }
        });
    }

    /**
     * Discards the Moles the Company issued into the bay for other tests' hires who stood in town (#2196): nothing else
     * takes them away, and the bay holds only so many pods.
     */
    private static void discardStrayMoles(GameTestHelper helper) {
        HangarData.readable(server(helper))
                .ifPresent(data -> podsInTheHangar(helper).stream()
                        .filter(pod -> data.slotHolding(pod.getUUID()).isPresent()
                                && !data.state().derelict().equals(Optional.of(pod.getUUID())))
                        .toList()
                        .forEach(PodEntity::discard));
    }

    /**
     * Runs {@code body} with a fresh hangar record, a powered town (the console needs it) and fresh serials, and puts
     * the world's own back after.
     */
    static void withFreshWorld(GameTestHelper helper, Runnable body) {
        MinecraftServer server = server(helper);
        WorldData.swap(server)
                .with(HangarData.TYPE, new HangarData())
                .with(LostPods.TYPE, new LostPods())
                .with(TownPower.TYPE, TownPowers.on())
                .with(Serials.TYPE, new Serials())
                .run(body);
    }

    /** Every pod standing in or near the hangar bay, wherever it came from. */
    static List<PodEntity> podsInTheHangar(GameTestHelper helper) {
        return server(helper)
                .overworld()
                .getEntitiesOfClass(
                        PodEntity.class, new AABB(hangarAnchor(helper)).inflate(HangarTuning.DEFAULT.bayRadius() + 4));
    }

    /** The tug the hangar's record says it last sold {@code member}, in the record the world holds now. */
    static PodEntity recordedTug(GameTestHelper helper, MockPlayer member) {
        UUID tug = HangarData.readable(server(helper))
                .flatMap(data -> data.tugOf(member.player().getUUID()))
                .orElseThrow(() -> failure(helper, "no tug on record"))
                .pod();
        PodEntity pod = TestEntities.require(server(helper).overworld(), tug, PodEntity.class);
        expect(helper, podsInTheHangar(helper).contains(pod), "the tug is not in the bay, it is at %s", pod.position());
        return pod;
    }

    static List<PodEntity> madeSince(GameTestHelper helper, Set<UUID> before) {
        return podsInTheHangar(helper).stream()
                .filter(pod -> !before.contains(pod.getUUID()))
                .toList();
    }

    /** Runs {@code press}, which must put exactly one new pod in the bay, and returns that pod. */
    static PodEntity theOneMadeBy(GameTestHelper helper, Set<UUID> before, String what, Runnable press) {
        List<PodEntity> had = madeSince(helper, before);
        press.run();
        List<PodEntity> fresh = madeSince(helper, before).stream()
                .filter(pod -> !had.contains(pod))
                .toList();
        expect(helper, fresh.size() == 1, "%s makes one new pod, got %s", what, fresh.size());
        return fresh.getFirst();
    }

    static MockPlayer member(GameTestHelper helper, String name) {
        MockPlayer mock = MockPlayers.join(helper, name);
        TestCleanups.onFinish(helper, () -> endHire(server(helper), mock));
        mock.player().setGameMode(GameType.SURVIVAL);
        if (Charters.found(
                        server(helper),
                        mock.player().getUUID(),
                        name + " " + UUID.randomUUID().toString().substring(0, 8))
                .isPresent()) {
            throw failure(helper, "founding a charter for %s should succeed", name);
        }
        return mock;
    }

    /**
     * The hire leaves with the Mole the world's own records issued them: a charter's founding issues one at the end of
     * the tick, after the test's swapped-in records are gone, to a hire who stands in town. Left behind, such Moles
     * filled the bay (#2610). The derelict stays, also when it was the one issued. A case that runs over several ticks
     * succeeds outside its swap: this runs within {@code succeed}, and would read the swapped-in records.
     */
    private static void endHire(MinecraftServer server, MockPlayer mock) {
        UUID hire = mock.player().getUUID();
        mock.leave();
        HangarData.readable(server)
                .flatMap(data -> data.slotOf(hire)
                        .map(slot -> slot.pod())
                        .filter(pod -> !data.state().derelict().equals(Optional.of(pod))))
                .flatMap(pod -> Hangar.podOf(server, pod))
                .ifPresent(PodEntity::discard);
    }

    static Charter charterOf(GameTestHelper helper, MockPlayer mock) {
        return Charters.charterOfOrThrow(server(helper), mock.player().getUUID())
                .orElseThrow();
    }

    static long balance(GameTestHelper helper, MockPlayer mock) {
        return charterOf(helper, mock).account();
    }

    static void deposit(GameTestHelper helper, MockPlayer mock, long amount) {
        if (TestMoney.deposit(server(helper), charterOf(helper, mock).id(), amount)
                .isPresent()) {
            throw failure(helper, "depositing %s should succeed", amount);
        }
    }

    /** Puts the player 2 blocks from the middle of {@code pos}, eyes level with it. */
    static void stand(GameTestHelper helper, MockPlayer mock, BlockPos pos) {
        Vec3 centre = Vec3.atCenterOf(pos);
        mock.teleportTo(
                helper.getLevel(),
                new Vec3(centre.x + 2, centre.y - mock.player().getEyeHeight(), centre.z),
                0,
                0);
    }

    /** A floor with a console on it, and the player next to it. The wrecks of a test lie on this floor. */
    static BlockPos console(GameTestHelper helper, MockPlayer mock) {
        for (int x = 0; x < FLOOR; x++) {
            for (int z = 0; z < FLOOR; z++) {
                helper.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
            }
        }
        BlockPos relative = new BlockPos(1, 2, 1);
        TerminalBlock.place(
                helper.getLevel(),
                helper.absolutePos(relative),
                HangarTerminal.TYPE.block().defaultBlockState(),
                3);
        BlockPos pos = helper.absolutePos(relative);
        stand(helper, mock, pos);
        return pos;
    }

    static void clearFloor(GameTestHelper helper) {
        for (int x = 0; x < FLOOR; x++) {
            for (int z = 0; z < FLOOR; z++) {
                helper.setBlock(new BlockPos(x, 1, z), Blocks.AIR);
                helper.setBlock(new BlockPos(x, 2, z), Blocks.AIR);
            }
        }
    }

    /** A pod on the floor of the test, owned by {@code owner} if there is one, and a wreck if {@code wrecked}. */
    static PodEntity pod(GameTestHelper helper, Optional<CharterId> owner, boolean wrecked) {
        PodEntity pod = helper.spawn(PodRegistry.POD, new Vec3(5.5, 2, 5.5));
        owner.ifPresent(charter -> PodComponents.register(pod, charter));
        if (wrecked) {
            pod.damageHull(pod.maxHull());
        }
        return pod;
    }

    /** A wreck owned by {@code owner}, standing at {@code at} in the world. */
    private static PodEntity wreckAt(GameTestHelper helper, Vec3 at, CharterId owner) {
        PodEntity pod = TestEntities.create(PodRegistry.POD, helper.getLevel(), EntitySpawnReason.TRIGGERED);
        pod.setPos(at);
        helper.getLevel().addFreshEntity(pod);
        PodComponents.register(pod, owner);
        pod.damageHull(pod.maxHull());
        return pod;
    }

    static void give(ServerPlayer player, Item item, int count) {
        for (int i = 0; i < count; i++) {
            player.getInventory().add(new ItemStack(item));
        }
    }

    static int count(ServerPlayer player, Item item) {
        int total = 0;
        for (ItemStack stack : player.getInventory()) {
            if (stack.is(item)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    /**
     * A hangar record in which the derelict Mole is handed over, as the saved form of an empty one with {@code
     * founded} set.
     */
    private static HangarData foundedHangar() {
        CompoundTag saved = ((CompoundTag) HangarData.CODEC
                        .encodeStart(NbtOps.INSTANCE, new HangarData())
                        .getOrThrow())
                .copy();
        saved.putBoolean("founded", true);
        return HangarData.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();
    }

    /**
     * Hands the derelict Mole over, as if someone had had it: the world's hangar record is the one {@link
     * #withFreshWorld} swapped in.
     */
    static void foundTheHangar(GameTestHelper helper) {
        WorldData.replace(server(helper), HangarData.TYPE, foundedHangar());
    }

    static Optional<TerminalRefusal> act(ServerPlayer player, BlockPos pos, Identifier action) {
        return Terminals.act(player, pos, action, new CompoundTag());
    }

    static void expectRefused(GameTestHelper helper, Optional<TerminalRefusal> actual, String what) {
        expect(
                helper,
                actual.equals(Optional.of(TerminalRefusal.ACTION_REFUSED)),
                "%s should be refused by the hangar, got %s",
                what,
                actual);
    }

    static void expectDone(GameTestHelper helper, Optional<TerminalRefusal> actual, String what) {
        expect(helper, actual.isEmpty(), "%s should work, was refused: %s", what, actual);
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void theDerelictMoleIsPlacedInTheHangarExactlyOnce(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    // A fresh record: the world's own derelict may be some other test's hire's Mole by now.
                    MinecraftServer server = server(helper);
                    Hangar.onBuilt(server, Colony.placed(server).orElseThrow());
                    PodEntity derelict = HangarPods.derelict(server)
                            .orElseThrow(() -> failure(helper, "the colony's world should hold the derelict Mole"));
                    expect(
                            helper,
                            Wrecks.isWreck(derelict)
                                    && PodComponents.registration(derelict).isEmpty(),
                            "the derelict Mole is a wreck that nobody owns");
                    Vec3 off = derelict.position().subtract(Vec3.atBottomCenterOf(hangarAnchor(helper)));
                    expect(
                            helper,
                            off.horizontalDistance() <= HangarTuning.DEFAULT.bayRadius()
                                    && Math.max(Math.abs(off.x), Math.abs(off.z))
                                            >= HATCH_EDGE + derelict.getBbWidth() / 2,
                            "the derelict stands in the bay, clear of the roof's hatch, it is at %s from the anchor",
                            off);
                    int pods = podsInTheHangar(helper).size();

                    // The colony was built once, so it is not built again: the event fires again only here.
                    ColonySite.Placed placed = Colony.placed(server).orElseThrow();
                    // Fired in the dark, as the world is: a powered town would be drawn lit and left so.
                    WorldData.with(
                            server,
                            TownPower.TYPE,
                            new TownPower(),
                            () -> ColonyEvents.BUILT.invoker().onBuilt(server, placed));
                    expect(
                            helper,
                            podsInTheHangar(helper).size() == pods
                                    && HangarPods.derelict(server).orElseThrow() == derelict,
                            "a second BUILT must not place a second derelict: %s pods before, %s after",
                            pods,
                            podsInTheHangar(helper).size());

                    // A world saved and loaded again remembers it, so it places none on a restart.
                    Tag saved = HangarData.CODEC
                            .encodeStart(NbtOps.INSTANCE, HangarData.get(server))
                            .getOrThrow();
                    HangarData reloaded =
                            HangarData.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();
                    expect(
                            helper,
                            reloaded.state().derelict().equals(Optional.of(derelict.getUUID())),
                            "the saved hangar names the derelict, it names %s",
                            reloaded.state());

                    withFreshWorld(helper, () -> {
                        Hangar.onBuilt(server, placed);
                        Hangar.onBuilt(server, placed);
                        int added = podsInTheHangar(helper).size() - pods;
                        expect(
                                helper,
                                added == 1,
                                "a hangar with no record places one derelict, and not one for each call: it placed %s",
                                added);
                    });
                    helper.succeed();
                }));
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void theFirstMoleIssuedIsTheDerelictAndBecomesMole0001(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    MinecraftServer server = server(helper);
                    Hangar.onBuilt(server, Colony.placed(server).orElseThrow());
                    PodEntity derelict = HangarPods.derelict(server).orElseThrow();
                    MockPlayer first = member(helper, "First Hired");
                    stand(helper, first, hangarAnchor(helper));
                    long logged = PlayLogLines.end(server);
                    expect(helper, MoleIssue.issue(server, first.player()), "a new hire in town is issued a Mole");
                    List<String> whys = PlayLogLines.after(server, logged, "pod").stream()
                            .map(line -> line.get("why").getAsString())
                            .toList();
                    expect(helper, whys.equals(List.of("issued")), "the play log says issued and no more: %s", whys);

                    PodComponents.Registration registration = PodComponents.registration(derelict)
                            .orElseThrow(() -> failure(helper, "the issued Mole should be registered"));
                    expect(
                            helper,
                            registration.owner().equals(charterOf(helper, first).id())
                                    && registration.serial().equals("MOLE-0001"),
                            "the derelict is the first hire's charter's, as MOLE-0001: %s",
                            registration);
                    expect(
                            helper,
                            !Wrecks.isWreck(derelict)
                                    && derelict.hull() == derelict.maxHull()
                                    && derelict.fuel()
                                            == PodTuning.DEFAULT.shell().fullFuel(),
                            "it is whole and fuelled: hull %s, fuel %s",
                            derelict.hull(),
                            derelict.fuel());
                    expect(
                            helper,
                            HangarData.get(server).state().founded()
                                    && !TransmissionData.get(server)
                                            .progress(charterOf(helper, first).id())
                                            .fired()
                                            .contains(Hangar.MOLE_TRANSMISSION),
                            "the hangar records the founding, and in a world with a road T06 is not sent");
                    expect(
                            helper,
                            PodEvents.canMount(derelict, first.player()) && PodEvents.isPowered(derelict),
                            "the owner can pilot it");
                    clearFloor(helper);
                    helper.succeed();
                }));
    }

    /** #2518: the button showed one wreck and its price; that one is towed off, and the press restores no other. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aRestoreThatNamedAWreckNoLongerInReachRestoresNoOtherAndChargesNothing(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer owner = member(helper, "Salvager");
                    BlockPos console = console(helper, owner);
                    CharterId charter = charterOf(helper, owner).id();
                    PodEntity near = wreckAt(helper, Vec3.atBottomCenterOf(console.east(2)), charter);
                    PodEntity far = wreckAt(helper, Vec3.atBottomCenterOf(console.south(4)), charter);
                    deposit(helper, owner, RICH);
                    UUID shown = HangarTerminal.view(
                                    server(helper), owner.player(), Optional.of(charterOf(helper, owner)), console)
                            .restore()
                            .orElseThrow()
                            .pod();
                    PodEntity named = shown.equals(near.getUUID()) ? near : far;
                    PodEntity other = named == near ? far : near;
                    named.discard();

                    Optional<TerminalRefusal> refused = Terminals.press(
                            owner.player(),
                            console,
                            Optional.of(shown),
                            HangarTerminal.RESTORE_WRECK,
                            new CompoundTag());
                    expect(helper, refused.equals(Optional.of(TerminalRefusal.POD_CHANGED)), "got %s", refused);
                    expect(helper, Wrecks.isWreck(other), "the other wreck was restored");
                    expect(helper, balance(helper, owner) == RICH, "the refused restore was charged");
                    other.discard();
                    helper.succeed();
                }));
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void theHangarRestoresAMoleWreckForMoneyAloneWithNoOreInThePack(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer owner = member(helper, "Salvager");
                    BlockPos console = console(helper, owner);
                    CharterId charter = charterOf(helper, owner).id();
                    PodEntity wreck = pod(helper, Optional.of(charter), true);
                    deposit(helper, owner, RICH);
                    // #1609: a crew that loses its Mole before layer 2 holds no rare ore, so a Mole restore takes none.
                    owner.player().getInventory().clearContent();
                    expect(
                            helper,
                            HangarTuning.DEFAULT
                                    .restoreCost(Chassis.MOLE)
                                    .catalyst()
                                    .isEmpty(),
                            "a Mole restore takes no catalyst");
                    expect(helper, Wrecks.isWreck(wreck) && !PodEvents.isPowered(wreck), "the pod starts as a wreck");

                    expectDone(helper, act(owner.player(), console, HangarTerminal.RESTORE_WRECK), "restoring a wreck");
                    expect(
                            helper,
                            balance(helper, owner)
                                    == RICH
                                            - HangarTuning.DEFAULT
                                                    .restoreCost(Chassis.MOLE)
                                                    .money(),
                            "restoring costs $%s: the account holds %s",
                            HangarTuning.DEFAULT.restoreCost(Chassis.MOLE).money(),
                            balance(helper, owner));
                    expect(
                            helper,
                            !Wrecks.isWreck(wreck) && wreck.hull() == wreck.maxHull(),
                            "the restored pod is whole: hull %s of %s",
                            wreck.hull(),
                            wreck.maxHull());
                    expect(
                            helper,
                            PodEvents.canMount(wreck, owner.player()) && PodEvents.isPowered(wreck),
                            "the restored pod can be piloted and has power");
                    wreck.setFuel(10f);
                    wreck.damageHull(1f);
                    expect(
                            helper,
                            !Wrecks.isWreck(wreck),
                            "a restored pod takes damage like any other and is not a wreck again");

                    // Nothing left to restore: the hangar refuses and charges nothing. The account is emptied
                    // first: the console reaches 24 blocks, into neighbouring tests' structures, and an unowned wreck
                    // one leaves there is anyone's (PodComponents.mayAccess), so with money it would be restored.
                    expect(
                            helper,
                            TestMoney.spend(
                                            server(helper),
                                            charterOf(helper, owner).id(),
                                            balance(helper, owner))
                                    .isEmpty(),
                            "emptying the account should work");
                    long held = balance(helper, owner);
                    expectRefused(
                            helper,
                            act(owner.player(), console, HangarTerminal.RESTORE_WRECK),
                            "restoring a pod that works");
                    expect(helper, balance(helper, owner) == held, "a refused restore takes nothing");
                    clearFloor(helper);
                    helper.succeed();
                }));
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aStrangersNearerWreckDoesNotBlockTheRestoreOfYourOwn(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    foundTheHangar(helper);
                    MockPlayer owner = member(helper, "Owner");
                    MockPlayer stranger = member(helper, "Neighbour");
                    BlockPos console = console(helper, owner);
                    PodEntity strangers = wreckAt(
                            helper,
                            helper.absoluteVec(new Vec3(2.5, 2, 2.5)),
                            charterOf(helper, stranger).id());
                    PodEntity own =
                            pod(helper, Optional.of(charterOf(helper, owner).id()), true);
                    expect(
                            helper,
                            strangers.position().distanceTo(Vec3.atCenterOf(console))
                                    < own.position().distanceTo(Vec3.atCenterOf(console)),
                            "the stranger's wreck is nearer the console");
                    deposit(helper, owner, RICH);

                    expectDone(
                            helper,
                            act(owner.player(), console, HangarTerminal.RESTORE_WRECK),
                            "restoring your own wreck past a stranger's nearer one");
                    expect(
                            helper,
                            !Wrecks.isWreck(own) && Wrecks.isWreck(strangers),
                            "the owner's wreck is restored and the stranger's is not");
                    clearFloor(helper);
                    helper.succeed();
                }));
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void theWorldsDerelictNearestTheConsoleDoesNotBlockTheRestoreOfYourOwn(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    MinecraftServer server = server(helper);
                    // The world's own derelict is not in the fresh records, where it would be an ownerless wreck in
                    // reach, so it stands out of reach for this tick.
                    List<PodEntity> worlds = podsInTheHangar(helper);
                    worlds.forEach(pod -> pod.setPos(pod.position().add(0, 100, 0)));
                    Hangar.onBuilt(server, Colony.placed(server).orElseThrow());
                    BlockPos console = HangarConsole.find(server)
                            .orElseThrow(() -> failure(helper, "the hangar should have a console"));
                    PodEntity derelict = HangarPods.derelict(server).orElseThrow();
                    MockPlayer owner = member(helper, "Bay Salvager");
                    stand(helper, owner, console);
                    BlockPos anchor = hangarAnchor(helper);
                    PodEntity own = wreckAt(
                            helper,
                            Vec3.atBottomCenterOf(anchor.offset(-4, 0, 6)),
                            charterOf(helper, owner).id());
                    expect(
                            helper,
                            derelict.position().distanceTo(Vec3.atCenterOf(console))
                                    < own.position().distanceTo(Vec3.atCenterOf(console)),
                            "the derelict is nearer the console than the charter's wreck");
                    deposit(helper, owner, RICH);

                    expectDone(
                            helper,
                            act(owner.player(), console, HangarTerminal.RESTORE_WRECK),
                            "restoring your own wreck farther than the derelict");
                    expect(
                            helper,
                            !Wrecks.isWreck(own)
                                    && Wrecks.isWreck(derelict)
                                    && PodComponents.registration(derelict).isEmpty(),
                            "the charter's wreck is restored and the derelict is left alone");
                    worlds.forEach(pod -> pod.setPos(pod.position().subtract(0, 100, 0)));
                    helper.succeed();
                }));
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aShortRestoreGoesOnDebtAndAnotherChartersWreckIsRefused(GameTestHelper helper) {
        inTheHangar(helper, before -> {
            // Read before the fresh world's hangar record hides it.
            UUID worldDerelictId = HangarData.readable(server(helper))
                    .orElseThrow()
                    .state()
                    .derelict()
                    .orElseThrow();
            withFreshWorld(helper, () -> {
                foundTheHangar(helper);
                MockPlayer owner = member(helper, "Short");
                MockPlayer stranger = member(helper, "Stranger");
                BlockPos console = console(helper, owner);
                stand(helper, stranger, console);
                CharterId charter = charterOf(helper, owner).id();
                PodEntity wreck = pod(helper, Optional.of(charter), true);
                long money = HangarTuning.DEFAULT.restoreCost(Chassis.MOLE).money();

                deposit(helper, owner, RICH);

                // A dollar short: a Mole restore goes on debt.
                MockPlayer poor = member(helper, "Poor");
                stand(helper, poor, console);
                PodEntity poorWreck =
                        pod(helper, Optional.of(charterOf(helper, poor).id()), true);
                deposit(helper, poor, money - 1);
                expectDone(
                        helper, act(poor.player(), console, HangarTerminal.RESTORE_WRECK), "restoring a dollar short");
                expect(
                        helper,
                        !Wrecks.isWreck(poorWreck)
                                && balance(helper, poor) == 0
                                && charterOf(helper, poor).debt() == 1,
                        "the dollar the account lacked is owed: %s",
                        charterOf(helper, poor));

                // The money, but the wreck belongs to another charter.
                deposit(helper, stranger, RICH);
                expectRefused(
                        helper,
                        act(stranger.player(), console, HangarTerminal.RESTORE_WRECK),
                        "restoring another charter's wreck");
                expect(
                        helper,
                        Wrecks.isWreck(wreck) && balance(helper, stranger) == RICH,
                        "a restore of another charter's wreck changes nothing");

                // The derelict is not a wreck to buy back: it is issued. The real
                // console stands beside it.
                // This world's own derelict is not in the fresh hangar record, so it stands out of reach while the
                // fresh one is tested.
                PodEntity worldDerelict =
                        TestEntities.require(server(helper).overworld(), worldDerelictId, PodEntity.class);
                Vec3 home = worldDerelict.position();
                worldDerelict.setPos(home.add(0, 100, 0));
                WorldData.replace(server(helper), HangarData.TYPE, new HangarData());
                try {
                    Hangar.onBuilt(server(helper), Colony.placed(server(helper)).orElseThrow());
                    PodEntity derelict = HangarPods.derelict(server(helper)).orElseThrow();
                    BlockPos hangarConsole = HangarConsole.find(server(helper))
                            .orElseThrow(() -> failure(helper, "the hangar should have a console"));
                    expect(
                            helper,
                            server(helper)
                                    .overworld()
                                    .getBlockState(hangarConsole)
                                    .is(HangarTerminal.TYPE.block()),
                            "the colony stands a console in the hangar");
                    stand(helper, stranger, hangarConsole);
                    expectRefused(
                            helper,
                            act(stranger.player(), hangarConsole, HangarTerminal.RESTORE_WRECK),
                            "restoring the derelict Mole");
                    expect(
                            helper,
                            Wrecks.isWreck(derelict)
                                    && PodComponents.registration(derelict).isEmpty()
                                    && balance(helper, stranger) == RICH,
                            "the derelict Mole stays a wreck that nobody owns");
                } finally {
                    worldDerelict.setPos(home);
                }
                clearFloor(helper);
                helper.succeed();
            });
        });
    }

    /**
     * #1679 retired the Company's advance. A hangar saved with the record of it loads readable with its other fields,
     * and the next save drops the record: nothing reads it any more.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aHangarSavedWithTheRetiredAdvanceLoadsWithItsOtherFieldsAndDropsIt(GameTestHelper helper) {
        inTheHangar(helper, before -> {
            CharterId charter = charterOf(helper, member(helper, "Old Save")).id();
            CompoundTag saved = ((CompoundTag) HangarData.CODEC
                            .encodeStart(NbtOps.INSTANCE, foundedHangar())
                            .getOrThrow())
                    .copy();
            // The format before #1679: the same record, with the advance each charter had used.
            CompoundTag used = new CompoundTag();
            used.store("charter", CharterId.CODEC, charter);
            used.putInt("spent", 3);
            ListTag advanced = new ListTag();
            advanced.add(used);
            saved.put("advanced", advanced);
            HangarData loaded = HangarData.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();
            expect(
                    helper,
                    loaded.isReadable() && loaded.state().founded(),
                    "a hangar saved with the advance loads readable, with its other fields: %s",
                    loaded.isReadable() ? loaded.state() : "unreadable");
            CompoundTag resaved = (CompoundTag)
                    HangarData.CODEC.encodeStart(NbtOps.INSTANCE, loaded).getOrThrow();
            expect(helper, !resaved.contains("advanced"), "the next save drops the advance: %s", resaved);
            helper.succeed();
        });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void unreadableDataIsLoggedOnceAndSkippedWithoutThrowing(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    MinecraftServer server = server(helper);
                    ColonySite.Placed placed = Colony.placed(server).orElseThrow();
                    Tag current = HangarData.CODEC
                            .encodeStart(NbtOps.INSTANCE, HangarData.get(server))
                            .getOrThrow();
                    CompoundTag future = ((CompoundTag) current).copy();
                    future.putInt("version", Integer.parseInt(FUTURE_HANGAR));
                    // Started before the first check of the data: the data logs the first time anything asks if it
                    // is readable.
                    LogCapture hangarLog = LogCapture.start(FUTURE_HANGAR);
                    HangarData unreadable =
                            HangarData.CODEC.parse(NbtOps.INSTANCE, future).getOrThrow();
                    expect(
                            helper,
                            !unreadable.isReadable()
                                    && HangarData.CODEC
                                            .encodeStart(NbtOps.INSTANCE, unreadable)
                                            .getOrThrow()
                                            .equals(future),
                            "data of version %s loads as unreadable and is written back unchanged",
                            FUTURE_HANGAR);
                    try {
                        unreadable.state();
                        throw failure(helper, "an explicit use of unreadable data should throw");
                    } catch (IllegalStateException expected) {
                        // Explicit API calls throw; tick, join and callback paths do not.
                    }

                    foundTheHangar(helper);
                    MockPlayer player = member(helper, "Reader");
                    BlockPos console = console(helper, player);
                    deposit(helper, player, RICH);
                    give(player.player(), EINSTEINIUM, 2);
                    PodEntity wreck =
                            pod(helper, Optional.of(charterOf(helper, player).id()), true);
                    PodEntity odd =
                            pod(helper, Optional.of(charterOf(helper, player).id()), false);
                    int pods = podsInTheHangar(helper).size();

                    // The hangar record is unreadable: the colony event, the issue and both actions skip it.
                    WorldData.replace(server, HangarData.TYPE, unreadable);
                    // Only the derelict is skipped: the console is a block and is placed even when the hangar record
                    // cannot be read.
                    BlockPos hangarConsole = HangarConsole.find(server).orElseThrow();
                    server.overworld().setBlock(hangarConsole, Blocks.AIR.defaultBlockState(), 3);
                    Hangar.onBuilt(server, placed);
                    expect(
                            helper,
                            server.overworld().getBlockState(hangarConsole).is(HangarTerminal.TYPE.block()),
                            "the console is placed although the hangar data is unreadable");
                    // Fired in the dark, as the world is: a powered town would be drawn lit and left so.
                    WorldData.with(
                            server,
                            TownPower.TYPE,
                            new TownPower(),
                            () -> ColonyEvents.BUILT.invoker().onBuilt(server, placed));
                    expect(helper, !MoleIssue.issue(server, player.player()), "nothing is issued");
                    expectRefused(
                            helper,
                            act(player.player(), console, HangarTerminal.TAKE_MOLE),
                            "taking a Mole with an unreadable hangar");
                    expectRefused(
                            helper,
                            act(player.player(), console, HangarTerminal.RESTORE_WRECK),
                            "restoring with an unreadable hangar");
                    expect(helper, HangarPods.derelict(server).isEmpty(), "an unreadable hangar knows no derelict");
                    expect(
                            helper,
                            hangarLog.errors().size() == 1,
                            "unreadable hangar data is logged once, it was logged %s times: %s",
                            hangarLog.errors().size(),
                            hangarLog.errors());
                    expect(
                            helper,
                            podsInTheHangar(helper).size() == pods
                                    && Wrecks.isWreck(wreck)
                                    && balance(helper, player) == RICH
                                    && count(player.player(), EINSTEINIUM) == 2,
                            "nothing changed while the hangar was unreadable");

                    // The serials are unreadable: a purchase is refused before it takes anything.
                    WorldData.replace(server, HangarData.TYPE, foundedHangar());
                    Tag serials = Serials.CODEC
                            .encodeStart(NbtOps.INSTANCE, new Serials())
                            .getOrThrow();
                    CompoundTag futureSerials = ((CompoundTag) serials).copy();
                    futureSerials.putInt("version", Integer.parseInt(FUTURE_SERIALS));
                    WorldData.replace(
                            server,
                            Serials.TYPE,
                            Serials.CODEC.parse(NbtOps.INSTANCE, futureSerials).getOrThrow());
                    LogCapture serialsLog = LogCapture.start(FUTURE_SERIALS);
                    expectRefused(
                            helper,
                            act(player.player(), console, HangarTerminal.TAKE_MOLE),
                            "taking a Mole with unreadable serials");
                    expectRefused(
                            helper,
                            act(player.player(), console, HangarTerminal.TAKE_MOLE),
                            "taking again with unreadable serials");
                    expect(
                            helper,
                            serialsLog.errors().size() == 1,
                            "unreadable serials are logged once, they were logged %s times: %s",
                            serialsLog.errors().size(),
                            serialsLog.errors());
                    expect(
                            helper,
                            podsInTheHangar(helper).size() == pods && balance(helper, player) == RICH,
                            "a Mole refused for the serials makes no pod and takes nothing");

                    // A pod whose wreck state is unreadable is not a wreck the hangar can see.
                    odd.setAttached(WreckRegistry.STATE, new Versioned.Unreadable<>(new CompoundTag()));
                    wreck.discard();
                    expectRefused(
                            helper,
                            act(player.player(), console, HangarTerminal.RESTORE_WRECK),
                            "restoring a pod with unreadable wreck state");
                    expect(
                            helper,
                            balance(helper, player) == RICH && count(player.player(), EINSTEINIUM) == 2,
                            "nothing was taken for a pod it could not restore");
                    clearFloor(helper);
                    helper.succeed();
                }));
    }
}
