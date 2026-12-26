package com.ming_hai.foodstats.events;

import com.ming_hai.foodstats.FoodStatsMod;
import net.minecraft.core.component.DataComponents;
import com.ming_hai.foodstats.capability.IPlayerStats;
import net.minecraft.core.component.DataComponents;
import com.ming_hai.foodstats.compat.TavernDrinkCompat;
import net.minecraft.core.component.DataComponents;
import com.ming_hai.foodstats.config.Config;
import net.minecraft.core.component.DataComponents;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.core.component.DataComponents;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.core.component.DataComponents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.component.DataComponents;
import net.minecraft.commands.Commands;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.player.Player;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.Item;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.component.DataComponents;

import java.util.List;
import net.minecraft.core.component.DataComponents;
import java.util.Optional;
import net.minecraft.core.component.DataComponents;

/**
 * /foodstats 指令（Fabric 版）。命令树、权限、提示文本与 NeoForge 版一致。
 */
public final class CommandEvents {
    private CommandEvents() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
            Commands.literal("foodstats")
                .then(Commands.literal("info")
                    .executes(ctx -> showPlayerInfo(ctx.getSource())))
                .then(Commands.literal("reset")
                    .requires(source -> source.hasPermission(2))
                    .executes(ctx -> resetPlayerStats(ctx.getSource())))
                .then(Commands.literal("mode")
                    .requires(source -> source.hasPermission(2))
                    .executes(ctx -> showBonusMode(ctx.getSource()))
                    .then(Commands.literal("saturation")
                        .executes(ctx -> setBonusMode(ctx.getSource(), Config.BonusMode.SATURATION_THRESHOLD)))
                    .then(Commands.literal("unique")
                        .executes(ctx -> setBonusMode(ctx.getSource(), Config.BonusMode.EACH_UNIQUE_FOOD)))
                    .then(Commands.literal("count")
                        .executes(ctx -> setBonusMode(ctx.getSource(), Config.BonusMode.UNIQUE_FOOD_COUNT_THRESHOLD)))
                    .then(Commands.literal("饱食度")
                        .executes(ctx -> setBonusMode(ctx.getSource(), Config.BonusMode.SATURATION_THRESHOLD)))
                    .then(Commands.literal("每种")
                        .executes(ctx -> setBonusMode(ctx.getSource(), Config.BonusMode.EACH_UNIQUE_FOOD)))
                    .then(Commands.literal("累计")
                        .executes(ctx -> setBonusMode(ctx.getSource(), Config.BonusMode.UNIQUE_FOOD_COUNT_THRESHOLD))))
                .then(Commands.literal("whitelist")
                    .requires(source -> source.hasPermission(2))
                    .then(Commands.literal("addheld")
                        .executes(ctx -> addHeldFood(ctx.getSource(), true)))
                    .then(Commands.literal("removeheld")
                        .executes(ctx -> removeHeldFood(ctx.getSource(), true)))
                    .then(Commands.literal("clear")
                        .executes(ctx -> clearList(ctx.getSource(), true)))
                    .then(Commands.literal("list")
                        .executes(ctx -> listFoods(ctx.getSource(), true))))
                .then(Commands.literal("blacklist")
                    .requires(source -> source.hasPermission(2))
                    .then(Commands.literal("addheld")
                        .executes(ctx -> addHeldFood(ctx.getSource(), false)))
                    .then(Commands.literal("removeheld")
                        .executes(ctx -> removeHeldFood(ctx.getSource(), false)))
                    .then(Commands.literal("clear")
                        .executes(ctx -> clearList(ctx.getSource(), false)))
                    .then(Commands.literal("list")
                        .executes(ctx -> listFoods(ctx.getSource(), false))))
                .then(Commands.literal("reload")
                    .requires(source -> source.hasPermission(2))
                    .executes(ctx -> {
                        Config.refreshCaches();
                        FoodStatsMod.syncConfigToAll(ctx.getSource().getServer());
                        ctx.getSource().sendSuccess(() -> Component.translatable(
                            "foodstats.command.reload.done",
                            Config.FOOD_WHITELIST.get().size(),
                            Config.FOOD_BLACKLIST.get().size()), false);
                        return 1;
                    }))
        );
    }

    private static int showPlayerInfo(CommandSourceStack source) throws CommandSyntaxException {
        Player player = source.getPlayerOrException();
        IPlayerStats stats = FoodStatsMod.getPlayerStats(player);
        if (stats == null) {
            source.sendFailure(Component.translatable("foodstats.command.error.no_data"));
            return 0;
        }

        source.sendSuccess(() -> buildPlayerInfo(stats), false);
        return 1;
    }

    private static int resetPlayerStats(CommandSourceStack source) throws CommandSyntaxException {
        Player player = source.getPlayerOrException();
        IPlayerStats stats = FoodStatsMod.getPlayerStats(player);
        if (stats == null) {
            source.sendFailure(Component.translatable("foodstats.command.error.no_data"));
            return 0;
        }

        stats.reset();
        PlayerEvents.applyPermanentBonus(player, 0, 0, 0);
        FoodStatsMod.syncStats(player, stats);
        source.sendSuccess(() -> Component.translatable("foodstats.command.reset.done"), false);
        return 1;
    }

    private static Component buildPlayerInfo(IPlayerStats stats) {
        return Component.translatable("foodstats.command.info.header")
            .append(Component.translatable("foodstats.command.info.bonus_mode", Config.getBonusMode().getDisplayName()))
            .append(Component.translatable("foodstats.command.info.eaten_foods", stats.getEatenFoods().size()))
            .append(Component.translatable("foodstats.command.info.buff_count", stats.getBuffCount()))
            .append(Component.translatable("foodstats.command.info.bonus_header"))
            .append(formatBonusLine(Component.translatable("foodstats.command.bonus.health"), Config.getHealthBonusValue(), stats.getHealthBonus(), Config.getHealthMax()))
            .append(formatBonusLine(Component.translatable("foodstats.command.bonus.armor"), Config.getArmorBonusValue(), stats.getArmorBonus(), Config.getArmorMax()))
            .append(formatBonusLine(Component.translatable("foodstats.command.bonus.attack"), Config.getAttackBonusValue(), stats.getAttackBonus(), Config.getAttackMax()))
            .append(getModeProgressLine(stats));
    }

    private static Component formatBonusLine(Component name, double valuePerBonus, int bonusCount, int maxCount) {
        int effectiveCount = maxCount > 0 ? Math.min(bonusCount, maxCount) : bonusCount;
        String countText = maxCount > 0 ? bonusCount + "/" + maxCount : String.valueOf(bonusCount);
        return Component.translatable("foodstats.command.info.bonus_line",
            name,
            String.format("%.1f", valuePerBonus * effectiveCount),
            countText);
    }

    private static Component getModeProgressLine(IPlayerStats stats) {
        if (Config.getBonusMode() == Config.BonusMode.SATURATION_THRESHOLD) {
            int nextThreshold = Config.getThreshold() + stats.getSaturationBuffCount() * Config.getThresholdIncrease();
            return Component.translatable("foodstats.command.info.saturation", stats.getCurrentSaturation(), nextThreshold);
        }
        if (Config.getBonusMode() == Config.BonusMode.UNIQUE_FOOD_COUNT_THRESHOLD) {
            return Component.translatable("foodstats.command.info.unique_progress", stats.getUniqueFoodProgress(), Config.getUniqueFoodsPerBonus());
        }
        return Component.translatable("foodstats.command.info.unique_mode");
    }

    private static int showBonusMode(CommandSourceStack source) {
        source.sendSuccess(() -> Component.translatable("foodstats.command.mode.current", Config.getBonusMode().getDisplayName())
            .append(Component.translatable("foodstats.command.mode.usage"))
            .append(Component.translatable("foodstats.command.mode.aliases")), false);
        return 1;
    }

    private static int setBonusMode(CommandSourceStack source, Config.BonusMode mode) {
        Config.setBonusMode(mode);
        FoodStatsMod.syncConfigToAll(source.getServer());
        source.sendSuccess(() -> Component.translatable("foodstats.command.mode.switched", mode.getDisplayName()), true);
        return 1;
    }

    private static int addHeldFood(CommandSourceStack source, boolean whitelist) throws CommandSyntaxException {
        String foodId = getHeldFoodId(source.getPlayerOrException(), source);
        if (foodId == null) {
            return 0;
        }
        if (whitelist) {
            Config.addFoodToWhitelist(foodId);
        } else {
            Config.addFoodToBlacklist(foodId);
        }
        FoodStatsMod.syncConfigToAll(source.getServer());
        source.sendSuccess(() -> Component.translatable("foodstats.command.list.added",
            getFoodDisplayName(foodId), getListName(whitelist)), false);
        return 1;
    }

    private static int removeHeldFood(CommandSourceStack source, boolean whitelist) throws CommandSyntaxException {
        String foodId = getHeldFoodId(source.getPlayerOrException(), source);
        if (foodId == null) {
            return 0;
        }
        if (whitelist) {
            Config.removeFoodFromWhitelist(foodId);
        } else {
            Config.removeFoodFromBlacklist(foodId);
        }
        FoodStatsMod.syncConfigToAll(source.getServer());
        source.sendSuccess(() -> Component.translatable("foodstats.command.list.removed",
            getFoodDisplayName(foodId), getListName(whitelist)), false);
        return 1;
    }

    private static int clearList(CommandSourceStack source, boolean whitelist) {
        if (whitelist) {
            Config.clearWhitelist();
        } else {
            Config.clearBlacklist();
        }
        FoodStatsMod.syncConfigToAll(source.getServer());
        source.sendSuccess(() -> Component.translatable("foodstats.command.list.cleared", getListName(whitelist)), false);
        return 1;
    }

    private static int listFoods(CommandSourceStack source, boolean whitelist) {
        List<? extends String> foods = whitelist ? Config.FOOD_WHITELIST.get() : Config.FOOD_BLACKLIST.get();
        if (foods.isEmpty()) {
            source.sendSuccess(() -> Component.translatable("foodstats.command.list.empty", getListName(whitelist)), false);
            return 1;
        }
        MutableComponent names = Component.empty();
        for (int i = 0; i < foods.size(); i++) {
            if (i > 0) {
                names.append(Component.translatable("foodstats.command.list.separator"));
            }
            names.append(Component.literal(getFoodDisplayName(foods.get(i))));
        }
        source.sendSuccess(() -> Component.translatable("foodstats.command.list.contents", getListName(whitelist), names), false);
        return 1;
    }

    private static String getHeldFoodId(Player player, CommandSourceStack source) {
        ItemStack stack = player.getMainHandItem();
        // 允许主手普通食物或可计数酒馆酒加入名单
        boolean recordable = !stack.isEmpty() && (
            stack.get(DataComponents.FOOD) != null || TavernDrinkCompat.isCountableDrink(stack.getItem())
        );
        if (!recordable) {
            source.sendFailure(Component.translatable("foodstats.command.error.hold_food"));
            return null;
        }
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id == null) {
            source.sendFailure(Component.translatable("foodstats.command.error.unknown_item"));
            return null;
        }
        return id.toString();
    }

    private static String getFoodDisplayName(String foodId) {
        ResourceLocation id = ResourceLocation.tryParse(foodId);
        if (id == null) {
            return foodId;
        }
        Optional<Item> item = BuiltInRegistries.ITEM.getOptional(id);
        return item.map(value -> new ItemStack(value).getHoverName().getString()).orElse(foodId);
    }

    private static Component getListName(boolean whitelist) {
        return Component.translatable(whitelist ? "foodstats.command.list.whitelist" : "foodstats.command.list.blacklist");
    }
}
