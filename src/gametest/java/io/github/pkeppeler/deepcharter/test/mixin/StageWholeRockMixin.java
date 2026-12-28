package io.github.pkeppeler.deepcharter.test.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.test.support.StageClock;
import java.util.Objects;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseChunk;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Study of #233, throwaway: with DEEPCHARTER_WHOLE_ROCK set, the unbuilt depth's sections are made of the default block
 * whole, and the fill writes no block there. A row that was not solid is counted as "rock.wrong".
 */
@Mixin(value = NoiseBasedChunkGenerator.class, remap = false)
@SuppressWarnings("UnusedMethod")
public abstract class StageWholeRockMixin {
    @Inject(method = "doFill", at = @At("HEAD"))
    private void deepcharter$wholeRock(NoiseChunk noise, ChunkAccess chunk, CallbackInfo ci) {
        // level-height: the campaign world is told from its cut windows by its floor
        if (!StageClock.WHOLE_ROCK || chunk.getMinY() != CampaignBands.UNBUILT.minY()) {
            return;
        }
        BlockState rock = ((NoiseBasedChunkGenerator) (Object) this)
                .generatorSettings()
                .value()
                .defaultBlock();
        PalettedContainerFactory factory = Objects.requireNonNull(StageClock.factory, "set as a run begins");
        LevelChunkSection[] sections = chunk.getSections();
        for (int i = 0; i < CampaignBands.UNBUILT.height() / 16; i++) {
            var states = new PalettedContainer<>(rock, factory.blockStatesStrategy());
            sections[i] = new LevelChunkSection(states, sections[i].getBiomes());
        }
    }

    @WrapOperation(
            method = "doFill",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/levelgen/Aquifer;computeSubstance(IIID)Lnet/minecraft/world/level/block/state/BlockState;"))
    private @Nullable BlockState deepcharter$skip(
            Aquifer aquifer, int x, int y, int z, double density, Operation<@Nullable BlockState> original) {
        if (StageClock.WHOLE_ROCK && y < CampaignBands.UNBUILT.minY() + CampaignBands.UNBUILT.height()) {
            if (density <= 0) {
                StageClock.add("rock.wrong", StageClock.now());
            }
            return Blocks.AIR.defaultBlockState();
        }
        return original.call(aquifer, x, y, z, density);
    }
}
