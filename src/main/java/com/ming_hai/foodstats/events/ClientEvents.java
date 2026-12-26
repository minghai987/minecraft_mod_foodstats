package com.ming_hai.foodstats.events;

import com.ming_hai.foodstats.FoodStatsMod;
import com.ming_hai.foodstats.capability.IPlayerStats;
import com.ming_hai.foodstats.compat.BlockFoodCompat;
import com.ming_hai.foodstats.compat.TavernDrinkCompat;
import com.ming_hai.foodstats.config.Config;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.List;

/**
 * 客户端事件逻辑（Fabric 版）：物品提示 + 断开连接时清除同步配置。
 */
public final class ClientEvents {
    private ClientEvents() {
    }

    public static void onItemTooltip(ItemStack stack, Item.TooltipContext tooltipContext, TooltipFlag tooltipFlag, List<Component> lines) {
        Item item = stack.getItem();
        Player player = Minecraft.getInstance().player;

        // 普通食物、可计数酒馆酒，或方块食物（如蛋糕，它本身没有食物属性）才显示食用状态
        FoodProperties foodProperties = stack.get(DataComponents.FOOD);
        boolean recordable = foodProperties != null
                || TavernDrinkCompat.isCountableDrink(item)
                || isBlockFoodItem(item);
        if (!recordable) return;
        if (player == null || !player.level().isClientSide()) return;

        ResourceLocation foodId = BuiltInRegistries.ITEM.getKey(item);
        if (foodId == null) return;

        if (!Config.isFoodAllowed(foodId.toString())) {
            Component message = Component.translatable(Config.isWhitelistEnabled()
                    ? "foodstats.tooltip.not_in_whitelist"
                    : "foodstats.tooltip.in_blacklist");
            lines.add(message.copy().withStyle(ChatFormatting.DARK_GRAY));
            return;
        }

        IPlayerStats stats = FoodStatsMod.getPlayerStats(player);
        if (stats != null) {
            boolean isEaten = stats.getEatenFoods().contains(foodId);
            if (isEaten) {
                lines.add(Component.translatable("foodstats.tooltip.eaten").withStyle(ChatFormatting.GREEN));
            } else {
                lines.add(Component.translatable("foodstats.tooltip.not_eaten").withStyle(ChatFormatting.BLUE));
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

    public static void onClientLogout() {
        // 断开服务器后清除同步快照，回退到本地配置
        Config.clearSyncedValues();
    }
}
