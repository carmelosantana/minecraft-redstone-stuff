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
 * <p>Every effect here is server-driven, and that is the design intent rather than an
 * implementation detail. The mechanic is built from particles, sounds and action bars -- things the
 * server tells the client to do -- because the alternative was ruled out: the premise this mechanic
 * was designed on is that Geyser cannot carry custom item attributes (GeyserMC/Geyser#6266) or
 * custom enchantment tooltips (GeyserMC/Geyser#5024) to a Bedrock client, so a stat-based power would
 * be felt and never explained.
 * Server-driven effects are the channel chosen because they are the channel Geyser has a chance of
 * translating. Whether each one actually arrives on Bedrock and reads as intended is a separate
 * question, deliberately not asserted here -- see below.
 *
 * <p>Deliberately untested. It touches Bukkit types throughout, and this project has no MockBukkit
 * by choice, so it is kept free of decisions -- no target selection, no damage, no branching beyond
 * a pitch calculation -- leaving nothing worth asserting.
 *
 * <p>The particle and sound identifiers are <em>intended</em> and were not verified against a
 * Bedrock client when written. Confirm each during the play-test and substitute freely if one does
 * not translate; nothing here depends on these specific identifiers, only on some server-driven
 * effect in each role.
 *
 * <p>Two different claims about those identifiers are worth keeping apart. That each one <em>exists
 * in the API this compiles against</em> is verified: {@code Particle.ELECTRIC_SPARK},
 * {@code Sound.BLOCK_LEVER_CLICK} and {@code Sound.ENTITY_LIGHTNING_BOLT_THUNDER} were each read
 * out of the {@code paper-api} 26.1.2.build.74-stable jar, and the compiler would reject a
 * misspelling of any of them. That each one <em>reaches a Bedrock client and reads as intended</em>
 * is not verified and cannot be from a build; that is what the play-test is for.
 *
 * <h2>Why the two sounds are not {@code static final} constants</h2>
 *
 * <p>They must not be, and this is the one shape in this class that is load-bearing rather than
 * stylistic -- do not "tidy" {@code Sound.BLOCK_LEVER_CLICK} and
 * {@code Sound.ENTITY_LIGHTNING_BOLT_THUNDER} back into fields.
 *
 * <p>{@link Sound} is an <em>interface</em> in this API version, not an enum, and its constants are
 * registry lookups: {@code org.bukkit.Sound}'s own class initialiser resolves each field through
 * {@code Registry.SOUNDS}, and {@code Registry}'s initialiser calls
 * {@code RegistryAccess.registryAccess()}, which throws
 * {@code IllegalStateException("No RegistryAccess implementation found")} when no server is running.
 * Held in {@code static final} fields of this class, that failure fired during <em>this class's</em>
 * initialisation, and class-initialisation failure is sticky: the first touch threw
 * {@link ExceptionInInitializerError} and every later access in the same JVM threw
 * {@link NoClassDefFoundError} even once the server was up, so one confusing load-time trace would
 * cost the sword all of its feedback for the whole session. Reproduced in a scratch JVM with
 * paper-api on the classpath and no server, and confirmed gone after the move.
 *
 * <p>Referenced at the call site instead, {@code org.bukkit.Sound} is initialised at the moment of
 * the {@code playSound} call, which only happens with a server running. Loading, initialising and
 * instantiating {@code ChargeFeedback} -- from a unit test, from {@code onLoad()}, or from someone
 * else's static initialiser -- is therefore safe.
 *
 * <p>{@code Particle.ELECTRIC_SPARK} stays a constant: {@link Particle} is a true enum in this API
 * version, so it needs no registry and resolves with no server.
 *
 * <h2>Deliberately unenforced</h2>
 *
 * <p>Unlike {@link ChargeTracker}, the two effect methods do not null-check their arguments. They
 * are called only from this plugin's own hit handling, always with a player and a location that came
 * from the event being handled, so a null would be a wiring mistake in code this package owns rather
 * than untrusted input. Both nulls do surface without an explicit check, but not identically, and
 * the difference is worth stating: {@code at} is dereferenced first, by {@code at.getWorld()}, so a
 * null {@code at} fails before anything has happened; {@code player} is only touched after
 * {@code spawnParticle} has already run, so a null {@code player} spawns the particles and
 * <em>then</em> throws, leaving a half-applied effect rather than failing cleanly. The constructor
 * does check {@code settings}, because that reference is stored and would otherwise fail later and
 * further away.
 *
 * <p>{@code at} must carry a loaded world. {@link Location#getWorld()} is annotated
 * {@code @UndefinedNullability} in this API version, so a location built without one (a
 * deserialised location, or one whose world has since unloaded) is not usable here; nothing in this
 * class tries to recover from it.
 *
 * <p>Nothing here bounds its own workload, and {@code level} is an unvalidated {@code int}. Both the
 * particle count {@code 4 * level} and the meter's length are contained by a chain outside this class,
 * so it is worth naming the whole chain rather than just its last link: {@link ChargeSettings} caps
 * {@code hits-to-charge} at 64, and {@code ChargeTracker} never returns a level above
 * {@code hitsToCharge} (it discharges at that threshold instead of climbing past it). Remove either
 * link and these two expressions are unbounded again -- so a future caller that sources {@code level}
 * from anywhere other than {@code ChargeTracker} owns that bound itself.
 *
 * <h2>Glyphs</h2>
 *
 * <p>{@code ⚡} and {@code ○} depend on each client's <em>default</em> font, on both editions:
 * neither shipped resource pack contains a font asset ({@code src/main/resources/pack/} and
 * {@code src/main/resources/bedrock/} hold textures, models, lang and metadata only), so nothing
 * here guarantees either glyph renders for a Java client any more than for a Bedrock one. Both are
 * plausible in a default font and neither was checked on a real client.
 *
 * <p>That risk is capped by pairing, not by the fonts. Every glyph sits beside text that carries the
 * same meaning -- {@code Charged 2/3} next to the meter, {@code DISCHARGED} next to the bolt -- so a
 * glyph that renders as a replacement box costs polish and not information; the player can still
 * read their charge state.
 */
public final class ChargeFeedback {

    private static final Particle CHARGE_PARTICLE = Particle.ELECTRIC_SPARK;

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

        // Pitch climbs with charge so the player hears progress without reading anything. The
        // formula is calibrated for the shipped hits-to-charge: 3, where the top level lands on
        // exactly 2.0f (0.8f + 0.4f * 3). hits-to-charge is operator-configurable, so a higher
        // setting sends pitch past 2.0, outside the range Minecraft normally uses, and what the
        // client then does with it is unspecified -- not verified against this API version either
        // way, so do not assume it is clamped and do not assume it keeps rising.
        float pitch = 0.8f + (0.4f * level);
        player.playSound(at, Sound.BLOCK_LEVER_CLICK, 0.6f, pitch);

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
        player.playSound(at, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 0.4f, 1.6f);
        player.sendActionBar(Component.text("⚡ DISCHARGED", NamedTextColor.GOLD));
    }

    /** e.g. two of three reads {@code ⚡⚡○}. */
    private String meter(int level) {
        return "⚡".repeat(Math.max(0, level))
                + "○".repeat(Math.max(0, settings.hitsToCharge() - level));
    }
}
