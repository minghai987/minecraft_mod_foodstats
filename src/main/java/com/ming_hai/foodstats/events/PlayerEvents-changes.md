# PlayerEvents.java 移植改动说明（1.20.1 Forge）

以下改动只针对「增益触发逻辑」，其余事件（登录/重生/克隆/维度切换）保持不变。

---

## 改动 1：`onItemUseFinish` 方法（替换整个方法）

原方法只做「饱食度累计」，改为：先检查白名单/黑名单 → 记录食物 → 按模式分派。

```java
@SubscribeEvent
public static void onItemUseFinish(LivingEntityUseItemEvent.Finish event) {
    if (!(event.getEntity() instanceof Player player)) return;
    ItemStack itemStack = event.getItem();
    Item item = itemStack.getItem();

    // 不再直接 return，先拿食物ID
    ResourceLocation foodId = ForgeRegistries.ITEMS.getKey(item);
    if (foodId == null) return;

    // 统一检查黑名单 + 白名单
    if (!Config.isFoodAllowed(foodId.toString())) {
        return; // 被排除的食物不记录
    }

    // 酒馆兼容：无 FoodProperties 的食物（如酒类 nutrition=0）也可记录
    boolean isFood = item.getFoodProperties() != null;
    if (!isFood) return; // 1.20.1 暂不做酒馆兼容，保持原有判断

    player.getCapability(FoodStatsMod.PLAYER_STATS).ifPresent(stats -> {
        if (!stats.getEatenFoods().contains(foodId)) {
            int nutrition = item.getFoodProperties().getNutrition();
            stats.addSaturation(nutrition);
            stats.getEatenFoods().add(foodId);

            // 新食物提示
            Component message = Component.literal("§a新食物已记录");
            player.displayClientMessage(message, true);

            // 按模式分派（替代原来的 CHECK_THRESHOLD.accept）
            handleNewFoodBonus(player, stats, nutrition);
        }
        FoodStatsMod.syncStats(player, stats);
    });
}
```

---

## 改动 2：新增「模式分派」方法（替换旧的 checkThresholdAndApplyBonus）

```java
// 按当前增益模式分派
private static void handleNewFoodBonus(Player player, IPlayerStats stats, int nutrition) {
    Config.BonusMode mode = Config.BONUS_MODE.get();
    switch (mode) {
        case SATURATION_THRESHOLD -> checkSaturationThresholdAndApplyBonus(player, stats);
        case EACH_UNIQUE_FOOD -> tryApplyOneBonus(player, stats); // 每种新食物触发一次
        case UNIQUE_FOOD_COUNT_THRESHOLD -> {
            stats.incrementUniqueFoodProgress();
            int perBonus = Config.UNIQUE_FOODS_PER_BONUS.get();
            while (stats.getUniqueFoodProgress() >= perBonus) {
                stats.setUniqueFoodProgress(stats.getUniqueFoodProgress() - perBonus);
                if (!tryApplyOneBonus(player, stats)) break;
            }
        }
    }
}
```

---

## 改动 3：新增「单次增益」方法（三种模式共用）

```java
// 应用一次加成，返回是否成功（达到上限时返回 false）
private static boolean tryApplyOneBonus(Player player, IPlayerStats stats) {
    // 检查总上限
    int maxBuffCount = Config.MAX_BUFF_COUNT.get();
    if (maxBuffCount > 0 && stats.getBuffCount() >= maxBuffCount) {
        return false;
    }

    // 检查各属性上限
    int healthMax = Config.HEALTH_MAX.get();
    int armorMax = Config.ARMOR_MAX.get();
    int attackMax = Config.ATTACK_MAX.get();
    boolean healthCanAdd = (healthMax <= 0) || (stats.getHealthBonus() < healthMax);
    boolean armorCanAdd = (armorMax <= 0) || (stats.getArmorBonus() < armorMax);
    boolean attackCanAdd = (attackMax <= 0) || (stats.getAttackBonus() < attackMax);

    // 三个属性都到上限，无法再加
    if (!healthCanAdd && !armorCanAdd && !attackCanAdd) {
        return false;
    }

    // 触发：总计数 +1
    stats.setBuffCount(stats.getBuffCount() + 1);

    if (healthCanAdd) stats.setHealthBonus(stats.getHealthBonus() + 1);
    if (armorCanAdd) stats.setArmorBonus(stats.getArmorBonus() + 1);
    if (attackCanAdd) stats.setAttackBonus(stats.getAttackBonus() + 1);

    // 应用属性 + 显示消息
    applyPermanentBonus(player, stats.getHealthBonus(), stats.getArmorBonus(), stats.getAttackBonus());

    Component buffMessage = Component.literal(Config.BUFF_MESSAGE.get());
    if (Config.SHOW_MESSAGE_ABOVE_HOTBAR.get()) {
        player.displayClientMessage(buffMessage, true);
    } else {
        player.sendSystemMessage(buffMessage);
    }
    return true;
}
```

---

## 改动 4：新增「饱食度累计模式」方法（替换旧的 checkThresholdAndApplyBonus 主体）

```java
private static void checkSaturationThresholdAndApplyBonus(Player player, IPlayerStats stats) {
    int baseThreshold = Config.THRESHOLD.get();
    int thresholdIncrease = Config.THRESHOLD_INCREASE.get();

    int loopCount = 0;
    final int MAX_LOOPS = 100;

    while (loopCount < MAX_LOOPS) {
        loopCount++;
        // 关键修复：阈值用 saturationBuffCount 计算，不受其他模式污染
        int nextThreshold = baseThreshold + stats.getSaturationBuffCount() * thresholdIncrease;
        int currentSaturation = stats.getCurrentSaturation();

        if (currentSaturation < nextThreshold) {
            break;
        }

        if (!tryApplyOneBonus(player, stats)) {
            break;
        }
        // 饱食度模式下触发成功，递增饱和计数
        stats.incrementSaturationBuffCount();
    }
}
```

---

## 需要删除的旧代码

1. 删除字段：`private static final BiConsumer<Player, IPlayerStats> CHECK_THRESHOLD = ...;`
2. 删除方法：`private static void checkThresholdAndApplyBonus(...)`（整个旧方法）
3. 删除对应的 import：`java.util.function.BiConsumer`（如果不再使用）

---

## 逻辑对照表（新旧对比）

| 旧逻辑 | 新逻辑 |
|--------|--------|
| `CHECK_THRESHOLD.accept(player, stats)` | `handleNewFoodBonus(player, stats, nutrition)` |
| `checkThresholdAndApplyBonus` 一把抓 | 拆成 4 个方法：分派 + 单次 + 饱和 + 计数 |
| `buffCount` 既管上限又算饱食度 | `buffCount` 管上限，`saturationBuffCount` 管饱食度 |
