package com.kitkatvisuals.gui;

import com.kitkatvisuals.action.ActionStore;
import com.kitkatvisuals.action.QuickAction;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/** Редактор одного действия: название, тип, команда, клавиша, подтверждение лива, показ в инвентаре, цвет, иконка. */
public final class ActionEditScreen extends Screen {
    private static final int[] COLORS = {0xC83232, 0xD9822B, 0xD4B72A, 0x2FA85A, 0x1FA8B8, 0x2F6BD0, 0x7B4FD0, 0x6B7280};
    private static final String[] ICONS = {
            "minecraft:barrier", "minecraft:oak_door", "minecraft:iron_door", "minecraft:command_block", "minecraft:compass",
            "minecraft:ender_pearl", "minecraft:clock", "minecraft:paper", "minecraft:totem_of_undying", "minecraft:tnt",
            "minecraft:diamond_sword", "minecraft:golden_apple", "minecraft:nether_star", "minecraft:bell", "minecraft:redstone_torch"
    };
    private static final int ROW_H = 24;

    private record Hit(int x, int y, int w, int h, Runnable action) { }

    private final Screen parent;
    private final QuickAction original;   // null: новое действие
    private final QuickAction draft;
    private final List<Hit> hits = new ArrayList<>();
    private TextFieldWidget nameField;
    private TextFieldWidget cmdField;
    private boolean listening;
    private String error = "";
    private int px, py, pw, ph, fx, fw;

    public ActionEditScreen(Screen parent, QuickAction existing, QuickAction.Type newType) {
        super(Text.literal("Action"));
        this.parent = parent;
        this.original = existing;
        this.draft = existing != null ? existing.copy() : QuickAction.create(newType);
    }

    @Override
    protected void init() {
        pw = Math.min(320, width - 16);
        ph = 24 + 7 * ROW + 30;
        px = (width - pw) / 2;
        py = Math.max(6, (height - ph) / 2);
        fx = px + 12;
        fw = pw - 24;
        String name = nameField == null ? draft.name : nameField.getText();
        String cmd = cmdField == null ? draft.command : cmdField.getText();
        nameField = new TextFieldWidget(textRenderer, fx + 8, py + 24 + 6, fw - 16, 12, Text.empty());
        nameField.setDrawsBackground(false);
        nameField.setMaxLength(QuickAction.MAX_NAME);
        nameField.setText(name);
        cmdField = new TextFieldWidget(textRenderer, fx + 8, py + 24 + 3 * ROW + 6, fw - 16, 12, Text.empty());
        cmdField.setDrawsBackground(false);
        cmdField.setMaxLength(QuickAction.MAX_COMMAND);
        cmdField.setText(cmd);
        nameField.setFocused(false);
        cmdField.setFocused(false);
    }

    @Override
    public boolean shouldPause() { return false; }

    @Override
    public void close() {
        if (client != null) client.setScreen(parent);
    }

    // ---------------- действия ----------------

    private void switchType() {
        QuickAction.Type old = draft.type;
        QuickAction.Type next = old == QuickAction.Type.COMMAND ? QuickAction.Type.DISCONNECT : QuickAction.Type.COMMAND;
        // цвет и иконку по умолчанию подменяем, только если игрок их не менял
        if (draft.color == QuickAction.defaultColor(old)) draft.color = QuickAction.defaultColor(next);
        if (draft.icon == null || draft.icon.isBlank() || draft.icon.equals(QuickAction.defaultIcon(old))) draft.icon = QuickAction.defaultIcon(next);
        draft.type = next;
        nameField.setFocused(false);
        cmdField.setFocused(false);
    }

    private void cycleColor() {
        int i = 0;
        for (int k = 0; k < COLORS.length; k++) if (COLORS[k] == draft.color) i = k;
        draft.color = COLORS[(i + 1) % COLORS.length];
    }

    private void cycleIcon() {
        int i = -1;
        for (int k = 0; k < ICONS.length; k++) if (ICONS[k].equals(draft.icon)) i = k;
        draft.icon = ICONS[(i + 1) % ICONS.length];
    }

    private void save() {
        draft.name = nameField.getText().strip();
        draft.command = cmdField.getText().strip();
        if (draft.type == QuickAction.Type.COMMAND && draft.command.isEmpty()) {
            error = "Введите команду";
            return;
        }
        if (draft.type != QuickAction.Type.DISCONNECT) draft.confirm = false;
        if (draft.name.isEmpty()) draft.name = draft.type == QuickAction.Type.DISCONNECT ? "Лив" : draft.command.split(" ")[0].replaceFirst("^/", "");
        if (original == null) {
            if (!ActionStore.canAdd()) {
                error = "Достигнут лимит действий";
                return;
            }
            ActionStore.add(draft);
        } else {
            ActionStore.replace(original, draft);
        }
        ActionStore.save();
        close();
    }

    // ---------------- отрисовка ----------------

