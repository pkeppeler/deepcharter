package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.BuildingPower;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.fuel.EngineSoot;
import io.github.pkeppeler.deepcharter.fuel.FuelTuning;
import io.github.pkeppeler.deepcharter.hangar.CatalystShop;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.playlog.PlayLog;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFuelSlot;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStrongbox;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.repair.RepairStation;
import io.github.pkeppeler.deepcharter.repair.RepairTuning;
import io.github.pkeppeler.deepcharter.terminal.TerminalBlock;
import io.github.pkeppeler.deepcharter.terminal.TerminalRefusal;
import io.github.pkeppeler.deepcharter.terminal.TerminalTuning;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.test.support.AbsoluteWrites;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.PlayLogRecords;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.LevelData;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for #70: hull repair, the shop, and every item the shop sells.
 *
 * <p>The town's power is one per world, so a test that needs a working repair station swaps in a powered {@link
 * TownPower} for its own duration ({@link #withStation}), and does all its work inside its first tick.
 */
public class RepairStationTest {
    /** The prices after issue 2267 (see EconomyAffordabilityTest), written out so that the code cannot move them. */
    private static final Map<Consumable, Long> SHOP_PRICES = Map.ofEntries(
            Map.entry(Consumable.RESERVE_FUEL_TANK, 100L),
            Map.entry(Consumable.HULL_NANOBOTS, 345L),
            Map.entry(Consumable.HULL_NANOBOTS_MK2, 750L),
            Map.entry(Consumable.HULL_NANOBOTS_MK3, 1_900L),
            Map.entry(Consumable.DYNAMITE, 120L),
            Map.entry(Consumable.PLASTIC_EXPLOSIVES, 400L),
            Map.entry(Consumable.BLASTING_CHARGE, 60L),
            Map.entry(Consumable.SHAPED_CHARGE, 175L),
            Map.entry(Consumable.QUANTUM_TELEPORTER, 1_125L),
            Map.entry(Consumable.MATTER_TRANSMITTER, 2_600L),
            Map.entry(Consumable.THROWN_FLARE, 12L),
            Map.entry(Consumable.THROWN_DECOY, 25L),
            Map.entry(Consumable.THROWN_CHARGE, 65L),
            Map.entry(Consumable.TETHER, 90L),
            Map.entry(Consumable.BOLT_DRIVER, 190L),
            Map.entry(Consumable.BOLT, 24L),
            Map.entry(Consumable.AIR_CANISTER, 190L),
            Map.entry(Consumable.HAND_DRILL, 8_000L),
            Map.entry(Consumable.ROCK_DRILL, 16_000L),
            Map.entry(Consumable.TOW_CABLE, 90L),
            Map.entry(Consumable.FUEL_CAN, 50L));

    private static final long PER_HP = 1L;
    private static final int ARENA = 4;

    /** A working repair station at {@code pos}, a pilot on a charter that owns {@code pod}, and the charter's id. */
    private record Station(BlockPos pos, MockPlayer pilot, Charter charter, PodEntity pod) {}

    private static void withStation(GameTestHelper helper, Consumer<Station> body) {
        MinecraftServer server = helper.getLevel().getServer();
        BuildingPower open = TownPowers.everyBuildingAwake();
        WorldData.swap(server)
                .with(TownPower.TYPE, TownPowers.on())
                .with(BuildingPower.TYPE, open)
                .run(() -> {
                    BlockPos relative = new BlockPos(0, 1, 0);
                    helper.setBlock(
                            relative, TerminalTypes.REPAIR_STATION.block().defaultBlockState());
                    BlockPos pos = helper.absolutePos(relative);
                    MockPlayer pilot = MockPlayers.join(helper, "Pilot");
                    pilot.player().setGameMode(GameType.SURVIVAL);
                    String name = "Repair " + UUID.randomUUID().toString().substring(0, 8);
                    if (Charters.found(server, pilot.player().getUUID(), name).isPresent()) {
                        throw helper.assertionException("founding the charter should succeed");
                    }
                    Charter charter = Charters.charterOfOrThrow(
                                    server, pilot.player().getUUID())
                            .orElseThrow();
                    pilot.teleportTo(
                            helper.getLevel(),
                            Vec3.atCenterOf(pos).add(2, -pilot.player().getEyeHeight(), 0),
                            0,
                            0);
                    PodEntity pod = helper.spawn(
                            PodRegistry.POD, new Vec3(relative.getX() + 3.5, relative.getY(), relative.getZ() + 0.5));
                    PodComponents.register(pod, charter.id());
                    body.accept(new Station(pos, pilot, charter, pod));
                    pod.discard();
                });
    }

    private static long account(MinecraftServer server, Station station) {
        return Charters.findOrThrow(server, station.charter().id())
                .orElseThrow()
                .account();
    }

    private static void fund(GameTestHelper helper, Station station, long amount) {
        if (TestMoney.deposit(helper.getLevel().getServer(), station.charter().id(), amount)
                .isPresent()) {
            throw helper.assertionException("funding the account should succeed");
        }
    }

    private static CompoundTag hp(int amount) {
        CompoundTag args = new CompoundTag();
        args.putInt(RepairStation.HP_KEY, amount);
        return args;
    }

    private static CompoundTag item(Consumable consumable) {
        CompoundTag args = new CompoundTag();
        args.putString(RepairStation.ITEM_KEY, consumable.itemId().toString());
        return args;
    }

    /** Buys at the terminal that sells {@code consumable}, stood where the station is, which is put back after. */
    private static Optional<TerminalRefusal> buy(Station station, Consumable consumable) {
        ServerPlayer player = station.pilot().player();
        ServerLevel level = player.level();
        TerminalBlock.place(level, station.pos(), consumable.counter().block().defaultBlockState(), 3);
        Optional<TerminalRefusal> refusal = Terminals.act(player, station.pos(), RepairStation.BUY, item(consumable));
        TerminalBlock.place(
                level, station.pos(), TerminalTypes.REPAIR_STATION.block().defaultBlockState(), 3);
        return refusal;
    }

    private static Optional<TerminalRefusal> serviceEngine(Station station) {
        return Terminals.act(station.pilot().player(), station.pos(), RepairStation.SERVICE_ENGINE, new CompoundTag());
    }

    private static void expectDone(GameTestHelper helper, Optional<TerminalRefusal> refusal, String what) {
        if (refusal.isPresent()) {
            throw helper.assertionException("%s should succeed, was refused: %s", what, refusal.get());
        }
    }

    private static void expectRefused(GameTestHelper helper, Optional<TerminalRefusal> refusal, String what) {
        if (!refusal.equals(Optional.of(TerminalRefusal.ACTION_REFUSED))) {
            throw helper.assertionException("%s should be refused by the action, got %s", what, refusal);
        }
    }

    private static void expectHull(GameTestHelper helper, PodEntity pod, float expected, String what) {
        if (pod.hull() != expected) {
            throw helper.assertionException("%s: hull should be %s, was %s", what, expected, pod.hull());
        }
    }

    private static void expectAccount(GameTestHelper helper, Station station, long expected, String what) {
        long actual = account(helper.getLevel().getServer(), station);
        if (actual != expected) {
            throw helper.assertionException("%s: account should be $%d, was $%d", what, expected, actual);
        }
    }

    private static int count(ServerPlayer player, Consumable consumable) {
        return player.getInventory().countItem(RepairRegistry.item(consumable));
    }

    /** Puts one of the item in the selected hotbar slot, makes the player the pod's pilot, and uses it as a right click does. */
    private static InteractionResult useFromHotbar(Station station, Consumable consumable) {
        ServerPlayer player = station.pilot().player();
        player.getInventory()
                .setItem(player.getInventory().getSelectedSlot(), new ItemStack(RepairRegistry.item(consumable)));
        // A use starts a cooldown; these tests use the same item twice in one tick.
        player.getCooldowns()
                .removeCooldown(
                        player.getCooldowns().getCooldownGroup(player.getItemInHand(InteractionHand.MAIN_HAND)));
        return player.gameMode.useItem(
                player, player.level(), player.getItemInHand(InteractionHand.MAIN_HAND), InteractionHand.MAIN_HAND);
    }

    private static void board(GameTestHelper helper, Station station) {
        if (!station.pilot().player().startRiding(station.pod(), true, false)) {
            throw helper.assertionException("the pilot could not board the pod");
        }
    }

    private static void expectSpent(
            GameTestHelper helper, ServerPlayer player, Consumable consumable, int expected, String what) {
        if (count(player, consumable) != expected) {
            throw helper.assertionException(
                    "%s: the pilot should hold %d, held %d", what, expected, count(player, consumable));
        }
    }

    /** #2587: each purchase says what was packed and how many the buyer now holds, to the buyer alone. */
    @GameTest
    public void eachPurchaseSaysWhatWasBoughtAndHowManyAreHeld(GameTestHelper helper) {
        withStation(helper, station -> {
            MockPlayer bystander = MockPlayers.join(helper, "Bystander");
            fund(helper, station, 100_000);
            expectDone(helper, buy(station, Consumable.HULL_NANOBOTS), "a patch");
            expectPacked(helper, station, "item.deepcharter.hull_nanobots", 1);
            expectDone(helper, buy(station, Consumable.HULL_NANOBOTS), "a second patch");
            expectPacked(helper, station, "item.deepcharter.hull_nanobots", 2);
            expectDone(helper, buy(station, Consumable.BOLT), "a pack of bolts");
            expectPacked(helper, station, "item.deepcharter.bolt", Consumable.BOLT.perPurchase());
            expectDone(helper, buy(station, Consumable.RESERVE_FUEL_TANK), "a tank at the pump");
            // A page closed at once says where the tank is used, which matters more there than the count.
            station.pilot().readSent();
            String bar = station.pilot().actionBarMessages().getLast().getString();
            String where = Component.translatable("message.deepcharter.fuel.reserve_bought")
                    .getString();
            expect(helper, bar.equals(where), "the line should be '%s', was '%s'", where, bar);
            CompoundTag ore = new CompoundTag();
            ore.putString(CatalystShop.ORE_KEY, OreType.EINSTEINIUM.itemId().toString());
            expectDone(
                    helper,
                    Terminals.act(station.pilot().player(), station.pos(), CatalystShop.BUY_CATALYST, ore),
                    "a catalyst");
            expectPacked(helper, station, "item.deepcharter.einsteinium", 1);
            bystander.readSent();
            expect(
                    helper,
                    bystander.actionBarMessages().isEmpty(),
                    "another player hears nothing of it, got %s",
                    bystander.actionBarMessages());
            helper.succeed();
        });
    }

    /** The last line the pilot was told: {@code count} of the item of {@code itemKey} are held. */
    private static void expectPacked(GameTestHelper helper, Station station, String itemKey, int count) {
        station.pilot().readSent();
        List<Component> bar = station.pilot().actionBarMessages();
        expect(helper, !bar.isEmpty(), "the pilot was told nothing");
        String said = bar.getLast().getString();
        String expected = Component.translatable(
                        "message.deepcharter.terminal.packed", Component.translatable(itemKey), count)
                .getString();
        expect(helper, said.equals(expected), "the line should be '%s', was '%s'", expected, said);
    }

    @GameTest
    public void repairDebitsTheTunedDollarsPerHpAndCapsAtMaxHull(GameTestHelper helper) {
        withStation(helper, station -> {
            PodEntity pod = station.pod();
            float max = pod.maxHull();
            pod.setHull(max - 40f);
            fund(helper, station, 1_000);

            expectDone(
                    helper,
                    Terminals.act(station.pilot().player(), station.pos(), RepairStation.REPAIR, hp(10)),
                    "repairing 10 HP");
            expectHull(helper, pod, max - 30f, "after 10 HP");
            expectAccount(helper, station, 1_000 - 10 * PER_HP, "after 10 HP");

            expectDone(
                    helper,
                    Terminals.act(station.pilot().player(), station.pos(), RepairStation.REPAIR, hp(500)),
                    "repairing more than is missing");
            expectHull(helper, pod, max, "after asking for more than is missing");
            expectAccount(helper, station, 1_000 - 40 * PER_HP, "the cap bills only the 30 HP repaired");

            expectRefused(
                    helper,
                    Terminals.act(station.pilot().player(), station.pos(), RepairStation.REPAIR, hp(1)),
                    "repairing a full hull");
            expectAccount(helper, station, 1_000 - 40 * PER_HP, "a full hull costs nothing");
            if (RepairTuning.DEFAULT.repairCostPerHp() != PER_HP) {
                throw helper.assertionException("the tuned price should be $%d/HP", PER_HP);
            }
            helper.succeed();
        });
    }

    @GameTest
    public void serviceEngineClearsTheSootForDollarsPerLitreAndRefusesACleanEngineOrAShortAccount(
            GameTestHelper helper) {
        withStation(helper, station -> {
            PodEntity pod = station.pod();
            Vec3 at = pod.position();
            expectRefused(helper, serviceEngine(station), "servicing a clean engine");

            EngineSoot.refuelled(pod, 12f, 1f, Identifier.withDefaultNamespace("charcoal"));
            EngineSoot.burned(pod, 8f);
            EngineSoot.flush(pod);
            long cost = EngineSoot.serviceCost(pod).dollars();
            long expected = 8 * FuelTuning.DEFAULT.soot().servicePerLitre();
            if (cost != expected) {
                throw helper.assertionException(
                        "8 L of soot should cost $%d at the tuned price, got $%d", expected, cost);
            }
            expectRefused(helper, serviceEngine(station), "servicing from an empty account");
            if (EngineSoot.soot(pod) != 8f) {
                throw helper.assertionException(
                        "a refused service should leave the soot, got %s L", EngineSoot.soot(pod));
            }
            expectAccount(helper, station, 0, "after the refusal");

            fund(helper, station, 1_000);
            expectDone(helper, serviceEngine(station), "servicing a sooty engine");
            expectAccount(helper, station, 1_000 - cost, "after the service");
            if (EngineSoot.soot(pod) != 0f) {
                throw helper.assertionException("a service should clear the soot, got %s L", EngineSoot.soot(pod));
            }
            // A mock reads what it was sent on its own tick, a tick or two later.
            helper.runAfterDelay(3, () -> {
                List<String> heard = station.pilot().soundsHeardAtPlaces().stream()
                        .filter(sound -> sound.at().closerThan(at, 2))
                        .map(sound -> sound.id().getPath())
                        .filter(path -> path.startsWith("repair."))
                        .toList();
                if (!heard.equals(List.of("repair.scrape"))) {
                    throw helper.assertionException("the paid service should scrape once, the pilot heard %s", heard);
                }
                helper.succeed();
            });
        });
    }

    @GameTest
    public void serviceEngineClearsTheWholeLitresTheAccountPaysForAndRefusesWhenItPaysForNone(GameTestHelper helper) {
        withStation(helper, station -> {
            PodEntity pod = station.pod();
            pod.setAttached(EngineSoot.STATE, Versioned.of(new EngineSoot.State(13f, 0f, 0f, Optional.empty())));
            fund(helper, station, 35);
            expectDone(helper, serviceEngine(station), "a part service from $35");
            expectAccount(helper, station, 5, "$35 buys 3 L at $10");
            if (EngineSoot.soot(pod) != 10f) {
                throw helper.assertionException("$35 should clear 3 L of 13, left %s L", EngineSoot.soot(pod));
            }
            expectRefused(helper, serviceEngine(station), "a service from $5, under a litre's price");
            expectAccount(helper, station, 5, "a refused service charges nothing");
            fund(helper, station, 995);
            expectDone(helper, serviceEngine(station), "the rest from $1,000");
            expectAccount(helper, station, 900, "the last 10 L cost $100");
            if (EngineSoot.soot(pod) != 0f) {
                throw helper.assertionException(
                        "a full service should clear the soot, left %s L", EngineSoot.soot(pod));
            }
            helper.succeed();
        });
    }

    @GameTest
    public void repairTotalFillsTheHull(GameTestHelper helper) {
        withStation(helper, station -> {
            PodEntity pod = station.pod();
            pod.setHull(pod.maxHull() - 25f);
            fund(helper, station, 1_000);
            expectDone(
                    helper,
                    Terminals.act(
                            station.pilot().player(), station.pos(), RepairStation.REPAIR_TOTAL, new CompoundTag()),
                    "repairing the total");
            expectHull(helper, pod, pod.maxHull(), "after the total");
            expectAccount(helper, station, 1_000 - 25 * PER_HP, "after the total");
            helper.succeed();
        });
    }

    @GameTest
    public void repairRefusesWhenTheAccountCannotPay(GameTestHelper helper) {
        withStation(helper, station -> {
            PodEntity pod = station.pod();
            float damaged = pod.maxHull() - 40f;
            pod.setHull(damaged);
            expectRefused(
                    helper,
                    Terminals.act(station.pilot().player(), station.pos(), RepairStation.REPAIR, hp(10)),
                    "repairing from an empty account");
            expectHull(helper, pod, damaged, "after the refusal");
            expectAccount(helper, station, 0, "after the refusal");

            fund(helper, station, 10 * PER_HP - 1);
            expectRefused(
                    helper,
                    Terminals.act(station.pilot().player(), station.pos(), RepairStation.REPAIR, hp(10)),
                    "repairing with $1 too little");
            expectHull(helper, pod, damaged, "after the short refusal");
            expectAccount(helper, station, 10 * PER_HP - 1, "after the short refusal");

            expectRefused(
                    helper,
                    Terminals.act(
                            station.pilot().player(), station.pos(), RepairStation.REPAIR_TOTAL, new CompoundTag()),
                    "repairing the total from a short account");
            expectHull(helper, pod, damaged, "after the short total");
            helper.succeed();
        });
    }

    @GameTest
    public void repairRefusesAWreck(GameTestHelper helper) {
        withStation(helper, station -> {
            PodEntity pod = station.pod();
            pod.damageHull(pod.maxHull());
            if (!Wrecks.isWreck(pod)) {
                throw helper.assertionException("the pod at hull 0 should be a wreck");
            }
            fund(helper, station, 10_000);
            expectRefused(
                    helper,
                    Terminals.act(station.pilot().player(), station.pos(), RepairStation.REPAIR, hp(10)),
                    "repairing a wreck");
            expectRefused(
                    helper,
                    Terminals.act(
                            station.pilot().player(), station.pos(), RepairStation.REPAIR_TOTAL, new CompoundTag()),
                    "repairing a wreck in total");
            expectHull(helper, pod, 0f, "a wreck stays at 0");
            if (!Wrecks.isWreck(pod)) {
                throw helper.assertionException("repair must not restore a wreck: only the hangar does");
            }
            expectAccount(helper, station, 10_000, "a refused wreck repair costs nothing");
            helper.succeed();
        });
    }

    @GameTest
    public void repairNeedsTheCharterPodParkedAtTheStation(GameTestHelper helper) {
        withStation(helper, station -> {
            PodEntity pod = station.pod();
            pod.setHull(pod.maxHull() - 20f);
            fund(helper, station, 1_000);
            float tooFar = (float) TerminalTuning.DEFAULT.parkedRadius() + 2f;
            pod.setPos(Vec3.atCenterOf(station.pos()).add(tooFar, 0, 0));
            expectRefused(
                    helper,
                    Terminals.act(station.pilot().player(), station.pos(), RepairStation.REPAIR, hp(5)),
                    "repairing a pod parked out of reach");
            pod.setPos(Vec3.atCenterOf(station.pos()).add(2, 0, 0));

            PodEntity foreign = helper.spawn(PodRegistry.POD, new Vec3(0.5, 1, 3.5));
            MockPlayer stranger = MockPlayers.join(helper, "Stranger");
            if (Charters.found(
                            helper.getLevel().getServer(),
                            stranger.player().getUUID(),
                            "Other " + UUID.randomUUID().toString().substring(0, 8))
                    .isPresent()) {
                throw helper.assertionException("founding the other charter should succeed");
            }
            PodComponents.register(
                    foreign,
                    Charters.charterOfOrThrow(
                                    helper.getLevel().getServer(),
                                    stranger.player().getUUID())
                            .orElseThrow()
                            .id());
            foreign.setHull(foreign.maxHull() - 20f);
            pod.discard();
            expectRefused(
                    helper,
                    Terminals.act(station.pilot().player(), station.pos(), RepairStation.REPAIR, hp(5)),
                    "repairing another charter's pod");
            expectHull(helper, foreign, foreign.maxHull() - 20f, "the other charter's pod");
            foreign.discard();
            helper.succeed();
        });
    }

    @GameTest
    public void repairTakesTheOwnPodBeforeANearerUnownedOne(GameTestHelper helper) {
        withStation(helper, station -> {
            PodEntity pod = station.pod();
            pod.setHull(pod.maxHull() - 20f);
            fund(helper, station, 1_000);
            PodEntity unowned = helper.spawn(PodRegistry.POD, new Vec3(1.5, 1, 0.5));
            unowned.setHull(unowned.maxHull() - 20f);
            expectDone(
                    helper,
                    Terminals.act(station.pilot().player(), station.pos(), RepairStation.REPAIR, hp(5)),
                    "repairing with an unowned pod parked nearer");
            expectHull(helper, pod, pod.maxHull() - 15f, "the own pod");
            expectHull(helper, unowned, unowned.maxHull() - 20f, "the unowned pod");
            unowned.discard();
            helper.succeed();
        });
    }

    @GameTest
    public void repairRejectsBadArguments(GameTestHelper helper) {
        withStation(helper, station -> {
            PodEntity pod = station.pod();
            float damaged = pod.maxHull() - 20f;
            pod.setHull(damaged);
            fund(helper, station, 1_000);
            CompoundTag text = new CompoundTag();
            text.putString(RepairStation.HP_KEY, "10");
            List<CompoundTag> bad = List.of(new CompoundTag(), hp(0), hp(-5), hp(Integer.MIN_VALUE), text);
            for (CompoundTag args : bad) {
                expectRefused(
                        helper,
                        Terminals.act(station.pilot().player(), station.pos(), RepairStation.REPAIR, args),
                        "repairing with " + args);
            }
            expectHull(helper, pod, damaged, "after bad arguments");
            expectAccount(helper, station, 1_000, "after bad arguments");
            helper.succeed();
        });
    }

    @GameTest
    public void theShopSellsEveryConsumableAtItsTunedPrice(GameTestHelper helper) {
        withStation(helper, station -> {
            if (SHOP_PRICES.size() != Consumable.values().length) {
                throw helper.assertionException(
                        "the shop sells %d items, the prices table lists %d",
                        Consumable.values().length, SHOP_PRICES.size());
            }
            ServerPlayer player = station.pilot().player();
            fund(helper, station, 100_000);
            long balance = 100_000;
            for (Consumable consumable : Consumable.values()) {
                long price =
                        Objects.requireNonNull(SHOP_PRICES.get(consumable), "SHOP_PRICES.get(consumable) is absent");
                if (consumable.price() != price) {
                    throw helper.assertionException(
                            "%s costs $%d, the shop charges $%d", consumable, consumable.price(), price);
                }
                expectDone(helper, buy(station, consumable), "buying " + consumable);
                balance -= price;
                expectAccount(helper, station, balance, "after buying " + consumable);
                expectSpent(helper, player, consumable, consumable.perPurchase(), "after buying " + consumable);
            }
            helper.succeed();
        });
    }

    @GameTest
    public void theShopRefusesWhatItCannotSell(GameTestHelper helper) {
        withStation(helper, station -> {
            ServerPlayer player = station.pilot().player();
            expectRefused(helper, buy(station, Consumable.DYNAMITE), "buying with an empty account");
            fund(helper, station, Consumable.DYNAMITE.price() - 1);
            expectRefused(helper, buy(station, Consumable.DYNAMITE), "buying with $1 too little");
            expectAccount(helper, station, Consumable.DYNAMITE.price() - 1, "after the short purchase");
            expectSpent(helper, player, Consumable.DYNAMITE, 0, "after the short purchase");

            fund(helper, station, 1);
            CompoundTag notSold = new CompoundTag();
            notSold.putString(RepairStation.ITEM_KEY, "minecraft:diamond");
            CompoundTag notAnId = new CompoundTag();
            notAnId.putString(RepairStation.ITEM_KEY, "not an id!");
            CompoundTag wrongType = new CompoundTag();
            wrongType.putInt(RepairStation.ITEM_KEY, 3);
            for (CompoundTag args : List.of(new CompoundTag(), notSold, notAnId, wrongType)) {
                expectRefused(
                        helper, Terminals.act(player, station.pos(), RepairStation.BUY, args), "buying with " + args);
            }
            expectAccount(helper, station, Consumable.DYNAMITE.price(), "after the bad requests");

            Inventory inventory = player.getInventory();
            for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
                inventory.setItem(slot, new ItemStack(Blocks.DIRT));
            }
            expectRefused(helper, buy(station, Consumable.DYNAMITE), "buying with a full inventory");
            expectAccount(helper, station, Consumable.DYNAMITE.price(), "a full inventory costs nothing");
            helper.succeed();
        });
    }

    @GameTest
    public void aFullPackWithAnEmptyOffhandRefusesEveryPurchaseAndChargesNothing(GameTestHelper helper) {
        withStation(helper, station -> {
            ServerPlayer player = station.pilot().player();
            Inventory inventory = player.getInventory();
            fund(helper, station, 1_000);
            for (int slot = 0; slot < inventory.getNonEquipmentItems().size(); slot++) {
                inventory.setItem(slot, new ItemStack(Blocks.DIRT));
            }
            inventory.setItem(Inventory.SLOT_OFFHAND, ItemStack.EMPTY);
            for (Consumable bought : List.of(Consumable.BOLT, Consumable.BLASTING_CHARGE)) {
                expectRefused(
                        helper, buy(station, bought), "buying " + bought + " with a full pack and an empty offhand");
                expectAccount(helper, station, 1_000, bought + " with no room costs nothing");
            }
            helper.succeed();
        });
    }

    @GameTest
    public void aPackThatDoesNotFitWholeIsRefusedAndNothingIsCharged(GameTestHelper helper) {
        withStation(helper, station -> {
            ServerPlayer player = station.pilot().player();
            Inventory inventory = player.getInventory();
            Item bolt = RepairRegistry.item(Consumable.BOLT);
            int pack = Consumable.BOLT.perPurchase();
            fund(helper, station, 1_000);
            for (int slot = 0; slot < inventory.getNonEquipmentItems().size(); slot++) {
                inventory.setItem(slot, new ItemStack(Blocks.DIRT));
            }
            inventory.setItem(Inventory.SLOT_OFFHAND, new ItemStack(Blocks.DIRT));
            // One bolt short of room for the pack: the stack has space, but not for all of it.
            inventory.setItem(3, new ItemStack(bolt, bolt.getDefaultMaxStackSize() - pack + 1));
            expectRefused(
                    helper, buy(station, Consumable.BOLT), "buying a pack of " + pack + " with room for " + (pack - 1));
            expectAccount(helper, station, 1_000, "a pack that does not fit costs nothing");
            if (inventory.countItem(bolt) != bolt.getDefaultMaxStackSize() - pack + 1) {
                throw helper.assertionException(
                        "the refused pack changed the bolts held: %s", inventory.countItem(bolt));
            }
            inventory.setItem(3, new ItemStack(bolt, bolt.getDefaultMaxStackSize() - pack));
            expectDone(helper, buy(station, Consumable.BOLT), "buying a pack with room for exactly " + pack);
            expectAccount(helper, station, 1_000 - Consumable.BOLT.price(), "the pack that fits is charged once");
            if (inventory.countItem(bolt) != bolt.getDefaultMaxStackSize()) {
                throw helper.assertionException(
                        "the pack should fill the stack, it holds %s", inventory.countItem(bolt));
            }
            helper.succeed();
        });
    }

    @GameTest
    public void theReserveFuelTankRefillsFromTheHotbar(GameTestHelper helper) {
        withStation(helper, station -> {
            PodEntity pod = station.pod();
            ServerPlayer player = station.pilot().player();
            pod.setFuel(10f);
            if (useFromHotbar(station, Consumable.RESERVE_FUEL_TANK).consumesAction()) {
                throw helper.assertionException("the tank should not work while the player is not piloting");
            }
            if (pod.fuel() != 10f) {
                throw helper.assertionException("an unpiloted use changed the fuel to %s", pod.fuel());
            }
            expectSpent(helper, player, Consumable.RESERVE_FUEL_TANK, 1, "an unpiloted use keeps the item");

            board(helper, station);
            if (!useFromHotbar(station, Consumable.RESERVE_FUEL_TANK).consumesAction()) {
                throw helper.assertionException("the tank should work while piloting");
            }
            if (pod.fuel() <= 10f) {
                throw helper.assertionException("the tank should add fuel, the pod has %s", pod.fuel());
            }
            expectSpent(helper, player, Consumable.RESERVE_FUEL_TANK, 0, "after use");
            helper.succeed();
        });
    }

    @GameTest
    public void theNanobotsRepairThirtyHpFromTheHotbar(GameTestHelper helper) {
        withStation(helper, station -> {
            PodEntity pod = station.pod();
            ServerPlayer player = station.pilot().player();
            pod.setHull(pod.maxHull() - 50f);
            board(helper, station);
            if (!useFromHotbar(station, Consumable.HULL_NANOBOTS).consumesAction()) {
                throw helper.assertionException("the nanobots should work while piloting");
            }
            expectHull(helper, pod, pod.maxHull() - 20f, "after 30 HP of nanobots");
            expectSpent(helper, player, Consumable.HULL_NANOBOTS, 0, "after use");

            pod.setHull(pod.maxHull() - 10f);
            useFromHotbar(station, Consumable.HULL_NANOBOTS);
            expectHull(helper, pod, pod.maxHull(), "nanobots cap at the maximum");

            if (useFromHotbar(station, Consumable.HULL_NANOBOTS).consumesAction()) {
                throw helper.assertionException("nanobots on a full hull should not be used up");
            }
            expectSpent(helper, player, Consumable.HULL_NANOBOTS, 1, "a full hull keeps the item");
            helper.succeed();
        });
    }

    /**
     * The stronger nanobots (#1671): MK 2 adds 80 hull, MK 3 half the pod's max hull, so on a Mole's best hull, tier
     * 2 (300), it adds 150. Both cap at the max and keep the item on a full hull, as MK 1 does.
     */
    @GameTest
    public void theStrongerNanobotsRepairEightyAndHalfTheMaxHull(GameTestHelper helper) {
        withStation(helper, station -> {
            PodEntity pod = station.pod();
            ServerPlayer player = station.pilot().player();
            // MK 3 reads the fitted max: on the stock hull it adds half of that, and on a tier 2 hull half of the
            // bigger one.
            board(helper, station);
            float stock = pod.maxHull();
            pod.setHull(10f);
            useFromHotbar(station, Consumable.HULL_NANOBOTS_MK3);
            expectHull(helper, pod, 10f + stock / 2f, "MK 3 on the stock hull, half its max");
            ScannerPods.fit(helper.getLevel().getServer(), player, pod, ComponentTrack.HULL, 2);
            float max = pod.maxHull();
            if (!(max > stock)) {
                throw helper.assertionException("a tier 2 hull should be bigger than the stock %s, got %s", stock, max);
            }
            if (max < 250f) {
                throw helper.assertionException("a tier 2 hull should be about 300, got %s", max);
            }
            pod.setHull(20f);
            if (!useFromHotbar(station, Consumable.HULL_NANOBOTS_MK2).consumesAction()) {
                throw helper.assertionException("MK 2 nanobots should work while piloting");
            }
            expectHull(helper, pod, 100f, "after 80 HP of MK 2 nanobots");
            expectSpent(helper, player, Consumable.HULL_NANOBOTS_MK2, 0, "MK 2 after use");
            if (!useFromHotbar(station, Consumable.HULL_NANOBOTS_MK3).consumesAction()) {
                throw helper.assertionException("MK 3 nanobots should work while piloting");
            }
            expectHull(helper, pod, 100f + max / 2f, "after MK 3 nanobots, half the max hull");
            useFromHotbar(station, Consumable.HULL_NANOBOTS_MK3);
            expectHull(helper, pod, max, "MK 3 nanobots cap at the maximum");
            for (Consumable nanobots : List.of(Consumable.HULL_NANOBOTS_MK2, Consumable.HULL_NANOBOTS_MK3)) {
                if (useFromHotbar(station, nanobots).consumesAction()) {
                    throw helper.assertionException("%s on a full hull should not be used up", nanobots);
                }
                expectSpent(helper, player, nanobots, 1, nanobots + ": a full hull keeps the item");
            }
            helper.succeed();
        });
    }

    @GameTest
    public void nanobotsDoNotReviveAWreck(GameTestHelper helper) {
        withStation(helper, station -> {
            PodEntity pod = station.pod();
            pod.damageHull(pod.maxHull());
            // A wreck throws its pilot out and cannot be boarded, so the player is on foot beside it: the use is
            // refused either way, for every tier.
            for (Consumable nanobots :
                    List.of(Consumable.HULL_NANOBOTS, Consumable.HULL_NANOBOTS_MK2, Consumable.HULL_NANOBOTS_MK3)) {
                useFromHotbar(station, nanobots);
                expectHull(helper, pod, 0f, nanobots + ": a wreck stays at 0");
            }
            if (!Wrecks.isWreck(pod)) {
                throw helper.assertionException("nanobots must not restore a wreck");
            }
            helper.succeed();
        });
    }

    private static void fillArena(GameTestHelper helper, BlockPos centre) {
        for (int dx = -ARENA; dx <= ARENA; dx++) {
            for (int dy = -ARENA; dy <= ARENA; dy++) {
                for (int dz = -ARENA; dz <= ARENA; dz++) {
                    helper.getLevel().setBlock(centre.offset(dx, dy, dz), Blocks.STONE.defaultBlockState(), 3);
                }
            }
        }
    }

    private static void blast(GameTestHelper helper, Consumable explosive, int radius) {
        withStation(helper, station -> {
            ServerLevel level = helper.getLevel();
            PodEntity pod = station.pod();
            BlockPos centre = helper.absolutePos(new BlockPos(0, 12, 8));
            // A 2-wide Mole aligned as the drill leaves it sits on a block corner, its footprint the 2 x 2 cells on the
            // -x/-z side of centre. The cube is centred on the footprint's +x/+z cell, centre.
            pod.setPos(centre.getX(), centre.getY(), centre.getZ());
            // It rests on the arena's stone, but has not ticked to learn it: in flight the dynamite would drop (#1644).
            pod.setOnGround(true);
            // The cube sits on the row of the pod's feet (#1478), so it reaches radius rows under the pod. A pod is 2.9
            // tall: a cube round its box's middle sits a row higher, and this test then fails on the stone it leaves
            // under the feet.
            fillArena(helper, centre);
            // One of each thing that must survive, at the edge of the blast and inside it.
            Block[] survivors = {HazardBlocks.COMPANY_ROCK, Blocks.LAVA, Blocks.OAK_PLANKS};
            List<BlockPos> kept = new ArrayList<>();
            for (int i = 0; i < survivors.length; i++) {
                BlockPos inside = centre.offset(radius, i - 1, radius);
                level.setBlock(inside, survivors[i].defaultBlockState(), 3);
                kept.add(inside);
            }
            board(helper, station);
            expect(
                    helper,
                    useFromHotbar(station, explosive).consumesAction(),
                    "%s should work while piloting",
                    explosive);
            for (int dx = -ARENA; dx <= ARENA; dx++) {
                for (int dy = -ARENA; dy <= ARENA; dy++) {
                    for (int dz = -ARENA; dz <= ARENA; dz++) {
                        BlockPos pos = centre.offset(dx, dy, dz);
                        boolean inBlast = Math.abs(dx) <= radius && Math.abs(dy) <= radius && Math.abs(dz) <= radius;
                        boolean stone = level.getBlockState(pos).is(Blocks.STONE);
                        if (kept.contains(pos)) {
                            expect(
                                    helper,
                                    !level.getBlockState(pos).isAir(),
                                    "%s cleared %s at %s, which is not natural rock",
                                    explosive,
                                    pos,
                                    level.getBlockState(pos));
                        } else if (inBlast && stone) {
                            throw failure(
                                    helper,
                                    "%s left stone at %s inside its %dx%dx%d blast",
                                    explosive,
                                    pos,
                                    2 * radius + 1,
                                    2 * radius + 1,
                                    2 * radius + 1);
                        } else if (!inBlast && !stone) {
                            throw failure(helper, "%s cleared %s outside its blast", explosive, pos);
                        }
                    }
                }
            }
            for (BlockPos pos : kept) {
                expect(
                        helper,
                        !level.getBlockState(pos).isAir(),
                        "%s cleared the block at %s that must survive",
                        explosive,
                        pos);
            }
            helper.succeed();
        });
    }

    @GameTest
    public void dynamiteClearsThreeByThreeOfNaturalRock(GameTestHelper helper) {
        AbsoluteWrites.restoreOnFinish(helper);
        blast(helper, Consumable.DYNAMITE, 1);
    }

    @GameTest
    public void plasticExplosivesClearFiveByFiveOfNaturalRock(GameTestHelper helper) {
        AbsoluteWrites.restoreOnFinish(helper);
        blast(helper, Consumable.PLASTIC_EXPLOSIVES, 2);
    }

    /**
     * #1478: for every chassis, seated on natural rock in its own bore, a gas pocket in each cell of the slab under its footprint. Dynamite
     * clears the whole slab with its pockets and nothing vents (the hull is untouched, as the pockets are removed and not mined), and it stops
     * there: the row under the slab stands. Plastic explosives reach that row too, and stop one row deeper. Fails with the cube round the
     * box's middle (the code before #1478), which left the slab under a 2.9-tall pod standing.
     */
    private static void underThePod(GameTestHelper helper, Consumable explosive, int rowsUnder) {
        withStation(helper, mole -> {
            ServerLevel level = helper.getLevel();
            for (Chassis chassis : Chassis.all()) {
                int width = chassis.boreWidth();
                // The low corner of the footprint, and a pod centred on it as the drill leaves one.
                BlockPos corner = helper.absolutePos(new BlockPos(-1, 12, 7));
                fillArena(helper, corner);
                for (int x = 0; x < width; x++) {
                    for (int z = 0; z < width; z++) {
                        for (int y = 0; y <= ARENA; y++) {
                            // room-carver: the pod's bore in stone this test placed in the overworld test structure
                            level.setBlock(corner.offset(x, y, z), Blocks.AIR.defaultBlockState(), 3);
                        }
                        level.setBlock(corner.offset(x, -1, z), HazardBlocks.GAS_POCKET.defaultBlockState(), 3);
                    }
                }
                PodEntity pod = helper.spawn(PodRegistry.typeOf(chassis), new Vec3(3.5, 1, 0.5));
                pod.setPos(corner.getX() + width / 2.0, corner.getY(), corner.getZ() + width / 2.0);
                // It rests on the gas slab but has not ticked to learn it: in flight the explosive would drop (#1644).
                pod.setOnGround(true);
                PodComponents.register(pod, mole.charter().id());
                Station station = new Station(mole.pos(), mole.pilot(), mole.charter(), pod);
                float hull = pod.hull();
                try {
                    board(helper, station);
                    expect(
                            helper,
                            useFromHotbar(station, explosive).consumesAction(),
                            "%s should work in a %s",
                            explosive,
                            chassis.id());
                    for (int x = 0; x < width; x++) {
                        for (int z = 0; z < width; z++) {
                            for (int below = 1; below <= rowsUnder + 1; below++) {
                                BlockPos cell = corner.offset(x, -below, z);
                                boolean air = level.getBlockState(cell).isAir();
                                if (below <= rowsUnder && !air) {
                                    throw failure(
                                            helper,
                                            "%s in a %s left %s %d rows under its feet at %s",
                                            explosive,
                                            chassis.id(),
                                            level.getBlockState(cell),
                                            below,
                                            cell);
                                }
                                if (below > rowsUnder && air) {
                                    throw failure(
                                            helper,
                                            "%s in a %s cleared %d rows under its feet at %s, past its %d",
                                            explosive,
                                            chassis.id(),
                                            below,
                                            cell,
                                            rowsUnder);
                                }
                            }
                        }
                    }
                    expectHull(
                            helper,
                            pod,
                            hull,
                            explosive + " clearing gas pockets in a " + chassis.id() + " vents none");
                } finally {
                    mole.pilot().player().stopRiding();
                    pod.discard();
                }
            }
            helper.succeed();
        });
    }

    /**
     * The row a stick of dynamite clears under each chassis, as a 6 x 6 patch round the footprint from one block out
     * on the low side ({@code #} cleared, {@code .} left), and the row under it left whole. The Mole's 3 x 3 cube has
     * its extra column on the +x and +z side; the Prospector's is its footprint; the Badger's 4 x 4 footprint is wider
     * than the cube, and the cube grows to it (#2164).
     */
    private static final Map<Chassis, List<String>> DYNAMITE_ROW = Map.of(
            Chassis.MOLE, List.of("......", ".###..", ".###..", ".###..", "......", "......"),
            Chassis.PROSPECTOR, List.of("......", ".###..", ".###..", ".###..", "......", "......"),
            Chassis.BADGER, List.of("......", ".####.", ".####.", ".####.", ".####.", "......"));

    @GameTest
    public void dynamiteClearsTheRowUnderEachChassisCellForCell(GameTestHelper helper) {
        AbsoluteWrites.restoreOnFinish(helper);
        withStation(helper, mole -> {
            ServerLevel level = helper.getLevel();
            for (Chassis chassis : List.of(Chassis.MOLE, Chassis.PROSPECTOR, Chassis.BADGER)) {
                int width = chassis.boreWidth();
                BlockPos corner = helper.absolutePos(new BlockPos(-1, 12, 7));
                fillArena(helper, corner);
                for (int x = 0; x < width; x++) {
                    for (int z = 0; z < width; z++) {
                        for (int y = 0; y <= ARENA; y++) {
                            // room-carver: the pod's bore in stone this test placed in the overworld test structure
                            level.setBlock(corner.offset(x, y, z), Blocks.AIR.defaultBlockState(), 3);
                        }
                    }
                }
                PodEntity pod = helper.spawn(PodRegistry.typeOf(chassis), new Vec3(3.5, 1, 0.5));
                pod.setPos(corner.getX() + width / 2.0, corner.getY(), corner.getZ() + width / 2.0);
                pod.setOnGround(true);
                PodComponents.register(pod, mole.charter().id());
                Station station = new Station(mole.pos(), mole.pilot(), mole.charter(), pod);
                try {
                    board(helper, station);
                    expect(
                            helper,
                            useFromHotbar(station, Consumable.DYNAMITE).consumesAction(),
                            "dynamite should work in a %s",
                            chassis.id());
                    List<String> cleared = new ArrayList<>();
                    List<String> under = new ArrayList<>();
                    for (int z = -1; z <= 4; z++) {
                        StringBuilder row = new StringBuilder();
                        StringBuilder below = new StringBuilder();
                        for (int x = -1; x <= 4; x++) {
                            row.append(
                                    level.getBlockState(corner.offset(x, -1, z)).isAir() ? '#' : '.');
                            below.append(
                                    level.getBlockState(corner.offset(x, -2, z)).isAir() ? '#' : '.');
                        }
                        cleared.add(row.toString());
                        under.add(below.toString());
                    }
                    expect(
                            helper,
                            cleared.equals(DYNAMITE_ROW.get(chassis)),
                            "dynamite in a %s should clear %s under its feet, it cleared %s",
                            chassis.id(),
                            DYNAMITE_ROW.get(chassis),
                            cleared);
                    expect(
                            helper,
                            under.stream().allMatch(row -> row.equals("......")),
                            "dynamite in a %s should leave the second row under it whole, it cleared %s",
                            chassis.id(),
                            under);
                } finally {
                    mole.pilot().player().stopRiding();
                    pod.discard();
                }
            }
            helper.succeed();
        });
    }

    @GameTest
    public void dynamiteClearsTheGasInTheSlabUnderEveryChassis(GameTestHelper helper) {
        AbsoluteWrites.restoreOnFinish(helper);
        underThePod(helper, Consumable.DYNAMITE, RepairTuning.DEFAULT.dynamiteRadius());
    }

    @GameTest
    public void plasticExplosivesReachOneRowDeeperThanDynamite(GameTestHelper helper) {
        AbsoluteWrites.restoreOnFinish(helper);
        int dynamite = RepairTuning.DEFAULT.dynamiteRadius();
        int plastic = RepairTuning.DEFAULT.plasticRadius();
        expect(
                helper,
                plastic == dynamite + 1,
                "plastic reaches %d rows under the pod, dynamite %d: one more",
                plastic,
                dynamite);
        underThePod(helper, Consumable.PLASTIC_EXPLOSIVES, plastic);
    }

    /**
     * #1478: the drill lets a pod sit up to its alignment slack ({@code PodDrill.ALIGNED}, 1e-6) off a block boundary. A 2-wide Mole has
     * no middle cell, so a cube centred on the box's middle rounded to one side or the other with that slack, and dynamite cleared a
     * pocket beside the pod on one use and missed it on the next. The cube is placed from the footprint, so a Mole nudged either way
     * clears the same cells.
     */
    @GameTest
    public void moleDynamiteIgnoresTheAlignmentSlack(GameTestHelper helper) {
        AbsoluteWrites.restoreOnFinish(helper);
        withStation(helper, station -> {
            ServerLevel level = helper.getLevel();
            PodEntity pod = station.pod();
            // The low corner of the Mole's 2 x 2 footprint; its box's middle is on the corner cell's +x/+z edges.
            BlockPos corner = helper.absolutePos(new BlockPos(0, 12, 8));
            double nudge = 5e-7;
            List<List<BlockPos>> cleared = new ArrayList<>();
            for (double side : new double[] {-nudge, nudge}) {
                fillArena(helper, corner);
                pod.setPos(corner.getX() + 1 + side, corner.getY(), corner.getZ() + 1 + side);
                board(helper, station);
                try {
                    expect(
                            helper,
                            useFromHotbar(station, Consumable.DYNAMITE).consumesAction(),
                            "dynamite should work with the Mole %s off the boundary",
                            side);
                } finally {
                    station.pilot().player().stopRiding();
                }
                List<BlockPos> air = new ArrayList<>();
                for (BlockPos pos : BlockPos.betweenClosed(
                        corner.offset(-ARENA, -ARENA, -ARENA), corner.offset(ARENA, ARENA, ARENA))) {
                    if (level.getBlockState(pos).isAir()) {
                        air.add(pos.immutable().subtract(corner));
                    }
                }
                cleared.add(air);
            }
            expect(
                    helper,
                    cleared.get(0).equals(cleared.get(1)),
                    "a Mole nudged %s either side of the boundary cleared %s on the low side, %s on the high side",
                    nudge,
                    cleared.get(0),
                    cleared.get(1));
            helper.succeed();
        });
    }

    @GameTest
    public void explosivesNeedAPilot(GameTestHelper helper) {
        withStation(helper, station -> {
            ServerLevel level = helper.getLevel();
            BlockPos middle = BlockPos.containing(station.pod().getBoundingBox().getCenter());
            BlockPos neighbour = middle.above(2);
            level.setBlock(neighbour, Blocks.STONE.defaultBlockState(), 3);
            if (useFromHotbar(station, Consumable.DYNAMITE).consumesAction()) {
                throw helper.assertionException("dynamite should not work for a player on foot");
            }
            if (!level.getBlockState(neighbour).is(Blocks.STONE)) {
                throw helper.assertionException("dynamite from a player on foot cleared a block");
            }
            expectSpent(helper, station.pilot().player(), Consumable.DYNAMITE, 1, "an unpiloted use keeps the item");
            // room-carver: removes a block this test placed itself in the overworld test structure, not layer rock
            level.setBlock(neighbour, Blocks.AIR.defaultBlockState(), 3);
            helper.succeed();
        });
    }

    /** Where the teleporters land: the colony's Continuity Office, or the world spawn when there is no colony. */
    private static Vec3 spawn(MinecraftServer server) {
        BlockPos at = Colony.respawnPoint(server)
                .map(GlobalPos::pos)
                .orElseGet(() -> server.overworld().getRespawnData().pos());
        return Vec3.atBottomCenterOf(at);
    }

    /** The Mole has one seat and no other chassis exists, so a test that wants a second rider gives this pod a second seat. */
    private static void addSeat(GameTestHelper helper, PodEntity pod) {
        try {
            Field chassis = PodEntity.class.getDeclaredField("chassis");
            chassis.setAccessible(true);
            chassis.set(
                    pod, new Chassis("mole", 2, Chassis.MOLE.tierCap(), Chassis.MOLE.width(), Chassis.MOLE.height()));
        } catch (ReflectiveOperationException failure) {
            throw helper.assertionException("could not add a seat: %s", failure);
        }
    }

    private static void teleportFromLayerOne(
            GameTestHelper helper, Consumable teleporter, double x, double z, double scatter, boolean withPassenger) {
        ServerLevel one = TestLayers.level(helper.getLevel().getServer(), 1);
        MinecraftServer server = helper.getLevel().getServer();
        // Riders wait at the join point, inside the colony's foundation, while the far chunk loads. Creative takes no
        // damage; an unloaded mock would be immune only for vanilla's first 60 ticks.
        MockPlayer pilot = MockPlayers.join(helper, "Teleportee");
        Charters.found(
                        server,
                        pilot.player().getUUID(),
                        "Tele " + UUID.randomUUID().toString().substring(0, 8))
                .ifPresent(refusal -> {
                    throw helper.assertionException("founding the charter: %s", refusal);
                });
        Charter charter =
                Charters.charterOfOrThrow(server, pilot.player().getUUID()).orElseThrow();
        MockPlayer passenger = MockPlayers.join(helper, "Stowaway");
        BlockPos at = BlockPos.containing(x, TestLayers.worldY(1, 40), z);
        boolean[] used = {false};
        FarChunks.awaitEntityTicking(helper, one, at, () -> {
            // Only now: layer 1 is solid rock, and a rider put there while the chunk loads suffocates on a slow runner.
            pilot.teleportTo(one, TestLayers.vec(1, x, 40, z), 0, 0);
            passenger.teleportTo(one, TestLayers.vec(1, x, 40, z), 0, 0);
            pilot.player().setGameMode(GameType.SURVIVAL);
            PodEntity pod = TestEntities.create(PodRegistry.POD, one);
            pod.setPos(x, TestLayers.worldY(1, 40), z);
            one.addFreshEntity(pod);
            PodComponents.register(pod, charter.id());
            pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM));
            pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM));
            if (!pilot.player().startRiding(pod, true, false)) {
                throw helper.assertionException("the pilot could not board the pod");
            }
            if (withPassenger) {
                addSeat(helper, pod);
            }
            if (withPassenger && !passenger.player().startRiding(pod, true, false)) {
                throw helper.assertionException("the second rider could not board the pod");
            }
            ServerPlayer player = pilot.player();
            player.getInventory()
                    .setItem(player.getInventory().getSelectedSlot(), new ItemStack(RepairRegistry.item(teleporter)));
            // The play log sees the dive under way, and then that the teleporter took it (#2317).
            PlayLog.poll(server);
            player.gameMode.useItem(
                    player, player.level(), player.getItemInHand(InteractionHand.MAIN_HAND), InteractionHand.MAIN_HAND);
            if (PlayLogRecords.of(server, "dives", player).stream()
                    .noneMatch(dive -> dive.getBooleanOr("teleported", false))) {
                throw helper.assertionException("the play log should mark the dive as teleported");
            }
            used[0] = true;
        });
        helper.succeedWhen(() -> {
            if (!used[0]) {
                throw helper.assertionException("waiting for the chunk");
            }
            ServerPlayer player = pilot.player();
            if (!player.level().dimension().equals(server.overworld().dimension())) {
                throw helper.assertionException(
                        "the pilot is in %s, not at the colony's dimension",
                        player.level().dimension());
            }
            if (!(TestEntities.vehicle(player) instanceof PodEntity arrived)) {
                throw helper.assertionException(
                        "the pilot should still be riding the pod, rides %s", String.valueOf(player.getVehicle()));
            }
            if (arrived.level() != player.level()) {
                throw helper.assertionException(
                        "the pod is in %s, the pilot in %s",
                        arrived.level().dimension(), player.level().dimension());
            }
            if (withPassenger) {
                // The arrived pod is a new entity built from the Mole's one seat, so the extra rider stands beside it:
                // carried, not left behind.
                ServerPlayer second = passenger.player();
                if (second.level() != arrived.level() || second.position().distanceTo(arrived.position()) > 3.0) {
                    throw helper.assertionException(
                            "the second rider should arrive beside the pod in %s, is at %s in %s",
                            arrived.level().dimension(),
                            second.position(),
                            second.level().dimension());
                }
            }
            Vec3 target = spawn(server);
            double away = Math.hypot(arrived.getX() - target.x, arrived.getZ() - target.z);
            if (away > scatter + 1.0) {
                throw helper.assertionException(
                        "the pod landed %.1f blocks from the destination, allowed %.1f", away, scatter + 1.0);
            }
            if (scatter == 0.0 && away > 1.0) {
                throw helper.assertionException(
                        "the transmitter should land on the destination, landed %.1f away", away);
            }
            if (!arrived.cargo().entries().isEmpty()) {
                throw helper.assertionException(
                        "nothing mined teleports: the bay holds %d",
                        arrived.cargo().entries().size());
            }
            int spilled = 0;
            for (ItemEntity drop : one.getEntitiesOfClass(ItemEntity.class, new AABB(at).inflate(6))) {
                if (OreRegistry.typeOf(drop.getItem()).equals(Optional.of(OreType.IRONIUM))) {
                    spilled += drop.getItem().getCount();
                }
            }
            if (spilled != 2) {
                throw helper.assertionException(
                        "the cargo should spill at the departure point: %d ironium there, expected 2", spilled);
            }
            if (PodComponents.registration(arrived)
                    .map(registration -> !registration.owner().equals(charter.id()))
                    .orElse(true)) {
                throw helper.assertionException("the pod lost its owner in the teleport");
            }
        });
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void theMatterTransmitterTakesThePodAndPilotAcrossDimensionsAndSpillsTheCargo(GameTestHelper helper) {
        teleportFromLayerOne(helper, Consumable.MATTER_TRANSMITTER, 27400.5, 27400.5, 0.0, false);
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void theMatterTransmitterTakesASecondPassengerToo(GameTestHelper helper) {
        teleportFromLayerOne(helper, Consumable.MATTER_TRANSMITTER, 27600.5, 27600.5, 0.0, true);
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void theQuantumTeleporterLandsWithinItsScatter(GameTestHelper helper) {
        teleportFromLayerOne(
                helper, Consumable.QUANTUM_TELEPORTER, 27500.5, 27500.5, RepairTuning.DEFAULT.quantumScatter(), false);
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void theQuantumTeleporterTakesASecondPassengerToo(GameTestHelper helper) {
        teleportFromLayerOne(
                helper, Consumable.QUANTUM_TELEPORTER, 27700.5, 27700.5, RepairTuning.DEFAULT.quantumScatter(), true);
    }

    @GameTest
    public void aTeleportSpillsTheWholeHoldAndKeepsTheFuelSlot(GameTestHelper helper) {
        withStation(helper, station -> {
            PodEntity pod = station.pod();
            pod.setFuel(PodTuning.DEFAULT.shell().fullFuel());
            pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM));
            pod.cargo().setAt(pod, HoldReason.BY_HAND, 1, new ItemStack(Items.COBBLESTONE, 20));
            PodFuelSlot.container(pod).setItem(0, new ItemStack(Items.COAL, 3));
            // #1878: the strongbox weighs as cargo, so it spills with the hold.
            pod.setAttached(
                    PodStrongbox.STATE, Versioned.of(PodStrongbox.EMPTY.with(3, new ItemStack(Items.EMERALD, 4))));
            Vec3 departure = pod.position();
            board(helper, station);
            if (!useFromHotbar(station, Consumable.MATTER_TRANSMITTER).consumesAction()) {
                throw helper.assertionException("the transmitter should work");
            }
            int cobblestone = 0;
            int ironium = 0;
            int emeralds = 0;
            for (ItemEntity drop :
                    helper.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(departure, departure).inflate(3))) {
                if (drop.getItem().is(Items.COBBLESTONE)) {
                    cobblestone += drop.getItem().getCount();
                    drop.discard();
                } else if (OreRegistry.typeOf(drop.getItem()).equals(Optional.of(OreType.IRONIUM))) {
                    ironium += drop.getItem().getCount();
                    drop.discard();
                } else if (drop.getItem().is(Items.EMERALD)) {
                    emeralds += drop.getItem().getCount();
                    drop.discard();
                }
            }
            if (emeralds != 4 || PodStrongbox.readable(pod).orElseThrow().holdsAnything()) {
                throw helper.assertionException("the strongbox's 4 emeralds should spill, %s did", emeralds);
            }
            if (pod.cargo().occupied() != 0 || cobblestone != 20 || ironium != 1) {
                throw helper.assertionException(
                        "nothing in the hold teleports: %s slots still held, %s cobblestone and %s ironium spilled",
                        pod.cargo().occupied(), cobblestone, ironium);
            }
            if (PodFuelSlot.container(pod).getItem(0).getCount() != 3) {
                throw helper.assertionException(
                        "the fuel slot is fuel, not cargo, and stays: it holds %s",
                        PodFuelSlot.container(pod).getItem(0));
            }
            helper.succeed();
        });
    }

    /** #1878: a pod whose strongbox cannot be read refuses a teleport (what it holds weighs as cargo) and stays put. */
    @GameTest
    public void aTeleportIsRefusedWhileTheStrongboxCannotBeRead(GameTestHelper helper) {
        withStation(helper, station -> {
            PodEntity pod = station.pod();
            UnreadableChecks.makeUnreadable(pod, PodStrongbox.STATE);
            Vec3 departure = pod.position();
            board(helper, station);
            if (useFromHotbar(station, Consumable.MATTER_TRANSMITTER).consumesAction()
                    || pod.position().distanceTo(departure) > 0.5) {
                throw helper.assertionException("a pod with an unreadable strongbox teleported");
            }
            helper.runAfterDelay(4, () -> {
                boolean told = station.pilot().actionBarMessages().stream()
                        .anyMatch(message -> message.getContents() instanceof TranslatableContents contents
                                && contents.getKey().equals("message.deepcharter.repair.strongbox_unreadable"));
                if (!told) {
                    throw helper.assertionException(
                            "the pilot was not told the strongbox cannot be read: %s",
                            station.pilot().actionBarMessages());
                }
                helper.succeed();
            });
        });
    }

    @GameTest
    public void thePilotStaysSeatedAcrossATeleportWithinOneDimension(GameTestHelper helper) {
        // The Mole has one seat and a seat is the only way onto a pod, so the pilot is the one passenger there can be.
        withStation(helper, station -> {
            PodEntity pod = station.pod();
            board(helper, station);
            Vec3 before = pod.position();
            if (!useFromHotbar(station, Consumable.MATTER_TRANSMITTER).consumesAction()) {
                throw helper.assertionException("the transmitter should work");
            }
            MinecraftServer server = helper.getLevel().getServer();
            if (pod.position().distanceTo(before) < 100 || Math.abs(pod.getX() - spawn(server).x) > 1.0) {
                throw helper.assertionException("the pod should be at the spawn, is at %s", pod.position());
            }
            if (TestEntities.vehicle(station.pilot().player()) != pod) {
                throw helper.assertionException(
                        "the pilot should still ride the pod, rides %s",
                        String.valueOf(station.pilot().player().getVehicle()));
            }
            if (station.pilot().player().position().distanceTo(pod.position()) > 3.0) {
                throw helper.assertionException(
                        "the pilot is at %s, the pod at %s",
                        station.pilot().player().position(), pod.position());
            }
            helper.succeed();
        });
    }

    @GameTest
    public void aTeleportGoesToTheColonyEvenWhenTheWorldSpawnMovedAway(GameTestHelper helper) {
        withStation(helper, station -> {
            MinecraftServer server = helper.getLevel().getServer();
            ServerLevel overworld = server.overworld();
            BlockPos office = Colony.respawnPoint(server).orElseThrow().pos();
            LevelData.RespawnData original = overworld.getRespawnData();
            overworld.setRespawnData(LevelData.RespawnData.of(
                    Level.OVERWORLD, new BlockPos(office.getX() + 5000, 64, office.getZ()), 0f, 0f));
            try {
                board(helper, station);
                if (!useFromHotbar(station, Consumable.MATTER_TRANSMITTER).consumesAction()) {
                    throw helper.assertionException("the transmitter should work");
                }
            } finally {
                overworld.setRespawnData(original);
            }
            Vec3 pod = station.pod().position();
            if (station.pod().level() != overworld
                    || Math.hypot(pod.x - (office.getX() + 0.5), pod.z - (office.getZ() + 0.5)) > 1.0) {
                throw helper.assertionException(
                        "the pod should be at the Continuity Office %s, is at %s in %s",
                        office, pod, station.pod().level().dimension());
            }
            helper.succeed();
        });
    }

    @GameTest(environment = CampaignEnvironments.SYNC_CHUNK_LOAD)
    public void aTeleportToAnUnloadedChunkLoadsItAndArrives(GameTestHelper helper) {
        withStation(helper, station -> {
            ServerLevel overworld = helper.getLevel().getServer().overworld();
            int x = 9000;
            if (overworld.hasChunk(x >> 4, 0)) {
                throw helper.assertionException("chunk %d should not be loaded before the test", x >> 4);
            }
            withSpawnColumn(helper, x, false, ground -> {
                board(helper, station);
                if (!useFromHotbar(station, Consumable.MATTER_TRANSMITTER).consumesAction()) {
                    throw helper.assertionException("the transmitter should work into an unloaded chunk");
                }
                if (Math.abs(station.pod().getX() - (x + 0.5)) > 1.0
                        || station.pod().level() != overworld) {
                    throw helper.assertionException(
                            "the pod should be at x=%d, is at %s",
                            x, station.pod().position());
                }
                if (station.pilot().player().getVehicle() != station.pod()) {
                    throw helper.assertionException("the pilot should still ride the pod");
                }
                // The chunk is loaded now: the pod must stand on its ground, not at the bottom of the world an unloaded
                // chunk reports.
                int surface = overworld
                        .getHeightmapPos(
                                Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, TestLayers.pos(TestLayers.SURFACE, x, 64, 0))
                        .getY();
                if (surface <= TestLayers.band(overworld, TestLayers.SURFACE).minY()
                        || Math.abs(station.pod().getY() - surface) > 0.01) {
                    throw helper.assertionException(
                            "the pod should stand at y=%d, is at y=%s",
                            surface, station.pod().getY());
                }
            });
            helper.succeed();
        });
    }

    /**
     * Runs {@code body} with the colony unbuilt and the world spawn (where the teleporters then land) moved to column {@code x}, 0
     * and its blocks changed, and puts all three back after. The body gets the first free block above the ground there and must
     * not await.
     */
    private static void withSpawnColumn(
            GameTestHelper helper, int x, boolean load, Consumer<BlockPos> body, BlockPos... touched) {
        ServerLevel overworld = helper.getLevel().getServer().overworld();
        WorldData.with(overworld.getServer(), ColonySite.TYPE, new ColonySite(), () -> {
            LevelData.RespawnData original = overworld.getRespawnData();
            Map<BlockPos, BlockState> saved = new HashMap<>();
            try {
                overworld.setRespawnData(LevelData.RespawnData.of(
                        Level.OVERWORLD, TestLayers.pos(TestLayers.SURFACE, x, 64, 0), 0f, 0f));
                if (load) {
                    // sync-load: the body runs in the same tick as the swap of the colony record, so the chunk must be
                    // loaded inside it
                    overworld.getChunk(x >> 4, 0);
                }
                BlockPos ground = overworld.getHeightmapPos(
                        Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, TestLayers.pos(TestLayers.SURFACE, x, 64, 0));
                for (BlockPos offset : touched) {
                    BlockPos at = ground.offset(offset);
                    saved.put(at, overworld.getBlockState(at));
                }
                body.accept(ground);
            } finally {
                saved.forEach((at, state) -> overworld.setBlock(at, state, 3));
                overworld.setRespawnData(original);
            }
        });
    }

    private static int ironiumBeside(ServerLevel level, Vec3 at) {
        return level.getEntitiesOfClass(
                        ItemEntity.class,
                        new AABB(at, at).inflate(2),
                        drop -> drop.getItem().is(OreRegistry.item(OreType.IRONIUM)))
                .size();
    }

    private static void expectTeleportRefused(
            GameTestHelper helper, Station station, Consumable teleporter, String why) {
        PodEntity pod = station.pod();
        Vec3 before = pod.position();
        ServerLevel level = (ServerLevel) pod.level();
        int cargo = pod.cargo().entries().size();
        // A spill lands beside the pod and is ironium, the ore the tests load it with; items that lie there already are
        // not this teleport's.
        int ironiumBefore = ironiumBeside(level, before);
        board(helper, station);
        if (useFromHotbar(station, teleporter).consumesAction()) {
            throw helper.assertionException(
                    "%s: the teleporter should have been refused; pod at %s, spawn %s, level %s",
                    why,
                    pod.position(),
                    spawn(helper.getLevel().getServer()),
                    pod.level().dimension());
        }
        if (!pod.position().equals(before) || pod.level() != level) {
            throw helper.assertionException("%s: the pod moved from %s to %s", why, before, pod.position());
        }
        if (pod.cargo().entries().size() != cargo) {
            throw helper.assertionException(
                    "%s: the bay held %d ore and now holds %d",
                    why, cargo, pod.cargo().entries().size());
        }
        if (ironiumBeside(level, before) > ironiumBefore) {
            throw helper.assertionException("%s: cargo was spilled by a refused teleport", why);
        }
        if (station.pilot().player().getVehicle() != pod) {
            throw helper.assertionException("%s: the pilot left the pod", why);
        }
        expectSpent(helper, station.pilot().player(), teleporter, 1, why + ": the item is kept");
    }

    @GameTest(environment = CampaignEnvironments.SYNC_CHUNK_LOAD)
    public void aTeleportOntoLavaIsRefusedAndNothingChanges(GameTestHelper helper) {
        withStation(helper, station -> {
            station.pod().cargo().tryAdd(station.pod(), HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM));
            withSpawnColumn(
                    helper,
                    6000,
                    true,
                    ground -> {
                        helper.getLevel().getServer().overworld().setBlock(ground, Blocks.LAVA.defaultBlockState(), 3);
                        expectTeleportRefused(helper, station, Consumable.MATTER_TRANSMITTER, "lava at the landing");
                    },
                    BlockPos.ZERO);
            helper.succeed();
        });
    }

    @GameTest(environment = CampaignEnvironments.SYNC_CHUNK_LOAD)
    public void aTeleportIntoAWallIsRefusedAndNothingChanges(GameTestHelper helper) {
        withStation(helper, station -> {
            station.pod().cargo().tryAdd(station.pod(), HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM));
            BlockPos[] pillar = {
                BlockPos.ZERO.east(),
                BlockPos.ZERO.east().above(),
                BlockPos.ZERO.east().above(2),
                BlockPos.ZERO.east().above(3)
            };
            withSpawnColumn(
                    helper,
                    6100,
                    true,
                    ground -> {
                        for (BlockPos offset : pillar) {
                            helper.getLevel()
                                    .getServer()
                                    .overworld()
                                    .setBlock(ground.offset(offset), Blocks.STONE.defaultBlockState(), 3);
                        }
                        expectTeleportRefused(helper, station, Consumable.MATTER_TRANSMITTER, "a wall at the landing");
                    },
                    pillar);
            helper.succeed();
        });
    }

    @GameTest(environment = CampaignEnvironments.SYNC_CHUNK_LOAD)
    public void theQuantumTeleporterTriesOtherSpotsBeforeRefusing(GameTestHelper helper) {
        withStation(helper, station -> {
            // The exact column is lava, but the quantum scatter has other spots to try.
            withSpawnColumn(
                    helper,
                    6200,
                    true,
                    ground -> {
                        helper.getLevel().getServer().overworld().setBlock(ground, Blocks.LAVA.defaultBlockState(), 3);
                        board(helper, station);
                        boolean worked = false;
                        for (int attempt = 0; attempt < 10 && !worked; attempt++) {
                            worked = useFromHotbar(station, Consumable.QUANTUM_TELEPORTER)
                                    .consumesAction();
                        }
                        if (!worked) {
                            throw helper.assertionException("the quantum teleporter should find a spot off the lava");
                        }
                        if (station.pod().position().distanceTo(Vec3.atBottomCenterOf(ground)) < 0.5) {
                            throw helper.assertionException("the pod landed on the lava column");
                        }
                    },
                    BlockPos.ZERO);
            helper.succeed();
        });
    }

    @GameTest
    public void aTeleportWithUnreadableCargoIsRefusedAndNothingChanges(GameTestHelper helper) {
        withStation(helper, station -> {
            PodEntity pod = station.pod();
            ServerLevel level = helper.getLevel();
            pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM));
            TagValueOutput output =
                    TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
            pod.saveWithoutId(output);
            CompoundTag tag = output.buildResult();
            tag.putInt("cargo_version", 99);
            pod.cargo().load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), tag), pod);
            if (pod.cargo().isReadable()) {
                throw helper.assertionException("the cargo should be unreadable now");
            }
            Vec3 before = pod.position();
            board(helper, station);
            if (useFromHotbar(station, Consumable.MATTER_TRANSMITTER).consumesAction()) {
                throw helper.assertionException("a pod with unreadable cargo must not teleport");
            }
            if (!pod.position().equals(before) || pod.cargo().isReadable()) {
                throw helper.assertionException("the pod and its kept cargo must stay as they were");
            }
            expectSpent(helper, station.pilot().player(), Consumable.MATTER_TRANSMITTER, 1, "the item is kept");
            helper.succeed();
        });
    }

    /** Puts a damaged pod that {@code setUp} registers beside the station, has the station's pilot repair, and says whether it was repaired. */
    private static boolean repairsPodOf(GameTestHelper helper, Station station, Consumer<PodEntity> setUp) {
        return repairsPodOf(helper, station, station.pilot(), setUp);
    }

    /** {@link #repairsPodOf(GameTestHelper, Station, Consumer)} with {@code actor} pressing the button. */
    private static boolean repairsPodOf(
            GameTestHelper helper, Station station, MockPlayer actor, Consumer<PodEntity> setUp) {
        station.pod().discard();
        PodEntity other = helper.spawn(PodRegistry.POD, new Vec3(3.5, 1, 0.5));
        other.setHull(other.maxHull() - 20f);
        setUp.accept(other);
        Optional<TerminalRefusal> refusal = Terminals.act(actor.player(), station.pos(), RepairStation.REPAIR, hp(5));
        boolean repaired = refusal.isEmpty() && other.hull() == other.maxHull() - 15f;
        if (refusal.isPresent() && other.hull() != other.maxHull() - 20f) {
            throw helper.assertionException("a refused repair changed the hull to %s", other.hull());
        }
        other.discard();
        return repaired;
    }

    @GameTest
    public void repairFollowsPodComponentsMayAccess(GameTestHelper helper) {
        withStation(helper, station -> {
            MinecraftServer server = helper.getLevel().getServer();
            fund(helper, station, 100_000);
            if (!repairsPodOf(helper, station, pod -> {})) {
                throw helper.assertionException("an unregistered pod is anyone's, so it should be repaired");
            }
            if (!repairsPodOf(helper, station, pod -> PodComponents.register(pod, CharterId.random()))) {
                throw helper.assertionException(
                        "a pod whose owner charter is gone is anyone's, so it should be repaired");
            }
            MockPlayer lone = MockPlayers.join(helper, "Dormant Director");
            Charters.found(
                            server,
                            lone.player().getUUID(),
                            "Dormant " + UUID.randomUUID().toString().substring(0, 8))
                    .ifPresent(refusal -> {
                        throw helper.assertionException("founding the dormant charter: %s", refusal);
                    });
            CharterId dormant = Charters.charterOfOrThrow(server, lone.player().getUUID())
                    .orElseThrow()
                    .id();
            Charters.leave(server, lone.player().getUUID()).ifPresent(refusal -> {
                throw helper.assertionException("leaving: %s", refusal);
            });
            if (!Charters.findOrThrow(server, dormant).orElseThrow().dormant()) {
                throw helper.assertionException("the charter should be dormant now");
            }
            if (!repairsPodOf(helper, station, pod -> PodComponents.register(pod, dormant))) {
                throw helper.assertionException("a pod of a dormant charter is anyone's, so it should be repaired");
            }
            if (!repairsPodOf(
                    helper,
                    station,
                    pod -> PodComponents.register(pod, station.charter().id()))) {
                throw helper.assertionException("the player's own charter's pod should be repaired");
            }
            if (repairsPodOf(
                    helper,
                    station,
                    pod -> pod.setAttached(
                            PodComponents.STATE, new Versioned.Unreadable<PodComponents.State>(new CompoundTag())))) {
                throw helper.assertionException("a pod whose owner cannot be read must be refused");
            }

            MockPlayer member = MockPlayers.join(helper, "Crew Member");
            member.player().setGameMode(GameType.SURVIVAL);
            member.teleportTo(helper.getLevel(), station.pilot().player().position(), 0, 0);
            Charters.apply(server, member.player().getUUID(), station.charter().id())
                    .ifPresent(refusal -> {
                        throw helper.assertionException("applying to the charter: %s", refusal);
                    });
            Charters.approve(
                            server,
                            station.pilot().player().getUUID(),
                            member.player().getUUID())
                    .ifPresent(refusal -> {
                        throw helper.assertionException("approving the member: %s", refusal);
                    });
            if (!repairsPodOf(
                    helper,
                    station,
                    member,
                    pod -> PodComponents.register(pod, station.charter().id()))) {
                throw helper.assertionException("a charter member may repair the charter's pod");
            }

            MockPlayer outsider = MockPlayers.join(helper, "Outsider");
            outsider.player().setGameMode(GameType.SURVIVAL);
            outsider.teleportTo(helper.getLevel(), station.pilot().player().position(), 0, 0);
            Charters.found(
                            server,
                            outsider.player().getUUID(),
                            "Outsiders " + UUID.randomUUID().toString().substring(0, 8))
                    .ifPresent(refusal -> {
                        throw helper.assertionException("founding the outsiders' charter: %s", refusal);
                    });
            TestMoney.deposit(
                    server,
                    Charters.charterOfOrThrow(server, outsider.player().getUUID())
                            .orElseThrow()
                            .id(),
                    1_000);
            if (repairsPodOf(
                    helper,
                    station,
                    outsider,
                    pod -> PodComponents.register(pod, station.charter().id()))) {
                throw helper.assertionException("a player of another charter must not repair this charter's pod");
            }

            MockPlayer drifter = MockPlayers.join(helper, "Drifter");
            drifter.player().setGameMode(GameType.SURVIVAL);
            drifter.teleportTo(helper.getLevel(), station.pilot().player().position(), 0, 0);
            if (repairsPodOf(
                    helper,
                    station,
                    drifter,
                    pod -> PodComponents.register(pod, station.charter().id()))) {
                throw helper.assertionException("a player with no charter must not repair a charter's pod");
            }
            helper.succeed();
        });
    }

    @GameTest
    public void aPartOfAHullPointIsChargedRoundedUp(GameTestHelper helper) {
        withStation(helper, station -> {
            PodEntity pod = station.pod();
            fund(helper, station, 1_000);
            pod.setHull(pod.maxHull() - 2.5f);
            expectDone(
                    helper,
                    Terminals.act(
                            station.pilot().player(), station.pos(), RepairStation.REPAIR_TOTAL, new CompoundTag()),
                    "repairing two and a half points");
            expectHull(helper, pod, pod.maxHull(), "after two and a half points");
            expectAccount(helper, station, 1_000 - 3, "2.5 dollars are charged as 3");
            helper.succeed();
        });
    }

    @GameTest
    public void floatNoiseInTheHullDoesNotAddADollar(GameTestHelper helper) {
        withStation(helper, station -> {
            PodEntity pod = station.pod();
            fund(helper, station, 1_000);
            pod.setHull(pod.maxHull() - 3.00001f);
            expectDone(
                    helper,
                    Terminals.act(
                            station.pilot().player(), station.pos(), RepairStation.REPAIR_TOTAL, new CompoundTag()),
                    "repairing 3 points");
            expectAccount(helper, station, 1_000 - 3 * PER_HP, "3 points cost $3 whatever the float noise");
            helper.succeed();
        });
    }

    @GameTest
    public void consumableIdsAreTheOriginalsAndAreRegistered(GameTestHelper helper) {
        for (Consumable consumable : Consumable.values()) {
            Identifier id = consumable.itemId();
            if (!id.getNamespace().equals("deepcharter")) {
                throw helper.assertionException("%s is not in our namespace", id);
            }
            if (!BuiltInRegistries.ITEM.getValue(id).equals(RepairRegistry.item(consumable))) {
                throw helper.assertionException("%s is not the registered item", id);
            }
            if (Component.translatable(RepairRegistry.item(consumable).getDescriptionId())
                    .getString()
                    .equals(RepairRegistry.item(consumable).getDescriptionId())) {
                throw helper.assertionException("%s has no name in the lang file", id);
            }
        }
        helper.succeed();
    }
}
