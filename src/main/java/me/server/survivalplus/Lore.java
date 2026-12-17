package me.server.survivalplus;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

// фанатские механики по мотивам MineShield IV
final class Lore implements Listener, CommandExecutor {
    private final SurvivalPlus plugin;
    private final NamespacedKey brushKey, radioKey;
    private final Map<Location, String> touched = new HashMap<>(); // сбрасывается при рестарте

    Lore(SurvivalPlus plugin) {
        this.plugin = plugin;
        brushKey = new NamespacedKey(plugin, "brush");
        radioKey = new NamespacedKey(plugin, "radio");

        ShapelessRecipe brush = new ShapelessRecipe(brushKey, item(Material.BRUSH, brushKey, "Светящаяся кисть"));
        brush.addIngredient(Material.BRUSH);
        brush.addIngredient(Material.GLOWSTONE_DUST);
        plugin.getServer().addRecipe(brush);

        ShapelessRecipe radio = new ShapelessRecipe(radioKey, item(Material.ECHO_SHARD, radioKey, "Радио"));
        radio.addIngredient(Material.IRON_INGOT);
        radio.addIngredient(Material.COPPER_INGOT);
        radio.addIngredient(Material.REDSTONE);
        plugin.getServer().addRecipe(radio);

        plugin.getServer().getScheduler().runTaskTimer(plugin, this::zone, 40L, 40L);
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::invisible, 6000L, 6000L); // раз в 5 минут
    }

    private ItemStack item(Material material, NamespacedKey key, String name) {
        ItemStack stack = new ItemStack(material);
        stack.editMeta((ItemMeta m) -> {
            m.displayName(Component.text(name, NamedTextColor.AQUA));
            m.getPersistentDataContainer().set(key, PersistentDataType.INTEGER, 1);
        });
        return stack;
    }

    private boolean is(ItemStack s, NamespacedKey key) {
        return s != null && s.hasItemMeta() && s.getItemMeta().getPersistentDataContainer().has(key);
    }

    // канал хранится в самом радио
    private int channel(ItemStack radio) {
        return radio.getItemMeta().getPersistentDataContainer().get(radioKey, PersistentDataType.INTEGER);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        touched.put(e.getBlock().getLocation(), e.getPlayer().getName());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        touched.put(e.getBlock().getLocation(), e.getPlayer().getName());
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        Player p = e.getPlayer();
        ItemStack held = p.getInventory().getItemInMainHand();
        Block block = e.getClickedBlock();

        if (is(held, radioKey) && (e.getAction() == Action.RIGHT_CLICK_AIR || e.getAction() == Action.RIGHT_CLICK_BLOCK)) {
            int next = channel(held) % 20 + 1;
            held.editMeta(m -> m.getPersistentDataContainer().set(radioKey, PersistentDataType.INTEGER, next));
            p.sendActionBar(Component.text("Волна " + next, NamedTextColor.AQUA));
        } else if (is(held, brushKey) && e.getAction() == Action.RIGHT_CLICK_BLOCK && block != null) {
            String who = touched.get(block.getLocation());
            p.sendMessage(Component.text(who == null ? "Следов нет..." : "Отпечатки: " + who, NamedTextColor.YELLOW));
        } else if (block != null && e.getAction() == Action.RIGHT_CLICK_BLOCK) {
            touched.put(block.getLocation(), p.getName());
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p) || args.length == 0) return false;
        ItemStack held = p.getInventory().getItemInMainHand();
        if (!is(held, radioKey)) {
            p.sendMessage(Component.text("Возьмите радио в руку", NamedTextColor.RED));
            return true;
        }
        broadcast(channel(held), String.join(" ", args));
        return true;
    }

    // сообщения анонимные; слышат все, у кого есть радио на этой волне
    private void broadcast(int wave, String text) {
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            for (ItemStack s : p.getInventory().getContents()) {
                if (is(s, radioKey) && channel(s) == wave) {
                    p.sendMessage(Component.text("[Волна " + wave + "] " + text, NamedTextColor.AQUA));
                    p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 1f, 0.6f);
                    break;
                }
            }
        }
    }

    // Зона: за радиусом от спавна темнота и урон
    private void zone() {
        int radius = plugin.getConfig().getInt("zone-radius", 0);
        if (radius <= 0) return;
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            World w = p.getWorld();
            if (w.getEnvironment() != World.Environment.NORMAL || p.getGameMode() != GameMode.SURVIVAL) continue;
            Location spawn = w.getSpawnLocation();
            if (Math.hypot(p.getX() - spawn.getX(), p.getZ() - spawn.getZ()) <= radius) continue;
            p.sendActionBar(Component.text("Вы в Зоне. Возвращайтесь!", NamedTextColor.DARK_RED));
            p.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 80, 0));
            p.damage(3);
        }
    }

    // Невидимка: видно только частицы, иногда морзянка на волне 15
    private void invisible() {
        List<Player> players = new ArrayList<>(plugin.getServer().getOnlinePlayers());
        if (players.isEmpty() || !plugin.getConfig().getBoolean("invisible-one", true)) return;
        Player p = players.get(ThreadLocalRandom.current().nextInt(players.size()));
        Location start = p.getLocation().add(p.getLocation().getDirection().setY(0).multiply(-6));
        for (int i = 0; i < 6; i++) {
            Location step = start.clone().add(i * 0.6, 0.1, 0);
            plugin.getServer().getScheduler().runTaskLater(plugin,
                    () -> step.getWorld().spawnParticle(Particle.SOUL, step, 3, 0.1, 0, 0.1, 0), i * 10L);
        }
        p.playSound(start, Sound.BLOCK_SCULK_SENSOR_CLICKING, 1f, 0.5f);
        if (ThreadLocalRandom.current().nextInt(3) == 0) broadcast(15, "...-  -..  ..");
    }
}
