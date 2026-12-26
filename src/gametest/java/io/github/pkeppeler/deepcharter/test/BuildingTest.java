package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterData;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.BuildingPower;
import io.github.pkeppeler.deepcharter.colony.Buildings;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyKit;
import io.github.pkeppeler.deepcharter.colony.ColonyLayout;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.colony.FuseFinds;
import io.github.pkeppeler.deepcharter.colony.FuseSale;
import io.github.pkeppeler.deepcharter.colony.TownFuse;
import io.github.pkeppeler.deepcharter.colony.TownLights;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.market.OreProcessor;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.repair.RepairStation;
import io.github.pkeppeler.deepcharter.terminal.TerminalAction;
import io.github.pkeppeler.deepcharter.terminal.TerminalBlock;
import io.github.pkeppeler.deepcharter.terminal.TerminalRefusal;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.test.support.ColonyChunks;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.SharedEnvironments;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.texture.TextureProperties;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.locale.Language;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Server GameTests for #2205 (ADR 0210): the buildings that stay shut until their own fuse is in, the fuse the upgrade
 * terminal sells, what moved to the Company Store and what an already lit world keeps.
 */
public class BuildingTest {
    private static final BlockPos TERMINAL = new BlockPos(2, 1, 2);

    @GameTest
    public void anOldLitWorldKeepsTheStoreOpenAndADarkOneShutsIt(GameTestHelper helper) {
        BuildingPower lit = new BuildingPower();
        lit.meet(true);
        expect(helper, lit.awake(Building.PAY_OFFICE), "a town lit before the Store had a door keeps it open");
        expect(helper, lit.since(Building.PAY_OFFICE).isEmpty(), "and lit at once");
        BuildingPower dark = new BuildingPower();
        dark.meet(false);
        expect(helper, !dark.awake(Building.PAY_OFFICE), "a dark town starts with the Store shut");
        // The gate fuse going in later does not open it: the world has heard of the building.
        dark.meet(true);
        expect(helper, !dark.awake(Building.PAY_OFFICE), "a building is judged once for a world");
        expect(helper, dark.wake(Building.PAY_OFFICE, 40), "its fuse wakes it");
        expect(helper, !dark.wake(Building.PAY_OFFICE, 80), "once per world");
        expect(helper, dark.since(Building.PAY_OFFICE).equals(Optional.of(40L)), "from when the first fuse went in");
        helper.succeed();
    }

    @GameTest
    public void theBuildingsKeepAcrossASaveAndAnotherVersionIsKept(GameTestHelper helper) {
        BuildingPower power = new BuildingPower();
        power.meet(false);
        power.wake(Building.PAY_OFFICE, 12);
        Tag saved = BuildingPower.CODEC.encodeStart(NbtOps.INSTANCE, power).getOrThrow();
        BuildingPower loaded = BuildingPower.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();
        expect(helper, loaded.since(Building.PAY_OFFICE).equals(Optional.of(12L)), "the wake is saved, got %s", saved);
        CompoundTag other = new CompoundTag();
        other.putInt("version", BuildingPower.VERSION + 1);
        BuildingPower unreadable =
                BuildingPower.CODEC.parse(NbtOps.INSTANCE, other).getOrThrow();
        expect(helper, !unreadable.isReadable(), "another version is unreadable");
        expect(
                helper,
                BuildingPower.CODEC
                        .encodeStart(NbtOps.INSTANCE, unreadable)
                        .getOrThrow()
                        .equals(other),
                "and written back unchanged");
        helper.succeed();
    }

    /** The server start meets the buildings, after the town's power has loaded. */
    @GameTest
    public void theServerStartMeetsEveryBuilding(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        String saved = BuildingPower.CODEC
                .encodeStart(NbtOps.INSTANCE, BuildingPower.get(server))
                .getOrThrow()
                .toString();
        for (Building building : Building.values()) {
            expect(helper, saved.contains(building.id()), "%s was met at the start, got %s", building.id(), saved);
        }
        for (boolean litTown : List.of(true, false)) {
            WorldData.swap(server)
                    .with(TownPower.TYPE, litTown ? TownPowers.on() : new TownPower())
                    .with(BuildingPower.TYPE, new BuildingPower())
                    .run(() -> {
                        Buildings.meet(server);
                        expect(
                                helper,
                                Buildings.isAwake(server, Building.PAY_OFFICE) == litTown,
                                "a start in a %s town",
                                litTown ? "lit" : "dark");
                    });
        }
        helper.succeed();
    }

    /** A breaker or terminal whose cell a player built in stands on the nearest free cell, on its own side. */
    @GameTest
    public void aBuiltOverSiteTakesTheNearestFreeCell(GameTestHelper helper) {
        BlockPos door = new BlockPos(0, 70, 0);
        BlockPos wanted = new BlockPos(2, 70, -1);
        BlockPos beside = TownLights.siteCell(
                        wanted, door, Direction.NORTH, true, 4, pos -> false, pos -> !pos.equals(wanted))
                .orElseThrow();
        expect(
                helper,
                !beside.equals(wanted) && beside.distManhattan(wanted) == 1 && beside.getZ() < door.getZ(),
                "next to it and still outside, got %s",
                beside.toShortString());
        expect(
                helper,
                TownLights.siteCell(wanted, door, Direction.NORTH, true, 4, pos -> false, pos -> false)
                        .isEmpty(),
                "none when nothing is free");
        helper.succeed();
    }

