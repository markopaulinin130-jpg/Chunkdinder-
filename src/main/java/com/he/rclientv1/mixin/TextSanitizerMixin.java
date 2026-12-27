package com.he.rclientv1.mixin;

import com.he.rclientv1.RadarConfig;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;

/**
 * Sanitizes incoming text components to block translation key exploits.
 * Prevents DonutSMP sign translation vulnerability (MC-265322).
 */
@Mixin(Component.Serializer.class)
public class TextSanitizerMixin {
    private static final Set<String> SUSPICIOUS = Set.of("translate", "nbt", "score", "selector", "keybind");

    @Inject(method = "fromJson*", at = @At("HEAD"), cancellable = true, require = 0)
    private static void rclientv1_sanitize(JsonElement json, CallbackInfoReturnable<MutableComponent> cir) {
        if (!RadarConfig.sanitizeText) return;
        try {
            if (containsSuspicious(json)) {
                cir.setReturnValue(Component.literal(""));
            }
        } catch (Exception ignored) {}
    }

    private static boolean containsSuspicious(JsonElement el) {
        if (el == null) return false;
        if (el.isJsonObject()) {
            JsonObject obj = el.getAsJsonObject();
            for (String key : obj.keySet()) {
                if (SUSPICIOUS.contains(key)) return true;
                if (containsSuspicious(obj.get(key))) return true;
            }
        } else if (el.isJsonArray()) {
            for (JsonElement child : el.getAsJsonArray()) {
                if (containsSuspicious(child)) return true;
            }
        }
        return false;
    }
}
