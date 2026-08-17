/*
 * RedstoneStuff - custom redstone-themed items with matching textures on Java and Bedrock.
 * Copyright (C) 2026 Carmelo Santana
 *
 * This program is free software: you can redistribute it and/or modify it under the
 * terms of the GNU Affero General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later version.
 * See the LICENSE file at the project root for the full license text.
 */
package org.xpfarm.redstonestuff.command;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.xpfarm.redstonestuff.charge.ChargeSettings;
import org.xpfarm.redstonestuff.config.RedstoneStuffConfig;
import org.xpfarm.redstonestuff.item.RedstoneSword;

/**
 * Exercises {@link RedstoneStuffCommand#isItemEnabled(RedstoneStuffConfig, String)} directly.
 * This is the pure decision logic behind the fix for {@code /redstonestuff give} refusing a
 * disabled item: no {@code CommandSender}/{@code Player}/Bukkit server is needed, since {@link
 * RedstoneStuffConfig} is a plain record and can be built with its canonical constructor, per the
 * task brief's testing constraints.
 */
final class RedstoneStuffCommandTest {

    private static RedstoneStuffConfig configWithSwordEnabled(boolean enabled) {
        return new RedstoneStuffConfig(
                false, // resourcePackEnabled
                "", // resourcePackUrl
                "", // resourcePackSha1
                false, // resourcePackRequired
                "", // resourcePackPrompt
                false, // geyserInstallAssets
                enabled, // redstoneSwordEnabled
                true, // redstoneSwordRecipeEnabled
                false, // packDeliveryEnabled (recomputed by the canonical constructor anyway)
                ChargeSettings.defaults()); // charge
    }

    @Test
    void redstoneSwordIsEnabledWhenConfigEnablesIt() {
        assertTrue(RedstoneStuffCommand.isItemEnabled(configWithSwordEnabled(true), RedstoneSword.ID));
    }

    @Test
    void redstoneSwordIsDisabledWhenConfigDisablesIt() {
        assertFalse(RedstoneStuffCommand.isItemEnabled(configWithSwordEnabled(false), RedstoneSword.ID));
    }

    @Test
    void redstoneSwordEnabledIsIndependentOfRecipeFlag() {
        RedstoneStuffConfig recipeDisabledButItemEnabled = new RedstoneStuffConfig(
                false, "", "", false, "", false,
                true, // redstoneSwordEnabled
                false, // redstoneSwordRecipeEnabled
                false, // packDeliveryEnabled
                ChargeSettings.defaults());
        assertTrue(RedstoneStuffCommand.isItemEnabled(
                recipeDisabledButItemEnabled, RedstoneSword.ID));
    }

    @Test
    void unrecognisedItemIdDefaultsToEnabled() {
        // RedstoneStuffCommandParser already refuses any id ItemRegistry does not recognise
        // before this is reached; this asserts the honest default for that unreachable case
        // rather than special-casing it away.
        assertTrue(RedstoneStuffCommand.isItemEnabled(configWithSwordEnabled(false), "unknown_item"));
    }
}
