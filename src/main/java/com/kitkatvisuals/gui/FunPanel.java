package com.kitkatvisuals.gui;

import com.kitkatvisuals.fun.DebuffTrial;
import com.kitkatvisuals.fun.FunGame;
import com.kitkatvisuals.fun.FunStats;
import com.kitkatvisuals.fun.GuessGame;
import com.kitkatvisuals.fun.ItemDump;
import com.kitkatvisuals.fun.MagicBall;
import com.kitkatvisuals.fun.Titles;
import com.kitkatvisuals.link.TitleRelay;
import com.kitkatvisuals.render.Batch;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;

/**
 * Содержимое вкладки Fun: внутри своя маленькая навигация по страницам (Рулетка, Шар, Испытание, Угадай,
 * Статы), всё рисуется теми же стеклянными примитивами, что и остальной ClickGUI. Никакого чата —
 * весь вывод только в панели. Логика каждой игры живёт в своём классе пакета fun, здесь только отрисовка.
 */
public final class FunPanel {
    private enum Page { CASE, ROULETTE, BALL, DEBUFF, GUESS, STATS, ADMIN }

    private static Page page = Page.ROULETTE;
    /** Вкладка «Кейс» открывается сама один раз за игру, когда впервые появляется (сервер с holyworld). */
    private static boolean caseAutoOpened;

    private static final int C_RED = 0xFFE23B4E;
    private static final int C_GREEN = 0xFF2FD07A;
    private static final int TABH = 20;
    private static final int[] STEPS = {-10, -1, 1, 10};

    private record Hit(int x, int y, int w, int h, Runnable action) { }

    private final List<Hit> hits = new ArrayList<>();

    private static Text tr(String key, String fallback, Object... args) {
        return Text.translatableWithFallback("kitkatvisuals.fun." + key, fallback, args);
    }

    private static boolean in(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    // ---------------- маршрутизация ----------------

    public void render(DrawContext ctx, int x, int y, int w, int h, int mx, int my, int rgb) {
        hits.clear();
        boolean caseOn = Titles.available();
        if (caseOn && !caseAutoOpened) {
            caseAutoOpened = true;
            page = Page.CASE;
        }
        if (!caseOn && page == Page.CASE) page = Page.ROULETTE;
        if (page == Page.ADMIN && !TitleRelay.isAdmin()) page = caseOn ? Page.CASE : Page.ROULETTE;
        int cy = drawSubTabs(ctx, x, y, w, mx, my, rgb);
        int ch = h - (cy - y);
        switch (page) {
            case CASE -> renderCase(ctx, x, cy, w, ch, mx, my, rgb);
            case ROULETTE -> renderRoulette(ctx, x, cy, w, ch, mx, my, rgb);
            case BALL -> renderBall(ctx, x, cy, w, ch, mx, my, rgb);
            case DEBUFF -> renderDebuff(ctx, x, cy, w, ch, mx, my, rgb);
            case GUESS -> renderGuess(ctx, x, cy, w, ch, mx, my, rgb);
            case STATS -> renderStats(ctx, x, cy, w, ch);
            case ADMIN -> renderAdmin(ctx, x, cy, w, ch, mx, my, rgb);
        }
    }

    public boolean click(double mx, double my) {
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit hit = hits.get(i);
            if (mx >= hit.x() && mx < hit.x() + hit.w() && my >= hit.y() && my < hit.y() + hit.h()) {
                MinecraftClient mc = MinecraftClient.getInstance();
                if (mc != null) mc.getSoundManager().play(PositionedSoundInstance.master(SoundEvents.UI_BUTTON_CLICK, 0.6f));
                hit.action().run();
                return true;
            }
        }
        return false;
    }

    private int drawSubTabs(DrawContext ctx, int x, int y, int w, int mx, int my, int rgb) {
        String[] keys = {"tab.case", "tab.roulette", "tab.ball", "tab.debuff", "tab.guess", "tab.stats", "tab.admin"};
        String[] fallback = {"Case", "Roulette", "8-Ball", "Trial", "Guess", "Stats", "Admin"};
        List<Page> pages = new ArrayList<>();
        for (Page p : Page.values()) {
            if (p == Page.CASE && !Titles.available()) continue; // кейс только на серверах с holyworld
            if (p == Page.ADMIN && !TitleRelay.isAdmin()) continue; // админ-вкладка только с принятым реле ключом
            pages.add(p);
        }
        int gap = 4;
        int bw = (w - gap * (pages.size() - 1)) / pages.size();
        for (int i = 0; i < pages.size(); i++) {
            Page p = pages.get(i);
            int bx = x + i * (bw + gap);
            boolean sel = p == page;
            boolean hov = !sel && in(mx, my, bx, y, bw, TABH);
            Ui.rect(ctx, bx, y, bw, TABH, 6, sel ? Batch.argb(rgb, 0.34f) : Batch.argb(0xFFFFFF, hov ? 0.12f : 0.06f));
            Text label = tr(keys[p.ordinal()], fallback[p.ordinal()]);
            Hud.text(ctx, label, bx + (bw - Hud.w(label)) / 2, y + (TABH - 8) / 2, sel ? Ui.TEXT : Ui.TEXT_DIM);
            hits.add(new Hit(bx, y, bw, TABH, () -> page = p));
        }
        return y + TABH + 6;
    }

