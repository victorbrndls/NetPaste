package com.victorbrndls.netpaste.storage;

import net.minecraft.network.chat.Component;

/**
 * Standardized reason why an autocrafting request could not be queued.
 */
public enum CraftFailureReason {
    NO_PATTERN("message.netpaste.autocraft.reason.no_pattern"),
    MISSING_INGREDIENTS("message.netpaste.autocraft.reason.missing_ingredients"),
    NO_PERMISSION("message.netpaste.autocraft.reason.no_permission"),
    NO_CPU("message.netpaste.autocraft.reason.no_cpu"),
    CPU_TOO_SMALL("message.netpaste.autocraft.reason.cpu_too_small"),
    CPU_OFFLINE("message.netpaste.autocraft.reason.cpu_offline"),
    CPU_EXCLUDED("message.netpaste.autocraft.reason.cpu_excluded"),
    PATTERN_CYCLE("message.netpaste.autocraft.reason.pattern_cycle"),
    OVERFLOW("message.netpaste.autocraft.reason.overflow"),
    CALCULATION_TIMEOUT("message.netpaste.autocraft.reason.timeout"),
    CALCULATION_ERROR("message.netpaste.autocraft.reason.error"),
    NETWORK_UNAVAILABLE("message.netpaste.autocraft.reason.network_unavailable");

    private final String translationKey;

    CraftFailureReason(String translationKey) {
        this.translationKey = translationKey;
    }

    public String translationKey() {
        return translationKey;
    }

    public Component message() {
        return Component.translatable(translationKey);
    }
}
