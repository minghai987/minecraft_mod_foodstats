package com.ming_hai.foodstats.events;

import com.ming_hai.foodstats.FoodStatsMod;
import com.ming_hai.foodstats.compat.TavernDrinkCompat;
import com.ming_hai.foodstats.config.Config;
import com.ming_hai.foodstats.capability.IPlayerStats;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.UUID;

@Mod.EventBusSubscriber(modid = FoodStatsMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public class PlayerEvents {
    private static final UUID HEALTH_UUID = UUID.fromString("a1b2c3d4-1234-5678-9012-abcdef123456");
    private static final UUID ARMOR_UUID = UUID.fromString("d4c3b2a1-4321-8765-2109-fedcba654321");
    private static final UUID ATTACK_UUID = UUID.fromString("12345678-abcd-efab-1234-567890abcdef");

    @SubscribeEvent
    public static void onPlayerTravel(PlayerEvent.PlayerChangedDimensionEvent event) {
        Player player = event.getEntity();
        if (!player.level().isClientSide) {
            player.getCapability(FoodStatsMod.PLAYER_STATS).ifPresent(stats -> {
                loadPlayerData(player);
                clearAllBonuses(player);
                applyPermanentBonus(player, stats.getHealthBonus(),
                        stats.getArmorBonus(), stats.getAttackBonus());
            });
        }
    }

    @SubscribeEvent
    public static void onDimensionChange(PlayerEvent.PlayerChangedDimensionEvent event) {
        Player player = event.getEntity();
        if (!player.level().isClientSide) {
            player.getCapability(FoodStatsMod.PLAYER_STATS).ifPresent(stats -> {
                FoodStatsMod.syncStats(player, stats);
            });
        }
    }

    private static void clearAllBonuses(Player player) {
        AttributeInstance healthAttr = player.getAttribute(Attributes.MAX_HEALTH);
        if (healthAttr != null) healthAttr.removeModifier(HEALTH_UUID);

        AttributeInstance armorAttr = player.getAttribute(Attributes.ARMOR);
        if (armorAttr != null) armorAttr.removeModifier(ARMOR_UUID);

        AttributeInstance attackAttr = player.getAttribute(Attributes.ATTACK_DAMAGE);
        if (attackAttr != null) attackAttr.removeModifier(ATTACK_UUID);
    }

    @SubscribeEvent
    public static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (!event.getEntity().level().isClientSide) {
            event.getEntity().getCapability(FoodStatsMod.PLAYER_STATS).ifPresent(stats -> {
                applyPermanentBonus(event.getEntity(), stats.getHealthBonus(), stats.getArmorBonus(), stats.getAttackBonus());
                FoodStatsMod.syncStats(event.getEntity(), stats);
            });
        }
    }

    @SubscribeEvent
    public static void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        Player player = event.getEntity();
        player.getCapability(FoodStatsMod.PLAYER_STATS).ifPresent(stats -> {
            applyPermanentBonus(player, stats.getHealthBonus(), stats.getArmorBonus(), stats.getAttackBonus());
            FoodStatsMod.syncStats(player, stats);
        });
        // 玩家登录时同步服务器配置到该玩家
        if (!player.level().isClientSide && player.getServer() != null) {
            FoodStatsMod.syncConfigToAll(player.getServer());
        }
    }

    @SubscribeEvent
    public static void onItemUseFinish(LivingEntityUseItemEvent.Finish event) {
        if (!(event.getEntity() instanceof Player player)) return;
        ItemStack itemStack = event.getItem();
        Item item = itemStack.getItem();

        // 普通食物，或酒馆 IHasContainer 瓶装酒（排除果汁桶）
        FoodProperties foodProperties = item.getFoodProperties();
        boolean tavernDrink = foodProperties == null && TavernDrinkCompat.isCountableDrink(item);
        if (foodProperties == null && !tavernDrink) {
            return;
        }

        ResourceLocation foodId = ForgeRegistries.ITEMS.getKey(item);
        if (foodId == null) return;

        // 检查黑名单 + 白名单（黑名单优先）
        if (!Config.isFoodAllowed(foodId.toString())) {
            return;
        }

        player.getCapability(FoodStatsMod.PLAYER_STATS).ifPresent(stats -> {
            if (!stats.getEatenFoods().contains(foodId)) {
                stats.getEatenFoods().add(foodId);

                // 新食物提示
                Component message = Component.literal("§a新食物已记录");
                player.displayClientMessage(message, true);

                // 酒馆酒无 FoodProperties，营养按 0（饱食度模式只记图鉴）
                int nutrition = foodProperties != null ? foodProperties.getNutrition() : 0;
                handleNewFoodBonus(player, stats, nutrition);
            }
            FoodStatsMod.syncStats(player, stats);
        });
    }

    // ============ 三种增益模式分派 ============

    /**
     * 根据当前增益模式处理"吃下一种新食物"。
     */
    private static void handleNewFoodBonus(Player player, IPlayerStats stats, int nutrition) {
        switch (Config.BONUS_MODE.get()) {
            case SATURATION_THRESHOLD -> {
                stats.addSaturation(nutrition);
                checkSaturationThresholdAndApplyBonus(player, stats);
            }
            case EACH_UNIQUE_FOOD -> tryApplyOneBonus(player, stats);
            case UNIQUE_FOOD_COUNT_THRESHOLD -> {
                stats.incrementUniqueFoodProgress();
                int perBonus = Config.UNIQUE_FOODS_PER_BONUS.get();
                while (stats.getUniqueFoodProgress() >= perBonus && tryApplyOneBonus(player, stats)) {
                    stats.setUniqueFoodProgress(stats.getUniqueFoodProgress() - perBonus);
                }
            }
        }
    }

    /**
     * 饱食度累计模式：累计饱食度达到阈值时触发，可连续多次触发。
     * while 循环 + 正确递增 saturationBuffCount（与其他模式隔离，避免切换模式后进度变负数）。
     * MAX_LOOPS 仅作为异常数据的安全护栏，正常情况下牛排营养8、阈值1会触发8次。
     */
    private static void checkSaturationThresholdAndApplyBonus(Player player, IPlayerStats stats) {
        int baseThreshold = Config.THRESHOLD.get();
        int thresholdIncrease = Config.THRESHOLD_INCREASE.get();
        int loopCount = 0;
        final int MAX_LOOPS = 100;

        while (loopCount < MAX_LOOPS) {
            loopCount++;
            int nextThreshold = baseThreshold + stats.getSaturationBuffCount() * thresholdIncrease;
            int currentSaturation = stats.getCurrentSaturation();

            if (currentSaturation < nextThreshold) {
                break;
            }

            if (!tryApplyOneBonus(player, stats)) {
                break;
            }
            // 饱食度累计模式下成功触发一次，记录消耗（与其他模式隔离，避免切换模式后进度变负数）
            stats.incrementSaturationBuffCount();
        }
    }

    /**
     * 应用一次加成（三种模式共用）。返回是否真的触发了加成。
     */
    private static boolean tryApplyOneBonus(Player player, IPlayerStats stats) {
        // 总触发次数上限
        int maxBuffCount = Config.MAX_BUFF_COUNT.get();
        if (maxBuffCount > 0 && stats.getBuffCount() >= maxBuffCount) {
            return false;
        }

        int healthMax = Config.HEALTH_MAX.get();
        int armorMax = Config.ARMOR_MAX.get();
        int attackMax = Config.ATTACK_MAX.get();

        boolean healthCanAdd = (healthMax <= 0) || (stats.getHealthBonus() < healthMax);
        boolean armorCanAdd = (armorMax <= 0) || (stats.getArmorBonus() < armorMax);
        boolean attackCanAdd = (attackMax <= 0) || (stats.getAttackBonus() < attackMax);

        // 三个属性都到上限则不再触发
        if (!healthCanAdd && !armorCanAdd && !attackCanAdd) {
            return false;
        }

        stats.setBuffCount(stats.getBuffCount() + 1);

        if (healthCanAdd) stats.setHealthBonus(stats.getHealthBonus() + 1);
        if (armorCanAdd) stats.setArmorBonus(stats.getArmorBonus() + 1);
        if (attackCanAdd) stats.setAttackBonus(stats.getAttackBonus() + 1);

        applyPermanentBonus(player, stats.getHealthBonus(), stats.getArmorBonus(), stats.getAttackBonus());

        Component buffMessage = Component.literal(Config.BUFF_MESSAGE.get());
        if (Config.SHOW_MESSAGE_ABOVE_HOTBAR.get()) {
            player.displayClientMessage(buffMessage, true);
        } else {
            player.sendSystemMessage(buffMessage);
        }

        return true;
    }

    // ============ 数据持久化 ============

    private static void loadPlayerData(Player player) {
        player.getCapability(FoodStatsMod.PLAYER_STATS).ifPresent(stats -> {
            CompoundTag persistentData = player.getPersistentData();
            CompoundTag playerData = persistentData.getCompound(Player.PERSISTED_NBT_TAG);

            if (playerData.contains("FoodStatsData")) {
                CompoundTag statsTag = playerData.getCompound("FoodStatsData");
                stats.loadNBT(statsTag);
                applyPermanentBonus(player, stats.getHealthBonus(),
                        stats.getArmorBonus(), stats.getAttackBonus());
            } else if (stats.getEatenFoods().isEmpty()) {
                FoodStatsMod.LOGGER.info("Initializing new player stats for {}", player.getScoreboardName());
                stats.reset();
            }
        });
    }

    @SubscribeEvent
    public static void onPlayerSave(PlayerEvent.SaveToFile event) {
        savePlayerData(event.getEntity());
    }

    @SubscribeEvent
    public static void onPlayerLoad(PlayerEvent.LoadFromFile event) {
        loadPlayerData(event.getEntity());
    }

    @SubscribeEvent
    public static void onPlayerFirstJoin(PlayerEvent.PlayerLoggedInEvent event) {
        Player player = event.getEntity();
        player.getCapability(FoodStatsMod.PLAYER_STATS).ifPresent(stats -> {
            CompoundTag persistentData = player.getPersistentData();
            CompoundTag modData = persistentData.getCompound(Player.PERSISTED_NBT_TAG);

            if (Config.START_WITH_GUIDE.get() && !modData.getBoolean("HasReceivedFoodGuide")) {
                ItemStack guide = new ItemStack(FoodStatsMod.FOOD_GUIDE.get());
                player.addItem(guide);
                modData.putBoolean("HasReceivedFoodGuide", true);
                persistentData.put(Player.PERSISTED_NBT_TAG, modData);
            }
        });
    }

    @SubscribeEvent
    public static void onPlayerClone(PlayerEvent.Clone event) {
        event.getOriginal().reviveCaps();
        event.getOriginal().getCapability(FoodStatsMod.PLAYER_STATS).ifPresent(oldStats -> {
            event.getEntity().getCapability(FoodStatsMod.PLAYER_STATS).ifPresent(newStats -> {
                newStats.copyFrom(oldStats);

                CompoundTag persistentData = event.getEntity().getPersistentData();
                CompoundTag playerData = persistentData.getCompound(Player.PERSISTED_NBT_TAG);

                CompoundTag statsTag = new CompoundTag();
                newStats.saveNBT(statsTag);
                playerData.put("FoodStatsData", statsTag);
                persistentData.put(Player.PERSISTED_NBT_TAG, playerData);

                applyPermanentBonus(event.getEntity(),
                        newStats.getHealthBonus(),
                        newStats.getArmorBonus(),
                        newStats.getAttackBonus());

                if (event.getEntity() instanceof ServerPlayer) {
                    FoodStatsMod.syncStats(event.getEntity(), newStats);
                }
            });
        });
        event.getOriginal().invalidateCaps();
    }

    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        savePlayerData(event.getEntity());
    }

    private static void savePlayerData(Player player) {
        player.getCapability(FoodStatsMod.PLAYER_STATS).ifPresent(stats -> {
            applyPermanentBonus(player, stats.getHealthBonus(),
                    stats.getArmorBonus(), stats.getAttackBonus());

            CompoundTag persistentData = player.getPersistentData();
            CompoundTag playerData = persistentData.getCompound(Player.PERSISTED_NBT_TAG);

            CompoundTag statsTag = new CompoundTag();
            stats.saveNBT(statsTag);
            playerData.put("FoodStatsData", statsTag);

            persistentData.put(Player.PERSISTED_NBT_TAG, playerData);
        });
    }

    public static void applyPermanentBonus(Player player, int healthBonus, int armorBonus, int attackBonus) {
        int healthMax = Config.HEALTH_MAX.get();
        int armorMax = Config.ARMOR_MAX.get();
        int attackMax = Config.ATTACK_MAX.get();

        // 血量加成
        AttributeInstance healthAttr = player.getAttribute(Attributes.MAX_HEALTH);
        if (healthAttr != null) {
            healthAttr.removeModifier(HEALTH_UUID);

            double baseHealth = Config.BASE_HEALTH.get();
            if (baseHealth != 20.0) {
                healthAttr.setBaseValue(baseHealth);
            }

            double actualHealthBonus = healthBonus;
            if (healthMax > 0) {
                actualHealthBonus = Math.min(healthBonus, healthMax);
            }

            if (actualHealthBonus > 0) {
                AttributeModifier healthModifier = new AttributeModifier(
                        HEALTH_UUID,
                        "foodstats_health_bonus",
                        Config.HEALTH_BONUS.get() * actualHealthBonus,
                        AttributeModifier.Operation.ADDITION
                );
                healthAttr.addPermanentModifier(healthModifier);
            }
        }

        // 护甲加成
        AttributeInstance armorAttr = player.getAttribute(Attributes.ARMOR);
        if (armorAttr != null) {
            armorAttr.removeModifier(ARMOR_UUID);

            double actualArmorBonus = armorBonus;
            if (armorMax > 0) {
                actualArmorBonus = Math.min(armorBonus, armorMax);
            }

            if (actualArmorBonus > 0) {
                AttributeModifier armorModifier = new AttributeModifier(
                        ARMOR_UUID,
                        "foodstats_armor_bonus",
                        Config.ARMOR_BONUS.get() * actualArmorBonus,
                        AttributeModifier.Operation.ADDITION
                );
                armorAttr.addPermanentModifier(armorModifier);
            }
        }

        // 攻击力加成
        AttributeInstance attackAttr = player.getAttribute(Attributes.ATTACK_DAMAGE);
        if (attackAttr != null) {
            attackAttr.removeModifier(ATTACK_UUID);

            double actualAttackBonus = attackBonus;
            if (attackMax > 0) {
                actualAttackBonus = Math.min(attackBonus, attackMax);
            }

            if (actualAttackBonus > 0) {
                AttributeModifier attackModifier = new AttributeModifier(
                        ATTACK_UUID,
                        "foodstats_attack_bonus",
                        Config.ATTACK_BONUS.get() * actualAttackBonus,
                        AttributeModifier.Operation.ADDITION
                );
                attackAttr.addPermanentModifier(attackModifier);
            }
        }
    }
}
