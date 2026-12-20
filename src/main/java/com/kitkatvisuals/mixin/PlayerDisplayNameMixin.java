package com.kitkatvisuals.mixin;

import com.kitkatvisuals.link.ClientLink;
import com.kitkatvisuals.module.ClientLinkModule;
import com.kitkatvisuals.module.FriendHighlightModule;
import com.kitkatvisuals.module.ModuleManager;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** ClientLink: значок логотипа перед ником и титул справа от ника над головой игрока с нашим клиентом. */
@Mixin(PlayerEntity.class)
public abstract class PlayerDisplayNameMixin {
    @Inject(method = "getDisplayName", at = @At("RETURN"), cancellable = true, require = 0)
    private void swa$badge(CallbackInfoReturnable<Text> cir) {
        try {
            PlayerEntity self = (PlayerEntity) (Object) this;
            if (!self.getWorld().isClient) return;
            Text r = cir.getReturnValue();
            boolean changed = false;
            // подсветка друзей: ник друга цветом (до значка и титула, чтобы они сохранили свой вид)
            Text friend = FriendHighlightModule.nick(r, self.getUuid(), false);
            if (friend != r) {
                r = friend;
                changed = true;
            }
            ClientLinkModule m = ModuleManager.clientLink;
            if (m == null || !m.isEnabled()) {
                if (changed) cir.setReturnValue(r);
                return;
            }
            if (m.showTitles()) {
                Text t = ClientLink.withTitle(r, self.getUuid());
                if (t != r) {
                    r = t;
                    changed = true;
                }
            }
            if (m.badgeName() && ClientLink.isLinked(self.getUuid())) {
                r = ClientLink.withBadge(r);
                changed = true;
            }
            if (changed) cir.setReturnValue(r);
        } catch (Throwable ignored) {
            // косметика: при сбое остаётся обычный ник
        }
    }
}
