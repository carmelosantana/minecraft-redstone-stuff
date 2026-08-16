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

/**
 * The result of parsing {@code /redstonestuff}'s {@code String[] args}, as a small closed set of
 * plain-value outcomes.
 *
 * <p>Deliberately holds no {@code CommandSender}, {@code Player}, or Bukkit type of any kind --
 * every value here is a plain {@link String} or nothing at all -- so {@link
 * RedstoneStuffCommandParser#parse(String[])} is exercisable by a plain JUnit test with no server
 * running, per the task brief's testing constraints. The Bukkit-dependent half (resolving a target
 * name to an online {@code Player}, checking permissions, sending messages) lives entirely in
 * {@link RedstoneStuffCommand}, which is a thin dispatcher over this sealed type and is not
 * unit-tested for that reason.
 */
public sealed interface CommandRequest {

    /**
     * @param target the raw player name argument, or {@code null} if omitted (the caller resolves
     *     {@code null} to the command sender, when the sender is a player)
     * @param itemId the item id to give, already validated against {@link
     *     org.xpfarm.redstonestuff.item.ItemRegistry#ids()} and normalised to lowercase -- never
     *     an id {@link org.xpfarm.redstonestuff.item.ItemRegistry} does not recognise, and never
     *     {@code null} (an omitted item argument is defaulted to {@link
     *     org.xpfarm.redstonestuff.item.RedstoneSword#ID} by the parser, not left {@code null} here)
     */
    record Give(String target, String itemId) implements CommandRequest {}

    /** {@code /redstonestuff pack}, with no arguments. */
    record Pack() implements CommandRequest {}

    /** {@code /redstonestuff reload}, with no arguments. */
    record Reload() implements CommandRequest {}

    /**
     * Every input the parser rejects, with a player-facing explanation of why. Covers no args, an
     * unrecognised subcommand, too many arguments for a given subcommand, and an unrecognised item
     * id for {@code give}.
     *
     * @param reason a complete, player-facing sentence -- {@link RedstoneStuffCommand} sends this
     *     verbatim, it does not wrap or rephrase it
     */
    record Unknown(String reason) implements CommandRequest {}
}
