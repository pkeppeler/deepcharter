package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.charter.CharterData;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyKit;
import io.github.pkeppeler.deepcharter.colony.ColonyLayout;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.colony.TownFuse;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.test.support.ColonyChunks;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.texture.TextureProperties;
import io.github.pkeppeler.deepcharter.transmission.TransmissionData;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for #2198 (ADR 0204): the fuse box, the breaker, the saved power and its migration from the repair
 * state, and the town the colony builds. The lighting itself runs over many ticks on the world's own power, so
 * {@code TownPowerClientTest} drives it in a world of its own.
 */
public class TownPowerTest {
    private static final BlockPos BREAKER = new BlockPos(1, 1, 1);
    private static final BlockPos RACK = new BlockPos(3, 1, 1);

    @GameTest
    public void theFuseFromTheBoxPowersTheTownOnce(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        WorldData.swap(server)
                .with(TownPower.TYPE, new TownPower())
                .with(TransmissionData.TYPE, new TransmissionData())
                .with(CharterData.TYPE, new CharterData())
                .run(() -> {
                    BlockPos breaker = place(helper, ColonyKit.BREAKER, BREAKER);
                    BlockPos rack = place(helper, ColonyKit.FUSE_RACK, RACK);
                    MockPlayer drifter = player(helper, "Drifter", breaker);
                    MockPlayer crew = player(helper, "Electrician", breaker);
                    charter(helper, crew.player());

                    use(helper, drifter.player(), rack);
                    expect(helper, fuses(drifter.player()) == 1, "the box should hand a fuse to an empty pack");
                    use(helper, drifter.player(), rack);
                    expect(helper, fuses(drifter.player()) == 1, "the box should not hand a second fuse");
                    insert(helper, drifter.player(), breaker);
                    expect(helper, !TownPower.get(server).powered(), "a player on no charter powers nothing");
                    expect(helper, fuses(drifter.player()) == 1, "a refused fuse stays with the player");

                    // A fuse that is destroyed or carried off is replaced.
                    drifter.player().getInventory().clearContent();
                    use(helper, crew.player(), rack);
                    expect(helper, fuses(crew.player()) == 1, "the box should replace a lost fuse");

                    expect(
                            helper,
                            !Terminals.canServe(server, TerminalTypes.FUEL_PUMP),
                            "the pump is dead with no power");
                    // With the fuse in the pack and nothing in the hand, a click on the breaker still puts it in.
                    crew.player().setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                    crew.player().getInventory().clearContent();
                    crew.player().getInventory().setItem(20, new ItemStack(TownFuse.ITEM));
                    use(helper, crew.player(), breaker);
                    expect(helper, TownPower.get(server).powered(), "the fuse should power the town");
                    expect(
                            helper,
                            helper.getLevel().getBlockState(breaker).getValue(TextureProperties.ACTIVE),
                            "the lever goes up");
                    expect(helper, TownPower.get(server).since().isPresent(), "the lighting has a start time");
                    expect(helper, fuses(crew.player()) == 0, "the breaker takes the fuse");
                    for (var type : List.of(
                            TerminalTypes.FUEL_PUMP,
                            TerminalTypes.ORE_PROCESSOR,
                            TerminalTypes.UPGRADE_TERMINAL,
                            TerminalTypes.REPAIR_STATION)) {
                        expect(helper, Terminals.canServe(server, type), "%s", type.id() + " should serve");
                    }
                    use(helper, crew.player(), rack);
                    expect(helper, fuses(crew.player()) == 0, "the box is empty once the fuse is in");
                });
        helper.succeed();
    }

    @GameTest
    public void anOldWorldWithARepairedTerminalLoadsPowered(GameTestHelper helper) {
        TownPower pump = load(entry("fuel_pump", "pump_motor", "fuel_valve"), entry("ore_processor", "smelter_coil"));
        expect(helper, pump.isReadable() && pump.powered(), "a repaired pump loads with the power on");
        expect(helper, pump.since().isEmpty(), "and the town lit at once");
        TownPower hangar = load(entry("hangar_console", "drill_head", "fuel_injector", "rotor_hub", "tread_assembly"));
        expect(helper, hangar.powered(), "a repaired hangar console loads with the power on");
        expect(helper, !load(entry("fuel_pump", "pump_motor")).powered(), "a half repaired pump loads with it off");
        expect(helper, !load().powered(), "an untouched world loads with it off");
        helper.succeed();
    }

    /** A restart half way through the lighting keeps when it began, so the light carries on from there. */
    @GameTest
    public void thePowerKeepsWhenItWentOnAcrossASave(GameTestHelper helper) {
        CompoundTag saved = new CompoundTag();
        saved.putInt("version", TownPower.VERSION);
        saved.putBoolean("powered", true);
        saved.putLong("since", 12_345L);
        TownPower loaded = TownPower.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();
        Tag written = TownPower.CODEC.encodeStart(NbtOps.INSTANCE, loaded).getOrThrow();
        expect(helper, written.equals(saved), "%s", "the power should save as it loaded, saved " + written);
        helper.succeed();
    }

