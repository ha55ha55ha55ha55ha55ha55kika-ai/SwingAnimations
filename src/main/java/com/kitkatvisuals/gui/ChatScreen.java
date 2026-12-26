package com.kitkatvisuals.gui;

import com.kitkatvisuals.link.FriendChat;
import com.kitkatvisuals.link.FriendLink;
import com.kitkatvisuals.phone.CallLink;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ConfirmLinkScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * КитКатГрам: тёмное окно с шапкой, слева поиск, заявки, друзья с аватарками и переключатели,
 * справа переписка с кнопками «Помощь» и «Звонок» и круглой кнопкой отправки.
 */
public final class ChatScreen extends Screen {
    private static final int ROW_H = 30;
    private static final int HEAD = 28;                 // высота шапки окна
    private static final int BG = 0xF2111216;
    private static final int PANEL = 0xFF1A1C22;
    private static final int HOVER = 0xFF23262E;
    private static final int LINE = 0x22FFFFFF;
    private static final int ACCENT = 0xFFE8323C;
    private static final int DIM = 0xFF8D919C;
    private static final int ONLINE = 0xFF3DD17A;
    private static final Identifier LOGO = Identifier.of("kitkatvisuals", "textures/gui/logo_small.png");

    private record Bubble(boolean mine, List<OrderedText> lines, int w, int h, String link) {}

    private record Button(int x, int y, int w, int h, Runnable action) {}

    private final Screen parent;
    private UUID selected;
    private TextFieldWidget input;
    private TextFieldWidget search;
    private String draft = "";
    private String query = "";
    private final List<Button> buttons = new ArrayList<>();

    private int px, py, pw, ph, listW;
    private float scroll, scrollTarget;     // пикселей вверх от самого низа (0 = читаем последние)
    private int listScroll;

    private List<Bubble> cache = List.of();
    private String cacheKey = "";
    private int cacheTotal;

    private ChatScreen(Screen parent, UUID selected) {
        super(Text.literal("KitKatGram"));
        this.parent = parent;
        this.selected = selected;
    }

    public static void open(MinecraftClient c, UUID friend) {
        c.setScreen(new ChatScreen(c.currentScreen, friend));
    }

    // ---------------------------------------------------------------- инициализация
    @Override
    protected void init() {
        if (input != null) draft = input.getText();
        pw = Math.min(width - 12, 500);
        ph = Math.min(height - 12, 300);
        px = (width - pw) / 2;
        py = (height - ph) / 2;
        listW = Math.max(110, Math.min(150, pw / 3));
        search = new TextFieldWidget(textRenderer, px + 14, py + HEAD + 10, listW - 24, 10, Text.empty());
        search.setDrawsBackground(false);
        search.setMaxLength(32);
        search.setPlaceholder(Text.literal("Поиск друга"));
        search.setText(query);
        input = new TextFieldWidget(textRenderer, px + listW + 18, py + ph - 21, pw - listW - 62, 10, Text.empty());
        input.setDrawsBackground(false);
        input.setMaxLength(FriendChat.MAX_LEN);
        input.setPlaceholder(Text.literal("Написать…"));
        input.setText(draft);
        input.setFocused(true);
        ensureSelection();
        FriendChat.setViewing(selected);
    }

    private void ensureSelection() {
        List<FriendLink.Friend> fl = sortedFriends();
        if (selected != null) {
            for (FriendLink.Friend f : FriendLink.friends()) if (f.id().equals(selected)) return;
        }
        if (fl.isEmpty()) return;
        selected = fl.get(0).id();      // первый: с непрочитанным, потом онлайн, потом по алфавиту
        FriendChat.setViewing(selected);
    }

