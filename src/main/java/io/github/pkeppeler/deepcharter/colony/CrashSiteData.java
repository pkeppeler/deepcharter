package io.github.pkeppeler.deepcharter.colony;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.SavedState;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import java.util.Map;
import java.util.Optional;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * Where the crashed lander lies ({@link CrashSite}), saved when the place is chosen, so a build that stopped half way
 * sets it down in the same place. Versioned as {@link ColonySite} is.
 */
public final class CrashSiteData extends SavedData {
    private static final int VERSION = 1;
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "crash_site");

    /** @param levelled true once its ground is levelled, which reads the natural ground and so is done once */
    private record Body(Optional<CrashSite> site, boolean levelled) {
        private static final MapCodec<Body> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                        CrashSite.CODEC.optionalFieldOf("site").forGetter(Body::site),
                        Codec.BOOL.fieldOf("levelled").forGetter(Body::levelled))
                .apply(instance, Body::new));
    }

    private static final Codec<Versioned<Body>> VERSIONED_CODEC = Versioned.codec(VERSION, Body.CODEC, Map.of());
    static final Codec<CrashSiteData> CODEC = VERSIONED_CODEC.xmap(CrashSiteData::new, CrashSiteData::versioned);
    // Datafixer type: as for CharterData (ADR 0007), vanilla's fixers find nothing of theirs in a file that carries our
    // own version.
    public static final SavedDataType<CrashSiteData> TYPE =
            new SavedDataType<>(ID, CrashSiteData::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    private final SavedState<Body> state;

    CrashSiteData() {
        this.state = SavedState.fresh(ID, VERSION, new Body(Optional.empty(), false));
    }

    private CrashSiteData(Versioned<Body> loaded) {
        this.state = SavedState.load(ID, VERSION, loaded, body -> body);
    }

    private Versioned<Body> versioned() {
        return state.versioned(body -> body);
    }

    static CrashSiteData get(MinecraftServer server) {
        return server.getDataStorage().computeIfAbsent(TYPE);
    }

    /** The data if it is readable; otherwise empty, after logging that once. */
    static Optional<CrashSiteData> readable(MinecraftServer server) {
        return Optional.of(get(server)).filter(data -> data.state.isReadable());
    }

    Optional<CrashSite> site() {
        return state.orThrow().site();
    }

    boolean levelled() {
        return state.orThrow().levelled();
    }

    // test-seam: SalvageLots' test puts a site where it sets down a lot
    public void choose(CrashSite site) {
        set(new Body(Optional.of(site), false));
    }

    void levelledLand() {
        set(new Body(site(), true));
    }

    private void set(Body body) {
        state.set(body);
        setDirty();
    }
}