    /** The door's three lines: a dark town, a player with the fuse, and one without. */
    @GameTest
    public void aShutDoorSaysWhatStandsInTheWay(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer caller = player(helper, helper.getLevel(), "Caller", helper.absolutePos(TERMINAL));
        WorldData.with(
                server,
                TownPower.TYPE,
                new TownPower(),
                () -> expectLine(helper, caller.player(), "message.deepcharter.power.town_dark"));
        // Its own fuse records: a test that ran before may have had the Pay Office's fuse turn up.
        WorldData.swap(server)
                .with(TownPower.TYPE, TownPowers.on())
                .with(FuseFinds.TYPE, new FuseFinds())
                .run(() -> {
                    expectLine(helper, caller.player(), Building.PAY_OFFICE.doorLineKey());
                    caller.player().getInventory().add(new ItemStack(Building.PAY_OFFICE.fuse()));
                    expectLine(helper, caller.player(), Building.PAY_OFFICE.carriedLineKey());
                });
        helper.succeed();
    }

    /** Once the dig has given its one fuse, the Hoist House's door names the terminal that sells one. */
    @GameTest
    public void theHoistHouseDoorNamesTheTerminalOnceItsFuseHasTurnedUp(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer caller = player(helper, helper.getLevel(), "Knocker", helper.absolutePos(TERMINAL));
        WorldData.swap(server)
                .with(TownPower.TYPE, TownPowers.on())
                .with(BuildingPower.TYPE, new BuildingPower())
                .with(FuseFinds.TYPE, new FuseFinds())
                .run(() -> {
                    Building house = Building.HOIST_HOUSE;
                    expectLine(helper, caller.player(), house, house.doorLineKey());
                    FuseFinds.crateOpened(caller.player(), 3, FuseFinds::where);
                    expectLine(helper, caller.player(), house, house.carriedLineKey());
                    caller.player().getInventory().clearContent();
                    expectLine(helper, caller.player(), house, house.soldLineKey());
                });
        helper.succeed();
    }

    private static void expectLine(GameTestHelper helper, ServerPlayer player, String key) {
        expectLine(helper, player, Building.PAY_OFFICE, key);
    }

    private static void expectLine(GameTestHelper helper, ServerPlayer player, Building building, String key) {
        Component line = Buildings.doorLine(player, building);
        expect(
                helper,
                line.getContents() instanceof TranslatableContents said
                        && said.getKey().equals(key),
                "the door should say %s, got %s",
                key,
                line);
    }

    /** The Pay Office's breaker, door and lights, in the colony the server built. */
    @GameTest(environment = SharedEnvironments.COLONY_POWER_CHUNK, maxTicks = FarChunks.AWAIT_BUDGET_TICKS)
    public void itsOwnFuseWakesThePayOfficeOnceForEveryCharter(GameTestHelper helper) {
        ServerLevel level = helper.getLevel().getServer().overworld();
        MinecraftServer server = level.getServer();
        ColonySite.Placed colony = Colony.placed(server)
                .orElseThrow(() -> failure(helper, "the colony was not built when the server started"));
        ColonyLayout.Site site = Objects.requireNonNull(
                ColonyLayout.read(server).power().orElseThrow().buildings().get("pay_office"), "no Pay Office site");
        BlockPos breaker = colony.center().offset(site.breaker());
        List<BlockPos> door = site.door().stream().map(colony.center()::offset).toList();
        BlockPos terminal = colony.center().offset(site.terminal().orElseThrow());
        ColonyChunks.whenTicking(helper, level, ColonyChunks.of(colony), () -> true, () -> {
            expect(helper, shut(level, door), "a new colony's Pay Office is shut");
            expect(helper, level.getBlockState(breaker).is(ColonyKit.BREAKER), "its breaker stands outside");
            expect(helper, level.getBlockState(terminal).is(TerminalTypes.COMPANY_STORE.block()), "the Store inside");
            MockPlayer first = player(helper, level, "Clerk", breaker.north(1));
            MockPlayer second = player(helper, level, "Rival", breaker.north(1));
            MockPlayer stray = player(helper, level, "Stray", breaker.north(1));
            hold(stray.player(), Building.PAY_OFFICE.fuse());
            WorldData.swap(server)
                    .with(TownPower.TYPE, new TownPower())
                    .with(BuildingPower.TYPE, new BuildingPower())
                    .run(() -> {
                        use(level, stray.player(), breaker);
                        expect(helper, !Buildings.isAwake(server, Building.PAY_OFFICE), "a dark town wakes nothing");
                        // The click above stops at the sign-on check, so ask for the wake itself too.
                        expect(helper, !Buildings.wake(stray.player(), Building.PAY_OFFICE), "nor by any other way");
                    });
            WorldData.swap(server)
                    .with(TownPower.TYPE, TownPowers.on())
                    .with(BuildingPower.TYPE, new BuildingPower())
                    .with(CharterData.TYPE, new CharterData())
                    .run(() -> {
                        use(level, stray.player(), breaker);
                        expect(helper, !Buildings.isAwake(server, Building.PAY_OFFICE), "no charter, no wake");
                        expect(helper, count(stray.player(), Building.PAY_OFFICE.fuse()) == 1, "and keeps the fuse");
                    });
            WorldData.swap(server)
                    .with(TownPower.TYPE, TownPowers.on())
                    .with(BuildingPower.TYPE, new BuildingPower())
                    .with(CharterData.TYPE, new CharterData())
                    .run(() -> {
                        charter(helper, first.player());
                        charter(helper, second.player());
                        expect(helper, !Terminals.canServe(server, TerminalTypes.COMPANY_STORE), "the Store is shut");

                        hold(first.player(), TownFuse.ITEM);
                        use(level, first.player(), breaker);
                        expect(helper, !Buildings.isAwake(server, Building.PAY_OFFICE), "the gate fuse does not fit");
                        // With the right fuse in the pack, a click with the wrong one in hand puts the right one in.
                        expect(helper, count(first.player(), TownFuse.ITEM) == 1, "and stays with the player");

                        first.player().getInventory().add(new ItemStack(Building.PAY_OFFICE.fuse()));
                        hold(second.player(), Building.PAY_OFFICE.fuse());
                        use(level, first.player(), breaker);
                        expect(helper, Buildings.isAwake(server, Building.PAY_OFFICE), "its own fuse wakes it");
                        expect(helper, count(first.player(), Building.PAY_OFFICE.fuse()) == 0, "the fuse is used up");
                        expect(helper, count(first.player(), TownFuse.ITEM) == 1, "the gate fuse stays in hand");
                        expect(helper, shut(level, door), "the shutter rolls up over ticks, it does not vanish");
                        TownLights.draw(server, TownPower.get(server), TownPowers.everyBuildingAwake());
                        expect(helper, !shut(level, door), "and is up once it has rolled");
                        expect(
                                helper,
                                level.getBlockState(breaker).getValue(TextureProperties.ACTIVE),
                                "the lever goes up");
                        expect(helper, Terminals.canServe(server, TerminalTypes.COMPANY_STORE), "the Store trades");

                        use(level, second.player(), breaker);
                        expect(
                                helper,
                                count(second.player(), Building.PAY_OFFICE.fuse()) == 1,
                                "a second copy is never used up");
                    });
            TownLights.draw(server, TownPower.get(server));
            expect(helper, shut(level, door), "drawn from the world's own state, it is shut again");

            // Someone a shutter shut in is let out by it.
            MockPlayer inside =
                    player(helper, level, "Locked In", door.getFirst().south(2));
            Direction facing = level.getBlockState(door.getFirst()).getValue(HorizontalDirectionalBlock.FACING);
            use(level, inside.player(), door.getFirst());
            expect(
                    helper,
                    inside.player().blockPosition().equals(door.getFirst().relative(facing)),
                    "they stand in front of the door, got %s",
                    inside.player().blockPosition().toShortString());
            helper.succeed();
        });
    }

