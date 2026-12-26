package com.ming_hai.foodstats.client;

import com.ming_hai.foodstats.client.selftest.ClientSelfTest;
import com.ming_hai.foodstats.config.Config;
import com.ming_hai.foodstats.events.ClientEvents;
import com.ming_hai.foodstats.network.ConfigSyncPacket;
import com.ming_hai.foodstats.network.PlayerStatsSyncPacket;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

/**
 * 客户端入口：注册 S2C 接收器、物品提示、断开连接处理。
 */
public class ClientInit implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(PlayerStatsSyncPacket.TYPE, (packet, context) ->
            context.client().execute(() -> ClientDataHandler.handleStatsSync(packet.data())));
        ClientPlayNetworking.registerGlobalReceiver(ConfigSyncPacket.TYPE, (packet, context) ->
            context.client().execute(() -> Config.applySyncTag(packet.data())));
        ItemTooltipCallback.EVENT.register(ClientEvents::onItemTooltip);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> ClientEvents.onClientLogout());
        ClientHooks.logJeiInfo();
        // 开发用客户端自测（只在 JVM 带 -Dfoodstats.selftest 时生效，平时只是一个空转的 tick 回调）
        ClientTickEvents.END_CLIENT_TICK.register(client -> ClientSelfTest.onClientTick());
    }
}
