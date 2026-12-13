package ru.lobby;

import cn.nukkit.Player;
import cn.nukkit.block.Block;
import cn.nukkit.event.EventHandler;
import cn.nukkit.event.Listener;
import cn.nukkit.event.block.BlockBreakEvent;
import cn.nukkit.event.block.BlockPlaceEvent;
import cn.nukkit.event.entity.EntityDamageByEntityEvent;
import cn.nukkit.event.entity.EntityDamageEvent;
import cn.nukkit.event.player.PlayerDeathEvent;
import cn.nukkit.event.player.PlayerFormRespondedEvent;
import cn.nukkit.event.player.PlayerRespawnEvent;
import cn.nukkit.form.element.ElementButton;
import cn.nukkit.form.response.FormResponseSimple;
import cn.nukkit.form.window.FormWindowSimple;
import cn.nukkit.level.Level;
import cn.nukkit.level.Location;
import cn.nukkit.level.Position;
import cn.nukkit.math.Vector3;
import cn.nukkit.scheduler.Task;
import cn.nukkit.utils.Config;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Режим «Выживание»: спавн, варпы, шахта с восстановлением блоков, PvP-арена.
 * Данные (спавн, варпы, зоны, убийства) лежат в plugins/GameLobby/survival.yml
 */
public class Survival implements Listener {

    private static final int WARPS_ID = 7010;

    private final GameLobby plugin;
    private Config data;

    public Survival(GameLobby plugin) {
        this.plugin = plugin;
        plugin.getDataFolder().mkdirs();
        this.data = new Config(new File(plugin.getDataFolder(), "survival.yml"), Config.YAML);
    }

    public void reload() {
        data.reload();
    }

    // ---------- вспомогательные методы ----------

    private String m(String s) {
        return s.replace('&', '§');
    }

    private Level level(String name) {
        Level lv = plugin.getServer().getLevelByName(name);
        if (lv == null) {
            plugin.getServer().loadLevel(name);
            lv = plugin.getServer().getLevelByName(name);
        }
        return lv;
    }

    public boolean inSurvivalWorld(Level lv) {
        return lv != null && lv.getFolderName().equals(plugin.getConfig().getString("survival.world", "survival"));
    }

    private void putLoc(String key, Location l) {
        data.set(key + ".world", l.getLevel().getFolderName());
        data.set(key + ".x", l.x);
        data.set(key + ".y", l.y);
        data.set(key + ".z", l.z);
        data.set(key + ".yaw", l.yaw);
        data.set(key + ".pitch", l.pitch);
    }

    private Location getLoc(String key) {
        if (!data.exists(key + ".world")) {
            return null;
        }
        Level lv = level(data.getString(key + ".world"));
        if (lv == null) {
            return null;
        }
        return new Location(
                data.getDouble(key + ".x"),
                data.getDouble(key + ".y"),
                data.getDouble(key + ".z"),
                data.getDouble(key + ".yaw"),
                data.getDouble(key + ".pitch"),
                lv);
    }

    private boolean inArea(String area, Position pos) {
        String base = "areas." + area;
        if (pos.getLevel() == null
                || !data.exists(base + ".p1.world")
                || !data.exists(base + ".p2.world")) {
            return false;
        }
        if (!pos.getLevel().getFolderName().equals(data.getString(base + ".p1.world"))) {
            return false;
        }
        int x = (int) Math.floor(pos.x);
        int y = (int) Math.floor(pos.y);
        int z = (int) Math.floor(pos.z);
        int x1 = data.getInt(base + ".p1.x"), y1 = data.getInt(base + ".p1.y"), z1 = data.getInt(base + ".p1.z");
        int x2 = data.getInt(base + ".p2.x"), y2 = data.getInt(base + ".p2.y"), z2 = data.getInt(base + ".p2.z");
        return x >= Math.min(x1, x2) && x <= Math.max(x1, x2)
                && y >= Math.min(y1, y2) && y <= Math.max(y1, y2)
                && z >= Math.min(z1, z2) && z <= Math.max(z1, z2);
    }

    private boolean nearSpawn(Position pos) {
        Location sp = getLoc("spawn");
        if (sp == null || sp.getLevel() != pos.getLevel()) {
            return false;
        }
        double r = plugin.getConfig().getDouble("survival.spawn-protect-radius", 25);
        double dx = pos.x - sp.x;
        double dz = pos.z - sp.z;
        return Math.sqrt(dx * dx + dz * dz) <= r;
    }

