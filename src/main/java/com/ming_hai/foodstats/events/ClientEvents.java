package com.ming_hai.foodstats.events;

import com.ming_hai.foodstats.FoodStatsMod;
import com.ming_hai.foodstats.capability.IPlayerStats;
import com.ming_hai.foodstats.compat.BlockFoodCompat;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.event.entity.player.ItemTooltipEvent;
import com.ming_hai.foodstats.compat.TavernDrinkCompat;
import net.minecraft.world.food.FoodProperties;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;
// 添加导入
import java.util.List;
import com.ming_hai.foodstats.config.Config; // 添加正确的Config导入

@Mod.EventBusSubscriber(modid = FoodStatsMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public class ClientEvents {
    
    @OnlyIn(Dist.CLIENT)
    @SubscribeEvent
    public static void onItemTooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        Item item = stack.getItem();
        
        // 普通食物、可计数酒馆酒，或方块食物（如蛋糕，它本身没有食物属性）才显示食用状态
        FoodProperties foodProperties = item.getFoodProperties();
        boolean recordable = foodProperties != null
                || TavernDrinkCompat.isCountableDrink(item)
                || isBlockFoodItem(item);
        if (!recordable) return;
        if (event.getEntity() == null || !event.getEntity().level().isClientSide) return;

        // 确保玩家实体存在
        if (event.getEntity() == null) return;
        
        ResourceLocation foodId = ForgeRegistries.ITEMS.getKey(item);
        if (foodId == null) return;

        // 检查黑名单/白名单（使用同步感知的判断，服务器配置实时生效）
        if (!Config.isFoodAllowed(foodId.toString())) {
            event.getToolTip().add(Component.translatable(Config.isWhitelistEnabled()
                    ? "foodstats.tooltip.not_in_whitelist"
                    : "foodstats.tooltip.in_blacklist").withStyle(ChatFormatting.DARK_GRAY));
            return; // 跳过其他提示
        }
        
        if (event.getEntity().level().isClientSide) {
            event.getEntity().getCapability(FoodStatsMod.PLAYER_STATS).ifPresent(stats -> {
                boolean isEaten = stats.getEatenFoods().contains(foodId);

                // 添加自定义提示
                if (isEaten) {
                    event.getToolTip().add(Component.translatable("foodstats.tooltip.eaten").withStyle(ChatFormatting.GREEN));
                } else {
                    event.getToolTip().add(
                        Component.translatable("foodstats.tooltip.not_eaten")
                            .withStyle(ChatFormatting.BLUE)
                    );
                }
            });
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
        ResourceLocation blockId = ForgeRegistries.BLOCKS.getKey(blockItem.getBlock());
        return blockId != null && BlockFoodCompat.find(blockId) != null;
    }

    @OnlyIn(Dist.CLIENT)
    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        // 断开服务器后清除同步快照，回退到本地配置
        Config.clearSyncedValues();
    }
}