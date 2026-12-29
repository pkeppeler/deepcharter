package io.github.pkeppeler.deepcharter.hangar;

import com.mojang.datafixers.util.Either;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodReason;
import io.github.pkeppeler.deepcharter.pod.PodStores;
import io.github.pkeppeler.deepcharter.pod.Pods;
import io.github.pkeppeler.deepcharter.records.Records;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.sound.SoundPackets;
import io.github.pkeppeler.deepcharter.terminal.TerminalAction;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.wreck.ProspectorTrail;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/**
 * Taking a wreck apart at the hangar console, for no money: the hold's contents, and what its strongbox kept (#1878),
 * go to the player's pack (what does not fit drops at their feet), the fitted parts drop as items at the wreck, to be
 * fitted by hand ({@code PartFitting}), and the pod is gone. If it held a player's Mole place, the place is free. Only
 * a wreck the charter owns can be scrapped, so a wreck nobody owns is restored first.
 *
 * <p>It destroys a pod, so it asks first (#2499): {@link HangarTerminal#SCRAP_WRECK} names the pod and arms, and only
 * {@link HangarTerminal#CONFIRM_SCRAP} for that pod, inside the window, takes it apart.
 */
public final class Scrap {
    private static final TwoPress ASKED = new TwoPress();

    private Scrap() {}

    static void register() {
        ASKED.register();
    }

    /** Takes back the first press of {@code player}: their next is a first press again. */
    static Optional<Component> cancel(ServerPlayer player) {
        ASKED.forget(player.getUUID());
        return Optional.empty();
    }

    /** Forgets a first press for {@code pod}. */
    static void disarm(UUID pod) {
        ASKED.disarm(pod);
    }

    /** Makes {@code player}'s first press {@code ticks} older, as if they had waited. */
    // test-seam: a test that works within one tick stands in for the wait before the second press
    public static void ageArming(UUID player, long ticks) {
        ASKED.age(player, ticks);
    }

    private static Component refusal(String reason) {
        return Component.translatable("deepcharter.hangar.refusal." + reason);
    }

    /**
     * The wreck a scrap would take, or why none can be: {@code named} if the player may scrap it, else the caller's own
     * Mole, else the nearest that holds no other player's place, or any for the Director. Changes nothing.
     */
    private static Either<Component, PodEntity> target(
            MinecraftServer server,
            HangarData data,
            Charter charter,
            ServerPlayer player,
            BlockPos pos,
            Optional<UUID> named) {
        List<PodEntity> inReach = HangarTerminal.wrecksInReach(server, player, pos, data);
        Optional<Component> unusable = HangarTerminal.unusable(inReach, Optional.of(charter));
        if (unusable.isPresent()) {
            return Either.left(unusable.get());
        }
        // Only registered wrecks the charter may use count, so a nearer wreck nobody owns never blocks the scrap of one
        // that is owned.
        List<PodEntity> owned = inReach.stream()
                .filter(pod -> PodComponents.registration(pod).isPresent()
                        && PodComponents.mayAccess(pod, Optional.of(charter)))
                .toList();
        if (owned.isEmpty()) {
            return Either.left(refusal("no_scrappable_wreck"));
        }
        UUID caller = player.getUUID();
        List<PodEntity> allowed = owned.stream()
                .filter(pod -> data.slotHolding(pod.getUUID())
                        .map(held -> held.player().equals(caller) || charter.isDirector(caller))
                        .orElse(true))
                .toList();
        if (allowed.isEmpty()) {
            return Either.left(refusal("not_your_place"));
        }
        PodEntity wreck = allowed.stream()
                .filter(pod -> named.filter(pod.getUUID()::equals).isPresent())
                .findFirst()
                .or(() -> allowed.stream()
                        .filter(pod -> data.slotHolding(pod.getUUID())
                                .filter(held -> held.player().equals(caller))
                                .isPresent())
                        .findFirst())
                .orElse(allowed.getFirst());
        // The scrap ends the wreck with whatever it still holds, so a hold, strongbox or pack it cannot read waits.
        if (Wrecks.holdsUnreadable(wreck)) {
            return Either.left(refusal("wreck_unreadable"));
        }
        // The pack stays in the wreck until its pilot or the Mole's owner is online to be handed it.
        Optional<UUID> holder = data.slotHolding(wreck.getUUID()).map(HangarData.Slot::player);
        if (Wrecks.packHasNoRecipient(server, wreck, holder)) {
            return Either.left(refusal("pack_owner_away"));
        }
        return Either.right(wreck);
    }

    /** What the console's screen shows {@code player} of a scrap. Never throws. */
    static HangarView.Scrapping view(
            MinecraftServer server, ServerPlayer player, Charter charter, BlockPos pos, HangarData data) {
        long now = server.overworld().getGameTime();
        Optional<TwoPress.Armed> armed = ASKED.of(player.getUUID(), now);
        Either<Component, PodEntity> target =
                target(server, data, charter, player, pos, armed.map(TwoPress.Armed::pod));
        Either<Component, HangarView.Scrap> wreck = target.mapRight(pod -> offer(server, data, charter, player, pod));
        return new HangarView.Scrapping(
                wreck,
                armed.filter(first -> wreck.right()
                                .filter(offer -> first.asksFor(
                                        offer.pod(), offer.restore().depth()))
                                .isPresent())
                        .map(first -> first.asked(now)));
    }

