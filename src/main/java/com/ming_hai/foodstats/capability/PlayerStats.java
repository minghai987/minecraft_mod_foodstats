package com.ming_hai.foodstats.capability;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import com.ming_hai.foodstats.config.Config;
import java.util.List;

public class PlayerStats implements IPlayerStats {
    private int totalSaturation;
    private int buffCount; // 总加成触发次数（三种模式共用，用于显示和上限检查）
    private int saturationBuffCount; // 饱食度模式独立触发次数（修复切换模式负数bug）
    private int uniqueFoodProgress; // 新食物进度计数（EACH_UNIQUE_FOOD / UNIQUE_FOOD_COUNT_THRESHOLD 模式）
    private int healthBonus = 0; // 血量加成次数
    private int armorBonus = 0; // 护甲加成次数
    private int attackBonus = 0; // 攻击加成次数
    private final Set<ResourceLocation> eatenFoods = new HashSet<>();
    // 直接吃 / 方块吃各自的累计去重集合，保证两种吃法各累计一次
    private final Set<ResourceLocation> directEatenFoods = new HashSet<>();
    private final Set<ResourceLocation> blockEatenFoods = new HashSet<>();

    @Override
    public int getCurrentSaturation() {
        int baseThreshold = Config.getThreshold();
        int thresholdIncrease = Config.getThresholdIncrease();

        // 关键修复：只用饱食度模式的触发次数计算已消耗饱食度
        int consumedSaturation = 0;
        for (int i = 0; i < saturationBuffCount; i++) {
            consumedSaturation += baseThreshold + i * thresholdIncrease;
        }

        return totalSaturation - consumedSaturation;
    }

    @Override
    public int getTotalSaturation() {
        return totalSaturation;
    }

    @Override
    public void addSaturation(int value) {
        totalSaturation = Math.max(0, totalSaturation + value);
    }

    @Override
    public Set<ResourceLocation> getEatenFoods() {
        return eatenFoods;
    }

    @Override
    public Set<ResourceLocation> getDirectEatenFoods() {
        return directEatenFoods;
    }

    @Override
    public Set<ResourceLocation> getBlockEatenFoods() {
        return blockEatenFoods;
    }

    @Override
    public int getBuffCount() {
        return buffCount;
    }

    // 新增：饱和计数
    @Override
    public int getSaturationBuffCount() {
        return saturationBuffCount;
    }

    @Override
    public void setSaturationBuffCount(int count) {
        saturationBuffCount = count;
    }

    @Override
    public void incrementSaturationBuffCount() {
        saturationBuffCount++;
    }

    // 新增：新食物进度
    @Override
    public int getUniqueFoodProgress() {
        return uniqueFoodProgress;
    }

    @Override
    public void setUniqueFoodProgress(int progress) {
        uniqueFoodProgress = progress;
    }

    @Override
    public void incrementUniqueFoodProgress() {
        uniqueFoodProgress++;
    }

    @Override
    public int getHealthBonus() {
        return healthBonus;
    }

    @Override
    public void setHealthBonus(int count) {
        healthBonus = count;
    }

    @Override
    public int getArmorBonus() {
        return armorBonus;
    }

    @Override
    public void setArmorBonus(int count) {
        armorBonus = count;
    }

    @Override
    public int getAttackBonus() {
        return attackBonus;
    }

    @Override
    public void setAttackBonus(int count) {
        attackBonus = count;
    }

    @Override
    public void incrementBuffCount() {
        buffCount++;
    }

    @Override
    public void setBuffCount(int count) {
        buffCount = count;
    }

