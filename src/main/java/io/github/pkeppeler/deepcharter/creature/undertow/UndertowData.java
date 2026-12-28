package io.github.pkeppeler.deepcharter.creature.undertow;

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

/** How far each charter has driven the Undertow down, and where it is awake (#922). */
public final class UndertowData extends BossData {
    public static final int VERSION = 1;
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "undertow");
    public static final Codec<UndertowData> CODEC = codec(VERSION, UndertowData::new);
    // Datafixer type: as for CharterData (ADR 0007).
    public static final SavedDataType<UndertowData> TYPE =
            new SavedDataType<>(ID, UndertowData::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    public UndertowData() {
        super(ID, VERSION);
    }

    private UndertowData(Versioned<Saved> loaded) {
        super(ID, VERSION, loaded);
    }

    /** The world's record. Never throws. */
    static UndertowData in(MinecraftServer server) {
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

    static void setAwake(MinecraftServer server, GlobalPos lair, boolean awake) {
        in(server).markAwake(lair, awake);
    }
}
