package io.github.pkeppeler.deepcharter.client.transmission;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.theme.TransmissionLook;
import io.github.pkeppeler.deepcharter.client.ui.Typewriter;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.transmission.RadioLine;
import io.github.pkeppeler.deepcharter.transmission.Transmission;
import io.github.pkeppeler.deepcharter.transmission.TransmissionCatalog;
import io.github.pkeppeler.deepcharter.transmission.TransmissionPayload;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

/**
 * The transmission on screen, and those waiting behind it. The header (who sends it and how the signal is framed) types out first,
 * in a colour that depends on the framing, then the text, in the look's text colour, closed by the framing's last line. A relay's
 * header counts its loops: one a day of the world, from the count in the data file. The finished transmission stays up for
 * {@link TransmissionLook#holdTicks()}, then the next one starts. Time is counted in client ticks, and only while no screen is open, so a
 * transmission that arrives behind the "Loading terrain" screen of a crossing is not typed out unseen. For the same
 * reason, and so as not to be in the way, it waits, undrawn, while {@link TransmissionWait} holds (#2752).
 *
 * <p>{@link #dismiss} drops the one on screen at once, with its sound (#1949); the server's comms log still holds it.
 *
 * <p>Hal's radio lines ({@link #radio}) use the same panel, smaller and higher ({@link TransmissionHud}), and give way
 * to every transmission.
 *
 * <p>Read and written on the client thread. {@link TransmissionHud} draws it.
 */
public final class TransmissionOverlay {
    private static final double SECONDS_PER_TICK = 1.0 / 20.0;
    private static final String CHARTER_FIELD = "[CHARTER]";
    private static final String DIRECTOR_FIELD = "[DIRECTOR]";
    private static final String DEATHS_FIELD = "[DEATHS]";
    private static final String CREW_FIELD = "[CREW]";
    private static final float SOUND_VOLUME = 0.5f;
    private static final float PITCH = 1.0f;
    private static final long TICKS_PER_DAY = 24_000L;
    private static final String PARAGRAPH = "\n\n";
    private static final String ECHO_KEY = "deepcharter.transmission.echo";

    /** Hal's sender key, live or on the radio (#2203): he has a sound of his own. */
    private static final String HAL = "hal";

    /** The Lattice's sender keys (#2752): the second speaks in Hal's voice. */
    private static final String MANY_SOURCES = "many_sources";

    private static final String MANY_SOURCES_HAL = "many_sources_hal";

    /**
     * One transmission or radio line being typed. {@code radio} is set for a line of Hal's on the radio, which has no
     * {@code transmission}.
     */
    private record Current(
            @Nullable Transmission transmission,
            @Nullable RadioLine radio,
            Transmission.Framing framing,
            Typewriter header,
            Typewriter body,
            @Nullable Queued queued) {
        /** The same, as far typed, now one the player asked for. */
        Current asked(Queued now) {
            return new Current(transmission, radio, framing, header, body, now);
        }

        int filed() {
            return queued == null ? 0 : queued.payload().filed();
        }

        long filedBonus() {
            return queued == null ? 0 : queued.payload().filedBonus();
        }
    }

    /**
     * A transmission waiting for the screen. {@code asked} is set for one the player asked for from the comms log,
     * which no hazard holds.
     */
    private record Queued(TransmissionPayload payload, boolean asked) {}

    private static final Deque<Queued> PENDING = new ArrayDeque<>();
    /** The transmissions already reported as dropped, so that one broken id logs once. */
    private static final Set<Identifier> DROPPED = new HashSet<>();

    private static @Nullable Current current;
    private static int heldTicks;
    /** Whether what is on screen or queued waits, as of the last tick ({@link TransmissionWait}). */
    private static boolean waits;
    /** Client ticks in a row with nothing to wait for, while something still waits. */
    private static int calmTicks;
    /** A radio line waiting for the screen, and the client ticks since it arrived. */
    private static final class Waiting {
        private final RadioLine line;
        private int age;

        private Waiting(RadioLine line) {
            this.line = line;
        }
    }

    /** How many lines may be ahead of one that does not wait out. */
    private static final int WAITING = 2;