    // ---------------- Админ: выдача титулов ----------------

    private static int adminSel;
    private static int adminPageNo;
    private static final int ADMIN_ROWS = 6, ADMIN_ROW_H = 17;

    private void renderAdmin(DrawContext ctx, int x, int y, int w, int h, int mx, int my, int rgb) {
        List<TitleRelay.Target> targets = TitleRelay.targets();
        if (targets.isEmpty()) {
            Hud.text(ctx, tr("admin.none", "No players to choose from."), x + 2, y + 4, Ui.TEXT_DIM);
            return;
        }
        int pages = (targets.size() + ADMIN_ROWS - 1) / ADMIN_ROWS;
        adminPageNo = Math.max(0, Math.min(adminPageNo, pages - 1));
        adminSel = Math.max(0, Math.min(adminSel, targets.size() - 1));
        TitleRelay.Target sel = targets.get(adminSel);

        int lw = Math.max(90, w * 2 / 5);
        int gap = 6;
        int rx = x + lw + gap, rw = w - lw - gap;

        Hud.text(ctx, tr("admin.players", "Players"), x + 2, y, Ui.TEXT_DIM);
        for (int i = 0; i < ADMIN_ROWS; i++) {
            int idx = adminPageNo * ADMIN_ROWS + i;
            if (idx >= targets.size()) break;
            TitleRelay.Target t = targets.get(idx);
            int ry = y + 12 + i * ADMIN_ROW_H;
            boolean on = idx == adminSel;
            boolean hov = in(mx, my, x, ry, lw, ADMIN_ROW_H - 2);
            Ui.rect(ctx, x, ry, lw, ADMIN_ROW_H - 2, 5, on ? Batch.argb(rgb, 0.34f) : Batch.argb(0xFFFFFF, hov ? 0.14f : 0.06f));
            String nm = Ui.tr().trimToWidth(t.name(), lw - 10);
            Hud.text(ctx, nm, x + 5, ry + 4, on ? Ui.TEXT : Ui.TEXT_DIM);
            hits.add(new Hit(x, ry, lw, ADMIN_ROW_H - 2, () -> adminSel = idx));
        }
        if (pages > 1) {
            int py = y + 12 + ADMIN_ROWS * ADMIN_ROW_H + 2;
            int bw = 24;
            Ui.rect(ctx, x, py, bw, 14, 5, Batch.argb(0xFFFFFF, in(mx, my, x, py, bw, 14) ? 0.16f : 0.08f));
            Hud.text(ctx, "<", x + 9, py + 3, Ui.TEXT);
            hits.add(new Hit(x, py, bw, 14, () -> adminPageNo = Math.max(0, adminPageNo - 1)));
            String pg = (adminPageNo + 1) + "/" + pages;
            Hud.text(ctx, pg, x + bw + (lw - 2 * bw - Hud.w(pg)) / 2, py + 3, Ui.TEXT_DIM);
            int nx = x + lw - bw;
            Ui.rect(ctx, nx, py, bw, 14, 5, Batch.argb(0xFFFFFF, in(mx, my, nx, py, bw, 14) ? 0.16f : 0.08f));
            Hud.text(ctx, ">", nx + 9, py + 3, Ui.TEXT);
            hits.add(new Hit(nx, py, bw, 14, () -> adminPageNo = Math.min(pages - 1, adminPageNo + 1)));
        }

        Text head = tr("admin.titles_for", "Titles for %s", sel.name());
        Hud.text(ctx, Ui.tr().trimToWidth(head.getString(), rw - 4), rx + 2, y, Ui.TEXT_DIM);
        for (int i = 0; i < Titles.ALL.size(); i++) {
            Titles.Def d = Titles.ALL.get(i);
            int ry = y + 12 + i * ADMIN_ROW_H;
            boolean has = TitleRelay.has(sel.name(), d.id());
            boolean hov = in(mx, my, rx, ry, rw, ADMIN_ROW_H - 2);
            Ui.rect(ctx, rx, ry, rw, ADMIN_ROW_H - 2, 5, has ? Batch.argb(0x2FD07A, hov ? 0.30f : 0.20f) : Batch.argb(0xFFFFFF, hov ? 0.14f : 0.06f));
            Hud.text(ctx, d.text(), rx + 6, ry + 4, 0xFFFFFFFF);
            Text mark = has ? tr("admin.given", "given") : tr("admin.give", "give");
            Hud.textRight(ctx, mark, rx + rw - 6, ry + 4, has ? C_GREEN : Ui.TEXT_DIM);
            hits.add(new Hit(rx, ry, rw, ADMIN_ROW_H - 2, () -> TitleRelay.grant(sel.name(), sel.id(), d.id(), !has)));
        }
        String st = TitleRelay.status;
        if (!st.isEmpty()) {
            int sy = y + 12 + ADMIN_ROWS * ADMIN_ROW_H + 22;
            Hud.text(ctx, Ui.tr().trimToWidth(st, w - 4), x + 2, sy, TitleRelay.statusOk ? C_GREEN : C_RED);
        }
    }

