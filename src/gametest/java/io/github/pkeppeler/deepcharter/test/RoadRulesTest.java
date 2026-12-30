package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.charter.terminal.ContractActions;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.colony.ColonySpawns;
import io.github.pkeppeler.deepcharter.colony.ColonyTuning;
import io.github.pkeppeler.deepcharter.colony.HaulRoad;
import io.github.pkeppeler.deepcharter.colony.HaulRoadData;
import io.github.pkeppeler.deepcharter.colony.TownFuse;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.fuel.FuelCan;
import io.github.pkeppeler.deepcharter.fuel.FuelRegistry;
import io.github.pkeppeler.deepcharter.handbook.ObjectiveLine;
import io.github.pkeppeler.deepcharter.handbook.ObjectiveMemory;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.hangar.MoleIssue;
import io.github.pkeppeler.deepcharter.hangar.SpareFuel;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFuelSlot;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.pod.Serials;
import io.github.pkeppeler.deepcharter.surface.SalvageLots;
import io.github.pkeppeler.deepcharter.surface.SalvageLotsData;
import io.github.pkeppeler.deepcharter.terminal.TerminalRefusal;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoadLamps;
import io.github.pkeppeler.deepcharter.test.support.SharedEnvironments;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.TestColony;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.transmission.TransmissionData;
import io.github.pkeppeler.deepcharter.wreck.WreckEvents;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.Relative;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** Server GameTests for the rules of #2201 round the edges of the arrival: what goes wrong on the road, and after. */
public class RoadRulesTest {
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 600;
    private static final ResourceKey<Level> SAMPLE =
            ResourceKey.create(Registries.DIMENSION, Identifier.parse("deepcharter:campaign_sample"));

    /** The players of this class's running tests, in the order joined. */
    private static final List<MockPlayer> JOINED = new ArrayList<>();

    private static MinecraftServer server(GameTestHelper helper) {
        return helper.getLevel().getServer();
    }

    private static HaulRoad road(GameTestHelper helper) {
        return HaulRoad.of(server(helper)).orElseThrow(() -> failure(helper, "the test colony has no Haul Road"));
    }

    private static BlockPos anchor(GameTestHelper helper, ColonyAnchor anchor) {
        ColonySite.Placed colony =
                ColonySite.get(server(helper)).placed().orElseThrow(() -> failure(helper, "the colony is not built"));
        return TestColony.anchor(colony, anchor);
    }

    /**
     * Runs {@code body} once the bays, the toolbox and the hangar are loaded, in one tick and with fresh hangar records
     * in a dark town, then what {@code body} returns two ticks later, when its players have their messages.
     */
    private static void atThePool(GameTestHelper helper, java.util.function.Supplier<Runnable> body) {
        atThePool(helper, () -> true, body);
    }

