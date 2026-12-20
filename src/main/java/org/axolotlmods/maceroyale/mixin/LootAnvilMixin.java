package org.axolotlmods.maceroyale.mixin;

import java.util.function.BiConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.StringUtil;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.ItemCombinerMenu;
import net.minecraft.world.inventory.ItemCombinerMenuSlotDefinition;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LevelEvent;
import org.axolotlmods.maceroyale.MaceRoyale;
import org.axolotlmods.maceroyale.loot.LootItems;
import org.axolotlmods.maceroyale.loot.MatchAnvilResult;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AnvilMenu.class)
public abstract class LootAnvilMixin extends ItemCombinerMenu implements MatchAnvilResult {
    @Shadow @Final private DataSlot cost;
    @Shadow private int repairItemCountCost;
    @Shadow private boolean onlyRenaming;
    @Shadow private String itemName;
    @Unique private boolean maceroyale$freeProtectionResult;

    protected LootAnvilMixin(MenuType<?> menuType, int id, Inventory inventory, ContainerLevelAccess access,
                            ItemCombinerMenuSlotDefinition slots) {
        super(menuType, id, inventory, access, slots);
    }

    @Override
    public boolean maceroyale$hasFreeProtectionResult() {
        return maceroyale$freeProtectionResult;
    }

    @Inject(method = "createResult", at = @At("HEAD"), cancellable = true)
    private void maceroyale$createProtectionResult(CallbackInfo ci) {
        maceroyale$freeProtectionResult = false;
        if (!maceroyale$allowsFreeProtection(player)) {
            return;
        }
        ItemStack armor = inputSlots.getItem(AnvilMenu.INPUT_SLOT);
        ItemStack book = inputSlots.getItem(AnvilMenu.ADDITIONAL_SLOT);
        boolean renaming = StringUtil.isBlank(itemName) ? armor.has(DataComponents.CUSTOM_NAME)
                : !itemName.equals(armor.getHoverName().getString());
        if (renaming || !LootItems.isProtectionRecipe(armor, book)) {
            return;
        }
        ItemStack result = LootItems.protectionResult(armor, book);
        maceroyale$freeProtectionResult = !result.isEmpty();
        repairItemCountCost = maceroyale$freeProtectionResult ? 1 : 0;
        onlyRenaming = false;
        cost.set(0);
        resultSlots.setItem(0, result);
        broadcastChanges();
        ci.cancel();
    }

    @Inject(method = "mayPickup", at = @At("HEAD"), cancellable = true)
    private void maceroyale$canTakeFreeProtection(Player user, boolean hasItem, CallbackInfoReturnable<Boolean> cir) {
        if (maceroyale$freeProtectionResult) {
            // Vanilla's positive-cost check would reject a genuinely free operation.
            cir.setReturnValue(hasItem && maceroyale$allowsFreeProtection(user) && stillValid(user));
        }
    }

    @Redirect(method = "onTake", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/player/Player;giveExperienceLevels(I)V"))
    private void maceroyale$chargeVanillaRecipesOnly(Player user, int levels) {
        if (!maceroyale$freeProtectionResult) {
            user.giveExperienceLevels(levels);
        }
    }

    @Redirect(method = "onTake", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/inventory/ContainerLevelAccess;execute(Ljava/util/function/BiConsumer;)V"))
    private void maceroyale$preserveMatchAnvil(ContainerLevelAccess context, BiConsumer<Level, BlockPos> vanilla) {
        var round = MaceRoyale.round();
        context.execute((level, pos) -> {
            if (round != null && level instanceof ServerLevel server && round.isMatchAnvil(server, pos)) {
                level.levelEvent(LevelEvent.SOUND_ANVIL_USED, pos, 0);
            } else {
                vanilla.accept(level, pos);
            }
        });
    }

    @Unique
    private boolean maceroyale$allowsFreeProtection(Player user) {
        var round = MaceRoyale.round();
        return user instanceof ServerPlayer serverPlayer && round != null && round.isFighting(serverPlayer)
                && access.evaluate((level, pos) -> level == serverPlayer.level()
                        && level.getBlockState(pos).is(BlockTags.ANVIL)
                        && round.isMatchAnvil(serverPlayer.level(), pos), false);
    }
}