    private static HangarView.Scrap offer(
            MinecraftServer server, HangarData data, Charter charter, ServerPlayer player, PodEntity wreck) {
        List<HangarView.Part> parts = new ArrayList<>();
        for (ComponentTrack track : ComponentTrack.values()) {
            PodComponents.partOf(wreck, track).ifPresent(label -> parts.add(new HangarView.Part(track, label.tier())));
        }
        Optional<HangarData.Slot> slot = data.slotHolding(wreck.getUUID());
        // The price of the next Mole of the pilot whose place this is, as WriteOff.scrapped will leave it.
        int nextMoleDepth = slot.flatMap(held -> LostPods.readable(server)
                        .map(lost -> lost.of(held.pod())
                                .map(LostPods.Lost::depth)
                                .orElseGet(() -> lost.lastMole(held.player()))))
                .orElse(0);
        return new HangarView.Scrap(
                wreck.getUUID(),
                HangarTerminal.restoreOf(server, charter, wreck),
                parts,
                slot.map(held -> held.player().equals(player.getUUID())
                                ? HangarView.Place.YOURS
                                : HangarView.Place.MEMBERS)
                        .orElse(HangarView.Place.NONE),
                nextMoleDepth,
                Wrecks.holdsPackOfAnother(wreck, player.getUUID()));
    }

    /**
     * One press on the pod the screen names. A plain one arms; the confirming one, inside the window, scraps it. Every
     * check is made at both, so a pod that changed in between is not scrapped, and a refusal says why.
     */
    static Optional<Component> press(TerminalAction.Context context, boolean confirm) {
        MinecraftServer server = context.server();
        // Before any check: a refusal must not stand beside an earlier scrap's news, which would read as its answer.
        if (!confirm) {
            WriteOff.unsay(context.player());
        }
        Optional<HangarData> data = HangarData.readable(server);
        if (data.isEmpty()) {
            return Optional.of(refusal("unreadable"));
        }
        Charter charter = context.charter()
                .orElseThrow(() -> new IllegalStateException("the hangar console is for charters only"));
        ServerPlayer player = context.player();
        Optional<UUID> named = context.args().read(HangarTerminal.POD_KEY, UUIDUtil.CODEC);
        // Said first: with the named wreck gone, the others' reasons would not say what became of it.
        if (named.isPresent()
                && HangarTerminal.wrecksInReach(server, player, context.pos(), data.get()).stream()
                        .noneMatch(pod -> pod.getUUID().equals(named.get()))) {
            boolean restored = Hangar.podOf(server, named.get())
                    .filter(Wrecks::isKnownToWork)
                    .isPresent();
            return Optional.of(refusal(restored ? "scrap_restored" : "scrap_moved"));
        }
        Either<Component, PodEntity> target = target(server, data.get(), charter, player, context.pos(), named);
        if (target.left().isPresent()) {
            return target.left();
        }
        PodEntity wreck = target.right().orElseThrow();
        if (named.filter(wreck.getUUID()::equals).isEmpty()) {
            return Optional.of(refusal("scrap_not_asked"));
        }
        long now = server.overworld().getGameTime();
        int depth = WriteOff.depthOf(server, wreck);
        if (!confirm) {
            ASKED.arm(player.getUUID(), wreck.getUUID(), depth, now);
            return Optional.empty();
        }
        Optional<TwoPress.Armed> armed =
                ASKED.of(player.getUUID(), now).filter(first -> first.asksFor(wreck.getUUID(), depth));
        if (armed.isEmpty()) {
            return Optional.of(refusal("scrap_not_asked"));
        }
        if (armed.get().tooSoon(now)) {
            return Optional.empty();
        }
        ASKED.forget(player.getUUID());
        take(server, data.get(), charter, player, wreck);
        return Optional.empty();
    }

    private static void take(
            MinecraftServer server, HangarData data, Charter charter, ServerPlayer player, PodEntity wreck) {
        Optional<HangarData.Slot> place = data.slotHolding(wreck.getUUID());
        String serial = PodComponents.registration(wreck).orElseThrow().serial();
        // A void part drops too, but the line promises only what this charter can fit.
        boolean dropped = PodComponents.dropParts(wreck).stream()
                .anyMatch(label -> label.charter().equals(charter.id()));
        HangarTerminal.handBackPack(server, wreck, place.map(HangarData.Slot::player), Optional.empty());
        Wrecks.salvage(player, wreck);
        // The salvage took the hold, hopper and rack. What is left goes to the scrapper too: the fuel slot, and what a
        // strongbox kept (its pod had no owner when it went down, #1878).
        for (ItemStack kept : PodStores.takeAll(wreck, HoldReason.SCRAPPED)) {
            if (!player.getInventory().add(kept)) {
                player.spawnAtLocation(player.level(), kept);
            }
        }
        LostPods.readable(server).ifPresent(lost -> place.ifPresent(slot -> WriteOff.scrapped(lost, slot)));
        data.release(wreck.getUUID());
        Pods.remove(wreck, PodReason.SCRAPPED);
        ProspectorTrail.ended(server, wreck.getUUID());
        Records.salvaged(server, charter.id());
        // action-bar: deepcharter.hangar.scrapped
        player.sendOverlayMessage(Component.translatable("deepcharter.hangar.scrapped", serial));
        // The console stays open over the action bar, and its page has room to say where all of it went.
        String page = dropped ? "screen.deepcharter.hangar.scrap.done" : "screen.deepcharter.hangar.scrap.done_bare";
        WriteOff.say(server, player, Component.translatable(page, serial));
        SoundPackets.playTo(player, DeepSound.UI_PURCHASE);
    }
}
