package io.github.ik4w4.lotus.core.api.event;

import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/**
 * Fired BEFORE a features.* toggle changes via /lotus features or a
 * profile apply. Cancelling keeps that one feature at its old value;
 * the rest of a profile still applies.
 */
public final class FeatureToggleEvent extends Event implements Cancellable {
    private static final HandlerList HANDLERS = new HandlerList();
    private final String module;
    private final String feature;
    private final boolean enabled;
    private boolean cancelled;

    public FeatureToggleEvent(String module, String feature, boolean enabled) {
        this.module = module == null ? "" : module;
        this.feature = feature == null ? "" : feature;
        this.enabled = enabled;
    }

    public String getModule() { return module; }
    public String getFeature() { return feature; }
    public boolean isEnabled() { return enabled; }
    @Override public boolean isCancelled() { return cancelled; }
    @Override public void setCancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
    @Override public HandlerList getHandlers() { return HANDLERS; }
    public static HandlerList getHandlerList() { return HANDLERS; }
}
