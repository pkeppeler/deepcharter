package io.github.pkeppeler.deepcharter.upgrade;

import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.terminal.TerminalFeature;
import io.netty.buffer.ByteBuf;
import java.util.List;
import java.util.Optional;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * What an upgrade terminal's screen needs beyond the generic terminal view: the pod parked at it, as the server sees it now.
 * It rides on the view as the terminal's {@link TerminalFeature}.
 * Prices come from {@link UpgradeTuning}, which both sides have.
 *
 * @param pod        the player's charter's pod parked at the terminal, or empty
 * @param foreignPod true when no pod of the charter is parked but one of another charter (or of nobody) is
 * @param fuses      one row for each building still shut ({@code colony/FuseSale})
 */
public record UpgradeView(Optional<Pod> pod, boolean foreignPod, List<Fuse> fuses) implements TerminalFeature {
    public static final StreamCodec<ByteBuf, UpgradeView> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.optional(Pod.STREAM_CODEC),
            UpgradeView::pod,
            ByteBufCodecs.BOOL,
            UpgradeView::foreignPod,
            Fuse.STREAM_CODEC.apply(ByteBufCodecs.list()),
            UpgradeView::fuses,
            UpgradeView::new);

    public UpgradeView {
        fuses = List.copyOf(fuses);
    }

    /** The building that must have power for a part of {@code track} to do anything, while it is shut. */
    public Optional<Building> shutBuildingFor(ComponentTrack track) {
        Optional<Building> needed = switch (track) {
            // What brick is made from and burned by (#2206).
            case SPOIL_HOPPER, BRICK_RACK, LINER, HEAT_SHIELD -> Optional.of(Building.BRICKWORKS);
            default -> Optional.empty(); // enum-default: every other part works with the gate fuse alone
        };
        return needed.filter(
                building -> fuses.stream().anyMatch(fuse -> fuse.building().equals(building.id())));
    }

    /**
     * A shut building's fuse.
     *
     * @param building the building's id
     * @param forSale  whether the terminal sells it to the player's charter yet
     */
    public record Fuse(String building, boolean forSale) {
        public static final StreamCodec<ByteBuf, Fuse> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Fuse::building, ByteBufCodecs.BOOL, Fuse::forSale, Fuse::new);
    }

    /**
     * A pod as the upgrade terminal shows it.
     *
     * @param serial the pod's serial, such as {@code MOLE-0001}
     * @param chassis the id of its chassis, for what it makes of a part's figures ({@link ChassisLean})
     * @param cap    the best part tier its chassis works at, which a track may be under ({@link Slot#cap})
     * @param tug    true for a rescue tug, which takes a fuel tank and no other part (#1627)
     * @param navigatorSeat true when the chassis has a navigator seat, which the passive listener needs (#1028)
     * @param slots  one for each track, in track order
     */
    public record Pod(String serial, String chassis, int cap, boolean tug, boolean navigatorSeat, List<Slot> slots) {
        public static final StreamCodec<ByteBuf, Pod> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8,
                Pod::serial,
                ByteBufCodecs.STRING_UTF8,
                Pod::chassis,
                ByteBufCodecs.VAR_INT,
                Pod::cap,
                ByteBufCodecs.BOOL,
                Pod::tug,
                ByteBufCodecs.BOOL,
                Pod::navigatorSeat,
                Slot.STREAM_CODEC.apply(ByteBufCodecs.list()),
                Pod::slots,
                Pod::new);

        public Pod {
            slots = List.copyOf(slots);
        }
    }

    /**
     * A pod's part on one track.
     *
     * @param installed the tier of the part in the pod, void or not, or 0 for none
     * @param effective the tier the pod works at from it: 0 for none or a void part, and never above the cap
     * @param cap       the best tier of the track that the chassis works
     */
    public record Slot(ComponentTrack track, int installed, int effective, int cap) {
        public static final StreamCodec<ByteBuf, Slot> STREAM_CODEC = StreamCodec.composite(
                ComponentTrack.STREAM_CODEC,
                Slot::track,
                ByteBufCodecs.VAR_INT,
                Slot::installed,
                ByteBufCodecs.VAR_INT,
                Slot::effective,
                ByteBufCodecs.VAR_INT,
                Slot::cap,
                Slot::new);
    }
}