    // ---------------- Кейс с титулами ----------------

    private void renderCase(DrawContext ctx, int x, int y, int w, int h, int mx, int my, int rgb) {
        int info = 20, strip = 40, btn = 24, chances = 3 * 12, stat = 20;
        int total = info + 6 + strip + 6 + btn + 5 + stat + 6 + chances;
        int top = y + Math.max(0, (h - total) / 3);

        // верхняя строка: цена и сколько титулов собрано
        Text price = tr("case.price", "Price: %s", Titles.PAY_AMOUNT);
        int pw = Hud.w(price) + 16;
        Ui.rect(ctx, x, top, pw, 20, 6, Batch.argb(0xFFD54F, 0.16f));
        Hud.text(ctx, price, x + 8, top + 6, 0xFFFFD54F);
        Text have = tr("case.have", "Titles: %s/%s", Titles.ownedCount(), Titles.ALL.size());
        Hud.textRight(ctx, have, x + w - 2, top + 6, Ui.TEXT_DIM);

        // лента
        int sy = top + info + 6;
        drawCaseStrip(ctx, x, sy, w);

        // кнопка
        int by = sy + strip + 6;
        Titles.Phase ph = Titles.phase;
        boolean locked = ph != Titles.Phase.IDLE;
        boolean hov = !locked && in(mx, my, x, by, w, btn);
        Text label;
        if (ph == Titles.Phase.PAYING) label = tr("case.paying_btn", "Paying...");
        else if (ph == Titles.Phase.SPINNING) label = tr("case.spinning", "Opening...");
        else label = tr("case.open", "OPEN CASE (%s)", Titles.PAY_AMOUNT);
        if (locked) {
            Ui.rect(ctx, x, by, w, btn, 7, Batch.argb(0xFFFFFF, 0.06f));
        } else {
            Ui.rect(ctx, x, by, w, btn, 7, Batch.argb(rgb, hov ? 0.56f : 0.38f));
            Ui.outline(ctx, x, by, w, btn, 7, Batch.argb(rgb, hov ? 0.9f : 0.5f));
            hits.add(new Hit(x, by, w, btn, Titles::open));
        }
        Hud.text(ctx, label, x + (w - Hud.w(label)) / 2, by + (btn - 8) / 2, locked ? Ui.TEXT_DIM : Ui.TEXT);

        // статус
        Text st = Titles.status != null ? Titles.status
                : tr("case.hint", "Pay %s to %s: a random title drops. Others with the mod see it next to your nick.", Titles.PAY_AMOUNT, Titles.PAY_TARGET);
        int stColor = Titles.status != null ? Titles.statusColor : Ui.TEXT_DIM;
        List<OrderedText> lines = Ui.tr().wrapLines(Hud.t(st), w);
        int ly = by + btn + 5;
        for (int i = 0; i < Math.min(2, lines.size()); i++) {
            ctx.drawText(Ui.tr(), lines.get(i), x + 2, ly + i * 10, stColor, false);
        }

        // шансы
        int cy = ly + stat + 6;
        int colW = w / 2;
        int tw = Titles.totalWeight();
        for (int i = 0; i < Titles.ALL.size(); i++) {
            Titles.Def d = Titles.ALL.get(i);
            int cx = x + (i % 2) * colW;
            int rowY = cy + (i / 2) * 12;
            boolean own = Titles.owns(d.id());
            Hud.text(ctx, d.text(), cx + 2, rowY, 0xFFFFFFFF);
            String pct = Math.round(d.weight() * 100f / tw) + "%";
            int nameW = Hud.w(d.text());
            Hud.text(ctx, pct, cx + 2 + nameW + 6, rowY, own ? C_GREEN : Ui.TEXT_DIM);
        }
    }

