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

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.xpfarm.redstonestuff.item.RedstoneSword;

/**
 * Turns Redstone Sword hits into charge, and a charged hit into an arc.
 *
 * <p>A thin adapter by design. Every decision lives in {@link ChargeTracker} and
 * {@link ArcTargetSelector}, which are server-free and therefore unit-tested; this class only
 * translates between Bukkit and those.
 *
 * <h2>Declared testing gap</h2>
 *
 * <p>The event handling here carries no unit tests, and that is a declared gap rather than an
 * oversight. {@code EntityDamageByEntityEvent}, {@code Player#getInventory()} and
 * {@code World#getNearbyEntities} all need a running server, and this project deliberately has no
 * mocking library -- {@code junit-jupiter} is the only test dependency, and no new Maven dependency
 * may be added for this. So the handler's branch order, the arc's two world queries and the
 * registration lifecycle are covered by the play-test, not by JUnit. What <em>is</em> testable is
 * covered: the constructor's null guard has a test in {@code RedstoneSwordCombatListenerTest},
 * because it throws before any Bukkit type is touched.
 *
 * <h2>The re-entrancy guard is not optional</h2>
 *
 * <p>Applying arc damage fires {@code EntityDamageByEntityEvent} again -- this very handler.
 * Unguarded, the plugin builds charge from its own arc and can cascade through a mob crowd. See
 * {@link ReentrancyGuard}, whose Javadoc also explains why the {@link ReentrancyGuard#isInside()}
 * early-out in the handler below is required for correctness and not a micro-optimisation: the
 * latch wraps only the arc's damage loop, so without that early-out an arc-generated damage event
 * would run the whole handler and inflate the charge counter from the plugin's own arc.
 *
 * <h2>Known wart, accepted</h2>
 *
 * <p>{@link #arc(Player, LivingEntity)} queries {@code getNearbyEntities} twice -- once to build
 * {@link ArcCandidate}s, once to apply damage -- rather than holding {@code LivingEntity} references
 * across the selector boundary. That is the price of keeping {@link ArcTargetSelector} free of
 * Bukkit types, which is what makes the selection rules unit-testable at all. Caching a
 * {@code Map<UUID, LivingEntity>} from the first pass would also be correct; the second query is
 * cheap at this radius, and the entity set can legitimately differ between the two passes (an
 * entity that died or moved out of the box in between is simply not damaged, which is the desired
 * outcome either way).
 */
public final class RedstoneSwordCombatListener implements Listener {

    private final ChargeSettings settings;
    private final ChargeTracker tracker;
    private final ChargeFeedback feedback;
    private final ReentrancyGuard guard = new ReentrancyGuard();

    /**
     * @param settings the validated charge config; must not be null. A null here is a wiring
     *     mistake in this plugin's own code, not operator input, so it fails fast -- and it fails at
     *     construction rather than on the first swing, because the reference is stored and both
     *     {@link ChargeTracker} and {@link ChargeFeedback} are derived from it.
     */
    public RedstoneSwordCombatListener(ChargeSettings settings) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.tracker = new ChargeTracker(settings.hitsToCharge(), settings.idleResetMillis());
        this.feedback = new ChargeFeedback(settings);
    }

    /**
     * Runs at {@link EventPriority#MONITOR} with {@code ignoreCancelled = true}: by then every other
     * plugin has had its say, so a hit cancelled by a protection plugin never builds charge.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityDamageByEntity(EntityDamageByEntityEvent event) {
        if (!settings.enabled() || guard.isInside()) {
            return;
        }
        if (event.getFinalDamage() <= 0.0) {
            return;
        }
        if (!(event.getDamager() instanceof Player player)
                || player.getGameMode() == GameMode.SPECTATOR) {
            return;
        }
        if (!(event.getEntity() instanceof LivingEntity victim)) {
            return;
        }
        // Main hand, not the event's weapon: identity is the PDC marker on the item actually held.
        if (!RedstoneSword.isRedstoneSword(player.getInventory().getItemInMainHand())) {
            return;
        }

        // Not wall-clock, on purpose. ChargeTracker#recordHit documents that nowMillis must come
        // from a monotonically non-decreasing source and deliberately does not enforce it: its idle
        // check reads a negative delta as "not idle", so a backwards System.currentTimeMillis()
        // step (an NTP correction) would silently continue a charge that should have reset.
        // nanoTime never steps backwards, and the tracker only ever uses differences between the
        // values it is given, so nanoTime's arbitrary origin does not matter here.
        long nowMillis = System.nanoTime() / 1_000_000L;
        ChargeResult result = tracker.recordHit(player.getUniqueId(), nowMillis);

        if (!result.discharged()) {
            feedback.onCharge(player, victim.getLocation(), result.level());
            return;
        }

        feedback.onDischarge(player, victim.getLocation());
        arc(player, victim);
    }

    private void arc(Player player, LivingEntity victim) {
        Location origin = victim.getLocation();
        double radius = settings.radius();

        List<ArcCandidate> candidates = new ArrayList<>();
        for (Entity nearby : origin.getWorld().getNearbyEntities(origin, radius, radius, radius)) {
            if (nearby instanceof LivingEntity living) {
                candidates.add(new ArcCandidate(
                        living.getUniqueId(),
                        living instanceof Player,
                        origin.distanceSquared(living.getLocation())));
            }
        }

        List<UUID> chosen = ArcTargetSelector.select(
                candidates, victim.getUniqueId(), settings.maxTargets(), radius);
        if (chosen.isEmpty()) {
            return;
        }

        // runGuarded owns the release, including on the exception path, so there is no try/finally
        // to hand-roll here. Its false return means a call was already in progress, which cannot
        // happen from here (the handler already returned early on isInside()), so it needs no
        // branch.
        guard.runGuarded(() -> {
            for (Entity nearby : origin.getWorld().getNearbyEntities(origin, radius, radius, radius)) {
                if (nearby instanceof LivingEntity living && chosen.contains(living.getUniqueId())) {
                    // Attribute the damage to the player so kills credit them and loot behaves.
                    living.damage(settings.arcDamage(), player);
                }
            }
        });
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        tracker.clear(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onPlayerDeath(PlayerDeathEvent event) {
        tracker.clear(event.getEntity().getUniqueId());
    }
}
