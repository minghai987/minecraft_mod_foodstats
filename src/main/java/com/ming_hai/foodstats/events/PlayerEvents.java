package com.ming_hai.foodstats.events;

import com.ming_hai.foodstats.FoodStatsMod;
import com.ming_hai.foodstats.compat.BlockFoodCompat;
import com.ming_hai.foodstats.compat.KaleidoscopeCookeryCompat;
import com.ming_hai.foodstats.compat.TavernDrinkCompat;
import com.ming_hai.foodstats.config.Config;
import com.ming_hai.foodstats.capability.IPlayerStats;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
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
            // 图鉴去重：第一次吃（无论直接吃还是方块吃）才记录图鉴 + 触发增益
            boolean isNewForGuide = !stats.getEatenFoods().contains(foodId);
            // 直接吃累计去重：直接吃首次才累计饱食度
            boolean isFirstDirectEat = !stats.getDirectEatenFoods().contains(foodId);

            if (isNewForGuide) {
                stats.getEatenFoods().add(foodId);

                // 新食物提示
                Component message = Component.translatable("foodstats.message.new_food_recorded");
                player.displayClientMessage(message, true);

                // 每种新食物 / 每N种新食物 模式在这里触发
                triggerGuideBonus(player, stats);
            }

            if (isFirstDirectEat) {
                stats.getDirectEatenFoods().add(foodId);

                // 酒馆酒无 FoodProperties，营养按 0
                int nutrition = foodProperties != null ? foodProperties.getNutrition() : 0;
                // 饱食度累计模式在这里累计
                accumulateSaturation(player, stats, nutrition);
            }

            if (isNewForGuide || isFirstDirectEat) {
                FoodStatsMod.syncStats(player, stats);
            }
        });
    }

    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        Player player = event.getEntity();

        // 只在服务端处理
        if (player.level().isClientSide) return;

        // 潜行且手上拿着东西时，原版会跳过方块交互、优先使用手上的物品，菜不会被咬，不该记账
        // 1.20.1 用 isShiftKeyDown，等价于新版的 isSecondaryUseActive
        boolean holdingSomething = !player.getMainHandItem().isEmpty() || !player.getOffhandItem().isEmpty();
        if (player.isShiftKeyDown() && holdingSomething) return;

        BlockState blockState = player.level().getBlockState(event.getPos());
        Block block = blockState.getBlock();

        // 用方块注册 ID 识别方块食物：原版蛋糕，以及森罗物语：厨房的菜（如东坡肉）
        ResourceLocation blockId = ForgeRegistries.BLOCKS.getKey(block);
        if (blockId == null) return;

        // 先查内置表与配置项，再查森罗物语：厨房的反射表（东坡肉 = 7）
        int nutrition = -1;
        boolean alwaysEat = false;
        boolean hasQuality = false;

        BlockFoodCompat.Entry builtIn = BlockFoodCompat.find(blockId);
        if (builtIn != null) {
            nutrition = builtIn.nutrition();
            alwaysEat = builtIn.alwaysEat();
        } else {
            FoodProperties blockFood = KaleidoscopeCookeryCompat.getBlockFood(blockId);
            if (blockFood != null) {
                nutrition = blockFood.getNutrition();
                alwaysEat = blockFood.canAlwaysEat();
                hasQuality = true;  // 该模组的菜带品质档位
            }
        }

        if (nutrition < 0) return;  // 不是方块食物

        // 极品菜实际吃到的比基础值多、生疏菜更少，按方块状态上的品质档位折算
        if (hasQuality) {
            nutrition = BlockFoodCompat.applyQuality(blockState, nutrition);
        }

        // 与方块自身的前置条件保持一致：饱食度满时咬不动，就不该记账
        if (!player.canEat(alwaysEat)) return;

        if (!Config.isFoodAllowed(blockId.toString())) return;

        final int eatenNutrition = nutrition;
        player.getCapability(FoodStatsMod.PLAYER_STATS).ifPresent(stats -> {
            // 方块吃累计去重：方块形态首次吃才累计
            if (stats.getBlockEatenFoods().contains(blockId)) {
                return;
            }
            stats.getBlockEatenFoods().add(blockId);

            // 图鉴：如果还没记录过（直接吃也没吃过），记入图鉴 + 触发增益
            if (!stats.getEatenFoods().contains(blockId)) {
                stats.getEatenFoods().add(blockId);
                player.displayClientMessage(Component.translatable("foodstats.message.new_food_recorded"), true);
                triggerGuideBonus(player, stats);
            }

            // 累计饱食度（用方块形态的真实营养值）
            accumulateSaturation(player, stats, eatenNutrition);
            FoodStatsMod.syncStats(player, stats);
            FoodStatsMod.LOGGER.debug("方块食物已记录: {}, 营养值={}", blockId, eatenNutrition);
        });
    }

    // ============ 三种增益模式分派 ============

    /**
     * 累计饱食度（仅「饱食度累计」模式有效）。
     * 由「直接吃首次」和「方块吃首次」各自调用一次，实现两种吃法各累计一次。
     */
    private static void accumulateSaturation(Player player, IPlayerStats stats, int nutrition) {
        if (Config.getBonusMode() == Config.BonusMode.SATURATION_THRESHOLD) {
            stats.addSaturation(nutrition);
            checkSaturationThresholdAndApplyBonus(player, stats);
        }
    }

    /**
     * 触发增益（仅「每种新食物」和「每N种新食物」模式有效）。
     * 由「图鉴首次」调用一次，保证同一种食物只触发一次增益（无论直接吃还是方块吃）。
     */
    private static void triggerGuideBonus(Player player, IPlayerStats stats) {
        switch (Config.getBonusMode()) {
            case EACH_UNIQUE_FOOD -> tryApplyOneBonus(player, stats);
            case UNIQUE_FOOD_COUNT_THRESHOLD -> {
                stats.incrementUniqueFoodProgress();
                int requiredFoods = Config.getUniqueFoodsPerBonus();
                while (stats.getUniqueFoodProgress() >= requiredFoods && tryApplyOneBonus(player, stats)) {
                    stats.setUniqueFoodProgress(stats.getUniqueFoodProgress() - requiredFoods);
                }
            }
            default -> {
                // SATURATION_THRESHOLD 模式不在这里触发，由 accumulateSaturation 处理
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

        String raw = Config.getBuffMessage();
        Component buffMessage = (raw == null || raw.isBlank())
                ? Component.translatable("foodstats.message.buff")
                : Component.literal(raw);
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
