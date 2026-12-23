package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.BuildingPower;
import io.github.pkeppeler.deepcharter.colony.FuseFinds;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import java.util.Optional;
import java.util.function.Function;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for the fuses that turn up in the dig (#2193). The buildings and the finds are one per world, so
 * each test swaps in its own and does its work in one tick. The Pay Office stands in for a building with a place.
 */
public class FuseFindsTest {
    private static final Building BUILDING = Building.PAY_OFFICE;

    @GameTest
    public void theFirstDigInTheZoneTurnsUpTheFuseOnce(GameTestHelper helper) {
        ServerLevel layer = TestLayers.level(helper, 2);
        LayerChain.Band band = TestLayers.band(layer, 2);
        int top = band.minY() + band.height() - 1;
        int middle = band.minY() + band.height() / 2;
        fresh(helper, () -> {
            MockPlayer mock = MockPlayers.join(helper, "finds-dig");
            FuseFinds.dug(mock.player(), layer, middle, at(new FuseFinds.Where.Dig(2, 0)));
            expect(helper, fuses(mock) == 0, "another zone turns nothing up");
            FuseFinds.dug(mock.player(), layer, top, at(new FuseFinds.Where.Dig(2, 0)));
            expect(helper, fuses(mock) == 1, "the first rock in the zone turns it up");
            FuseFinds.dug(mock.player(), layer, top, at(new FuseFinds.Where.Dig(2, 0)));
            expect(helper, fuses(mock) == 1, "it turns up once in a world");
        });
        helper.succeed();
    }

    @GameTest
    public void theFirstDeepCrateOfTheLayerTurnsItUp(GameTestHelper helper) {
        fresh(helper, () -> {
            MockPlayer mock = MockPlayers.join(helper, "finds-crate");
            FuseFinds.crateOpened(mock.player(), 2, at(new FuseFinds.Where.Crate(3)));
            expect(helper, fuses(mock) == 0, "another layer's crate holds none");
            FuseFinds.crateOpened(mock.player(), 3, at(new FuseFinds.Where.Crate(3)));
            expect(helper, fuses(mock) == 1, "the layer's crate holds it");
        });
        helper.succeed();
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 100)
    public void aFullPackLeavesItAtTheFindersFeet(GameTestHelper helper) {
        // In the test's own chunk, once it ticks entities: until then a dropped item cannot be found by a query.
        BlockPos spot = helper.absolutePos(new BlockPos(2, 2, 2));
        FarChunks.awaitEntityTicking(helper, helper.getLevel(), spot, () -> {
            fresh(helper, () -> {
                MockPlayer mock = MockPlayers.join(helper, "finds-full");
                // A creative player's full inventory takes and discards, which is not the player this rule is for.
                mock.player().setGameMode(GameType.SURVIVAL);
                mock.teleportTo(helper.getLevel(), Vec3.atBottomCenterOf(spot), 0, 0);
                for (int slot = 0;
                        slot
                                < mock.player()
                                        .getInventory()
                                        .getNonEquipmentItems()
                                        .size();
                        slot++) {
                    mock.player().getInventory().setItem(slot, new ItemStack(Items.STICK, 64));
                }
                FuseFinds.crateOpened(mock.player(), 1, at(new FuseFinds.Where.Crate(1)));
                expect(helper, fuses(mock) == 0, "a full pack takes nothing");
                // entity-query: the test's own chunk, which ticks entities
                int dropped = helper.getLevel()
                        .getEntitiesOfClass(
                                ItemEntity.class,
                                mock.player().getBoundingBox().inflate(3),
                                entity -> entity.getItem().is(BUILDING.fuse()))
                        .size();
                expect(helper, dropped == 1, "the fuse lies at the finder's feet, found %s", dropped);
            });
            helper.succeed();
        });
    }

    @GameTest
    public void anAwakeBuildingOrAnUnreadableSaveTurnsUpNone(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        fresh(helper, () -> {
            BuildingPower.get(server).wake(BUILDING, 0);
            MockPlayer mock = MockPlayers.join(helper, "finds-awake");
            FuseFinds.crateOpened(mock.player(), 1, at(new FuseFinds.Where.Crate(1)));
            expect(helper, fuses(mock) == 0, "an awake building wants no fuse");
        });
        CompoundTag newer = new CompoundTag();
        newer.putInt("version", FuseFinds.VERSION + 1);
        FuseFinds unreadable = FuseFinds.CODEC.parse(NbtOps.INSTANCE, newer).getOrThrow();
        WorldData.swap(server)
                .with(BuildingPower.TYPE, new BuildingPower())
                .with(FuseFinds.TYPE, unreadable)
                .run(() -> {
                    MockPlayer mock = MockPlayers.join(helper, "finds-newer");
                    FuseFinds.crateOpened(mock.player(), 1, at(new FuseFinds.Where.Crate(1)));
                    expect(helper, fuses(mock) == 0, "a save of a newer version gives none");
                });
        helper.succeed();
    }

    private static void fresh(GameTestHelper helper, Runnable body) {
        WorldData.swap(helper.getLevel().getServer())
                .with(BuildingPower.TYPE, new BuildingPower())
                .with(FuseFinds.TYPE, new FuseFinds())
                .run(body);
    }

    private static Function<Building, Optional<FuseFinds.Where>> at(FuseFinds.Where where) {
        return building -> building == BUILDING ? Optional.of(where) : Optional.empty();
    }

    private static int fuses(MockPlayer mock) {
        return mock.player().getInventory().countItem(BUILDING.fuse());
    }
}
