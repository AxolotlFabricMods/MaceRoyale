package org.axolotlmods.maceroyale.drop;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.happyghast.HappyGhast;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;
import org.axolotlmods.maceroyale.mixin.TransportGhastInvoker;

final class AirdropGhast extends HappyGhast {
    private static final double DISMOUNT_CLEARANCE = 1.5;

    AirdropGhast(ServerLevel level, Vec3 start, float yaw) {
        super(EntityTypes.HAPPY_GHAST, level);
        setPos(start);
        setYRot(yaw);
        setYHeadRot(yaw);
        setYBodyRot(yaw);
        setBaby(false);
        setNoAi(true);
        setNoGravity(true);
        setSilent(true);
        setPermanentlyInvulnerable(true);
        // An unmodified client clamps happy-ghast scale to the vanilla adult size.
        setItemSlot(EquipmentSlot.BODY, new ItemStack(Items.HARNESS.red()));
        lockControls();
    }

    private void lockControls() {
        // The vanilla client treats its own sole visible rider as the pilot unless
        // the synced still flag is set. The flight path does not use vanilla travel.
        ((TransportGhastInvoker) (HappyGhast) this).maceroyale$setStillTimeout(Integer.MAX_VALUE);
    }

    @Override
    protected void addPassenger(Entity passenger) {
        super.addPassenger(passenger);
        lockControls();
    }

    @Override
    protected void removePassenger(Entity passenger) {
        super.removePassenger(passenger);
        lockControls();
    }

    @Override
    protected boolean canAddPassenger(Entity passenger) {
        // Only the airdrop itself may force a player onto the aircraft.
        return false;
    }

    @Override
    public LivingEntity getControllingPassenger() {
        return null;
    }

    @Override
    public void travel(Vec3 input) {
        setDeltaMovement(Vec3.ZERO);
    }

    @Override
    public Vec3 getDismountLocationForPassenger(LivingEntity passenger) {
        // The vanilla location is on top of the hull: merely leaving the seat would
        // land a player back on it rather than giving them room to open the elytra.
        double yaw = Math.toRadians(getYRot());
        double clearance = getBbWidth() * Math.sqrt(0.5) + DISMOUNT_CLEARANCE;
        return super.getDismountLocationForPassenger(passenger).add(-Math.cos(yaw) * clearance, 0, -Math.sin(yaw) * clearance);
    }

    @Override
    public void tick() {
        super.tick();
        lockControls();
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand, Vec3 hitLocation) {
        // Consume the interaction so Player.interactOn does not retry it on the held item.
        return InteractionResult.CONSUME;
    }

    @Override
    public boolean canBeLeashed() {
        return false;
    }

    @Override
    protected boolean canDispenserEquipIntoSlot(EquipmentSlot slot) {
        return false;
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    public boolean saveAsPassenger(ValueOutput output) {
        // ServerPlayer's separate root-vehicle save path calls this directly.
        return false;
    }
}