    private static final Deque<Waiting> RADIO = new ArrayDeque<>();
    /** Client ticks since the radio line on screen arrived. */
    private static int radioAge;
    /** Set by the letter hook, which can fire several times in a tick, and played once at the end of the tick. */
    private static boolean letterTyped;
    /** The arrival sound of the transmission on screen, and its latest typing sound: what {@link #dismiss} stops. */
    private static @Nullable SoundInstance arrival;

    private static @Nullable SoundInstance letter;

    private TransmissionOverlay() {}

    /** The header colour of a framing. */
    public static int headerColor(Transmission.Framing framing) {
        TransmissionLook look = TransmissionLook.current();
        return switch (framing) {
            case LIVE -> look.liveColor();
            case RELAY, CONVOY -> look.relayColor();
            case UNKNOWN -> look.unknownColor();
        };
    }

    /**
     * Replaces {@code [CHARTER]}, {@code [DIRECTOR]}, {@code [DEATHS]} and {@code [CREW]} in {@code text} with what
     * {@code payload} carries. Each {@code [CREW]} takes the next of the members' names, round again when they run out;
     * with no name known it is the Director's. Other bracketed fields stay as they are: T19 prints its own on purpose.
     */
    public static String fill(String text, TransmissionPayload payload) {
        String filled = text.replace(CHARTER_FIELD, payload.charter())
                .replace(DIRECTOR_FIELD, payload.director())
                .replace(DEATHS_FIELD, Integer.toString(payload.deaths()));
        List<String> crew = payload.crew().isEmpty() ? List.of(payload.director()) : payload.crew();
        StringBuilder named = new StringBuilder();
        int from = 0;
        int next = 0;
        for (int at = filled.indexOf(CREW_FIELD); at >= 0; at = filled.indexOf(CREW_FIELD, from)) {
            named.append(filled, from, at).append(crew.get(next++ % crew.size()));
            from = at + CREW_FIELD.length();
        }
        return named.append(filled.substring(from)).toString();
    }

    /**
     * Queues a transmission the server sent. It starts when the one on screen has finished. A transmission that cannot be shown (the data
     * file does not list it, or a lang key is missing) is dropped with one log line: this runs in the packet handler, and a throw there
     * would disconnect the player.
     */
    public static void enqueue(TransmissionPayload payload) {
        if (showable(payload)) {
            PENDING.add(new Queued(payload, false));
        }
    }

    /**
     * Replays a transmission from the comms log (#1615): it types out with its sounds as it did when it came, next
     * after the one on screen, ahead of any still waiting. One that cannot be shown is dropped as {@link #enqueue}
     * drops it. The player asked for it, so nothing holds it (#2752). One that is still on its way to the screen, or
     * on it, is not queued twice: it becomes the one asked for, with its own count of filed messages.
     */
    public static void replay(TransmissionPayload payload) {
        if (!showable(payload)) {
            return;
        }
        Identifier id = payload.transmission();
        Current shown = current;
        Queued onScreen = shown == null ? null : shown.queued();
        if (shown != null
                && onScreen != null
                && !onScreen.asked()
                && onScreen.payload().transmission().equals(id)) {
            current = shown.asked(new Queued(onScreen.payload(), true));
            waits = false;
            // Asked for again: it has its whole time on screen from here.
            heldTicks = 0;
            return;
        }
        Optional<Queued> same = PENDING.stream()
                .filter(queued ->
                        !queued.asked() && queued.payload().transmission().equals(id))
                .findFirst();
        same.ifPresent(PENDING::remove);
        PENDING.addFirst(new Queued(same.map(Queued::payload).orElse(payload), true));
    }

    /** Puts what is on screen back first in its queue, to start again when it comes to it. */
    private static void putBack(Current shown) {
        Queued queued = shown.queued();
        if (queued != null) {
            PENDING.addFirst(queued);
        } else {
            Waiting line = new Waiting(Objects.requireNonNull(shown.radio(), "a radio line has no payload"));
            line.age = radioAge;
            RADIO.addFirst(line);
        }
        drop();
    }

