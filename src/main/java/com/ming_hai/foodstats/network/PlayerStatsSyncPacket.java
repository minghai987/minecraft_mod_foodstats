package com.ming_hai.foodstats.network;

import com.ming_hai.foodstats.FoodStatsMod;
import com.ming_hai.foodstats.capability.IPlayerStats;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/**
 * 玩家数据同步（S2C）。包内容仍是 NBT，与 NeoForge 版一致。
 */
public record PlayerStatsSyncPacket(CompoundTag data) implements CustomPacketPayload {
    public static final Type<PlayerStatsSyncPacket> TYPE = new Type<>(
        ResourceLocation.fromNamespaceAndPath(FoodStatsMod.MODID, "player_stats_sync")
    );

    public static final StreamCodec<FriendlyByteBuf, PlayerStatsSyncPacket> STREAM_CODEC =
        StreamCodec.of(
            (buf, packet) -> buf.writeNbt(packet.data()),
            buf -> new PlayerStatsSyncPacket(buf.readNbt())
        );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void sendToPlayer(ServerPlayer player, IPlayerStats stats) {
        // 客户端未安装本模组时不发送自定义包
        if (!ServerPlayNetworking.canSend(player, TYPE)) {
            return;
        }
        CompoundTag tag = new CompoundTag();
        stats.saveNBT(tag);
        ServerPlayNetworking.send(player, new PlayerStatsSyncPacket(tag));
    }
}
