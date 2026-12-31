package dev.architectvillager.client;

import dev.architectvillager.ModPayloads;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.tinyfd.TinyFileDialogs;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CompletableFuture;

public class ArchitectScreen extends Screen {
    private static final List<String> LOG = new ArrayList<>();
    private static int planId;
    private static int scroll;
    private static boolean picking;

    private final int villager;
    private final boolean ai;
    private TextFieldWidget input;
    private ButtonWidget build;
    private int left, top, panelWidth, panelHeight;

    ArchitectScreen(int villager, boolean ai) {
        super(Text.literal("Master Builder"));
        this.villager = villager;
        this.ai = ai;
        if (LOG.isEmpty()) add("Builder: Good day! Describe a building, or upload a picture of one.");
    }

    static void receive(String text, int plan) {
        add("Builder: " + text);
        if (plan > 0) planId = plan;   // ordinary chat keeps the pending plan
    }

    static void reset() {
        LOG.clear();
        planId = 0;
        scroll = 0;
    }

    private static void add(String line) {
        LOG.add(line);
        while (LOG.size() > 60) LOG.remove(0);
        scroll = 0;
    }

    @Override
    protected void init() {
        panelWidth = Math.min(360, width - 16);
        panelHeight = Math.min(230, height - 16);
        left = (width - panelWidth) / 2;
        top = (height - panelHeight) / 2;
        int y = top + panelHeight - 50;

        String draft = input == null ? "" : input.getText();   // survive window resizes
        input = new TextFieldWidget(textRenderer, left + 8, y, panelWidth - 70, 18, Text.literal("Message"));
        input.setMaxLength(ModPayloads.MAX_TEXT);
        input.setText(draft);
        addDrawableChild(input);
        setInitialFocus(input);
        addDrawableChild(ButtonWidget.builder(Text.literal("Send"), b -> sendText())
                .dimensions(left + panelWidth - 58, y - 1, 50, 20).build());

        int w = (panelWidth - 24) / 3;
        addDrawableChild(ButtonWidget.builder(Text.literal("Upload image"), b -> pickFile())
                .dimensions(left + 8, y + 24, w, 20).build());
        build = addDrawableChild(ButtonWidget.builder(Text.literal("Build"), b -> action(ModPayloads.BUILD))
                .dimensions(left + 12 + w, y + 24, w, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Cancel build"), b -> action(ModPayloads.CANCEL))
                .dimensions(left + 16 + 2 * w, y + 24, w, 20).build());
    }

    private void sendText() {
        String text = input.getText().strip();
        if (text.isEmpty()) return;
        add("You: " + text);
        ClientPlayNetworking.send(new ModPayloads.ChatC2S(villager, text));
        input.setText("");
    }

    private void action(int action) {
        ClientPlayNetworking.send(new ModPayloads.ActionC2S(villager, planId, action));
        if (action == ModPayloads.CANCEL) planId = 0;
    }

    private void pickFile() {
        // Native dialogs from a background thread crash on macOS.
        if (MinecraftClient.IS_SYSTEM_MAC) {
            add("System: Drag an image file onto this window.");
            return;
        }
        if (picking) return;
        picking = true;
        CompletableFuture.supplyAsync(() -> {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                var filters = stack.mallocPointer(4);
                for (String f : new String[]{"*.png", "*.jpg", "*.jpeg", "*.bmp"}) filters.put(stack.UTF8(f));
                filters.flip();
                return TinyFileDialogs.tinyfd_openFileDialog("Choose a reference image", "", filters, "Images", false);
            }
        }, runnable -> new Thread(runnable, "architect-file-dialog").start()).whenComplete((path, error) ->
                MinecraftClient.getInstance().execute(() -> {
                    picking = false;
                    if (error != null) add("System: Could not open the dialog. Drag a file here instead.");
                    else if (path != null) upload(Path.of(path));
                }));
    }

    @Override
    public void filesDragged(List<Path> paths) {
        if (!paths.isEmpty()) upload(paths.get(0));
    }

    private void upload(Path file) {
        String caption = input.getText().strip();
        add("You: [image " + file.getFileName() + "] " + caption);
        if (!ai) {
            add("System: This server has no vision AI configured.");
            return;
        }
        input.setText("");
        MinecraftClient mc = MinecraftClient.getInstance();
        CompletableFuture.supplyAsync(() -> {
            try {
                return ImageLoader.load(file);
            } catch (Exception e) {
                throw new IllegalArgumentException(e.getMessage());
            }
        }).whenComplete((bytes, error) -> mc.execute(() -> {
            if (error != null) {
                add("System: " + (error.getCause() != null ? error.getCause().getMessage() : error.getMessage()));
                return;
            }
            if (mc.getNetworkHandler() == null) return;
            UUID id = UUID.randomUUID();
            int total = (bytes.length + ModPayloads.CHUNK - 1) / ModPayloads.CHUNK;
            for (int i = 0; i < total; i++) {
                byte[] part = Arrays.copyOfRange(bytes, i * ModPayloads.CHUNK,
                        Math.min(bytes.length, (i + 1) * ModPayloads.CHUNK));
                ClientPlayNetworking.send(new ModPayloads.ImageC2S(villager, id, i, total, caption, part));
            }
        }));
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            sendText();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        scroll = Math.max(0, scroll + (int) Math.signum(vertical) * 3);
        return true;
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
        super.renderBackground(context, mouseX, mouseY, delta);
        context.fill(left, top, left + panelWidth, top + panelHeight, 0xE0181418);
        context.fill(left, top, left + panelWidth, top + 16, 0xFF8E1F24);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        build.active = planId > 0;
        super.render(context, mouseX, mouseY, delta);
        context.drawTextWithShadow(textRenderer, title, left + 8, top + 4, 0xFFFFFF);

        List<OrderedText> lines = new ArrayList<>();
        for (String entry : LOG) lines.addAll(textRenderer.wrapLines(Text.literal(entry), panelWidth - 16));
        int rows = (panelHeight - 76) / 10;
        scroll = Math.min(scroll, Math.max(0, lines.size() - rows));
        int end = lines.size() - scroll;
        int y = top + 21;
        for (int i = Math.max(0, end - rows); i < end; i++, y += 10)
            context.drawTextWithShadow(textRenderer, lines.get(i), left + 8, y, 0xE8E8E8);
    }

    @Override
    public boolean shouldPause() { return false; }
}
