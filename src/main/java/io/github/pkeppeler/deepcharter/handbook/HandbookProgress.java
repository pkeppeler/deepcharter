package io.github.pkeppeler.deepcharter.handbook;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterEvents;
import io.github.pkeppeler.deepcharter.charter.Charters;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementProgress;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Directive progress, which belongs to the charter: a directive one member completes is complete for everyone on it,
 * and a new member inherits what is done. The first step, {@link #JOIN_CHARTER}, is founding or joining a charter, and
 * every other step waits on it (#1585): a player on no charter completes nothing. What such a player saved before that
 * rule ({@link PersonalHandbookData}) is still theirs, and carries into a charter they found ({@link ProgressCarry}). A
 * directive is complete when the advancement with its id is done for one online member. Our own code reaches that
 * through {@link Directives#fire}; a vanilla criterion reaches it by the poll in {@link #sweep}. A directive {@link
 * #sweep} records that finishes a chapter fires {@link HandbookEvents#CHAPTER_COMPLETED}.
 *
 * <p>A player's directive advancements mirror their current charter, or their own progress on none: on join, on founding or joining
 * a charter, and on leaving one, the player is given the advancements of the directives the charter has done and loses the
 * others. A joiner's own progress therefore completes none of the charter's steps, and what a player did on another charter
 * earns this one nothing.
 *
 * <p>Everything on a tick, join or sync path reads through {@link #readableData}: when the saved charters or the saved progress
 * are of a version this build cannot read, it logs once and does nothing, and {@link #completedFor} is empty.
 * {@link HandbookProgressData#completed} is an explicit call and throws instead.
 */
public final class HandbookProgress {
    /** Chapter 1's first step: found or join a charter. Every charter has done it. */
    public static final Identifier JOIN_CHARTER =
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "handbook/welcome/join_charter");

    /** The players told since they logged in that Directives wait on a charter ({@link #waitsOnACharter}). */
    private static final Set<UUID> TOLD = ConcurrentHashMap.newKeySet();

    private HandbookProgress() {}

    /** Syncs progress to clients, mirrors it into advancements, and polls vanilla criteria. */
    static void register() {
        HandbookSyncPayload.register();
        ServerPlayerEvents.JOIN.register(player -> refresh(player.level().getServer(), player));
        ServerPlayConnectionEvents.DISCONNECT.register(
                (handler, server) -> TOLD.remove(handler.getPlayer().getUUID()));
        CharterEvents.FOUNDED.register((server, charter) -> refreshAll(server, charter.roster()));
        CharterEvents.REVIVED.register((server, charter, director) -> refreshAll(server, List.of(director)));
        CharterEvents.JOINED.register((server, charter, player) -> refreshAll(server, List.of(player)));
        CharterEvents.LEFT.register((server, charter, player) -> refreshAll(server, List.of(player)));
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                if (player.tickCount % HandbookTuning.DEFAULT.progressPollTicks() == 0) {
                    sweep(player);
                }
            }
        });
    }

    /**
     * The directives complete for {@code player}: those of their charter, or their own when they are on none. Empty, and logged
     * once, while the saved charters or progress are unreadable.
     */
    public static Set<Identifier> completedFor(MinecraftServer server, UUID player) {
        Optional<HandbookProgressData> data = readableData(server);
        if (data.isEmpty()) {
            return Set.of();
        }
        Optional<Charter> charter = Charters.readableCharterOf(server, player);
        if (charter.isPresent()) {
            return data.get().completed(charter.get().id());
        }
        return readablePersonal(server)
                .map(personal -> personal.directives(player))
                .orElse(Set.of());
    }

    /**
     * Completes, for {@code player}'s charter, every directive whose advancement {@code player} has finished. A player
     * on no charter completes nothing: founding or joining one is the first step, and the first such deed says so
     * ({@link #waitsOnACharter}). Does nothing while the saved charters or progress are unreadable.
     */
    public static void sweep(ServerPlayer player) {
        MinecraftServer server = player.level().getServer();
        Optional<HandbookProgressData> readable = readableData(server);
        if (readable.isEmpty()) {
            return;
        }
        Optional<Charter> charter = Charters.readableCharterOf(server, player.getUUID());
        Set<Identifier> directives = HandbookChapters.directivesOrEmpty(server);
        if (charter.isEmpty()) {
            if (!TOLD.contains(player.getUUID()) && didAStepAlone(server, player, directives)) {
                waitsOnACharter(player);
            }
            return;
        }
        HandbookProgressData data = readable.get();
        // Recorded before reading what is done, so a charter saved without it announces no chapter it had finished.
        boolean changed = signedOn(directives, data, charter.get());
        Set<Identifier> done = data.completed(charter.get().id());
        for (Identifier directive : directives) {
            if (done.contains(directive)) {
                continue;
            }
            AdvancementHolder advancement = server.getAdvancements().get(directive);
            if (advancement != null
                    && player.getAdvancements().getOrStartProgress(advancement).isDone()) {
                changed |= data.complete(charter.get().id(), directive);
            }
        }
        if (changed) {
            charter.get().roster().forEach(member -> HandbookSyncPayload.send(server, member));
            announceChapters(
                    server,
                    done,
                    data.completed(charter.get().id()),
                    charter.get().roster());
        }
    }

    /**
     * Fires {@link HandbookEvents#CHAPTER_COMPLETED} for each online one of {@code players} and each chapter that {@code after} completes
     * and {@code before} did not. Only {@link #sweep} calls this, so progress carried or mirrored, which it never records, completes no
     * chapter.
     */
    private static void announceChapters(
            MinecraftServer server, Set<Identifier> before, Set<Identifier> after, List<UUID> players) {
        // Cannot throw: this runs only after a directive from directivesOrEmpty was recorded, so the registry is there.
        for (Holder.Reference<HandbookChapter> chapter : HandbookChapters.all(server)) {
            List<Identifier> directives = chapter.value().directives().stream()
                    .map(HandbookChapter.Entry::id)
                    .toList();
            if (directives.isEmpty() || !after.containsAll(directives) || before.containsAll(directives)) {
                continue;
            }
            for (UUID id : players) {
                ServerPlayer online = server.getPlayerList().getPlayer(id);
                if (online != null) {
                    HandbookEvents.CHAPTER_COMPLETED
                            .invoker()
                            .onChapterCompleted(server, online, chapter.key().identifier());
                }
            }
        }
    }

    /**
     * Records {@link #JOIN_CHARTER} for {@code charter}, which a member founded or joined. Founding and joining record
     * it this way, as does a charter saved before the step existed, on a member's next join or poll. Returns whether it
     * was new.
     */
    private static boolean signedOn(Set<Identifier> directives, HandbookProgressData data, Charter charter) {
        return directives.contains(JOIN_CHARTER) && data.complete(charter.id(), JOIN_CHARTER);
    }

    /**
     * Whether {@code player}, on no charter, has met the advancement of a step they have not saved as their own: a deed
     * that completed nothing. Only a step's vanilla criteria (picking up or crafting an item) meet one on no charter,
     * since {@link Directives#fire} triggers nothing there. False while their saved progress is unreadable.
     */
    private static boolean didAStepAlone(MinecraftServer server, ServerPlayer player, Set<Identifier> directives) {
        Optional<PersonalHandbookData> personal = readablePersonal(server);
        if (personal.isEmpty()) {
            return false;
        }
        Set<Identifier> saved = personal.get().directives(player.getUUID());
        for (Identifier directive : directives) {
            AdvancementHolder advancement = server.getAdvancements().get(directive);
            if (!saved.contains(directive)
                    && advancement != null
                    && player.getAdvancements().getOrStartProgress(advancement).isDone()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Tells {@code player}, who is on no charter and did a step's deed, that Directives wait on a charter: once until
     * they log out. In chat, never the action bar, so it cannot replace a refusal or a hazard line sent there.
     */
    private static void waitsOnACharter(ServerPlayer player) {
        if (TOLD.add(player.getUUID())) {
            player.sendSystemMessage(Component.translatable("deepcharter.handbook.waits_on_a_charter"));
        }
    }

    /** The personal data, or empty (logged once) when it is of a version this build cannot read. */
    static Optional<PersonalHandbookData> readablePersonal(MinecraftServer server) {
        return Optional.of(PersonalHandbookData.get(server)).filter(PersonalHandbookData::isReadable);
    }

    /** The progress data, or empty (logged once for each saved-data object) when the saved charters or the saved progress are unreadable. */
    static Optional<HandbookProgressData> readableData(MinecraftServer server) {
        if (!Charters.isReadable(server)) {
            return Optional.empty();
        }
        return Optional.of(HandbookProgressData.get(server)).filter(HandbookProgressData::isReadable);
    }

    private static void refreshAll(MinecraftServer server, Iterable<UUID> players) {
        for (UUID id : players) {
            ServerPlayer online = server.getPlayerList().getPlayer(id);
            if (online != null) {
                refresh(server, online);
            }
        }
    }

    private static void refresh(MinecraftServer server, ServerPlayer player) {
        Optional<HandbookProgressData> data = readableData(server);
        Optional<Charter> charter = Charters.readableCharterOf(server, player.getUUID());
        if (data.isPresent()
                && charter.isPresent()
                && signedOn(HandbookChapters.directivesOrEmpty(server), data.get(), charter.get())) {
            // The player is sent theirs below, after the mirror.
            charter.get().roster().stream()
                    .filter(member -> !member.equals(player.getUUID()))
                    .forEach(member -> HandbookSyncPayload.send(server, member));
        }
        mirror(server, player);
        HandbookSyncPayload.send(server, player);
    }

    /**
     * Makes {@code player}'s directive advancements match their charter: done for the directives the charter has completed, not
     * done for the rest. A player on no charter has the directives they saved on their own done.
     */
    private static void mirror(MinecraftServer server, ServerPlayer player) {
        Optional<HandbookProgressData> data = readableData(server);
        if (data.isEmpty()) {
            return;
        }
        Set<Identifier> done = completedFor(server, player.getUUID());
        for (Identifier directive : HandbookChapters.directivesOrEmpty(server)) {
            AdvancementHolder advancement = server.getAdvancements().get(directive);
            if (advancement == null) {
                continue;
            }
            AdvancementProgress progress = player.getAdvancements().getOrStartProgress(advancement);
            if (done.contains(directive)) {
                for (String criterion : toList(progress.getRemainingCriteria())) {
                    player.getAdvancements().award(advancement, criterion);
                }
            } else {
                for (String criterion : toList(progress.getCompletedCriteria())) {
                    player.getAdvancements().revoke(advancement, criterion);
                }
            }
        }
    }

    /** A copy: awarding and revoking change the progress being read. */
    private static List<String> toList(Iterable<String> criteria) {
        List<String> list = new ArrayList<>();
        criteria.forEach(list::add);
        return list;
    }
}
