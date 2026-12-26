package com.ming_hai.foodstats.capability;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import java.util.Set;

public interface IPlayerStats {
    int getTotalSaturation();
    void addSaturation(int value);
    Set<ResourceLocation> getEatenFoods();
    Set<ResourceLocation> getDirectEatenFoods();
    Set<ResourceLocation> getBlockEatenFoods();
     int getCurrentSaturation();
     
    
    // 新增 Buff 计数方法
    int getBuffCount();
    void incrementBuffCount();
    void setBuffCount(int count);

    // 饱食度累计模式下触发的加成次数（用于计算饱食度进度，与其他模式隔离）
    int getSaturationBuffCount();
    void setSaturationBuffCount(int count);
    void incrementSaturationBuffCount();

     // 新增三个独立的上限计数器
    int getHealthBonus();
    void setHealthBonus(int count);
    
    int getArmorBonus();
    void setArmorBonus(int count);
    
    int getAttackBonus();
    void setAttackBonus(int count);

    int getUniqueFoodProgress();
    void setUniqueFoodProgress(int count);
    void incrementUniqueFoodProgress();

    void saveNBT(CompoundTag tag);
    void loadNBT(CompoundTag tag);
    void reset();
    void copyFrom(IPlayerStats other);
    
}