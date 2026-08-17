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
import java.util.Set;
import java.util.UUID;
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
 * may be added for this. So the handler's branch order, the arc's two world queries and the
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
 * <h2>Known wart, accepted</h2>
 *
 * <p>{@link #arc(Player, LivingEntity, Location)} queries {@code getNearbyEntities} twice -- once to
 * build {@link ArcCandidate}s, once to apply damage. The second query exists only to re-resolve the
 * chosen {@link UUID}s back to {@code LivingEntity} references, because {@link ArcTargetSelector}
 * returns ids and never holds a Bukkit type; that separation is what makes the selection rules
 * unit-testable at all. Caching a {@code Map<UUID, LivingEntity>} from the first pass would be
 * equally correct and marginally cheaper, and would keep the selector just as Bukkit-free, since the
 * cache would live here rather than cross the boundary. The double query is kept as an accepted
 * wart, not defended as an improvement.
 *
 * <p>It buys no freshness, and previous versions of this Javadoc wrongly claimed it did. Everything
 * between the two queries is a pure read -- as of this writing the candidate loop,
 * {@code ArcTargetSelector.select}, an {@code isEmpty()} check and a {@code Set} copy, though treat
 * that as an illustration rather than an authoritative inventory: what matters is the property, which
 * is that nothing in the window yields, fires an event or advances a tick. While that holds, the two
 * queries cannot observe different state on the main thread and the window is zero-width. Anything
 * inserted there that breaks the property (calling an event, hopping the scheduler) invalidates this
 * paragraph rather than merely extending its list. The real
 * stale-snapshot exposure is <em>inside</em> the damage loop, which iterates one snapshot while
 * {@code damage()} runs and can kill entities the loop has not reached yet; the second query does
 * nothing about that. That exposure is tolerated, and moving to a cached map would neither fix nor
 * worsen it.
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
     * Runs at {@link EventPriority#HIGHEST} with {@code ignoreCancelled = true}.
     *
     * <p>{@code HIGHEST} is the conventional slot for "act after everyone who might cancel, then
     * cause an effect", and causing an effect is exactly what this handler does: it damages other
     * entities. {@code MONITOR} is the one priority where other plugins are entitled to assume
     * nobody mutates anything, and handler order within a priority is registration order -- so at
     * {@code MONITOR} any later-registered {@code MONITOR} handler that reads state near the victim
     * (mob-stacking resolvers, damage indicators, kill-attribution and statistics trackers) could
     * observe entities this arc had already killed. Leaving {@code MONITOR} to the observers it is
     * reserved for also keeps the arc's nested {@code EntityDamageByEntityEvent} chain out of the
     * worst possible slot, where every other plugin has already committed state for the outer event.
     *
     * <p>The cancellation property {@code MONITOR} was originally chosen for mostly survives, because
     * protection plugins <em>conventionally</em> cancel at {@code LOWEST} through {@code HIGH}, all of
     * which run before this. That is a convention third-party plugins follow, not something this
     * repository can verify, which leads to the two costs of the choice -- both real, and neither
     * hypothetical:
     *
     * <ol>
     *   <li><b>A canceller at {@code HIGHEST} can lose to us.</b> Within one priority, handler order
     *       is registration order ({@code HandlerList} keeps an {@code ArrayList} per priority), so a
     *       protection plugin that registers at {@code HIGHEST} precisely to win, and happens to bake
     *       after RedstoneStuff, will cancel an event this handler has already arced from -- dealing
     *       damage inside a region that should have blocked it. Under {@code MONITOR} that was
     *       impossible. It is accepted because the alternative reintroduces the strictly worse
     *       mutating-at-{@code MONITOR} hazard above.
     *   <li><b>{@link EntityDamageEvent#getFinalDamage()} is not strictly final here</b>, since a
     *       {@code MONITOR} handler could still alter a damage modifier. That only affects the coarse
     *       "damage &gt; 0" gate below, whose purpose is not to meter damage but to avoid charging
     *       from a fully blocked hit.
     * </ol>
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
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
        arc(player, victim, victimLocation);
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

    private void arc(Player player, LivingEntity victim, Location origin) {
        double radius = settings.radius();

        List<ArcCandidate> candidates = new ArrayList<>();
        for (Entity nearby : origin.getWorld().getNearbyEntities(origin, radius, radius, radius)) {
            if (nearby instanceof LivingEntity living) {
                candidates.add(new ArcCandidate(
                        living.getUniqueId(),
                        isProtectedFromArcs(living),
                        origin.distanceSquared(living.getLocation())));
            }
        }

        List<UUID> chosen = ArcTargetSelector.select(
                candidates, victim.getUniqueId(), settings.maxTargets(), radius);
        if (chosen.isEmpty()) {
            return;
        }
        // A Set, because the loop below tests membership once per nearby entity: List#contains would
        // make that O(n*m). Distinctness comes from getNearbyEntities yielding distinct entities, NOT
        // from the selector, which maps ids straight through without deduplicating -- so keep
        // Set.copyOf, which tolerates duplicates. Set.of would throw on one.
        Set<UUID> chosenIds = Set.copyOf(chosen);

        // runGuarded owns the release, including on the exception path, so there is no try/finally
        // to hand-roll here. Its false return means a call was already in progress, which cannot
        // happen from here (the handler already returned early on isInside()), so it needs no
        // branch.
        guard.runGuarded(() -> {
            for (Entity nearby : origin.getWorld().getNearbyEntities(origin, radius, radius, radius)) {
                if (nearby instanceof LivingEntity living
                        && chosenIds.contains(living.getUniqueId())) {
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
