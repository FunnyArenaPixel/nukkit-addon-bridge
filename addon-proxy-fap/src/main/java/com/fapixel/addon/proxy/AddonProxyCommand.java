package com.fapixel.addon.proxy;

import dev.waterdog.waterdogpe.command.Command;
import dev.waterdog.waterdogpe.command.CommandSender;
import dev.waterdog.waterdogpe.command.CommandSettings;

/**
 * /addonproxy status|reload|packs 管理命令。
 */
public class AddonProxyCommand extends Command {

    private final AddonProxyPlugin plugin;

    public AddonProxyCommand(AddonProxyPlugin plugin) {
        super("addonproxy", CommandSettings.builder()
                .setDescription("AddonProxy management")
                .setUsageMessage("/addonproxy <status|reload|packs>")
                .setPermission("addonproxy.command")
                .build());
        this.plugin = plugin;
    }

    @Override
    public boolean onExecute(CommandSender sender, String alias, String[] args) {
        if (args.length == 0 || "status".equalsIgnoreCase(args[0])) {
            var snapshot = plugin.getRepository().snapshot();
            sender.sendMessage("[AddonProxy] " + (snapshot != null
                    ? "packs=" + snapshot.packs().size() + ", revision=" + snapshot.revision()
                    : "snapshot not ready"));
            sender.sendMessage("[AddonProxy] blocks allocated=" + plugin.getBlockIdRegistry().getAll().size()
                    + ", http=" + plugin.getHttpHost() + ":" + plugin.getHttpPort());
            return true;
        }
        if ("reload".equalsIgnoreCase(args[0])) {
            plugin.reload();
            sender.sendMessage("[AddonProxy] Reload triggered, see console log");
            return true;
        }
        if ("packs".equalsIgnoreCase(args[0])) {
            for (var entry : plugin.getRepository().packFiles().entrySet()) {
                sender.sendMessage("[AddonProxy] " + entry.getKey() + " -> " + entry.getValue());
            }
            return true;
        }
        sender.sendMessage("Usage: /addonproxy <status|reload|packs>");
        return false;
    }
}
