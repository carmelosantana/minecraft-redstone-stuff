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

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.xpfarm.redstonestuff.RedstoneStuffPlugin;
import org.xpfarm.redstonestuff.config.RedstoneStuffConfig;
import org.xpfarm.redstonestuff.item.ItemRegistry;
import org.xpfarm.redstonestuff.item.RedstoneSword;

/**
 * The Bukkit-facing half of {@code /redstonestuff}: a thin dispatcher over {@link
 * RedstoneStuffCommandParser}.
 *
 * <p>Every decision about <em>what</em> the command means is already made by {@link
 * RedstoneStuffCommandParser#parse(String[])} before this class sees it. What is left here --
 * permission checks, resolving a target name to an online {@link Player}, mutating an inventory,
 * sending messages -- all requires a live {@link CommandSender}/{@link Player}/server and is not
 * unit-tested, per the task brief's testing constraints (no MockBukkit, no constructing {@code
 * Player} or {@code CommandSender}). Every branch below ends in a message to {@code sender}: no
 * failure path is silent, and none lets an exception escape as a stack trace in chat.
 */
public final class RedstoneStuffCommand implements CommandExecutor, TabCompleter {

    private static final List<String> SUBCOMMANDS = List.of("give", "pack", "reload");

    private final RedstoneStuffPlugin plugin;

    public RedstoneStuffCommand(RedstoneStuffPlugin plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin must not be null");
    }

    /** Registers this instance as both the executor and the tab completer for {@code commandName}. */
    public static void register(RedstoneStuffPlugin plugin, String commandName) {
        PluginCommand command = plugin.getCommand(commandName);
        if (command == null) {
            // plugin.yml declares this command; a null PluginCommand here would mean the
            // descriptor and the running server disagree, which PluginDescriptorTest guards
            // against at gate 6. Logging rather than throwing keeps startup from failing over a
            // command that, per that test, cannot actually be missing.
            plugin.getLogger().warning("Command '" + commandName + "' is not registered in "
                    + "plugin.yml; /" + commandName + " will not respond.");
            return;
        }
        RedstoneStuffCommand executor = new RedstoneStuffCommand(plugin);
        command.setExecutor(executor);
        command.setTabCompleter(executor);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        CommandRequest request = RedstoneStuffCommandParser.parse(args);
        if (request instanceof CommandRequest.Give give) {
            handleGive(sender, give);
        } else if (request instanceof CommandRequest.Pack) {
            handlePack(sender);
        } else if (request instanceof CommandRequest.Reload) {
            handleReload(sender);
        } else if (request instanceof CommandRequest.Unknown unknown) {
            sender.sendMessage(error(unknown.reason()));
        }
        return true;
    }

    private void handleGive(CommandSender sender, CommandRequest.Give give) {
        if (!sender.hasPermission("redstonestuff.give")) {
            sender.sendMessage(noPermission());
            return;
        }

        if (!isItemEnabled(plugin.getRedstoneStuffConfig(), give.itemId())) {
            sender.sendMessage(error(
                    "Item '" + give.itemId() + "' is disabled in the configuration."));
            return;
        }

        Player target;
        if (give.target() != null) {
            Player online = Bukkit.getPlayerExact(give.target());
            if (online == null) {
                sender.sendMessage(error("Player '" + give.target() + "' is not online."));
                return;
            }
            target = online;
        } else if (sender instanceof Player senderPlayer) {
            target = senderPlayer;
        } else {
            sender.sendMessage(error(
                    "Console must specify a player: /redstonestuff give <player> [item]"));
            return;
        }

        ItemStack item = ItemRegistry.create(give.itemId()).orElse(null);
        if (item == null) {
            // RedstoneStuffCommandParser already validates itemId against ItemRegistry.ids(), so
            // this is unreachable in practice; kept as a defensive, clearly-worded failure rather
            // than an NPE if that invariant is ever broken.
            sender.sendMessage(error("Unknown item '" + give.itemId() + "'."));
            return;
        }

        Map<Integer, ItemStack> leftover = target.getInventory().addItem(item);
        boolean droppedAny = !leftover.isEmpty();
        if (droppedAny) {
            for (ItemStack remaining : leftover.values()) {
                target.getWorld().dropItemNaturally(target.getLocation(), remaining);
            }
            sender.sendMessage(warning(target.getName() + "'s inventory is full; the item was "
                    + "dropped at their location instead."));
        } else {
            sender.sendMessage(success("Gave " + give.itemId() + " to " + target.getName() + "."));
        }
        if (!target.equals(sender)) {
            if (droppedAny) {
                target.sendMessage(warning("Your inventory is full; a " + give.itemId()
                        + " was dropped at your location instead."));
            } else {
                target.sendMessage(success("You received a " + give.itemId() + "."));
            }
        }
    }

