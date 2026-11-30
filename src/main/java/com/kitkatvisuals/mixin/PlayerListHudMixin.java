package com.kitkatvisuals.mixin;

import com.kitkatvisuals.link.ClientLink;
import com.kitkatvisuals.module.ClientLinkModule;
import com.kitkatvisuals.module.ModuleManager;
import net.minecraft.client.gui.hud.PlayerListHud;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** ClientLink: значок логотипа и титул справа от ника в списке игроков (TAB). */
@Mixin(PlayerListHud.class)
public abstract class PlayerListHudMixin {
    @Inject(method = "getPlayerName", at = @At("RETURN"), cancellable = true, require = 0)
    private void swa$badge(PlayerListEntry entry, CallbackInfoReturnable<Text> cir) {
        try {
            ClientLinkModule m = ModuleManager.clientLink;
            if (m == null || !m.isEnabled()) return;
            java.util.UUID id = entry.getProfile().getId();
            Text r = cir.getReturnValue();
            boolean changed = false;
            if (m.showTitles()) {
                Text t = ClientLink.withTitle(r, id);
                if (t != r) {
                    r = t;
                    changed = true;
                }
            }
            if (m.badgeTab() && ClientLink.isLinked(id)) {
                r = ClientLink.withBadge(r);
                changed = true;
            }
            if (changed) cir.setReturnValue(r);
        } catch (Throwable ignored) {
            // косметика
        }
    }
}