    /** Its lights wait for its own fuse, not the town's. */
    @GameTest(environment = SharedEnvironments.COLONY_POWER_CHUNK, maxTicks = FarChunks.AWAIT_BUDGET_TICKS)
    public void thePayOfficeStaysDarkInALitTown(GameTestHelper helper) {
        ServerLevel level = helper.getLevel().getServer().overworld();
        MinecraftServer server = level.getServer();
        ColonySite.Placed colony = Colony.placed(server)
                .orElseThrow(() -> failure(helper, "the colony was not built when the server started"));
        ColonyLayout.Power power = ColonyLayout.read(server).power().orElseThrow();
        List<BlockPos> own = power.lights().stream()
                .filter(light -> light.building().equals(Optional.of(Building.PAY_OFFICE.id())))
                .map(light -> colony.center().offset(light.at()))
                .toList();
        ColonyChunks.whenTicking(helper, level, ColonyChunks.of(colony), () -> true, () -> {
            expect(helper, !own.isEmpty(), "the Pay Office has lamps of its own");
            BuildingPower woken = TownPowers.everyBuildingAwake();
            TownLights.draw(server, TownPowers.on(), new BuildingPower());
            long shutLit =
                    own.stream().filter(pos -> lit(level.getBlockState(pos))).count();
            TownLights.draw(server, TownPowers.on(), woken);
            long awakeLit =
                    own.stream().filter(pos -> lit(level.getBlockState(pos))).count();
            CompoundTag newer = new CompoundTag();
            newer.putInt("version", BuildingPower.VERSION + 1);
            BuildingPower unreadable =
                    BuildingPower.CODEC.parse(NbtOps.INSTANCE, newer).getOrThrow();
            TownLights.draw(server, TownPower.get(server));
            TownLights.draw(server, TownPowers.on(), unreadable);
            long townLit = power.lights().stream()
                    .filter(light -> light.building().isEmpty())
                    .filter(light -> lit(level.getBlockState(colony.center().offset(light.at()))))
                    .count();
            TownLights.draw(server, TownPower.get(server));
            expect(helper, townLit > 0, "unreadable buildings do not stop the town's lights");
            expect(helper, shutLit == 0, "a lit town leaves the shut Pay Office dark, %s lit", shutLit);
            expect(helper, awakeLit == own.size(), "its fuse lights all %s, %s lit", own.size(), awakeLit);
            helper.succeed();
        });
    }

