package com.fapixel.addon.runtime;

import cn.nukkit.command.Command;
import cn.nukkit.command.CommandSender;

/**
 * /addonruntime status|reload 管理命令。
 */
public class AddonRuntimeCommand extends Command {

    private final AddonRuntimePlugin plugin;

    public AddonRuntimeCommand(AddonRuntimePlugin plugin) {
        super("addonruntime", "AddonRuntime 管理命令", "/addonruntime <status|reload>");
        setPermission("addonruntime.admin");
        this.plugin = plugin;
    }

    @Override
    public boolean execute(CommandSender sender, String commandLabel, String[] args) {
        if (!testPermission(sender)) {
            return false;
        }
        if (args.length == 0 || "status".equalsIgnoreCase(args[0])) {
            AddonRegistrar registrar = plugin.getRegistrar();
            sender.sendMessage("§a[AddonRuntime] " + (registrar != null && registrar.isReady()
                    ? "就绪, revision=" + registrar.appliedRevision()
                    : "未就绪（WDPE 不可达或未应用快照）"));
            AddonIndex index = plugin.getIndex();
            sender.sendMessage("§a  blocks=" + index.blocks().size()
                    + ", items=" + index.items().size()
                    + ", entities=" + index.entities().size());
            return true;
        }
        if ("reload".equalsIgnoreCase(args[0])) {
            plugin.reload();
            sender.sendMessage("§a[AddonRuntime] 已触发重载，详见服务器日志");
            return true;
        }
        sender.sendMessage("§c用法: /addonruntime <status|reload>");
        return false;
    }
}
