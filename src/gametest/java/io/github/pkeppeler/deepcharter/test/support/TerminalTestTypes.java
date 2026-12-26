package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.terminal.PodPick;
import io.github.pkeppeler.deepcharter.terminal.TerminalActions;
import io.github.pkeppeler.deepcharter.terminal.TerminalFeature;
import io.github.pkeppeler.deepcharter.terminal.TerminalFeatures;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.netty.buffer.ByteBuf;
import java.util.List;
import java.util.Optional;
import net.fabricmc.api.ModInitializer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;

/**
 * Terminal types for the tests, registered by the test mod only so that no test handler ever sits on a production terminal.
 * A terminal block can only be registered while mods initialise, which is why this is an entrypoint.
 *
 * <ul>
 *   <li>{@link #POWERED}: for charters, needs the town's power, with the {@link #PING} and {@link #DENY} actions;</li>
 *   <li>{@link #OPEN}: always online, for anyone, with {@link #PING} and a {@link Note} as its view feature.</li>
 * </ul>
 */
public final class TerminalTestTypes implements ModInitializer {
    public static final Identifier PING = Identifier.fromNamespaceAndPath("deepcharter_test", "ping");
    /** Asks {@link PodPick} for the served pod in an action that did not register on a pod (#2518). */
    public static final Identifier PEEK = Identifier.fromNamespaceAndPath("deepcharter_test", "peek");

    /** Throws, as a broken action would. */
    public static final Identifier BREAK = Identifier.fromNamespaceAndPath("deepcharter_test", "break");

    public static final Identifier DENY = Identifier.fromNamespaceAndPath("deepcharter_test", "deny");

    public static final TerminalType POWERED =
            TerminalTypes.register(Identifier.fromNamespaceAndPath("deepcharter_test", "powered_terminal"));
    public static final TerminalType OPEN = TerminalTypes.registerAlwaysOnline(
            Identifier.fromNamespaceAndPath("deepcharter_test", "open_terminal"), TerminalType.Access.ANYONE);

    /** The view feature of {@link #OPEN}. */
    public record Note(String text) implements TerminalFeature {
        public static final StreamCodec<ByteBuf, Note> STREAM_CODEC =
                ByteBufCodecs.STRING_UTF8.map(Note::new, Note::text);
    }

    private static int pings;
    private static Optional<Optional<Charter>> lastPinger = Optional.empty();

    static {
        for (TerminalType type : List.of(POWERED, OPEN)) {
            TerminalActions.register(type, PING, context -> {
                pings++;
                lastPinger = Optional.of(context.charter());
                return Optional.empty();
            });
        }
        TerminalFeatures.register(
                OPEN, Note.STREAM_CODEC, (server, player, charter, pos) -> new Note("at " + pos.toShortString()));
        TerminalActions.register(OPEN, PEEK, context -> {
            PodPick.served(context.player(), context.pos(), context.charter());
            return Optional.empty();
        });
        TerminalActions.register(OPEN, BREAK, context -> {
            throw new IllegalStateException("broken for the test");
        });
        TerminalActions.register(POWERED, DENY, context -> Optional.of(Component.literal("denied for the test")));
    }

    /** How many times a {@link #PING} handler has run. */
    public static int pings() {
        return pings;
    }

    /** The charter the last ping ran for (itself empty for a player on none), or empty when nothing has pinged. */
    public static Optional<Optional<Charter>> lastPinger() {
        return lastPinger;
    }

    /** Loading this class registers the types; the entrypoint makes sure that happens at startup. */
    @Override
    public void onInitialize() {}
}
