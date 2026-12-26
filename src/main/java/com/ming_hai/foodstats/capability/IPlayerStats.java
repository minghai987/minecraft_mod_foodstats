package com.ming_hai.foodstats.capability;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import java.util.Set;

public interface IPlayerStats {
    int getTotalSaturation();
    void addSaturation(int value);
    Set<ResourceLocation> getEatenFoods();
    int getCurrentSaturation();

    // 方块食物：直接吃与方块吃各累计一次，互不影响（图鉴共用 eatenFoods）
    Set<ResourceLocation> getDirectEatenFoods();
    Set<ResourceLocation> getBlockEatenFoods();

    // Buff 计数方法
    int getBuffCount();
    void incrementBuffCount();
    void setBuffCount(int count);

    // 新增：新食物进度（用于 EACH_UNIQUE_FOOD / UNIQUE_FOOD_COUNT_THRESHOLD 模式）
    int getUniqueFoodProgress();
    void setUniqueFoodProgress(int progress);
    void incrementUniqueFoodProgress();

    // 新增：饱食度模式独立触发计数（修复切换模式后进度变负数）
    int getSaturationBuffCount();
    void setSaturationBuffCount(int count);
    void incrementSaturationBuffCount();

    // 三个独立的上限计数器
    int getHealthBonus();
    void setHealthBonus(int count);

    int getArmorBonus();
    void setArmorBonus(int count);

    int getAttackBonus();
    void setAttackBonus(int count);

    void saveNBT(CompoundTag tag);
    void loadNBT(CompoundTag tag);
    void reset();
    void copyFrom(IPlayerStats other);
}
