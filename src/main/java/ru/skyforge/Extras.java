package ru.skyforge;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.SkullMeta;

class Extras implements Listener {
    private static final int[] WEIGHTS = {0, 40, 70, 30, 20, 10, 5, 1};
    private static final int CASE_PRICE = 50;
    private final SkyForge pl;
    final Map<UUID, Location> pos1 = new HashMap<>(), pos2 = new HashMap<>();

    Extras(SkyForge pl) {
        this.pl = pl;
        for (String id : keys("quests")) {
            String k = "quests." + id + ".";
            if ("ELDER_GUARDIAN".equals(pl.data.getString(k + "target")) && pl.data.getInt(k + "count") == 3) {
                pl.data.set(k + "type", "bring");
                pl.data.set(k + "target", "COBBLESTONE");
                set(k + "count", 3000);
            }
        }
    }

    long kantik(UUID u) { return pl.data.getLong("kantik." + u); }
    private void set(String k, Object v) { pl.data.set(k, v); pl.save(); }
    private int blockLimit(Player p) { return 1000 << pl.rank(p); }
    private Set<String> keys(String path) {
        ConfigurationSection s = pl.data.getConfigurationSection(path);
        return s == null ? Set.of() : s.getKeys(false);
    }
    private boolean spendKantik(Player p, long n) {
        if (kantik(p.getUniqueId()) < n) { p.sendMessage("§cНе хватает кантиков"); return false; }
        set("kantik." + p.getUniqueId(), kantik(p.getUniqueId()) - n);
        return true;
    }
    private void setRank(Player p, int r) {
        set("rank." + p.getUniqueId(), r);
        pl.prefix(p);
        p.sendMessage("§6Твой донат: " + SkyForge.RANKS[r]);
    }

    boolean command(Player p, String c, String[] a) {
        UUID u = p.getUniqueId();
        boolean admin = p.hasPermission("skyforge.admin");
        String sub = a.length > 0 ? a[0].toLowerCase() : "";
        switch (c) {
            case "sethome", "home" -> {
                String name = a.length > 0 ? sub : "home";
                if (!name.matches("[a-zа-я0-9_]{1,16}")) { p.sendMessage("§cИмя: буквы и цифры"); return true; }
                String k = "homes." + u + "." + name;
                if (c.equals("sethome")) {
                    if (!pl.data.contains(k) && keys("homes." + u).size() >= Ranks.HOMES[pl.rank(p)]) p.sendMessage("§cЛимит домов: " + Ranks.HOMES[pl.rank(p)]);
                    else { set(k, p.getLocation()); p.sendMessage("§aДом " + name + " сохранён"); }
                } else {
                    Location h = pl.data.getLocation(k);
                    if (h != null) p.teleport(h); else p.sendMessage("§cТвои дома: " + keys("homes." + u));
                }
            }
            case "balance" -> p.sendMessage("§eМонеты: " + pl.bal(u) + " §bКантики: " + kantik(u));
            case "kantik" -> {
                Player t = a.length > 1 ? Bukkit.getPlayerExact(a[0]) : null;
                long n = a.length > 1 ? SkyForge.num(a[1]) : -1;
                if (!admin || t == null || n < 0) p.sendMessage("§cАдмин: /kantik <игрок> <сумма>");
                else set("kantik." + t.getUniqueId(), kantik(t.getUniqueId()) + n);
            }
            case "dshop" -> {
                if (sub.equals("case")) {
                    if (spendKantik(p, CASE_PRICE)) set("keys." + u, pl.data.getInt("keys." + u) + 1);
                    return true;
                }
                int r = Arrays.asList(SkyForge.RANKS).indexOf(sub);
                if (r > pl.rank(p)) { if (spendKantik(p, SkyForge.PRICES[r])) setRank(p, r); }
                else {
                    p.sendMessage("§b/dshop case (" + CASE_PRICE + " кантиков) или /dshop <донат>");
                    for (int i = 1; i < 8; i++) p.sendMessage(SkyForge.RANKS[i] + ": " + SkyForge.PRICES[i]);
                }
            }
            case "bounty" -> openBounty(p);
            case "rgg" -> {
                pl.give(p, pl.custom("wand"));
                p.sendMessage("§eЛКМ точка 1, ПКМ точка 2, потом /rg claim <имя>");
            }
            case "rg" -> {
                if (sub.equals("block") && regionAt(p.getLocation()) == null) pl.give(p, pl.custom("privat"));
                else region(p, sub, a);
            }
            case "pvpzone" -> pvpZone(p, sub, a, admin);
            case "setcase" -> {
                if (!admin) { p.sendMessage("§cТолько для админа"); return true; }
                var dir = p.getLocation().getDirection().setY(0).normalize().multiply(2);
                Block b = p.getLocation().add(dir).getBlock();
                if (!b.getType().isAir()) b = b.getRelative(0, 1, 0);
                if (!b.getType().isAir()) { p.sendMessage("§cВстань там, где перед тобой есть свободное место"); return true; }
                b.setType(Material.PURPLE_SHULKER_BOX);
                ArmorStand name = p.getWorld().spawn(b.getLocation().add(.5, 1.1, .5), ArmorStand.class, s -> {
                    s.setInvisible(true);
                    s.setMarker(true);
                    s.setGravity(false);
                    s.setCustomName("§d§lКЕЙС §7(ПКМ)");
                    s.setCustomNameVisible(true);
                });
                set("cases." + caseId(b), name.getUniqueId().toString());
                p.sendMessage("§aКейс установлен");
            }
            case "delcase" -> {
                Block b = p.getTargetBlockExact(5);
                if (!admin || b == null || !isCase(b)) { p.sendMessage("§cАдмин: смотри на кейс"); return true; }
                Entity name = Bukkit.getEntity(UUID.fromString(pl.data.getString("cases." + caseId(b))));
                if (name != null) name.remove();
                set("cases." + caseId(b), null);
                b.setType(Material.AIR);
                p.sendMessage("§aКейс удалён");
            }
            case "givecase" -> {
                Player t = a.length > 1 ? Bukkit.getPlayerExact(a[0]) : null;
                long n = a.length > 1 ? SkyForge.num(a[1]) : -1;
                if (!admin || t == null || n < 0) p.sendMessage("§cАдмин: /givecase <ник> <число>");
                else set("keys." + t.getUniqueId(), pl.data.getInt("keys." + t.getUniqueId()) + n);
            }
            case "case" -> p.sendMessage("§dТвоих кейсов: " + pl.data.getInt("keys." + u) + ". Открыть: ПКМ по кейсу на спавне");
            case "quest" -> quest(p, sub, a, admin);
            default -> { return false; }
        }
        return true;
    }