    /** As the other, once {@code also} holds too. */
    private static void atThePool(
            GameTestHelper helper,
            java.util.function.BooleanSupplier also,
            java.util.function.Supplier<Runnable> body) {
        RoadLamps.darkenOnFinish(helper);
        HaulRoad road = road(helper);
        ServerLevel level = server(helper).overworld();
        List<BlockPos> wanted =
                new ArrayList<>(road.stalls().stream().map(HaulRoad.Spot::pos).toList());
        wanted.add(road.hauler().pos());
        wanted.add(anchor(helper, ColonyAnchor.HANGAR));
        int[] ticking = {0};
        boolean[] ran = {false};
        FarChunks.awaitEntityTicking(helper, level, wanted, index -> ticking[0]++);
        TestTicks.each(helper, () -> {
            if (ran[0]
                    || !also.getAsBoolean()
                    || ticking[0] < wanted.size()
                    || !wanted.stream().allMatch(pos -> level.areEntitiesLoaded(ChunkPos.pack(pos)))) {
                return;
            }
            ran[0] = true;
            Runnable[] later = {() -> {}};
            List<MockPlayer> before = List.copyOf(JOINED);
            WorldData.swap(server(helper))
                    .with(HangarData.TYPE, new HangarData())
                    .with(Serials.TYPE, new Serials())
                    .with(TownPower.TYPE, new TownPower())
                    .run(() -> later[0] = body.get());
            // Away from the bays in the same tick: under the world's own records they are due a Mole, and the mod's
            // tick would park a real one for each. The test's own structure is loaded, so their messages still arrive.
            Vec3 aside = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 2, 1)));
            JOINED.stream()
                    .filter(mock -> !before.contains(mock))
                    .forEach(mock -> mock.teleportTo(server(helper).overworld(), aside, 0f, 0f));
            helper.runAfterDelay(2, () -> {
                later[0].run();
                helper.succeed();
            });
        });
    }

    private static MockPlayer player(GameTestHelper helper, String name, Vec3 at) {
        MockPlayer mock = MockPlayers.join(helper, name);
        RoadLamps.stepOffOnFinish(helper, mock);
        mock.player().setGameMode(GameType.SURVIVAL);
        mock.player().getInventory().clearContent();
        mock.teleportTo(server(helper).overworld(), at, 0f, 0f);
        JOINED.add(mock);
        TestCleanups.onFinish(helper, () -> JOINED.remove(mock));
        return mock;
    }

    private static void found(GameTestHelper helper, ServerPlayer player) {
        expect(
                helper,
                Charters.found(
                                server(helper),
                                player.getUUID(),
                                "rules " + UUID.randomUUID().toString().substring(0, 8))
                        .isEmpty(),
                "founding a charter should succeed");
    }

    private static Vec3 besideTheBays(HaulRoad road) {
        return Vec3.atBottomCenterOf(road.stalls().get(3).pos().relative(Direction.SOUTH, 6));
    }

    private static MockPlayer member(GameTestHelper helper, String name) {
        MockPlayer mock = player(helper, name, besideTheBays(road(helper)));
        found(helper, mock.player());
        return mock;
    }

    private static PodEntity issue(GameTestHelper helper, MockPlayer mock) {
        expect(helper, MoleIssue.issue(server(helper), mock.player()), "the pool issues a Mole");
        UUID id = HangarData.get(server(helper))
                .slotOf(mock.player().getUUID())
                .orElseThrow()
                .pod();
        // entity-query: added on this tick to a ticking chunk
        return (PodEntity)
                java.util.Objects.requireNonNull(server(helper).overworld().getEntity(id), "the Mole");
    }

    private static void openTheToolbox(GameTestHelper helper, ServerPlayer player) {
        ServerLevel level = server(helper).overworld();
        BlockPos box = road(helper).hauler().pos();
        level.getBlockState(box)
                .useWithoutItem(level, player, new BlockHitResult(Vec3.atCenterOf(box), Direction.UP, box, false));
    }

    private static void letTheWaitPass(ServerPlayer player) {
        SpareFuel.Owed owed = Versioned.readable(player, SpareFuel.OWED).orElseThrow();
        player.setAttached(
                SpareFuel.OWED,
                Versioned.of(new SpareFuel.Owed(
                        owed.owed(), owed.fuelled(), owed.heldLot(), 0, owed.past(), owed.low(), owed.dry())));
    }

    /**
     * #2201: a player bound for the pool is told of their salvage lot once, when they stand in the lit town, whatever
     * became of their Mole. A world with no road has nobody bound for the pool.
     */
    @GameTest(environment = SharedEnvironments.ROAD_POOL, maxTicks = MAX_TICKS)
    public void aHeldSalvageLotIsToldOnceInTheLitTown(GameTestHelper helper) {
        atThePool(helper, () -> {
            MockPlayer[] founder = new MockPlayer[1];
            // A real founding at the road: the grant holds the line.
            WorldData.with(
                    server(helper),
                    SalvageLotsData.TYPE,
                    new SalvageLotsData(),
                    () -> SalvageLots.inAYard(() -> founder[0] = member(helper, "lot-held")));
            MockPlayer mock = founder[0];
            expect(helper, SpareFuel.headsForThePool(server(helper), mock.player()), "a new player is bound there");
            WorldData.with(
                    server(helper),
                    HaulRoadData.TYPE,
                    HaulRoadData.TYPE.constructor().get(),
                    () -> expect(
                            helper,
                            !SpareFuel.headsForThePool(server(helper), mock.player()),
                            "nobody is bound for a pool there is none of"));
            SpareFuel.hand(server(helper), mock.player());
            Vec3 pad =
                    Vec3.atBottomCenterOf(anchor(helper, ColonyAnchor.HANGAR)).add(0, 0, 8);
            mock.teleportTo(server(helper).overworld(), pad, 0f, 0f);
            SpareFuel.hand(server(helper), mock.player());
            WorldData.with(server(helper), TownPower.TYPE, TownPowers.on(), () -> {
                SpareFuel.hand(server(helper), mock.player());
                SpareFuel.hand(server(helper), mock.player());
            });
            return () -> {
                expect(
                        helper,
                        chat(mock).stream()
                                        .filter("message.deepcharter.surface.salvage_lot"::equals)
                                        .count()
                                == 1,
                        "told of the lot once, in the lit town: %s",
                        chat(mock));
                mock.leave();
            };
        });
    }

    /** A can is kept once poured (#2275): the hauler fills that one again, and gives no second. */
    @GameTest(environment = SharedEnvironments.ROAD_POOL, maxTicks = MAX_TICKS)
    public void theHaulerFillsAPouredCanAgain(GameTestHelper helper) {
        atThePool(helper, () -> {
            MockPlayer mock = member(helper, "poured");
            openTheToolbox(helper, mock.player());
            letTheWaitPass(mock.player());
            openTheToolbox(helper, mock.player());
            expect(helper, cans(mock.player()).size() == 1, "a full can is left alone");
            cans(mock.player()).getFirst().remove(FuelRegistry.FUEL_LITRES);
            expect(helper, !FuelCan.carriesFuel(mock.player()), "poured out");
            openTheToolbox(helper, mock.player());
            List<ItemStack> after = cans(mock.player());
            expect(helper, after.size() == 1 && FuelCan.room(after.getFirst()) == 0f, "one can, full again: %s", after);
            after.getFirst().remove(FuelRegistry.FUEL_LITRES);
            openTheToolbox(helper, mock.player());
            expect(helper, !FuelCan.carriesFuel(mock.player()), "not twice within the wait");
            return mock::leave;
        });
    }

    /** #2372: a can whose litres another version saved is no can to live on: the hauler gives a new one. */
    @GameTest(environment = SharedEnvironments.ROAD_POOL, maxTicks = MAX_TICKS)
    public void theHaulerGivesACanToOneWhoseOnlyCanCannotBeRead(GameTestHelper helper) {
        atThePool(helper, () -> {
            MockPlayer mock = member(helper, "unread-can");
            openTheToolbox(helper, mock.player());
            letTheWaitPass(mock.player());
            ItemStack old = cans(mock.player()).getFirst();
            old.set(FuelRegistry.FUEL_LITRES, new Versioned.Unreadable<>(UnreadableChecks.futureData()));
            openTheToolbox(helper, mock.player());
            List<ItemStack> after = cans(mock.player());
            expect(helper, after.size() == 2 && FuelCan.carriesFuel(mock.player()), "a new full can: %s", after);
            expect(
                    helper,
                    old.get(FuelRegistry.FUEL_LITRES) instanceof Versioned.Unreadable<?>,
                    "the other version's can is left as it was");
            letTheWaitPass(mock.player());
            openTheToolbox(helper, mock.player());
            expect(helper, cans(mock.player()).size() == 2, "a can that reads is enough: no third one");
            return mock::leave;
        });
    }

    private static List<ItemStack> cans(ServerPlayer player) {
        return player.getInventory().getNonEquipmentItems().stream()
                .filter(stack -> stack.is(FuelRegistry.FUEL_CAN))
                .toList();
    }

    /** The road's line names getting out to a seated player with a can, and at a dark town's gate the fuse. */
    @GameTest(environment = SharedEnvironments.ROAD_POOL, maxTicks = MAX_TICKS)
    public void theRoadLineNamesGettingOutAndTheGatesFuse(GameTestHelper helper) {
        atThePool(helper, () -> {
            MockPlayer mock = member(helper, "seated");
            PodEntity pod = issue(helper, mock);
            mock.player().getInventory().add(FuelCan.full());
            expect(helper, mock.player().startRiding(pod), "boards the dry Mole");
            expectLine(helper, mock.player(), "road.get_out");
            // Fuelled, and past the old shaft: what is left is the town.
            pod.setFuel(PodTuning.DEFAULT.shell().fullFuel());
            Vec3 pad =
                    Vec3.atBottomCenterOf(anchor(helper, ColonyAnchor.HANGAR)).add(0, 0, 8);
            pod.setPos(pad);
            SpareFuel.hand(server(helper), mock.player());
            // Falling with no thrust is not landed: getting out there drops the pilot (#2339).
            pod.setOnGround(false);
            expectLine(helper, mock.player(), "road.land_to_take");
            pod.setOnGround(true);
            expectLine(helper, mock.player(), "road.out_to_take");
            mock.player().getInventory().add(new ItemStack(TownFuse.ITEM));
            expectLine(helper, mock.player(), "road.out_to_fit");
            pod.setOnGround(false);
            expectLine(helper, mock.player(), "road.land_to_fit");
            // Lit, and the Mole just short of the pad: onto it, not on to the east.
            WorldData.with(server(helper), TownPower.TYPE, TownPowers.on(), () -> {
                pod.setPos(pad.add(-(ColonyTuning.DEFAULT.padSize() / 2.0 + 8), 0, 0));
                expectLine(helper, mock.player(), "road.onto_pad");
                pod.setPos(pad.add(-400, 0, 0));
                expectLine(helper, mock.player(), "road.drive");
                pod.setPos(pad);
            });
            mock.player().stopRiding();
            pod.discard();
            return mock::leave;
        });
    }

    /** A dry Mole on the road, a player who wakes in the dark town, and a wreck: the line says what can be done. */
    @GameTest(environment = SharedEnvironments.ROAD_POOL, maxTicks = MAX_TICKS)
    public void theRoadLineFollowsADryOrWreckedMole(GameTestHelper helper) {
        atThePool(helper, () -> {
            HaulRoad road = road(helper);
            MockPlayer mock = member(helper, "runs-dry");
            PodEntity pod = issue(helper, mock);
            pod.setFuel(PodTuning.DEFAULT.shell().fullFuel() / 2);
            SpareFuel.hand(server(helper), mock.player());
            pod.setFuel(0f);
            // What the pod\'s own tick marks on an empty tank.
            pod.setStranded(true);
            expect(helper, mock.player().startRiding(pod), "sits in the dry Mole");
            expectLine(helper, mock.player(), "road.dry_aboard");
            mock.player().stopRiding();
            mock.teleportTo(server(helper).overworld(), besideTheBays(road), 0f, 0f);
            expectLine(helper, mock.player(), "road.hauler");
            mock.player().getInventory().add(FuelCan.full());
            expectLine(helper, mock.player(), "road.fuel");
            Vec3 town =
                    Vec3.atBottomCenterOf(anchor(helper, ColonyAnchor.HANGAR)).add(0, 0, 8);
            mock.teleportTo(server(helper).overworld(), town, 0f, 0f);
            expectLine(helper, mock.player(), "fuse.take");
            WreckEvents.WRECKED.invoker().onWrecked(pod);
            expectLine(helper, mock.player(), "fuse.take");
            mock.teleportTo(server(helper).overworld(), besideTheBays(road), 0f, 0f);
            expectLine(helper, mock.player(), "road.wrecked");
            WorldData.with(server(helper), TownPower.TYPE, TownPowers.on(), () -> {
                String line = ObjectiveLine.of(server(helper), mock.player())
                        .map(found ->
                                found.text().getContents() instanceof TranslatableContents words ? words.getKey() : "")
                        .orElse("none");
                expect(
                        helper,
                        !line.startsWith("deepcharter.objective.road."),
                        "a lit town ends the road, got %s",
                        line);
            });
            pod.discard();
            return mock::leave;
        });
    }

    /** A crewmate brings the Mole onto the lit pad while its owner is on the death screen (#2201). */
    @GameTest(environment = SharedEnvironments.ROAD_POOL, maxTicks = MAX_TICKS)
    public void theSpareWaitsForADeadOwnerToRespawn(GameTestHelper helper) {
        atThePool(helper, () -> {
            MockPlayer mock = member(helper, "dead-owner");
            PodEntity pod = issue(helper, mock);
            pod.setPos(
                    Vec3.atBottomCenterOf(anchor(helper, ColonyAnchor.HANGAR)).add(0, 0, 8));
            WorldData.with(server(helper), TownPower.TYPE, TownPowers.on(), () -> {
                float health = mock.player().getHealth();
                mock.player().setHealth(0f);
                SpareFuel.hand(server(helper), mock.player());
                expect(
                        helper,
                        mock.player().getInventory().countItem(FuelRegistry.BIOFUEL) == 0,
                        "nothing goes to a dead player's pack");
                expect(helper, SpareFuel.onTheRoad(mock.player()), "and it is still owed");
                mock.player().setHealth(health);
                SpareFuel.hand(server(helper), mock.player());
                SpareFuel.hand(server(helper), mock.player());
                expect(
                        helper,
                        mock.player().getInventory().countItem(FuelRegistry.BIOFUEL)
                                == HangarTuning.DEFAULT.spareBiofuel(),
                        "given once on return, the pack holds %s",
                        mock.player().getInventory().countItem(FuelRegistry.BIOFUEL));
            });
            pod.discard();
            return mock::leave;
        });
    }

    /** Ore aboard that does not pay yet names both figures, over the shaft and in the pit. */
    @GameTest(environment = SharedEnvironments.ROAD_POOL, maxTicks = MAX_TICKS)
    public void aShortHaulIsToldHowMuchMoreToDig(GameTestHelper helper) {
        atThePool(helper, () -> {
            HaulRoad road = road(helper);
            MockPlayer mock = member(helper, "short-haul");
            PodEntity pod = issue(helper, mock);
            pod.setFuel(PodTuning.DEFAULT.shell().fullFuel());
            expect(helper, mock.player().startRiding(pod), "boards the Mole");
            Vec3 shaft = Vec3.atBottomCenterOf(road.shaft());
            pod.setPos(shaft);
            expectLine(helper, mock.player(), "road.drill");
            for (int ore = 0; ore < 4; ore++) {
                pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM));
            }
            expectLine(helper, mock.player(), "road.dig_more");
            String drawn = ObjectiveLine.of(server(helper), mock.player())
                    .map(line -> line.text().getString())
                    .orElse("none");
            expect(helper, drawn.startsWith("Dig more ore: $120 of $150. Hold "), "the line draws %s", drawn);
            pod.setPos(shaft.add(0, -4, 0));
            expectLine(helper, mock.player(), "road.dig_more");
            // In debt the sum is more than the bill, and the line says why.
            CharterId charter = Charters.charterOfOrThrow(
                            server(helper), mock.player().getUUID())
                    .orElseThrow()
                    .id();
            TestMoney.borrow(server(helper), charter, 2000);
            expectLine(helper, mock.player(), "road.dig_more_debt");
            mock.player().stopRiding();
            pod.discard();
            return mock::leave;
        });
    }

    /** Power this build cannot read must not take the server down on the line's tick. */
    @GameTest(environment = SharedEnvironments.ROAD_POOL, maxTicks = MAX_TICKS)
    public void theLineSurvivesUnreadablePower(GameTestHelper helper) {
        atThePool(helper, () -> {
            MockPlayer unsigned = player(helper, "power-unsigned", besideTheBays(road(helper)));
            MockPlayer pooled = member(helper, "power-pooled");
            PodEntity pod = issue(helper, pooled);
            UnreadableChecks.assertSavedDataNoThrow(
                    helper,
                    "the objective line",
                    server(helper),
                    TownPower.TYPE,
                    Map.of(
                            "unsigned", () -> ObjectiveLine.of(server(helper), unsigned.player()),
                            "on the road", () -> ObjectiveLine.of(server(helper), pooled.player())));
            pod.discard();
            return () -> List.of(unsigned, pooled).forEach(MockPlayer::leave);
        });
    }

    /** With the town still dark, a road Mole low on fuel in a layer is told of its fuel and not of Prosperity. */
    @GameTest(environment = SharedEnvironments.ROAD_POOL, maxTicks = MAX_TICKS)
    public void inALayerTheLowFuelLineOutranksTheRoad(GameTestHelper helper) {
        ServerLevel sample = Objects.requireNonNull(server(helper).getLevel(SAMPLE), "the campaign sample level");
        Vec3 deep = new Vec3(8, CampaignBands.LAYER_1.maxY() - 5, 8); // fixed-pos: any place in the layer's band
        boolean[] deepTicks = {false};
        FarChunks.awaitEntityTicking(helper, sample, BlockPos.containing(deep), () -> deepTicks[0] = true);
        atThePool(helper, () -> deepTicks[0], () -> {
            MockPlayer mock = member(helper, "low-in-a-layer");
            PodEntity issued = issue(helper, mock);
            mock.teleportTo(sample, deep, 0f, 0f);
            PodEntity pod = (PodEntity) Objects.requireNonNull(issued.teleport(new TeleportTransition(
                    sample, deep, Vec3.ZERO, 0f, 0f, Relative.union(), TeleportTransition.DO_NOTHING)));
            mock.player().getInventory().add(new ItemStack(FuelRegistry.BIOFUEL));
            expect(helper, mock.player().startRiding(pod), "boards the Mole in the layer");
            expectLine(helper, mock.player(), "low_fuel_carried");
            mock.player().stopRiding();
            pod.discard();
            return mock::leave;
        });
    }

    private static void expectLine(GameTestHelper helper, ServerPlayer player, String key) {
        String got = ObjectiveLine.of(server(helper), player)
                .map(line -> line.text().getContents() instanceof TranslatableContents words ? words.getKey() : "")
                .orElse("none");
        expect(helper, got.equals("deepcharter.objective." + key), "expected %s, got %s", key, got);
    }

    /** Opens the toolbox with an empty pack, and answers whether a can came out. */
    private static boolean aCanFromTheToolbox(GameTestHelper helper, ServerPlayer player) {
        player.getInventory().clearContent();
        openTheToolbox(helper, player);
        return player.getInventory().contains(stack -> stack.is(FuelRegistry.FUEL_CAN));
    }

    private static List<String> chat(MockPlayer mock) {
        return keys(mock.chatMessages());
    }

    private static List<String> keys(List<Component> lines) {
        return lines.stream()
                .map(line -> line.getContents() instanceof TranslatableContents words ? words.getKey() : "")
                .toList();
    }

    @GameTest(environment = SharedEnvironments.ROAD_POOL, maxTicks = MAX_TICKS)
    public void theToolboxReplacesALostCanUntilTheMoleIsFirstFuelled(GameTestHelper helper) {
        atThePool(helper, () -> {
            MockPlayer lost = member(helper, "loses-cans");
            expect(helper, aCanFromTheToolbox(helper, lost.player()), "the first share has a can");
            expect(helper, aCanFromTheToolbox(helper, lost.player()), "a can lost before the Mole is replaced");
            expect(helper, !aCanFromTheToolbox(helper, lost.player()), "not another one at once");
            expect(helper, SpareFuel.minutesToNextCan(lost.player()) == 5, "another in five minutes");
            PodEntity first = issue(helper, lost);
            for (int again = 0; again < 4; again++) {
                letTheWaitPass(lost.player());
                expect(helper, aCanFromTheToolbox(helper, lost.player()), "there is no limit while never fuelled");
            }

            MockPlayer fuelled = member(helper, "fuels-first");
            expect(helper, aCanFromTheToolbox(helper, fuelled.player()), "the first share has a can");
            PodEntity second = issue(helper, fuelled);
            second.setFuel(PodTuning.DEFAULT.shell().fullFuel() / 2);
            SpareFuel.hand(server(helper), fuelled.player());
            expect(helper, !aCanFromTheToolbox(helper, fuelled.player()), "none for a Mole with fuel");
            second.setFuel(0f);
            SpareFuel.hand(server(helper), fuelled.player());
            expect(helper, aCanFromTheToolbox(helper, fuelled.player()), "a can for a Mole run dry on the road");

            MockPlayer destroyed = member(helper, "loses-the-mole");
            expect(helper, aCanFromTheToolbox(helper, destroyed.player()), "the first share has a can");
            issue(helper, destroyed).discard();
            SpareFuel.hand(server(helper), destroyed.player());
            expect(helper, !SpareFuel.onTheRoad(destroyed.player()), "a destroyed Mole is owed nothing");
            expect(helper, !aCanFromTheToolbox(helper, destroyed.player()), "and no can");

            MockPlayer full = member(helper, "full-pack");
            expect(helper, aCanFromTheToolbox(helper, full.player()), "the first share has a can");
            full.player().getInventory().clearContent();
            for (int slot = 0;
                    slot < full.player().getInventory().getNonEquipmentItems().size();
                    slot++) {
                full.player().getInventory().setItem(slot, new ItemStack(Items.COBBLESTONE, 64));
            }
            openTheToolbox(helper, full.player());
            expect(helper, aCanFromTheToolbox(helper, full.player()), "the can is there when the pack has room");
            first.discard();
            second.discard();
            return () -> {
                expect(
                        helper,
                        keys(full.actionBarMessages()).contains("message.deepcharter.haul_road.pack_full"),
                        "a full pack says so: %s",
                        keys(full.actionBarMessages()));
                List.of(lost, fuelled, destroyed, full).forEach(MockPlayer::leave);
            };
        });
    }

    @GameTest(environment = SharedEnvironments.ROAD_POOL, maxTicks = MAX_TICKS)
    public void theSpareThatDoesNotFitDropsAtTheFeetAndUnreadableRecordsHandNothingOver(GameTestHelper helper) {
        atThePool(helper, () -> {
            MockPlayer mock = member(helper, "slot-taken");
            PodEntity pod = issue(helper, mock);
            pod.setPos(Vec3.atBottomCenterOf(anchor(helper, ColonyAnchor.HANGAR)));
            WorldData.with(server(helper), TownPower.TYPE, TownPowers.on(), () -> {
                UnreadableChecks.assertSavedDataNoThrow(
                        helper,
                        "the spare fuel",
                        server(helper),
                        HangarData.TYPE,
                        Map.of("hand", () -> SpareFuel.hand(server(helper), mock.player())));
                expect(helper, SpareFuel.onTheRoad(mock.player()), "still owed after unreadable records");
                mock.player().getInventory().clearContent();
                for (int slot = 0;
                        slot
                                < mock.player()
                                        .getInventory()
                                        .getNonEquipmentItems()
                                        .size();
                        slot++) {
                    mock.player().getInventory().setItem(slot, new ItemStack(Items.COBBLESTONE, 64));
                }
                SpareFuel.hand(server(helper), mock.player());
            });
            expect(helper, PodFuelSlot.container(pod).isEmpty(), "nothing goes in the fuel slot");
            // entity-query: the player stands in ticking chunks, where the stack was just dropped
            List<ItemEntity> dropped = server(helper)
                    .overworld()
                    .getEntitiesOfClass(
                            ItemEntity.class, mock.player().getBoundingBox().inflate(3));
            expect(
                    helper,
                    dropped.stream().anyMatch(item -> item.getItem().is(FuelRegistry.BIOFUEL)),
                    "a full pack's spare drops at the feet");
            dropped.forEach(ItemEntity::discard);
            UnreadableChecks.makeUnreadable(mock.player(), SpareFuel.OWED);
            expect(helper, !SpareFuel.onTheRoad(mock.player()), "unreadable data owes nothing");
            expect(helper, !SpareFuel.mayReplaceCan(server(helper), mock.player()), "and replaces nothing");
            SpareFuel.hand(server(helper), mock.player());
            pod.discard();
            return mock::leave;
        });
    }

    @GameTest(environment = SharedEnvironments.ROAD_POOL, maxTicks = MAX_TICKS)
    public void aBayWithAPlayerInItIsPassedOverAndAMoleIssuedAgainIsNotPutInThePool(GameTestHelper helper) {
        atThePool(helper, () -> {
            HaulRoad road = road(helper);
            MockPlayer standing = player(
                    helper,
                    "stands-in-bay",
                    Vec3.atBottomCenterOf(road.stalls().getFirst().pos()));
            MockPlayer mock = member(helper, "next-bay");
            PodEntity pod = issue(helper, mock);
            expect(
                    helper,
                    pod.position()
                            .equals(Vec3.atBottomCenterOf(road.stalls().get(1).pos())),
                    "no pod is built round a player, the Mole is at %s",
                    pod.position());
            pod.discard();
            server(helper)
                    .getCommands()
                    .performPrefixedCommand(
                            server(helper).createCommandSourceStack(),
                            "deepcharter hangar release " + mock.player().getScoreboardName());
            expect(
                    helper,
                    !MoleIssue.issue(server(helper), mock.player()),
                    "a Mole issued again waits for its owner in town");
            return () -> List.of(standing, mock).forEach(MockPlayer::leave);
        });
    }

    @GameTest(environment = SharedEnvironments.ROAD_POOL, maxTicks = MAX_TICKS)
    public void aPlayerOnTheFirstPlacePastTheBaysSendsTheMoleToTheNext(GameTestHelper helper) {
        atThePool(helper, () -> {
            HaulRoad road = road(helper);
            ServerLevel level = server(helper).overworld();
            List<PodEntity> parked = new ArrayList<>();
            List<MockPlayer> mocks = new ArrayList<>();
            for (int i = 0; i < road.stalls().size(); i++) {
                MockPlayer mock = member(helper, "bay-" + i);
                parked.add(issue(helper, mock));
                mocks.add(mock);
            }
            HaulRoad.Spot west = road.stalls().getFirst();
            Vec3 first = Hangar.freeSlot(level, west.pos().relative(west.facing(), 7), Chassis.MOLE)
                    .orElseThrow(() -> failure(helper, "no place past the bays"));
            mocks.add(player(helper, "stands-past-the-bays", first));
            MockPlayer ninth = member(helper, "ninth");
            PodEntity pod = issue(helper, ninth);
            mocks.add(ninth);
            expect(
                    helper,
                    !pod.getBoundingBox()
                            .intersects(mocks.get(road.stalls().size()).player().getBoundingBox()),
                    "the ninth Mole is not built round the player, it stands at %s",
                    pod.position());
            parked.add(pod);
            parked.forEach(PodEntity::discard);
            return () -> mocks.forEach(MockPlayer::leave);
        });
    }

    @GameTest(environment = SharedEnvironments.ROAD_POOL, maxTicks = MAX_TICKS)
    public void eachLineFollowsWhereThePlayerAndTheirMoleAre(GameTestHelper helper) {
        atThePool(helper, () -> {
            HaulRoad road = road(helper);
            Vec3 head = Vec3.atBottomCenterOf(road.spawnSpots().getFirst().pos());
            MockPlayer unsigned = player(helper, "unsigned", head);
            // Past the walking keys, which come before the terminal.
            ObjectiveMemory.change(unsigned.player(), ObjectiveMemory::withWalked);
            expect(
                    helper,
                    ObjectiveLine.of(server(helper), unsigned.player())
                            .flatMap(ObjectiveLine::target)
                            .equals(Optional.of(road.terminal().pos())),
                    "an unsigned player at the road head is pointed at its terminal");
            respawn(unsigned.player());
            MockPlayer due = player(helper, "not-yet-issued", head);
            found(helper, due.player());
            expect(helper, !MoleIssue.issue(server(helper), due.player()), "too far off to be issued");
            respawn(due.player());
            MockPlayer pooled = member(helper, "has-a-pool-mole");
            PodEntity pod = issue(helper, pooled);
            respawn(pooled.player());
            WreckEvents.WRECKED.invoker().onWrecked(pod);
            pod.discard();
            return () -> {
                expectChat(helper, unsigned, "deepcharter.hangar.road_way_back_unsigned");
                expectChat(helper, due, "deepcharter.hangar.mole_waits_pool");
                expectChat(helper, due, "deepcharter.hangar.mole_in_hangar");
                expect(helper, !chat(due).contains("deepcharter.hangar.road_way_back"), "never both");
                expectChat(helper, pooled, "deepcharter.hangar.road_way_back");
                expectChat(helper, pooled, "deepcharter.hangar.wreck_in_the_dark");
                expect(helper, !chat(pooled).contains("deepcharter.hangar.mole_in_hangar"), "never both");
                List.of(unsigned, due, pooled).forEach(MockPlayer::leave);
            };
        });
    }

    private static void respawn(ServerPlayer player) {
        ServerPlayerEvents.AFTER_RESPAWN.invoker().afterRespawn(player, player, false);
    }

    private static void expectChat(GameTestHelper helper, MockPlayer mock, String key) {
        expect(
                helper,
                chat(mock).contains(key),
                "%s should be told %s, was told %s",
                mock.player().getScoreboardName(),
                key,
                chat(mock));
    }

    @GameTest(environment = SharedEnvironments.ROAD_POOL, maxTicks = MAX_TICKS)
    public void onlyTheRoadHeadOffersTheWayToTownAndOnlyToAPlayerWithNoMole(GameTestHelper helper) {
        atThePool(helper, () -> {
            MockPlayer mock = member(helper, "asks-elsewhere");
            BlockPos town = anchor(helper, ColonyAnchor.CONTRACT_TERMINAL);
            mock.teleportTo(server(helper).overworld(), Vec3.atBottomCenterOf(town.west()), -90f, 0f);
            WorldData.with(
                    server(helper),
                    TownPower.TYPE,
                    TownPowers.on(),
                    () -> expect(
                            helper,
                            reportStraight(mock, town).equals(Optional.of(TerminalRefusal.ACTION_REFUSED)),
                            "the town's terminal does not offer it"));
            PodEntity pod = issue(helper, mock);
            BlockPos head = road(helper).terminal().pos();
            mock.teleportTo(
                    server(helper).overworld(),
                    Vec3.atBottomCenterOf(head.relative(road(helper).terminal().facing())),
                    0f,
                    0f);
            expect(
                    helper,
                    !reportStraight(mock, head).equals(Optional.empty()),
                    "a player with a Mole is not offered it");
            pod.discard();
            return mock::leave;
        });
    }

    private static Optional<TerminalRefusal> reportStraight(MockPlayer mock, BlockPos terminal) {
        return Terminals.act(mock.player(), terminal, ContractActions.REPORT_STRAIGHT, new CompoundTag());
    }

    @GameTest(environment = SharedEnvironments.ROAD_POOL, maxTicks = MAX_TICKS)
    public void aPlayerWhoHasPlayedIsNotTurnedAndAWorldWithNoRoadKeepsTheTownWelcome(GameTestHelper helper) {
        atThePool(helper, () -> {
            Vec3 spot =
                    Vec3.atBottomCenterOf(road(helper).spawnSpots().getFirst().pos());
            MockPlayer back = player(helper, "comes-back-later", spot);
            back.player().awardStat(Stats.CUSTOM.get(Stats.PLAY_TIME), 100);
            float before = back.player().getYRot();
            ColonySpawns.faceTown(back.player());
            expect(helper, back.player().getYRot() == before, "a returning player is not turned");

            MockPlayer old = player(helper, "old-world", spot);
            WorldData.with(
                    server(helper),
                    HaulRoadData.TYPE,
                    HaulRoadData.TYPE.constructor().get(),
                    () -> {
                        found(helper, old.player());
                        Identifier charterWelcome = Identifier.fromNamespaceAndPath("deepcharter", "t01");
                        expect(
                                helper,
                                TransmissionData.get(server(helper))
                                        .progress(Charters.charterOfOrThrow(
                                                        server(helper),
                                                        old.player().getUUID())
                                                .orElseThrow()
                                                .id())
                                        .fired()
                                        .contains(charterWelcome),
                                "with no road the welcome sends a new charter to the fuse box");
                    });
            return () -> List.of(back, old).forEach(MockPlayer::leave);
        });
    }
}
