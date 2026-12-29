package io.github.pkeppeler.deepcharter.transmission;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;

/**
 * Whether the Chairman has turned on a charter (#930): act 3 begins with his first notice, T35 of the script. That is
 * saved with the charter's messages, so there is no state of its own to keep.
 */
public final class ActThree {
    private static final Identifier FIRST_NOTICE = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "t35");

    private ActThree() {}

    /** Whether act 3 begins with {@code transmission}. */
    public static boolean beginsWith(Transmission transmission) {
        return transmission.id().equals(FIRST_NOTICE);
    }

    /** False for a charter whose messages cannot be read: what the Chairman sends stays away then. */
    public static boolean entered(MinecraftServer server, CharterId charter) {
        TransmissionData data = TransmissionData.get(server);
        return data.isReadable() && data.progress(charter).fired().contains(FIRST_NOTICE);
    }
}
