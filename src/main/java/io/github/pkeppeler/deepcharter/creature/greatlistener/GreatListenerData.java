package io.github.pkeppeler.deepcharter.creature.greatlistener;

import com.mojang.serialization.Codec;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.creature.boss.BossData;
import java.util.List;
import java.util.function.UnaryOperator;
import net.minecraft.core.GlobalPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedDataType;

/** How far each charter has driven the Great Listener off (#929). */
public final class GreatListenerData extends BossData {
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "great_listener");
    public static final Codec<GreatListenerData> CODEC = codec(GreatListenerData::new);
    // Datafixer type: as for CharterData (ADR 0007).
    public static final SavedDataType<GreatListenerData> TYPE =
            new SavedDataType<>(ID, GreatListenerData::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    public GreatListenerData() {
        super(ID);
    }

    private GreatListenerData(Versioned<Saved> loaded) {
        super(ID, loaded);
    }

    /** The world's record. Never throws. */
    static GreatListenerData in(MinecraftServer server) {
        return server.getDataStorage().computeIfAbsent(TYPE);
    }

    /** What {@code charter} has done. */
    public static Record of(MinecraftServer server, CharterId charter) {
        return in(server).recordOf(charter);
    }

    /** Changes what {@code charter} has done. */
    // test-seam: a test of the end of a fight begins near it
    public static void update(MinecraftServer server, CharterId charter, UnaryOperator<Record> change) {
        in(server).change(charter, change);
    }

    /** The lairs in which it is awake. */
    static List<GlobalPos> awake(MinecraftServer server) {
        return in(server).lairs();
    }

    /** Marks {@code lair} as one where it sleeps. */
    // test-seam: a test leaves none of its lairs awake in the world's record
    public static void sleeps(MinecraftServer server, GlobalPos lair) {
        setAwake(server, lair, false);
    }

    static void setAwake(MinecraftServer server, GlobalPos lair, boolean awake) {
        in(server).markAwake(lair, awake);
    }
}
