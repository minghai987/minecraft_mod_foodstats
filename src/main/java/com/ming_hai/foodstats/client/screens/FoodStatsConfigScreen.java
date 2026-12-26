package com.ming_hai.foodstats.client.screens;

import com.ming_hai.foodstats.config.Config;
import me.shedaniel.clothconfig2.api.ConfigBuilder;
import me.shedaniel.clothconfig2.api.ConfigCategory;
import me.shedaniel.clothconfig2.api.ConfigEntryBuilder;
import me.shedaniel.clothconfig2.api.AbstractConfigListEntry;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.core.component.DataComponents;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

public class FoodStatsConfigScreen {
    private static final Component NO_SELECTION = Component.translatable("config.foodstats.list.select_food");
    private final Map<String, String> displayToId = new HashMap<>();
    private final Map<String, String> idToDisplay = new HashMap<>();
    private Screen parent;
    private List<String> pendingWhitelist;
    private List<String> pendingBlacklist;
    private List<String> originalWhitelist;
    private List<String> originalBlacklist;

    public static Screen create(Screen parent) {
        return new FoodStatsConfigScreen().build(parent);
    }

    private Screen build(Screen parent) {
        this.parent = parent;
        initPendingLists();
        buildFoodNameMaps();

        ConfigBuilder builder = ConfigBuilder.create()
            .setParentScreen(parent)
            .setTitle(Component.translatable("config.foodstats.title"))
            .setSavingRunnable(this::savePendingLists)
            .setAfterInitConsumer(FoodStatsConfigScreen::hideTopSearchBox);
        ConfigEntryBuilder entries = builder.entryBuilder();

        addBasicEntries(builder.getOrCreateCategory(Component.translatable("config.foodstats.category.basic")), entries);
        addListEntries(builder.getOrCreateCategory(Component.translatable("config.foodstats.category.list")), entries);
        addBonusEntries(builder.getOrCreateCategory(Component.translatable("config.foodstats.category.bonus")), entries);
        addMessageEntries(builder.getOrCreateCategory(Component.translatable("config.foodstats.category.message")), entries);

        return builder.build();
    }

    private void addBasicEntries(ConfigCategory category, ConfigEntryBuilder entries) {
        category.addEntry(entries.startBooleanToggle(Component.translatable("config.foodstats.option.start_with_guide"), Config.START_WITH_GUIDE.get())
            .setDefaultValue(true)
            .setSaveConsumer(Config.START_WITH_GUIDE::set)
            .build());
        category.addEntry(entries.startEnumSelector(Component.translatable("config.foodstats.option.bonus_mode"), Config.BonusMode.class, Config.getBonusMode())
            .setDefaultValue(Config.BonusMode.SATURATION_THRESHOLD)
            .setEnumNameProvider(value -> ((Config.BonusMode) value).getDisplayName())
            .setTooltip(Component.translatable("config.foodstats.option.bonus_mode.tooltip"))
            .setSaveConsumer(Config.BONUS_MODE::set)
            .build());
        category.addEntry(entries.startIntField(Component.translatable("config.foodstats.option.threshold"), Config.THRESHOLD.get())
            .setDefaultValue(20)
            .setMin(1)
            .setMax(1000)
            .setTooltip(Component.translatable("config.foodstats.option.threshold.tooltip"))
            .setSaveConsumer(Config.THRESHOLD::set)
            .build());
        category.addEntry(entries.startIntField(Component.translatable("config.foodstats.option.threshold_increase"), Config.THRESHOLD_INCREASE.get())
            .setDefaultValue(0)
            .setMin(0)
            .setMax(1000)
            .setTooltip(Component.translatable("config.foodstats.option.threshold_increase.tooltip"))
            .setSaveConsumer(Config.THRESHOLD_INCREASE::set)
            .build());
        category.addEntry(entries.startIntField(Component.translatable("config.foodstats.option.unique_foods_per_bonus"), Config.UNIQUE_FOODS_PER_BONUS.get())
            .setDefaultValue(10)
            .setMin(1)
            .setMax(1000)
            .setTooltip(Component.translatable("config.foodstats.option.unique_foods_per_bonus.tooltip"))
            .setSaveConsumer(Config.UNIQUE_FOODS_PER_BONUS::set)
            .build());
    }

