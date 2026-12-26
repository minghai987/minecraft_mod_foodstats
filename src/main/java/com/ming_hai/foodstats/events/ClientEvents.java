package com.ming_hai.foodstats.events;

import com.ming_hai.foodstats.FoodStatsMod;
import com.ming_hai.foodstats.capability.IPlayerStats;
import com.ming_hai.foodstats.compat.BlockFoodCompat;
import com.ming_hai.foodstats.compat.TavernDrinkCompat;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.food.FoodProperties;
import com.ming_hai.foodstats.config.Config;

// 修复：使用新的事件总线注册方式
@EventBusSubscriber(modid = FoodStatsMod.MODID, value = Dist.CLIENT)
public class ClientEvents {
    
    @SubscribeEvent
    public static void onItemTooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        Item item = stack.getItem();
        
        // 普通食物、可计数酒馆酒，或方块食物（如蛋糕，它本身没有食物属性）才显示食用状态
        FoodProperties foodProperties = stack.getFoodProperties(event.getEntity());
        boolean recordable = foodProperties != null
                || TavernDrinkCompat.isCountableDrink(item)
                || isBlockFoodItem(item);
        if (!recordable) return;
        if (event.getEntity() == null || !event.getEntity().level().isClientSide()) return;
        
        ResourceLocation foodId = BuiltInRegistries.ITEM.getKey(item);
        if (foodId == null) return;

        if (!Config.isFoodAllowed(foodId.toString())) {
            Component message = Component.translatable(Config.isWhitelistEnabled()
                    ? "foodstats.tooltip.not_in_whitelist"
                    : "foodstats.tooltip.in_blacklist");
            event.getToolTip().add(message.copy().withStyle(ChatFormatting.DARK_GRAY));
            return;
        }
        
        if (event.getEntity().level().isClientSide()) {
            IPlayerStats stats = FoodStatsMod.getPlayerStats(event.getEntity());
            if (stats != null) {
                boolean isEaten = stats.getEatenFoods().contains(foodId);
                if (isEaten) {
                    event.getToolTip().add(Component.translatable("foodstats.tooltip.eaten").withStyle(ChatFormatting.GREEN));
                } else {
                    event.getToolTip().add(
                        Component.translatable("foodstats.tooltip.not_eaten")
                            .withStyle(ChatFormatting.BLUE)
                    );
                }
            }
        }
    }

    /**
     * 物品是不是方块食物（如蛋糕）：这类食物只能右键方块食用，物品本身没有食物属性。
     * 方块 id 与物品 id 同名，所以图鉴与黑白名单都按物品 id 判定。
     */
    private static boolean isBlockFoodItem(Item item) {
        if (!(item instanceof BlockItem blockItem)) {
            return false;
        }
        ResourceLocation blockId = BuiltInRegistries.BLOCK.getKey(blockItem.getBlock());
        return blockId != null && BlockFoodCompat.find(blockId) != null;
    }

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        // 断开服务器后清除同步快照，回退到本地配置
        Config.clearSyncedValues();
    }
}
