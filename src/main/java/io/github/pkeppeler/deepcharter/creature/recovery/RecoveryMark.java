package io.github.pkeppeler.deepcharter.creature.recovery;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.creature.recovery.RecoveryUnits.Refusal;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/** Whom a Recovery unit comes for (#930): a pod, or a person on foot. */
interface RecoveryMark {
    /** How a unit has to let go. */
    enum Ends {
        /** With what is in its hose. */
        WITH_THE_HOSE,
        WITH_NOTHING
    }

    Entity body();

    /** What it may take, and for how long. */
    RecoveryTuning.Siphon siphon();

    /** Whether there is nobody left to come for. */
    boolean isGone(ServerLevel level);

    /** Why none is sent for it now, nor takes hold; one that is under way or has hold of it apart. */
    Optional<Refusal> refusal(ServerLevel level);

    /** Whether it stands on something, so that it is not held in the air. */
    boolean isStanding();

    /** Why the unit that has had it at {@code heldAt} has to let go at once; {@code since} ticks into the hold. */
    Optional<Ends> ends(ServerLevel level, Vec3 heldAt, int since);

    /** Where a unit that came from {@code from} sits as it holds. Asked once, as it takes hold. */
    void takeHold(Vec3 from);

    Vec3 seat();

    /** {@code way} to the body, as it goes to this one. */
    default List<BlockPos> approach(ServerLevel level, List<BlockPos> way) {
        return way;
    }

    /** One tick of its hold. */
    default void tick() {}

    /** Ticks it stays by the body with what it took, to stow its hose, before it sets out. */
    default int stowTicks() {
        return 0;
    }

    /** What its people are told as it lets go with {@code ores}. */
    Component leaves(int ores);

    /** The way it faces there, from {@code seat}. */
    default Vec3 front(Vec3 seat) {
        return body().position().subtract(seat);
    }

    /** Whether somebody is there to be robbed: the siphon runs only then. */
    boolean isMinded();

    /** Whether its drill key is held, which cuts a clamp. */
    boolean cuts();

    int ores();

    /** Takes its cheapest ore; empty with none. */
    Optional<ItemStack> takeCheapest();

    /** Puts {@code ore} back where it was taken from. False with no room there. */
    boolean giveBack(ServerLevel level, ItemStack ore);

    Optional<CharterId> charter();

    /** Who is there and is told of it; none for the dead. */
    List<ServerPlayer> people();

    /** Tells that a unit has taken hold. */
    void tellHeld();

    /** The line that it is off and took nothing: that all the ore is there only where there was some, and is. */
    Component off();

    /** The line for a blow at it that leaves {@code left}. */
    Component blow(int left);

    /** Shows how far the unit is, after each tick of its hold. */
    void show(int hose, int siphoned, int cut);

    /** One more ore is in the hose, {@code hose} in all; {@code blows} are left to free it. */
    void tellTaken(int hose, int blows);

    /** The unit is off: whatever kept the body in place goes. */
    void release();
}