    private List<FriendLink.Friend> sortedFriends() {
        String q = query.trim().toLowerCase(Locale.ROOT);
        List<FriendLink.Friend> l = new ArrayList<>(FriendLink.friends());
        l.removeIf(f -> !q.isEmpty() && !f.name().toLowerCase(Locale.ROOT).contains(q));
        l.sort(Comparator.<FriendLink.Friend>comparingInt(f -> FriendChat.unread(f.id()) > 0 ? 0 : 1)
                .thenComparingInt(f -> f.online() ? 0 : 1)
                .thenComparing(f -> f.name().toLowerCase(Locale.ROOT)));
        return l;
    }

    private FriendLink.Friend selectedFriend() {
        if (selected == null) return null;
        for (FriendLink.Friend f : FriendLink.friends()) if (f.id().equals(selected)) return f;
        return null;
    }

    private void select(UUID id) {
        if (id.equals(selected)) return;
        selected = id;
        scroll = scrollTarget = 0;
        FriendChat.status = "";
        FriendChat.setViewing(id);
    }

    // ---------------------------------------------------------------- отрисовка
    @Override
    public void render(DrawContext ctx, int mx, int my, float delta) {
        renderBackground(ctx, mx, my, 0f);
        buttons.clear();
        query = search.getText();
        ensureSelection();
        if (selected != null) FriendChat.markRead(selected);

        Ui.shadow(ctx, px, py, pw, ph, 12);
        Ui.rect(ctx, px, py, pw, ph, 12, BG);
        Ui.outline(ctx, px, py, pw, ph, 12, LINE);
        ctx.drawTexture(RenderLayer::getGuiTextured, LOGO, px + 10, py + 8, 0f, 0f, 17, 12, 128, 92, 128, 92);
        text(ctx, "KitKatVisuals", px + 33, py + 10, 0xFFFFFFFF);
        text(ctx, "Мессенджер", px + 38 + textRenderer.getWidth("KitKatVisuals"), py + 10, DIM);
        button(ctx, mx, my, px + pw - 24, py + 5, 18, 18, "x", PANEL, this::close);
        ctx.fill(px, py + HEAD, px + pw, py + HEAD + 1, LINE);
        ctx.fill(px + listW, py + HEAD, px + listW + 1, py + ph, LINE);

        drawSidebar(ctx, mx, my, delta);

        int x0 = px + listW + 8;
        int x1 = px + pw - 8;
        FriendLink.Friend f = selectedFriend();
        if (!FriendLink.linkReady()) {
            hint(ctx, x0, x1, "Чат работает через реле. Включи модуль ClientLink (HTTP-реле) и зайди на сервер.");
        } else if (f == null) {
            hint(ctx, x0, x1, "Пока нет друзей. Добавь: /friend add <ник> (игрок должен быть онлайн с модом).");
        } else {
            drawConversation(ctx, mx, my, delta, f, x0, x1);
        }
    }

