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

import java.util.Objects;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

/**
 * All player-facing feedback for the charge mechanic: particles, sound and action bar.
 *
 * <h2>Why this is effects-only</h2>
 *
 * <p>Everything here is server-driven, so Geyser translates it and Bedrock players see the same
 * thing Java players do. That is the whole reason the mechanic is built from effects rather than
 * from an item stat: Geyser cannot show custom item attributes to a Bedrock client
 * (GeyserMC/Geyser#6266), so a stat-based power would be felt and never explained.
 *
 * <p>Deliberately untested. It touches Bukkit types throughout, and this project has no MockBukkit
 * by choice, so it is kept free of decisions -- no target selection, no damage, no branching beyond
 * a pitch calculation -- leaving nothing worth asserting.
 *
 * <p>The particle and sound constants are <em>intended</em> and were not verified against a Bedrock
 * client when written. Confirm each during the play-test and substitute freely if one does not
 * translate; nothing here depends on these specific identifiers, only on some server-driven effect
 * in each role.
 *
 * <p>Two different claims about those constants are worth keeping apart. That each one <em>exists in
 * the API this compiles against</em> is verified: {@code Particle.ELECTRIC_SPARK},
 * {@code Sound.BLOCK_LEVER_CLICK} and {@code Sound.ENTITY_LIGHTNING_BOLT_THUNDER} were each read
 * out of the {@code paper-api} 26.1.2.build.74-stable jar, and the compiler would reject a
 * misspelling of any of them. That each one <em>reaches a Bedrock client and reads as intended</em>
 * is not verified and cannot be from a build; that is what the play-test is for.
 *
 * <h2>Deliberately unenforced</h2>
 *
 * <p>Unlike {@link ChargeTracker}, the two effect methods do not null-check their arguments. They
 * are called only from this plugin's own hit handling, always with a player and a location that came
 * from the event being handled, so a null would be a wiring mistake in code this package owns rather
 * than untrusted input -- and it already fails immediately, on the first dereference, one frame
 * deeper than an explicit check would report it. The constructor does check {@code settings},
 * because that reference is stored and would otherwise fail later and further away.
 *
 * <p>{@code at} must carry a loaded world. {@link Location#getWorld()} is annotated
 * {@code @UndefinedNullability} in this API version, so a location built without one (a
 * deserialised location, or one whose world has since unloaded) is not usable here; nothing in this
 * class tries to recover from it.
 */
public final class ChargeFeedback {

    private static final Particle CHARGE_PARTICLE = Particle.ELECTRIC_SPARK;
    private static final Sound CHARGE_SOUND = Sound.BLOCK_LEVER_CLICK;
    private static final Sound DISCHARGE_SOUND = Sound.ENTITY_LIGHTNING_BOLT_THUNDER;

    private final ChargeSettings settings;

    /** @param settings supplies {@code hitsToCharge} for the readout; must not be null */
    public ChargeFeedback(ChargeSettings settings) {
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    /**
     * Sparks, a rising click, and a charge readout, after a hit that did not discharge.
     *
     * @param player who hears the sound and reads the action bar; must not be null
     * @param at where the particles appear; must not be null and must have a loaded world
     * @param level the charge level just reached, as reported by {@link ChargeResult#level()}
     */
    public void onCharge(Player player, Location at, int level) {
        int particles = 4 * level;
        at.getWorld().spawnParticle(CHARGE_PARTICLE, at, particles, 0.3, 0.3, 0.3, 0.0);

        // Pitch climbs with charge so the player hears progress without reading anything.
        float pitch = 0.8f + (0.4f * level);
        player.playSound(at, CHARGE_SOUND, 0.6f, pitch);

        player.sendActionBar(Component.text(meter(level) + "  Charged " + level + "/"
                + settings.hitsToCharge(), NamedTextColor.RED));
    }

    /**
     * A thunder crack and a burst of sparks, on the hit that releases the charge.
     *
     * @param player who hears the sound and reads the action bar; must not be null
     * @param at where the particles appear; must not be null and must have a loaded world
     */
    public void onDischarge(Player player, Location at) {
        at.getWorld().spawnParticle(CHARGE_PARTICLE, at, 40, 1.0, 1.0, 1.0, 0.1);
        // Quiet: a full-volume thunder clap indoors is startling, and this fires often.
        player.playSound(at, DISCHARGE_SOUND, 0.4f, 1.6f);
        player.sendActionBar(Component.text("⚡ DISCHARGED", NamedTextColor.GOLD));
    }

    /** e.g. two of three reads {@code ⚡⚡○}. */
    private String meter(int level) {
        return "⚡".repeat(Math.max(0, level))
                + "○".repeat(Math.max(0, settings.hitsToCharge() - level));
    }
}