    @Override
    public void saveNBT(CompoundTag tag) {
        tag.putInt("TotalSaturation", totalSaturation);
        tag.putInt("BuffCount", buffCount);
        tag.putInt("SaturationBuffCount", saturationBuffCount);
        tag.putInt("UniqueFoodProgress", uniqueFoodProgress);
        tag.putInt("HealthBonus", healthBonus);
        tag.putInt("ArmorBonus", armorBonus);
        tag.putInt("AttackBonus", attackBonus);
        ListTag foodsTag = new ListTag();
        for (ResourceLocation food : eatenFoods) {
            foodsTag.add(StringTag.valueOf(food.toString()));
        }
        tag.put("EatenFoods", foodsTag);

        ListTag directTag = new ListTag();
        for (ResourceLocation food : directEatenFoods) {
            directTag.add(StringTag.valueOf(food.toString()));
        }
        tag.put("DirectEatenFoods", directTag);

        ListTag blockTag = new ListTag();
        for (ResourceLocation food : blockEatenFoods) {
            blockTag.add(StringTag.valueOf(food.toString()));
        }
        tag.put("BlockEatenFoods", blockTag);
    }

    @Override
    public void loadNBT(CompoundTag tag) {
        totalSaturation = tag.getInt("TotalSaturation");
        buffCount = tag.getInt("BuffCount");
        // 向后兼容：旧存档没有这两个字段时，饱和计数取 buffCount（旧版所有加成都是饱食度模式触发的）
        saturationBuffCount = tag.contains("SaturationBuffCount") ? tag.getInt("SaturationBuffCount") : buffCount;
        uniqueFoodProgress = tag.contains("UniqueFoodProgress") ? tag.getInt("UniqueFoodProgress") : 0;
        healthBonus = tag.getInt("HealthBonus");
        armorBonus = tag.getInt("ArmorBonus");
        attackBonus = tag.getInt("AttackBonus");

        eatenFoods.clear();
        List<? extends String> blacklist = Config.FOOD_BLACKLIST.get();
        ListTag foodsTag = tag.getList("EatenFoods", Tag.TAG_STRING);
        for (int i = 0; i < foodsTag.size(); i++) {
            String foodStr = foodsTag.getString(i);
            if (!blacklist.contains(foodStr)) {
                eatenFoods.add(new ResourceLocation(foodStr));
            }
        }

        directEatenFoods.clear();
        if (tag.contains("DirectEatenFoods")) {
            ListTag directTag = tag.getList("DirectEatenFoods", Tag.TAG_STRING);
            for (int i = 0; i < directTag.size(); i++) {
                String foodStr = directTag.getString(i);
                if (!blacklist.contains(foodStr)) {
                    directEatenFoods.add(new ResourceLocation(foodStr));
                }
            }
        }

        blockEatenFoods.clear();
        if (tag.contains("BlockEatenFoods")) {
            ListTag blockTag = tag.getList("BlockEatenFoods", Tag.TAG_STRING);
            for (int i = 0; i < blockTag.size(); i++) {
                String foodStr = blockTag.getString(i);
                if (!blacklist.contains(foodStr)) {
                    blockEatenFoods.add(new ResourceLocation(foodStr));
                }
            }
        }
    }

    @Override
    public void reset() {
        totalSaturation = 0;
        buffCount = 0;
        saturationBuffCount = 0;
        healthBonus = 0;
        armorBonus = 0;
        attackBonus = 0;
        uniqueFoodProgress = 0;
        eatenFoods.clear();
        directEatenFoods.clear();
        blockEatenFoods.clear();
    }

    @Override
    public void copyFrom(IPlayerStats other) {
        this.totalSaturation = other.getTotalSaturation();
        this.buffCount = other.getBuffCount();
        this.saturationBuffCount = other.getSaturationBuffCount();
        this.uniqueFoodProgress = other.getUniqueFoodProgress();
        this.healthBonus = other.getHealthBonus();
        this.armorBonus = other.getArmorBonus();
        this.attackBonus = other.getAttackBonus();
        this.eatenFoods.clear();
        this.eatenFoods.addAll(other.getEatenFoods());
        this.directEatenFoods.clear();
        this.directEatenFoods.addAll(other.getDirectEatenFoods());
        this.blockEatenFoods.clear();
        this.blockEatenFoods.addAll(other.getBlockEatenFoods());
    }

    public int getUniqueFoodCount() {
        return eatenFoods.size();
    }
}
