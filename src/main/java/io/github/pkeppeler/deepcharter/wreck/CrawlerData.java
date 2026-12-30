package io.github.pkeppeler.deepcharter.wreck;

import com.mojang.serialization.Codec;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import java.util.Optional;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedDataType;

/** What {@link CrawlerWreck} has to remember (#713). No number is kept for a Crawler. */
public final class CrawlerData extends FindData {
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "checkpoint_crawler");
    public static final Codec<CrawlerData> CODEC = codec(CrawlerData::new);
    // Datafixer type: as for CharterData (ADR 0007), vanilla's fixers find nothing of theirs in a file that carries our
    // own version.
    public static final SavedDataType<CrawlerData> TYPE =
            new SavedDataType<>(ID, CrawlerData::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    public CrawlerData() {
        super(ID);
    }

    private CrawlerData(Versioned<Body> loaded) {
        super(ID, loaded);
    }

    /** The data if it is readable; otherwise empty, after logging that once. Never throws. Server thread. */
    static Optional<CrawlerData> readable(MinecraftServer server) {
        return Optional.of(server.getDataStorage().computeIfAbsent(TYPE)).filter(FindData::isReadable);
    }
}