    private void addListEntries(ConfigCategory category, ConfigEntryBuilder entries) {
        category.addEntry(entries.startTextDescription(Component.translatable("config.foodstats.list.description")).build());

        category.addEntry(createFoodDropdown(Component.translatable("config.foodstats.list.add_whitelist"), allFoodDisplays(), selected -> addDisplayToList(selected, true)));
        category.addEntry(createPendingFoodList(Component.translatable("config.foodstats.list.current_whitelist"), true));

        category.addEntry(createFoodDropdown(Component.translatable("config.foodstats.list.add_blacklist"), allFoodDisplays(), selected -> addDisplayToList(selected, false)));
        category.addEntry(createPendingFoodList(Component.translatable("config.foodstats.list.current_blacklist"), false));
    }

    private void addBonusEntries(ConfigCategory category, ConfigEntryBuilder entries) {
        category.addEntry(entries.startDoubleField(Component.translatable("config.foodstats.option.health_bonus"), Config.HEALTH_BONUS.get())
            .setDefaultValue(1.0)
            .setMin(0.0)
            .setMax(100.0)
            .setSaveConsumer(Config.HEALTH_BONUS::set)
            .build());
        category.addEntry(entries.startDoubleField(Component.translatable("config.foodstats.option.armor_bonus"), Config.ARMOR_BONUS.get())
            .setDefaultValue(1.0)
            .setMin(0.0)
            .setMax(100.0)
            .setSaveConsumer(Config.ARMOR_BONUS::set)
            .build());
        category.addEntry(entries.startDoubleField(Component.translatable("config.foodstats.option.attack_bonus"), Config.ATTACK_BONUS.get())
            .setDefaultValue(1.0)
            .setMin(0.0)
            .setMax(100.0)
            .setSaveConsumer(Config.ATTACK_BONUS::set)
            .build());
        category.addEntry(entries.startIntField(Component.translatable("config.foodstats.option.health_max"), Config.HEALTH_MAX.get())
            .setDefaultValue(0)
            .setMin(0)
            .setMax(1000)
            .setTooltip(Component.translatable("config.foodstats.option.no_limit.tooltip"))
            .setSaveConsumer(Config.HEALTH_MAX::set)
            .build());
        category.addEntry(entries.startIntField(Component.translatable("config.foodstats.option.armor_max"), Config.ARMOR_MAX.get())
            .setDefaultValue(0)
            .setMin(0)
            .setMax(1000)
            .setTooltip(Component.translatable("config.foodstats.option.no_limit.tooltip"))
            .setSaveConsumer(Config.ARMOR_MAX::set)
            .build());
        category.addEntry(entries.startIntField(Component.translatable("config.foodstats.option.attack_max"), Config.ATTACK_MAX.get())
            .setDefaultValue(0)
            .setMin(0)
            .setMax(1000)
            .setTooltip(Component.translatable("config.foodstats.option.no_limit.tooltip"))
            .setSaveConsumer(Config.ATTACK_MAX::set)
            .build());
        category.addEntry(entries.startIntField(Component.translatable("config.foodstats.option.max_buff_count"), Config.MAX_BUFF_COUNT.get())
            .setDefaultValue(0)
            .setMin(0)
            .setMax(1000)
            .setTooltip(Component.translatable("config.foodstats.option.no_limit.tooltip"))
            .setSaveConsumer(Config.MAX_BUFF_COUNT::set)
            .build());
        category.addEntry(entries.startDoubleField(Component.translatable("config.foodstats.option.base_health"), Config.BASE_HEALTH.get())
            .setDefaultValue(20.0)
            .setMin(1.0)
            .setMax(100.0)
            .setSaveConsumer(Config.BASE_HEALTH::set)
            .build());
    }