    @GameTest
    public void theUpgradeTerminalSellsAFuseOnlyWhenItWouldDoSomething(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        BlockPos terminal = place(helper, TerminalTypes.UPGRADE_TERMINAL);
        MockPlayer buyer = player(helper, helper.getLevel(), "Fitter", terminal.south(2));
        WorldData.swap(server)
                .with(TownPower.TYPE, TownPowers.on())
                .with(BuildingPower.TYPE, new BuildingPower())
                .with(CharterData.TYPE, new CharterData())
                .run(() -> {
                    CharterId charter = charter(helper, buyer.player());
                    TestMoney.deposit(server, charter, 250);
                    // Past layer 1, so the Pay Office's fuse is for sale: until then the tow job is how it is come by.
                    int layerTwo = LayerChain.topDepth(helper.getLevel(), 2);
                    Charters.recordDeepestPoint(server, charter, layerTwo);
                    CompoundTag args = new CompoundTag();
                    args.putString(FuseSale.BUILDING_KEY, "pay_office");
                    act(buyer.player(), terminal, FuseSale.BUY, args);
                    expect(helper, count(buyer.player(), Building.PAY_OFFICE.fuse()) == 1, "it sells the fuse");
                    expect(helper, account(server, charter) == 150, "for $100, got %s", account(server, charter));
                    act(buyer.player(), terminal, FuseSale.BUY, args);
                    expect(helper, account(server, charter) == 150, "it does not sell a fuse the buyer carries");

                    // A full pack and an empty account are refused, and charge nothing.
                    buyer.player().getInventory().clearContent();
                    for (int slot = 0; slot < 36; slot++) {
                        buyer.player().getInventory().setItem(slot, new ItemStack(Items.STICK, 64));
                    }
                    act(buyer.player(), terminal, FuseSale.BUY, args);
                    expect(helper, account(server, charter) == 150, "no room, no charge");
                    buyer.player().getInventory().clearContent();
                    TestMoney.spend(server, charter, 60);
                    act(buyer.player(), terminal, FuseSale.BUY, args);
                    expect(helper, account(server, charter) == 90, "too little money, no charge");
                    expect(helper, count(buyer.player(), Building.PAY_OFFICE.fuse()) == 0, "and no fuse");
                    TestMoney.deposit(server, charter, 60);

                    // A fuse lost with a pack is bought again.
                    buyer.player().getInventory().clearContent();
                    act(buyer.player(), terminal, FuseSale.BUY, args);
                    expect(helper, count(buyer.player(), Building.PAY_OFFICE.fuse()) == 1, "a lost fuse is replaced");

                    buyer.player().getInventory().clearContent();
                    Buildings.wake(buyer.player(), Building.PAY_OFFICE);
                    act(buyer.player(), terminal, FuseSale.BUY, args);
                    expect(helper, account(server, charter) == 50, "no fuse for a building that has power");
                });
        // Waking it opened the real colony's door: draw it back from the world's own state.
        TownLights.draw(server, TownPower.get(server));
        helper.succeed();
    }

    /**
     * Everything a building on the list needs. A part that is missing shows up in play only late, as a fuse for sale
     * and a building shut for ever, or as a raw key on screen.
     */
    @GameTest
    public void everyBuildingHasAllItsParts(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ColonyLayout.Power power = ColonyLayout.read(server).power().orElseThrow();
        List<String> missing = new ArrayList<>();
        for (Building building : Building.values()) {
            String id = building.id();
            ColonyLayout.Site site = power.buildings().get(id);
            if (site == null) {
                missing.add(id + ": no layout site (tools/colony/town.py SITES)");
            } else {
                if (site.door().isEmpty()) {
                    missing.add(id + ": no doorway");
                }
                if (building.terminal().isPresent() && site.terminal().isEmpty()) {
                    missing.add(id + ": no cell for its terminal");
                }
            }
            if (power.lights().stream().noneMatch(light -> light.building().equals(Optional.of(id)))) {
                missing.add(id + ": no light of its own");
            }
            for (String key : List.of(
                    "building.deepcharter." + id,
                    building.doorLineKey(),
                    building.carriedLineKey(),
                    building.wokeLineKey(),
                    "message.deepcharter.building." + id + ".found",
                    "message.deepcharter.fuse.not_yet." + id,
                    "screen.deepcharter.upgrade.fuse.where." + id,
                    "screen.deepcharter.upgrade.about.fuse." + id,
                    "item.deepcharter." + id + "_fuse",
                    "deepcharter.spec.item." + id + "_fuse")) {
                if (!Language.getInstance().has(key)) {
                    missing.add(id + ": no lang key " + key);
                }
            }
            // A fuse the dig gives once has a second door line, for after it has turned up.
            if (FuseFinds.where(building).isPresent() && !Language.getInstance().has(building.soldLineKey())) {
                missing.add(id + ": no lang key " + building.soldLineKey());
            }
            String model = "items/" + id + "_fuse.json";
            if (BuildingTest.class.getResource("/assets/deepcharter/" + model) == null) {
                missing.add(id + ": no " + model);
            }
        }
        expect(helper, missing.isEmpty(), "buildings lack parts: %s", String.join("; ", missing));
        helper.succeed();
    }

    /**
     * A colony saved before a building existed does not have it: no breaker, no find, no sale, and what was open before
     * stays open while the town has power.
     */
    @GameTest(environment = SharedEnvironments.COLONY_POWER_CHUNK, maxTicks = FarChunks.AWAIT_BUDGET_TICKS)
    public void aColonyBuiltBeforeABuildingDoesNotHaveIt(GameTestHelper helper) {
        ServerLevel level = helper.getLevel().getServer().overworld();
        MinecraftServer server = level.getServer();
        ColonySite.Placed colony = Colony.placed(server)
                .orElseThrow(() -> failure(helper, "the colony was not built when the server started"));
        for (Building building : Building.values()) {
            expect(helper, colony.buildings().contains(building.id()), "a new colony holds %s", building.id());
        }
        ColonySite before = saved(helper, server, 2, null);
        expect(
                helper,
                before.placed().orElseThrow().buildings().equals(List.of("pay_office")),
                "a save from before the field holds the Pay Office");
        ColonySite without = saved(helper, server, ColonySite.VERSION, new ListTag());
        ColonyChunks.whenTicking(helper, level, ColonyChunks.of(colony), () -> true, () -> {
            MockPlayer buyer = player(helper, level, "Settler", colony.center());
            WorldData.swap(server)
                    .with(ColonySite.TYPE, without)
                    .with(TownPower.TYPE, new TownPower())
                    .with(BuildingPower.TYPE, new BuildingPower())
                    .with(FuseFinds.TYPE, new FuseFinds())
                    .with(CharterData.TYPE, new CharterData())
                    .run(() -> {
                        Charter charter = charterOf(server, charter(helper, buyer.player()));
                        TownLights.replan();
                        expect(
                                helper,
                                TownLights.breaker(server, Building.PAY_OFFICE).isEmpty(),
                                "no breaker stands");
                        expect(helper, !Buildings.isAwake(server, Building.PAY_OFFICE), "a dark town has no power");
                        expectNoHoistHouse(helper, level, charter);
                        WorldData.replace(server, TownPower.TYPE, TownPowers.on());
                        expectNoHoistHouse(helper, level, charter);
                        expect(helper, Buildings.isAwake(server, Building.PAY_OFFICE), "power opens what was open");
                        expect(helper, !FuseSale.forSale(level, charter, Building.PAY_OFFICE), "nothing is sold");
                        FuseFinds.crateOpened(buyer.player(), 1, building -> Optional.of(new FuseFinds.Where.Crate(1)));
                        expect(helper, !FuseFinds.get(server).turnedUp(Building.PAY_OFFICE), "and nothing is ever due");
                        FuseFinds.crateOpened(buyer.player(), 3, FuseFinds::where);
                        expect(helper, !FuseFinds.get(server).turnedUp(Building.HOIST_HOUSE), "nor the Hoist House's");
                    });
            TownLights.replan();
            expect(helper, TownLights.breaker(server, Building.PAY_OFFICE).isPresent(), "the real colony keeps it");
            helper.succeed();
        });
    }

