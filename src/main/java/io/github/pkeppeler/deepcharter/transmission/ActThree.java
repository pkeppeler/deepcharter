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

    /** False for a charter whose messages cannot be read: what the Chairman sends stays away then. */
    // test-seam: what brings a Recovery unit is a later step of #930, and asks this
    public static boolean entered(MinecraftServer server, CharterId charter) {
        TransmissionData data = TransmissionData.get(server);
        return data.isReadable() && data.progress(charter).fired().contains(FIRST_NOTICE);
    }
}