    @Override
    public void render(DrawContext ctx, int mx, int my, float delta) {
        renderBackground(ctx, mx, my, delta);
        hits.clear();
        Ui.rect(ctx, px, py, pw, ph, 8, Ui.BG);
        Ui.outline(ctx, px, py, pw, ph, 8, Ui.OUTLINE);
        Hud.text(ctx, original == null ? "Новое действие" : "Действие", px + 12, py + 8, Ui.TEXT);

        int y = py + 24;
        // название
        field(ctx, y, nameField, "Название");
        y += ROW;
        // тип
        String typeLabel = draft.type == QuickAction.Type.DISCONNECT ? "Тип: Лив с сервера" : "Тип: Команда";
        btn(ctx, mx, my, fx, y, fw, typeLabel, this::switchType);
        y += ROW;
        // команда или подтверждение лива
        if (draft.type == QuickAction.Type.COMMAND) {
            field(ctx, y, cmdField, "Команда (слэш необязателен)");
        } else {
            btn(ctx, mx, my, fx, y, fw, "Спрашивать перед ливом: " + (draft.confirm ? "да" : "нет"), () -> draft.confirm = !draft.confirm);
        }
        y += ROW;
        // клавиша
        String keyLabel = listening ? "Нажмите клавишу (Esc: снять)" : "Клавиша: " + ActionsScreen.keyName(draft.key);
        btn(ctx, mx, my, fx, y, fw, keyLabel, () -> listening = true);
        y += ROW;
        // инвентарь
        btn(ctx, mx, my, fx, y, fw, "Кнопка в инвентаре: " + (draft.inventory ? "да" : "нет"), () -> draft.inventory = !draft.inventory);
        y += ROW;
        // цвет и иконка
        int half = (fw - 4) / 2;
        btn(ctx, mx, my, fx, y, half, "Цвет", this::cycleColor);
        Ui.rect(ctx, fx + half - 18, y + 3, 12, 12, 3, 0xFF000000 | draft.color);
        btn(ctx, mx, my, fx + half + 4, y, half, "Иконка", this::cycleIcon);
        ctx.drawItem(draft.iconStack(), fx + half + 4 + half - 20, y + 1);
        y += ROW;
        // сохранить / отмена
        btn(ctx, mx, my, fx, y, half, "Сохранить", this::save);
        btn(ctx, mx, my, fx + half + 4, y, half, "Отмена", this::close);
        if (!error.isEmpty()) Hud.text(ctx, error, px + 12, py + ph - 14, 0xFFFF6B6B);
    }

    private void field(DrawContext ctx, int y, TextFieldWidget f, String placeholder) {
        Ui.rect(ctx, fx, y, fw, 20, 5, Ui.FIELD);
        Ui.outline(ctx, fx, y, fw, 20, 5, f.isFocused() ? Ui.ACCENT_LINE : Ui.OUTLINE);
        if (f.getText().isEmpty()) Hud.text(ctx, placeholder, fx + 8, y + 6, 0x77BEC3CD);
        f.setY(y + 6);
        f.render(ctx, 0, 0, 0f);
    }

    private void btn(DrawContext ctx, int mx, int my, int x, int y, int w, String label, Runnable action) {
        boolean hov = mx >= x && mx < x + w && my >= y && my < y + 20;
        Ui.rect(ctx, x, y, w, 20, 6, hov ? Ui.FIELD_HOVER : Ui.FIELD);
        Ui.outline(ctx, x, y, w, 20, 6, hov ? Ui.ACCENT_LINE : Ui.OUTLINE);
        String t = Ui.tr().trimToWidth(label, w - 28);
        Hud.text(ctx, t, x + (w - Hud.w(t)) / 2, y + 6, Ui.TEXT);
        hits.add(new Hit(x, y, w, 20, action));
    }

    // ---------------- ввод ----------------

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        listening = false;
        error = "";
        int nameY = py + 24;
        int cmdY = py + 24 + 2 * ROW;
        boolean inName = mx >= fx && mx < fx + fw && my >= nameY && my < nameY + 20;
        boolean inCmd = draft.type == QuickAction.Type.COMMAND && mx >= fx && mx < fx + fw && my >= cmdY && my < cmdY + 20;
        nameField.setFocused(inName);
        cmdField.setFocused(inCmd);
        if (inName) { nameField.mouseClicked(mx, my, button); return true; }
        if (inCmd) { cmdField.mouseClicked(mx, my, button); return true; }
        if (button == 0) {
            for (int i = hits.size() - 1; i >= 0; i--) {
                Hit h = hits.get(i);
                if (mx >= h.x() && mx < h.x() + h.w() && my >= h.y() && my < h.y() + h.h()) {
                    h.action().run();
                    return true;
                }
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (listening) {
            listening = false;
            draft.key = keyCode == GLFW.GLFW_KEY_ESCAPE ? -1 : keyCode;
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) return super.keyPressed(keyCode, scanCode, modifiers);
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            save();
            return true;
        }
        if (nameField.isFocused() && nameField.keyPressed(keyCode, scanCode, modifiers)) return true;
        if (cmdField.isFocused() && cmdField.keyPressed(keyCode, scanCode, modifiers)) return true;
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char chr, int modifiers) {
        if (listening) return true;
        if (nameField.isFocused() && nameField.charTyped(chr, modifiers)) return true;
        if (cmdField.isFocused() && cmdField.charTyped(chr, modifiers)) return true;
        return super.charTyped(chr, modifiers);
    }
}
