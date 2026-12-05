package io.github.pkeppeler.deepcharter.colony.plinth;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.ore.Find;
import io.github.pkeppeler.deepcharter.ore.FindKind;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.jspecify.annotations.Nullable;

/**
 * A plinth's state (#1878): the charter it stands for, the set its first find chose, the finds on it, and when the set
 * was completed, which the client reads to play the moment. The finds are a copy of {@link FindSetData}'s, which is
 * what counts: {@link FindSets} writes both, and puts the saved record's back on a plinth that differs when its chunk
 * loads. The client is sent all of it, the charter included: the renderer draws the build and the plaque, and the
 * readout's hint reads the count. Who placed which find is not kept.
 *
 * <p>Saved as plain values of vanilla codecs, not through {@code Versioned}: it is neither a SavedData nor an
 * attachment, and the record it copies is versioned.
 */
public final class PlinthBlockEntity extends BlockEntity {
    /** The game time of a set never completed. */
    public static final long NEVER = Long.MIN_VALUE;

    private @Nullable CharterId charter;
    private @Nullable FindKind kind;
    private final Set<Find> placed = EnumSet.noneOf(Find.class);
    private long completedAt = NEVER;

    public PlinthBlockEntity(BlockPos pos, BlockState state) {
        super(PlinthRegistry.PLINTH_ENTITY, pos, state);
    }

    public Optional<CharterId> charter() {
        return Optional.ofNullable(charter);
    }

    /** The set this plinth holds: chosen by its first find, empty before. */
    public Optional<FindKind> kind() {
        return Optional.ofNullable(kind);
    }

    /** The finds on it, in set order. */
    public Set<Find> placed() {
        Set<Find> copy = EnumSet.noneOf(Find.class);
        copy.addAll(placed);
        return copy;
    }

    /** Whether every find of its set is on it. */
    public boolean complete() {
        return kind != null && placed.containsAll(Find.of(kind));
    }

    /** The game time its set was completed, {@link #NEVER} before. */
    public long completedAt() {
        return completedAt;
    }

    void claim(CharterId owner) {
        charter = owner;
        changed();
    }

    /** Shows {@code finds} of {@code set} on the plinth, completed at {@code at} ({@link #NEVER} for not yet). */
    void show(FindKind set, Set<Find> finds, long at) {
        kind = set;
        placed.clear();
        placed.addAll(finds);
        completedAt = at;
        changed();
    }

    /** The finds on the plinth, as the client is sent them. */
    List<Find> shown() {
        return List.copyOf(placed);
    }

    private void changed() {
        setChanged();
        if (level != null && !level.isClientSide()) {
            BlockState state = getBlockState();
            level.sendBlockUpdated(getBlockPos(), state, state, Block.UPDATE_CLIENTS);
        }
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        if (charter != null) {
            output.store("charter", CharterId.CODEC, charter);
        }
        if (kind != null) {
            output.store("kind", FindSetData.KIND, kind);
        }
        output.store("placed", FindSetData.FIND.listOf(), List.copyOf(placed));
        if (completedAt != NEVER) {
            output.putLong("completed_at", completedAt);
        }
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        charter = input.read("charter", CharterId.CODEC).orElse(null);
        kind = input.read("kind", FindSetData.KIND).orElse(null);
        placed.clear();
        input.read("placed", FindSetData.FIND.listOf()).ifPresent(placed::addAll);
        completedAt = input.getLongOr("completed_at", NEVER);
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveCustomOnly(registries);
    }
}
