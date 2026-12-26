package com.ming_hai.foodstats.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;

/**
 * Fabric 版配置实现。
 *
 * <p>NeoForge 版用 ModConfigSpec 读写 TOML；Fabric 没有内置配置系统，
 * 这里用 Gson 读写 config/foodstats-common.json，字段名、默认值、范围、同步逻辑
 * 与 NeoForge 版保持一致。游戏内界面仍然是 Cloth Config（可选）。
 */
public final class Config {
    private static final Logger LOGGER = LogManager.getLogger("foodstats");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("foodstats-common.json");
    private static final List<ConfigValue<?>> VALUES = new ArrayList<>();

    public enum BonusMode {
        SATURATION_THRESHOLD,
        EACH_UNIQUE_FOOD,
        UNIQUE_FOOD_COUNT_THRESHOLD;

        public String getTranslationKey() {
            return "foodstats.bonus_mode." + name().toLowerCase(Locale.ROOT);
        }

        public net.minecraft.network.chat.Component getDisplayName() {
            return net.minecraft.network.chat.Component.translatable(getTranslationKey());
        }
    }

    /** 与 ModConfigSpec.ConfigValue 的 get/set 用法保持一致的轻量包装。 */
    public static final class ConfigValue<T> {
        private final String key;
        private final T defaultValue;
        private final Function<JsonElement, T> decoder;
        private final Function<T, JsonElement> encoder;
        private final Function<T, T> sanitizer;
        private volatile T value;

        private ConfigValue(String key, T defaultValue, Function<JsonElement, T> decoder,
                            Function<T, JsonElement> encoder, Function<T, T> sanitizer) {
            this.key = key;
            this.defaultValue = defaultValue;
            this.decoder = decoder;
            this.encoder = encoder;
            this.sanitizer = sanitizer;
            this.value = defaultValue;
            VALUES.add(this);
        }

        public T get() {
            return value;
        }

        public void set(T newValue) {
            value = sanitizer.apply(newValue == null ? defaultValue : newValue);
        }

        private void load(JsonObject object) {
            JsonElement element = object.get(key);
            if (element == null) {
                value = defaultValue;
                return;
            }
            try {
                T decoded = decoder.apply(element);
                value = sanitizer.apply(decoded == null ? defaultValue : decoded);
            } catch (RuntimeException e) {
                value = defaultValue;
            }
        }

        private void save(JsonObject object) {
            object.add(key, encoder.apply(value));
        }
    }

    public static final ConfigValue<Boolean> START_WITH_GUIDE = bool("start_with_guide", true);
    public static final ConfigValue<Integer> THRESHOLD = integer("threshold", 20, 1, 1000);
    public static final ConfigValue<Integer> THRESHOLD_INCREASE = integer("threshold_increase", 0, 0, 1000);
    public static final ConfigValue<BonusMode> BONUS_MODE = bonusMode("bonus_mode");
    public static final ConfigValue<Integer> UNIQUE_FOODS_PER_BONUS = integer("unique_foods_per_bonus", 10, 1, 1000);
    public static final ConfigValue<List<String>> FOOD_WHITELIST = stringList("food_whitelist");
    public static final ConfigValue<List<String>> FOOD_BLACKLIST = stringList("food_blacklist");
    public static final ConfigValue<List<String>> CUSTOM_BLOCK_FOODS = stringList("custom_block_foods");
    public static final ConfigValue<Double> HEALTH_BONUS = decimal("health_bonus", 1.0, 0.0, 100.0);
    public static final ConfigValue<Double> ARMOR_BONUS = decimal("armor_bonus", 1.0, 0.0, 100.0);
    public static final ConfigValue<Double> ATTACK_BONUS = decimal("attack_bonus", 1.0, 0.0, 100.0);
    public static final ConfigValue<Integer> HEALTH_MAX = integer("health_max", 0, 0, 1000);
    public static final ConfigValue<Integer> ARMOR_MAX = integer("armor_max", 0, 0, 1000);
    public static final ConfigValue<Integer> ATTACK_MAX = integer("attack_max", 0, 0, 1000);
    public static final ConfigValue<Double> BASE_HEALTH = decimal("base_health", 20.0, 1.0, 100.0);
    public static final ConfigValue<Integer> MAX_BUFF_COUNT = integer("max_buff_count", 0, 0, 1000);
    public static final ConfigValue<String> BUFF_MESSAGE = string("buff_message", "");
    public static final ConfigValue<Boolean> SHOW_MESSAGE_ABOVE_HOTBAR = bool("show_message_above_hotbar", true);