    private List<String> warpNames() {
        List<String> list = new ArrayList<>(data.getSection("warps").getKeys(false));
        Collections.sort(list);
        return list;
    }

    // ---------- вход и телепорты ----------

    /** Вход в режим из лобби. */
    public void enter(Player p) {
        plugin.removeMenuItems(p);
        p.setGamemode(Player.SURVIVAL);
        Location sp = getLoc("spawn");
        if (sp == null) {
            Level lv = level(plugin.getConfig().getString("survival.world", "survival"));
            if (lv == null) {
                p.sendMessage(m("&cМир выживания не найден"));
                return;
            }
            Position s = lv.getSafeSpawn();
            sp = new Location(s.x, s.y, s.z, 0, 0, lv);
        }
        p.teleport(sp);
    }

    private boolean tp(Player p, Location l) {
        if (plugin.inLobby(p)) {
            p.sendMessage(m("&cСначала зайди в режим &aВыживание &cчерез меню"));
            return false;
        }
        p.teleport(l);
        return true;
    }

    private void openWarps(Player p) {
        List<String> names = warpNames();
        if (names.isEmpty()) {
            p.sendMessage(m("&cВарпов пока нет"));
            return;
        }
        FormWindowSimple form = new FormWindowSimple(m("&l&6Варпы"), m("Выбери место для телепорта"));
        for (String n : names) {
            form.addButton(new ElementButton(m("&l&a" + n)));
        }
        p.showFormWindow(form, WARPS_ID);
    }

    // ---------- команды ----------

    /** Возвращает true, если команда относится к режиму выживания. */
    public boolean onCommand(Player p, String name, String[] args) {
        switch (name) {
            case "setspawn":
                putLoc("spawn", p.getLocation());
                data.save();
                p.sendMessage(m("&aСпавн выживания установлен"));
                return true;

            case "spawn": {
                Location sp = getLoc("spawn");
                if (sp == null) {
                    p.sendMessage(m("&cСпавн ещё не установлен"));
                } else if (tp(p, sp)) {
                    p.sendMessage(m("&aТелепорт на спавн"));
                }
                return true;
            }

            case "setwarp": {
                if (args.length < 1 || !args[0].toLowerCase().matches("[a-z0-9_]{1,16}")) {
                    p.sendMessage(m("&cИспользуй: /setwarp <имя> (латиница, цифры, _)"));
                    return true;
                }
                putLoc("warps." + args[0].toLowerCase(), p.getLocation());
                data.save();
                p.sendMessage(m("&aВарп &e" + args[0].toLowerCase() + " &aсоздан"));
                return true;
            }

            case "delwarp": {
                if (args.length < 1) {
                    p.sendMessage(m("&cИспользуй: /delwarp <имя>"));
                    return true;
                }
                String key = "warps." + args[0].toLowerCase();
                if (!data.exists(key + ".world")) {
                    p.sendMessage(m("&cТакого варпа нет"));
                    return true;
                }
                data.remove(key);
                data.save();
                p.sendMessage(m("&aВарп удалён"));
                return true;
            }

            case "warps":
                openWarps(p);
                return true;

            case "warp": {
                if (args.length < 1) {
                    openWarps(p);
                    return true;
                }
                Location l = getLoc("warps." + args[0].toLowerCase());
                if (l == null) {
                    p.sendMessage(m("&cТакого варпа нет. Список: /warps"));
                } else if (tp(p, l)) {
                    p.sendMessage(m("&aТелепорт на варп &e" + args[0].toLowerCase()));
                }
                return true;
            }

            case "area": {
                if (args.length < 2
                        || !(args[0].equalsIgnoreCase("mine") || args[0].equalsIgnoreCase("pvp"))
                        || !(args[1].equals("1") || args[1].equals("2"))) {
                    p.sendMessage(m("&cИспользуй: /area <mine|pvp> <1|2>"));
                    return true;
                }
                String base = "areas." + args[0].toLowerCase() + ".p" + args[1];
                data.set(base + ".world", p.getLevel().getFolderName());
                data.set(base + ".x", (int) Math.floor(p.x));
                data.set(base + ".y", (int) Math.floor(p.y));
                data.set(base + ".z", (int) Math.floor(p.z));
                data.save();
                p.sendMessage(m("&aТочка " + args[1] + " зоны &e" + args[0].toLowerCase() + " &aсохранена"));
                return true;
            }

            case "kills": {
                int k = data.getInt("kills." + p.getName().toLowerCase().replace(' ', '_'), 0);
                p.sendMessage(m("&fТвои убийства на арене: &e" + k));
                return true;
            }
        }
        return false;
    }

