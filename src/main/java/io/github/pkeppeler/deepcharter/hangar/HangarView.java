package io.github.pkeppeler.deepcharter.hangar;

import com.mojang.datafixers.util.Either;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.terminal.TerminalFeature;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.netty.buffer.ByteBuf;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * What the hangar console's screen needs beyond the generic terminal view. It rides on the view as the terminal's
 * {@link TerminalFeature}.
 *
 * @param mole     the state of the viewing player's Mole, {@link MoleState#NONE} when they have none, can buy one, or
 *                 the records cannot be read
 * @param lastMole how deep, in metres, the Mole lay that the one on sale replaces: it prices it
 * @param lost     the pods the viewer may give up, their own Mole first (#2419)
 * @param asked    the viewer's first press on Write Off, while the second may come
 * @param restore  the wreck by the console that Restore would take
 * @param paint    what the paint shop offers the pod the console serves (#1601): a price, or why it takes none
 * @param job      where the viewer's charter stands with the first tow (#2204)
 * @param scrap    the wreck a scrap would take, or why none (#2499)
 */
public record HangarView(
        MoleState mole,
        int lastMole,
        List<Lost> lost,
        Optional<Asked> asked,
        Optional<Restore> restore,
        PaintOffer paint,
        Job job,
        Scrapping scrap)
        implements TerminalFeature {
    /** How long a first press on Write Off stays armed for the second, in ticks: thirty seconds. */
    public static final int ARM_WINDOW_TICKS = 600;

    /** How long after the first press a second one is ignored, so a double click never writes a wreck off. */
    public static final int CONFIRM_DELAY_TICKS = 30;

    /**
     * The view of a player with no Mole: shown when the records cannot be read, the viewer has no charter, or before
     * the server's first view arrives.
     */
    public static HangarView noMole(PaintOffer paint) {
        return new HangarView(
                MoleState.NONE, 0, List.of(), Optional.empty(), Optional.empty(), paint, Job.NONE, Scrapping.NOTHING);
    }

    /** This view with no first press on it, for a question that has just been left. */
    public HangarView unasked() {
        return new HangarView(
                mole,
                lastMole,
                lost,
                Optional.empty(),
                restore,
                paint,
                job,
                new Scrapping(scrap.wreck(), Optional.empty()));
    }

    private static final StreamCodec<ByteBuf, Chassis> CHASSIS =
            ByteBufCodecs.idMapper(Chassis.all()::get, Chassis.all()::indexOf);

    /**
     * A pod the viewer may give up.
     *
     * @param serial empty for a Mole of an older world whose number is not on record
     * @param depth  the deepest it has lain, in metres, which prices it
     * @param own    it is the viewer's own Mole, and not the crew's pod
     * @param gone   it left no wreck to tow
     * @param lies   where its wreck is, if that is on record
     */
    public record Lost(
            UUID pod,
            Chassis chassis,
            Optional<String> serial,
            int depth,
            boolean own,
            boolean gone,
            Optional<Lies> lies) {
        static final StreamCodec<ByteBuf, Lost> STREAM_CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC,
                Lost::pod,
                CHASSIS,
                Lost::chassis,
                ByteBufCodecs.optional(ByteBufCodecs.STRING_UTF8),
                Lost::serial,
                ByteBufCodecs.VAR_INT,
                Lost::depth,
                ByteBufCodecs.BOOL,
                Lost::own,
                ByteBufCodecs.BOOL,
                Lost::gone,
                ByteBufCodecs.optional(Lies.STREAM_CODEC),
                Lost::lies,
                Lost::new);
    }

    /**
     * Where a wreck is.
     *
     * @param depth how deep it lies now, in metres
     * @param home  it is in reach of the console, which restores it there
     */
    public record Lies(int x, int z, int depth, boolean home) {
        static final StreamCodec<ByteBuf, Lies> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT,
                Lies::x,
                ByteBufCodecs.VAR_INT,
                Lies::z,
                ByteBufCodecs.VAR_INT,
                Lies::depth,
                ByteBufCodecs.BOOL,
                Lies::home,
                Lies::new);
    }

    /** The pod a first press was for, and the ticks left for the second. */
    public record Asked(UUID pod, int ticksLeft) {
        static final StreamCodec<ByteBuf, Asked> STREAM_CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, Asked::pod, ByteBufCodecs.VAR_INT, Asked::ticksLeft, Asked::new);

        public Asked {
            if (ticksLeft <= 0) {
                throw new IllegalArgumentException("a press with " + ticksLeft + " ticks left asks nothing");
            }
        }
    }

    /**
     * The wreck that Restore would take.
     *
     * @param pod    which it is, so that a press names it
     * @param serial its number, if it has one
     * @param own    the charter had it already, so the depth it was lost at prices it and it needs no ore
     * @param depth  that depth, in metres
     */
    public record Restore(UUID pod, Chassis chassis, Optional<String> serial, boolean own, int depth) {
        static final StreamCodec<ByteBuf, Restore> STREAM_CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC,
                Restore::pod,
                CHASSIS,
                Restore::chassis,
                ByteBufCodecs.optional(ByteBufCodecs.STRING_UTF8),
                Restore::serial,
                ByteBufCodecs.BOOL,
                Restore::own,
                ByteBufCodecs.VAR_INT,
                Restore::depth,
                Restore::new);

        public long dollars() {
            return own ? HangarPrices.restoringOwn(depth) : HangarPrices.restoring(chassis);
        }
    }

    /**
     * What the console says of a scrap.
     *
     * @param wreck why nothing can be scrapped, or the wreck that would be
     * @param asked the viewer's first press for that wreck, while the second may come
     */
    public record Scrapping(Either<Component, Scrap> wreck, Optional<Asked> asked) {
        /** For a viewer the console knows nothing of. */
        public static final Scrapping NOTHING = new Scrapping(
                Either.left(Component.translatable("deepcharter.hangar.refusal.no_wreck")), Optional.empty());

        static final StreamCodec<ByteBuf, Scrapping> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.either(ComponentSerialization.TRUSTED_CONTEXT_FREE_STREAM_CODEC, Scrap.STREAM_CODEC),
                Scrapping::wreck,
                ByteBufCodecs.optional(Asked.STREAM_CODEC),
                Scrapping::asked,
                Scrapping::new);

        public Scrapping {
            if (asked.isPresent()
                    && wreck.right()
                            .filter(scrap -> scrap.pod().equals(asked.get().pod()))
                            .isEmpty()) {
                throw new IllegalArgumentException(
                        "a scrap is asked for " + asked.get().pod() + ", not " + wreck);
            }
        }
    }

    /**
     * The wreck a scrap would take.
     *
     * @param restore       what restoring it instead would be
     * @param parts         the fitted parts, which drop at it
     * @param place         whose Mole place it holds
     * @param nextMoleDepth the depth that prices that pilot's next Mole after the scrap
     * @param crewPack      the wreck holds the pack of another than the viewer, which goes back to its owner
     */
    public record Scrap(UUID pod, Restore restore, List<Part> parts, Place place, int nextMoleDepth, boolean crewPack) {
        static final StreamCodec<ByteBuf, Scrap> STREAM_CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC,
                Scrap::pod,
                Restore.STREAM_CODEC,
                Scrap::restore,
                Part.STREAM_CODEC.apply(ByteBufCodecs.list()),
                Scrap::parts,
                ByteBufCodecs.idMapper(ordinal -> Place.values()[ordinal], Place::ordinal),
                Scrap::place,
                ByteBufCodecs.VAR_INT,
                Scrap::nextMoleDepth,
                ByteBufCodecs.BOOL,
                Scrap::crewPack,
                Scrap::new);

        public Scrap {
            parts = List.copyOf(parts);
        }
    }

    /** A fitted part, as the scrap question names it. */
    public record Part(ComponentTrack track, int tier) {
        static final StreamCodec<ByteBuf, Part> STREAM_CODEC = StreamCodec.composite(
                ComponentTrack.STREAM_CODEC, Part::track, ByteBufCodecs.VAR_INT, Part::tier, Part::new);
    }

    /** Whose Mole place a wreck holds. */
    public enum Place {
        NONE,
        YOURS,
        MEMBERS
    }

    /** What a pick at the paint shop would do to the served pod, so the screen shows a price only where one applies. */
    public enum PaintOffer {
        /** No pod of the charter is parked at the console. */
        NO_POD,
        /** The pod is a wreck: restore it first. */
        WRECK,
        /** The pod's coat is from another version of the mod. */
        UNREADABLE,
        /** The pod's first pick, free. */
        FREE,
        /** A repaint, at {@code HangarTuning#repaintPrice}. */
        REPAINT
    }

    /**
     * Where the charter stands with the first tow.
     *
     * @param state    what the console says of it
     * @param depth    how far down the wreck lies, in metres
     * @param freeTug  the next tug is the job's free one
     * @param fuse     the job would earn the Pay Office's fuse, which has not turned up yet
     */
    public record Job(JobState state, int depth, boolean freeTug, boolean fuse) {
        /** No job to show: not yet earned, done, or no world to cut a shaft in. */
        public static final Job NONE = new Job(JobState.NONE, 0, false, false);

        static final StreamCodec<ByteBuf, Job> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.idMapper(ordinal -> JobState.values()[ordinal], JobState::ordinal),
                Job::state,
                ByteBufCodecs.VAR_INT,
                Job::depth,
                ByteBufCodecs.BOOL,
                Job::freeTug,
                ByteBufCodecs.BOOL,
                Job::fuse,
                Job::new);
    }

    public enum JobState {
        NONE,
        OFFERED,
        /** The shaft is being cut, or the wreck lies at its foot. */
        TAKEN,
        /** The cut waits for somebody to get out of the shaft. */
        CLEARING,
        /** The wreck is on a cable. */
        HOOKED
    }

    /** Where a player's one Mole stands, for the screen's status line. */
    public enum MoleState {
        /** None, and none owed: the console sells one. */
        NONE,
        /** A free one is due and not yet in the bay. */
        DUE,
        WORKING,
        WRECKED,
        /** Working, loaded, and out of fuel. Last, so that the wire's places of the others stay. */
        DRY
    }

    public static final StreamCodec<ByteBuf, HangarView> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.idMapper(ordinal -> MoleState.values()[ordinal], MoleState::ordinal),
            HangarView::mole,
            ByteBufCodecs.VAR_INT,
            HangarView::lastMole,
            Lost.STREAM_CODEC.apply(ByteBufCodecs.list()),
            HangarView::lost,
            ByteBufCodecs.optional(Asked.STREAM_CODEC),
            HangarView::asked,
            ByteBufCodecs.optional(Restore.STREAM_CODEC),
            HangarView::restore,
            // values()[ordinal] throws on a place no offer has: the wire refuses it, as the paint codecs do.
            ByteBufCodecs.idMapper(ordinal -> PaintOffer.values()[ordinal], PaintOffer::ordinal),
            HangarView::paint,
            Job.STREAM_CODEC,
            HangarView::job,
            Scrapping.STREAM_CODEC,
            HangarView::scrap,
            HangarView::new);

    public HangarView {
        lost = List.copyOf(lost);
        for (Asked press : asked.stream().toList()) {
            if (lost.stream().noneMatch(pod -> pod.pod().equals(press.pod()))) {
                throw new IllegalArgumentException("a write-off is asked for " + press.pod() + ", not one of " + lost);
            }
        }
    }
}