    private static volatile Set<String> foodWhitelistCache = Set.of();
    private static volatile Set<String> foodBlacklistCache = Set.of();
    private static volatile Set<String> customBlockFoodCache = Set.of();
    private static volatile SyncedValues syncedValues = null;
    private static volatile long revision = 0L;

    private Config() {
    }

    private static ConfigValue<Boolean> bool(String key, boolean defaultValue) {
        return new ConfigValue<>(key, defaultValue,
            element -> element.isJsonPrimitive() && element.getAsJsonPrimitive().isBoolean()
                ? element.getAsBoolean() : defaultValue,
            JsonPrimitive::new,
            value -> value);
    }

    private static ConfigValue<Integer> integer(String key, int defaultValue, int min, int max) {
        return new ConfigValue<>(key, defaultValue,
            element -> element.isJsonPrimitive() && element.getAsJsonPrimitive().isNumber()
                ? element.getAsInt() : defaultValue,
            JsonPrimitive::new,
            value -> Math.max(min, Math.min(max, value)));
    }

    private static ConfigValue<Double> decimal(String key, double defaultValue, double min, double max) {
        return new ConfigValue<>(key, defaultValue,
            element -> element.isJsonPrimitive() && element.getAsJsonPrimitive().isNumber()
                ? element.getAsDouble() : defaultValue,
            JsonPrimitive::new,
            value -> Math.max(min, Math.min(max, value)));
    }

    private static ConfigValue<String> string(String key, String defaultValue) {
        return new ConfigValue<>(key, defaultValue,
            element -> element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()
                ? element.getAsString() : defaultValue,
            JsonPrimitive::new,
            value -> value == null ? defaultValue : value);
    }

    private static ConfigValue<List<String>> stringList(String key) {
        return new ConfigValue<>(key, List.of(),
            element -> {
                List<String> out = new ArrayList<>();
                if (element.isJsonArray()) {
                    for (JsonElement child : element.getAsJsonArray()) {
                        if (child.isJsonPrimitive() && child.getAsJsonPrimitive().isString()) {
                            out.add(child.getAsString());
                        }
                    }
                }
                return out;
            },
            value -> {
                JsonArray array = new JsonArray();
                for (String entry : value) {
                    array.add(entry);
                }
                return array;
            },
            value -> {
                LinkedHashSet<String> normalized = new LinkedHashSet<>();
                for (String entry : value) {
                    if (entry != null && !entry.isBlank()) {
                        normalized.add(entry.toLowerCase(Locale.ROOT));
                    }
                }
                return new ArrayList<>(normalized);
            });
    }

    private static ConfigValue<BonusMode> bonusMode(String key) {
        return new ConfigValue<>(key, BonusMode.SATURATION_THRESHOLD,
            element -> element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()
                ? parseBonusMode(element.getAsString()) : BonusMode.SATURATION_THRESHOLD,
            value -> new JsonPrimitive(value.name()),
            value -> value == null ? BonusMode.SATURATION_THRESHOLD : value);
    }

    /** 在模组初始化时调用：读取 config/foodstats-common.json（不存在则写默认值）。 */
    public static void register() {
        load();
        refreshCaches();
        if (!Files.exists(FILE)) {
            save();
        }
    }