    private void drawCaseStrip(DrawContext ctx, int x, int y, int w) {
        Ui.rect(ctx, x, y, w, 40, 8, 0x99000000);
        Ui.outline(ctx, x, y, w, 40, 8, Ui.OUTLINE);

        int vx = x + 3, vw = w - 6;
        int cx = x + w / 2;
        float p = Titles.pointer();
        Titles.Def[] strip = Titles.strip;
        int first = Math.max(0, (int) Math.floor((p - (cx - vx)) / Titles.PITCH) - 1);
        int last = Math.min(strip.length - 1, (int) Math.ceil((p + (vx + vw - cx)) / Titles.PITCH) + 1);
        int under = (int) Math.floor(p / Titles.PITCH);

        ctx.enableScissor(vx, y + 2, vx + vw, y + 38);
        for (int k = first; k <= last; k++) {
            int tx = Math.round(cx + k * Titles.PITCH + (Titles.PITCH - Titles.TILE) / 2f - p);
            Ui.rect(ctx, tx, y + 4, Titles.TILE, 32, 5, Batch.argb(0xFFFFFF, 0.08f));
            Text name = strip[k].text();
            Hud.text(ctx, name, tx + (Titles.TILE - Hud.w(name)) / 2, y + 16, 0xFFFFFFFF);
            if (Titles.phase == Titles.Phase.IDLE && k == under) Ui.outline(ctx, tx - 1, y + 3, Titles.TILE + 2, 34, 5, 0xCCFFFFFF);
        }
        for (int i = 0; i < 6; i++) { // затемнение по краям
            int a = 0x78 * (5 - i) / 5;
            ctx.fill(vx + i * 4, y + 2, vx + i * 4 + 4, y + 38, a << 24);
            ctx.fill(vx + vw - i * 4 - 4, y + 2, vx + vw - i * 4, y + 38, a << 24);
        }
        ctx.fill(cx - 1, y + 1, cx + 1, y + 39, 0xFFFFFFFF); // указатель
        ctx.fill(cx - 4, y + 1, cx + 4, y + 3, 0xFFFFFFFF);
        ctx.fill(cx - 4, y + 37, cx + 4, y + 39, 0xFFFFFFFF);
        ctx.disableScissor();
    }

    // ---------------- Рулетка ----------------

    private void renderRoulette(DrawContext ctx, int x, int y, int w, int h, int mx, int my, int rgb) {
        int info = 20, strip = 40, hist = 12, ctrl = 20, btn = 24, stat = 20;
        int total = info + 6 + strip + 6 + hist + 6 + ctrl + 6 + btn + 4 + btn + 5 + stat;
        int top = y + Math.max(0, (h - total) / 3);

        drawChanceInfo(ctx, x, top, w);
        int sy = top + info + 6;
        drawStrip(ctx, x, sy, w);
        int hy = sy + strip + 6;
        drawHistory(ctx, x, hy);
        int cy = hy + hist + 6;
        drawChanceControls(ctx, x, cy, w, mx, my);
        int ty = cy + ctrl + 6;
        drawDeposit(ctx, x, ty, w, mx, my, rgb, btn);
        int half = (w - 4) / 2; // вторая строка: слева предметы, справа деньги
        drawDepositItems(ctx, x, ty + btn + 4, half, mx, my, rgb, btn);
        drawDepositMoney(ctx, x + half + 4, ty + btn + 4, w - half - 4, mx, my, rgb, btn);
        drawStatusLine(ctx, x, ty + btn + 4 + btn + 5, w, FunGame.status,
                tr("hint", "Green = you live. Red = /%s.", FunGame.COMMAND).getString(), FunGame.statusColor);
    }