    private void addMessageEntries(ConfigCategory category, ConfigEntryBuilder entries) {
        category.addEntry(entries.startStrField(Component.translatable("config.foodstats.option.buff_message"), Config.BUFF_MESSAGE.get())
            .setDefaultValue("")
            .setTooltip(Component.translatable("config.foodstats.option.buff_message.tooltip"))
            .setSaveConsumer(Config.BUFF_MESSAGE::set)
            .build());
        category.addEntry(entries.startBooleanToggle(Component.translatable("config.foodstats.option.show_message_above_hotbar"), Config.SHOW_MESSAGE_ABOVE_HOTBAR.get())
            .setDefaultValue(true)
            .setSaveConsumer(Config.SHOW_MESSAGE_ABOVE_HOTBAR::set)
            .build());
    }

    private void buildFoodNameMaps() {
        List<ResourceLocation> foodIds = BuiltInRegistries.ITEM.stream()
            .filter(item -> {
                ItemStack stack = new ItemStack(item);
                FoodProperties properties = stack.get(DataComponents.FOOD);
                return properties != null;
            })
            .map(BuiltInRegistries.ITEM::getKey)
            .filter(id -> id != null)
            .sorted(Comparator.comparing(ResourceLocation::toString))
            .collect(Collectors.toList());

        Map<String, Integer> nameCounts = new HashMap<>();
        for (ResourceLocation id : foodIds) {
            nameCounts.merge(getItemName(id), 1, Integer::sum);
        }

        for (ResourceLocation id : foodIds) {
            String name = getItemName(id);
            String display = nameCounts.getOrDefault(name, 0) > 1 ? name + " [" + id.getNamespace() + "]" : name;
            displayToId.put(display, id.toString());
            idToDisplay.put(id.toString().toLowerCase(Locale.ROOT), display);
        }
    }

    private List<String> allFoodDisplays() {
        List<String> values = new ArrayList<>(displayToId.keySet());
        values.sort(String::compareTo);
        return values;
    }

    private AbstractConfigListEntry<?> createFoodDropdown(Component label, List<String> selections, java.util.function.Consumer<String> saveConsumer) {
        List<String> values = new ArrayList<>();
        values.addAll(selections);
        return new AddFoodDropdownEntry(label, NO_SELECTION, values, saveConsumer);
    }

    private AbstractConfigListEntry<?> createPendingFoodList(Component title, boolean whitelist) {
        return new PendingFoodListEntry(
            title,
            () -> whitelist ? pendingWhitelist : pendingBlacklist,
            () -> whitelist ? originalWhitelist : originalBlacklist,
            idToDisplay,
            id -> removeFoodFromList(id, whitelist),
            this::hasPendingListChanges
        );
    }

    private void addDisplayToList(String display, boolean whitelist) {
        String id = displayToId.get(display);
        if (id == null) {
            ResourceLocation parsed = ResourceLocation.tryParse(display);
            if (parsed != null) {
                id = parsed.toString();
            }
        }
        if (id == null) {
            return;
        }
        List<String> values = whitelist ? pendingWhitelist : pendingBlacklist;
        String normalized = id.toLowerCase(Locale.ROOT);
        if (!values.contains(normalized)) {
            values.add(normalized);
            values.sort(String::compareTo);
        }
    }

    private void removeFoodFromList(String id, boolean whitelist) {
        String target = id.toLowerCase(Locale.ROOT);
        List<String> values = whitelist ? pendingWhitelist : pendingBlacklist;
        values.removeIf(value -> value.toLowerCase(Locale.ROOT).equals(target));
    }

    private void initPendingLists() {
        if (pendingWhitelist == null) {
            pendingWhitelist = normalizeIds(Config.FOOD_WHITELIST.get());
            originalWhitelist = new ArrayList<>(pendingWhitelist);
        }
        if (pendingBlacklist == null) {
            pendingBlacklist = normalizeIds(Config.FOOD_BLACKLIST.get());
            originalBlacklist = new ArrayList<>(pendingBlacklist);
        }
    }

