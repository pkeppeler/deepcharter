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

import io.github.pkeppeler.deepcharter.fuel.FuelRegistry;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.hangar.MoleIssue;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFuelSlot;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.test.support.CueLines;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.KeybindContents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * A first Mole's spare fuel is the player's to manage (#2254): it comes in their pack, and the tank never refills by
 * itself. The pod's readout line for a low tank is {@code SpareFuelHudClientTest}'s.
 */
public class SpareFuelTest {
    private static final String ISSUED = "deepcharter.hangar.spare_fuel";
    private static final String DROPPED = "deepcharter.hangar.spare_fuel_dropped";
    /** Ticks enough for a line to reach a mock player. */
    private static final int LINE_TICKS = 20;

    @GameTest(maxTicks = MAX_TICKS + 4_000)
    public void anIssuedMoleNobodyFuelsDrainsAndStrands(GameTestHelper helper) {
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
                    PodEntity pod = Hangar.moleOf(server(helper), mock.player().getUUID())
                            .orElseThrow();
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
            // Hover: the rotor burns faster than an idle engine.
            pilot[0].setInput(pod.getY() < floor[0] + 3 ? Inputs.JUMP : Inputs.FORWARD_BACK);
            if (!pod.stranded()) {
                return;
            }
            done[0] = true;
            pilot[0].releaseInput();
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
                    Inventory pack = full.player().getInventory();
                    // Every slot full but for two biofuel in one stack.
                    pack.add(new ItemStack(FuelRegistry.BIOFUEL, FuelRegistry.BIOFUEL.getDefaultMaxStackSize() - 2));
                    while (pack.getFreeSlot() >= 0) {
                        pack.add(new ItemStack(Items.STONE, 64));
                    }
                    expect(helper, MoleIssue.issue(server(helper), full.player()), "a second hire is issued a Mole");
                    expect(
                            helper,
                            pack.countItem(FuelRegistry.BIOFUEL) == FuelRegistry.BIOFUEL.getDefaultMaxStackSize(),
                            "the pack takes what fits: one full stack");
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
                    expect(helper, dropped[0].getAge() < 0, "what dropped never despawns");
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
            expectLine(helper, players[0], ISSUED, List.of(count));
            expectLine(helper, players[1], DROPPED, List.of(count, 2));
            dropped[0].discard();
            helper.succeed();
        });
    }

    /** The spare fuel is not in hand at the first boarding, and a dead player waits for it. */
    @GameTest(maxTicks = MAX_TICKS)
    public void theFuelGoesInThePacksRowsAndADeadPlayerIsIssuedNothing(GameTestHelper helper) {
        inTheHangar(
                helper,
                before -> withFreshWorld(helper, () -> {
                    MockPlayer mock = member(helper, "Fell First");
                    stand(helper, mock, hangarAnchor(helper));
                    mock.player().setHealth(0f);
                    expect(helper, !MoleIssue.issue(server(helper), mock.player()), "a dead player is issued nothing");
                    expect(helper, madeSince(helper, before).isEmpty(), "and no Mole is made");
                    // Alive again, as after a respawn.
                    mock.player().setHealth(mock.player().getMaxHealth());
                    expect(
                            helper,
                            MoleIssue.issue(server(helper), mock.player()),
                            "alive again, they are issued a Mole");
                    Inventory pack = mock.player().getInventory();
                    ItemStack first = pack.getItem(Inventory.getSelectionSize());
                    expect(
                            helper,
                            first.is(FuelRegistry.BIOFUEL)
                                    && first.getCount() == HangarTuning.DEFAULT.spareBiofuel()
                                    && !pack.getSelectedItem().is(FuelRegistry.BIOFUEL),
                            "the biofuel is in the pack's first row, not in hand: %s, hand %s",
                            first,
                            pack.getSelectedItem());
                    mock.teleportTo(helper.getLevel(), helper.absoluteVec(new Vec3(2.5, 2, 2.5)), 0f, 0f);
                    helper.succeed();
                }));
    }

    /** One line of {@code key} with {@code numbers}, then the inventory key. */
    private static void expectLine(GameTestHelper helper, MockPlayer player, String key, List<Integer> numbers) {
        List<Component> lines = player.chatMessages().stream()
                .filter(line -> CueLines.keyOf(line).equals(key))
                .toList();
        expect(helper, lines.size() == 1, "one %s line, the chat has %s", key, player.chatMessages());
        Object[] args = ((TranslatableContents) lines.getFirst().getContents()).getArgs();
        int keyAt = numbers.size();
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
}