    private void drawChanceInfo(DrawContext ctx, int x, int y, int w) {
        Text chance = tr("chance", "Death chance: %s%%", FunGame.deathChance);
        int bw = Hud.w(chance) + 16;
        Ui.rect(ctx, x, y, bw, 20, 6, Batch.argb(C_RED & 0xFFFFFF, 0.18f));
        Hud.text(ctx, chance, x + 8, y + 6, C_RED);

        Text esc = tr("escalation", "Escalation");
        int ew = Hud.w(esc) + 28;
        int ex = x + w - ew;
        boolean on = FunGame.escalation;
        Ui.rect(ctx, ex, y, ew, 20, 6, on ? Batch.argb(0xFF8BB9FF, 0.30f) : Batch.argb(0xFFFFFF, 0.06f));
        Hud.text(ctx, esc, ex + 8, y + 6, on ? Ui.ACCENT : Ui.TEXT_DIM);
        int swW = 14, swH = 9;
        int sx = ex + ew - 8 - swW, sy2 = y + (20 - swH) / 2;
        Ui.rect(ctx, sx, sy2, swW, swH, 4, on ? Ui.ACCENT : Ui.SWITCH_OFF);
        Ui.rect(ctx, on ? sx + swW - swH + 1 : sx + 1, sy2 + 1, swH - 2, swH - 2, 3, 0xFFFFFFFF);
        hits.add(new Hit(ex, y, ew, 20, FunGame::toggleEscalation));
    }

    private void drawStrip(DrawContext ctx, int x, int y, int w) {
        Ui.rect(ctx, x, y, w, 40, 8, 0x99000000);
        Ui.outline(ctx, x, y, w, 40, 8, Ui.OUTLINE);

        int vx = x + 3, vw = w - 6;
        int cx = x + w / 2;
        float p = FunGame.pointer();
        FunGame.Color[] strip = FunGame.strip;
        int first = Math.max(0, (int) Math.floor((p - (cx - vx)) / FunGame.PITCH) - 1);
        int last = Math.min(strip.length - 1, (int) Math.ceil((p + (vx + vw - cx)) / FunGame.PITCH) + 1);
        int under = (int) Math.floor(p / FunGame.PITCH);

        ctx.enableScissor(vx, y + 2, vx + vw, y + 38);
        for (int k = first; k <= last; k++) {
            int tx = Math.round(cx + k * FunGame.PITCH + (FunGame.PITCH - FunGame.TILE) / 2f - p);
            int color = strip[k] == FunGame.Color.DEAD ? C_RED : C_GREEN;
            Ui.rect(ctx, tx, y + 4, FunGame.TILE, 32, 5, color);
            if (!FunGame.spinning && k == under) Ui.outline(ctx, tx - 1, y + 3, FunGame.TILE + 2, 34, 5, 0xCCFFFFFF);
        }
        for (int i = 0; i < 6; i++) { // затемнение по краям
            int a = 0x78 * (5 - i) / 5;
            ctx.fill(vx + i * 4, y + 2, vx + i * 4 + 4, y + 38, a << 24);
            ctx.fill(vx + vw - i * 4 - 4, y + 2, vx + vw - i * 4, y + 38, a << 24);
        }
        ctx.fill(cx - 1, y + 1, cx + 1, y + 39, 0xFFFFFFFF); // указатель
        ctx.fill(cx - 4, y + 1, cx + 4, y + 3, 0xFFFFFFFF);
        ctx.fill(cx - 4, y + 37, cx + 4, y + 39, 0xFFFFFFFF);
        ctx.disableScissor();
    }

    private void drawHistory(DrawContext ctx, int x, int y) {
        Text label = tr("history", "History");
        Hud.text(ctx, label, x + 2, y + 2, Ui.TEXT_DIM);
        int hx = x + Hud.w(label) + 10;
        if (FunGame.history.isEmpty()) {
            Hud.text(ctx, "-", hx, y + 2, Ui.TEXT_DIM);
            return;
        }
        for (FunGame.Color c : FunGame.history) {
            Ui.rect(ctx, hx, y + 2, 8, 8, 2, c == FunGame.Color.DEAD ? C_RED : C_GREEN);
            hx += 11;
        }
    }

    private void drawChanceControls(DrawContext ctx, int x, int y, int w, int mx, int my) {
        int n = STEPS.length;
        int gap = 4;
        int bw = (w - gap * (n - 1)) / n;
        boolean locked = FunGame.spinning || FunGame.escalation;
        for (int i = 0; i < n; i++) {
            int bx = x + i * (bw + gap);
            boolean hov = !locked && in(mx, my, bx, y, bw, 20);
            float a = hov ? 0.18f : 0.08f;
            if (locked) a *= 0.5f;
            Ui.rect(ctx, bx, y, bw, 20, 6, Batch.argb(0xFFFFFF, a));
            String label = (STEPS[i] > 0 ? "+" : "") + STEPS[i] + "%";
            Hud.text(ctx, label, bx + (bw - Hud.w(label)) / 2, y + 6, locked ? Ui.TEXT_DIM : Ui.TEXT);
            final int d = STEPS[i];
            if (!locked) hits.add(new Hit(bx, y, bw, 20, () -> FunGame.addChance(d)));
        }
    }