    private boolean hasPendingListChanges() {
        return !normalizeIds(pendingWhitelist).equals(normalizeIds(originalWhitelist))
            || !normalizeIds(pendingBlacklist).equals(normalizeIds(originalBlacklist));
    }

    private List<String> normalizeIds(List<? extends String> ids) {
        return ids.stream()
            .map(id -> id.toLowerCase(Locale.ROOT))
            .distinct()
            .sorted()
            .collect(Collectors.toCollection(ArrayList::new));
    }

    private void savePendingLists() {
        Config.FOOD_WHITELIST.set(normalizeIds(pendingWhitelist));
        Config.FOOD_BLACKLIST.set(normalizeIds(pendingBlacklist));
        Config.sync();
        originalWhitelist = normalizeIds(pendingWhitelist);
        originalBlacklist = normalizeIds(pendingBlacklist);
    }

    private static void hideTopSearchBox(Screen screen) {
        java.util.Set<Object> visited = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        hideSearchInObject(screen, 0, visited);
        for (GuiEventListener child : screen.children()) {
            if (child instanceof EditBox editBox && isTopSearchBox(editBox)) {
                hideEditBox(editBox);
            }
        }
    }

    /**
     * Cloth Config 的「Search...」搜索框是列表里的 SearchFieldEntry（内部持有 EditBox），
     * 不在屏幕对象的第一层字段里，所以要带深度限制地遍历 Cloth 内部对象。
     */
    private static void hideSearchInObject(Object target, int depth, java.util.Set<Object> visited) {
        if (target == null || depth > 8 || !visited.add(target)) {
            return;
        }
        if (target instanceof EditBox editBox) {
            if (isTopSearchBox(editBox)) {
                hideEditBox(editBox);
            }
            return;
        }
        if (target.getClass().getName().endsWith("SearchFieldEntry")) {
            hideSearchFieldEntry(target);
            return;
        }
        if (target instanceof Collection<?> collection) {
            for (Object value : collection) {
                hideSearchInObject(value, depth + 1, visited);
            }
            try {
                collection.removeIf(value -> value instanceof EditBox editBox && isTopSearchBox(editBox));
            } catch (UnsupportedOperationException ignored) {
            }
            return;
        }
        Class<?> type = target.getClass();
        while (type != null && type != Object.class) {
            for (Field field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                try {
                    field.setAccessible(true);
                    Object value = field.get(target);
                    if (value == null) {
                        continue;
                    }
                    if (value instanceof EditBox || value instanceof Collection<?>
                            || value.getClass().getName().startsWith("me.shedaniel.clothconfig2")) {
                        hideSearchInObject(value, depth + 1, visited);
                    }
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                }
            }
            type = type.getSuperclass();
        }
    }

    private static void hideSearchFieldEntry(Object entry) {
        Class<?> type = entry.getClass();
        while (type != null && type != Object.class) {
            try {
                Field field = type.getDeclaredField("editBox");
                field.setAccessible(true);
                Object value = field.get(entry);
                if (value instanceof EditBox editBox) {
                    hideEditBox(editBox);
                }
            } catch (ReflectiveOperationException | RuntimeException ignored) {
            }
            type = type.getSuperclass();
        }
    }

    private static boolean isTopSearchBox(EditBox editBox) {
        String message = editBox.getMessage().getString().toLowerCase(Locale.ROOT);
        return message.contains("search") || (editBox.getY() < 80 && editBox.getWidth() > 200);
    }

    private static void hideEditBox(EditBox editBox) {
        editBox.visible = false;
        editBox.active = false;
        editBox.setFocused(false);
    }

    private String getItemName(ResourceLocation id) {
        Optional<Item> item = BuiltInRegistries.ITEM.getOptional(id);
        return item.map(value -> new ItemStack(value).getHoverName().getString()).orElse(id.toString());
    }
}
