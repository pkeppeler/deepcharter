package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import io.github.pkeppeler.deepcharter.charter.CharterData;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.ColonyEvents;
import io.github.pkeppeler.deepcharter.colony.ColonyKit;
import io.github.pkeppeler.deepcharter.colony.ColonyLayout;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.colony.ColonyTuning;
import io.github.pkeppeler.deepcharter.colony.TownFuse;
import io.github.pkeppeler.deepcharter.colony.TownLights;
import io.github.pkeppeler.deepcharter.layer.BlockReadouts;
import io.github.pkeppeler.deepcharter.menu.MirrorContainer;
import io.github.pkeppeler.deepcharter.menu.SlotRule;
import io.github.pkeppeler.deepcharter.menu.SlottedMenu;
import io.github.pkeppeler.deepcharter.terminal.PowerMigrationNotice;
import io.github.pkeppeler.deepcharter.terminal.TerminalActivity;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.test.support.ColonyChunks;
import io.github.pkeppeler.deepcharter.test.support.CueLines;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.SharedEnvironments;
import io.github.pkeppeler.deepcharter.test.support.TestColony;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.texture.TextureProperties;
import io.github.pkeppeler.deepcharter.transmission.TransmissionData;
import io.github.pkeppeler.deepcharter.transmission.TransmissionTriggers;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.SavedDataStorage;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Server GameTests for #2198 (ADR 0204): the fuse box, the breaker, the saved power and its migration from the repair
 * state, and the town the colony builds. The lighting itself runs over many ticks on the world's own power, so
 * {@code TownPowerClientTest} drives it in a world of its own.
 */
public class TownPowerTest {
    /** Whether the town's contract terminal showed lit, either half, as soon as the colony was built. */
    private static final AtomicReference<@Nullable Boolean> LIT_AT_BUILD = new AtomicReference<>();

    static {
        // In a phase after the mod's own listeners, so it reads what a player would see on the first tick.
        Identifier late = Identifier.fromNamespaceAndPath("deepcharter-test", "after_the_mods_listeners");
        ColonyEvents.BUILT.addPhaseOrdering(Event.DEFAULT_PHASE, late);
        ColonyEvents.BUILT.register(late, (server, colony) -> {
            BlockPos at = TestColony.anchor(colony, ColonyAnchor.CONTRACT_TERMINAL);
            ServerLevel level = server.overworld();
            LIT_AT_BUILD.compareAndSet(
                    null,
                    level.getBlockState(at).getValue(TextureProperties.ACTIVE)
                            || level.getBlockState(at.above()).getValue(TextureProperties.ACTIVE));
        });
    }

    @GameTest
    public void theTownsContractTerminalIsBuiltDarkInAWorldWithARoad(GameTestHelper helper) {
        expect(
                helper,
                Boolean.FALSE.equals(LIT_AT_BUILD.get()),
                "right after the build the terminal should be dark, was lit: %s",
                LIT_AT_BUILD.get());
        helper.succeed();
    }

    private static final BlockPos BREAKER = new BlockPos(1, 1, 1);
    private static final BlockPos RACK = new BlockPos(3, 1, 1);
    /** The office's emergency lamp from the pad's centre, as tools/colony/town.py places it. */
    private static final BlockPos EMERGENCY_LAMP = new BlockPos(15, 4, -2);
    /** The gate's battery lamp over its breaker (#2253), from the pad's centre, as tools/colony/town.py places it. */
    private static final BlockPos GATE_LAMP = new BlockPos(-40, 3, -2);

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

    /** The breaker takes the same fuses the box counts: one in the off hand, and one a player renamed. */
    @GameTest
    public void theBreakerTakesAnyFuseThePlayerCarries(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        BlockPos breaker = place(helper, ColonyKit.BREAKER, BREAKER);
        MockPlayer crew = player(helper, "Lefty", breaker);
        charter(helper, crew.player());
        ItemStack renamed = new ItemStack(TownFuse.ITEM);
        renamed.set(DataComponents.CUSTOM_NAME, Component.literal("Spare"));
        for (ItemStack fuse : List.of(new ItemStack(TownFuse.ITEM), renamed)) {
            WorldData.swap(server)
                    .with(TownPower.TYPE, new TownPower())
                    .with(TransmissionData.TYPE, new TransmissionData())
                    .run(() -> {
                        crew.player().getInventory().clearContent();
                        crew.player().setItemInHand(InteractionHand.OFF_HAND, fuse.copy());
                        use(helper, crew.player(), breaker);
                        expect(helper, TownPower.get(server).powered(), "%s should power the town", fuse);
                        expect(helper, fuses(crew.player()) == 0, "%s should be taken", fuse);
                    });
            helper.setBlock(BREAKER, ColonyKit.BREAKER.defaultBlockState());
        }
        helper.succeed();
    }

