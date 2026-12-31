package io.github.ik4w4.lotus.core.api.event;

import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/**
 * Fired BEFORE a server profile (/lotus preset, setup wizard) is
 * applied. Cancelling aborts the whole apply: no config file is
 * written. Addons can use this to veto a profile or prepare state.
 */
public final class PresetChangeEvent extends Event implements Cancellable {
    private static final HandlerList HANDLERS = new HandlerList();
    private final String oldProfile;
    private final String newProfile;
    private boolean cancelled;

    public PresetChangeEvent(String oldProfile, String newProfile) {
        this.oldProfile = oldProfile == null ? "custom" : oldProfile;
        this.newProfile = newProfile == null ? "custom" : newProfile;
    }

    public String getOldProfile() { return oldProfile; }
    public String getNewProfile() { return newProfile; }
    @Override public boolean isCancelled() { return cancelled; }
    @Override public void setCancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
    @Override public HandlerList getHandlers() { return HANDLERS; }
    public static HandlerList getHandlerList() { return HANDLERS; }
}