    @GameTest
    public void unreadablePowerIsKeptAndNothingThrows(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        BlockPos breaker = place(helper, ColonyKit.BREAKER, BREAKER);
        BlockPos rack = place(helper, ColonyKit.FUSE_RACK, RACK);
        MockPlayer crew = player(helper, "Fitter", breaker);
        Map<String, Runnable> paths = new LinkedHashMap<>();
        paths.put("fuse box", () -> {
            crew.player().getInventory().clearContent();
            use(helper, crew.player(), rack);
            expect(helper, fuses(crew.player()) == 0, "unreadable power hands out no fuse");
        });
        paths.put("breaker", () -> use(helper, crew.player(), breaker));
        paths.put("fuse into the breaker", () -> insert(helper, crew.player(), breaker));
        paths.put("power on", () -> Terminals.powerOn(crew.player()));
        UnreadableChecks.assertSavedDataNoThrow(helper, "town power", server, TownPower.TYPE, paths);
        expect(helper, fuses(crew.player()) == 1, "unreadable power takes no fuse");
        helper.succeed();
    }

    /** The layout's switched blocks are the ones the colony builds, and every one is out while there is no power. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS)
    public void theNewColonyIsDarkButForTheChapelCandle(GameTestHelper helper) {
        ServerLevel level = helper.getLevel().getServer().overworld();
        ColonySite.Placed colony = Colony.placed(level.getServer())
                .orElseThrow(() -> failure(helper, "the colony was not built when the server started"));
        ColonyLayout.Power power = ColonyLayout.read(level.getServer()).power().orElseThrow();
        ColonyChunks.whenTicking(helper, level, ColonyChunks.of(colony), () -> true, () -> {
            for (ColonyLayout.Light light : power.lights()) {
                BlockPos pos = colony.center().offset(light.at());
                BlockState state = level.getBlockState(pos);
                Block block = BuiltInRegistries.BLOCK.getValue(light.block());
                if (block == Blocks.LIGHT) {
                    expect(
                            helper,
                            state.isAir(),
                            "%s",
                            "the dim glow at " + pos.toShortString() + " is out, got " + state);
                } else {
                    expect(
                            helper,
                            state.is(block) && !state.getValue(TextureProperties.ACTIVE),
                            "%s",
                            "the light at " + pos.toShortString() + " is out, got " + state);
                }
                expect(helper, state.getLightEmission() == 0, "%s", pos.toShortString() + " should give no light");
            }
            expect(
                    helper,
                    level.getBlockState(colony.center().offset(power.breaker())).is(ColonyKit.BREAKER),
                    "breaker");
            expect(
                    helper,
                    level.getBlockState(colony.center().offset(power.fuseRack()))
                            .is(ColonyKit.FUSE_RACK),
                    "fuse box");
        });
    }

    private static TownPower load(CompoundTag... entries) {
        CompoundTag saved = new CompoundTag();
        saved.putInt("version", 1);
        ListTag terminals = new ListTag();
        terminals.addAll(List.of(entries));
        saved.put("terminals", terminals);
        return TownPower.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();
    }

    private static CompoundTag entry(String type, String... parts) {
        CompoundTag entry = new CompoundTag();
        entry.putString("type", "deepcharter:" + type);
        ListTag list = new ListTag();
        for (String part : parts) {
            list.add(StringTag.valueOf("deepcharter:" + part));
        }
        entry.put("parts", list);
        return entry;
    }

    private static BlockPos place(GameTestHelper helper, Block block, BlockPos relative) {
        helper.setBlock(relative, block.defaultBlockState());
        return helper.absolutePos(relative);
    }

    private static MockPlayer player(GameTestHelper helper, String name, BlockPos by) {
        MockPlayer mock = MockPlayers.join(helper, name);
        mock.player().setGameMode(GameType.SURVIVAL);
        mock.teleportTo(helper.getLevel(), Vec3.atBottomCenterOf(by.south(2)), 180, 0);
        return mock;
    }

    private static void charter(GameTestHelper helper, ServerPlayer player) {
        String name = "Power " + UUID.randomUUID().toString().substring(0, 8);
        expect(
                helper,
                Charters.found(helper.getLevel().getServer(), player.getUUID(), name)
                        .isEmpty(),
                "founding should succeed");
    }

    private static BlockHitResult hit(BlockPos pos) {
        return new BlockHitResult(Vec3.atCenterOf(pos), Direction.SOUTH, pos, false);
    }

    private static void use(GameTestHelper helper, ServerPlayer player, BlockPos pos) {
        helper.getLevel().getBlockState(pos).useWithoutItem(helper.getLevel(), player, hit(pos));
    }

    private static void insert(GameTestHelper helper, ServerPlayer player, BlockPos pos) {
        ItemStack held = player.getMainHandItem();
        if (!held.is(TownFuse.ITEM)) {
            int slot = player.getInventory().findSlotMatchingItem(new ItemStack(TownFuse.ITEM));
            held = slot < 0
                    ? new ItemStack(TownFuse.ITEM)
                    : player.getInventory().removeItemNoUpdate(slot);
            player.setItemInHand(InteractionHand.MAIN_HAND, held);
        }
        helper.getLevel()
                .getBlockState(pos)
                .useItemOn(held, helper.getLevel(), player, InteractionHand.MAIN_HAND, hit(pos));
    }

    private static int fuses(ServerPlayer player) {
        return player.getInventory().countItem(TownFuse.ITEM);
    }
}