    private void drawDeposit(DrawContext ctx, int x, int y, int w, int mx, int my, int rgb, int btn) {
        boolean locked = FunGame.spinning;
        boolean hov = !locked && in(mx, my, x, y, w, btn);
        Text label;
        if (locked) {
            Ui.rect(ctx, x, y, w, btn, 7, Batch.argb(0xFFFFFF, 0.06f));
            label = tr("spinning", "Spinning...");
        } else {
            Ui.rect(ctx, x, y, w, btn, 7, Batch.argb(rgb, hov ? 0.56f : 0.38f));
            Ui.outline(ctx, x, y, w, btn, 7, Batch.argb(rgb, hov ? 0.9f : 0.5f));
            label = tr("deposit", "DEPOSIT YOUR LIFE");
        }
        Hud.text(ctx, label, x + (w - Hud.w(label)) / 2, y + (btn - 8) / 2, locked ? Ui.TEXT_DIM : Ui.TEXT);
        if (!locked) hits.add(new Hit(x, y, w, btn, FunGame::spin));
    }

    private void drawDepositItems(DrawContext ctx, int x, int y, int w, int mx, int my, int rgb, int btn) {
        boolean dumping = ItemDump.active;
        boolean locked = FunGame.spinning;
        boolean hov = !locked && in(mx, my, x, y, w, btn);
        String label;
        if (locked) {
            Ui.rect(ctx, x, y, w, btn, 7, Batch.argb(0xFFFFFF, 0.06f));
            label = tr("spinning", "Spinning...").getString();
        } else if (dumping) {
            Ui.rect(ctx, x, y, w, btn, 7, Batch.argb(C_RED & 0xFFFFFF, hov ? 0.50f : 0.34f));
            Ui.outline(ctx, x, y, w, btn, 7, Batch.argb(C_RED & 0xFFFFFF, hov ? 0.9f : 0.5f));
            label = tr("dropping", "Dropping: %s (stop)", ItemDump.remaining()).getString();
        } else {
            Ui.rect(ctx, x, y, w, btn, 7, Batch.argb(rgb, hov ? 0.56f : 0.38f));
            Ui.outline(ctx, x, y, w, btn, 7, Batch.argb(rgb, hov ? 0.9f : 0.5f));
            label = tr("deposit_items", "DEPOSIT ITEMS").getString();
        }
        label = Ui.tr().trimToWidth(label, w - 8);
        Hud.text(ctx, label, x + (w - Hud.w(label)) / 2, y + (btn - 8) / 2, locked ? Ui.TEXT_DIM : Ui.TEXT);
        if (dumping) hits.add(new Hit(x, y, w, btn, ItemDump::stop));
        else if (!locked) hits.add(new Hit(x, y, w, btn, FunGame::spinItems));
    }

    /** Когда нажата первая «страховочная» кнопка ставки на деньги (мс); 0 = не нажата. Перевод необратим, поэтому нужен второй клик. */
    private static long moneyArmedAt;

    private void drawDepositMoney(DrawContext ctx, int x, int y, int w, int mx, int my, int rgb, int btn) {
        boolean locked = FunGame.spinning;
        boolean armed = !locked && System.currentTimeMillis() - moneyArmedAt < 5000L;
        boolean hov = !locked && in(mx, my, x, y, w, btn);
        String label;
        if (locked) {
            Ui.rect(ctx, x, y, w, btn, 7, Batch.argb(0xFFFFFF, 0.06f));
            label = tr("spinning", "Spinning...").getString();
        } else if (armed) {
            Ui.rect(ctx, x, y, w, btn, 7, Batch.argb(C_RED & 0xFFFFFF, hov ? 0.50f : 0.34f));
            Ui.outline(ctx, x, y, w, btn, 7, Batch.argb(C_RED & 0xFFFFFF, hov ? 0.9f : 0.5f));
            label = tr("money_confirm", "Sure? /%s", FunGame.PAY_COMMAND).getString();
        } else {
            Ui.rect(ctx, x, y, w, btn, 7, Batch.argb(rgb, hov ? 0.56f : 0.38f));
            Ui.outline(ctx, x, y, w, btn, 7, Batch.argb(rgb, hov ? 0.9f : 0.5f));
            label = tr("deposit_money", "DEPOSIT MONEY").getString();
        }
        label = Ui.tr().trimToWidth(label, w - 8);
        Hud.text(ctx, label, x + (w - Hud.w(label)) / 2, y + (btn - 8) / 2, locked ? Ui.TEXT_DIM : Ui.TEXT);
        if (armed) hits.add(new Hit(x, y, w, btn, () -> {
            moneyArmedAt = 0L;
            FunGame.spinMoney();
        }));
        else if (!locked) hits.add(new Hit(x, y, w, btn, () -> moneyArmedAt = System.currentTimeMillis()));
    }

