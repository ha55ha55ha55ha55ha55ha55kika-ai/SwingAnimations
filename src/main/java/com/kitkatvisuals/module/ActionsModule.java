package com.kitkatvisuals.module;

import com.kitkatvisuals.gui.ActionsScreen;
import net.minecraft.client.gui.screen.Screen;

/**
 * Быстрые действия: команды и лив с сервера по клавише или кнопкой в инвентаре.
 * Сами действия хранятся в config/kitkatvisuals_actions.json (см. ActionStore), модуль даёт вход в редактор.
 */
public final class ActionsModule extends Module {
    public ActionsModule() {
        super("actions", "Quick Actions", "player");
        enabled = true; // включён с самого старта
    }

    @Override
    public boolean lockedOn() { return true; }

    /** Всегда включён: отдельное действие отключается его удалением или снятием клавиши. */
    @Override
    public void setEnabled(boolean v) {
        if (!enabled) enabled = true;
    }

    @Override
    public boolean hasExtraButton() { return true; }

    @Override
    public String extraButtonKey() { return "kitkatvisuals.ui.open_actions"; }

    @Override
    public Screen extraScreen(Screen parent) { return new ActionsScreen(parent); }
}