    /** Whether the player asked for what is on screen, or next to be. */
    private static boolean askedFor() {
        Queued next = current != null ? current.queued() : PENDING.peek();
        return next != null && next.asked();
    }

    /**
     * Whether what is on screen, or next to be, waits: while there is a reason to ({@link TransmissionWait}), and once
     * it has waited, until there has been none for {@link TransmissionLook#calmTicks()}.
     */
    private static boolean stillWaits(Minecraft client) {
        boolean nothing = current == null && PENDING.isEmpty() && RADIO.isEmpty();
        if (nothing || askedFor()) {
            return false;
        }
        if (TransmissionWait.holds(client)) {
            calmTicks = 0;
            return true;
        }
        return waits && ++calmTicks < TransmissionLook.current().calmTicks();
    }

    /**
     * Takes a line of Hal's (#2203). It waits for the screen to be free. Lines it overtakes are dropped
     * ({@link RadioLine#overtakes()}). One that does not wait out ({@link RadioLine#waitsOut()}) is dropped
     * {@link TransmissionLook#radioWaitTicks()} after it came, and at once where {@link #WAITING} lines are ahead.
     */
    public static void radio(RadioLine line) {
        RADIO.removeIf(next -> line.overtakes().contains(next.line));
        if (line.waitsOut() || RADIO.size() < WAITING) {
            RADIO.add(new Waiting(line));
        }
    }

    /** True when {@code payload} can be shown; otherwise logs once that it is dropped. */
    private static boolean showable(TransmissionPayload payload) {
        try {
            // Found now, not when the player is looking at the screen.
            build(new Queued(payload, false));
            return true;
        } catch (RuntimeException e) {
            if (DROPPED.add(payload.transmission())) {
                DeepCharter.LOGGER.error("Dropped transmission {}: it cannot be shown", payload.transmission(), e);
            }
            return false;
        }
    }

    /**
     * Takes {@code transmissions} off the screen and out of the queue, because what they say is no longer true (#2201).
     * The comms log still holds them.
     */
    public static void withdraw(Set<Identifier> transmissions) {
        PENDING.removeIf(queued -> transmissions.contains(queued.payload().transmission()));
        Transmission shown = current == null ? null : current.transmission();
        if (shown != null && transmissions.contains(shown.id())) {
            drop();
        }
    }

    /** Forgets everything on screen and waiting. */
    public static void reset() {
        waits = false;
        PENDING.clear();
        RADIO.clear();
        drop();
    }

    /**
     * Drops the transmission on screen at once and stops its sounds (#1949); the next one waiting starts on the next
     * tick. Nothing is lost: the comms log reads from the server. Does nothing when nothing is on screen.
     */
    public static void dismiss() {
        // One that waits has not been seen: the key is not for it.
        if (current != null && !waits) {
            drop();
        }
    }

    private static void drop() {
        current = null;
        heldTicks = 0;
        letterTyped = false;
        for (SoundInstance sound : new SoundInstance[] {arrival, letter}) {
            if (sound != null) {
                Minecraft.getInstance().getSoundManager().stop(sound);
            }
        }
        arrival = null;
        letter = null;
    }

    /** One client tick. */
    public static void tick() {
        Minecraft client = Minecraft.getInstance();
        // A late line's clock runs behind a screen too: read after it closes, it would be wrong. The theme is read only
        // for a line: the first ticks come before the client's resources.
        RADIO.removeIf(next ->
                !next.line.waitsOut() && ++next.age > TransmissionLook.current().radioWaitTicks());
        RadioLine shownRadio = current == null ? null : current.radio();
        boolean stale = shownRadio != null
                && !shownRadio.waitsOut()
                && ++radioAge > TransmissionLook.current().radioWaitTicks();
        waits = stillWaits(client);
        Queued next = PENDING.peek();
        // One the player asked for does not stand behind one that waits.
        if (waits && current != null && next != null && next.asked()) {
            PENDING.remove();
            putBack(current);
            PENDING.addFirst(next);
            waits = false;
        }
        if (waits) {
            // One that comes back has its whole time on screen: it was not being read.
            heldTicks = 0;
        }
        if (client.gui.screen() != null || waits) {
            if (stale) {
                drop();
            }
            return;
        }
        if (current == null && !start()) {
            return;
        }
        Current shown = Objects.requireNonNull(current);
        if (!shown.header().done()) {
            shown.header().advance(SECONDS_PER_TICK);
        } else if (!shown.body().done()) {
            shown.body().advance(SECONDS_PER_TICK);
        } else if (++heldTicks >= holdTicks(shown)) {
            current = null;
        }
        if (letterTyped) {
            letterTyped = false;
            letter = play(DeepSound.UI_TYPEWRITER);
        }
    }

