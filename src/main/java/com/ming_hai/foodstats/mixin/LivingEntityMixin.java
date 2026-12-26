package com.ming_hai.foodstats.mixin;

import com.ming_hai.foodstats.events.PlayerEvents;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 对应 NeoForge 的 LivingEntityUseItemEvent.Finish。
 *
 * <p>NeoForge 在 LivingEntity.completeUsingItem() 里、调用 ItemStack.finishUsingItem 后派发 Finish 事件；
 * Fabric 没有对应事件，这里在同一个位置捕获「正在吃完的物品」并在方法返回时通知模组。
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin {
    @Unique
    private ItemStack foodstats$finishingStack;

    @Inject(method = "completeUsingItem", at = @At("HEAD"))
    private void foodstats$resetFinishingStack(CallbackInfo ci) {
        this.foodstats$finishingStack = null;
    }

    @Inject(
        method = "completeUsingItem",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;finishUsingItem(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/LivingEntity;)Lnet/minecraft/world/item/ItemStack;",
            shift = At.Shift.BEFORE
        )
    )
    private void foodstats$captureFinishingStack(CallbackInfo ci) {
        LivingEntity self = (LivingEntity) (Object) this;
        this.foodstats$finishingStack = self.getUseItem().copy();
    }

    @Inject(method = "completeUsingItem", at = @At("RETURN"))
    private void foodstats$notifyItemFinished(CallbackInfo ci) {
        ItemStack stack = this.foodstats$finishingStack;
        this.foodstats$finishingStack = null;
        LivingEntity self = (LivingEntity) (Object) this;
        if (stack != null && !stack.isEmpty() && self instanceof Player player) {
            PlayerEvents.onItemUseFinish(player, stack);
        }
    }
}