    private void drawSidebar(DrawContext ctx, int mx, int my, float delta) {
        int x = px + 6;
        int w = listW - 12;
        Ui.rect(ctx, x, py + HEAD + 6, w, 18, 6, PANEL);
        search.render(ctx, mx, my, delta);

        int y = py + HEAD + 28;
        List<FriendLink.Request> pending = FriendLink.pendingRequests();
        if (!pending.isEmpty()) {
            FriendLink.Request r = pending.get(0);
            Ui.rect(ctx, x, y, w, 26, 6, 0xFF2A1B1E);
            text(ctx, trim("Заявка: " + r.name(), w - 46), x + 6, y + 9, 0xFFFFFFFF);
            button(ctx, mx, my, x + w - 38, y + 5, 16, 16, "+", 0xFF2E9E57, () -> FriendLink.respond(client, r.name(), true));
            button(ctx, mx, my, x + w - 19, y + 5, 16, 16, "-", ACCENT, () -> FriendLink.respond(client, r.name(), false));
            y += 30;
        }

        int bottom = py + ph - 36;
        List<FriendLink.Friend> friends = sortedFriends();
        int max = Math.max(0, friends.size() * ROW_H - (bottom - y));
        listScroll = Math.max(0, Math.min(listScroll, max));
        ctx.enableScissor(px, y, px + listW, bottom);
        for (int i = 0; i < friends.size(); i++) {
            FriendLink.Friend f = friends.get(i);
            int ry = y + i * ROW_H - listScroll;
            if (ry + ROW_H < y || ry > bottom) continue;
            boolean sel = f.id().equals(selected);
            boolean hover = mx >= x && mx < x + w && my >= Math.max(ry, y) && my < Math.min(ry + ROW_H - 2, bottom);
            if (sel) Ui.rect(ctx, x, ry, w, ROW_H - 2, 8, 0xFF1E3328);
            else if (hover) Ui.rect(ctx, x, ry, w, ROW_H - 2, 8, HOVER);
            avatar(ctx, f, x + 4, ry + 4, 20);
            ctx.fill(x + 20, ry + 20, x + 26, ry + 26, BG);
            ctx.fill(x + 21, ry + 21, x + 25, ry + 25, f.online() ? ONLINE : 0xFF5C606B);
            int unread = FriendChat.unread(f.id());
            int room = w - 34 - (unread > 0 ? 16 : 0);
            text(ctx, trim(f.name(), room), x + 30, ry + 5, 0xFFFFFFFF);
            List<FriendChat.Msg> h = FriendChat.history(f.id());
            String sub = !h.isEmpty() ? h.get(h.size() - 1).text()
                    : f.online() ? (f.anarchy().isEmpty() ? "в сети" : f.anarchy()) : "не в сети";
            text(ctx, trim(sub, room), x + 30, ry + 16, DIM);
            if (unread > 0) {
                String n = unread > 9 ? "9+" : String.valueOf(unread);
                int bw = textRenderer.getWidth(n) + 6;
                Ui.rect(ctx, x + w - bw - 4, ry + 8, bw, 12, 6, ACCENT);
                text(ctx, n, x + w - bw - 1, ry + 10, 0xFFFFFFFF);
            }
            int top = Math.max(ry, y);
            int hh = Math.min(ry + ROW_H - 2, bottom) - top;
            if (hh > 0) buttons.add(new Button(x, top, w, hh, () -> select(f.id())));
        }
        ctx.disableScissor();

        ctx.fill(px + 6, bottom + 2, px + listW - 6, bottom + 3, LINE);
        boolean notify = FriendChat.notifyEnabled();
        boolean sound = FriendChat.soundEnabled();
        toggle(ctx, x, bottom + 7, w, "Уведомления", notify, () -> FriendChat.setPrefs(!notify, sound));
        toggle(ctx, x, bottom + 21, w, "Звук сообщений", sound, () -> FriendChat.setPrefs(notify, !sound));
    }

    private void toggle(DrawContext ctx, int x, int y, int w, String label, boolean on, Runnable action) {
        Ui.rect(ctx, x, y, 20, 11, 5, on ? ACCENT : 0xFF3A3D46);
        Ui.rect(ctx, x + (on ? 11 : 2), y + 2, 7, 7, 3, 0xFFFFFFFF);
        text(ctx, trim(label, w - 26), x + 25, y + 2, 0xFFD8DAE0);
        buttons.add(new Button(x, y, w, 12, action));
    }

    /** Голова из скина (если друг есть в TAB этого сервера), иначе цветная плитка с первой буквой. */
    private void avatar(DrawContext ctx, FriendLink.Friend f, int x, int y, int size) {
        PlayerListEntry e = client.getNetworkHandler() == null ? null : client.getNetworkHandler().getPlayerListEntry(f.id());
        if (e != null) {
            Identifier tex = e.getSkinTextures().texture();
            ctx.drawTexture(RenderLayer::getGuiTextured, tex, x, y, 8f, 8f, size, size, 8, 8, 64, 64);
            ctx.drawTexture(RenderLayer::getGuiTextured, tex, x, y, 40f, 8f, size, size, 8, 8, 64, 64);
        } else {
            Ui.rect(ctx, x, y, size, size, 5, 0xFF000000 | FriendLink.colorFor(f.name()));
            String c = f.name().isEmpty() ? "?" : f.name().substring(0, 1).toUpperCase(Locale.ROOT);
            text(ctx, c, x + (size - textRenderer.getWidth(c)) / 2, y + (size - 8) / 2, 0xFF101014);
        }
    }

