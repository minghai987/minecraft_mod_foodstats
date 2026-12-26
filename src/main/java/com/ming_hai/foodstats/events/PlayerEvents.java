package com.ming_hai.foodstats.events;

import com.ming_hai.foodstats.FoodStatsMod;
import com.ming_hai.foodstats.capability.IPlayerStats;
import com.ming_hai.foodstats.compat.BlockFoodCompat;
import com.ming_hai.foodstats.compat.KaleidoscopeCookeryCompat;
import com.ming_hai.foodstats.compat.TavernDrinkCompat;
import com.ming_hai.foodstats.config.Config;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

public class PlayerEvents {
    private static final ResourceLocation HEALTH_MODIFIER_ID = ResourceLocation.fromNamespaceAndPath(FoodStatsMod.MODID, "health_bonus");
    private static final ResourceLocation ARMOR_MODIFIER_ID = ResourceLocation.fromNamespaceAndPath(FoodStatsMod.MODID, "armor_bonus");
    private static final ResourceLocation ATTACK_MODIFIER_ID = ResourceLocation.fromNamespaceAndPath(FoodStatsMod.MODID, "attack_bonus");

    @SubscribeEvent
    public void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (!event.getEntity().level().isClientSide()) {
            IPlayerStats stats = FoodStatsMod.getPlayerStats(event.getEntity());
            if (stats != null) {
                applyPermanentBonus(event.getEntity(), stats.getHealthBonus(), stats.getArmorBonus(), stats.getAttackBonus());
                FoodStatsMod.syncStats(event.getEntity(), stats);
            }
        }
    }

    @SubscribeEvent
    public void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        Player player = event.getEntity();
        IPlayerStats stats = FoodStatsMod.getPlayerStats(player);
        if (stats != null) {
            applyPermanentBonus(player, stats.getHealthBonus(), stats.getArmorBonus(), stats.getAttackBonus()); 
            FoodStatsMod.syncStats(player, stats);  // 新增同步
            FoodStatsMod.syncConfig(player);
            FoodStatsMod.LOGGER.debug("玩家数据已更新");
            
            // 首次加入给予食物手册
            if (Config.shouldStartWithGuide() && !player.getPersistentData().getBoolean("HasReceivedFoodGuide")) {
                ItemStack guide = new ItemStack(FoodStatsMod.FOOD_GUIDE.get());
                player.addItem(guide);
                player.getPersistentData().putBoolean("HasReceivedFoodGuide", true);
            }
        }
    }

    @SubscribeEvent
    public void onItemUseFinish(LivingEntityUseItemEvent.Finish event) {
        if (!(event.getEntity() instanceof Player player)) return;
        ItemStack itemStack = event.getItem();
        Item item = itemStack.getItem();

        // 普通食物，或酒馆 IHasContainer 瓶装酒（排除果汁桶）
        FoodProperties foodProperties = itemStack.getFoodProperties(player);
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

    @SubscribeEvent
    public void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        // 只在服务端处理
        if (event.getLevel().isClientSide()) return;

        Player player = event.getEntity();

        // 潜行且手上拿着东西时，原版会跳过方块交互、优先使用手上的物品，菜不会被咬，不该记账
        boolean holdingSomething = !player.getMainHandItem().isEmpty() || !player.getOffhandItem().isEmpty();
        if (player.isSecondaryUseActive() && holdingSomething) return;

        BlockState blockState = event.getLevel().getBlockState(event.getPos());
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

@SubscribeEvent
public void onPlayerClone(PlayerEvent.Clone event) {
    if (event.isWasDeath()) {
        // 手动复制食物手册标记
        CompoundTag oldPersistent = event.getOriginal().getPersistentData();
        CompoundTag newPersistent = event.getEntity().getPersistentData();
        if (oldPersistent.contains("HasReceivedFoodGuide")) {
            newPersistent.putBoolean("HasReceivedFoodGuide", 
                oldPersistent.getBoolean("HasReceivedFoodGuide"));
            FoodStatsMod.LOGGER.debug("已复制食物手册标记");
        }
        // 系统已自动通过 copyOnDeath 复制其他数据
        FoodStatsMod.LOGGER.debug("玩家死亡重生，数据已由系统自动复制");
    }
}

    /**
     * 累计饱食度（仅「饱食度累计」模式有效）。
     * 由「直接吃首次」和「方块吃首次」各自调用一次，实现两种吃法各累计一次。
     */
    private void accumulateSaturation(Player player, IPlayerStats stats, int nutrition) {
        if (Config.getBonusMode() == Config.BonusMode.SATURATION_THRESHOLD) {
            stats.addSaturation(nutrition);
            checkSaturationThresholdAndApplyBonus(player, stats);
        }
    }

    /**
     * 触发增益（仅「每种新食物」和「每N种新食物」模式有效）。
     * 由「图鉴首次」调用一次，保证同一种食物只触发一次增益（无论直接吃还是方块吃）。
     */
    private void triggerGuideBonus(Player player, IPlayerStats stats) {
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

    private void checkSaturationThresholdAndApplyBonus(Player player, IPlayerStats stats) {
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

    private boolean tryApplyOneBonus(Player player, IPlayerStats stats) {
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