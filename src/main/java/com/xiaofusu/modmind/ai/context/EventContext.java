package com.xiaofusu.modmind.ai.context;

/**
 * Read-only event context exposed to profiles and diagnostics. The epoch is
 * monotonic for one entity's participation in the same event and changes when
 * the provider's event state changes.
 */
public interface EventContext {
    String eventType();

    int epoch();
}
