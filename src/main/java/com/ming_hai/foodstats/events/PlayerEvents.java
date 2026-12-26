package com.ming_hai.foodstats.events;

import com.ming_hai.foodstats.FoodStatsMod;
import com.ming_hai.foodstats.capability.IPlayerStats;
import com.ming_hai.foodstats.compat.BlockFoodCompat;
import com.ming_hai.foodstats.compat.KaleidoscopeCookeryCompat;
import com.ming_hai.foodstats.compat.TavernDrinkCompat;
import com.ming_hai.foodstats.config.Config;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 玩家事件逻辑（Fabric 版）。
 *
 * <p>游戏内效果与 NeoForge 版逐行对应；只是加载器事件的接法不同：
 * 登录/重生/维度切换由 Fabric API 回调调用，物品食用完成由 Mixin 调用，方块食用由 UseBlockCallback 调用。
 */
public final class PlayerEvents {
    private static final ResourceLocation HEALTH_MODIFIER_ID = ResourceLocation.fromNamespaceAndPath(FoodStatsMod.MODID, "health_bonus");
    private static final ResourceLocation ARMOR_MODIFIER_ID = ResourceLocation.fromNamespaceAndPath(FoodStatsMod.MODID, "armor_bonus");
    private static final ResourceLocation ATTACK_MODIFIER_ID = ResourceLocation.fromNamespaceAndPath(FoodStatsMod.MODID, "attack_bonus");

    private PlayerEvents() {
    }

    public static void onPlayerRespawn(Player player) {
        if (!player.level().isClientSide()) {
            IPlayerStats stats = FoodStatsMod.getPlayerStats(player);
            if (stats != null) {
                applyPermanentBonus(player, stats.getHealthBonus(), stats.getArmorBonus(), stats.getAttackBonus());
                FoodStatsMod.syncStats(player, stats);
            }
        }
    }

    public static void onPlayerLogin(Player player) {
        IPlayerStats stats = FoodStatsMod.getPlayerStats(player);
        if (stats != null) {
            applyPermanentBonus(player, stats.getHealthBonus(), stats.getArmorBonus(), stats.getAttackBonus());
            FoodStatsMod.syncStats(player, stats);
            FoodStatsMod.syncConfig(player);
            FoodStatsMod.LOGGER.debug("玩家数据已更新");

            // 首次加入给予食物手册
            if (Config.shouldStartWithGuide()
                    && !Boolean.TRUE.equals(player.getAttachedOrCreate(FoodStatsMod.HAS_RECEIVED_FOOD_GUIDE))) {
                player.addItem(new ItemStack(FoodStatsMod.FOOD_GUIDE));
                player.setAttached(FoodStatsMod.HAS_RECEIVED_FOOD_GUIDE, true);
            }
        }
    }