    private void hint(DrawContext ctx, int x0, int x1, String s) {
        List<OrderedText> lines = textRenderer.wrapLines(Text.literal(s), x1 - x0 - 16);
        int y = py + ph / 2 - lines.size() * 5;
        for (OrderedText l : lines) {
            ctx.drawText(textRenderer, l, x0 + 8, y, DIM, false);
            y += 10;
        }
    }

    private void drawConversation(DrawContext ctx, int mx, int my, float delta, FriendLink.Friend f, int x0, int x1) {
        TextRenderer tr = textRenderer;
        int hy = py + HEAD + 6;
        avatar(ctx, f, x0, hy, 22);
        int room = x1 - x0 - 28 - 104;
        text(ctx, trim(f.name(), room), x0 + 28, hy + 2, 0xFFFFFFFF);
        String st = f.online() ? "в сети" + (f.anarchy().isEmpty() ? "" : " · " + f.anarchy()) : "не в сети";
        text(ctx, trim(st, room), x0 + 28, hy + 13, f.online() ? ONLINE : DIM);
        button(ctx, mx, my, x1 - 100, hy + 3, 48, 16, "Помощь", PANEL, () -> FriendChat.sendHelp(client));
        button(ctx, mx, my, x1 - 48, hy + 3, 48, 16, "Звонок", PANEL, () -> {
            String link = CallLink.create(new SecureRandom());
            FriendChat.send(client, f, "Звонок: " + link, false);
            ConfirmLinkScreen.open(this, link);
        });
        ctx.fill(px + listW + 1, hy + 27, px + pw, hy + 28, LINE);

        int top = hy + 32;
        int bottom = py + ph - 34;
        int maxBubble = Math.max(60, (int) ((x1 - x0) * 0.75f));
        layout(f.id(), maxBubble - 14);
        float maxScroll = Math.max(0, cacheTotal - (bottom - top));
        scrollTarget = Math.max(0, Math.min(scrollTarget, maxScroll));
        scroll += (scrollTarget - scroll) * 0.4f;
        if (Math.abs(scrollTarget - scroll) < 0.4f) scroll = scrollTarget;

        ctx.enableScissor(x0, top, x1, bottom);
        float yy = bottom + scroll;
        for (int i = cache.size() - 1; i >= 0; i--) {
            Bubble b = cache.get(i);
            yy -= b.h() + 4;
            int by = Math.round(yy);
            if (by + b.h() < top) break;
            if (by > bottom) continue;
            int bx = b.mine() ? x1 - 2 - b.w() : x0 + 2;
            Ui.rect(ctx, bx, by, b.w(), b.h(), 8, b.mine() ? 0xFF8C222A : PANEL);
            int ty = by + 5;
            for (OrderedText line : b.lines()) {
                ctx.drawText(tr, line, bx + 7, ty, b.link() != null ? 0xFF8EC5FF : 0xFFF0F1F4, false);
                ty += 10;
            }
            int cy = Math.max(by, top);
            int ch = Math.min(by + b.h(), bottom) - cy;
            if (b.link() != null && ch > 0) buttons.add(new Button(bx, cy, b.w(), ch, () -> ConfirmLinkScreen.open(this, b.link())));
        }
        ctx.disableScissor();
        if (cache.isEmpty()) {
            String s = "Напиши " + f.name() + " первым!";
            text(ctx, trim(s, x1 - x0), x0 + Math.max(0, (x1 - x0 - tr.getWidth(s)) / 2), (top + bottom) / 2, DIM);
        }
        if (!FriendChat.status.isEmpty()) text(ctx, trim(FriendChat.status, x1 - x0), x0 + 2, bottom - 9, 0xFFFF6B6B);

        Ui.rect(ctx, x0, py + ph - 27, x1 - x0, 22, 10, PANEL);
        Ui.outline(ctx, x0, py + ph - 27, x1 - x0, 22, 10, input.isFocused() ? ACCENT : LINE);
        input.render(ctx, mx, my, delta);
        button(ctx, mx, my, x1 - 22, py + ph - 25, 18, 18, ">", ACCENT, this::sendCurrent);
    }