    /** A colony built before the breaker may hold a player's blocks at the gate: none of them is ever replaced. */
    @GameTest
    public void theBreakerNeverReplacesWhatAPlayerBuilt(GameTestHelper helper) {
        BlockPos wanted = new BlockPos(100, 70, -3);
        Predicate<BlockPos> none = pos -> false;
        expect(
                helper,
                TownLights.standingPlace(wanted, null, none, pos -> true).equals(wanted),
                "with the gate clear it stands where the layout says");
        BlockPos beside = TownLights.standingPlace(wanted, null, none, pos -> !pos.equals(wanted));
        expect(helper, !beside.equals(wanted), "a chest there is kept, got %s", beside.toShortString());
        // Every block of the two verges at street level is a player's.
        BlockPos raised = TownLights.standingPlace(wanted, null, none, pos -> pos.getY() > wanted.getY());
        expect(
                helper,
                raised.getY() > wanted.getY(),
                "with the verges full it goes up, got %s",
                raised.toShortString());
        BlockPos rack = TownLights.standingPlace(wanted, wanted, none, pos -> true);
        expect(
                helper,
                !rack.equals(wanted) && !rack.west().equals(wanted),
                "the box keeps clear of the breaker and of the place to stand at it, got %s",
                rack.toShortString());
        // A colony built before #2253 stood its breaker one row north of the layout's, east of the gate.
        BlockPos before = wanted.east(4).north(1);
        expect(
                helper,
                TownLights.standingPlace(wanted, null, before::equals, pos -> true)
                        .equals(before),
                "a breaker that stood before the move is found, and no second one is stood");
        BlockPos stood = wanted.east(5).north(7);
        expect(
                helper,
                TownLights.standingPlace(wanted, null, stood::equals, pos -> true)
                        .equals(stood),
                "one that stands already is found again");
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

    /** Data of version 2, powered and with no notice recorded, as a world saved before this build holds it (#2217). */
    @GameTest
    public void thePowerOfVersionTwoLoadsPoweredWithNothingToTell(GameTestHelper helper) {
        CompoundTag saved = new CompoundTag();
        saved.putInt("version", 2);
        saved.putBoolean("powered", true);
        saved.putLong("since", 12_345L);
        TownPower loaded = TownPower.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();
        expect(
                helper,
                loaded.isReadable()
                        && loaded.powered()
                        && loaded.since().equals(Optional.of(12_345L))
                        && loaded.migratedPowered().isEmpty(),
                "version 2 reads as powered, with no notice owed");
        helper.succeed();
    }

    /** A player who has never played in this world has no repairs to be told about (#2217). */
    @GameTest
    public void aNewcomerHearsNothingOfOldRepairs(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer crew = player(helper, "Newcomer", helper.absolutePos(BREAKER));
        TownPower world = load(entry("fuel_pump", "pump_motor", "fuel_valve"));
        WorldData.with(server, TownPower.TYPE, world, () -> PowerMigrationNotice.tell(crew.player()));
        helper.startSequence()
                .thenIdle(5)
                .thenExecute(() -> expect(helper, notices(crew).isEmpty(), "a newcomer hears nothing"))
                .thenSucceed();
    }

    /** The keys of the power notices {@code crew} was sent. */
    private static List<String> notices(MockPlayer crew) {
        return crew.chatMessages().stream()
                .map(CueLines::keyOf)
                .filter(key -> key.startsWith("message.deepcharter.power_notice"))
                .toList();
    }

    /** Gives {@code player} play time, as one who has been in this world before has. */
    private static void hasPlayed(ServerPlayer player) {
        player.getStats().setValue(player, Stats.CUSTOM.get(Stats.PLAY_TIME), 100);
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

    /** Joy speaks once the light has crossed the town, by the saved time, so a restart in between changes nothing. */
    @GameTest
    public void thePowerOnMessageComesWhenTheTownIsLit(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        TransmissionData transmissions = new TransmissionData();
        WorldData.swap(server)
                .with(TownPower.TYPE, new TownPower())
                .with(TransmissionData.TYPE, transmissions)
                .with(CharterData.TYPE, new CharterData())
                .run(() -> {
                    MockPlayer crew = player(helper, "Lamplighter", helper.absolutePos(BREAKER));
                    charter(helper, crew.player());
                    CharterId charter = Charters.readableCharterOf(
                                    server, crew.player().getUUID())
                            .orElseThrow()
                            .id();
                    int lighting = TownLights.lightingTicks(server);
                    expect(helper, lighting > 20, "the light takes some seconds to cross, got %s ticks", lighting);
                    expect(helper, Terminals.powerOn(crew.player()), "the power goes on");
                    expect(helper, !TransmissionTriggers.pollPower(server), "the town is not lit yet");
                    expect(helper, powerOnTold(transmissions, charter) == 0, "so nobody has heard of it");

                    // The world as a restart finds it some time later: only the saved start time says it is lit.
                    long since = server.overworld().getGameTime() - lighting;
                    WorldData.replace(server, TownPower.TYPE, powerSince(since));
                    expect(helper, TransmissionTriggers.pollPower(server), "the town is lit");
                    expect(helper, TransmissionTriggers.pollPower(server), "and stays lit");
                    expect(helper, powerOnTold(transmissions, charter) == 1, "the charter hears of it once");
                });
        helper.succeed();
    }

    /** The notice outlives the server run that migrated the save, and a player is told it once ever (#2217). */
    @GameTest
    public void theNoticeReachesAPlayerWhoFirstJoinsInALaterRun(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer crew = player(helper, "Latecomer", helper.absolutePos(BREAKER));
        hasPlayed(crew.player());
        TownPower[] world = {reload(load(entry("fuel_pump", "pump_motor", "fuel_valve")))};
        WorldData.with(server, TownPower.TYPE, world[0], () -> PowerMigrationNotice.tell(crew.player()));
        world[0] = reload(world[0]);
        WorldData.with(server, TownPower.TYPE, world[0], () -> PowerMigrationNotice.tell(crew.player()));
        helper.startSequence()
                .thenIdle(5)
                .thenExecute(() -> {
                    int told = notices(crew).size();
                    expect(helper, told == 1, "told once across two later runs, got %s", told);
                })
                .thenSucceed();
    }

    private static TownPower reload(TownPower world) {
        return TownPower.CODEC
                .parse(
                        NbtOps.INSTANCE,
                        TownPower.CODEC.encodeStart(NbtOps.INSTANCE, world).getOrThrow())
                .getOrThrow();
    }

    @GameTest
    public void aRepairedOldWorldIsToldOnceWhatReplacedTheParts(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        Map<String, TownPower> worlds = new LinkedHashMap<>();
        worlds.put("message.deepcharter.power_notice.powered", load(entry("fuel_pump", "pump_motor", "fuel_valve")));
        worlds.put("message.deepcharter.power_notice.dark", load(entry("fuel_pump", "pump_motor")));
        worlds.put("", load());
        int[] run = {0};
        Map<MockPlayer, String> expected = new LinkedHashMap<>();
        worlds.forEach((key, world) -> {
            // Joined before the swap, so that the join itself tells nothing.
            MockPlayer crew = player(helper, "Veteran" + run[0]++, helper.absolutePos(BREAKER));
            hasPlayed(crew.player());
            expected.put(crew, key);
            WorldData.with(server, TownPower.TYPE, world, () -> {
                PowerMigrationNotice.tell(crew.player());
                PowerMigrationNotice.tell(crew.player());
            });
        });
        // A mock player reads what it was sent on its own tick.
        helper.startSequence()
                .thenIdle(5)
                .thenExecute(() -> expected.forEach((crew, key) -> {
                    List<String> told = notices(crew);
                    expect(
                            helper,
                            told.equals(key.isEmpty() ? List.of() : List.of(key)),
                            "expected %s, told %s",
                            key,
                            told);
                }))
                .thenSucceed();
    }

    /** The crosshair offers the box's fuse and asks for it at the breaker, and says neither once the power is on. */
    @GameTest
    public void theCrosshairExplainsTheBoxAndTheBreakerWhileThePowerIsOff(GameTestHelper helper) {
        MockPlayer crew = player(helper, "Reader", helper.absolutePos(BREAKER));
        Map<BlockState, String> hints = new LinkedHashMap<>();
        BlockState rack = ColonyKit.FUSE_RACK.defaultBlockState();
        BlockState breaker = ColonyKit.BREAKER.defaultBlockState();
        hints.put(rack.setValue(TextureProperties.ACTIVE, true), "hint.deepcharter.take_fuse");
        hints.put(rack.setValue(TextureProperties.ACTIVE, false), "");
        hints.put(breaker.setValue(TextureProperties.ACTIVE, false), "hint.deepcharter.put_fuse");
        hints.put(breaker.setValue(TextureProperties.ACTIVE, true), "");
        hints.forEach((state, expected) -> {
            String hint = BlockReadouts.SHARED
                    .readout(state, helper.getLevel(), helper.absolutePos(BREAKER), crew.player())
                    .flatMap(BlockReadouts.Readout::hint)
                    .map(line -> line.getContents() instanceof TranslatableContents words ? words.getKey() : "?")
                    .orElse("");
            expect(helper, hint.equals(expected), "%s should hint '%s', got '%s'", state, expected, hint);
        });
        helper.succeed();
    }

    /** A chunk that loads is drawn as the power says, lever and all: what a chunk away at the fuse's time needs. */
    @GameTest(environment = SharedEnvironments.COLONY_POWER_CHUNK, maxTicks = FarChunks.AWAIT_BUDGET_TICKS)
    public void aChunkThatLoadsIsDrawnAsThePowerSays(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerLevel level = server.overworld();
        ColonySite.Placed colony = Colony.placed(server)
                .orElseThrow(() -> failure(helper, "the colony was not built when the server started"));
        ColonyChunks.whenTicking(helper, level, ColonyChunks.of(colony), () -> true, () -> {
            BlockPos breaker = TownLights.breaker(server).orElseThrow();
            ChunkPos chunk = ChunkPos.containing(breaker);
            TownLights.drawChunk(server, chunk, TownPowers.on());
            boolean up = level.getBlockState(breaker).getValue(TextureProperties.ACTIVE);
            int lit = 0;
            int wrong = 0;
            for (ColonyLayout.Light light :
                    ColonyLayout.read(server).power().orElseThrow().lights()) {
                BlockPos pos = colony.center().offset(light.at());
                if (level.getBlockState(pos).getLightEmission() > 0) {
                    lit++;
                    wrong += ChunkPos.containing(pos).equals(chunk) ? 0 : 1;
                }
            }
            TownLights.drawChunk(server, chunk, TownPower.get(server));
            expect(helper, up, "the lever goes up with the chunk");
            expect(helper, lit > 0 && wrong == 0, "only that chunk's lights come on: %s lit, %s elsewhere", lit, wrong);
        });
    }

    @GameTest
    public void aPowerFileFromAnOlderMinecraftLoadsUnchanged(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        int olderDataVersion = 4000;
        try {
            Path dir = Files.createTempDirectory("power-saved-data");
            try (SavedDataStorage first = new SavedDataStorage(dir, server.getFixerUpper(), server.registryAccess())) {
                first.computeIfAbsent(TownPower.TYPE).setDirty();
                first.saveAndJoin();
            }
            Path file;
            try (Stream<Path> files = Files.walk(dir)) {
                file = files.filter(path -> path.toString().endsWith(".dat"))
                        .findFirst()
                        .orElseThrow();
            }
            CompoundTag stamped = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
            CompoundTag old = new CompoundTag();
            old.putInt("version", 1);
            ListTag terminals = new ListTag();
            terminals.add(entry("fuel_pump", "pump_motor", "fuel_valve"));
            old.put("terminals", terminals);
            stamped.put("data", old);
            NbtIo.writeCompressed(NbtUtils.addDataVersion(stamped, olderDataVersion), file);
            try (SavedDataStorage second = new SavedDataStorage(dir, server.getFixerUpper(), server.registryAccess())) {
                TownPower loaded = second.computeIfAbsent(TownPower.TYPE);
                expect(helper, loaded.isReadable() && loaded.powered(), "the fixer should leave our data readable");
            }
            try (Stream<Path> files = Files.walk(dir)) {
                for (Path path : files.sorted(Comparator.reverseOrder()).toList()) {
                    Files.delete(path);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        helper.succeed();
    }

    /** A slot that shows saved state must lock, or a stack taken out of it is a copy of what the state still holds. */
    @GameTest
    public void aSlotOverMirroredStateMustLock(GameTestHelper helper) {
        SlotRule open = new SlotRule(
                stack -> true, stack -> Component.empty(), stack -> Optional.empty(), Optional.empty(), false, 1);
        boolean refused = false;
        try {
            new SlottedMenu(MenuType.GENERIC_9x1, 1) {
                {
                    addRuleSlot(new MirrorContainer(1), 0, 0, 0, open);
                }

                @Override
                public ItemStack quickMoveStack(Player player, int index) {
                    return ItemStack.EMPTY;
                }

                @Override
                public boolean stillValid(Player player) {
                    return false;
                }
            };
        } catch (IllegalArgumentException expected) {
            refused = true;
        }
        expect(helper, refused, "a mirrored slot that does not lock should be refused");
        helper.succeed();
    }

    /**
     * Every block on the colony's pad that gives light (lamps, light blocks, lit signs and any other), but the chapel
     * candle and the contract terminal, which burn with no power. Read from what stands there, not from the switched
     * list, so a light left off that list by mistake is counted (#2217).
     */
    private static List<BlockPos> burning(ServerLevel level, ColonySite.Placed colony) {
        int half = ColonyTuning.DEFAULT.padSize() / 2;
        BlockPos centre = colony.center();
        BlockPos candle = TestColony.anchor(colony, ColonyAnchor.CHAPEL_CANDLE);
        BlockPos contract = TestColony.anchor(colony, ColonyAnchor.CONTRACT_TERMINAL);
        List<BlockPos> burning = new ArrayList<>();
        for (BlockPos pos : BlockPos.betweenClosed(
                centre.offset(-half, 1, -half),
                centre.offset(half - 1, ColonyTuning.DEFAULT.clearHeight(), half - 1))) {
            BlockState state = level.getBlockState(pos);
            // A terminal is two blocks tall, so its upper half is as exempt as its anchor.
            // A lit sign's letters glow and light nothing around them, so it is counted by its state.
            boolean litSign = state.is(ColonyKit.ENAMEL_SIGN)
                    && state.getValue(TextureProperties.ACTIVE)
                    && glows(Integer.parseInt(state.getValues()
                            .filter(value -> value.property().getName().equals("tile"))
                            .findFirst()
                            .orElseThrow()
                            .valueName()));
            if ((state.getLightEmission() > 0 || litSign)
                    && !pos.equals(candle)
                    && !pos.equals(contract)
                    && !pos.equals(contract.above())) {
                burning.add(pos.immutable());
            }
        }
        return burning;
    }

    /** Whether a sign tile has letters that glow: its model with the power on differs from its model without. */
    private static boolean glows(int tile) {
        return !signModel("sign_" + tile).equals(signModel("sign_" + tile + "_off"));
    }

    private static JsonElement signModel(String name) {
        String path = "/assets/deepcharter/models/block/colony/" + name + ".json";
        try (InputStream in = Objects.requireNonNull(TownPowerTest.class.getResourceAsStream(path), path)) {
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static int powerOnTold(TransmissionData data, CharterId charter) {
        return (int) data.progress(charter).fired().stream()
                .filter(id -> id.getPath().equals("t02"))
                .count();
    }

    private static TownPower powerSince(long since) {
        CompoundTag saved = new CompoundTag();
        saved.putInt("version", TownPower.VERSION);
        saved.putBoolean("powered", true);
        saved.putLong("since", since);
        return TownPower.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();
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

    /**
     * The layout's switched blocks are the ones the colony builds, and every one is out while there is no power. Of
     * all the town's lamps and panels one is lit: the Continuity Office's emergency lamp (#2223), which is on no
     * switched list, so the fuse and a chunk drawn again, as after a restart, leave it alone.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS)
    public void theNewColonyIsDarkButForTheChapelCandleAndTheOfficeLamp(GameTestHelper helper) {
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
            BlockPos lamp = colony.center().offset(EMERGENCY_LAMP);
            Set<BlockPos> batteries = Set.of(lamp, colony.center().offset(GATE_LAMP));
            Set<BlockPos> burning = new HashSet<>(burning(level, colony));
            expect(
                    helper,
                    burning.equals(batteries),
                    "with no power only the battery lamps at %s are lit, got %s",
                    batteries,
                    burning);
            ChunkPos chunk = ChunkPos.containing(lamp);
            TownLights.drawChunk(level.getServer(), chunk, TownPowers.on());
            boolean throughTheFuse = burning(level, colony).contains(lamp);
            TownLights.drawChunk(level.getServer(), chunk, new TownPower());
            expect(helper, throughTheFuse, "the office lamp stays lit when the power goes on");
            expect(
                    helper,
                    new HashSet<>(burning(level, colony)).equals(batteries),
                    "and when the chunk is drawn dark again");
            BlockState candle = level.getBlockState(TestColony.anchor(colony, ColonyAnchor.CHAPEL_CANDLE));
            expect(helper, candle.getLightEmission() > 0, "%s", "the chapel candle burns with no power, got " + candle);
            BlockPos plinth = TestColony.anchor(colony, ColonyAnchor.CONTRACT_TERMINAL);
            // Another test of this batch may have powered the town and left the block lit.
            TerminalActivity.sync(level, plinth);
            BlockState contract = level.getBlockState(plinth);
            expect(
                    helper,
                    !contract.getValue(TextureProperties.ACTIVE),
                    "%s",
                    "with a Haul Road the town's contract terminal is dark with the town, got " + contract);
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
