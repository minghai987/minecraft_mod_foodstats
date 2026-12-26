// 原版与通用「方块食物」识别表：这类食物只能右键方块食用，原版里只有蛋糕
package com.ming_hai.foodstats.compat;

import com.ming_hai.foodstats.config.Config;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * 方块食物识别表。
 *
 * <p>目前内置：minecraft:cake —— 每片 2 点饥饿值、0.1 饱和度，共 7 片，吃完后方块消失。
 *
 * <p>森罗物语：厨房的方块食物不在这里，由 {@link KaleidoscopeCookeryCompat} 反射提供。
 * 整合包里的其它方块食物由配置项 custom_block_foods 声明，格式为「方块ID=每次咬口的饥饿值」。
 * 方块 id 与物品 id 同名，所以图鉴与黑白名单都不用额外处理。
 */
public final class BlockFoodCompat {

    /**
     * 一次食用所提供的属性。
     *
     * @param nutrition 每次咬口的饥饿值
     * @param alwaysEat 饱食度满时是否仍可继续吃
     */
    public record Entry(int nutrition, boolean alwaysEat) {
    }

    private static final Map<ResourceLocation, Entry> BUILT_IN = new LinkedHashMap<>();

    /**
     * 森罗物语：厨房的品质系数，下标与它的 Quality 枚举一致。
     * 0 极佳 1.2、1 优秀 0.9、2 普通 0.6、3 生疏 0.3；4 表示无品质，不缩放。
     */
    private static final double[] QUALITY_RATIOS = {1.2D, 0.9D, 0.6D, 0.3D};

    static {
        // 原版蛋糕：每次 2 点饥饿值，饱食度满时咬不动
        BUILT_IN.put(new ResourceLocation("minecraft", "cake"), new Entry(2, false));
    }

    private BlockFoodCompat() {
    }

    /**
     * 查这个方块是否为方块食物：先查内置表，再查配置项 custom_block_foods。
     * 都不是时返回 null。
     */
    public static Entry find(ResourceLocation blockId) {
        if (blockId == null) {
            return null;
        }
        Entry builtIn = BUILT_IN.get(blockId);
        if (builtIn != null) {
            return builtIn;
        }
        int customNutrition = Config.getCustomBlockFoodNutrition(blockId.toString());
        return customNutrition < 0 ? null : new Entry(customNutrition, false);
    }

    /**
     * 供图鉴使用：这些方块 id 要被列进「未食用」清单。
     * 之所以要单独补，是因为它们没有对应的可食用物品，扫物品表扫不到。
     */
    public static Set<ResourceLocation> guideIds() {
        Set<ResourceLocation> ids = new LinkedHashSet<>(BUILT_IN.keySet());
        for (String customId : Config.getCustomBlockFoodIds()) {
            ResourceLocation parsed = parseId(customId);
            if (parsed != null) {
                ids.add(parsed);
            }
        }
        return ids;
    }

    /**
     * 按方块状态上的品质档位折算营养值：极佳 1.2 倍、优秀 0.9、普通 0.6、生疏 0.3，
     * 四舍五入；没有 quality 属性或档位是无品质时，原样返回。
     * 目前只用于森罗物语：厨房的菜，因为只有它的方块带这个属性。
     */
    public static int applyQuality(BlockState state, int baseNutrition) {
        for (Property<?> property : state.getProperties()) {
            if (!(property instanceof IntegerProperty integerProperty)
                    || !"quality".equals(property.getName())) {
                continue;
            }
            int quality = state.getValue(integerProperty);
            // 4 是「无品质」，超出系数表范围，原样返回
            if (quality < 0 || quality >= QUALITY_RATIOS.length) {
                return baseNutrition;
            }
            return (int) Math.round(baseNutrition * QUALITY_RATIOS[quality]);
        }
        return baseNutrition;
    }

    /**
     * 1.20.1 没有 ResourceLocation.tryParse，非法 id 会在构造时抛异常。
     */
    private static ResourceLocation parseId(String rawId) {
        if (rawId == null || rawId.isBlank()) {
            return null;
        }
        try {
            return new ResourceLocation(rawId);
        } catch (Exception ignored) {
            return null;
        }
    }
}
