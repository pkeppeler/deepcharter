package io.github.pkeppeler.deepcharter.wreck;

import com.mojang.serialization.Codec;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import java.util.Optional;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedDataType;

/** What {@link ShrineWreck} has to remember (#2551). No number is kept for a Badger. */
public final class ShrineData extends FindData {
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "badger_shrine");
    public static final Codec<ShrineData> CODEC = codec(ShrineData::new);
    // Datafixer type: as for CharterData (ADR 0007), vanilla's fixers find nothing of theirs in a file that carries our
    // own version.
    public static final SavedDataType<ShrineData> TYPE =
            new SavedDataType<>(ID, ShrineData::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    public ShrineData() {
        super(ID);
    }

    private ShrineData(Versioned<Body> loaded) {
        super(ID, loaded);
    }

    /** The data if it is readable; otherwise empty, after logging that once. Never throws. Server thread. */
    static Optional<ShrineData> readable(MinecraftServer server) {
        return Optional.of(server.getDataStorage().computeIfAbsent(TYPE)).filter(FindData::isReadable);
    }
}