    private static void load() {
        JsonObject object = new JsonObject();
        try {
            if (Files.exists(FILE)) {
                String text = Files.readString(FILE, StandardCharsets.UTF_8);
                JsonElement parsed = JsonParser.parseString(text);
                if (parsed != null && parsed.isJsonObject()) {
                    object = parsed.getAsJsonObject();
                }
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.error("读取配置文件失败，使用默认值: {}", FILE, e);
        }
        for (ConfigValue<?> value : VALUES) {
            value.load(object);
        }
    }

    private static void save() {
        JsonObject object = new JsonObject();
        for (ConfigValue<?> value : VALUES) {
            value.save(object);
        }
        try {
            Files.createDirectories(FILE.getParent());
            Files.writeString(FILE, GSON.toJson(object), StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException e) {
            LOGGER.error("保存配置文件失败: {}", FILE, e);
        }
    }

    private record SyncedValues(
        boolean startWithGuide,
        int threshold,
        int thresholdIncrease,
        BonusMode bonusMode,
        int uniqueFoodsPerBonus,
        double healthBonus,
        double armorBonus,
        double attackBonus,
        int maxBuffCount,
        int healthMax,
        int armorMax,
        int attackMax,
        double baseHealth,
        String buffMessage,
        boolean showMessageAboveHotbar,
        Set<String> whitelist,
        Set<String> blacklist,
        Set<String> customBlockFoods
    ) {
    }

    public static BonusMode getBonusMode() {
        SyncedValues synced = syncedValues;
        return synced != null ? synced.bonusMode() : BONUS_MODE.get();
    }

    public static boolean shouldStartWithGuide() {
        SyncedValues synced = syncedValues;
        return synced != null ? synced.startWithGuide() : START_WITH_GUIDE.get();
    }

    public static int getThreshold() {
        SyncedValues synced = syncedValues;
        return synced != null ? synced.threshold() : THRESHOLD.get();
    }

    public static int getThresholdIncrease() {
        SyncedValues synced = syncedValues;
        return synced != null ? synced.thresholdIncrease() : THRESHOLD_INCREASE.get();
    }

    public static int getUniqueFoodsPerBonus() {
        SyncedValues synced = syncedValues;
        return synced != null ? synced.uniqueFoodsPerBonus() : UNIQUE_FOODS_PER_BONUS.get();
    }

    public static double getHealthBonusValue() {
        SyncedValues synced = syncedValues;
        return synced != null ? synced.healthBonus() : HEALTH_BONUS.get();
    }

    public static double getArmorBonusValue() {
        SyncedValues synced = syncedValues;
        return synced != null ? synced.armorBonus() : ARMOR_BONUS.get();
    }

    public static double getAttackBonusValue() {
        SyncedValues synced = syncedValues;
        return synced != null ? synced.attackBonus() : ATTACK_BONUS.get();
    }

    public static int getMaxBuffCount() {
        SyncedValues synced = syncedValues;
        return synced != null ? synced.maxBuffCount() : MAX_BUFF_COUNT.get();
    }

    public static int getHealthMax() {
        SyncedValues synced = syncedValues;
        return synced != null ? synced.healthMax() : HEALTH_MAX.get();
    }

    public static int getArmorMax() {
        SyncedValues synced = syncedValues;
        return synced != null ? synced.armorMax() : ARMOR_MAX.get();
    }

    public static int getAttackMax() {
        SyncedValues synced = syncedValues;
        return synced != null ? synced.attackMax() : ATTACK_MAX.get();
    }

    public static double getBaseHealth() {
        SyncedValues synced = syncedValues;
        return synced != null ? synced.baseHealth() : BASE_HEALTH.get();
    }

    public static String getBuffMessage() {
        SyncedValues synced = syncedValues;
        return synced != null ? synced.buffMessage() : BUFF_MESSAGE.get();
    }

    public static boolean shouldShowMessageAboveHotbar() {
        SyncedValues synced = syncedValues;
        return synced != null ? synced.showMessageAboveHotbar() : SHOW_MESSAGE_ABOVE_HOTBAR.get();
    }

    public static void setBonusMode(BonusMode mode) {
        if (mode == null) {
            return;
        }
        BONUS_MODE.set(mode);
        sync();
    }

    public static boolean isFoodAllowed(String foodId) {
        if (foodId == null || foodId.isBlank()) {
            return false;
        }
        String normalized = foodId.toLowerCase(Locale.ROOT);
        SyncedValues synced = syncedValues;
        Set<String> blacklist = synced != null ? synced.blacklist() : foodBlacklistCache;
        if (blacklist.contains(normalized)) {
            return false;
        }
        Set<String> whitelist = synced != null ? synced.whitelist() : foodWhitelistCache;
        return whitelist.isEmpty() || whitelist.contains(normalized);
    }

    public static boolean isWhitelistEnabled() {
        SyncedValues synced = syncedValues;
        return !(synced != null ? synced.whitelist() : foodWhitelistCache).isEmpty();
    }

    /**
     * 自定义方块食物的营养值。配置格式为「方块ID=每次咬口的饥饿值」。
     * 没配置、格式错误或数值非法时返回 -1。
     */
    public static int getCustomBlockFoodNutrition(String blockId) {
        if (blockId == null || blockId.isBlank()) {
            return -1;
        }
        String target = blockId.toLowerCase(Locale.ROOT);
        for (String entry : getCustomBlockFoodEntries()) {
            int split = entry.indexOf('=');
            if (split <= 0 || !entry.substring(0, split).trim().equals(target)) {
                continue;
            }
            try {
                return Math.max(Integer.parseInt(entry.substring(split + 1).trim()), -1);
            } catch (NumberFormatException ignored) {
                return -1;
            }
        }
        return -1;
    }

    /**
     * 自定义方块食物的方块ID集合，供图鉴列出「未食用」清单。
     */
    public static Set<String> getCustomBlockFoodIds() {
        Set<String> ids = new LinkedHashSet<>();
        for (String entry : getCustomBlockFoodEntries()) {
            int split = entry.indexOf('=');
            String id = (split < 0 ? entry : entry.substring(0, split)).trim();
            if (!id.isBlank()) {
                ids.add(id);
            }
        }
        return ids;
    }

    private static Set<String> getCustomBlockFoodEntries() {
        SyncedValues synced = syncedValues;
        return synced != null ? synced.customBlockFoods() : customBlockFoodCache;
    }

    public static void refreshCaches() {
        foodWhitelistCache = normalizeList(FOOD_WHITELIST.get());
        foodBlacklistCache = normalizeList(FOOD_BLACKLIST.get());
        customBlockFoodCache = normalizeList(CUSTOM_BLOCK_FOODS.get());
        revision++;
    }

    public static long getRevision() {
        return revision;
    }

    public static CompoundTag createSyncTag() {
        CompoundTag tag = new CompoundTag();
        tag.putBoolean("StartWithGuide", START_WITH_GUIDE.get());
        tag.putInt("Threshold", THRESHOLD.get());
        tag.putInt("ThresholdIncrease", THRESHOLD_INCREASE.get());
        tag.putString("BonusMode", BONUS_MODE.get().name());
        tag.putInt("UniqueFoodsPerBonus", UNIQUE_FOODS_PER_BONUS.get());
        tag.putDouble("HealthBonus", HEALTH_BONUS.get());
        tag.putDouble("ArmorBonus", ARMOR_BONUS.get());
        tag.putDouble("AttackBonus", ATTACK_BONUS.get());
        tag.putInt("MaxBuffCount", MAX_BUFF_COUNT.get());
        tag.putInt("HealthMax", HEALTH_MAX.get());
        tag.putInt("ArmorMax", ARMOR_MAX.get());
        tag.putInt("AttackMax", ATTACK_MAX.get());
        tag.putDouble("BaseHealth", BASE_HEALTH.get());
        tag.putString("BuffMessage", BUFF_MESSAGE.get());
        tag.putBoolean("ShowMessageAboveHotbar", SHOW_MESSAGE_ABOVE_HOTBAR.get());
        tag.put("FoodWhitelist", listToTag(FOOD_WHITELIST.get()));
        tag.put("FoodBlacklist", listToTag(FOOD_BLACKLIST.get()));
        tag.put("CustomBlockFoods", listToTag(CUSTOM_BLOCK_FOODS.get()));
        return tag;
    }

    public static void applySyncTag(CompoundTag tag) {
        if (tag == null) {
            return;
        }
        syncedValues = new SyncedValues(
            tag.getBoolean("StartWithGuide"),
            tag.getInt("Threshold"),
            tag.getInt("ThresholdIncrease"),
            parseBonusMode(tag.getString("BonusMode")),
            tag.getInt("UniqueFoodsPerBonus"),
            tag.getDouble("HealthBonus"),
            tag.getDouble("ArmorBonus"),
            tag.getDouble("AttackBonus"),
            tag.getInt("MaxBuffCount"),
            tag.getInt("HealthMax"),
            tag.getInt("ArmorMax"),
            tag.getInt("AttackMax"),
            tag.getDouble("BaseHealth"),
            tag.getString("BuffMessage"),
            tag.getBoolean("ShowMessageAboveHotbar"),
            normalizeList(readStringList(tag, "FoodWhitelist")),
            normalizeList(readStringList(tag, "FoodBlacklist")),
            normalizeList(readStringList(tag, "CustomBlockFoods"))
        );
        revision++;
    }

    public static void clearSyncedValues() {
        if (syncedValues != null) {
            syncedValues = null;
            refreshCaches();
        }
    }

    private static BonusMode parseBonusMode(String value) {
        try {
            return BonusMode.valueOf(value);
        } catch (IllegalArgumentException | NullPointerException ignored) {
            return BonusMode.SATURATION_THRESHOLD;
        }
    }

    private static ListTag listToTag(List<? extends String> values) {
        ListTag tag = new ListTag();
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                tag.add(StringTag.valueOf(value.toLowerCase(Locale.ROOT)));
            }
        }
        return tag;
    }