    /**
     * 物品食用完成（由 LivingEntityMixin 在 completeUsingItem 里调用）。
     * 与 NeoForge 的 LivingEntityUseItemEvent.Finish 对应；只在服务端记账。
     */
    public static void onItemUseFinish(Player player, ItemStack itemStack) {
        if (player.level().isClientSide()) {
            return;
        }
        Item item = itemStack.getItem();

        // 普通食物，或酒馆 IHasContainer 瓶装酒（排除果汁桶）
        FoodProperties foodProperties = itemStack.get(DataComponents.FOOD);
        boolean tavernDrink = foodProperties == null && TavernDrinkCompat.isCountableDrink(item);
        if (foodProperties == null && !tavernDrink) {
            return;
        }

        ResourceLocation foodId = BuiltInRegistries.ITEM.getKey(item);
        if (foodId == null) return;

        if (!Config.isFoodAllowed(foodId.toString())) {
            return;
        }

        IPlayerStats stats = FoodStatsMod.getPlayerStats(player);
        if (stats != null) {
            // 图鉴去重：第一次吃（无论直接吃还是方块吃）才记录图鉴 + 触发增益
            boolean isNewForGuide = !stats.getEatenFoods().contains(foodId);
            // 直接吃累计去重：直接吃首次才累计饱食度
            boolean isFirstDirectEat = !stats.getDirectEatenFoods().contains(foodId);

            if (isNewForGuide) {
                stats.getEatenFoods().add(foodId);
                Component message = Component.translatable("foodstats.message.new_food_recorded");
                player.displayClientMessage(message, true);
                // 触发增益（每种新食物 / 每N种新食物）
                triggerGuideBonus(player, stats);
            }

            if (isFirstDirectEat) {
                stats.getDirectEatenFoods().add(foodId);
                // 酒馆酒无 FoodProperties，营养按 0
                int nutrition = foodProperties != null ? foodProperties.nutrition() : 0;
                // 累计饱食度（饱食度累计模式）
                accumulateSaturation(player, stats, nutrition);
            }

            if (isNewForGuide || isFirstDirectEat) {
                FoodStatsMod.syncStats(player, stats);
            }
            FoodStatsMod.LOGGER.debug("玩家数据已更新");
        }
    }

    /**
     * 右键方块食用（由 Fabric UseBlockCallback 调用）。
     * 与 NeoForge 的 PlayerInteractEvent.RightClickBlock 对应。
     */
    public static void onRightClickBlock(Player player, Level level, BlockPos pos) {
        // 只在服务端处理
        if (level.isClientSide()) return;

        // 潜行且手上拿着东西时，原版会跳过方块交互、优先使用手上的物品，菜不会被咬，不该记账
        boolean holdingSomething = !player.getMainHandItem().isEmpty() || !player.getOffhandItem().isEmpty();
        if (player.isSecondaryUseActive() && holdingSomething) return;

        BlockState blockState = level.getBlockState(pos);
        Block block = blockState.getBlock();

        // 用方块注册 ID 识别方块食物：原版蛋糕，以及森罗物语：厨房的菜（如东坡肉）
        ResourceLocation blockId = BuiltInRegistries.BLOCK.getKey(block);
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
                nutrition = blockFood.nutrition();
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

        IPlayerStats stats = FoodStatsMod.getPlayerStats(player);
        if (stats == null) return;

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
        accumulateSaturation(player, stats, nutrition);
        FoodStatsMod.syncStats(player, stats);
        FoodStatsMod.LOGGER.debug("方块食物已记录: {}, 营养值={}", blockId, nutrition);
    }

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

