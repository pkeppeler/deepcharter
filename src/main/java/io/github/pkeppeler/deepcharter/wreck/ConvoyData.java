package io.github.pkeppeler.deepcharter.wreck;

import com.mojang.serialization.Codec;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import java.util.Optional;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedDataType;

/** What {@link ConvoyWreck} has to remember (#2550); its number is HAULER-0009. */
public final class ConvoyData extends FindData {
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "convoy_nine");
    public static final Codec<ConvoyData> CODEC = codec(ConvoyData::new);
    // Datafixer type: as for CharterData (ADR 0007), vanilla's fixers find nothing of theirs in a file that carries our
    // own version.
    public static final SavedDataType<ConvoyData> TYPE =
            new SavedDataType<>(ID, ConvoyData::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    public ConvoyData() {
        super(ID);
    }

    private ConvoyData(Versioned<Body> loaded) {
        super(ID, loaded);
    }

    /** The data if it is readable; otherwise empty, after logging that once. Never throws. Server thread. */
    static Optional<ConvoyData> readable(MinecraftServer server) {
        return Optional.of(server.getDataStorage().computeIfAbsent(TYPE)).filter(FindData::isReadable);
    }
}