    private static List<String> readStringList(CompoundTag tag, String key) {
        List<String> values = new ArrayList<>();
        ListTag list = tag.getList(key, Tag.TAG_STRING);
        for (int i = 0; i < list.size(); i++) {
            values.add(list.getString(i));
        }
        return values;
    }

    public static void addFoodToWhitelist(String foodId) {
        FOOD_WHITELIST.set(addToList(FOOD_WHITELIST.get(), foodId));
        sync();
    }

    public static void addFoodToBlacklist(String foodId) {
        FOOD_BLACKLIST.set(addToList(FOOD_BLACKLIST.get(), foodId));
        sync();
    }

    public static void removeFoodFromWhitelist(String foodId) {
        FOOD_WHITELIST.set(removeFromList(FOOD_WHITELIST.get(), foodId));
        sync();
    }

    public static void removeFoodFromBlacklist(String foodId) {
        FOOD_BLACKLIST.set(removeFromList(FOOD_BLACKLIST.get(), foodId));
        sync();
    }

    public static void clearWhitelist() {
        FOOD_WHITELIST.set(new ArrayList<>());
        sync();
    }

    public static void clearBlacklist() {
        FOOD_BLACKLIST.set(new ArrayList<>());
        sync();
    }

    public static void sync() {
        refreshCaches();
        save();
    }

    private static Set<String> normalizeList(List<? extends String> values) {
        Set<String> normalized = new LinkedHashSet<>();
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                normalized.add(value.toLowerCase(Locale.ROOT));
            }
        }
        return Set.copyOf(normalized);
    }

    private static List<String> addToList(List<? extends String> current, String foodId) {
        LinkedHashSet<String> values = new LinkedHashSet<>();
        for (String value : current) {
            if (value != null && !value.isBlank()) {
                values.add(value.toLowerCase(Locale.ROOT));
            }
        }
        if (foodId != null && !foodId.isBlank()) {
            values.add(foodId.toLowerCase(Locale.ROOT));
        }
        return new ArrayList<>(values);
    }

    private static List<String> removeFromList(List<? extends String> current, String foodId) {
        String target = foodId == null ? "" : foodId.toLowerCase(Locale.ROOT);
        List<String> values = new ArrayList<>();
        for (String value : current) {
            if (value != null && !value.isBlank() && !value.toLowerCase(Locale.ROOT).equals(target)) {
                values.add(value.toLowerCase(Locale.ROOT));
            }
        }
        return values;
    }
}
