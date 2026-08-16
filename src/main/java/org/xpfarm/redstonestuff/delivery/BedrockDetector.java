/*
 * RedstoneStuff - custom redstone-themed items with matching textures on Java and Bedrock.
 * Copyright (C) 2026 Carmelo Santana
 *
 * This program is free software: you can redistribute it and/or modify it under the
 * terms of the GNU Affero General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later version.
 * See the LICENSE file at the project root for the full license text.
 */
package org.xpfarm.redstonestuff.delivery;

import java.lang.reflect.Method;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Bukkit;

/**
 * Tells whether a player is connected through Floodgate (a Bedrock client behind Geyser), so
 * {@link ResourcePackDeliveryListener} can skip sending them a Java resource pack -- a Java pack
 * URL is meaningless to a Bedrock client, which already gets its own pack from Geyser.
 *
 * <p>Floodgate is a <em>soft</em> dependency: this plugin's {@code pom.xml} deliberately does not
 * depend on it (see the comment there), so the Floodgate API class must never be linked when the
 * plugin is absent from the server. This class checks {@code
 * Bukkit.getPluginManager().isPluginEnabled("floodgate")} first and only then reaches for
 * Floodgate's API via {@link Class#forName}, exactly once, with the resolved {@link Method}
 * cached for the lifetime of the instance -- per the task brief, the reflective lookup is
 * resolved once, not per join. Any failure anywhere in that chain -- the plugin absent, the class
 * or method missing, a version mismatch, a reflective invocation failure -- resolves every player
 * to "not Bedrock" and logs nothing scary, exactly like the rest of the ecosystem's equivalents
 * (e.g. MagicCarpet's {@code EditionResolver}).
 */
public final class BedrockDetector {

    private static final String FLOODGATE_PLUGIN_NAME = "floodgate";
    private static final String FLOODGATE_API_CLASS = "org.geysermc.floodgate.api.FloodgateApi";
    private static final String IS_FLOODGATE_PLAYER_METHOD = "isFloodgatePlayer";

    private final Object floodgateApi;
    private final Method isFloodgatePlayerMethod;

    private BedrockDetector(Object floodgateApi, Method isFloodgatePlayerMethod) {
        this.floodgateApi = floodgateApi;
        this.isFloodgatePlayerMethod = isFloodgatePlayerMethod;
    }

    /**
     * A detector that reports every player as not-Bedrock without ever touching Floodgate. Used
     * when Floodgate is confirmed absent, and as the fallback for any linking failure.
     */
    public static BedrockDetector alwaysJava() {
        return new BedrockDetector(null, null);
    }

    /**
     * Builds the real detector for a running server. Checks whether Floodgate is enabled exactly
     * once; if it is not, returns {@link #alwaysJava()} without ever calling {@link
     * Class#forName} on a Floodgate class -- a server without Floodgate must never log a warning
     * about a Bedrock feature it does not use. If Floodgate is enabled but the reflective link
     * fails for any reason, logs a warning (when {@code logger} is non-null) and also falls back
     * to {@link #alwaysJava()}.
     */
    public static BedrockDetector create(Logger logger) {
        if (!Bukkit.getPluginManager().isPluginEnabled(FLOODGATE_PLUGIN_NAME)) {
            return alwaysJava();
        }
        BedrockDetector linked = attemptLink(logger);
        return linked != null ? linked : alwaysJava();
    }

    /**
     * Attempts the reflective link to Floodgate's API, independent of the plugin-manager check so
     * it can be exercised directly in a test with no Bukkit server present. Returns {@code null}
     * on any failure -- split out from {@link #create(Logger)} purely so this server-independent
     * half of the logic is unit-testable.
     */
    static BedrockDetector attemptLink(Logger logger) {
        try {
            Class<?> apiClass = Class.forName(FLOODGATE_API_CLASS);
            Object instance = apiClass.getMethod("getInstance").invoke(null);
            Method method = apiClass.getMethod(IS_FLOODGATE_PLAYER_METHOD, UUID.class);
            return new BedrockDetector(instance, method);
        } catch (ReflectiveOperationException | RuntimeException e) {
            if (logger != null) {
                logger.log(Level.WARNING,
                        "Floodgate is enabled but its API could not be linked reflectively; "
                                + "treating every player as a Java client",
                        e);
            }
            return null;
        }
    }

    /**
     * True when {@code playerId} connected through Floodgate. Never throws: a reflective failure
     * at call time resolves to {@code false} (Java client), same as Floodgate being absent.
     */
    public boolean isBedrock(UUID playerId) {
        if (isFloodgatePlayerMethod == null) {
            return false;
        }
        try {
            Object result = isFloodgatePlayerMethod.invoke(floodgateApi, playerId);
            return result instanceof Boolean bool && bool;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }
}
