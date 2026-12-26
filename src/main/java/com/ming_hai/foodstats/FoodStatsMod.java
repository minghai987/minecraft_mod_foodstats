package com.ming_hai.foodstats;

import com.ming_hai.foodstats.capability.IPlayerStats;
import com.ming_hai.foodstats.capability.PlayerStats;
import com.ming_hai.foodstats.config.Config;
import com.ming_hai.foodstats.events.CommandEvents;
import com.ming_hai.foodstats.events.PlayerEvents;
import com.ming_hai.foodstats.items.FoodGuideItem;
import com.ming_hai.foodstats.network.ConfigSyncPacket;
import com.ming_hai.foodstats.network.PlayerStatsSyncPacket;
import com.mojang.serialization.Codec;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityWorldChangeEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Fabric 1.21.1 入口。
 *
 * <p>玩法逻辑与 NeoForge 1.21.1 版一致，只替换加载器相关实现：
 * NeoForge 的 DeferredRegister → Fabric 的 Registry.register；
 * NeoForge 的 AttachmentType → Fabric API 的 AttachmentRegistry；
 * NeoForge 的 payload 注册/发送 → Fabric API 的 PayloadTypeRegistry / ServerPlayNetworking。
 */
public class FoodStatsMod implements ModInitializer {
    public static final String MODID = "foodstats";
    public static final Logger LOGGER = LogManager.getLogger(MODID);

    public static final Item FOOD_GUIDE = Registry.register(
        BuiltInRegistries.ITEM,
        ResourceLocation.fromNamespaceAndPath(MODID, "food_guide"),
        new FoodGuideItem()
    );

    /** 玩家食物数据（持久化 + 死亡复制，与 NeoForge 的 PLAYER_STATS 附件一致）。 */
    public static final AttachmentType<PlayerStats> PLAYER_STATS = AttachmentRegistry.<PlayerStats>builder()
        .initializer(PlayerStats::new)
        .persistent(PlayerStats.CODEC)
        .copyOnDeath()
        .buildAndRegister(ResourceLocation.fromNamespaceAndPath(MODID, "player_stats"));

    /** 是否已发放过食物手册（持久化 + 死亡复制）。 */
    public static final AttachmentType<Boolean> HAS_RECEIVED_FOOD_GUIDE = AttachmentRegistry.<Boolean>builder()
        .initializer(() -> false)
        .persistent(Codec.BOOL)
        .copyOnDeath()
        .buildAndRegister(ResourceLocation.fromNamespaceAndPath(MODID, "has_received_food_guide"));

    @Override
    public void onInitialize() {
        Config.register();

        PayloadTypeRegistry.playS2C().register(PlayerStatsSyncPacket.TYPE, PlayerStatsSyncPacket.STREAM_CODEC);
        PayloadTypeRegistry.playS2C().register(ConfigSyncPacket.TYPE, ConfigSyncPacket.STREAM_CODEC);

        // 登录：应用永久加成、同步数据与配置、首次给予食物手册
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
            PlayerEvents.onPlayerLogin(handler.player));

        // 重生：重新应用永久加成
        ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) ->
            PlayerEvents.onPlayerRespawn(newPlayer));

        // 切换维度后重新同步数据与配置
        ServerEntityWorldChangeEvents.AFTER_PLAYER_CHANGE_WORLD.register((player, origin, destination) -> {
            IPlayerStats stats = getPlayerStats(player);
            if (stats != null) {
                syncStats(player, stats);
                syncConfig(player);
            }
        });

        // 右键方块食用（蛋糕、森罗物语：厨房的菜等）
        UseBlockCallback.EVENT.register((player, world, hand, hitResult) -> {
            if (!world.isClientSide()) {
                PlayerEvents.onRightClickBlock(player, world, hitResult.getBlockPos());
            }
            return InteractionResult.PASS;
        });

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
            CommandEvents.register(dispatcher));

        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.TOOLS_AND_UTILITIES)
            .register(entries -> entries.accept(FOOD_GUIDE));

        LOGGER.info("食物手册配方应该位于: data/foodstats/recipes/food_guide.json");
        LOGGER.info("物品注册ID: foodstats:food_guide");
    }

    public static void syncStats(Player player, IPlayerStats stats) {
        if (!player.level().isClientSide() && player instanceof ServerPlayer serverPlayer) {
            PlayerStatsSyncPacket.sendToPlayer(serverPlayer, stats);
            LOGGER.debug("已同步玩家数据到客户端");
        }
    }

    public static void syncConfig(Player player) {
        if (!player.level().isClientSide() && player instanceof ServerPlayer serverPlayer) {
            ConfigSyncPacket.sendToPlayer(serverPlayer);
            LOGGER.debug("已同步服务器配置到客户端");
        }
    }

    public static void syncConfigToAll(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            ConfigSyncPacket.sendToPlayer(player);
        }
        LOGGER.debug("已同步服务器配置到所有客户端");
    }

    public static IPlayerStats getPlayerStats(Player player) {
        return player.getAttachedOrCreate(PLAYER_STATS);
    }

    public static void runClientHook(String methodName, Class<?>[] parameterTypes, Object... args) {
        if (FabricLoader.getInstance().getEnvironmentType() != EnvType.CLIENT) {
            return;
        }
        try {
            Class<?> hooksClass = Class.forName("com.ming_hai.foodstats.client.ClientHooks");
            hooksClass.getMethod(methodName, parameterTypes).invoke(null, args);
        } catch (ReflectiveOperationException e) {
            LOGGER.error("执行客户端入口 {} 失败", methodName, e);
        }
    }
}