    // PvP-зоны (на всю высоту)
    private void pvpZone(Player p, String sub, String[] a, boolean admin) {
        if (!admin) { p.sendMessage("§cТолько для админа"); return; }
        String id = a.length > 1 ? a[1].toLowerCase() : "";
        boolean named = id.matches("[a-zа-я0-9_]{1,16}");
        if (sub.isEmpty()) {
            p.getInventory().addItem(pl.custom("pvpwand"));
            p.sendMessage("§eЛКМ и ПКМ: два угла. Потом /pvpzone on|off <имя>. Зоны: " + keys("pvp"));
        } else if (sub.equals("delete") && named) {
            set("pvp." + id, null);
            p.sendMessage("§aЗона удалена");
        } else if ((sub.equals("on") || sub.equals("off")) && named) {
            Location l1 = pos1.get(p.getUniqueId()), l2 = pos2.get(p.getUniqueId());
            if (l1 == null || l2 == null || l1.getWorld() != l2.getWorld()) { p.sendMessage("§cСначала выдели две точки"); return; }
            String k = "pvp." + id + ".";
            pl.data.set(k + "pvp", sub.equals("on"));
            pl.data.set(k + "world", l1.getWorld().getName());
            pl.data.set(k + "x1", Math.min(l1.getBlockX(), l2.getBlockX()));
            pl.data.set(k + "x2", Math.max(l1.getBlockX(), l2.getBlockX()));
            pl.data.set(k + "z1", Math.min(l1.getBlockZ(), l2.getBlockZ()));
            pl.data.set(k + "z2", Math.max(l1.getBlockZ(), l2.getBlockZ()));
            pl.save();
            p.sendMessage("§aЗона " + id + ": PvP " + (sub.equals("on") ? "включено" : "выключено"));
        } else p.sendMessage("§c/pvpzone, /pvpzone on|off|delete <имя>");
    }
    // true, если точка в зоне без PvP; внутри такой зоны зона "on" делает арену
    private boolean safe(Location l) {
        boolean off = false;
        for (String id : keys("pvp")) {
            var s = pl.data.getConfigurationSection("pvp." + id);
            if (!s.getString("world").equals(l.getWorld().getName())
                || l.getBlockX() < s.getInt("x1") || l.getBlockX() > s.getInt("x2")
                || l.getBlockZ() < s.getInt("z1") || l.getBlockZ() > s.getInt("z2")) continue;
            if (s.getBoolean("pvp")) return false;
            off = true;
        }
        return off;
    }
    @EventHandler public void pvp(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim)) return;
        Entity d = e.getDamager();
        if (d instanceof Projectile pr && pr.getShooter() instanceof Player shooter) d = shooter;
        if (d instanceof Player attacker && attacker != victim
            && (safe(victim.getLocation()) || safe(attacker.getLocation()))) e.setCancelled(true);
    }

    private String caseId(Block b) { return b.getWorld().getName() + "_" + b.getX() + "_" + b.getY() + "_" + b.getZ(); }
    boolean isCase(Block b) { return pl.data.contains("cases." + caseId(b)); }

    // Регионы
    String regionAt(Location l) {
        for (String id : keys("rg")) {
            var s = pl.data.getConfigurationSection("rg." + id);
            if (s.getString("world").equals(l.getWorld().getName())
                && l.getBlockX() >= s.getInt("x1") && l.getBlockX() <= s.getInt("x2")
                && l.getBlockZ() >= s.getInt("z1") && l.getBlockZ() <= s.getInt("z2")) return id;
        }
        return null;
    }
    boolean canBuild(Player p, Block b) {
        if (pl.features.inMine(b)) return true;
        String id = regionAt(b.getLocation());
        return id == null || p.hasPermission("skyforge.admin")
            || p.getUniqueId().toString().equals(pl.data.getString("rg." + id + ".owner"))
            || pl.data.getStringList("rg." + id + ".members").contains(p.getUniqueId().toString());
    }
    private void row(Player p, String text, String rg) {
        var line = new net.md_5.bungee.api.chat.TextComponent(net.md_5.bungee.api.chat.TextComponent.fromLegacyText(text));
        var add = new net.md_5.bungee.api.chat.TextComponent(" [Add]");
        add.setColor(net.md_5.bungee.api.ChatColor.GREEN);
        add.setClickEvent(new net.md_5.bungee.api.chat.ClickEvent(net.md_5.bungee.api.chat.ClickEvent.Action.SUGGEST_COMMAND, "/rg add "));
        p.spigot().sendMessage(line, add);
    }
    private void region(Player p, String sub, String[] a) {
        String me = p.getUniqueId().toString(), here = regionAt(p.getLocation());
        if (sub.equals("list")) {
            for (String id : keys("rg"))
                if (me.equals(pl.data.getString("rg." + id + ".owner")))
                    p.sendMessage("§e" + id + " §7x=" + pl.data.getInt("rg." + id + ".x1") + " z=" + pl.data.getInt("rg." + id + ".z1"));
            return;
        }
        if (sub.equals("info")) {
            String rg = a.length > 1 ? a[1].toLowerCase() : regionAt(p.getLocation());
            var s = rg == null ? null : pl.data.getConfigurationSection("rg." + rg);
            if (s == null) { p.sendMessage("§cВстань в регион или напиши /rg info <имя>"); return; }
            World world = Bukkit.getWorld(s.getString("world"));
            int low = world == null ? -64 : world.getMinHeight(), high = world == null ? 319 : world.getMaxHeight() - 1;
            UUID ownerId = UUID.fromString(s.getString("owner"));
            List<String> members = s.getStringList("members").stream()
                .map(m -> Bukkit.getOfflinePlayer(UUID.fromString(m)).getName()).toList();
            p.sendMessage("§e------------ §fRegion Info §e------------");
            p.sendMessage("§9Region: §e" + rg + " §7(type=cuboid, priority=0)");
            p.sendMessage("§9Flags: §c(none)");
            row(p, "§9Owners: §e" + Bukkit.getOfflinePlayer(ownerId).getName(), rg);
            row(p, "§9Members: " + (members.isEmpty() ? "§c(none)" : "§e" + String.join(", ", members)), rg);
            p.sendMessage("§9Size: §e" + (s.getInt("x2") - s.getInt("x1") + 1) + " x " + (s.getInt("z2") - s.getInt("z1") + 1) + " (на всю высоту)");
            p.sendMessage("§9Bounds: §e(" + s.getInt("x1") + ", " + low + ", " + s.getInt("z1") + ") -> ("
                + s.getInt("x2") + ", " + high + ", " + s.getInt("z2") + ")");
            return;
        }
        String name = a.length > 1 ? a[1].toLowerCase() : "";
        if (sub.equals("claim")) { claim(p, name); return; }
        if (sub.equals("delete") && !name.isEmpty()) {
            if (me.equals(pl.data.getString("rg." + name + ".owner"))) { set("rg." + name, null); p.sendMessage("§aПриват удалён"); }
            else p.sendMessage("§cНет такого твоего привата");
            return;
        }
        if (here == null) { p.sendMessage("§eПриват: /rgg, две точки, /rg claim <имя>. Или /rg block. В привате: /rg, /rg add|remove <ник>, /rg show, /rg info, /rg list"); return; }
        if (sub.equals("block")) { p.sendMessage("§cТы уже внутри привата"); return; }
        boolean owner = me.equals(pl.data.getString("rg." + here + ".owner")) || p.hasPermission("skyforge.admin");
        if (sub.equals("show")) borders(p, here);
        else if ((sub.equals("add") || sub.equals("remove")) && owner && a.length > 1) {
            OfflinePlayer t = Bukkit.getOfflinePlayer(a[a.length - 1]);
            List<String> m = pl.data.getStringList("rg." + here + ".members");
            m.remove(t.getUniqueId().toString());
            if (sub.equals("add")) m.add(t.getUniqueId().toString());
            set("rg." + here + ".members", m);
            p.sendMessage(sub.equals("add") ? "§aДобавлен" : "§aУдалён из привата");
        } else if (sub.equals("delete") && owner) { set("rg." + here, null); p.sendMessage("§aПриват удалён"); }
        else if (sub.isEmpty()) menu(p, here);
        else p.sendMessage("§cЭто может только хозяин привата");
    }
    private void claim(Player p, String id) {
        String me = p.getUniqueId().toString();
        Location l1 = pos1.get(p.getUniqueId()), l2 = pos2.get(p.getUniqueId());
        if (!id.matches("[a-zа-я0-9_]{1,16}")) { p.sendMessage("§c/rg claim <имя>"); return; }
        if (l1 == null || l2 == null || l1.getWorld() != l2.getWorld()) { p.sendMessage("§cВыдели две точки лопатой: /rgg"); return; }
        if (pl.data.contains("rg." + id)) { p.sendMessage("§cИмя занято"); return; }
        long count = keys("rg").stream().filter(i -> me.equals(pl.data.getString("rg." + i + ".owner"))).count();
        if (count >= Ranks.REGIONS[pl.rank(p)]) { p.sendMessage("§cЛимит приватов: " + Ranks.REGIONS[pl.rank(p)]); return; }
        int x1 = Math.min(l1.getBlockX(), l2.getBlockX()), x2 = Math.max(l1.getBlockX(), l2.getBlockX());
        int y1 = Math.min(l1.getBlockY(), l2.getBlockY()), y2 = Math.max(l1.getBlockY(), l2.getBlockY());
        int z1 = Math.min(l1.getBlockZ(), l2.getBlockZ()), z2 = Math.max(l1.getBlockZ(), l2.getBlockZ());
        long dx = x2 - x1 + 1L, dz = z2 - z1 + 1L;
        if (dx > 400 || dz > 400 || dx * dz * (y2 - y1 + 1) > 500_000) { p.sendMessage("§cСлишком большое выделение"); return; }
        for (String other : keys("rg")) {
            var s = pl.data.getConfigurationSection("rg." + other);
            if (s.getString("world").equals(l1.getWorld().getName()) && x1 <= s.getInt("x2") && x2 >= s.getInt("x1") && z1 <= s.getInt("z2") && z2 >= s.getInt("z1")) {
                p.sendMessage("§cПересекается с другим приватом");
                return;
            }
        }
        int blocks = 0, max = blockLimit(p);
        for (int x = x1; x <= x2; x++) for (int y = y1; y <= y2; y++) for (int z = z1; z <= z2; z++)
            if (!l1.getWorld().getBlockAt(x, y, z).getType().isAir()) blocks++;
        if (blocks > max) { p.sendMessage("§cБлоков " + blocks + ", твой лимит " + max); return; }
        String k = "rg." + id + ".";
        pl.data.set(k + "owner", me);
        pl.data.set(k + "world", l1.getWorld().getName());
        pl.data.set(k + "x1", x1); pl.data.set(k + "x2", x2);
        pl.data.set(k + "z1", z1); pl.data.set(k + "z2", z2);
        pl.save();
        p.sendMessage("§aРегион " + id + " создан: " + blocks + "/" + max);
        borders(p, id);
    }
    private void menu(Player p, String rg) {
        var m = new SkyForge.Menu("rg", "Приват " + rg);
        m.ids.put(-1, rg);
        var s = pl.data.getConfigurationSection("rg." + rg);
        m.inv.setItem(11, button(Material.MAP, "§6Информация",
            "§fХозяин: §e" + Bukkit.getOfflinePlayer(UUID.fromString(s.getString("owner"))).getName(),
            "§fРазмер: §e" + (s.getInt("x2") - s.getInt("x1") + 1) + " x " + (s.getInt("z2") - s.getInt("z1") + 1)));
        m.inv.setItem(15, button(Material.GLOWSTONE_DUST, "§aПоказать границы"));
        int slot = 27;
        for (String id : s.getStringList("members")) {
            if (slot >= 54) break;
            m.ids.put(slot, id);
            m.inv.setItem(slot++, button(Material.PLAYER_HEAD, "§b" + Bukkit.getOfflinePlayer(UUID.fromString(id)).getName(), "§cНажми, чтобы убрать"));
        }
        p.openInventory(m.inv);
    }
    private ItemStack button(Material type, String name, String... lore) {
        ItemStack i = new ItemStack(type);
        var meta = i.getItemMeta();
        meta.setDisplayName(name);
        meta.setLore(List.of(lore));
        i.setItemMeta(meta);
        return i;
    }
    @EventHandler public void rgClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof SkyForge.Menu m) || !m.type.equals("rg")) return;
        e.setCancelled(true);
        Player p = (Player) e.getWhoClicked();
        String rg = m.ids.get(-1), member = m.ids.get(e.getRawSlot());
        if (!pl.data.contains("rg." + rg)) return;
        if (e.getRawSlot() == 15) borders(p, rg);
        else if (member != null && (p.hasPermission("skyforge.admin") || p.getUniqueId().toString().equals(pl.data.getString("rg." + rg + ".owner")))) {
            List<String> list = pl.data.getStringList("rg." + rg + ".members");
            list.remove(member);
            set("rg." + rg + ".members", list);
            Bukkit.getScheduler().runTask(pl, () -> menu(p, rg));
        }
    }
    private void borders(Player p, String rg) {
        var s = pl.data.getConfigurationSection("rg." + rg);
        int x1 = s.getInt("x1"), x2 = s.getInt("x2") + 1, z1 = s.getInt("z1"), z2 = s.getInt("z2") + 1;
        for (int t = 0; t < 10; t++) Bukkit.getScheduler().runTaskLater(pl, () -> {
            double y = p.getLocation().getY() + 1;
            for (int x = x1; x <= x2; x += 2) { p.spawnParticle(Particle.HAPPY_VILLAGER, x, y, z1, 1); p.spawnParticle(Particle.HAPPY_VILLAGER, x, y, z2, 1); }
            for (int z = z1; z <= z2; z += 2) { p.spawnParticle(Particle.HAPPY_VILLAGER, x1, y, z, 1); p.spawnParticle(Particle.HAPPY_VILLAGER, x2, y, z, 1); }
        }, t * 20L);
    }
    // Блок привата
    String privatAt(Block b) {
        for (String id : keys("rg")) {
            String k = "rg." + id + ".";
            if (b.getWorld().getName().equals(pl.data.getString(k + "world")) && pl.data.contains(k + "by")
                && b.getX() == pl.data.getInt(k + "bx") && b.getY() == pl.data.getInt(k + "by") && b.getZ() == pl.data.getInt(k + "bz")) return id;
        }
        return null;
    }
    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH) public void placePrivat(BlockPlaceEvent e) {
        if (!pl.idOf(e.getItemInHand()).equals("privat")) return;
        Player p = e.getPlayer();
        Block b = e.getBlock();
        String me = p.getUniqueId().toString();
        long count = keys("rg").stream().filter(id -> me.equals(pl.data.getString("rg." + id + ".owner"))).count();
        if (count >= Ranks.REGIONS[pl.rank(p)]) { e.setCancelled(true); p.sendMessage("§cЛимит приватов: " + Ranks.REGIONS[pl.rank(p)]); return; }
        int side = (int) Math.sqrt(blockLimit(p));
        int x1 = b.getX() - side / 2, z1 = b.getZ() - side / 2, x2 = x1 + side - 1, z2 = z1 + side - 1;
        for (String other : keys("rg")) {
            var s = pl.data.getConfigurationSection("rg." + other);
            if (s.getString("world").equals(b.getWorld().getName()) && x1 <= s.getInt("x2") && x2 >= s.getInt("x1") && z1 <= s.getInt("z2") && z2 >= s.getInt("z1")) {
                e.setCancelled(true);
                p.sendMessage("§cРядом другой приват, отойди дальше");
                return;
            }
        }
        int number = pl.data.getInt("rgcount") + 1;
        pl.data.set("rgcount", number);
        String k = "rg.p" + number + ".";
        pl.data.set(k + "owner", me);
        pl.data.set(k + "world", b.getWorld().getName());
        pl.data.set(k + "x1", x1); pl.data.set(k + "x2", x2);
        pl.data.set(k + "z1", z1); pl.data.set(k + "z2", z2);
        pl.data.set(k + "bx", b.getX()); pl.data.set(k + "by", b.getY()); pl.data.set(k + "bz", b.getZ());
        pl.save();
        p.sendMessage("§aПриват p" + number + " создан: " + side + " x " + side);
        borders(p, "p" + number);
    }
    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH) public void breakPrivat(BlockBreakEvent e) {
        String id = privatAt(e.getBlock());
        if (id == null) return;
        Player p = e.getPlayer();
        if (!p.hasPermission("skyforge.admin") && !p.getUniqueId().toString().equals(pl.data.getString("rg." + id + ".owner"))) {
            e.setCancelled(true);
            return;
        }
        set("rg." + id, null);
        e.setDropItems(false);
        pl.give(p, pl.custom("privat"));
        p.sendMessage("§eПриват удалён, блок вернулся");
    }
    @EventHandler public void openPrivat(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getHand() != EquipmentSlot.HAND || e.getPlayer().isSneaking()) return;
        String id = privatAt(e.getClickedBlock());
        if (id != null && canBuild(e.getPlayer(), e.getClickedBlock())) { e.setCancelled(true); menu(e.getPlayer(), id); }
    }

    @EventHandler(priority = EventPriority.LOW) public void onBreak(BlockBreakEvent e) {
        if (isCase(e.getBlock()) || !canBuild(e.getPlayer(), e.getBlock())) e.setCancelled(true);
    }
    @EventHandler public void onPlace(BlockPlaceEvent e) { if (!canBuild(e.getPlayer(), e.getBlock())) e.setCancelled(true); }
    @EventHandler public void onEmpty(PlayerBucketEmptyEvent e) { if (!canBuild(e.getPlayer(), e.getBlock())) e.setCancelled(true); }
    @EventHandler public void onFill(PlayerBucketFillEvent e) { if (!canBuild(e.getPlayer(), e.getBlock())) e.setCancelled(true); }
    @EventHandler public void onBoom(EntityExplodeEvent e) { e.blockList().removeIf(b -> isCase(b) || regionAt(b.getLocation()) != null); }
    @EventHandler public void onBoom2(BlockExplodeEvent e) { e.blockList().removeIf(b -> isCase(b) || regionAt(b.getLocation()) != null); }

    @EventHandler public void interact(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        Block b = e.getClickedBlock();
        if (b == null) return;
        String held = pl.idOf(e.getItem());
        if (held.equals("wand") || (held.equals("pvpwand") && p.hasPermission("skyforge.admin"))) {
            e.setCancelled(true);
            boolean first = e.getAction() == Action.LEFT_CLICK_BLOCK;
            (first ? pos1 : pos2).put(p.getUniqueId(), b.getLocation());
            p.sendMessage("§eТочка " + (first ? 1 : 2) + " выбрана");
        } else if (e.getAction() == Action.RIGHT_CLICK_BLOCK && isCase(b)) {
            e.setCancelled(true);
            if (e.getHand() == EquipmentSlot.HAND) caseMenu(p);
        } else if (e.getAction() == Action.RIGHT_CLICK_BLOCK && b.getType().isInteractable() && !canBuild(p, b)) e.setCancelled(true);
    }
    private void caseMenu(Player p) {
        var m = new SkyForge.Menu("case", "Кейс");
        ItemStack i = new ItemStack(Material.PURPLE_SHULKER_BOX);
        var meta = i.getItemMeta();
        meta.setDisplayName("§dТвоих кейсов: " + pl.data.getInt("keys." + p.getUniqueId()));
        meta.setLore(List.of("§eНажми, чтобы открыть один"));
        i.setItemMeta(meta);
        m.inv.setItem(22, i);
        p.openInventory(m.inv);
    }
    @EventHandler public void caseClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof SkyForge.Menu m) || !m.type.equals("case")) return;
        e.setCancelled(true);
        if (e.getRawSlot() != 22 || e.getClick() != ClickType.LEFT) return;
        Player p = (Player) e.getWhoClicked();
        openCase(p);
    }
    private final Set<UUID> spinning = new HashSet<>();
    private void openCase(Player p) {
        UUID u = p.getUniqueId();
        int n = pl.data.getInt("keys." + u);
        if (spinning.contains(u)) return;
        if (n < 1) { p.sendMessage("§cНет кейсов: /dshop case"); return; }
        set("keys." + u, n - 1);
        spinning.add(u);
        List<Integer> strip = new ArrayList<>();
        for (int i = 0; i < 34; i++) strip.add(randomRank());
        int win = strip.get(29);
        var m = new SkyForge.Menu("spin", "Открытие кейса...");
        ItemStack arrow = button(Material.GLOWSTONE, "§e▼ Твой приз ▼");
        m.inv.setItem(13, arrow);
        m.inv.setItem(31, button(Material.GLOWSTONE, "§e▲ Твой приз ▲"));
        p.openInventory(m.inv);
        long delay = 0;
        for (int step = 0; step <= 25; step++) {
            int from = step;
            delay += 1 + step * step / 80;
            Bukkit.getScheduler().runTaskLater(pl, () -> {
                for (int slot = 0; slot < 9; slot++) m.inv.setItem(18 + slot, rankIcon(strip.get(from + slot)));
                p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1.4f);
            }, delay);
        }
        Bukkit.getScheduler().runTaskLater(pl, () -> {
            spinning.remove(u);
            p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1f);
            p.sendMessage("§dВыпал " + SkyForge.RANKS[win]);
            if (win > pl.data.getInt("rank." + u)) {
                set("rank." + u, win);
                if (p.isOnline()) { pl.prefix(p); p.sendMessage("§6Твой донат: " + SkyForge.RANKS[win]); }
            } else {
                set("kantik." + u, kantik(u) + 10);
                p.sendMessage("§7Такой или лучше уже есть: +10 кантиков");
            }
        }, delay + 10);
    }
    private int randomRank() {
        int roll = ThreadLocalRandom.current().nextInt(Arrays.stream(WEIGHTS).sum()), r = 0;
        while (roll >= 0) roll -= WEIGHTS[++r];
        return r;
    }
    private ItemStack rankIcon(int r) {
        Material[] icons = {Material.LEATHER_CHESTPLATE, Material.EMERALD, Material.GOLD_INGOT, Material.IRON_SWORD,
            Material.DIAMOND_SWORD, Material.ENCHANTED_BOOK, Material.NETHERITE_INGOT, Material.DRAGON_HEAD};
        return button(icons[r], SkyForge.COLORS[r] + SkyForge.RANKS[r].toUpperCase());
    }

    // Киллер: награды за голову
    void openBounty(Player p) {
        var m = new SkyForge.Menu("bounty", "Киллер: ЛКМ +100, ПКМ +1000");
        int slot = 0;
        for (Player t : Bukkit.getOnlinePlayers()) {
            if (slot >= 54 || !p.canSee(t)) continue;
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            SkullMeta meta = (SkullMeta) head.getItemMeta();
            meta.setOwningPlayer(t);
            meta.setDisplayName("§c" + t.getName());
            meta.setLore(List.of("§eНаграда: " + pl.data.getLong("bounty." + t.getUniqueId())));
            head.setItemMeta(meta);
            m.ids.put(slot, t.getUniqueId().toString());
            m.inv.setItem(slot++, head);
        }
        p.openInventory(m.inv);
    }
    @EventHandler public void bountyClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof SkyForge.Menu m) || !m.type.equals("bounty")) return;
        e.setCancelled(true);
        String id = m.ids.get(e.getRawSlot());
        long n = e.getClick() == ClickType.LEFT ? 100 : e.getClick() == ClickType.RIGHT ? 1000 : 0;
        Player p = (Player) e.getWhoClicked();
        if (id == null || n == 0 || !pl.take(p, n)) return;
        set("bounty." + id, pl.data.getLong("bounty." + id) + n);
        openBounty(p);
    }
    @EventHandler public void death(PlayerDeathEvent e) {
        Player victim = e.getEntity(), killer = victim.getKiller();
        long n = pl.data.getLong("bounty." + victim.getUniqueId());
        if (killer == null || killer == victim || n <= 0) return;
        set("bounty." + victim.getUniqueId(), null);
        pl.add(killer.getUniqueId(), n);
        Bukkit.broadcastMessage("§c" + killer.getName() + " получил " + n + " монет за " + victim.getName());
    }

    // Квесты
    private List<Integer> quests() { return keys("quests").stream().map(Integer::parseInt).sorted().toList(); }
    private int current(Player p) {
        int done = pl.data.getInt("done." + p.getUniqueId());
        return quests().stream().filter(i -> i > done).findFirst().orElse(0);
    }
    private void quest(Player p, String sub, String[] a, boolean admin) {
        if (admin && sub.equals("fill")) {
            if (a.length < 2 || !a[1].equals("confirm")) { p.sendMessage("§cСтарые квесты и прогресс удалятся. Напиши /quest fill confirm"); return; }
            pl.data.set("quests", null);
            pl.data.set("done", null);
            pl.data.set("prog", null);
            int id = 0;
            for (String line : "b OAK_LOG 16,c CRAFTING_TABLE 1,c WOODEN_PICKAXE 1,b STONE 32,c STONE_PICKAXE 1,c FURNACE 1,c TORCH 16,k CHICKEN 5,c BREAD 8,b OAK_LOG 64,b COAL_ORE 16,k COW 10,k PIG 10,b WHEAT 32,c IRON_PICKAXE 1,k ZOMBIE 15,c SHIELD 1,g COBBLESTONE 256,b STONE 512,b IRON_ORE 32,c IRON_CHESTPLATE 1,k SKELETON 20,k SPIDER 20,c BUCKET 3,b SAND 128,k CREEPER 15,g OAK_LOG 256,b DEEPSLATE_DIAMOND_ORE 10,c DIAMOND_PICKAXE 1,c ENCHANTING_TABLE 1,b OBSIDIAN 20,k ENDERMAN 15,k WITCH 5,k BLAZE 20,k GHAST 5,g COBBLESTONE 2000,k WITHER_SKELETON 30,b ANCIENT_DEBRIS 8,c NETHERITE_INGOT 1,k PIGLIN_BRUTE 5,k ENDERMAN 100,k ELDER_GUARDIAN 1,k WITHER 1,c BEACON 1,g IRON_INGOT 512,g COBBLESTONE 3000,k RAVAGER 3,k SHULKER 20,k WITHER 3,g DIAMOND 128,g COBBLESTONE 10000,k WARDEN 1,g NETHERITE_INGOT 8,k ENDER_DRAGON 1".split(",")) {
                String[] q = line.split(" ");
                String k = "quests." + (++id) + ".";
                pl.data.set(k + "type", q[0].equals("b") ? "break" : q[0].equals("c") ? "craft" : q[0].equals("k") ? "kill" : "bring");
                pl.data.set(k + "target", q[1]);
                pl.data.set(k + "count", Integer.parseInt(q[2]));
            }
            set("quests.54.bonus", true);
            p.sendMessage("§aСоздано 54 квеста. Награды: /quest set <номер> inv");
        } else if (admin && sub.equals("add") && a.length == 4) {
            String type = a[1].toLowerCase(), target = a[2].toUpperCase();
            long n = SkyForge.num(a[3]);
            boolean ok = type.equals("kill") ? Arrays.stream(EntityType.values()).anyMatch(t -> t.name().equals(target))
                : (type.equals("craft") || type.equals("break") || type.equals("bring")) && Material.matchMaterial(target) != null;
            if (!ok || n < 0) { p.sendMessage("§c/quest add craft|kill|break <ID> <число>"); return; }
            List<Integer> all = quests();
            int id = all.isEmpty() ? 1 : all.get(all.size() - 1) + 1;
            pl.data.set("quests." + id + ".type", type);
            pl.data.set("quests." + id + ".target", target);
            set("quests." + id + ".count", n);
            p.sendMessage("§aКвест " + id + " создан. Награда: /quest set " + id + " inv");
        } else if (admin && sub.equals("set") && a.length > 1 && keys("quests").contains(a[1])) {
            List<ItemStack> items = Arrays.stream(p.getInventory().getContents()).filter(Objects::nonNull).map(ItemStack::clone).toList();
            set("quests." + a[1] + ".reward", items);
            p.sendMessage("§aНаграда сохранена из инвентаря: " + items.size() + " стаков");
        } else if (admin && sub.equals("remove") && a.length > 1 && keys("quests").contains(a[1])) {
            set("quests." + a[1], null);
            p.sendMessage("§aУдалён");
        } else if (sub.equals("skip")) {
            int id = current(p), used = pl.data.getInt("skips." + p.getUniqueId());
            if (!admin && pl.rank(p) < 6) p.sendMessage("§cСкип доступен от IMPERATOR");
            else if (!admin && used >= 3) p.sendMessage("§cВсе 3 скипа использованы");
            else if (id == 0) p.sendMessage("§eВсе квесты пройдены");
            else {
                set("done." + p.getUniqueId(), id);
                if (!admin) set("skips." + p.getUniqueId(), used + 1);
                p.sendMessage("§aКвест " + id + " пропущен" + (admin ? "" : ", осталось скипов: " + (2 - used)));
            }
        } else show(p);
    }
    void show(Player p) {
        var m = new SkyForge.Menu("quest", "Квесты");
        int now = current(p), slot = 0;
        for (int id : quests()) {
            if (slot >= 54) break;
            String k = "quests." + id + ".", type = pl.data.getString(k + "type"), target = pl.data.getString(k + "target");
            boolean done = now == 0 || id < now, locked = now != 0 && id > now;
            Material icon = Material.matchMaterial(type.equals("kill") ? target + "_SPAWN_EGG" : target);
            if (icon == null || !icon.isItem()) icon = Material.IRON_SWORD;
            ItemStack item = new ItemStack(locked ? Material.BARRIER : done ? Material.LIME_DYE : icon);
            var meta = item.getItemMeta();
            meta.setDisplayName("§eКвест " + id + (done ? " §a(выполнен)" : locked ? " §c(закрыт)" : ""));
            List<String> lore = new ArrayList<>();
            lore.add("§f" + (type.equals("kill") ? "Убить " : type.equals("craft") ? "Скрафтить " : type.equals("bring") ? "Принести (нажми) " : "Сломать ") + target);
            lore.add("§7Прогресс: " + (done ? pl.data.getInt(k + "count") : pl.data.getInt("prog." + p.getUniqueId() + "." + id)) + "/" + pl.data.getInt(k + "count"));
            for (Object o : pl.data.getList(k + "reward", List.of()))
                if (o instanceof ItemStack r && lore.size() < 12) lore.add("§aНаграда: " + r.getType() + " x" + r.getAmount());
            if (pl.data.getBoolean(k + "bonus")) { lore.add("§dБонус: 1 донат-кейс"); lore.add("§bБонус: 50 кантиков"); }
            meta.setLore(lore);
            item.setItemMeta(meta);
            m.inv.setItem(slot++, item);
        }
        p.openInventory(m.inv);
    }
    @EventHandler public void handIn(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof SkyForge.Menu m) || !m.type.equals("quest")) return;
        e.setCancelled(true);
        Player p = (Player) e.getWhoClicked();
        List<Integer> all = quests();
        int slot = e.getRawSlot(), id = current(p);
        if (id == 0 || slot < 0 || slot >= all.size() || all.get(slot) != id) return;
        String k = "quests." + id + ".";
        if (!"bring".equals(pl.data.getString(k + "type"))) return;
        String target = pl.data.getString(k + "target");
        int left = pl.data.getInt(k + "count") - pl.data.getInt("prog." + p.getUniqueId() + "." + id), taken = 0;
        var inv = p.getInventory();
        ItemStack[] items = inv.getStorageContents();
        for (int i = 0; i < items.length && taken < left; i++) {
            ItemStack it = items[i];
            if (it == null || it.hasItemMeta() || !it.getType().name().equals(target)) continue;
            int n = Math.min(it.getAmount(), left - taken);
            taken += n;
            if (n == it.getAmount()) inv.setItem(i, null); else it.setAmount(it.getAmount() - n);
        }
        if (taken == 0) { p.sendMessage("§cВ инвентаре нет " + target); return; }
        p.sendMessage("§aСдано: " + taken);
        progress(p, "bring", target, taken);
        Bukkit.getScheduler().runTask(pl, () -> show(p));
    }
    private void progress(Player p, String type, String target, int amount) {
        int id = current(p);
        String k = "quests." + id + ".";
        if (id == 0 || amount < 1 || !type.equals(pl.data.getString(k + "type")) || !target.equals(pl.data.getString(k + "target"))) return;
        String pk = "prog." + p.getUniqueId() + "." + id;
        int now = pl.data.getInt(pk) + amount;
        set(pk, now);
        if (now < pl.data.getInt(k + "count")) return;
        set("done." + p.getUniqueId(), id);
        for (Object o : pl.data.getList(k + "reward", List.of())) if (o instanceof ItemStack i) pl.give(p, i.clone());
        p.sendMessage("§aКвест выполнен!");
        if (pl.data.getBoolean(k + "bonus")) {
            set("keys." + p.getUniqueId(), pl.data.getInt("keys." + p.getUniqueId()) + 1);
            set("kantik." + p.getUniqueId(), kantik(p.getUniqueId()) + 50);
            p.sendMessage("§dВсе квесты пройдены! +1 кейс и +50 кантиков");
        }
    }
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true) public void questBreak(BlockBreakEvent e) {
        progress(e.getPlayer(), "break", e.getBlock().getType().name(), 1);
    }
    @EventHandler public void questKill(EntityDeathEvent e) {
        Player k = e.getEntity().getKiller();
        if (k != null) progress(k, "kill", e.getEntityType().name(), 1);
    }
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true) public void questCraft(CraftItemEvent e) {
        Player p = (Player) e.getWhoClicked();
        ItemStack result = e.getRecipe().getResult();
        Material m = result.getType();
        if (e.isShiftClick()) {
            int before = count(p, m);
            Bukkit.getScheduler().runTask(pl, () -> progress(p, "craft", m.name(), count(p, m) - before));
        } else if (e.getClick() == ClickType.LEFT || e.getClick() == ClickType.RIGHT) {
            ItemStack cur = e.getCursor();
            if (cur.getType().isAir() || (cur.isSimilar(result) && cur.getAmount() + result.getAmount() <= cur.getMaxStackSize()))
                progress(p, "craft", m.name(), result.getAmount());
        }
    }
    private int count(Player p, Material m) {
        return Arrays.stream(p.getInventory().getStorageContents()).filter(i -> i != null && i.getType() == m).mapToInt(ItemStack::getAmount).sum();
    }
}