    // ---------- формы ----------

    @EventHandler
    public void onForm(PlayerFormRespondedEvent e) {
        if (e.getFormID() != WARPS_ID || e.wasClosed() || !(e.getResponse() instanceof FormResponseSimple)) {
            return;
        }
        int id = ((FormResponseSimple) e.getResponse()).getClickedButtonId();
        List<String> names = warpNames();
        if (id < 0 || id >= names.size()) {
            return;
        }
        Location l = getLoc("warps." + names.get(id));
        if (l != null) {
            tp(e.getPlayer(), l);
        }
    }

    // ---------- блоки: защита и шахта ----------

    @EventHandler
    public void onBreak(BlockBreakEvent e) {
        Block b = e.getBlock();
        if (e.isCancelled() || !inSurvivalWorld(b.getLevel())) {
            return;
        }
        Player p = e.getPlayer();

        if (inArea("mine", b)) {
            scheduleRegen(b);
            return;
        }
        if (p.isOp()) {
            return;
        }
        if (inArea("pvp", b) || nearSpawn(b)) {
            e.setCancelled(true);
            p.sendMessage(m("&cЗдесь нельзя ломать блоки"));
        }
    }

    @EventHandler
    public void onPlace(BlockPlaceEvent e) {
        Block b = e.getBlock();
        if (e.isCancelled() || !inSurvivalWorld(b.getLevel())) {
            return;
        }
        Player p = e.getPlayer();
        if (p.isOp()) {
            return;
        }
        if (inArea("mine", b) || inArea("pvp", b) || nearSpawn(b)) {
            e.setCancelled(true);
            p.sendMessage(m("&cЗдесь нельзя ставить блоки"));
        }
    }

    private void scheduleRegen(Block b) {
        final Level lv = b.getLevel();
        final int id = b.getId();
        final int meta = b.getDamage();
        final Vector3 pos = new Vector3(b.getFloorX(), b.getFloorY(), b.getFloorZ());
        int ticks = plugin.getConfig().getInt("survival.mine-regen-seconds", 30) * 20;

        plugin.getServer().getScheduler().scheduleDelayedTask(plugin, new Task() {
            @Override
            public void onRun(int currentTick) {
                if (lv.getBlock(pos).getId() == Block.AIR) {
                    lv.setBlock(pos, Block.get(id, meta));
                }
            }
        }, ticks);
    }

    // ---------- PvP-арена ----------

    @EventHandler
    public void onPvp(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player) || !(e.getDamager() instanceof Player)) {
            return;
        }
        Player victim = (Player) e.getEntity();
        Player attacker = (Player) e.getDamager();
        if (!inSurvivalWorld(victim.getLevel())) {
            return;
        }
        if (!plugin.getConfig().getBoolean("survival.pvp-only-in-arena", true)) {
            return;
        }
        if (!inArea("pvp", victim) || !inArea("pvp", attacker)) {
            e.setCancelled(true);
            attacker.sendMessage(m("&cPvP разрешено только на арене (/warp pvp)"));
        }
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        Player victim = e.getEntity();
        if (!inSurvivalWorld(victim.getLevel()) || !inArea("pvp", victim)) {
            return;
        }
        e.setKeepInventory(true);
        e.setKeepExperience(true);

        EntityDamageEvent last = victim.getLastDamageCause();
        if (last instanceof EntityDamageByEntityEvent
                && ((EntityDamageByEntityEvent) last).getDamager() instanceof Player) {
            Player killer = (Player) ((EntityDamageByEntityEvent) last).getDamager();
            String key = "kills." + killer.getName().toLowerCase().replace(' ', '_');
            data.set(key, data.getInt(key, 0) + 1);
            data.save();
            plugin.getServer().broadcastMessage(
                    m("&c" + killer.getName() + " &7убил &c" + victim.getName() + " &7на арене"));
        }
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        if (!inSurvivalWorld(p.getLevel())) {
            return;
        }
        Location sp = getLoc("spawn");
        if (sp != null) {
            e.setRespawnPosition(sp);
        }
    }
}