    /**
     * Whether {@code itemId} is available to be given out at all, per {@link
     * RedstoneStuffConfig#redstoneSwordEnabled()}. Deliberately a small, hardcoded mapping rather
     * than a general per-item config framework: {@link RedstoneSword#ID} is the only item with a
     * dedicated {@code enabled} flag today, and this is not the place to speculatively build one
     * for items that do not exist yet. Any other id defaults to enabled, since {@link
     * RedstoneStuffCommandParser#parse(String[])} already refuses any id {@link ItemRegistry} does
     * not recognise before this is reached.
     *
     * <p>Deliberately independent of {@link RedstoneStuffConfig#redstoneSwordRecipeEnabled()}:
     * that flag only gates whether the sword is craftable ({@code
     * RedstoneStuffPlugin.applyRecipeRegistration()}), not whether it exists. {@code enabled:
     * false} withdraws the item entirely (no recipe, and refused here); {@code enabled: true,
     * recipe: false} leaves it givable but not craftable.
     */
    static boolean isItemEnabled(RedstoneStuffConfig config, String itemId) {
        if (RedstoneSword.ID.equals(itemId)) {
            return config.redstoneSwordEnabled();
        }
        return true;
    }

    private void handlePack(CommandSender sender) {
        if (!sender.hasPermission("redstonestuff.pack")) {
            sender.sendMessage(noPermission());
            return;
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage(error("Only a player can request the resource pack."));
            return;
        }

        boolean sent = plugin.getPackDeliveryListener().sendPack(player);
        if (sent) {
            sender.sendMessage(success("Resource pack sent."));
        } else {
            sender.sendMessage(warning("The resource pack is not currently available: it may be "
                    + "disabled or unconfigured, or you may be connected as a Bedrock player, who "
                    + "always receives Bedrock textures from Geyser instead."));
        }
    }

    private void handleReload(CommandSender sender) {
        if (!sender.hasPermission("redstonestuff.reload")) {
            sender.sendMessage(noPermission());
            return;
        }
        plugin.reloadRedstoneStuffState();
        sender.sendMessage(success("Redstone Stuff configuration reloaded."));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 0) {
            return List.of();
        }
        if (args.length == 1) {
            return matchingPrefix(SUBCOMMANDS, args[0]);
        }
        if (args[0].equalsIgnoreCase("give")) {
            if (args.length == 2) {
                return matchingPrefix(
                        Bukkit.getOnlinePlayers().stream().map(Player::getName).toList(), args[1]);
            }
            if (args.length == 3) {
                return matchingPrefix(List.copyOf(ItemRegistry.ids()), args[2]);
            }
        }
        return List.of();
    }

    private static List<String> matchingPrefix(List<String> options, String prefix) {
        String lowerPrefix = prefix.toLowerCase(Locale.ROOT);
        return options.stream()
                .filter(option -> option.toLowerCase(Locale.ROOT).startsWith(lowerPrefix))
                .sorted()
                .toList();
    }

    private static Component noPermission() {
        return error("You do not have permission to do that.");
    }

    private static Component error(String message) {
        return Component.text(message, NamedTextColor.RED);
    }

    private static Component warning(String message) {
        return Component.text(message, NamedTextColor.YELLOW);
    }

    private static Component success(String message) {
        return Component.text(message, NamedTextColor.GREEN);
    }
}