    /**
     * #2206: a town built before the Brickworks has no kiln house and no breaker for it. No fuse of its is due or sold,
     * and brick and crates, which it made before, stay at the ore processor while the town has power.
     */
    @GameTest(environment = SharedEnvironments.COLONY_POWER_CHUNK, maxTicks = FarChunks.AWAIT_BUDGET_TICKS)
    public void aTownBuiltBeforeTheBrickworksKeepsItsBrick(GameTestHelper helper) {
        ServerLevel level = helper.getLevel().getServer().overworld();
        MinecraftServer server = level.getServer();
        ColonySite.Placed colony = Colony.placed(server)
                .orElseThrow(() -> failure(helper, "the colony was not built when the server started"));
        ListTag held = new ListTag();
        held.add(StringTag.valueOf(Building.PAY_OFFICE.id()));
        ColonySite without = saved(helper, server, ColonySite.VERSION, held);
        ColonyChunks.whenTicking(helper, level, ColonyChunks.of(colony), () -> true, () -> {
            MockPlayer buyer = player(helper, level, "Old hand", colony.center());
            WorldData.swap(server)
                    .with(ColonySite.TYPE, without)
                    .with(TownPower.TYPE, TownPowers.on())
                    .with(BuildingPower.TYPE, new BuildingPower())
                    .with(FuseFinds.TYPE, new FuseFinds())
                    .with(CharterData.TYPE, new CharterData())
                    .run(() -> {
                        Charter charter = charterOf(server, charter(helper, buyer.player()));
                        TownLights.replan();
                        expect(
                                helper,
                                TownLights.breaker(server, Building.BRICKWORKS).isEmpty(),
                                "no breaker stands for it");
                        expect(helper, Buildings.isAwake(server, Building.BRICKWORKS), "brick stays open");
                        expect(helper, !FuseFinds.isDue(server, Building.BRICKWORKS), "no fuse is due");
                        expect(helper, !FuseSale.forSale(level, charter, Building.BRICKWORKS), "none is sold");
                        expect(
                                helper,
                                OreProcessor.view(server, buyer.player(), Optional.of(charter), colony.center())
                                        .bricks()
                                        .isPresent(),
                                "the processor still makes brick");
                    });
            TownLights.replan();
            helper.succeed();
        });
    }

    /** #2206: once the dig has given its one fuse, the Brickworks' door names the terminal that sells one. */
    @GameTest
    public void theBrickworksDoorNamesTheTerminalOnceItsFuseHasTurnedUp(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer caller = player(helper, helper.getLevel(), "Knocker", helper.absolutePos(TERMINAL));
        WorldData.swap(server)
                .with(TownPower.TYPE, TownPowers.on())
                .with(BuildingPower.TYPE, new BuildingPower())
                .with(FuseFinds.TYPE, new FuseFinds())
                .run(() -> {
                    expectDoor(helper, caller.player(), Building.BRICKWORKS.doorLineKey());
                    FuseFinds.collect(caller.player(), Building.BRICKWORKS);
                    expectDoor(helper, caller.player(), Building.BRICKWORKS.carriedLineKey());
                    caller.player().getInventory().clearContent();
                    expectDoor(helper, caller.player(), Building.BRICKWORKS.soldLineKey());
                });
        helper.succeed();
    }

    private static void expectDoor(GameTestHelper helper, ServerPlayer player, String key) {
        Component line = Buildings.doorLine(player, Building.BRICKWORKS);
        expect(
                helper,
                line.getContents() instanceof TranslatableContents said
                        && said.getKey().equals(key),
                "the door should say %s, says %s",
                key,
                line);
    }

    /**
     * The Hoist House was not open before it had a door, so where it does not stand it is shut: no breaker (and so no
     * shutter or terminal, which stand with it), no fuse on sale, and no pad offers a trip.
     */
    private static void expectNoHoistHouse(GameTestHelper helper, ServerLevel level, Charter charter) {
        MinecraftServer server = level.getServer();
        expect(helper, TownLights.breaker(server, Building.HOIST_HOUSE).isEmpty(), "no Hoist House breaker");
        expect(helper, !Buildings.isAwake(server, Building.HOIST_HOUSE), "the Hoist House is shut");
        expect(helper, !FuseSale.forSale(level, charter, Building.HOIST_HOUSE), "its fuse is not sold");
    }

