package chunkchanger;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** The menu opened with N. */
class PunchScreen extends Screen {
    private EditBox handle;
    private EditBox apiKey;

    PunchScreen() {
        super(Component.literal("TikTok Punch"));
    }

    @Override
    protected void init() {
        int left = width / 2 - 100;
        int top = height / 2 - 80;
        String typed = handle == null ? PunchMod.settings.getProperty("handle", "") : handle.getValue();
        String typedKey = apiKey == null ? "" : apiKey.getValue();

        handle = new EditBox(font, left, top + 20, 200, 20, Component.literal("TikTok handle"));
        handle.setMaxLength(100);
        handle.setValue(typed);
        addRenderableWidget(handle);

        // the saved key is never shown, so opening this on stream does not leak it
        apiKey = new EditBox(font, left, top + 56, 200, 20, Component.literal("API key"));
        apiKey.setMaxLength(300);
        apiKey.setValue(typedKey);
        boolean saved = !PunchMod.settings.getProperty("apiKey", "").isEmpty();
        apiKey.setHint(Component.literal(saved ? "Saved (leave empty)" : "Paste key here"));
        addRenderableWidget(apiKey);

        button("Start", left, top + 84, 98, () -> {
            PunchMod.start(handle.getValue(), apiKey.getValue());
            apiKey.setValue("");
        });
        button("Stop", left + 102, top + 84, 98, PunchMod::stop);
        button("Test punch", left, top + 108, 200, () -> PunchMod.owed++);
    }

    private void button(String label, int x, int y, int w, Runnable action) {
        addRenderableWidget(Button.builder(Component.literal(label), b -> action.run()).bounds(x, y, w, 20).build());
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        super.render(graphics, mouseX, mouseY, delta);
        int left = width / 2 - 100;
        int top = height / 2 - 80;
        graphics.drawCenteredString(font, title, width / 2, top - 8, 0xFFFFFFFF);
        graphics.drawString(font, "TikTok @", left, top + 10, 0xFFAAAAAA);
        graphics.drawString(font, "Euler Stream API key", left, top + 46, 0xFFAAAAAA);
        graphics.drawCenteredString(font, PunchMod.status, width / 2, top + 136, 0xFFFFFF55);
        graphics.drawCenteredString(font, PunchMod.lastGift, width / 2, top + 148, 0xFFFFFFFF);
        graphics.drawCenteredString(font, "Punches waiting: " + PunchMod.owed, width / 2, top + 160, 0xFFFFFFFF);
    }

    @Override
    public boolean isPauseScreen() {
        return false; // so test punches land while the menu is open
    }
}
