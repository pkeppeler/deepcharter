package io.github.pkeppeler.deepcharter.colony.plinth;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterEvents;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.colony.ColonyTuning;
import io.github.pkeppeler.deepcharter.handbook.Notes;
import io.github.pkeppeler.deepcharter.layer.BlockReadouts;
import io.github.pkeppeler.deepcharter.ore.Find;
import io.github.pkeppeler.deepcharter.ore.FindKind;
import io.github.pkeppeler.deepcharter.ore.FindRegistry;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodStrongbox;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.PartUnits;
import io.github.pkeppeler.deepcharter.wreck.WreckEvents;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The find sets (#1878, ADR 0144): each layer's six finds make one set, and a charter that places a whole set on its
 * plinth at the colony gets that layer's reward. The collection belongs to the charter: any member's placed find counts
 * for everyone, as a Note does. A placed find stays on its plinth for good, so "sell it now or keep it for the set" is
 * a real choice. Each charter has one plinth per set, chosen by the set's first find.
 *
 * <p>What each set pays, switched on the moment it completes, for every member:
 *
 * <ul>
 *   <li>layer 1, the claim-era tools: the charter's scanners glint at finds from tier 1, and look for them {@link
 *       FindSetTuning#perkRangeFactor} times as far ({@code ScanSlice});
 *   <li>layer 2, the first colony's relics: the first colony's vault appears in layer 2 on the charter's scanners
 *       ({@link FirstColonyVault}), with the payroll and the colony strongbox in it;
 *   <li>layer 3, the fossils: the fossil sensor, which the plinth hands to each member who asks.
 * </ul>
 *
 * <p>Completing a set also files the set's Note in every member's handbook ({@link Notes#setNote}). Everything is read
 * through {@link FindSetData}: while it or the charters cannot be read, the plinth refuses and says so, and the
 * scanner shows no reward. Nothing on a tick, join or callback path throws.
 */
public final class FindSets {
    private FindSets() {}

    static void init() {
        FindSetsSyncPayload.register();
        ServerPlayerEvents.JOIN.register(
                player -> FindSetsSyncPayload.send(player.level().getServer(), player));
        CharterEvents.FOUNDED.register((server, charter) -> sendAll(server, charter.roster()));
        CharterEvents.REVIVED.register((server, charter, director) -> sendAll(server, List.of(director)));
        CharterEvents.JOINED.register((server, charter, player) -> sendAll(server, List.of(player)));
        CharterEvents.LEFT.register((server, charter, player) -> sendAll(server, List.of(player)));
        PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, blockEntity) -> {
            if (blockEntity instanceof PlinthBlockEntity plinth && !mayBreak(plinth)) {
                // action-bar: deepcharter.find_set.refusal.for_good
                player.sendOverlayMessage(Component.translatable("deepcharter.find_set.refusal.for_good"));
                return false;
            }
            return true;
        });
        WreckEvents.WRECKED.register(FindSets::sendStrongboxHome);
        BlockReadouts.SHARED.addHint(FindSets::hint);
    }

    /** The readout's hint (#859) for a plinth, by how far its set has come, and for the vault's door. */
    private static Optional<Component> hint(BlockState state, Level level, BlockPos pos, Player viewer) {
        if (state.is(PlinthRegistry.VAULT)) {
            return Optional.of(Component.translatable(
                    state.getValue(VaultBlock.OPEN)
                            ? "deepcharter.find_set.hint.vault_open"
                            : "deepcharter.find_set.hint.vault"));
        }
        if (!state.is(PlinthRegistry.PLINTH)) {
            return Optional.empty();
        }
        if (!(level.getBlockEntity(pos) instanceof PlinthBlockEntity plinth)
                || plinth.kind().isEmpty()) {
            return Optional.of(Component.translatable("deepcharter.find_set.hint.plinth"));
        }
        return Optional.of(
                plinth.complete()
                        ? Component.translatable("deepcharter.find_set.hint.whole")
                        : Component.translatable(
                                "deepcharter.find_set.hint.progress",
                                plinth.placed().size(),
                                Find.of(plinth.kind().get()).size()));
    }

    /** The world's readable find sets, or empty (logged once) while they or the charters cannot be read. */
    static Optional<FindSetData> readable(MinecraftServer server) {
        if (!Charters.isReadable(server)) {
            return Optional.empty();
        }
        return Optional.of(FindSetData.get(server)).filter(FindSetData::isReadable);
    }

    /**
     * Whether {@code charter} has completed {@code kind}'s set: false while the sets cannot be read. Never throws, so a
     * tick or a client sync may ask.
     */
    public static boolean complete(MinecraftServer server, CharterId charter, FindKind kind) {
        return readable(server).map(data -> data.complete(charter, kind)).orElse(false);
    }

    /** The sets {@code player}'s charter has completed, none for a player on no charter. Never throws. */
    static Set<FindKind> completedFor(MinecraftServer server, UUID player) {
        Set<FindKind> done = EnumSet.noneOf(FindKind.class);
        Optional<FindSetData> data = readable(server);
        Optional<Charter> charter = Charters.readableCharterOf(server, player);
        if (data.isPresent() && charter.isPresent()) {
            for (FindKind kind : FindKind.values()) {
                if (data.get().complete(charter.get().id(), kind)) {
                    done.add(kind);
                }
            }
        }
        return done;
    }

    /**
     * Why {@code player} may not stand a plinth at {@code pos}: it stands only on the colony's pad, from its ground up
     * to the height the pad is cleared to, and for a player on a charter. Empty when it may.
     */
    public static Optional<Component> placeRefusal(ServerPlayer player, BlockPos pos) {
        MinecraftServer server = player.level().getServer();
        if (Charters.readableCharterOf(server, player.getUUID()).isEmpty()) {
            return Optional.of(Component.translatable("deepcharter.find_set.refusal.no_charter"));
        }
        Optional<ColonySite.Placed> colony = Colony.placed(server);
        if (colony.isEmpty() || !onPad(player.level(), pos, colony.get())) {
            return Optional.of(Component.translatable("deepcharter.find_set.refusal.colony_only"));
        }
        return Optional.empty();
    }

    /** On the colony's pad: inside its square, from its ground to the height it is cleared to. */
    static boolean onPad(Level level, BlockPos pos, ColonySite.Placed colony) {
        int half = ColonyTuning.DEFAULT.padSize() / 2;
        return level.dimension() == Level.OVERWORLD
                && Math.abs(pos.getX() - colony.center().getX()) <= half
                && Math.abs(pos.getZ() - colony.center().getZ()) <= half
                && pos.getY() >= colony.groundY()
                && pos.getY() <= colony.groundY() + ColonyTuning.DEFAULT.clearHeight();
    }

    /** A plinth stands for the charter of whoever stood it. */
    static void claim(ServerPlayer player, PlinthBlockEntity plinth) {
        Charters.readableCharterOf(player.level().getServer(), player.getUUID())
                .ifPresent(charter -> plinth.claim(charter.id()));
    }

    /** A plinth comes away while nothing is on it: a find placed on it stays for good. */
    public static boolean mayBreak(PlinthBlockEntity plinth) {
        return plinth.placed().isEmpty();
    }

    /**
     * Places the find {@code stack} holds on {@code plinth} for {@code player}'s charter, for good, and completes the
     * set when it was the last. Refuses, and says why, a find of another set, one the set has already, another
     * charter's plinth, a second plinth of a set the charter has one of, and unreadable saved data.
     */
    public static void place(ServerPlayer player, PlinthBlockEntity plinth, ItemStack stack) {
        Optional<Component> refusal = placeOrRefuse(player, plinth, stack);
        // action-bar: deepcharter.find_set.refusal.unreadable deepcharter.find_set.refusal.no_charter
        // action-bar: deepcharter.find_set.refusal.other_charter deepcharter.find_set.refusal.other_set
        // action-bar: deepcharter.find_set.refusal.has_it deepcharter.find_set.placed
        refusal.ifPresent(player::sendOverlayMessage);
    }

    private static Optional<Component> placeOrRefuse(ServerPlayer player, PlinthBlockEntity plinth, ItemStack stack) {
        Optional<Find> held = FindRegistry.findOf(stack);
        if (held.isEmpty() || !(plinth.getLevel() instanceof ServerLevel level)) {
            return Optional.empty();
        }
        Find find = held.get();
        MinecraftServer server = level.getServer();
        Optional<FindSetData> readable = readable(server);
        if (readable.isEmpty()) {
            return Optional.of(Component.translatable("deepcharter.find_set.refusal.unreadable"));
        }
        FindSetData data = readable.get();
        Optional<Charter> charter = Charters.readableCharterOf(server, player.getUUID());
        if (charter.isEmpty()) {
            return Optional.of(Component.translatable("deepcharter.find_set.refusal.no_charter"));
        }
        CharterId id = charter.get().id();
        if (plinth.charter().isEmpty()) {
            plinth.claim(id);
        } else if (!plinth.charter().get().equals(id)) {
            return Optional.of(Component.translatable("deepcharter.find_set.refusal.other_charter"));
        }
        FindKind kind = find.kind();
        Optional<FindKind> set = plinth.kind();
        if (set.isPresent() && set.get() != kind) {
            return Optional.of(Component.translatable(
                    "deepcharter.find_set.refusal.other_set",
                    Component.translatable(set.get().nameKey())));
        }
        GlobalPos here = FindSetData.at(level.dimension(), plinth.getBlockPos());
        Optional<GlobalPos> standing = data.plinth(id, kind);
        if (set.isEmpty() && standing.isPresent() && !standing.get().equals(here)) {
            if (!gone(server, standing.get())) {
                BlockPos at = standing.get().pos();
                // Chat, not the action bar: a set's name and three coordinates do not fit the bar's one line.
                player.sendSystemMessage(Component.translatable(
                        "deepcharter.find_set.refusal.one_plinth",
                        Component.translatable(kind.nameKey()),
                        at.getX(),
                        at.getY(),
                        at.getZ()));
                return Optional.empty();
            }
            // The plinth the record names is no plinth any more (a command took it): this one carries the set on.
            data.movePlinth(id, kind, here);
        }
        if (data.placed(id, kind).contains(find)) {
            return Optional.of(Component.translatable("deepcharter.find_set.refusal.has_it", stack.getHoverName()));
        }
        data.place(id, find, here);
        stack.consume(1, player);
        Set<Find> placed = data.placed(id, kind);
        boolean complete = data.complete(id, kind);
        plinth.show(kind, placed, complete ? level.getGameTime() : PlinthBlockEntity.NEVER);
        level.playSound(null, plinth.getBlockPos(), DeepSound.FIND_SET_PLACE.event(), SoundSource.BLOCKS, 1f, 1f);
        if (complete) {
            complete(level, id, kind, plinth.getBlockPos());
            return Optional.empty();
        }
        return Optional.of(Component.translatable(
                "deepcharter.find_set.placed",
                stack.getHoverName(),
                placed.size(),
                Find.of(kind).size()));
    }

    /** Whether the plinth the record names at {@code pos} is loaded and no longer a plinth. */
    private static boolean gone(MinecraftServer server, GlobalPos pos) {
        ServerLevel level = server.getLevel(pos.dimension());
        return level != null
                && level.isLoaded(pos.pos())
                && !(level.getBlockEntity(pos.pos()) instanceof PlinthBlockEntity);
    }

    /**
     * The set is whole: plays its moment, files its Note, switches its reward on and tells every member online. Called
     * once, by the find that completes it.
     */
    private static void complete(ServerLevel level, CharterId charter, FindKind kind, BlockPos plinth) {
        MinecraftServer server = level.getServer();
        level.playSound(null, plinth, DeepSound.FIND_SET_COMPLETE.event(), SoundSource.BLOCKS, 2f, 1f);
        Notes.fileFor(server, charter, Notes.setNote(kind));
        switch (kind) {
            case CLAIM_TOOLS, FOSSILS -> {}
            case COLONY_RELICS -> FirstColonyVault.make(server, charter);
        }
        Optional<Charter> found = Charters.readableFind(server, charter);
        found.ifPresent(members -> {
            sendAll(server, members.roster());
            for (UUID member : members.roster()) {
                ServerPlayer online = server.getPlayerList().getPlayer(member);
                if (online != null) {
                    online.sendSystemMessage(Component.translatable("deepcharter.find_set.complete." + kind.id()));
                }
            }
        });
        DeepCharter.LOGGER.info("Charter {} completed the {} find set", charter, kind.id());
    }

    /**
     * Used with an empty hand: says how far the plinth's set has come ("4 of 6") or that it is whole. A whole layer 2
     * set's plinth (the pit bell) hands its user what came home from the charter's wrecked strongboxes; a whole layer 3
     * set's hands a member a fossil sensor, if they carry none.
     */
    public static void use(ServerPlayer player, PlinthBlockEntity plinth) {
        MinecraftServer server = player.level().getServer();
        Optional<FindKind> set = plinth.kind();
        if (set.isEmpty()) {
            // action-bar: deepcharter.find_set.empty
            player.sendOverlayMessage(Component.translatable("deepcharter.find_set.empty"));
            return;
        }
        FindKind kind = set.get();
        if (!plinth.complete()) {
            // action-bar: deepcharter.find_set.progress
            player.sendOverlayMessage(Component.translatable(
                    "deepcharter.find_set.progress",
                    plinth.placed().size(),
                    Find.of(kind).size()));
            return;
        }
        Optional<CharterId> owner = plinth.charter();
        Optional<Charter> charter = Charters.readableCharterOf(server, player.getUUID());
        Optional<FindSetData> data = readable(server);
        boolean member =
                owner.isPresent() && charter.isPresent() && charter.get().id().equals(owner.get());
        if (!member || data.isEmpty()) {
            // action-bar: deepcharter.find_set.whole.claim_tools deepcharter.find_set.whole.colony_relics
            // action-bar: deepcharter.find_set.whole.fossils
            player.sendOverlayMessage(Component.translatable("deepcharter.find_set.whole." + kind.id()));
            return;
        }
        switch (kind) {
            case CLAIM_TOOLS ->
                // action-bar: deepcharter.find_set.whole.claim_tools
                player.sendOverlayMessage(Component.translatable("deepcharter.find_set.whole.claim_tools"));
            case COLONY_RELICS -> handReturns(player, data.get(), owner.get());
            case FOSSILS -> handSensor(player);
        }
    }

    private static void handReturns(ServerPlayer player, FindSetData data, CharterId charter) {
        List<ItemStack> returns = data.takeReturns(charter);
        if (returns.isEmpty()) {
            // action-bar: deepcharter.find_set.whole.colony_relics
            player.sendOverlayMessage(Component.translatable("deepcharter.find_set.whole.colony_relics"));
            return;
        }
        for (ItemStack stack : returns) {
            if (!player.getInventory().add(stack)) {
                player.spawnAtLocation(player.level(), stack);
            }
        }
        // action-bar: deepcharter.find_set.returns_taken
        player.sendOverlayMessage(Component.translatable("deepcharter.find_set.returns_taken", returns.size()));
    }

    private static void handSensor(ServerPlayer player) {
        ItemStack sensor = new ItemStack(PartUnits.unit(ComponentTrack.FOSSIL_SENSOR));
        if (player.getInventory().contains(sensor)) {
            // action-bar: deepcharter.find_set.whole.fossils
            player.sendOverlayMessage(Component.translatable("deepcharter.find_set.whole.fossils"));
            return;
        }
        if (!player.getInventory().add(sensor)) {
            player.spawnAtLocation(player.level(), sensor);
        }
        // action-bar: deepcharter.find_set.sensor_given
        player.sendOverlayMessage(Component.translatable("deepcharter.find_set.sensor_given"));
    }

    /**
     * Puts the saved record's finds back on {@code plinth} when they differ from what it shows: after a restart that
     * lost the block entity's last save, or a plinth that carried a set on from one that is gone. Never throws.
     */
    static void reconcile(ServerLevel level, PlinthBlockEntity plinth) {
        Optional<FindSetData> data = readable(level.getServer());
        Optional<CharterId> charter = plinth.charter();
        Optional<FindKind> set = plinth.kind();
        if (data.isEmpty() || charter.isEmpty() || set.isEmpty()) {
            return;
        }
        GlobalPos here = FindSetData.at(level.dimension(), plinth.getBlockPos());
        if (!data.get().plinth(charter.get(), set.get()).equals(Optional.of(here))) {
            return;
        }
        Set<Find> saved = data.get().placed(charter.get(), set.get());
        if (!saved.equals(plinth.placed())) {
            boolean whole = saved.containsAll(Find.of(set.get()));
            long at = whole
                    ? (plinth.completedAt() == PlinthBlockEntity.NEVER
                            ? level.getGameTime() - FindSetTuning.DEFAULT.momentTicks()
                            : plinth.completedAt())
                    : PlinthBlockEntity.NEVER;
            plinth.show(set.get(), saved, at);
        }
    }

    /**
     * A wrecked pod's strongbox sends what it held home to the pod's owner charter (#1878): it waits at the charter's
     * pit bell, and the members online are told. A pod with no owner, or a box whose state cannot be read, keeps it.
     */
    private static void sendStrongboxHome(PodEntity pod) {
        if (!(pod.level() instanceof ServerLevel level)) {
            return;
        }
        Optional<PodStrongbox> box = PodStrongbox.readable(pod);
        Optional<PodComponents.Registration> registration = PodComponents.registration(pod);
        Optional<FindSetData> data = readable(level.getServer());
        if (box.isEmpty() || !box.get().holdsAnything() || registration.isEmpty() || data.isEmpty()) {
            return;
        }
        CharterId owner = registration.get().owner();
        List<ItemStack> home = PodStrongbox.takeAll(pod);
        data.get().addReturns(owner, home);
        Charters.readableFind(level.getServer(), owner).ifPresent(charter -> {
            for (UUID member : charter.roster()) {
                ServerPlayer online = level.getServer().getPlayerList().getPlayer(member);
                if (online != null) {
                    online.sendSystemMessage(Component.translatable(
                            "deepcharter.find_set.strongbox_home",
                            registration.get().serial(),
                            home.size()));
                }
            }
        });
    }

    /** Tells each of {@code players} online what their charter's sets pay now. */
    static void sendAll(MinecraftServer server, Iterable<UUID> players) {
        for (UUID id : players) {
            ServerPlayer online = server.getPlayerList().getPlayer(id);
            if (online != null) {
                FindSetsSyncPayload.send(server, online);
            }
        }
    }
}
