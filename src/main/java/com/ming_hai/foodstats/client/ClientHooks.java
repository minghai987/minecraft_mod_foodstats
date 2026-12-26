package com.ming_hai.foodstats.client;

import com.ming_hai.foodstats.FoodStatsMod;
import com.ming_hai.foodstats.client.screens.FoodStatsConfigScreen;
import com.ming_hai.foodstats.client.screens.RemoteServerConfigBlockedScreen;
import com.ming_hai.foodstats.config.Config;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.client.ConfigScreenHandler;
import net.minecraftforge.fml.ModLoadingContext;

/**
 * 客户端专用钩子。只在客户端被加载，服务端不会触碰这个类。
 */
public final class ClientHooks {

    private ClientHooks() {
    }

    /**
     * 把「食物增强配置」挂到模组列表的配置按钮上。
     * Cloth Config 未安装时，点进去会退到提示屏，不会崩。
     */
    public static void registerConfigScreen() {
        ModLoadingContext.get().registerExtensionPoint(
            ConfigScreenHandler.ConfigScreenFactory.class,
            () -> new ConfigScreenHandler.ConfigScreenFactory((minecraft, parent) -> createConfigScreen(parent))
        );
    }

    public static Screen createConfigScreen(Screen parent) {
        if (isConnectedToRemoteServer()) {
            return new RemoteServerConfigBlockedScreen(parent);
        }
        Config.clearSyncedValues();
        try {
            return FoodStatsConfigScreen.create(parent);
        } catch (Throwable t) {
            FoodStatsMod.LOGGER.error("打开食物增强配置界面失败，可能未安装 Cloth Config", t);
            return new RemoteServerConfigBlockedScreen(parent,
                Component.translatable("foodstats.error.cloth_missing.title"),
                Component.translatable("foodstats.error.cloth_missing.body"));
        }
    }

    private static boolean isConnectedToRemoteServer() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.level != null && minecraft.getSingleplayerServer() == null;
    }
}