    private static void checkSaturationThresholdAndApplyBonus(Player player, IPlayerStats stats) {
        int baseThreshold = Config.getThreshold();
        int thresholdIncrease = Config.getThresholdIncrease();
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

    private static boolean tryApplyOneBonus(Player player, IPlayerStats stats) {
        int maxBuff = Config.getMaxBuffCount();
        if (maxBuff > 0 && stats.getBuffCount() >= maxBuff) {
            return false;
        }

        boolean healthCanAdd = Config.getHealthBonusValue() > 0 && (Config.getHealthMax() <= 0 || stats.getHealthBonus() < Config.getHealthMax());
        boolean armorCanAdd = Config.getArmorBonusValue() > 0 && (Config.getArmorMax() <= 0 || stats.getArmorBonus() < Config.getArmorMax());
        boolean attackCanAdd = Config.getAttackBonusValue() > 0 && (Config.getAttackMax() <= 0 || stats.getAttackBonus() < Config.getAttackMax());

        if (!healthCanAdd && !armorCanAdd && !attackCanAdd) {
            return false;
        }

        stats.setBuffCount(stats.getBuffCount() + 1);
        if (healthCanAdd) {
            stats.setHealthBonus(stats.getHealthBonus() + 1);
        }
        if (armorCanAdd) {
            stats.setArmorBonus(stats.getArmorBonus() + 1);
        }
        if (attackCanAdd) {
            stats.setAttackBonus(stats.getAttackBonus() + 1);
        }

        applyPermanentBonus(player, stats.getHealthBonus(), stats.getArmorBonus(), stats.getAttackBonus());
        String raw = Config.getBuffMessage();
        Component buffMessage = (raw == null || raw.isBlank())
                ? Component.translatable("foodstats.message.buff")
                : Component.literal(raw);
        if (Config.shouldShowMessageAboveHotbar()) {
            player.displayClientMessage(buffMessage, true);
        } else {
            player.sendSystemMessage(buffMessage);
        }
        return true;
    }

    public static void applyPermanentBonus(Player player, int healthBonus, int armorBonus, int attackBonus) {
        int healthMax = Config.getHealthMax();
        int armorMax = Config.getArmorMax();
        int attackMax = Config.getAttackMax();

        // 保存血量比例（避免绝对值失效）
        float oldMaxHealth = player.getMaxHealth();
        float healthRatio = (oldMaxHealth > 0) ? player.getHealth() / oldMaxHealth : 1.0f;
        // 血量加成
        AttributeInstance healthAttr = player.getAttribute(Attributes.MAX_HEALTH);
        if (healthAttr != null) {
            healthAttr.removeModifier(HEALTH_MODIFIER_ID);

            double baseHealth = Config.getBaseHealth();
            if (baseHealth != 20.0) {
                healthAttr.setBaseValue(baseHealth);
            }

            double actualHealthBonus = healthBonus;
            if (healthMax > 0) {
                actualHealthBonus = Math.min(healthBonus, healthMax);
            }

            if (actualHealthBonus > 0) {
                AttributeModifier healthModifier = new AttributeModifier(
                    HEALTH_MODIFIER_ID,
                    Config.getHealthBonusValue() * actualHealthBonus,
                    AttributeModifier.Operation.ADD_VALUE
                );
                healthAttr.addTransientModifier(healthModifier);
            }
        }

        // 护甲加成
        AttributeInstance armorAttr = player.getAttribute(Attributes.ARMOR);
        if (armorAttr != null) {
            armorAttr.removeModifier(ARMOR_MODIFIER_ID);

            double actualArmorBonus = armorBonus;
            if (armorMax > 0) {
                actualArmorBonus = Math.min(armorBonus, armorMax);
            }

            if (actualArmorBonus > 0) {
                AttributeModifier armorModifier = new AttributeModifier(
                    ARMOR_MODIFIER_ID,
                    Config.getArmorBonusValue() * actualArmorBonus,
                    AttributeModifier.Operation.ADD_VALUE
                );
                armorAttr.addTransientModifier(armorModifier);
            }
        }

        // 攻击力加成
        AttributeInstance attackAttr = player.getAttribute(Attributes.ATTACK_DAMAGE);
        if (attackAttr != null) {
            attackAttr.removeModifier(ATTACK_MODIFIER_ID);

            double actualAttackBonus = attackBonus;
            if (attackMax > 0) {
                actualAttackBonus = Math.min(attackBonus, attackMax);
            }

            if (actualAttackBonus > 0) {
                AttributeModifier attackModifier = new AttributeModifier(
                    ATTACK_MODIFIER_ID,
                    Config.getAttackBonusValue() * actualAttackBonus,
                    AttributeModifier.Operation.ADD_VALUE
                );
                attackAttr.addTransientModifier(attackModifier);
            }
        }

        // 按比例恢复血量
        float newMaxHealth = player.getMaxHealth();
        float newHealth = healthRatio * newMaxHealth;
        if (newHealth > newMaxHealth) newHealth = newMaxHealth;
        if (newHealth < 0) newHealth = 0;
        player.setHealth(newHealth);

        FoodStatsMod.LOGGER.debug("应用永久加成: 血量比例={}, 新血量={}/{}",
            healthRatio, newHealth, newMaxHealth);
    }
}
