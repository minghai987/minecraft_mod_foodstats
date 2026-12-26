package com.ming_hai.foodstats.client.selftest;

import com.ming_hai.foodstats.FoodStatsMod;
import com.ming_hai.foodstats.client.ClientHooks;
import com.ming_hai.foodstats.client.screens.AddFoodDropdownEntry;
import com.ming_hai.foodstats.client.screens.PendingFoodListEntry;
import com.ming_hai.foodstats.config.Config;
import me.shedaniel.clothconfig2.api.AbstractConfigEntry;
import me.shedaniel.clothconfig2.gui.AbstractConfigScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 开发用的客户端自测入口（只做界面回归，不参与正常游戏）。
 *
 * <p>用法：给客户端 JVM 加上 {@code -Dfoodstats.selftest=config}，进入任意单人世界后自动：
 * 打开「食物增强配置」界面 → 点「食物名单」页签 → 在「添加到食物白名单」下拉框里填「面包」
 * → 点「添加」→ 断言待提交白名单出现 minecraft:bread → 点「完成并退出」→ 断言
 * {@code Config.FOOD_WHITELIST} 已保存且界面已关闭。结果写到游戏目录的
 * {@code foodstats-selftest-result.txt} 并在标准输出打印 {@code [FOODSTATS-SELFTEST]}，
 * 然后以退出码 0（通过）/ 1（失败）结束进程。
 *
 * <p>Gradle：{@code gradlew runClient -Pselftest=config -PtestWorld=<存档目录名>}。
 * 所有操作都是直接调用 Minecraft / Cloth Config 的屏幕与控件方法，不走系统鼠标键盘、不读截图。
 */
