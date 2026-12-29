package io.github.pkeppeler.deepcharter.creature.recovery;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.creature.DrawSources;
import io.github.pkeppeler.deepcharter.creature.PlayerHolds;
import io.github.pkeppeler.deepcharter.creature.recovery.RecoveryUnits.Refusal;
import io.github.pkeppeler.deepcharter.layer.CaveIns;
import io.github.pkeppeler.deepcharter.layer.CheckpointPresence;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.suit.OnFoot;
import io.github.pkeppeler.deepcharter.suit.SuitRegistry;
import io.github.pkeppeler.deepcharter.suit.SuitTuning;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.AbstractCraftingMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * A person on foot, shackled where they stand (#930). It keeps them for seconds and never to their harm: it takes no
 * hold of one with less than half of their suit or air, and lets go of one who comes to that, or is hurt.
 */
final class PersonMark implements RecoveryMark {
    /** Blocks before the person's feet at which it sits, in their sight and in reach of their hand. */
    private static final double BEFORE_THEM = 0.8;

    /** Degrees in a tick it goes round them, and between two places it looks at to stand. */
    private static final float ROUND = 12;
    /** Blocks beside them under which it is over them. */
    private static final double OVER = 0.5;

    private final ServerPlayer person;
    /** The way from them to it, in degrees; and whether it sits over them, where no side can be come to. */
    private float side;

    private boolean over;
    /** The ores in the pack as they were shackled. */
    private int had;

    PersonMark(ServerPlayer person) {
        this.person = person;
    }

    @Override
    public Entity body() {
        return person;
    }

    @Override
    public RecoveryTuning.Siphon siphon() {
        return RecoveryTuning.DEFAULT.foot().siphon();
    }

    @Override
    public boolean isGone(ServerLevel level) {
        return person.isRemoved() || person.level() != level || !OnFoot.is(person);
    }

    @Override
    public Optional<Refusal> refusal(ServerLevel level) {
        return barred(level).or(() -> ores() == 0 ? Optional.of(Refusal.NO_ORE) : Optional.empty());
    }

    /** Why a unit leaves the person alone, whatever they carry: also what ends a hold. */
    private Optional<Refusal> barred(ServerLevel level) {
        if (isGone(level)) {
            return Optional.of(Refusal.NOBODY);
        }
        if (PlayerHolds.anyButARecoveryUnit(person)) {
            return Optional.of(Refusal.HELD);
        }
        if (CaveIns.isWarned(person)) {
            return Optional.of(Refusal.BUSY);
        }
        if (charter().isEmpty()) {
            return Optional.of(Refusal.NO_CHARTER);
        }
        if (leastLeft() < RecoveryTuning.DEFAULT.foot().leastLeft()) {
            return Optional.of(Refusal.SHORT_OF_AIR);
        }
        if (DrawSources.inTowerLight(level, person.position())) {
            return Optional.of(Refusal.LIGHT);
        }
        return CheckpointPresence.isIn(level, person.blockPosition())
                ? Optional.of(Refusal.CHECKPOINT)
                : Optional.empty();
    }

    /** The share of the suit or of the breath that is left, whichever is less; a suit that cannot be read has none. */
    private float leastLeft() {
        float suit = Versioned.readable(person, SuitRegistry.SUIT)
                .flatMap(state -> Versioned.readable(person, SuitRegistry.TRACKS)
                        .map(tracks -> state.reserve() / tracks.capacity(SuitTuning.DEFAULT)))
                .orElse(0f);
        return Math.min(suit, (float) person.getAirSupply() / person.getMaxAirSupply());
    }

    @Override
    public boolean isStanding() {
        return person.onGround() && !person.isPassenger();
    }

    @Override
    public Optional<Ends> ends(ServerLevel level, Vec3 heldAt, int since) {
        return person.hurtTime > 0
                        || RecoveryUnits.isTakenOff(person, heldAt)
                        || barred(level).isPresent()
                ? Optional.of(Ends.WITH_NOTHING)
                : Optional.empty();
    }

    @Override
    public void takeHold(Vec3 from) {
        Shackle.putOn(person);
        Vec3 off = from.subtract(person.position());
        side = (float) (Mth.atan2(-off.x, off.z) * Mth.RAD_TO_DEG);
        over = off.horizontalDistance() < OVER || !isOpenAt(side);
        had = ores();
    }

    @Override
    public void release() {
        Shackle.takeOff(person);
    }

    /** It goes round them to where they look, as far as there is room, and never through them. */
    @Override
    public void tick() {
        float next = Mth.approachDegrees(side, person.getYRot(), ROUND);
        if (!over && isOpenAt(next)) {
            side = next;
        }
    }

    private boolean isOpenAt(float yaw) {
        return RecoveryWay.isOpen(person.level(), BlockPos.containing(beside(yaw)));
    }

    private Vec3 beside(float yaw) {
        return person.position().add(Vec3.directionFromRotation(0, yaw).scale(BEFORE_THEM));
    }

    @Override
    public Vec3 seat() {
        return over ? person.position().add(0, person.getBbHeight(), 0) : beside(side);
    }

    @Override
    public List<BlockPos> approach(ServerLevel level, List<BlockPos> way) {
        return RecoveryWay.toBeside(level, person, way);
    }

    @Override
    public int stowTicks() {
        return RecoveryTuning.DEFAULT.foot().stowTicks();
    }

    @Override
    public Component leaves(int ores) {
        return Component.translatable(
                "creature.deepcharter.recovery_foot_takes",
                ores,
                RecoveryTuning.DEFAULT.clamp().blows());
    }

    @Override
    public boolean isMinded() {
        return true;
    }

    @Override
    public boolean cuts() {
        return false;
    }

    /** One loose stack, and what takes a single item off it as the player's own hand would. */
    private record Loose(ItemStack stack, Supplier<ItemStack> one) {}

    /**
     * Everything loose that they have about them: the pack, what the cursor has picked up, and what lies in the grid
     * they craft in. Not what is in a box or a bundle.
     */
    private List<Loose> loose() {
        List<Loose> loose = new ArrayList<>();
        Inventory pack = person.getInventory();
        for (int slot = 0; slot < pack.getContainerSize(); slot++) {
            ItemStack stack = pack.getItem(slot);
            loose.add(new Loose(stack, () -> stack.split(1)));
        }
        ItemStack carried = person.containerMenu.getCarried();
        loose.add(new Loose(carried, () -> carried.split(1)));
        Set<AbstractContainerMenu> menus = new LinkedHashSet<>(List.of(person.inventoryMenu, person.containerMenu));
        for (AbstractContainerMenu menu : menus) {
            if (menu instanceof AbstractCraftingMenu crafting) {
                // Through the slot, so that the grid's result goes with what it was laid out from.
                crafting.getInputGridSlots()
                        .forEach(slot -> loose.add(new Loose(slot.getItem(), () -> slot.remove(1))));
            }
        }
        return loose;
    }

    @Override
    public int ores() {
        return loose().stream()
                .map(Loose::stack)
                .filter(stack -> OreRegistry.typeOf(stack).isPresent())
                .mapToInt(ItemStack::getCount)
                .sum();
    }

    @Override
    public Optional<ItemStack> takeCheapest() {
        Optional<Loose> found = Optional.empty();
        int least = Integer.MAX_VALUE;
        for (Loose stack : loose()) {
            Optional<OreType> ore = OreRegistry.typeOf(stack.stack());
            if (ore.isPresent() && ore.get().value() < least) {
                least = ore.get().value();
                found = Optional.of(stack);
            }
        }
        Optional<ItemStack> ore = found.map(stack -> stack.one().get());
        changed();
        return ore;
    }

    private void changed() {
        person.getInventory().setChanged();
        person.containerMenu.broadcastChanges();
    }

    @Override
    public boolean giveBack(ServerLevel level, ItemStack ore) {
        if (person.isRemoved() || person.level() != level || !person.isAlive()) {
            return false;
        }
        boolean back = person.getInventory().add(ore);
        changed();
        return back;
    }

    @Override
    public Optional<CharterId> charter() {
        return Charters.readableCharterOf(person.level().getServer(), person.getUUID())
                .map(Charter::id);
    }

    @Override
    public List<ServerPlayer> people() {
        return person.isAlive() ? List.of(person) : List.of();
    }

    @Override
    public void tellHeld() {
        // action-bar: creature.deepcharter.recovery_shackled
        person.sendOverlayMessage(Component.translatable(
                "creature.deepcharter.recovery_shackled",
                RecoveryTuning.DEFAULT.clamp().blows()));
    }

    @Override
    public Component off() {
        return Component.translatable(
                had > 0 && ores() >= had
                        ? "creature.deepcharter.recovery_foot_off"
                        : "creature.deepcharter.recovery_foot_let_go");
    }

    @Override
    public Component blow(int left) {
        return Component.translatable("creature.deepcharter.recovery_blow_shackle", left);
    }

    @Override
    public void show(int hose, int siphoned, int cut) {}

    @Override
    public void tellTaken(int hose, int blows) {
        // action-bar: creature.deepcharter.recovery_foot_ore
        person.sendOverlayMessage(Component.translatable("creature.deepcharter.recovery_foot_ore", hose, blows));
    }
}
