package io.github.pkeppeler.deepcharter.layer;

import net.minecraft.world.level.block.HalfTransparentBlock;

/**
 * The crystal of layer 5 (#2563): light passes it, and a face against another block of it is not drawn, so a spire or a
 * geode's lining reads as one crystal.
 */
final class LatticeCrystalBlock extends HalfTransparentBlock {
    LatticeCrystalBlock(Properties properties) {
        super(properties);
    }
}