    /** Puts the next transmission on screen, or with none queued the waiting radio line; false with neither. */
    private static boolean start() {
        Queued next = PENDING.poll();
        if (next != null) {
            current = build(next);
        } else if (!RADIO.isEmpty()) {
            Waiting radio = RADIO.remove();
            current = build(radio.line);
            radioAge = radio.age;
        } else {
            return false;
        }
        heldTicks = 0;
        arrival = play(sound(Objects.requireNonNull(current)));
        return true;
    }

    private static DeepSound sound(Current next) {
        Transmission transmission = next.transmission();
        if (transmission == null
                || transmission.sender().equals(HAL)
                || transmission.sender().equals(MANY_SOURCES_HAL)) {
            return DeepSound.RADIO_HAL;
        }
        return next.framing() == Transmission.Framing.UNKNOWN
                        || transmission.sender().equals(MANY_SOURCES)
                ? DeepSound.TRANSMISSION_MENACE
                : DeepSound.TRANSMISSION_INCOMING;
    }

    private static int holdTicks(Current shown) {
        TransmissionLook look = TransmissionLook.current();
        return shown.radio() == null ? look.holdTicks() : look.radioHoldTicks();
    }

    /** True while a transmission or a radio line is on screen. */
    // test-seam: a client test tells a message that waits from one that is gone, which drawn() alone does not
    public static boolean active() {
        return current != null;
    }

    /** True while a transmission or a radio line is on screen or waits for it. */
    public static boolean isBusy() {
        return current != null || !PENDING.isEmpty() || !RADIO.isEmpty();
    }

    /** True while a transmission or a radio line is drawn: one that waits is not. */
    public static boolean drawn() {
        return current != null && !waits;
    }

    /** How many letters of {@link #bodyFull} are set in italics, from its start: all but the closing line of a song. */
    static int italicLength() {
        Transmission shown = current == null ? null : current.transmission();
        return shown != null && shown.italic() ? bodyFull().lastIndexOf(PARAGRAPH) : 0;
    }

    /** The arrival sound of the transmission or radio line on screen, whether or not the engine plays it. */
    public static Optional<SoundInstance> voice() {
        return current == null ? Optional.empty() : Optional.ofNullable(arrival);
    }

    /** The transmission on screen, if any. A radio line of Hal's is none. */
    public static Optional<Transmission> transmission() {
        return Optional.ofNullable(current).map(Current::transmission);
    }

    /** The radio line on screen, if any. */
    public static Optional<RadioLine> radioShown() {
        return Optional.ofNullable(current).map(Current::radio);
    }

    /** The framing of what is on screen, which sets its header's colour. */
    static Transmission.Framing framing() {
        return Objects.requireNonNull(current, "something is on screen").framing();
    }

    /**
     * How many earlier transmissions went straight into the comms log ahead of the one on screen, for a member who
     * joined later (#1954); 0 otherwise, and when nothing is on screen.
     */
    public static int filed() {
        return current == null ? 0 : current.filed();
    }

    /** What the message on screen, and those filed with it, paid: the line under it, or empty. */
    static Optional<String> bonusLine() {
        if (current == null || current.transmission() == null) {
            return Optional.empty();
        }
        return bonusLine(current.transmission(), current.filedBonus());
    }

    /**
     * Why the account moved (#2752): what {@code transmission} paid, or with {@code filedBonus} from those filed ahead
     * of it, what they all paid. Empty where nothing was paid. It says nothing of the account, which may be full and
     * keep the pay for later.
     */
    static Optional<String> bonusLine(Transmission transmission, long filedBonus) {
        long own = transmission.bonusDollars();
        if (own + filedBonus == 0) {
            return Optional.empty();
        }
        return Optional.of(Component.translatable(
                        filedBonus > 0 ? "deepcharter.transmission.bonus_total" : "deepcharter.transmission.bonus",
                        Money.format(own + filedBonus))
                .getString());
    }

