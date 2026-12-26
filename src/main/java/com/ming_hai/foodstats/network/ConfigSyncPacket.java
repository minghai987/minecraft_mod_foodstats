package com.ming_hai.foodstats.network;

import com.ming_hai.foodstats.FoodStatsMod;
import com.ming_hai.foodstats.config.Config;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/**
 * 服务器配置同步（S2C）。包内容仍是 NBT，与 NeoForge 版一致。
 */
public record ConfigSyncPacket(CompoundTag data) implements CustomPacketPayload {
    public static final Type<ConfigSyncPacket> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath(FoodStatsMod.MODID, "config_sync")
    );

    public static final StreamCodec<FriendlyByteBuf, ConfigSyncPacket> STREAM_CODEC =
        StreamCodec.of(
            (buf, packet) -> buf.writeNbt(packet.data()),
            buf -> new ConfigSyncPacket(buf.readNbt())
        );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void sendToPlayer(ServerPlayer player) {
        // 客户端未安装本模组时不发送自定义包
        if (!ServerPlayNetworking.canSend(player, TYPE)) {
            return;
        }
        ServerPlayNetworking.send(player, new ConfigSyncPacket(Config.createSyncTag()));
    }
}
