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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.xpfarm.redstonestuff.item.RedstoneSword;

/**
 * Exercises {@link RedstoneStuffCommandParser#parse(String[])} directly, with plain {@code
 * String[]} inputs and no {@code CommandSender}, {@code Player}, or Bukkit event of any kind, per
 * the task brief's testing constraints.
 */
final class RedstoneStuffCommandParserTest {

    @Test
    void nullArgsIsUnknown() {
        CommandRequest result = RedstoneStuffCommandParser.parse(null);
        assertInstanceOf(CommandRequest.Unknown.class, result);
    }

    @Test
    void noArgsIsUnknown() {
        CommandRequest result = RedstoneStuffCommandParser.parse(new String[] {});
        assertInstanceOf(CommandRequest.Unknown.class, result);
    }

    @Test
    void unknownSubcommandIsUnknownAndNamesTheBadInput() {
        CommandRequest result = RedstoneStuffCommandParser.parse(new String[] {"teleport"});
        assertInstanceOf(CommandRequest.Unknown.class, result);
        String reason = ((CommandRequest.Unknown) result).reason();
        assertTrue(reason.contains("teleport"), "reason should name the unrecognised subcommand: " + reason);
    }

    // -- give --------------------------------------------------------------

    @Test
    void giveWithNoFurtherArgsDefaultsTargetAndItem() {
        CommandRequest result = RedstoneStuffCommandParser.parse(new String[] {"give"});
        CommandRequest.Give give = assertInstanceOf(CommandRequest.Give.class, result);
        assertNull(give.target(), "no target argument means the caller resolves it to the sender");
        assertEquals(RedstoneSword.ID, give.itemId());
    }

    @Test
    void giveWithOnlyPlayerDefaultsItem() {
        CommandRequest result = RedstoneStuffCommandParser.parse(new String[] {"give", "Notch"});
        CommandRequest.Give give = assertInstanceOf(CommandRequest.Give.class, result);
        assertEquals("Notch", give.target());
        assertEquals(RedstoneSword.ID, give.itemId());
    }

    @Test
    void giveWithPlayerAndItem() {
        CommandRequest result =
                RedstoneStuffCommandParser.parse(new String[] {"give", "Notch", RedstoneSword.ID});
        CommandRequest.Give give = assertInstanceOf(CommandRequest.Give.class, result);
        assertEquals("Notch", give.target());
        assertEquals(RedstoneSword.ID, give.itemId());
    }

    @Test
    void giveWithUnknownItemIsUnknown() {
        CommandRequest result =
                RedstoneStuffCommandParser.parse(new String[] {"give", "Notch", "diamond_pickaxe"});
        assertInstanceOf(CommandRequest.Unknown.class, result);
    }

    @Test
    void giveWithTooManyArgsIsUnknown() {
        CommandRequest result = RedstoneStuffCommandParser.parse(
                new String[] {"give", "Notch", RedstoneSword.ID, "extra"});
        assertInstanceOf(CommandRequest.Unknown.class, result);
    }

    @Test
    void giveSubcommandIsCaseInsensitive() {
        CommandRequest result = RedstoneStuffCommandParser.parse(new String[] {"GiVe", "Notch"});
        assertInstanceOf(CommandRequest.Give.class, result);
    }

    @Test
    void giveItemIdIsCaseInsensitiveAndNormalised() {
        CommandRequest result = RedstoneStuffCommandParser.parse(
                new String[] {"give", "Notch", "REDSTONE_SWORD"});
        CommandRequest.Give give = assertInstanceOf(CommandRequest.Give.class, result);
        assertEquals(RedstoneSword.ID, give.itemId(), "item id should be normalised to lowercase");
    }

    // -- pack ----------------------------------------------------------------

    @Test
    void packWithNoArgsIsPack() {
        CommandRequest result = RedstoneStuffCommandParser.parse(new String[] {"pack"});
        assertInstanceOf(CommandRequest.Pack.class, result);
    }

    @Test
    void packWithExtraArgsIsUnknown() {
        CommandRequest result = RedstoneStuffCommandParser.parse(new String[] {"pack", "extra"});
        assertInstanceOf(CommandRequest.Unknown.class, result);
    }

    @Test
    void packSubcommandIsCaseInsensitive() {
        CommandRequest result = RedstoneStuffCommandParser.parse(new String[] {"PACK"});
        assertInstanceOf(CommandRequest.Pack.class, result);
    }

    // -- reload ----------------------------------------------------------------

    @Test
    void reloadWithNoArgsIsReload() {
        CommandRequest result = RedstoneStuffCommandParser.parse(new String[] {"reload"});
        assertInstanceOf(CommandRequest.Reload.class, result);
    }

    @Test
    void reloadWithExtraArgsIsUnknown() {
        CommandRequest result = RedstoneStuffCommandParser.parse(new String[] {"reload", "extra"});
        assertInstanceOf(CommandRequest.Unknown.class, result);
    }

    @Test
    void reloadSubcommandIsCaseInsensitive() {
        CommandRequest result = RedstoneStuffCommandParser.parse(new String[] {"Reload"});
        assertInstanceOf(CommandRequest.Reload.class, result);
    }
}