    /** The header typed so far, or empty when nothing is on screen. */
    public static String headerShown() {
        return current == null ? "" : current.header().visible();
    }

    /** The whole header, whether or not it has finished typing, or empty when nothing is on screen. */
    static String headerFull() {
        return current == null ? "" : current.header().text();
    }

    /** The text typed so far, or empty when nothing is on screen. */
    public static String bodyShown() {
        return current == null ? "" : current.body().visible();
    }

    /** The whole text, with its fields filled and the framing's closing line, whether or not it has finished typing. */
    public static String bodyFull() {
        return current == null ? "" : current.body().text();
    }

    /** True when the header and the text are both fully typed. */
    public static boolean typed() {
        return current != null && current.header().done() && current.body().done();
    }

    /**
     * The header of {@code transmission} as the player sees it on {@code day}: the framing's wording with the sender's name, and for a relay
     * the loop counter, grouped in thousands as the script writes it.
     */
    private static String header(Transmission transmission, long day) {
        String sender = translate(transmission.senderKey());
        String key = transmission.framing().headerKey();
        Component header = transmission.framing() == Transmission.Framing.RELAY
                ? Component.translatable(key, sender, String.format(Locale.ROOT, "%,d", transmission.loopOn(day)))
                : Component.translatable(key, sender);
        String line = translate(key, header).stripTrailing();
        if (!transmission.echoes()) {
            return line;
        }
        String echoed = new StringBuilder(sender).reverse().toString();
        return line + "\n" + translate(ECHO_KEY, Component.translatable(ECHO_KEY, echoed));
    }

    /** The day of the world the client is in, counted from 0; 0 before a world is loaded. */
    private static long day() {
        ClientLevel level = Minecraft.getInstance().level;
        return level == null ? 0 : level.getGameTime() / TICKS_PER_DAY;
    }

    /** The header of {@code transmission} as the player sees it today. */
    static String header(Transmission transmission) {
        return header(transmission, day());
    }

    /** The text of {@code payload}'s transmission with its fields filled, closed by the framing's last line. */
    static String body(TransmissionPayload payload) {
        Transmission transmission = TransmissionCatalog.require(payload.transmission());
        return fill(translate(transmission.bodyKey()), payload) + PARAGRAPH + translate(transmission.endKey());
    }

    /** A radio line types out as a transmission does, with no typing clicks under it: it is a voice. */
    private static Current build(RadioLine line) {
        Transmission.Framing framing = Transmission.Framing.LIVE;
        String header = translate(
                framing.headerKey(),
                Component.translatable(framing.headerKey(), translate("deepcharter.transmission.sender." + HAL)));
        Typewriter.LetterHook silent = (index, typedLetter) -> {};
        return new Current(
                null,
                line,
                framing,
                new Typewriter(header, silent),
                new Typewriter(translate(line.bodyKey()), silent),
                null);
    }

    private static Current build(Queued queued) {
        TransmissionPayload payload = queued.payload();
        Transmission transmission = TransmissionCatalog.require(payload.transmission());
        String header = header(transmission);
        String body = body(payload);
        Typewriter.LetterHook hook = (index, letter) -> letterTyped |= !Character.isWhitespace(letter);
        return new Current(
                transmission,
                null,
                transmission.framing(),
                new Typewriter(header, hook),
                new Typewriter(body, hook),
                queued);
    }

    private static String translate(String key) {
        return translate(key, Component.translatable(key));
    }

    private static String translate(String key, Component component) {
        if (!Language.getInstance().has(key)) {
            throw new IllegalStateException("Missing lang key " + key);
        }
        return component.getString();
    }

    private static SoundInstance play(DeepSound sound) {
        SoundInstance instance = SimpleSoundInstance.forUI(sound.event(), PITCH, SOUND_VOLUME);
        Minecraft.getInstance().getSoundManager().play(instance);
        return instance;
    }
}