    /** Buys at the upgrade terminal as a world does where no fuse is sold from the start. */
    private static Optional<Component> buyEarly(MockPlayer buyer, BlockPos terminal, CompoundTag args) {
        MinecraftServer server = buyer.player().level().getServer();
        return FuseSale.buy(
                new TerminalAction.Context(
                        server,
                        buyer.player(),
                        Charters.readableCharterOf(server, buyer.player().getUUID()),
                        TerminalTypes.UPGRADE_TERMINAL,
                        terminal,
                        args),
                Set.of());
    }

    /** The world's colony, saved as {@code version}, with {@code buildings} or with no such field. */
    private static ColonySite saved(
            GameTestHelper helper, MinecraftServer server, int version, @Nullable ListTag buildings) {
        CompoundTag tag = ((CompoundTag) ColonySite.CODEC
                        .encodeStart(NbtOps.INSTANCE, ColonySite.get(server))
                        .getOrThrow())
                .copy();
        tag.putInt("version", version);
        CompoundTag placed = tag.getCompound("colony").orElseThrow();
        if (buildings == null) {
            placed.remove("buildings");
        } else {
            placed.put("buildings", buildings);
        }
        ColonySite loaded = ColonySite.CODEC.parse(NbtOps.INSTANCE, tag).getOrThrow();
        expect(helper, loaded.isReadable(), "version %s loads", version);
        return loaded;
    }

    /**
     * The Pay Office's house stood before its breaker, so in a colony saved without the building its lamps and glow are
     * the town's. A layout that does not say so leaves them out, as it must for a house that was never built.
     */
    @GameTest(environment = SharedEnvironments.COLONY_POWER_CHUNK, maxTicks = FarChunks.AWAIT_BUDGET_TICKS)
    public void anOldHouseKeepsItsLampsOnTheTownsPower(GameTestHelper helper) {
        ServerLevel level = helper.getLevel().getServer().overworld();
        MinecraftServer server = level.getServer();
        ColonySite.Placed colony = Colony.placed(server)
                .orElseThrow(() -> failure(helper, "the colony was not built when the server started"));
        ColonySite without = saved(helper, server, ColonySite.VERSION, new ListTag());
        ColonyLayout.Power power = ColonyLayout.read(server).power().orElseThrow();
        List<ColonyLayout.Light> own = power.lights().stream()
                .filter(light -> light.building().equals(Optional.of(Building.PAY_OFFICE.id())))
                .toList();
        Identifier glowId = BuiltInRegistries.BLOCK.getKey(Blocks.LIGHT);
        BlockPos glow = own.stream()
                .filter(light -> light.block().equals(glowId))
                .map(light -> colony.center().offset(light.at()))
                .findFirst()
                .orElseThrow(() -> failure(helper, "the Pay Office has no glow"));
        ColonyChunks.whenTicking(helper, level, ColonyChunks.of(colony), () -> true, () -> {
            BlockPos lamp = own.stream()
                    .map(light -> colony.center().offset(light.at()))
                    .filter(pos -> level.getBlockState(pos).hasProperty(TextureProperties.ACTIVE))
                    .findFirst()
                    .orElseThrow(() -> failure(helper, "the Pay Office has no lamp"));
            WorldData.swap(server)
                    .with(ColonySite.TYPE, without)
                    .with(TownPower.TYPE, new TownPower())
                    .with(BuildingPower.TYPE, new BuildingPower())
                    .run(() -> {
                        TownLights.replan();
                        TownLights.draw(server, TownPowers.on());
                        expect(helper, level.getBlockState(lamp).getValue(TextureProperties.ACTIVE), "the lamp is on");
                        expect(helper, level.getBlockState(glow).is(Blocks.LIGHT), "and the glow is there");
                        TownLights.draw(server, new TownPower());

                        TownLights.replan(server, asNewHouses(power));
                        TownLights.draw(server, TownPowers.on());
                        expect(helper, !level.getBlockState(lamp).getValue(TextureProperties.ACTIVE), "no lamp");
                        expect(helper, level.getBlockState(glow).isAir(), "and no glow");
                    });
            TownLights.replan();
            TownLights.draw(server, TownPower.get(server));
            helper.succeed();
        });
    }

    /** {@code power} with every site's house marked as new. */
    private static ColonyLayout.Power asNewHouses(ColonyLayout.Power power) {
        Map<String, ColonyLayout.Site> sites = new HashMap<>();
        power.buildings()
                .forEach((id, at) -> sites.put(
                        id, new ColonyLayout.Site(at.breaker(), at.facing(), at.door(), at.terminal(), false)));
        return new ColonyLayout.Power(
                power.breaker(), power.fuseRack(), power.glowLevel(), power.lights(), sites, power.retired());
    }

    /** A fuse's layer, in the server test world's two layers and in the campaign world's bands. Never throws. */
    @GameTest
    public void goingPastAFusesLayerNeverThrowsInAnyWorld(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer buyer = player(helper, helper.getLevel(), "Diver", helper.absolutePos(TERMINAL));
        WorldData.with(server, CharterData.TYPE, new CharterData(), () -> {
            CharterId id = charter(helper, buyer.player());
            for (ServerLevel level : List.of(helper.getLevel(), TestLayers.level(helper, 2))) {
                int last = LayerChain.layerCount(level);
                Charter dry = charterOf(server, id);
                for (int layer = 1; layer <= last + 3; layer++) {
                    expect(
                            helper,
                            !FuseSale.wentPast(level, dry, layer),
                            "%s layers: a charter that has been nowhere is past no layer %s",
                            last,
                            layer);
                }
            }
            for (ServerLevel level : List.of(helper.getLevel(), TestLayers.level(helper, 2))) {
                int last = LayerChain.layerCount(level);
                Charters.recordDeepestPoint(server, id, LayerChain.topDepth(level, last));
                Charter deep = charterOf(server, id);
                expect(helper, FuseSale.wentPast(level, deep, last - 1), "the layer above the last is past");
                expect(helper, !FuseSale.wentPast(level, deep, last), "%s layers: the last is never past", last);
                expect(
                        helper,
                        FuseSale.wentPast(level, deep, last + 1),
                        "a fuse in a layer the world lacks sells once the last is reached");
            }
        });
        helper.succeed();
    }

