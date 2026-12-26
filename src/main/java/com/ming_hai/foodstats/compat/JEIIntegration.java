package com.ming_hai.foodstats.compat;

import com.ming_hai.foodstats.FoodStatsMod;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/**
 * JEI 配方查看的统一入口（Fabric 版）。
 * 与 NeoForge 版逻辑一致，只把 ModList 换成 FabricLoader。
 */
public class JEIIntegration {

    public static boolean isJeiLoaded() {
        return FabricLoader.getInstance().isModLoaded("jei");
    }

    public static boolean showRecipes(ItemStack stack) {
        if (!isJeiLoaded()) {
            showMessage(Component.translatable("foodstats.jei.not_installed"));
            return false;
        }

        if (stack.isEmpty()) {
            showMessage(Component.translatable("foodstats.jei.empty_item"));
            return false;
        }

        if (tryJeiApi(stack)) {
            return true;
        }

        return tryJeiCommand(stack);
    }

    private static boolean tryJeiApi(ItemStack stack) {
        try {
            Class<?> wrapperClass = Class.forName("com.ming_hai.foodstats.compat.jei.JEIApiWrapper");
            var showMethod = wrapperClass.getMethod("showRecipes", ItemStack.class);
            boolean result = (boolean) showMethod.invoke(null, stack);
            if (result) {
                return true;
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            FoodStatsMod.LOGGER.debug("JEI API 调用不可用，尝试备用方案", e);
        }
        return false;
    }

    private static boolean tryJeiCommand(ItemStack stack) {
        try {
            var player = Minecraft.getInstance().player;
            if (player != null) {
                String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
                player.connection.sendCommand("jei showRecipes " + itemId);
                FoodStatsMod.LOGGER.debug("已发送JEI命令");
                return true;
            }
        } catch (Exception e) {
            FoodStatsMod.LOGGER.debug("JEI命令失败", e);
        }
        return false;
    }

    private static void showMessage(Component message) {
        var player = Minecraft.getInstance().player;
        if (player != null) {
            player.displayClientMessage(message, false);
        }
    }

    public static void logJeiInfo() {
        if (isJeiLoaded()) {
            FabricLoader.getInstance().getModContainer("jei").ifPresent(container ->
                FoodStatsMod.LOGGER.info("检测到 JEI 版本: {}",
                    container.getMetadata().getVersion().getFriendlyString()));
        }
    }
}
