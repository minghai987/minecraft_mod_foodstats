package com.ming_hai.foodstats.client.screens;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public class RemoteServerConfigBlockedScreen extends Screen {
    private final Screen parent;
    private final Component line1;
    private final Component line2;

    public RemoteServerConfigBlockedScreen(Screen parent) {
        this(parent,
            Component.translatable("foodstats.error.remote_server.title"),
            Component.translatable("foodstats.error.remote_server.body"));
    }

    public RemoteServerConfigBlockedScreen(Screen parent, Component line1, Component line2) {
        super(Component.translatable("config.foodstats.title"));
        this.parent = parent;
        this.line1 = line1;
        this.line2 = line2;
    }

    @Override
    protected void init() {
        addRenderableWidget(Button.builder(Component.translatable("foodstats.gui.back"), button -> minecraft.setScreen(parent))
            .bounds(width / 2 - 50, height / 2 + 45, 100, 20)
            .build());
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(guiGraphics, mouseX, mouseY, partialTick);
        super.render(guiGraphics, mouseX, mouseY, partialTick);
        guiGraphics.drawCenteredString(font, Component.translatable("config.foodstats.title"), width / 2, height / 2 - 45, 0xFFFFFF);
        guiGraphics.drawCenteredString(font, line1, width / 2, height / 2 - 15, 0xFFFF55);
        guiGraphics.drawCenteredString(font, line2, width / 2, height / 2 + 5, 0xAAAAAA);
    }
}