    /** As the terminal sells once #2204 takes the Pay Office's fuse off the list sold from the start. */
    @GameTest
    public void aFuseIsSoldOnlyOnceItTurnedUpOrTheCharterWentPastIt(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerLevel campaign = TestLayers.level(helper, 2);
        BlockPos terminal = place(helper, TerminalTypes.UPGRADE_TERMINAL);
        MockPlayer buyer = player(helper, helper.getLevel(), "Early", terminal.south(2));
        WorldData.swap(server)
                .with(TownPower.TYPE, TownPowers.on())
                .with(BuildingPower.TYPE, new BuildingPower())
                .with(FuseFinds.TYPE, new FuseFinds())
                .with(CharterData.TYPE, new CharterData())
                .run(() -> {
                    CharterId charter = charter(helper, buyer.player());
                    TestMoney.deposit(server, charter, 1_000);
                    CompoundTag args = new CompoundTag();
                    args.putString(FuseSale.BUILDING_KEY, "pay_office");
                    Supplier<Optional<Component>> buy = () -> buyEarly(buyer, terminal, args);

                    Optional<Component> early = buy.get();
                    expect(
                            helper,
                            early.map(Component::getContents).orElse(null) instanceof TranslatableContents refused
                                    && refused.getKey().equals("message.deepcharter.fuse.not_yet.pay_office"),
                            "before it turned up the server refuses, saying where, got %s",
                            early);
                    expect(helper, account(server, charter) == 1_000, "and charges nothing");
                    expect(helper, count(buyer.player(), Building.PAY_OFFICE.fuse()) == 0, "and hands nothing out");

                    int below = LayerChain.topDepth(campaign, 2);
                    Charters.recordDeepestPoint(server, charter, below - 1);
                    expect(helper, buy.get().isPresent(), "layer 1 itself is not past it");
                    Charters.recordDeepestPoint(server, charter, below);
                    expect(helper, buy.get().isEmpty(), "a charter that has reached layer 2 buys it");

                    // Turned up in the dig, any charter buys a replacement.
                    buyer.player().getInventory().clearContent();
                    MockPlayer other = player(helper, helper.getLevel(), "Second", terminal.south(2));
                    CharterId rival = charter(helper, other.player());
                    other.player().getInventory().clearContent();
                    TestMoney.deposit(server, rival, 1_000);
                    Supplier<Optional<Component>> theirs = () -> buyEarly(other, terminal, args);
                    expect(helper, theirs.get().isPresent(), "a charter that has been nowhere cannot buy it");
                    FuseFinds.crateOpened(other.player(), 1, building -> Optional.of(new FuseFinds.Where.Crate(1)));
                    other.player().getInventory().clearContent();
                    expect(helper, theirs.get().isEmpty(), "once it has turned up, it can");
                });
        helper.succeed();
    }

    /** What moved: the explosives to the Store, the reserve tank to the pump, and the station keeps the rest. */
    @GameTest
    public void eachWareSellsAtItsOwnCounter(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        BlockPos station = place(helper, TerminalTypes.REPAIR_STATION);
        MockPlayer buyer = player(helper, helper.getLevel(), "Shopper", station.south(2));
        BuildingPower open = TownPowers.everyBuildingAwake();
        WorldData.swap(server)
                .with(TownPower.TYPE, TownPowers.on())
                .with(BuildingPower.TYPE, open)
                .with(CharterData.TYPE, new CharterData())
                .run(() -> {
                    CharterId charter = charter(helper, buyer.player());
                    TestMoney.deposit(server, charter, 1_000);
                    expectTheSplit(helper);
                    for (TerminalType counter : List.of(
                            TerminalTypes.REPAIR_STATION, TerminalTypes.COMPANY_STORE, TerminalTypes.FUEL_PUMP)) {
                        TerminalBlock.place(
                                helper.getLevel(), station, counter.block().defaultBlockState(), 3);
                        for (Consumable ware : List.of(
                                Consumable.DYNAMITE,
                                Consumable.TOW_CABLE,
                                Consumable.RESERVE_FUEL_TANK,
                                Consumable.FUEL_CAN)) {
                            buyer.player().getInventory().clearContent();
                            long before = account(server, charter);
                            CompoundTag args = new CompoundTag();
                            args.putString(RepairStation.ITEM_KEY, ware.itemId().toString());
                            act(buyer.player(), station, RepairStation.BUY, args);
                            boolean sold = count(buyer.player(), RepairRegistry.item(ware)) == 1;
                            expect(
                                    helper,
                                    sold == ware.counter().equals(counter),
                                    "%s at %s: sold %s",
                                    ware,
                                    counter.id(),
                                    sold);
                            expect(
                                    helper,
                                    before - account(server, charter) == (sold ? ware.price() : 0),
                                    "%s is charged only when sold",
                                    ware);
                        }
                    }
                });
        helper.succeed();
    }

