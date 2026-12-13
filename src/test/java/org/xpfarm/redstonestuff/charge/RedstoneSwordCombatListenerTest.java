/*
 * RedstoneStuff - custom redstone-themed items with matching textures on Java and Bedrock.
 * Copyright (C) 2026 Carmelo Santana
 *
 * This program is free software: you can redistribute it and/or modify it under the
 * terms of the GNU Affero General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later version.
 * See the LICENSE file at the project root for the full license text.
 */
package org.xpfarm.redstonestuff.charge;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.junit.jupiter.api.Test;

/**
 * The only part of {@link RedstoneSwordCombatListener} a server-free JUnit test can reach: its
 * constructor.
 *
 * <p>The event handling itself is a declared testing gap -- see that class's Javadoc -- because
 * every type it touches needs a running server and this project has no mocking library by choice.
 * The constructor is different: it validates and derives before touching any Bukkit type, so its
 * guard is testable and therefore tested.
 */
final class RedstoneSwordCombatListenerTest {

    /**
     * The message is asserted, not just the exception type, and that is what makes this test worth
     * having. Deleting the constructor's {@code Objects.requireNonNull} would <em>not</em> stop a
     * {@link NullPointerException}: the very next line dereferences {@code settings} to build the
     * {@link ChargeTracker}, so a type-only assertion would still pass with the guard gone -- i.e. it
     * would be vacuous. {@code requireNonNull(settings, "settings")} sets the message to exactly
     * {@code "settings"}, while the implicit dereference produces the JVM's helpful-NPE sentence, so
     * pinning the message is what actually holds the explicit guard in place.
     */
    @Test
    void nullSettingsThrowNullPointerExceptionFromTheExplicitGuard() {
        NullPointerException thrown = assertThrows(
                NullPointerException.class, () -> new RedstoneSwordCombatListener(null, task -> { }));
        assertEquals("settings", thrown.getMessage(),
                "the explicit requireNonNull guard must be what rejects null, not an incidental "
                        + "dereference further down the constructor");
    }

    /**
     * The companion to the guard test: construction with real settings must actually succeed with no
     * server running, which is also what proves the guard test above fails on the guard rather than
     * on some unrelated load-time failure.
     *
     * <p>The contract pinned here is "does not throw", so it is asserted as such. A previous version
     * used {@code assertNotNull} on the {@code new} expression, which was vacuous -- a constructor
     * cannot return null, so the assertion itself could never fail and only the incidental exception
     * propagation was doing any work. What this actually guards is a class-initialisation failure
     * reaching a Bukkit type at load time, exactly the kind already fixed once in
     * {@link ChargeFeedback} by moving {@code Sound} off static fields.
     */
    @Test
    void validSettingsConstructWithoutAServerAndDoNotThrow() {
        assertDoesNotThrow(() -> new RedstoneSwordCombatListener(ChargeSettings.defaults(), task -> { }),
                "constructing the listener must touch no Bukkit type, so it must not throw with no "
                        + "server running -- including from static initialisation of this class or "
                        + "anything it constructs");
    }

    @Test
    void nullSchedulerIsRejectedByItsOwnGuard() {
        NullPointerException thrown = assertThrows(NullPointerException.class,
                () -> new RedstoneSwordCombatListener(ChargeSettings.defaults(), null));
        assertEquals("nextTick", thrown.getMessage());
    }

    /**
     * The arc must observe the hit's <em>final</em> state: a protection plugin cancelling at {@code
     * HIGHEST} after this listener registered would otherwise cancel only after the arc's damage had
     * landed. {@code MONITOR} plus {@code ignoreCancelled} is what guarantees a cancelled hit never
     * reaches the handler; the damage itself is deferred to the next tick (see the handler Javadoc).
     */
    @Test
    void damageHandlerObservesTheFinalStateAtMonitorIgnoringCancelledHits() throws Exception {
        Method handler = RedstoneSwordCombatListener.class.getMethod(
                "onEntityDamageByEntity", EntityDamageByEntityEvent.class);
        EventHandler annotation = handler.getAnnotation(EventHandler.class);

        assertEquals(EventPriority.MONITOR, annotation.priority());
        assertTrue(annotation.ignoreCancelled());
    }
}
