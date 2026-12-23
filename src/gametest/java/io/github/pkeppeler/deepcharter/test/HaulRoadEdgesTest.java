package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.charter.CharterData;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyKit;
import io.github.pkeppeler.deepcharter.colony.HaulRoad;
import io.github.pkeppeler.deepcharter.colony.HaulRoadData;
import io.github.pkeppeler.deepcharter.colony.TownFuse;
import io.github.pkeppeler.deepcharter.colony.TownSightPayload;
import io.github.pkeppeler.deepcharter.fuel.FuelRegistry;
import io.github.pkeppeler.deepcharter.layer.BlockReadouts;
import io.github.pkeppeler.deepcharter.layer.BlockReadouts.Readout;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.transmission.TransmissionData;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** What the Haul Road says and sends, and what it does when its saved data cannot be read (#2200). */
public class HaulRoadEdgesTest {
    private static final BlockPos BOX = new BlockPos(1, 1, 1);

    @GameTest
    public void aTakenShareReadsAsTaken(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        WorldData.swap(server)
                .with(TownPower.TYPE, new TownPower())
                .with(HaulRoadData.TYPE, HaulRoadData.TYPE.constructor().get())
                .run(() -> {
                    helper.setBlock(BOX, ColonyKit.HAULER_LOCKER.defaultBlockState());
                    MockPlayer finder = player(helper, "hint-finder");
                    expect(
                            helper,
                            hint(helper, finder).equals("hint.deepcharter.right_click_search"),
                            "an untouched box reads %s",
                            hint(helper, finder));
                    use(helper, finder);
                    expect(
                            helper,
                            hint(helper, finder).equals("hint.deepcharter.share_taken"),
                            "a box whose share is taken reads %s",
                            hint(helper, finder));
                });
        helper.succeed();
    }

    @GameTest
    public void theTownIsSentAgainAsPoweredWhenTheFuseGoesIn(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        BlockPos centre = Colony.placed(server).orElseThrow().center();
        MockPlayer watcher = MockPlayers.join(helper, "town-watcher");
        watcher.announceChannel(TownSightPayload.TYPE);
        WorldData.swap(server)
                .with(TownPower.TYPE, new TownPower())
                .with(TransmissionData.TYPE, new TransmissionData())
                .with(CharterData.TYPE, new CharterData())
                .run(() -> {
                    expect(
                            helper,
                            Charters.found(server, watcher.player().getUUID(), "Town Watch")
                                    .isEmpty(),
                            "could not sign the watcher on");
                    expect(helper, Terminals.powerOn(watcher.player()), "the town should power");
                });
        TownSightPayload lit = new TownSightPayload(centre, true);
        TestTicks.each(helper, () -> {
            if (watcher.payloadsOf(TownSightPayload.class).contains(lit)) {
                helper.succeed();
            }
        });
    }

    @GameTest
    public void unreadableRoadDataNeverThrowsAndGivesNothing(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        helper.setBlock(BOX, ColonyKit.HAULER_LOCKER.defaultBlockState());
        MockPlayer finder = player(helper, "unreadable-finder");
        Map<String, Runnable> paths = new LinkedHashMap<>();
        paths.put("road", () -> expect(helper, HaulRoad.of(server).isEmpty(), "a road from unreadable data"));
        paths.put("toolbox", () -> use(helper, finder));
        paths.put("hint", () -> hint(helper, finder));
        paths.put(
                "join",
                () -> MockPlayers.join(
                        helper,
                        "unreadable-join-" + UUID.randomUUID().toString().substring(0, 4)));
        WorldData.with(
                server,
                TownPower.TYPE,
                new TownPower(),
                () -> UnreadableChecks.assertSavedDataNoThrow(helper, "haul road", server, HaulRoadData.TYPE, paths));
        expect(
                helper,
                !finder.player()
                        .getInventory()
                        .contains(stack ->
                                stack.is(FuelRegistry.FUEL_CAN) || stack.is(Items.LANTERN) || stack.is(TownFuse.ITEM)),
                "unreadable data handed something out");
        helper.succeed();
    }

    private static MockPlayer player(GameTestHelper helper, String name) {
        MockPlayer mock = MockPlayers.join(helper, name);
        mock.player().setGameMode(GameType.SURVIVAL);
        mock.teleportTo(
                helper.getLevel(), Vec3.atBottomCenterOf(helper.absolutePos(BOX).south(2)), 180, 0);
        return mock;
    }

    private static void use(GameTestHelper helper, MockPlayer finder) {
        BlockPos at = helper.absolutePos(BOX);
        helper.getLevel()
                .getBlockState(at)
                .useWithoutItem(
                        helper.getLevel(),
                        finder.player(),
                        new BlockHitResult(Vec3.atCenterOf(at), Direction.UP, at, false));
    }

    private static String hint(GameTestHelper helper, MockPlayer viewer) {
        BlockPos at = helper.absolutePos(BOX);
        Optional<String> key = BlockReadouts.SHARED
                .readout(helper.getLevel().getBlockState(at), helper.getLevel(), at, viewer.player())
                .flatMap(Readout::hint)
                .map(hint -> ((TranslatableContents) hint.getContents()).getKey());
        return key.orElse("nothing");
    }
}
