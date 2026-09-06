package com.ming_hai.foodstats;

import com.ming_hai.foodstats.config.Config;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import java.util.function.Supplier;

public class ConfigSyncPacket {
    private final CompoundTag nbt;

    public ConfigSyncPacket(CompoundTag nbt) {
        this.nbt = nbt;
    }

    public ConfigSyncPacket(FriendlyByteBuf buf) {
        this.nbt = buf.readNbt();
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeNbt(nbt);
    }

    public static ConfigSyncPacket decode(FriendlyByteBuf buf) {
        return new ConfigSyncPacket(buf);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> {
                Config.applySyncTag(this.nbt);
            });
        });
        ctx.get().setPacketHandled(true);
    }
}
