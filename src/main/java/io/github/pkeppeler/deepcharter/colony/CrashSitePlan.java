package io.github.pkeppeler.deepcharter.colony;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import net.minecraft.core.BlockPos;

/**
 * The layout file's {@code lander} (tools/colony/lander.py writes it): the crashed supply lander and the derrick mast
 * that {@link ColonyBuilder} sets down in the yard of a new world (#471). Every position is an offset from the lander's
 * foot, on the ground, and as it lies south of the road: north of it the whole is mirrored, so the same side faces the
 * road.
 *
 * @param areas   the boxes of columns levelled for it; their Y is ignored
 * @param outline the corners of the ground it takes, in order round it
 */
public record CrashSitePlan(List<ColonyLayout.Piece> pieces, List<HaulRoadPlan.Box> areas, List<BlockPos> outline) {
    static final Codec<CrashSitePlan> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                    ColonyLayout.Piece.CODEC.listOf().fieldOf("pieces").forGetter(CrashSitePlan::pieces),
                    HaulRoadPlan.Box.CODEC.listOf().fieldOf("areas").forGetter(CrashSitePlan::areas),
                    BlockPos.CODEC.listOf().fieldOf("outline").forGetter(CrashSitePlan::outline))
            .apply(instance, CrashSitePlan::new));

    public CrashSitePlan {
        pieces = List.copyOf(pieces);
        areas = List.copyOf(areas);
        outline = List.copyOf(outline);
    }
}
