package io.github.pkeppeler.deepcharter.terminal;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * What a repaired terminal does when a player presses one of its buttons. {@link Terminals#act} has already checked that the
 * terminal exists, that the player is within range, that the terminal accepts the player (a charter, for a charter-only terminal), and that the terminal is repaired, so the handler
 * only applies its own rules. Register one with {@link TerminalActions#register}.
 */
@FunctionalInterface
public interface TerminalAction {
    /** Runs the action: empty when it was done, or the reason it was refused, which the player is shown. */
    Optional<Component> run(Context context);

    /** What the page says for {@code refusal}, which {@link #run} returned: more than the action bar has room for. */
    default Component pageLine(ServerPlayer player, Component refusal) {
        return refusal;
    }

    /**
     * Everything {@link #run} receives.
     *
     * @param charter the player's charter: always present for a {@link TerminalType.Access#CHARTER_ONLY} terminal
     * @param args what the client sent with the action. It is untrusted: read it defensively.
     * @param onPod present for an action on a pod ({@link TerminalActions#registerOnPod}) */
    record Context(
            MinecraftServer server,
            ServerPlayer player,
            Optional<Charter> charter,
            TerminalType type,
            BlockPos pos,
            CompoundTag args,
            Optional<OnPod> onPod) {
        /** A context for an action that is on no pod. */
        public Context(
                MinecraftServer server,
                ServerPlayer player,
                Optional<Charter> charter,
                TerminalType type,
                BlockPos pos,
                CompoundTag args) {
            this(server, player, charter, type, pos, args, Optional.empty());
        }

        /** This context for an action on a pod, which works on {@code pod}. */
        Context on(Optional<PodEntity> pod) {
            return new Context(server, player, charter, type, pos, args, Optional.of(new OnPod(pod)));
        }

        /**
         * The pod the action works on, the one the player's page showed; empty when there is none, which the action
         * words its own refusal for.
         *
         * @throws IllegalStateException for an action that did not register on a pod
         */
        public Optional<PodEntity> pod() {
            return onPod.orElseThrow(() -> new IllegalStateException(
                            type.id() + ": an action on a pod registers with TerminalActions.registerOnPod"))
                    .pod();
        }
    }

    /** What an action on a pod was given. */
    record OnPod(Optional<PodEntity> pod) {}
}
