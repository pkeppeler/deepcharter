package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.MAX_TICKS;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.hangarAnchor;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.inTheHangar;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.madeSince;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.member;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.server;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.stand;
import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.withFreshWorld;
import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.fuel.ClimbHomeHint;
import io.github.pkeppeler.deepcharter.fuel.FuelRegistry;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.hangar.MoleIssue;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFuelSlot;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.test.support.CueLines;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.KeybindContents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * A first Mole's spare fuel is the player's to manage (#2254): it comes in their pack, the tank never refills by
 * itself, and a rider with fuel in hand is told once when the tank is low.
 */
public class SpareFuelTest {
    private static final String ISSUED = "deepcharter.hangar.spare_fuel";
    private static final String DROPPED = "deepcharter.hangar.spare_fuel_dropped";
    /** The test's room in layer 1. */
    private static final int LAYER_X = 53_204;

    private static final int LAYER_Z = 53_004;
    /** Ticks enough for a line to reach a mock player. */
    private static final int LINE_TICKS = 20;

    @GameTest(maxTicks = MAX_TICKS + 4_000)
    public void anIssuedMoleNobodyFuelsDrainsThroughTheToneAndStrands(GameTestHelper helper) {
        PodEntity[] flown = new PodEntity[1];
        MockPlayer[] pilot = new MockPlayer[1];
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    MockPlayer mock = member(helper, "Never Fuels");
                    stand(helper, mock, hangarAnchor(helper));
                    expect(
                            helper,
                            MoleIssue.issue(server(helper), mock.player()),
                            "a new hire in town is issued a Mole");
                    PodEntity pod = madeSince(helper, before).getFirst();
                    expect(
                            helper,
                            pod.fuel() == PodTuning.DEFAULT.shell().fullFuel()
                                    && PodFuelSlot.container(pod).isEmpty(),
                            "an issued Mole has a full tank and an empty fuel slot: %s, %s",
                            pod.fuel(),
                            PodFuelSlot.container(pod).getItem(0));
                    // Out of the hangar, which drops its pods when this tick ends.
                    Vec3 at = helper.absoluteVec(new Vec3(5.5, 2, 5.5));
                    pod.setPos(at);
                    mock.teleportTo(helper.getLevel(), at, 0f, 0f);
                    expect(helper, mock.player().startRiding(pod), "the pilot mounts the issued Mole");
                    // Room in the tank for a whole biofuel and more: a fuel slot with any would feed it now.
                    pod.setFuel(25f);
                    flown[0] = pod;
                    pilot[0] = mock;
                }));
        float[] last = {25f};
        boolean[] toned = {false};
        boolean[] done = {false};
        double[] floor = {Double.NaN};
        TestTicks.each(helper, () -> {
            PodEntity pod = flown[0];
            if (pod == null || done[0]) {
                return;
            }
            if (Double.isNaN(floor[0])) {
                floor[0] = pod.getY();
            }
            expect(helper, pod.fuel() <= last[0], "the tank only falls: %s after %s", pod.fuel(), last[0]);
            last[0] = pod.fuel();
            toned[0] |= pod.fuel() <= PodTuning.DEFAULT.fuel().lowFuelPercent();
            // Hover: the rotor burns faster than an idle engine.
            pilot[0].setInput(pod.getY() < floor[0] + 3 ? Inputs.JUMP : Inputs.FORWARD_BACK);
            if (!pod.stranded()) {
                return;
            }
            done[0] = true;
            pilot[0].releaseInput();
            expect(helper, toned[0], "the tank passed the low-fuel tone on its way down");
            int packed = pilot[0].player().getInventory().countItem(FuelRegistry.BIOFUEL);
            expect(
                    helper,
                    packed == HangarTuning.DEFAULT.spareBiofuel(),
                    "the biofuel nobody used is still in the pack, it holds %s",
                    packed);
            pod.discard();
            helper.succeed();
        });
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void theIssueLineNamesTheInventoryKeyAndAFullPackDropsTheRest(GameTestHelper helper) {
        MockPlayer[] players = new MockPlayer[2];
        ItemEntity[] dropped = new ItemEntity[1];
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    MockPlayer roomy = member(helper, "Roomy Pack");
                    stand(helper, roomy, hangarAnchor(helper));
                    expect(helper, MoleIssue.issue(server(helper), roomy.player()), "a new hire is issued a Mole");

                    MockPlayer full = member(helper, "Full Pack");
                    stand(helper, full, hangarAnchor(helper).east(2));
                    var pack = full.player().getInventory();
                    // Every slot full but for two biofuel in one stack.
                    pack.add(new ItemStack(FuelRegistry.BIOFUEL, FuelRegistry.BIOFUEL.getDefaultMaxStackSize() - 2));
                    while (pack.getFreeSlot() >= 0) {
                        pack.add(new ItemStack(Items.STONE, 64));
                    }
                    int before2 = pack.countItem(FuelRegistry.BIOFUEL);
                    expect(helper, MoleIssue.issue(server(helper), full.player()), "a second hire is issued a Mole");
                    expect(helper, pack.countItem(FuelRegistry.BIOFUEL) == before2 + 2, "the pack takes what fits");
                    List<ItemEntity> lying = helper.getLevel()
                            .getEntitiesOfClass(
                                    ItemEntity.class,
                                    new AABB(full.player().blockPosition()).inflate(3),
                                    item -> item.getItem().is(FuelRegistry.BIOFUEL));
                    expect(
                            helper,
                            lying.size() == 1 && lying.getFirst().getItem().getCount() == 2,
                            "the two that did not fit lie at their feet: %s",
                            lying);
                    dropped[0] = lying.getFirst();
                    // Out of town: the world's own records, back after this tick, would issue them a second Mole.
                    Vec3 away = helper.absoluteVec(new Vec3(2.5, 2, 2.5));
                    roomy.teleportTo(helper.getLevel(), away, 0f, 0f);
                    full.teleportTo(helper.getLevel(), away, 0f, 0f);
                    players[0] = roomy;
                    players[1] = full;
                }));
        int[] waited = {0};
        boolean[] done = {false};
        TestTicks.each(helper, () -> {
            if (players[0] == null || done[0] || ++waited[0] < LINE_TICKS) {
                return;
            }
            done[0] = true;
            int count = HangarTuning.DEFAULT.spareBiofuel();
            expectLine(helper, players[0], ISSUED, List.of(count), 1);
            expectLine(helper, players[1], DROPPED, List.of(count, 2), 2);
            dropped[0].discard();
            helper.succeed();
        });
    }

    /** One line of {@code key} with {@code numbers}, then the inventory key as argument {@code keyAt}. */
    private static void expectLine(
            GameTestHelper helper, MockPlayer player, String key, List<Integer> numbers, int keyAt) {
        List<Component> lines = player.chatMessages().stream()
                .filter(line -> CueLines.keyOf(line).equals(key))
                .toList();
        expect(helper, lines.size() == 1, "one %s line, the chat has %s", key, player.chatMessages());
        Object[] args = ((TranslatableContents) lines.getFirst().getContents()).getArgs();
        expect(
                helper,
                List.of(args).subList(0, keyAt).equals(numbers)
                        && args[keyAt] instanceof Component component
                        && component.getContents() instanceof KeybindContents bound
                        && bound.getName().equals("key.inventory"),
                "%s gives %s and the inventory key, it has %s",
                key,
                numbers,
                List.of(args));
    }

    /** Above the layers: told once, only with fuel in hand. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 1_000)
    public void aLowTankWithFuelInHandIsSaidOnce(GameTestHelper helper) {
        helper.setBlock(new BlockPos(2, 1, 2), Blocks.STONE);
        ServerLevel level = helper.getLevel();
        Vec3 at = helper.absoluteVec(new Vec3(2.5, 2, 2.5));
        // The test's own chunk ticks already, so nothing is forced.
        MockPlayer pilot = pilot(helper, level, at, "spare-fuel-above");
        board(helper, level, at, pilot);
        float low = PodTuning.DEFAULT.fuel().lowFuelPercent() - 1f;
        int[] ticks = {0};
        TestTicks.each(helper, () -> {
            if (pilot.player().getVehicle() instanceof PodEntity pod) {
                ticks[0]++;
                if (ticks[0] == 1) {
                    pod.setFuel(low);
                } else if (ticks[0] == LINE_TICKS) {
                    expect(helper, carried(pilot) == 0, "a rider with no fuel is told nothing");
                    pilot.player().getInventory().add(new ItemStack(FuelRegistry.BIOFUEL, 4));
                } else if (ticks[0] == 2 * LINE_TICKS) {
                    expect(helper, carried(pilot) == 1, "with fuel in hand the line is said, %s", carried(pilot));
                    pod.setFuel(PodTuning.DEFAULT.shell().fullFuel());
                } else if (ticks[0] == 2 * LINE_TICKS + ClimbHomeHint.APART_TICKS) {
                    pod.setFuel(low);
                } else if (ticks[0] == 3 * LINE_TICKS + ClimbHomeHint.APART_TICKS) {
                    expect(helper, carried(pilot) == 1, "it is said once ever, not %s times", carried(pilot));
                    pod.discard();
                    helper.succeed();
                }
            }
        });
    }

    /** In a layer the climb line comes first and the fuel line only later, never both at once. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 1_000)
    public void inALayerTheClimbLineComesFirstAndTheFuelLineLater(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, 1);
        int floor = TestLayers.worldY(1, 100);
        RoomCarver.carve(level, LAYER_X - 3, LAYER_X + 3, floor - 3, floor - 1, LAYER_Z - 3, LAYER_Z + 3, Blocks.STONE);
        RoomCarver.carve(level, LAYER_X - 3, LAYER_X + 3, floor, floor + 4, LAYER_Z - 3, LAYER_Z + 3, Blocks.AIR);
        Vec3 at = new Vec3(LAYER_X + 0.5, floor, LAYER_Z + 0.5);
        MockPlayer pilot = pilot(helper, level, at, "spare-fuel-layer");
        FarChunks.awaitEntityTicking(helper, level, BlockPos.containing(at), () -> board(helper, level, at, pilot));
        pilot.player().getInventory().add(new ItemStack(FuelRegistry.BIOFUEL, 4));
        int[] ticks = {0};
        TestTicks.each(helper, () -> {
            if (pilot.player().getVehicle() instanceof PodEntity pod) {
                ticks[0]++;
                if (ticks[0] == 1) {
                    pod.setFuel(PodTuning.DEFAULT.fuel().lowFuelPercent() - 1f);
                } else if (ticks[0] == LINE_TICKS) {
                    expect(
                            helper,
                            climb(pilot) == 1 && carried(pilot) == 0,
                            "the climb line alone first: climb %s, fuel %s",
                            climb(pilot),
                            carried(pilot));
                } else if (ticks[0] == 2 * LINE_TICKS + ClimbHomeHint.APART_TICKS) {
                    expect(
                            helper,
                            climb(pilot) == 1 && carried(pilot) == 1,
                            "the fuel line follows later: climb %s, fuel %s",
                            climb(pilot),
                            carried(pilot));
                    pod.discard();
                    helper.succeed();
                }
            }
        });
    }

    /** A survival player at {@code at}. */
    private static MockPlayer pilot(GameTestHelper helper, ServerLevel level, Vec3 at, String name) {
        MockPlayer pilot = MockPlayers.join(helper, name);
        pilot.player().setGameMode(GameType.SURVIVAL);
        pilot.teleportTo(level, at, 0f, 0f);
        return pilot;
    }

    private static void board(GameTestHelper helper, ServerLevel level, Vec3 at, MockPlayer pilot) {
        PodEntity pod = TestEntities.create(PodRegistry.POD, level);
        pod.setPos(at);
        level.addFreshEntity(pod);
        expect(helper, pilot.player().startRiding(pod), "the pilot mounts");
    }

    private static long carried(MockPlayer pilot) {
        return CueLines.told(pilot.chatMessages(), ClimbHomeHint.LINE_CARRIED);
    }

    private static long climb(MockPlayer pilot) {
        return CueLines.told(pilot.chatMessages(), ClimbHomeHint.LINE);
    }
}
