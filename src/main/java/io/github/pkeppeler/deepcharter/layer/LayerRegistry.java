package io.github.pkeppeler.deepcharter.layer;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.layer.gen.AirFaceLiningFeature;
import io.github.pkeppeler.deepcharter.layer.gen.BadgerShrineFeature;
import io.github.pkeppeler.deepcharter.layer.gen.BandBiomeSource;
import io.github.pkeppeler.deepcharter.layer.gen.CaveOreFeature;
import io.github.pkeppeler.deepcharter.layer.gen.CheckpointFeature;
import io.github.pkeppeler.deepcharter.layer.gen.ClaimShaftFeature;
import io.github.pkeppeler.deepcharter.layer.gen.ConvoyNineFeature;
import io.github.pkeppeler.deepcharter.layer.gen.CrateCaveFeature;
import io.github.pkeppeler.deepcharter.layer.gen.CrystalSpireFeature;
import io.github.pkeppeler.deepcharter.layer.gen.CrystalThreadFeature;
import io.github.pkeppeler.deepcharter.layer.gen.FloodFeature;
import io.github.pkeppeler.deepcharter.layer.gen.GeodeFeature;
import io.github.pkeppeler.deepcharter.layer.gen.GrainedCrustPass;
import io.github.pkeppeler.deepcharter.layer.gen.InChunkOffsetPlacement;
import io.github.pkeppeler.deepcharter.layer.gen.LavaBlistersFeature;
import io.github.pkeppeler.deepcharter.layer.gen.LayerRowsPlacement;
import io.github.pkeppeler.deepcharter.layer.gen.LymphiumNodeFeature;
import io.github.pkeppeler.deepcharter.layer.gen.NarrowCaveFunction;
import io.github.pkeppeler.deepcharter.layer.gen.OldFurnacesFeature;
import io.github.pkeppeler.deepcharter.layer.gen.RibVaultsFeature;
import io.github.pkeppeler.deepcharter.layer.gen.SpansRule;
import io.github.pkeppeler.deepcharter.layer.gen.StillRiversFeature;
import io.github.pkeppeler.deepcharter.layer.gen.StrataRule;
import io.github.pkeppeler.deepcharter.layer.gen.SurveyBayFeature;
import io.github.pkeppeler.deepcharter.layer.gen.WatchingWallFeature;
import io.github.pkeppeler.deepcharter.layer.gen.YBandFunction;
import io.github.pkeppeler.deepcharter.layer.gen.ZoneBiomeSource;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.TicketType;

/** Registrations of the layer chain. The dimensions are data, so only the blocks, the biome sources and the generator's own
 * placement and feature register in code. */
public final class LayerRegistry {
    /**
     * The ticket that holds the arrival area of the next dimension (#1159, ADR 0089): it loads and simulates the chunks, keeps the
     * dimension active, and is not saved ({@code FLAG_PERSIST} unset), so a restart finds no ticket and the approach starts again. It lapses
     * {@link LayerTuning#seamTicketTimeout()} ticks after its last refresh. Vanilla's own types do not fit: {@code PORTAL} and
     * {@code ENDER_PEARL} time out at 300 and 40 ticks and are shared with portals and pearls.
     */
    public static final TicketType SEAM_ARRIVAL = Registry.register(
            BuiltInRegistries.TICKET_TYPE,
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "seam_arrival"),
            new TicketType(
                    LayerTuning.DEFAULT.seamTicketTimeout(),
                    TicketType.FLAG_LOADING | TicketType.FLAG_SIMULATION | TicketType.FLAG_KEEP_DIMENSION_ACTIVE));

    private LayerRegistry() {}

    public static void register() {
        LayerAttributes.register();
        LayerBlocks.register();
        LayerItems.register();
        ZoneBiomeSource.register();
        BandBiomeSource.register();
        GrainedCrustPass.register();
        LayerRowsPlacement.register();
        InChunkOffsetPlacement.register();
        AirFaceLiningFeature.register();
        FloodFeature.register();
        GeodeFeature.register();
        CrystalSpireFeature.register();
        CrystalThreadFeature.register();
        StillRiversFeature.register();
        LavaBlistersFeature.register();
        CheckpointFeature.register();
        RibVaultsFeature.register();
        OldFurnacesFeature.register();
        SurveyBayFeature.register();
        WatchingWallFeature.register();
        ClaimShaftFeature.register();
        CaveOreFeature.register();
        CrateCaveFeature.register();
        BadgerShrineFeature.register();
        ConvoyNineFeature.register();
        LymphiumNodeFeature.register();
        StrataRule.register();
        SpansRule.register();
        NarrowCaveFunction.register();
        YBandFunction.register();
    }
}
