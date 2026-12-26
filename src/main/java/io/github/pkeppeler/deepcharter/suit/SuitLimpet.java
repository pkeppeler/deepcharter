package io.github.pkeppeler.deepcharter.suit;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.pod.PodLimpets;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.sound.SoundPackets;
import io.netty.buffer.ByteBuf;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.player.Player;

/**
 * A limpet on a person's suit (#921): it sits on the front of it, and after a few seconds cracks the seal, so the suit
 * drains {@link SuitLimpetTuning#drain()} times as fast ({@link SuitTicker}). The person pulls it off in a few pulls,
 * a crewmate in one; it lets go by itself out of the water and as they board a pod. One to a suit.
 *
 * <p>Saved with the player, so a relog is no way out; not kept across a death. Unreadable, it reads as none and none
 * can settle.
 */
public final class SuitLimpet {
    public static final int VERSION = 1;

    /**
     * What is on a suit.
     *
     * @param on    whether one sits on the suit; the rest is 0 without
     * @param held  seconds it has
     * @param pulls pulls of the person's own hand so far
     * @param dry   seconds they have been out of the water
     */
    public record State(boolean on, int held, int pulls, int dry) {
        static final State NONE = new State(false, 0, 0, 0);
        public static final MapCodec<State> BODY = RecordCodecBuilder.mapCodec(instance -> instance.group(
                        Codec.BOOL.fieldOf("on").forGetter(State::on),
                        Codec.INT.fieldOf("held").forGetter(State::held),
                        Codec.INT.fieldOf("pulls").forGetter(State::pulls),
                        Codec.INT.fieldOf("dry").forGetter(State::dry))
                .apply(instance, State::new));
        static final StreamCodec<ByteBuf, State> STREAM = StreamCodec.composite(
                ByteBufCodecs.BOOL,
                State::on,
                ByteBufCodecs.VAR_INT,
                State::held,
                ByteBufCodecs.VAR_INT,
                State::pulls,
                ByteBufCodecs.VAR_INT,
                State::dry,
                State::new);

        public State {
            if (held < 0 || pulls < 0 || dry < 0) {
                throw new IllegalArgumentException("a suit limpet's counts are not negative");
            }
        }

        private boolean cracked() {
            return on && held >= SuitLimpetTuning.DEFAULT.crackSeconds();
        }
    }

    public static final AttachmentType<Versioned<State>> STATE = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "suit_limpet"),
            builder -> builder.persistent(Versioned.codec(VERSION, State.BODY))
                    .initializer(() -> Versioned.of(State.NONE))
                    .syncWith(Versioned.streamCodec(VERSION, State.STREAM), AttachmentSyncPredicate.targetOnly()));

    private SuitLimpet() {}

    /** Loads the class, which registers the attachment. */
    static void register() {}

    private static State of(Player person) {
        return Versioned.readable(person, STATE).orElse(State.NONE);
    }

    public static boolean on(Player person) {
        return of(person).on();
    }

    /** Whether the one on {@code person} has cracked the suit's seal. Their own client knows too. */
    public static boolean cracked(Player person) {
        return of(person).cracked();
    }

    public static boolean canSettle(Player person) {
        return Versioned.readable(person, STATE).filter(state -> !state.on()).isPresent();
    }

    /** How many times as fast {@code person}'s suit drains for it. */
    static float drain(Player person) {
        return cracked(person) ? SuitLimpetTuning.DEFAULT.drain() : 1f;
    }

    /** Server only: one seals onto {@code person}'s suit, who is told what to do. */
    public static void settle(ServerPlayer person) {
        person.setAttached(STATE, Versioned.of(new State(true, 0, 0, 0)));
        PodLimpets.explain(person);
        person.sendOverlayMessage(
                Component.translatable("creature.deepcharter.limpet_suit", Component.keybind("key.attack")));
        SoundPackets.playTo(person, DeepSound.CREATURE_LIMPET_KNOCK, SoundSource.UI);
    }

    /** Server only: {@code hand} pulls at the one on {@code person}. True when that has it off. */
    public static boolean pull(ServerPlayer person, ServerPlayer hand) {
        State state = of(person);
        if (!state.on()) {
            return false;
        }
        int pulls = state.pulls() + 1;
        int needed = SuitLimpetTuning.DEFAULT.pulls();
        if (hand == person && pulls < needed) {
            person.setAttached(STATE, Versioned.of(new State(true, state.held(), pulls, state.dry())));
            person.sendOverlayMessage(Component.translatable("creature.deepcharter.limpet_suit_gives", needed - pulls));
            return false;
        }
        end(person);
        if (hand != person) {
            hand.sendOverlayMessage(Component.translatable("creature.deepcharter.limpet_pried"));
        }
        return true;
    }

    private static void end(ServerPlayer person) {
        person.setAttached(STATE, Versioned.of(State.NONE));
        person.sendOverlayMessage(Component.translatable("creature.deepcharter.limpet_suit_off"));
    }

    /** One second of it, before the suit pays for the second. */
    static void second(ServerPlayer person) {
        State state = of(person);
        if (!state.on()) {
            return;
        }
        int dry = person.isInWater() ? 0 : state.dry() + 1;
        if (!OnFoot.is(person)
                || dry >= SuitLimpetTuning.DEFAULT.drySeconds()
                || person.level().getDifficulty() == Difficulty.PEACEFUL) {
            end(person);
            return;
        }
        State now = new State(true, state.held() + 1, state.pulls(), dry);
        person.setAttached(STATE, Versioned.of(now));
        if (now.cracked() && !state.cracked()) {
            person.sendOverlayMessage(Component.translatable("creature.deepcharter.limpet_suit_cracks"));
            SoundPackets.playTo(person, DeepSound.SUIT_LIMPET_CRACK, SoundSource.UI);
        }
    }
}