    // ---------------- Магический шар ----------------

    private static String ballText = MagicBall.roll();

    private void renderBall(DrawContext ctx, int x, int y, int w, int h, int mx, int my, int rgb) {
        int panelH = 60, btn = 24;
        int top = y + Math.max(0, (h - (panelH + 6 + btn)) / 3);
        Ui.rect(ctx, x, top, w, panelH, 10, 0x99000000);
        Ui.outline(ctx, x, top, w, panelH, 10, Ui.OUTLINE);
        List<OrderedText> lines = Ui.tr().wrapLines(Text.literal(ballText), w - 20);
        int ly = top + Math.max(6, (panelH - lines.size() * 10) / 2);
        for (OrderedText line : lines) {
            int lw = Ui.tr().getWidth(line);
            ctx.drawText(Ui.tr(), line, x + (w - lw) / 2, ly, Ui.ACCENT, false);
            ly += 10;
        }

        int by = top + panelH + 6;
        boolean hov = in(mx, my, x, y, w, btn) || in(mx, my, x, by, w, btn);
        Ui.rect(ctx, x, by, w, btn, 7, Batch.argb(rgb, hov ? 0.56f : 0.38f));
        Ui.outline(ctx, x, by, w, btn, 7, Batch.argb(rgb, hov ? 0.9f : 0.5f));
        Text label = tr("ball.roll", "Ask the ball");
        Hud.text(ctx, label, x + (w - Hud.w(label)) / 2, by + (btn - 8) / 2, Ui.TEXT);
        hits.add(new Hit(x, by, w, btn, () -> ballText = MagicBall.roll()));
    }

    // ---------------- Испытание ----------------

    private void renderDebuff(DrawContext ctx, int x, int y, int w, int h, int mx, int my, int rgb) {
        int panelH = 44, btn = 24;
        int top = y + Math.max(0, (h - (panelH + 6 + btn + 6 + 10)) / 3);
        boolean active = DebuffTrial.active;

        Ui.rect(ctx, x, top, w, panelH, 10, 0x99000000);
        Ui.outline(ctx, x, top, w, panelH, 10, Ui.OUTLINE);
        Text state = active
                ? tr("debuff.active", "Trial running: %ss left", DebuffTrial.remainingSeconds())
                : tr("debuff.idle", "No trial running");
        Hud.text(ctx, state, x + 10, top + (active ? 8 : (panelH - 8) / 2), active ? Ui.ACCENT : Ui.TEXT_DIM);
        if (active) {
            int barY = top + 24, barW = w - 20;
            Ui.rect(ctx, x + 10, barY, barW, 6, 3, Batch.argb(0xFFFFFF, 0.08f));
            int fill = Math.round(barW * DebuffTrial.remaining());
            if (fill > 0) Ui.rect(ctx, x + 10, barY, fill, 6, 3, Ui.ACCENT);
        }

        int by = top + panelH + 6;
        boolean hov = in(mx, my, x, by, w, btn);
        if (active) {
            Ui.rect(ctx, x, by, w, btn, 7, Batch.argb(C_RED & 0xFFFFFF, hov ? 0.5f : 0.32f));
            Text label = tr("debuff.stop", "Stop early");
            Hud.text(ctx, label, x + (w - Hud.w(label)) / 2, by + (btn - 8) / 2, Ui.TEXT);
            hits.add(new Hit(x, by, w, btn, DebuffTrial::stop));
        } else {
            Ui.rect(ctx, x, by, w, btn, 7, Batch.argb(rgb, hov ? 0.56f : 0.38f));
            Ui.outline(ctx, x, by, w, btn, 7, Batch.argb(rgb, hov ? 0.9f : 0.5f));
            Text label = tr("debuff.start", "Start trial (30s)");
            Hud.text(ctx, label, x + (w - Hud.w(label)) / 2, by + (btn - 8) / 2, Ui.TEXT);
            hits.add(new Hit(x, by, w, btn, DebuffTrial::start));
        }
        Text hint = tr("debuff.hint", "Random harmless screen effect for 30s. Only on your own client.");
        List<OrderedText> lines = Ui.tr().wrapLines(Hud.t(hint), w);
        int hy = by + btn + 6;
        for (int i = 0; i < Math.min(2, lines.size()); i++) {
            ctx.drawText(Ui.tr(), lines.get(i), x + 2, hy + i * 10, Ui.TEXT_DIM, false);
        }
    }

