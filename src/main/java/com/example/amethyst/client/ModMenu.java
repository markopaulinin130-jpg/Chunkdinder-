package com.example.amethyst.client;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class ModMenu extends Screen {
    ModMenu() {
        super(Component.literal("Modules"));
    }

    @Override
    protected void init() {
        addRenderableWidget(Button.builder(label("Amethyst Scanner", AmethystScannerClient.isOn()), button -> {
            AmethystScannerClient.toggleFromMenu(minecraft);
            button.setMessage(label("Amethyst Scanner", AmethystScannerClient.isOn()));
        }).bounds(width / 2 - 90, height / 2 - 24, 180, 20).build());
        addRenderableWidget(Button.builder(label("Time Estimator", ActivityEstimator.isOn()), button -> {
            ActivityEstimator.toggle();
            button.setMessage(label("Time Estimator", ActivityEstimator.isOn()));
        }).bounds(width / 2 - 90, height / 2 + 4, 180, 20).build());
    }

    private static Component label(String name, boolean on) {
        return Component.literal(name + ": " + (on ? "ON" : "OFF"));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
