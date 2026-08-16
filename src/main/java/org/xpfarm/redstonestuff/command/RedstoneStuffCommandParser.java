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

import java.util.Locale;
import org.xpfarm.redstonestuff.item.ItemRegistry;
import org.xpfarm.redstonestuff.item.RedstoneSword;

/**
 * Turns {@code /redstonestuff}'s raw {@code String[] args} into a {@link CommandRequest}.
 *
 * <p>This is the entire argument-parsing and decision surface of the command, deliberately pulled
 * out of {@link RedstoneStuffCommand} so it is a pure function of plain values -- no {@code
 * CommandSender}, no {@code Player}, no Bukkit server -- and therefore unit-testable per the task
 * brief. {@link RedstoneStuffCommand} is reduced to resolving a {@link CommandRequest} into Bukkit
 * calls (permission checks, resolving an online player, sending messages), which is why that class
 * is not unit-tested: everything it depends on that *can* be tested, is tested here instead.
 *
 * <h2>Case handling</h2>
 *
 * <p>The subcommand name and the {@code give} item id are both matched case-insensitively and
 * normalised to lowercase before being placed in the returned {@link CommandRequest}. Bedrock
 * players type into a Java-style chat box through Geyser's on-screen keyboard, where accidental
 * capitalisation is common; refusing an otherwise-correct command over case would be an
 * accessibility regression, not a safety feature. The target player name is left exactly as typed
 * -- Bukkit's own player lookups are already case-insensitive, and no normalisation of a player
 * name is meaningful here.
 */
public final class RedstoneStuffCommandParser {

    private static final String USAGE = "Usage: /redstonestuff <give|pack|reload>";
    private static final String GIVE_USAGE = "Usage: /redstonestuff give [player] [item]";

    private RedstoneStuffCommandParser() {}

    /** Parses {@code args} (the portion after {@code /redstonestuff} itself) into a request. */
    public static CommandRequest parse(String[] args) {
        if (args == null || args.length == 0) {
            return new CommandRequest.Unknown("No subcommand given. " + USAGE);
        }

        String subcommand = args[0].toLowerCase(Locale.ROOT);
        return switch (subcommand) {
            case "give" -> parseGive(args);
            case "pack" -> parseNoArgSubcommand(args, "pack", new CommandRequest.Pack());
            case "reload" -> parseNoArgSubcommand(args, "reload", new CommandRequest.Reload());
            default -> new CommandRequest.Unknown(
                    "Unknown subcommand '" + args[0] + "'. " + USAGE);
        };
    }

    private static CommandRequest parseGive(String[] args) {
        // args[0] is "give"; up to two more arguments (player, item) are accepted.
        if (args.length > 3) {
            return new CommandRequest.Unknown(
                    "Too many arguments for give (" + (args.length - 1) + " given, at most 2 "
                            + "expected). " + GIVE_USAGE);
        }

        String target = args.length >= 2 ? args[1] : null;
        String rawItemId = args.length >= 3 ? args[2] : RedstoneSword.ID;
        String itemId = rawItemId.toLowerCase(Locale.ROOT);

        if (!ItemRegistry.ids().contains(itemId)) {
            return new CommandRequest.Unknown("Unknown item '" + rawItemId + "'. Valid items: "
                    + String.join(", ", ItemRegistry.ids()));
        }

        return new CommandRequest.Give(target, itemId);
    }

    private static CommandRequest parseNoArgSubcommand(
            String[] args, String name, CommandRequest result) {
        if (args.length > 1) {
            return new CommandRequest.Unknown(
                    name + " takes no arguments. Usage: /redstonestuff " + name);
        }
        return result;
    }
}
