// 森罗物语：厨房 方块食物兼容（反射读取 FoodBiteRegistry，不强制依赖）
package com.ming_hai.foodstats.compat;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.food.FoodProperties;

import java.lang.reflect.Method;
import java.util.Map;

/**
 * 兼容「森罗物语：厨房」(Kaleidoscope Cookery) 的方块食物（如东坡肉）。
 *
 * 原理：该模组的 FoodBiteRegistry 维护了一张 FOOD_DATA_MAP
 * （Map&lt;ResourceLocation, FoodData&gt;），key 为方块/物品的注册 ID，
 * FoodData.blockFood() 返回「方块形态食用」的营养属性（东坡肉 = 7 点饥饿值）。
 *
 * 全程反射调用，未安装该模组时不影响任何逻辑。
 */
public final class KaleidoscopeCookeryCompat {
    private static final String REGISTRY_CLASS =
            "com.github.ysbbbbbb.kaleidoscopecookery.init.registry.FoodBiteRegistry";
    private static final String FOOD_DATA_CLASS =
            "com.github.ysbbbbbb.kaleidoscopecookery.init.registry.FoodBiteRegistry$FoodData";

    private static final Object LOCK = new Object();
    private static boolean resolved;
    private static Map<?, ?> foodDataMap;
    private static Method blockFoodMethod;

    private KaleidoscopeCookeryCompat() {
    }

    @SuppressWarnings("unchecked")
    private static void resolve() {
        if (resolved) {
            return;
        }
        synchronized (LOCK) {
            if (resolved) {
                return;
            }
            resolved = true;
            try {
                Class<?> registryClass = Class.forName(REGISTRY_CLASS);
                Object map = registryClass.getField("FOOD_DATA_MAP").get(null);
                if (map instanceof Map<?, ?> m) {
                    foodDataMap = m;
                }

                Class<?> foodDataClass = Class.forName(FOOD_DATA_CLASS);
                blockFoodMethod = foodDataClass.getMethod("blockFood");
            } catch (Throwable t) {
                // 森罗厨房未安装：保持为 null，所有判定返回「非方块食物」
                foodDataMap = null;
                blockFoodMethod = null;
            }
        }
    }

    /**
     * 判断给定方块注册 ID 是否为该模组的「方块食物」。
     */
    public static boolean isBlockFood(ResourceLocation blockId) {
        return getBlockFoodNutrition(blockId) >= 0;
    }

    /**
     * 返回方块食物「方块形态食用」的营养值（饥饿值）。
     * 若不是方块食物或读取失败，返回 -1。
     */
    public static int getBlockFoodNutrition(ResourceLocation blockId) {
        FoodProperties blockFood = getBlockFood(blockId);
        return blockFood == null ? -1 : blockFood.getNutrition();
    }

    /**
     * 返回方块食物「方块形态食用」的完整食物属性（营养值、饱和度、是否随时可吃）。
     * 若不是方块食物或读取失败，返回 null。
     */
    public static FoodProperties getBlockFood(ResourceLocation blockId) {
        if (blockId == null) {
            return null;
        }
        resolve();
        if (foodDataMap == null || blockFoodMethod == null) {
            return null;
        }

        Object foodData = foodDataMap.get(blockId);
        if (foodData == null) {
            return null;
        }

        try {
            Object food = blockFoodMethod.invoke(foodData);
            if (food instanceof FoodProperties fp) {
                return fp;
            }
        } catch (Throwable ignored) {
            // 反射失败，视为非方块食物
        }
        return null;
    }
}