@Mod.EventBusSubscriber(modid = FoodStatsMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class ClientSelfTest {
    private static final String PROPERTY = "foodstats.selftest";
    private static final String RESULT_FILE = "foodstats-selftest-result.txt";
    private static final int SETTLE_TICKS = 40;
    private static final int TIMEOUT_TICKS = 1200;

    private static boolean initialised;
    private static boolean enabled;
    private static boolean finished;
    private static int stage;
    private static int wait;
    private static int totalTicks;

    private static Screen screen;
    private static List<String> originalWhitelist;
    private static AddFoodDropdownEntry dropdown;
    private static PendingFoodListEntry pendingList;
    private static AbstractWidget addButton;

    private ClientSelfTest() {
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        tick();
    }

    private static void tick() {
        if (finished) {
            return;
        }
        if (!initialised) {
            initialised = true;
            String value = System.getProperty(PROPERTY, "").trim();
            enabled = !value.isEmpty();
            if (enabled) {
                System.out.println("[FOODSTATS-SELFTEST] armed: " + value);
            }
        }
        if (!enabled) {
            return;
        }
        totalTicks++;
        if (totalTicks > TIMEOUT_TICKS) {
            finish(false, "timeout at stage " + stage);
            return;
        }
        try {
            step();
        } catch (Throwable t) {
            StringBuilder detail = new StringBuilder(t.getClass().getName()).append(": ").append(t.getMessage());
            StackTraceElement[] trace = t.getStackTrace();
            for (int i = 0; i < Math.min(trace.length, 12); i++) {
                detail.append(" | ").append(trace[i]);
            }
            finish(false, "stage " + stage + " threw " + detail);
        }
    }

    private static void step() throws Exception {
        Minecraft mc = Minecraft.getInstance();
        switch (stage) {
            case 0: {
                // 等进入世界且没有其它界面
                if (mc.player == null || mc.screen != null) {
                    return;
                }
                if (++wait < SETTLE_TICKS) {
                    return;
                }
                originalWhitelist = new ArrayList<>(Config.FOOD_WHITELIST.get());
                System.out.println("[FOODSTATS-SELFTEST] stage 0: opening config screen");
                screen = ClientHooks.createConfigScreen(null);
                mc.setScreen(screen);
                stage = 1;
                wait = 0;
                return;
            }
            case 1: {
                if (++wait < 2) {
                    return;
                }
                if (screen == null || mc.screen != screen) {
                    throw new AssertionError("config screen was not opened, current screen=" + mc.screen);
                }
                if (!screen.getClass().getName().endsWith("ClothConfigScreen")) {
                    throw new AssertionError("unexpected screen class: " + screen.getClass().getName());
                }
                AbstractWidget tab = findWidget(screen, "食物名单", "config.foodstats.category.list");
                if (tab == null) {
                    throw new AssertionError("tab '食物名单' not found; widgets=" + describe(screen));
                }
                System.out.println("[FOODSTATS-SELFTEST] stage 1: clicking tab '食物名单'");
                clickWidget(screen, tab);
                stage = 2;
                wait = 0;
                return;
            }
            case 2: {
                if (++wait < 3) {
                    return;
                }
                List<AbstractConfigEntry<?>> entries = categoryEntries(screen, "食物名单", "config.foodstats.category.list");
                if (entries == null) {
                    throw new AssertionError("category '食物名单' entries not found; categories=" + describeCategories(screen));
                }
                dropdown = null;
                pendingList = null;
                int dropdownCount = 0;
                int pendingCount = 0;
                for (AbstractConfigEntry<?> entry : entries) {
                    if (entry instanceof AddFoodDropdownEntry) {
                        dropdownCount++;
                        if (dropdown == null) {
                            dropdown = (AddFoodDropdownEntry) entry;
                        }
                    } else if (entry instanceof PendingFoodListEntry) {
                        pendingCount++;
                        if (pendingList == null) {
                            pendingList = (PendingFoodListEntry) entry;
                        }
                    }
                }
                if (dropdownCount != 2 || pendingCount != 2) {
                    throw new AssertionError("unexpected list entries: dropdown=" + dropdownCount + " pending=" + pendingCount);
                }
                EditBox input = findDropdownInput(dropdown);
                if (input == null) {
                    throw new AssertionError("dropdown input EditBox not found");
                }
                String breadDisplay = null;
                for (String selection : dropdown.getSelections()) {
                    if ("面包".equals(selection) || selection.toLowerCase(Locale.ROOT).contains("bread")) {
                        breadDisplay = selection;
                        break;
                    }
                }
                if (breadDisplay == null) {
                    throw new AssertionError("bread not found in dropdown selections (" + dropdown.getSelections().size() + ")");
                }
                System.out.println("[FOODSTATS-SELFTEST] stage 2: filling dropdown with '" + breadDisplay + "'");
                input.setValue(breadDisplay);
                if (!breadDisplay.equals(input.getValue())) {
                    throw new AssertionError("EditBox setValue failed");
                }
                addButton = findAddButton(dropdown);
                if (addButton == null) {
                    throw new AssertionError("add button not found");
                }
                // 等一帧渲染：下拉框的「添加」按钮是否可用由渲染时根据输入状态刷新
                stage = 3;
                wait = 0;
                return;
            }
            case 3: {
                if (++wait < 2) {
                    return;
                }
                System.out.println("[FOODSTATS-SELFTEST] stage 3: clicking 添加 at " + (int) addButton.getX() + "," + (int) addButton.getY());
                clickWidget(screen, addButton);
                List<String> pendingValues = pendingList.getValue();
                if (!pendingValues.contains("minecraft:bread")) {
                    throw new AssertionError("pending whitelist missing minecraft:bread: " + pendingValues);
                }
                stage = 4;
                wait = 0;
                return;
            }
            case 4: {
                if (++wait < 2) {
                    return;
                }
                AbstractWidget done = findWidget(screen, "完成并退出", "text.cloth-config.save_and_done");
                if (done == null) {
                    throw new AssertionError("save button not found; widgets=" + describe(screen));
                }
                System.out.println("[FOODSTATS-SELFTEST] stage 4: clicking 完成并退出");
                clickWidget(screen, done);
                stage = 5;
                wait = 0;
                return;
            }
            case 5: {
                if (++wait < 4) {
                    return;
                }
                List<String> after = new ArrayList<>(Config.FOOD_WHITELIST.get());
                if (!after.contains("minecraft:bread")) {
                    throw new AssertionError("saved whitelist missing minecraft:bread: " + after);
                }
                if (mc.screen != null) {
                    throw new AssertionError("screen still open after save: " + mc.screen);
                }
                // 还原测试前的白名单，避免污染测试存档的配置
                Config.FOOD_WHITELIST.set(originalWhitelist);
                Config.sync();
                finish(true, "PASS config-screen whitelist flow; saved whitelist was " + after);
                return;
            }            default:
                throw new IllegalStateException("bad stage " + stage);
        }
    }

    private static AbstractWidget findWidget(Screen screen, String text, String translationKey) {
        for (GuiEventListener child : screen.children()) {
            if (child instanceof AbstractWidget) {
                AbstractWidget widget = (AbstractWidget) child;
                Component message = widget.getMessage();
                if (message.getString().equals(text)
                    || (message.getContents() instanceof TranslatableContents
                        && translationKey.equals(((TranslatableContents) message.getContents()).getKey()))) {
                    return widget;
                }
            }
        }
        return null;
    }

    private static String describe(Screen screen) {
        StringBuilder builder = new StringBuilder("[");
        for (GuiEventListener child : screen.children()) {
            if (child instanceof AbstractWidget) {
                AbstractWidget widget = (AbstractWidget) child;
                builder.append('"').append(widget.getMessage().getString()).append("\" @")
                    .append((int) widget.getX()).append(',').append((int) widget.getY())
                    .append(' ').append(widget.getWidth()).append('x').append(widget.getHeight())
                    .append("; ");
            } else {
                builder.append(child.getClass().getSimpleName()).append("; ");
            }
        }
        return builder.append(']').toString();
    }

    private static String describeCategories(Screen screen) {
        if (!(screen instanceof AbstractConfigScreen)) {
            return "not AbstractConfigScreen";
        }
        StringBuilder builder = new StringBuilder("[");
        for (Component component : ((AbstractConfigScreen) screen).getCategorizedEntries().keySet()) {
            builder.append('"').append(component.getString()).append("\"; ");
        }
        return builder.append(']').toString();
    }

    private static List<AbstractConfigEntry<?>> categoryEntries(Screen screen, String name, String translationKey) {
        if (!(screen instanceof AbstractConfigScreen)) {
            return null;
        }
        Map<Component, List<AbstractConfigEntry<?>>> map = ((AbstractConfigScreen) screen).getCategorizedEntries();
        for (Map.Entry<Component, List<AbstractConfigEntry<?>>> entry : map.entrySet()) {
            Component key = entry.getKey();
            boolean matches = key.getString().equals(name)
                || (key.getContents() instanceof TranslatableContents
                    && translationKey.equals(((TranslatableContents) key.getContents()).getKey()));
            if (matches) {
                return entry.getValue();
            }
        }
        return null;
    }

    private static EditBox findDropdownInput(AddFoodDropdownEntry dropdown) throws Exception {
        Object top = dropdown.getSelectionElement().getTopRenderer();
        Field field = top.getClass().getDeclaredField("input");
        field.setAccessible(true);
        Object value = field.get(top);
        return value instanceof EditBox ? (EditBox) value : null;
    }

    private static AbstractWidget findAddButton(AddFoodDropdownEntry dropdown) throws Exception {
        Field field = me.shedaniel.clothconfig2.gui.entries.DropdownBoxEntry.class.getDeclaredField("resetButton");
        field.setAccessible(true);
        Object value = field.get(dropdown);
        return value instanceof AbstractWidget ? (AbstractWidget) value : null;
    }

    private static void clickWidget(Screen screen, AbstractWidget widget) {
        double x = widget.getX() + widget.getWidth() / 2.0;
        double y = widget.getY() + widget.getHeight() / 2.0;
        screen.mouseClicked(x, y, 0);
        screen.mouseReleased(x, y, 0);
    }

    private static void finish(boolean pass, String message) {
        finished = true;
        String line = (pass ? "PASS" : "FAIL") + " | " + message;
        System.out.println("[FOODSTATS-SELFTEST] " + line);
        try {
            File gameDir = Minecraft.getInstance().gameDirectory;
            Path out = gameDir.toPath().resolve(RESULT_FILE);
            Files.write(out, (line + System.lineSeparator()).getBytes(StandardCharsets.UTF_8));
            System.out.println("[FOODSTATS-SELFTEST] result written to " + out.toAbsolutePath());
        } catch (Exception e) {
            e.printStackTrace();
        }
        System.out.flush();
        // 走原版正常停机路径（相当于玩家点「退出游戏」）：主循环退出后 JVM 以 0 退出，Gradle 的 runClient 才算成功。
        Minecraft.getInstance().stop();
    }
}