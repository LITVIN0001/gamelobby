package ru.lobby;

import cn.nukkit.Player;
import cn.nukkit.command.Command;
import cn.nukkit.command.CommandSender;
import cn.nukkit.event.EventHandler;
import cn.nukkit.event.Listener;
import cn.nukkit.event.block.BlockBreakEvent;
import cn.nukkit.event.block.BlockPlaceEvent;
import cn.nukkit.event.entity.EntityDamageEvent;
import cn.nukkit.event.player.PlayerDropItemEvent;
import cn.nukkit.event.player.PlayerFoodLevelChangeEvent;
import cn.nukkit.event.player.PlayerFormRespondedEvent;
import cn.nukkit.event.player.PlayerInteractEvent;
import cn.nukkit.event.player.PlayerJoinEvent;
import cn.nukkit.form.element.ElementButton;
import cn.nukkit.form.response.FormResponseSimple;
import cn.nukkit.form.window.FormWindowSimple;
import cn.nukkit.item.Item;
import cn.nukkit.level.Level;
import cn.nukkit.level.Location;
import cn.nukkit.level.Position;
import cn.nukkit.plugin.PluginBase;

import java.net.InetSocketAddress;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class GameLobby extends PluginBase implements Listener {

    private static final int MENU_ID = 7001;
    private static final int DONATE_ID = 7002;
    private static final int DONATE_INFO_ID = 7003;

    private final Map<UUID, Long> lastUse = new HashMap<>();
    private Survival survival;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        survival = new Survival(this);
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getPluginManager().registerEvents(survival, this);
        getLogger().info("GameLobby включён");
    }

    // ---------- вспомогательные методы ----------

    private String c(String s) {
        return s == null ? "" : s.replace('&', '§').replace("\\n", "\n");
    }

    private String msg(String key) {
        return c(getConfig().getString("messages." + key, ""));
    }

    private Level lobbyLevel() {
        String name = getConfig().getString("lobby.world", "world");
        Level level = getServer().getLevelByName(name);
        if (level == null) {
            getServer().loadLevel(name);
            level = getServer().getLevelByName(name);
        }
        if (level == null) {
            level = getServer().getDefaultLevel();
        }
        return level;
    }

    private Location lobby() {
        Level level = lobbyLevel();
        if (!getConfig().getBoolean("lobby.set", false)) {
            Position s = level.getSafeSpawn();
            return new Location(s.x, s.y, s.z, 0, 0, level);
        }
        return new Location(
                getConfig().getDouble("lobby.x"),
                getConfig().getDouble("lobby.y"),
                getConfig().getDouble("lobby.z"),
                getConfig().getDouble("lobby.yaw"),
                getConfig().getDouble("lobby.pitch"),
                level);
    }

    boolean inLobby(Player p) {
        Level l = lobbyLevel();
        return l != null && p.getLevel() == l;
    }

    private Item menuItem() {
        Item item = Item.get(Item.COMPASS);
        item.setCustomName(c(getConfig().getString("item.name", "&bВыбор режима")));
        return item;
    }

    private boolean isMenuItem(Item item) {
        return item != null
                && item.getId() == Item.COMPASS
                && item.hasCustomName()
                && item.getCustomName().equals(c(getConfig().getString("item.name", "&bВыбор режима")));
    }

    private Item donateItem() {
        Item item = Item.get(Item.EMERALD);
        item.setCustomName(c(getConfig().getString("donate-item.name", "&aДонат")));
        return item;
    }

    private boolean isDonateItem(Item item) {
        return item != null
                && item.getId() == Item.EMERALD
                && item.hasCustomName()
                && item.getCustomName().equals(c(getConfig().getString("donate-item.name", "&aДонат")));
    }

    @SuppressWarnings("rawtypes")
    private void openDonate(Player p) {
        FormWindowSimple form = new FormWindowSimple(
                c(getConfig().getString("donate.title", "Донат")),
                c(getConfig().getString("donate.content", "")));
        List<Map> ranks = getConfig().getMapList("donate.ranks");
        for (Map r : ranks) {
            form.addButton(new ElementButton(c(r.get("name") + "\n&r&8" + r.get("price"))));
        }
        p.showFormWindow(form, DONATE_ID);
    }

    @SuppressWarnings("rawtypes")
    private void openDonateInfo(Player p, int index) {
        List<Map> ranks = getConfig().getMapList("donate.ranks");
        if (index < 0 || index >= ranks.size()) {
            return;
        }
        Map r = ranks.get(index);
        StringBuilder sb = new StringBuilder();
        sb.append("&fЦена: &e").append(r.get("price")).append("\n\n&fВозможности:\n");
        Object perks = r.get("perks");
        if (perks instanceof List) {
            for (Object perk : (List) perks) {
                sb.append("&a• &f").append(perk).append("\n");
            }
        } else if (perks != null) {
            sb.append("&a• &f").append(perks).append("\n");
        }
        sb.append("\n").append(getConfig().getString("donate.pay-text", ""));

        FormWindowSimple form = new FormWindowSimple(c(String.valueOf(r.get("name"))), c(sb.toString()));
        form.addButton(new ElementButton(c("&l&8Назад")));
        p.showFormWindow(form, DONATE_INFO_ID);
    }

    void removeMenuItems(Player p) {
        for (int i = 0; i < p.getInventory().getSize(); i++) {
            Item it = p.getInventory().getItem(i);
            if (isMenuItem(it) || isDonateItem(it)) {
                p.getInventory().clear(i);
            }
        }
    }

    private void giveMenuItem(Player p, int slot, Item menu) {
        if (p.getInventory().getItem(slot).getId() == Item.AIR) {
            p.getInventory().setItem(slot, menu);
        } else {
            p.getInventory().addItem(menu);
        }
    }

    private void giveMenuItems(Player p) {
        removeMenuItems(p);
        giveMenuItem(p, getConfig().getInt("item.slot", 4), menuItem());
        giveMenuItem(p, getConfig().getInt("donate-item.slot", 6), donateItem());
    }

    private void sendToLobby(Player p) {
        p.teleport(lobby());
        p.setGamemode(Player.ADVENTURE);
        p.setHealth(p.getMaxHealth());
        p.getFoodData().setLevel(20);
        giveMenuItems(p);
    }

    // ---------- меню ----------

    @SuppressWarnings("rawtypes")
    private void openMenu(Player p) {
        FormWindowSimple form = new FormWindowSimple(
                c(getConfig().getString("menu.title", "Режимы")),
                c(getConfig().getString("menu.content", "")));
        List<Map> modes = getConfig().getMapList("modes");
        for (Map m : modes) {
            form.addButton(new ElementButton(c(String.valueOf(m.get("name")))));
        }
        p.showFormWindow(form, MENU_ID);
    }

    @SuppressWarnings("rawtypes")
    private void runMode(Player p, Map m) {
        String type = String.valueOf(m.get("type")).toLowerCase();
        String value = m.get("value") == null ? "" : String.valueOf(m.get("value"));

        switch (type) {
            case "transfer": {
                int i = value.lastIndexOf(':');
                if (i < 1) {
                    p.sendMessage(msg("bad-transfer"));
                    return;
                }
                try {
                    String host = value.substring(0, i);
                    int port = Integer.parseInt(value.substring(i + 1));
                    p.transfer(new InetSocketAddress(host, port));
                } catch (NumberFormatException ex) {
                    p.sendMessage(msg("bad-transfer"));
                }
                break;
            }
            case "survival":
                survival.enter(p);
                break;
            case "world": {
                Level level = getServer().getLevelByName(value);
                if (level == null) {
                    getServer().loadLevel(value);
                    level = getServer().getLevelByName(value);
                }
                if (level == null) {
                    p.sendMessage(msg("no-world"));
                    return;
                }
                removeMenuItems(p);
                p.teleport(level.getSafeSpawn());
                String gm = m.get("gamemode") == null ? "survival" : String.valueOf(m.get("gamemode")).toLowerCase();
                switch (gm) {
                    case "creative": p.setGamemode(Player.CREATIVE); break;
                    case "adventure": p.setGamemode(Player.ADVENTURE); break;
                    default: p.setGamemode(Player.SURVIVAL);
                }
                break;
            }
            case "command":
                getServer().dispatchCommand(p, value);
                break;
            case "console":
                getServer().dispatchCommand(getServer().getConsoleSender(), value.replace("{player}", p.getName()));
                break;
            default:
                p.sendMessage(msg("soon"));
        }
    }

    // ---------- события ----------

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        e.setJoinMessage("");
        if (!survival.inSurvivalWorld(p.getLevel())) {
            sendToLobby(p);
        }
        p.sendMessage(msg("welcome").replace("{player}", p.getName()));
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        if (isMenuItem(e.getItem())) {
            e.setCancelled(true);
            long now = System.currentTimeMillis();
            Long last = lastUse.get(p.getUniqueId());
            if (last != null && now - last < 500) {
                return;
            }
            lastUse.put(p.getUniqueId(), now);
            openMenu(p);
        } else if (isDonateItem(e.getItem())) {
            e.setCancelled(true);
            long now = System.currentTimeMillis();
            Long last = lastUse.get(p.getUniqueId());
            if (last != null && now - last < 500) {
                return;
            }
            lastUse.put(p.getUniqueId(), now);
            openDonate(p);
        } else if (inLobby(p) && !p.isOp()) {
            e.setCancelled(true);
        }
    }

    @SuppressWarnings("rawtypes")
    @EventHandler
    public void onForm(PlayerFormRespondedEvent e) {
        if (e.getFormID() == DONATE_ID && !e.wasClosed() && e.getResponse() instanceof FormResponseSimple) {
            openDonateInfo(e.getPlayer(), ((FormResponseSimple) e.getResponse()).getClickedButtonId());
            return;
        }
        if (e.getFormID() == DONATE_INFO_ID) {
            if (!e.wasClosed()) {
                openDonate(e.getPlayer());
            }
            return;
        }
        if (e.getFormID() != MENU_ID || e.wasClosed()) {
            return;
        }
        if (!(e.getResponse() instanceof FormResponseSimple)) {
            return;
        }
        int id = ((FormResponseSimple) e.getResponse()).getClickedButtonId();
        List<Map> modes = getConfig().getMapList("modes");
        if (id < 0 || id >= modes.size()) {
            return;
        }
        runMode(e.getPlayer(), modes.get(id));
    }

    @EventHandler
    public void onBreak(BlockBreakEvent e) {
        if (inLobby(e.getPlayer()) && !e.getPlayer().isOp()) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onPlace(BlockPlaceEvent e) {
        if (inLobby(e.getPlayer()) && !e.getPlayer().isOp()) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent e) {
        if (inLobby(e.getPlayer())) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onHunger(PlayerFoodLevelChangeEvent e) {
        if (inLobby(e.getPlayer())) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player)) {
            return;
        }
        Player p = (Player) e.getEntity();
        if (!inLobby(p)) {
            return;
        }
        e.setCancelled(true);
        if (e.getCause() == EntityDamageEvent.DamageCause.VOID) {
            p.teleport(lobby());
        }
    }

    // ---------- команды ----------

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        String name = cmd.getName().toLowerCase();

        if (name.equals("lobbyreload")) {
            reloadConfig();
            survival.reload();
            sender.sendMessage("§aКонфиг перезагружен");
            return true;
        }

        if (!(sender instanceof Player)) {
            sender.sendMessage("Только для игроков");
            return true;
        }
        Player p = (Player) sender;

        if (survival.onCommand(p, name, args)) {
            return true;
        }

        switch (name) {
            case "lobby":
                sendToLobby(p);
                return true;
            case "modes":
                openMenu(p);
                return true;
            case "donate":
                openDonate(p);
                return true;
            case "setlobby": {
                Location l = p.getLocation();
                getConfig().set("lobby.set", true);
                getConfig().set("lobby.world", p.getLevel().getFolderName());
                getConfig().set("lobby.x", l.x);
                getConfig().set("lobby.y", l.y);
                getConfig().set("lobby.z", l.z);
                getConfig().set("lobby.yaw", l.yaw);
                getConfig().set("lobby.pitch", l.pitch);
                getConfig().save();
                p.sendMessage("§aТочка лобби установлена");
                return true;
            }
        }
        return false;
    }
}