    private void button(DrawContext ctx, int mx, int my, int x, int y, int w, int h, String label, int color, Runnable action) {
        boolean hover = mx >= x && mx < x + w && my >= y && my < y + h;
        Ui.rect(ctx, x, y, w, h, Math.min(8, h / 2), color);
        if (hover) Ui.rect(ctx, x, y, w, h, Math.min(8, h / 2), 0x22FFFFFF);
        text(ctx, label, x + (w - textRenderer.getWidth(label)) / 2, y + (h - 8) / 2, 0xFFFFFFFF);
        buttons.add(new Button(x, y, w, h, action));
    }

    private void text(DrawContext ctx, String s, int x, int y, int color) {
        ctx.drawText(textRenderer, s, x, y, color, false);
    }

    private String trim(String s, int w) {
        return textRenderer.trimToWidth(s, Math.max(0, w));
    }

    /** Переразбивает сообщения на строки, только если поменялся диалог, число сообщений или ширина. */
    private void layout(UUID id, int textW) {
        List<FriendChat.Msg> hist = FriendChat.history(id);
        String key = id + "|" + hist.size() + "|" + textW + "|" + (hist.isEmpty() ? 0 : hist.get(hist.size() - 1).ts());
        if (key.equals(cacheKey)) return;
        cacheKey = key;
        List<Bubble> out = new ArrayList<>(hist.size());
        int total = 0;
        for (FriendChat.Msg m : hist) {
            String link = CallLink.find(m.text());
            List<OrderedText> lines = textRenderer.wrapLines(Text.literal(link != null ? "Звонок: нажми, чтобы войти" : m.text()), textW);
            int w = 0;
            for (OrderedText l : lines) w = Math.max(w, textRenderer.getWidth(l));
            int h = lines.size() * 10 + 8;
            out.add(new Bubble(m.mine(), lines, w + 14, h, link));
            total += h + 4;
        }
        cache = out;
        cacheTotal = total;
    }

    // ---------------------------------------------------------------- ввод
    private void sendCurrent() {
        FriendLink.Friend f = selectedFriend();
        String t = input.getText();
        if (f == null || t.isBlank()) return;
        FriendChat.send(MinecraftClient.getInstance(), f, t, false);
        input.setText("");
        scrollTarget = 0;
    }

    private void focus(boolean onSearch) {
        search.setFocused(onSearch);
        input.setFocused(!onSearch);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button != 0) return super.mouseClicked(mx, my, button);
        for (Button b : buttons) {
            if (mx >= b.x() && mx < b.x() + b.w() && my >= b.y() && my < b.y() + b.h()) {
                b.action().run();
                return true;
            }
        }
        focus(mx < px + listW && my >= py + HEAD && my < py + HEAD + 26);
        (search.isFocused() ? search : input).mouseClicked(mx, my, button);
        return true;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double horizontal, double vertical) {
        if (mx < px + listW) listScroll -= (int) (vertical * ROW_H);
        else scrollTarget += (float) (vertical * 24);
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            close();
            return true;
        }
        if (input.isFocused() && (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER)) {
            sendCurrent();
            return true;
        }
        if ((search.isFocused() ? search : input).keyPressed(keyCode, scanCode, modifiers)) return true;
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char chr, int modifiers) {
        return (search.isFocused() ? search : input).charTyped(chr, modifiers);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    @Override
    public void removed() {
        FriendChat.setViewing(null);
    }

    @Override
    public void close() {
        if (client != null) client.setScreen(parent);
    }
}