    /** Which counter sells which ware, written out: every ware is on exactly one. */
    private static void expectTheSplit(GameTestHelper helper) {
        Map<TerminalType, Set<Consumable>> split = Map.of(
                TerminalTypes.COMPANY_STORE,
                EnumSet.of(
                        Consumable.DYNAMITE,
                        Consumable.PLASTIC_EXPLOSIVES,
                        Consumable.BLASTING_CHARGE,
                        Consumable.SHAPED_CHARGE,
                        Consumable.HULL_NANOBOTS,
                        Consumable.HULL_NANOBOTS_MK2,
                        Consumable.HULL_NANOBOTS_MK3,
                        Consumable.TOW_CABLE),
                TerminalTypes.FUEL_PUMP,
                EnumSet.of(Consumable.RESERVE_FUEL_TANK, Consumable.FUEL_CAN),
                TerminalTypes.REPAIR_STATION,
                EnumSet.of(
                        Consumable.QUANTUM_TELEPORTER,
                        Consumable.MATTER_TRANSMITTER,
                        Consumable.THROWN_FLARE,
                        Consumable.THROWN_DECOY,
                        Consumable.THROWN_CHARGE,
                        Consumable.TETHER,
                        Consumable.BOLT_DRIVER,
                        Consumable.BOLT,
                        Consumable.AIR_CANISTER,
                        Consumable.HAND_DRILL,
                        Consumable.ROCK_DRILL));
        for (Consumable ware : Consumable.values()) {
            List<TerminalType> on = split.keySet().stream()
                    .filter(counter -> split.getOrDefault(counter, Set.of()).contains(ware))
                    .toList();
            expect(
                    helper,
                    on.equals(List.of(ware.counter())),
                    "%s is sold on %s, not only %s",
                    ware,
                    on,
                    ware.counter());
        }
    }

    /** Recovery never waits for a fuse found in the dig: with the Store shut, the station and pump still serve. */
    @GameTest
    public void nothingThatGetsAPlayerBackIsBehindTheStore(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        BlockPos terminal = place(helper, TerminalTypes.COMPANY_STORE);
        MockPlayer crew = player(helper, helper.getLevel(), "Stranded", terminal.south(2));
        WorldData.swap(server)
                .with(TownPower.TYPE, TownPowers.on())
                .with(BuildingPower.TYPE, new BuildingPower())
                .with(CharterData.TYPE, new CharterData())
                .run(() -> {
                    charter(helper, crew.player());
                    for (TerminalType type : List.of(
                            TerminalTypes.FUEL_PUMP,
                            TerminalTypes.ORE_PROCESSOR,
                            TerminalTypes.UPGRADE_TERMINAL,
                            TerminalTypes.REPAIR_STATION,
                            HangarTerminal.TYPE)) {
                        expect(helper, Terminals.canServe(server, type), "%s serves", type.id());
                    }
                    expect(
                            helper,
                            Terminals.open(crew.player(), terminal).equals(Optional.of(TerminalRefusal.BUILDING_SHUT)),
                            "a shut building's terminal refuses, even reached through its wall");
                    expect(
                            helper,
                            Consumable.RESERVE_FUEL_TANK.counter().equals(TerminalTypes.FUEL_PUMP),
                            "the reserve tank is at the pump");
                });
        helper.succeed();
    }

    private static Charter charterOf(MinecraftServer server, CharterId id) {
        return Charters.findOrThrow(server, id).orElseThrow();
    }

    private static boolean shut(ServerLevel level, List<BlockPos> door) {
        return door.stream().allMatch(pos -> level.getBlockState(pos).is(ColonyKit.SHUTTER));
    }

    private static boolean lit(BlockState state) {
        return state.getLightEmission() > 0
                || (state.hasProperty(TextureProperties.ACTIVE) && state.getValue(TextureProperties.ACTIVE));
    }

    private static BlockPos place(GameTestHelper helper, TerminalType type) {
        BlockPos pos = helper.absolutePos(TERMINAL);
        TerminalBlock.place(helper.getLevel(), pos, type.block().defaultBlockState(), 3);
        return pos;
    }

    private static MockPlayer player(GameTestHelper helper, ServerLevel level, String name, BlockPos at) {
        MockPlayer mock = MockPlayers.join(helper, name);
        mock.player().setGameMode(GameType.SURVIVAL);
        mock.teleportTo(level, Vec3.atBottomCenterOf(at), 0, 0);
        return mock;
    }

    private static CharterId charter(GameTestHelper helper, ServerPlayer player) {
        MinecraftServer server = helper.getLevel().getServer();
        String name = "Shop " + UUID.randomUUID().toString().substring(0, 8);
        expect(helper, Charters.found(server, player.getUUID(), name).isEmpty(), "founding should succeed");
        return Charters.readableCharterOf(server, player.getUUID())
                .orElseThrow()
                .id();
    }

    private static long account(MinecraftServer server, CharterId charter) {
        return Charters.findOrThrow(server, charter).orElseThrow().account();
    }

    private static void act(
            ServerPlayer player, BlockPos pos, net.minecraft.resources.Identifier action, CompoundTag args) {
        Terminals.act(player, pos, action, args);
    }

    private static void hold(ServerPlayer player, Item item) {
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item));
    }

    private static int count(ServerPlayer player, Item item) {
        return player.getInventory().countItem(item);
    }

    /** A click with what the player holds, as the game runs it: the item's use on the block, then the empty hand's. */
    static void use(ServerLevel level, ServerPlayer player, BlockPos pos) {
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.NORTH, pos, false);
        BlockState state = level.getBlockState(pos);
        if (!state.useItemOn(player.getMainHandItem(), level, player, InteractionHand.MAIN_HAND, hit)
                .consumesAction()) {
            state.useWithoutItem(level, player, hit);
        }
    }
}