    // ---------------- Угадай число ----------------

    private void renderGuess(DrawContext ctx, int x, int y, int w, int h, int mx, int my, int rgb) {
        int gridH = 44, stat = 10, btn = 20;
        int top = y + Math.max(0, (h - (stat + 6 + gridH + 6 + btn)) / 3);

        String hintText = guessHint();
        Hud.text(ctx, hintText, x + 2, top, GuessGame.won ? C_GREEN : Ui.TEXT_DIM);

        int gy = top + stat + 6;
        int cols = 5, rows = 2;
        int gap = 4;
        int cw = (w - gap * (cols - 1)) / cols;
        int ch2 = (gridH - gap) / rows;
        for (int i = 0; i < 10; i++) {
            int n = i + 1;
            int col = i % cols, row = i / cols;
            int bx = x + col * (cw + gap);
            int by = gy + row * (ch2 + gap);
            boolean selected = n == GuessGame.lastGuess;
            boolean hov = !GuessGame.won && in(mx, my, bx, by, cw, ch2);
            float a = selected ? 0.4f : (hov ? 0.16f : 0.08f);
            Ui.rect(ctx, bx, by, cw, ch2, 6, Batch.argb(selected ? rgb : 0xFFFFFF, a));
            String label = String.valueOf(n);
            Hud.text(ctx, label, bx + (cw - Hud.w(label)) / 2, by + (ch2 - 8) / 2, Ui.TEXT);
            if (!GuessGame.won) hits.add(new Hit(bx, by, cw, ch2, () -> GuessGame.guess(n)));
        }

        int by2 = gy + gridH + 6;
        boolean hov = in(mx, my, x, by2, w, btn);
        Ui.rect(ctx, x, by2, w, btn, 7, Batch.argb(rgb, hov ? 0.4f : 0.22f));
        Text label = tr("guess.reset", "New number");
        Hud.text(ctx, label, x + (w - Hud.w(label)) / 2, by2 + 6, Ui.TEXT);
        hits.add(new Hit(x, by2, w, btn, GuessGame::reset));
    }

    private static String guessHint() {
        if (GuessGame.won) {
            return tr("guess.won", "Guessed in %s tries!", GuessGame.attempts).getString();
        }
        if (GuessGame.lastGuess < 0) {
            return tr("guess.start", "Pick a number from 1 to 10").getString();
        }
        return GuessGame.lastDirection > 0
                ? tr("guess.higher", "Higher! (try %s)", GuessGame.attempts).getString()
                : tr("guess.lower", "Lower! (try %s)", GuessGame.attempts).getString();
    }

    // ---------------- Статистика ----------------

    private void renderStats(DrawContext ctx, int x, int y, int w, int h) {
        record Row(String key, String fallback, int value) { }
        Row[] rows = {
                new Row("stats.spins", "Spins: %s", FunStats.spins),
                new Row("stats.deaths", "Deaths: %s", FunStats.deaths),
                new Row("stats.survivals", "Survivals: %s", FunStats.survivals),
                new Row("stats.streak", "Best streak: %s", FunStats.bestStreak),
                new Row("stats.debuff", "Trials run: %s", FunStats.debuffTrials),
                new Row("stats.guess", "Numbers guessed: %s", FunStats.guessGames),
        };
        int top = y + Math.max(0, (h - rows.length * 18) / 3);
        int ry = top;
        for (Row r : rows) {
            Text t = tr(r.key(), r.fallback(), r.value());
            Ui.rect(ctx, x, ry, w, 16, 6, Batch.argb(0xFFFFFF, 0.05f));
            Hud.text(ctx, t, x + 8, ry + 4, Ui.TEXT);
            ry += 18;
        }
        if (FunStats.guessBestAttempts >= 0) {
            Text best = tr("stats.guess_best", "Best guess: %s tries", FunStats.guessBestAttempts);
            Hud.text(ctx, best, x + 8, ry + 4, Ui.TEXT_DIM);
        }
    }

    private void drawStatusLine(DrawContext ctx, int x, int y, int w, Text status, String fallback, int color) {
        Text t = status != null ? status : Text.literal(fallback);
        int c = status != null ? color : Ui.TEXT_DIM;
        List<OrderedText> lines = Ui.tr().wrapLines(Hud.t(t), w);
        for (int i = 0; i < Math.min(2, lines.size()); i++) {
            ctx.drawText(Ui.tr(), lines.get(i), x + 2, y + i * 10, c, false);
        }
    }
}
