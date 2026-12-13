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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.AbstractVillager;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.IronGolem;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Tameable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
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
 * may be added for this. So the handler's branch order, the arc's world query and the
 * registration lifecycle are covered by the play-test, not by JUnit. What <em>is</em> testable is
 * covered: the constructor's null guard has a test in {@code RedstoneSwordCombatListenerTest},
 * because it throws before any Bukkit type is touched, and that test also pins that construction
 * does not throw with no server running.
 *
 * <p>Two specific things in this class are therefore unverified by JUnit, and are named here so
 * nobody mistakes the selector's green tests for coverage of them. First, the
 * {@code DamageCause.ENTITY_ATTACK} filter: no unit test can fabricate a {@code THORNS} or
 * {@code ENTITY_SWEEP_ATTACK} event. Second, {@link #isProtectedFromArcs(LivingEntity)}: the mapping
 * from Bukkit types onto {@link ArcCandidate#isProtected()} needs real entities. What
 * {@code ArcTargetSelectorTest} does cover is the consequence -- that a candidate flagged protected
 * is never selected -- and because the flag is one opaque boolean, that test cannot tell
 * "protected because it is a player" from "protected because it is a tamed pet". The rule is shared;
 * the type list is play-test territory.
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
 * <h2>One world query per discharge</h2>
 *
 * <p>{@link #arc(UUID, UUID, Location)} queries {@code getNearbyEntities} once. The first pass builds
 * {@link ArcCandidate}s for {@link ArcTargetSelector} and keeps a {@code Map<UUID, LivingEntity>} on
 * the side, so the chosen ids resolve back to entities without a second query. The map lives here,
 * so the selector stays Bukkit-free and unit-testable. The query box is bounded because {@code
 * arc.radius} and {@code arc.max-targets} are capped by {@link ChargeSettings}.
 *
 * <p>The damage loop still iterates one snapshot while {@code damage()} runs and can kill entities
 * the loop has not reached yet; {@code damage()} on a dead entity is a no-op, and that exposure is
 * tolerated.
 */
public final class RedstoneSwordCombatListener implements Listener {

    private final ChargeSettings settings;
    private final ChargeTracker tracker;
    private final ChargeFeedback feedback;
    private final ReentrancyGuard guard = new ReentrancyGuard();
    private final Consumer<Runnable> nextTick;

    /**
     * @param settings the validated charge config; must not be null. A null here is a wiring
     *     mistake in this plugin's own code, not operator input, so it fails fast -- and it fails at
     *     construction rather than on the first swing, because the reference is stored and both
     *     {@link ChargeTracker} and {@link ChargeFeedback} are derived from it.
     * @param nextTick runs a task on the main thread one tick later (production: {@code
     *     BukkitScheduler#runTask}); the arc's damage is applied through it, never inside the event
     */
    public RedstoneSwordCombatListener(ChargeSettings settings, Consumer<Runnable> nextTick) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.nextTick = Objects.requireNonNull(nextTick, "nextTick");
        this.tracker = new ChargeTracker(settings.hitsToCharge(), settings.idleResetMillis());
        this.feedback = new ChargeFeedback(settings);
    }

    /**
     * Observes the hit at {@link EventPriority#MONITOR} with {@code ignoreCancelled = true}, and
     * applies the arc on the <em>next tick</em>.
     *
     * <p>{@code MONITOR} is the only priority that sees the event's final cancellation state: a
     * protection plugin may cancel at any priority up to and including {@code HIGHEST}, and within
     * one priority handler order is registration order, so an arc applied at {@code HIGHEST} could
     * deal damage inside a region whose plugin cancelled the hit afterwards. At {@code MONITOR} with
     * {@code ignoreCancelled}, a cancelled hit never reaches this handler.
     *
     * <p>{@code MONITOR} handlers must not change the outcome of the event, and other {@code
     * MONITOR} observers (damage indicators, kill trackers) must not see entities this arc killed in
     * the middle of the event. So this handler only records charge and plays feedback; the arc's
     * damage — which fires nested damage events of its own — is scheduled for the next tick, where it
     * runs as an ordinary main-thread action. The arc re-resolves the player there and does nothing
     * if they left or the victim's world unloaded.
     *
     * <p>{@link EntityDamageEvent#getFinalDamage()} is final here, so the "damage &gt; 0" gate below
     * reliably avoids charging from a fully blocked hit.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityDamageByEntity(EntityDamageByEntityEvent event) {
        // settings.enabled() is items.redstone-sword.charge.enabled, and it is only half the gate.
        // The item-level items.redstone-sword.enabled flag is checked one level up, in
        // RedstoneStuffPlugin#registerCombatListener, which does not register this listener at all
        // when the item is disabled -- so the mechanic requires BOTH flags. See that method's
        // Javadoc for why the item flag governs the mechanic and not merely acquisition.
        if (!settings.enabled() || guard.isInside()) {
            return;
        }
        // Only a deliberate melee swing charges the sword, so every other cause returns here. Two
        // concrete cases this holds back, both verified against the event contract:
        //
        // THORNS: the damager is the thorns *wearer* and the damaged entity is the original
        // attacker. Without this filter a player standing still in Thorns armour, holding the sword
        // and never swinging, would build charge every time a mob hit them, then discharge and arc.
        //
        // ENTITY_SWEEP_ATTACK: one sword swing that sweeps N adjacent mobs delivers one
        // ENTITY_ATTACK plus N sweep events. Without this filter a single swing into a crowd could
        // charge and discharge at once with hits-to-charge: 3. The re-entrancy guard does not cover
        // this, because those are vanilla events rather than the plugin's own arc.
        //
        // Widening this filter re-opens both. Anything added here must be a cause where the damager
        // is the swinging player and the event represents one intentional hit.
        if (event.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK) {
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

        // One read instead of two, used by both the feedback and the arc. This is tidiness, not a
        // fix: only feedback.onDischarge sits between here and the arc, so no tick advances and two
        // separate reads could not have drifted apart either.
        Location victimLocation = victim.getLocation();

        if (!result.discharged()) {
            feedback.onCharge(player, victimLocation, result.level());
            return;
        }

        feedback.onDischarge(player, victimLocation);
        UUID playerId = player.getUniqueId();
        UUID victimId = victim.getUniqueId();
        // Location is mutable and the victim may move or die before next tick; arc from where the
        // hit landed, on a copy.
        Location origin = victimLocation.clone();
        nextTick.accept(() -> arc(playerId, victimId, origin));
    }

    /**
     * Whether an entity must never be an arc target.
     *
     * <p>This is the only place that names the Bukkit types behind
     * {@link ArcCandidate#isProtected()}; the rule that protected candidates are skipped lives in
     * {@link ArcTargetSelector}, where it is unit-tested. Deliberately not configurable -- in
     * particular, players are never targets and there is no config key for any of this.
     *
     * <p>Players are excluded because that is safest for a server with younger players. The rest of
     * the list follows the same intent: killing someone's pet or wrecking a trading hall cuts
     * against it just as much as hitting them directly.
     *
     * <ul>
     *   <li>{@link Tameable} only when {@link Tameable#isTamed()} -- a wild wolf is still a valid
     *       target, and only a tamed one belongs to somebody.
     *   <li>{@link AbstractVillager}, which covers both {@code Villager} and {@code WanderingTrader}.
     *   <li>{@link IronGolem}, which is village infrastructure and player-buildable.
     *   <li>{@link ArmorStand}, which is a {@link LivingEntity} in Bukkit and therefore reachable by
     *       an arc at all; it is decoration and gear storage, not a combatant.
     * </ul>
     */
    private static boolean isProtectedFromArcs(LivingEntity entity) {
        return entity instanceof Player
                || (entity instanceof Tameable tameable && tameable.isTamed())
                || entity instanceof AbstractVillager
                || entity instanceof IronGolem
                || entity instanceof ArmorStand;
    }

    private void arc(UUID playerId, UUID victimId, Location origin) {
        Player player = Bukkit.getPlayer(playerId);
        if (player == null || !player.isOnline() || !origin.isWorldLoaded()) {
            return;
        }
        double radius = settings.radius();

        // One query: candidates for the selector, plus an id -> entity map to resolve its picks.
        List<ArcCandidate> candidates = new ArrayList<>();
        Map<UUID, LivingEntity> byId = new HashMap<>();
        for (Entity nearby : origin.getWorld().getNearbyEntities(origin, radius, radius, radius)) {
            if (nearby instanceof LivingEntity living) {
                candidates.add(new ArcCandidate(
                        living.getUniqueId(),
                        isProtectedFromArcs(living),
                        origin.distanceSquared(living.getLocation())));
                byId.put(living.getUniqueId(), living);
            }
        }

        List<UUID> chosen = ArcTargetSelector.select(
                candidates, victimId, settings.maxTargets(), radius);
        if (chosen.isEmpty()) {
            return;
        }

        // runGuarded owns the release, including on the exception path. Its nested damage events
        // reach the handler, which returns early on isInside(), so the arc never charges itself.
        guard.runGuarded(() -> {
            for (UUID id : chosen) {
                LivingEntity living = byId.get(id);
                if (living != null && living.isValid()) {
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
