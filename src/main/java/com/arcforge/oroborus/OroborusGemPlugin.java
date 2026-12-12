package com.arcforge.oroborus;

import com.destroystokyo.paper.event.player.PlayerLaunchProjectileEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class OroborusGemPlugin extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {
    private static final TextColor BRIGHT_GREEN = TextColor.color(0x55F58B);
    private static final TextColor DARK_GREEN = TextColor.color(0x087D3B);
    private static final TextColor MYTHIC_GOLD = TextColor.color(0xFFD34E);
    private static final Particle.DustOptions VENOM_DUST = new Particle.DustOptions(Color.fromRGB(33, 230, 91), 1.35f);
    private static final Particle.DustOptions DEEP_DUST = new Particle.DustOptions(Color.fromRGB(4, 105, 47), 1.15f);

    private NamespacedKey gemMarker;
    private NamespacedKey itemModel;
    private final Map<UUID, Long> venomCloudCooldowns = new HashMap<>();
    private final Map<UUID, Long> restricterCooldowns = new HashMap<>();
    // Players who have armed Oroborus Restricter and can lock their next melee targets.
    private final Map<UUID, Long> restricterEmpowerments = new HashMap<>();
    // Players struck during Restricter are temporarily unable to use selected mobility/defense items.
    private final Map<UUID, Long> restrictedPlayers = new HashMap<>();
    // Targets marked by Venom Cloud can heal its caster whenever they take damage.
    private final Map<UUID, PoisonMark> venomCloudMarks = new HashMap<>();

    private record PoisonMark(UUID casterId, long expiresAtMillis) { }

    @Override
    public void onEnable() {
        saveDefaultConfig();
        migrateConfigIfNeeded();
        gemMarker = new NamespacedKey(this, "mythic_oroborus_gem");
        itemModel = new NamespacedKey("oroborus", "oroborus_gem");
        getServer().getPluginManager().registerEvents(this, this);

        PluginCommand command = getCommand("oroborus");
        if (command == null) {
            getLogger().severe("The /oroborus command is missing from plugin.yml.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        command.setExecutor(this);
        command.setTabCompleter(this);

        // Refresh the offhand passive and expire old Venom Cloud lifesteal marks once per second.
        Bukkit.getScheduler().runTaskTimer(this, this::applyOffhandPassive, 20L, 20L);
        Bukkit.getScheduler().runTaskTimer(this, this::cleanupVenomCloudMarks, 20L, 20L);
        getLogger().info("Oroborus Gem Mythic abilities enabled for Paper 1.21.11.");
    }

    @Override
    public void onDisable() {
        Bukkit.getScheduler().cancelTasks(this);
        venomCloudCooldowns.clear();
        restricterCooldowns.clear();
        restricterEmpowerments.clear();
        restrictedPlayers.clear();
        venomCloudMarks.clear();
    }

    /** Upgrade older configs while preserving custom values wherever possible. */
    private void migrateConfigIfNeeded() {
        int configVersion = getConfig().getInt("config-version", 1);
        if (configVersion < 2) {
            if (getConfig().getInt("venom-cloud-poison-level", 4) == 4) {
                getConfig().set("venom-cloud-poison-level", 3);
            }
            if (getConfig().getInt("venom-cloud-poison-seconds", 7) == 7) {
                getConfig().set("venom-cloud-poison-seconds", 30);
            }
            if (!getConfig().contains("venom-cloud-slowness-seconds")) {
                getConfig().set("venom-cloud-slowness-seconds", 30);
            }
            if (!getConfig().contains("venom-cloud-slowness-level")) {
                getConfig().set("venom-cloud-slowness-level", 2);
            }
        }

        if (configVersion < 3) {
            if (!getConfig().contains("ouroboros-coil-empowerment-seconds")) {
                getConfig().set("ouroboros-coil-empowerment-seconds", 5);
            }
            if (!getConfig().contains("ouroboros-coil-poison-seconds")) {
                getConfig().set("ouroboros-coil-poison-seconds", 5);
            }
            if (!getConfig().contains("ouroboros-coil-poison-level")) {
                getConfig().set("ouroboros-coil-poison-level", 1);
            }
        }

        if (configVersion < 4) {
            // The old shipped cloud default was a 6-block radius. Upgrade that default to 10,
            // but leave a server owner's intentional custom radius untouched.
            if (Math.abs(getConfig().getDouble("venom-cloud-radius", 10.0) - 6.0) < 0.0001) {
                getConfig().set("venom-cloud-radius", 10.0);
            }
            if (!getConfig().contains("passive-poison-seconds")) {
                getConfig().set("passive-poison-seconds", 5);
            }
            if (!getConfig().contains("passive-poison-level")) {
                getConfig().set("passive-poison-level", 2);
            }
            if (!getConfig().contains("oroborus-restricter-activation-seconds")) {
                getConfig().set("oroborus-restricter-activation-seconds",
                        getConfig().getInt("ouroboros-coil-empowerment-seconds", 5));
            }
            if (!getConfig().contains("oroborus-restricter-lock-seconds")) {
                getConfig().set("oroborus-restricter-lock-seconds", 8);
            }
            if (!getConfig().contains("oroborus-restricter-cooldown-seconds")) {
                getConfig().set("oroborus-restricter-cooldown-seconds",
                        getConfig().getInt("ouroboros-coil-cooldown-seconds", 26));
            }
        }

        if (configVersion < 4) {
            getConfig().set("config-version", 4);
            saveConfig();
        }
    }

    public ItemStack createGem() {
        ItemStack gem = new ItemStack(Material.EMERALD);
        ItemMeta meta = gem.getItemMeta();
        if (meta == null) return gem;

        Component name = Component.text("Oro", BRIGHT_GREEN)
                .append(Component.text("borus", DARK_GREEN))
                .append(Component.text(" Gem", BRIGHT_GREEN));
        meta.displayName(name);
        meta.lore(List.of(
                Component.text("✦ MYTHIC ✦", MYTHIC_GOLD),
                Component.text("An emerald bound to the endless cycle.", TextColor.color(0xA6D8B8)),
                Component.empty(),
                Component.text("PASSIVE  •  Serpent's Grace", BRIGHT_GREEN),
                Component.text("Offhand: Speed I and poison cleansing", NamedTextColor.GRAY),
                Component.text("Melee hits inflict Poison II for "
                        + getConfig().getInt("passive-poison-seconds", 5) + "s", NamedTextColor.GRAY),
                Component.empty(),
                Component.text("ABILITY  •  Venom Cloud", BRIGHT_GREEN),
                Component.text("Right-click: release spreading emerald-green fog", NamedTextColor.GRAY),
                Component.text(getConfig().getDouble("venom-cloud-radius", 10.0) + "-block radius • Poison III and Slowness II", NamedTextColor.GRAY),
                Component.text("Poison: " + getConfig().getInt("venom-cloud-poison-seconds", 30)
                        + "s • Slowness: " + getConfig().getInt("venom-cloud-slowness-seconds", 30) + "s", NamedTextColor.GRAY),
                Component.text("Steals 50% of damage dealt to marked foes", NamedTextColor.GRAY),
                Component.text("Cooldown: " + getConfig().getInt("venom-cloud-cooldown-seconds", 14) + "s", NamedTextColor.DARK_GRAY),
                Component.empty(),
                Component.text("ABILITY  •  Oroborus Restricter", BRIGHT_GREEN),
                Component.text("Sneak + right-click: arm your next melee hits", NamedTextColor.GRAY),
                Component.text("Hits block wind charges, shields and pearls for "
                        + getConfig().getInt("oroborus-restricter-lock-seconds", 8) + "s", NamedTextColor.GRAY),
                Component.text("Window: " + getConfig().getInt("oroborus-restricter-activation-seconds", 5)
                        + "s • Cooldown: "
                        + getConfig().getInt("oroborus-restricter-cooldown-seconds", 26) + "s", NamedTextColor.DARK_GRAY),
                Component.empty(),
                Component.text("Hold in offhand for the passive.", TextColor.color(0x65B98A))
        ));
        meta.setItemModel(itemModel);
        meta.setEnchantmentGlintOverride(true);
        meta.setMaxStackSize(1);
        meta.getPersistentDataContainer().set(gemMarker, PersistentDataType.BYTE, (byte) 1);
        gem.setItemMeta(meta);
        return gem;
    }

    private boolean isOroborusGem(ItemStack item) {
        if (item == null || item.getType() == Material.AIR || !item.hasItemMeta()) return false;
        return item.getItemMeta().getPersistentDataContainer().has(gemMarker, PersistentDataType.BYTE);
    }

    private void applyOffhandPassive() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!isOroborusGem(player.getInventory().getItemInOffHand())) continue;
            player.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 40, 0, true, false, true), true);
            if (player.hasPotionEffect(PotionEffectType.POISON)) {
                player.removePotionEffect(PotionEffectType.POISON);
                player.sendActionBar(Component.text("Serpent's Grace cleanses the poison.", BRIGHT_GREEN));
                player.getWorld().spawnParticle(Particle.HAPPY_VILLAGER,
                        player.getLocation().add(0, 1.0, 0), 8, 0.35, 0.45, 0.35, 0.02);
            }
        }
    }

    /** Serpent's Grace poisons enemies hit while the gem is equipped in the offhand. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSerpentsGraceMeleeHit(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player attacker)) return;
        if (!isOroborusGem(attacker.getInventory().getItemInOffHand())) return;
        if (!(event.getEntity() instanceof LivingEntity target)) return;
        if (target == attacker || target instanceof ArmorStand || target.isDead()) return;
        if (target instanceof Player && !getConfig().getBoolean("affect-players", true)) return;

        int poisonSeconds = Math.max(1, getConfig().getInt("passive-poison-seconds", 5));
        int poisonLevel = Math.max(1, Math.min(10, getConfig().getInt("passive-poison-level", 2)));
        target.addPotionEffect(new PotionEffect(PotionEffectType.POISON,
                poisonSeconds * 20, poisonLevel - 1, false, true, true), true);
        target.getWorld().spawnParticle(Particle.DUST, target.getLocation().add(0, 1.0, 0),
                12, 0.32, 0.42, 0.32, 0.01, VENOM_DUST);
        attacker.sendActionBar(Component.text("Serpent's Grace • Poison II", BRIGHT_GREEN));
    }

    @EventHandler
    public void onGemRightClick(PlayerInteractEvent event) {
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) return;
        if (event.getHand() != EquipmentSlot.HAND) return;
        if (!isOroborusGem(event.getItem())) return;

        event.setCancelled(true);
        Player player = event.getPlayer();
        if (player.isSneaking()) {
            useOroborusRestricter(player);
        } else {
            useVenomCloud(player);
        }
    }

    /**
     * Releases a spreading, persistent fog cloud. Any living target inside the fog is
     * repeatedly afflicted with Poison III and Slowness II. Damage to a marked target
     * heals the player who released the cloud.
     */
    private void useVenomCloud(Player player) {
        int cooldown = Math.max(1, getConfig().getInt("venom-cloud-cooldown-seconds", 14));
        if (!beginCooldown(player, venomCloudCooldowns, cooldown, "Venom Cloud")) return;

        double maxRadius = Math.max(1.0, getConfig().getDouble("venom-cloud-radius", 10.0));
        int cloudSeconds = Math.max(1, getConfig().getInt("venom-cloud-duration-seconds", 5));
        int poisonTicks = Math.max(1, getConfig().getInt("venom-cloud-poison-seconds", 30)) * 20;
        int poisonLevel = Math.max(1, Math.min(10, getConfig().getInt("venom-cloud-poison-level", 3)));
        int poisonAmplifier = poisonLevel - 1; // Potion amplifiers are zero-based: level III = amplifier 2.
        int slownessTicks = Math.max(1, getConfig().getInt("venom-cloud-slowness-seconds", 30)) * 20;
        int slownessLevel = Math.max(1, Math.min(10, getConfig().getInt("venom-cloud-slowness-level", 2)));
        int slownessAmplifier = slownessLevel - 1; // Potion amplifiers are zero-based: level II = amplifier 1.
        int totalPulses = cloudSeconds * 4; // One fog pulse every five ticks.

        Location cloudCenter = player.getLocation().clone().add(0, 0.8, 0);
        World world = player.getWorld();
        UUID casterId = player.getUniqueId();
        Set<UUID> affectedTargets = new HashSet<>();

        world.playSound(cloudCenter, Sound.ENTITY_WITCH_THROW, 1.0f, 0.65f);
        player.sendActionBar(Component.text("☠ Venom Cloud released — breathe the green mist", BRIGHT_GREEN));

        new BukkitRunnable() {
            private int pulse;

            @Override
            public void run() {
                Player caster = Bukkit.getPlayer(casterId);
                if (caster == null || !caster.isOnline() || caster.isDead() || !caster.isValid()) {
                    cancel();
                    return;
                }
                if (pulse >= totalPulses) {
                    caster.sendActionBar(Component.text(
                            "Venom Cloud fades • " + affectedTargets.size() + " target(s) poisoned",
                            BRIGHT_GREEN));
                    cancel();
                    return;
                }

                double progress = (pulse + 1.0) / totalPulses;
                double currentRadius = Math.max(1.25, maxRadius * progress);
                spawnVenomFog(world, cloudCenter, currentRadius);

                long markExpiry = System.currentTimeMillis()
                        + Math.max(poisonTicks, slownessTicks) * 50L + 1_000L;
                for (Entity entity : world.getNearbyEntities(cloudCenter, currentRadius, 2.8, currentRadius)) {
                    if (!(entity instanceof LivingEntity target)) continue;
                    if (target == caster || target instanceof ArmorStand || target.isDead()) continue;
                    if (target instanceof Player && !getConfig().getBoolean("affect-players", true)) continue;

                    Location targetLocation = target.getLocation();
                    double dx = targetLocation.getX() - cloudCenter.getX();
                    double dz = targetLocation.getZ() - cloudCenter.getZ();
                    if (dx * dx + dz * dz > currentRadius * currentRadius) continue;
                    if (Math.abs(targetLocation.getY() - cloudCenter.getY()) > 2.8) continue;

                    target.addPotionEffect(new PotionEffect(
                            PotionEffectType.POISON, poisonTicks, poisonAmplifier, false, true, true), true);
                    target.addPotionEffect(new PotionEffect(
                            PotionEffectType.SLOWNESS, slownessTicks, slownessAmplifier, false, true, true), true);
                    venomCloudMarks.put(target.getUniqueId(), new PoisonMark(casterId, markExpiry));
                    affectedTargets.add(target.getUniqueId());
                }
                pulse++;
            }
        }.runTaskTimer(this, 0L, 5L);
    }

    private void spawnVenomFog(World world, Location center, double radius) {
        // Heavy smoke forms the fog body; dense emerald and forest-green dust makes it visibly green.
        world.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, center, 28,
                radius * 0.50, 0.9, radius * 0.50, 0.006);
        world.spawnParticle(Particle.SMOKE, center, 24,
                radius * 0.48, 0.75, radius * 0.48, 0.008);
        world.spawnParticle(Particle.DUST, center, 58,
                radius * 0.48, 0.85, radius * 0.48, 0.012, VENOM_DUST);
        world.spawnParticle(Particle.DUST, center, 38,
                radius * 0.40, 0.70, radius * 0.40, 0.012, DEEP_DUST);
        spawnGroundRing(world, center, radius, VENOM_DUST, 48);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onVenomCloudMarkedTargetDamage(EntityDamageEvent event) {
        // Any damage to a still-poisoned target affected by this cloud feeds health back to its caster.
        if (!(event.getEntity() instanceof LivingEntity target)
                || !target.hasPotionEffect(PotionEffectType.POISON)) return;
        PoisonMark mark = venomCloudMarks.get(target.getUniqueId());
        if (mark == null) return;
        if (mark.expiresAtMillis() <= System.currentTimeMillis()) {
            venomCloudMarks.remove(target.getUniqueId());
            return;
        }

        Player caster = Bukkit.getPlayer(mark.casterId());
        if (caster == null || !caster.isOnline() || caster.isDead()) return;

        double lifestealPercent = Math.max(0.0, Math.min(100.0,
                getConfig().getDouble("venom-cloud-lifesteal-percent", 50.0)));
        double healing = event.getFinalDamage() * (lifestealPercent / 100.0);
        if (healing <= 0.0) return;

        double oldHealth = caster.getHealth();
        caster.setHealth(Math.min(caster.getMaxHealth(), oldHealth + healing));
        if (caster.getHealth() > oldHealth) {
            caster.getWorld().spawnParticle(Particle.HEART,
                    caster.getLocation().add(0, 1.0, 0), 1, 0.25, 0.3, 0.25, 0.0);
            caster.sendActionBar(Component.text(
                    "Venom Cloud siphons +" + Math.round((caster.getHealth() - oldHealth) * 10.0) / 10.0 + " HP",
                    BRIGHT_GREEN));
        }
    }

    private void cleanupVenomCloudMarks() {
        long now = System.currentTimeMillis();
        venomCloudMarks.entrySet().removeIf(entry -> entry.getValue().expiresAtMillis() <= now);
        restricterEmpowerments.entrySet().removeIf(entry -> entry.getValue() <= now);
        restrictedPlayers.entrySet().removeIf(entry -> entry.getValue() <= now);
    }

    /** A timed passive stance: the next player hit is locked out of key escape/defense items. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onRestricterMeleeHit(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player attacker)) return;
        if (!(event.getEntity() instanceof Player target)) return;
        if (target == attacker || target.isDead()) return;
        if (!getConfig().getBoolean("affect-players", true)) return;

        Long armedUntil = restricterEmpowerments.get(attacker.getUniqueId());
        long now = System.currentTimeMillis();
        if (armedUntil == null) return;
        if (armedUntil <= now) {
            restricterEmpowerments.remove(attacker.getUniqueId());
            return;
        }

        int lockSeconds = Math.max(1, getConfig().getInt("oroborus-restricter-lock-seconds", 8));
        long lockedUntil = now + lockSeconds * 1000L;
        restrictedPlayers.put(target.getUniqueId(), lockedUntil);
        int cooldownTicks = lockSeconds * 20;
        applyRestricterItemCooldowns(target, cooldownTicks);
        if (target.hasActiveItem() && target.getActiveItem().getType() == Material.SHIELD) {
            target.clearActiveItem();
        }

        Location targetCenter = target.getLocation().add(0, 1.0, 0);
        target.getWorld().spawnParticle(Particle.DUST, targetCenter, 34,
                0.48, 0.7, 0.48, 0.015, VENOM_DUST);
        target.getWorld().spawnParticle(Particle.DUST, targetCenter, 20,
                0.35, 0.55, 0.35, 0.01, DEEP_DUST);
        target.getWorld().playSound(target.getLocation(), Sound.BLOCK_CHAIN_PLACE, 0.8f, 0.65f);
        attacker.sendActionBar(Component.text(
                "Oroborus Restricter • target sealed for " + lockSeconds + "s", BRIGHT_GREEN));
        target.sendActionBar(Component.text(
                "✦ Oroborus Restricter: wind charges, shields and pearls sealed for "
                        + lockSeconds + "s", NamedTextColor.RED));
    }

    /** Prevents use attempts even if the item is swapped to the offhand or hotbar. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onRestrictedItemUse(PlayerInteractEvent event) {
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) return;
        ItemStack usedItem = event.getItem();
        if (usedItem == null || !isRestricterBlockedItem(usedItem.getType())) return;

        Player player = event.getPlayer();
        int remainingTicks = getRemainingRestrictionTicks(player);
        if (remainingTicks <= 0) return;

        event.setCancelled(true);
        player.setCooldown(usedItem.getType(), remainingTicks);
        player.sendActionBar(Component.text(
                "Oroborus Restricter seals that item for "
                        + Math.max(1, (int) Math.ceil(remainingTicks / 20.0)) + "s", NamedTextColor.RED));
    }

    /** Paper-specific item launch hook prevents the throw and keeps the projectile in inventory. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onRestrictedPlayerLaunchProjectile(PlayerLaunchProjectileEvent event) {
        Material material = event.getItemStack().getType();
        if (material != Material.ENDER_PEARL && material != Material.WIND_CHARGE) return;

        Player player = event.getPlayer();
        int remainingTicks = getRemainingRestrictionTicks(player);
        if (remainingTicks <= 0) return;

        event.setCancelled(true);
        event.setShouldConsume(false);
        player.setCooldown(material, remainingTicks);
        player.sendActionBar(Component.text("Oroborus Restricter blocks that item.", NamedTextColor.RED));
    }

    /** A second layer of protection in case another plugin or client path launches a projectile. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onRestrictedProjectileLaunch(ProjectileLaunchEvent event) {
        if (!(event.getEntity().getShooter() instanceof Player player)) return;
        String entityType = event.getEntity().getType().name();
        if (!entityType.equals("ENDER_PEARL") && !entityType.equals("WIND_CHARGE")) return;

        int remainingTicks = getRemainingRestrictionTicks(player);
        if (remainingTicks <= 0) return;

        event.setCancelled(true);
        Material material = entityType.equals("ENDER_PEARL") ? Material.ENDER_PEARL : Material.WIND_CHARGE;
        player.setCooldown(material, remainingTicks);
        player.sendActionBar(Component.text("Oroborus Restricter blocks that projectile.", NamedTextColor.RED));
    }

    /** Also blocks a pearl teleport if the pearl was thrown just before the Restricter hit. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onRestrictedEnderPearlTeleport(PlayerTeleportEvent event) {
        if (event.getCause() != PlayerTeleportEvent.TeleportCause.ENDER_PEARL) return;
        int remainingTicks = getRemainingRestrictionTicks(event.getPlayer());
        if (remainingTicks <= 0) return;

        event.setCancelled(true);
        event.getPlayer().setCooldown(Material.ENDER_PEARL, remainingTicks);
        event.getPlayer().sendActionBar(Component.text(
                "Oroborus Restricter prevents your pearl escape.", NamedTextColor.RED));
    }

    private boolean isRestricterBlockedItem(Material material) {
        return material == Material.WIND_CHARGE
                || material == Material.SHIELD
                || material == Material.ENDER_PEARL;
    }

    private int getRemainingRestrictionTicks(Player player) {
        Long lockedUntil = restrictedPlayers.get(player.getUniqueId());
        if (lockedUntil == null) return 0;
        long remainingMillis = lockedUntil - System.currentTimeMillis();
        if (remainingMillis <= 0) {
            restrictedPlayers.remove(player.getUniqueId());
            return 0;
        }
        return Math.max(1, (int) Math.ceil(remainingMillis / 50.0));
    }

    private void applyRestricterItemCooldowns(Player player, int ticks) {
        player.setCooldown(Material.WIND_CHARGE, ticks);
        player.setCooldown(Material.SHIELD, ticks);
        player.setCooldown(Material.ENDER_PEARL, ticks);
    }

    private void useOroborusRestricter(Player player) {
        int cooldown = Math.max(1, getConfig().getInt("oroborus-restricter-cooldown-seconds", 26));
        if (!beginCooldown(player, restricterCooldowns, cooldown, "Oroborus Restricter")) return;

        int activationSeconds = Math.max(1,
                getConfig().getInt("oroborus-restricter-activation-seconds", 5));
        restricterEmpowerments.put(player.getUniqueId(),
                System.currentTimeMillis() + activationSeconds * 1000L);

        Location center = player.getLocation();
        World world = player.getWorld();
        spawnGroundRing(world, center, 1.45, VENOM_DUST, 56);
        spawnGroundRing(world, center, 0.85, DEEP_DUST, 40);
        world.spawnParticle(Particle.DUST, center.clone().add(0, 1.0, 0), 55,
                0.8, 0.9, 0.8, 0.025, VENOM_DUST);
        world.playSound(center, Sound.BLOCK_CHAIN_PLACE, 0.9f, 1.35f);
        player.sendActionBar(Component.text(
                "✦ Oroborus Restricter armed — hit a player within " + activationSeconds + "s", BRIGHT_GREEN));
    }

    private void spawnGroundRing(World world, Location playerLocation, double radius,
                                 Particle.DustOptions dust, int points) {
        Location origin = playerLocation.clone();
        origin.setY(Math.floor(origin.getY()) + 0.15);
        for (int i = 0; i < points; i++) {
            double angle = (Math.PI * 2.0 * i) / points;
            double x = Math.cos(angle) * radius;
            double z = Math.sin(angle) * radius;
            world.spawnParticle(Particle.DUST, origin.clone().add(x, 0, z), 1,
                    0.015, 0.015, 0.015, 0.0, dust);
        }
    }

    private boolean beginCooldown(Player player, Map<UUID, Long> cooldowns, int seconds, String ability) {
        long now = System.currentTimeMillis();
        long readyAt = cooldowns.getOrDefault(player.getUniqueId(), 0L);
        if (readyAt > now) {
            long remaining = (long) Math.ceil((readyAt - now) / 1000.0);
            player.sendActionBar(Component.text(ability + " recharging: " + remaining + "s", NamedTextColor.RED));
            return false;
        }
        cooldowns.put(player.getUniqueId(), now + seconds * 1000L);
        return true;
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        venomCloudCooldowns.remove(id);
        restricterCooldowns.remove(id);
        restricterEmpowerments.remove(id);
        // Keep a victim's active Restricter lock if they disconnect and reconnect before it expires.
        venomCloudMarks.entrySet().removeIf(entry -> entry.getKey().equals(id)
                || entry.getValue().casterId().equals(id));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            sender.sendMessage(Component.text("Oroborus Gem — MYTHIC", BRIGHT_GREEN));
            sender.sendMessage(Component.text("/oroborus give <player> [amount]", NamedTextColor.GRAY));
            sender.sendMessage(Component.text("/oroborus reload", NamedTextColor.GRAY));
            sender.sendMessage(Component.text("Offhand = Serpent's Grace • Right-click = Venom Cloud • Sneak + right-click = Oroborus Restricter", NamedTextColor.DARK_GRAY));
            return true;
        }

        if (!sender.hasPermission("oroborus.admin")) {
            sender.sendMessage(Component.text("You do not have permission.", NamedTextColor.RED));
            return true;
        }

        if (args[0].equalsIgnoreCase("give")) {
            if (args.length < 2) {
                sender.sendMessage(Component.text("Usage: /oroborus give <player> [amount]", NamedTextColor.RED));
                return true;
            }
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                sender.sendMessage(Component.text("That player must be online.", NamedTextColor.RED));
                return true;
            }
            int amount = 1;
            if (args.length >= 3) {
                try {
                    amount = Integer.parseInt(args[2]);
                } catch (NumberFormatException exception) {
                    sender.sendMessage(Component.text("Amount must be a number from 1 to 64.", NamedTextColor.RED));
                    return true;
                }
            }
            if (amount < 1 || amount > 64) {
                sender.sendMessage(Component.text("Amount must be from 1 to 64.", NamedTextColor.RED));
                return true;
            }
            for (int i = 0; i < amount; i++) {
                Map<Integer, ItemStack> overflow = target.getInventory().addItem(createGem());
                for (ItemStack extra : overflow.values()) {
                    target.getWorld().dropItemNaturally(target.getLocation(), extra);
                }
            }
            sender.sendMessage(Component.text("Gave " + amount + " Mythic Oroborus Gem(s) to " + target.getName() + ".", BRIGHT_GREEN));
            return true;
        }

        if (args[0].equalsIgnoreCase("reload")) {
            reloadConfig();
            migrateConfigIfNeeded();
            sender.sendMessage(Component.text("Oroborus Gem configuration reloaded.", BRIGHT_GREEN));
            return true;
        }

        sender.sendMessage(Component.text("Unknown subcommand. Use /oroborus help", NamedTextColor.RED));
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> options = new ArrayList<>();
        if (args.length == 1) {
            options.add("give");
            options.add("reload");
            options.add("help");
        } else if (args.length == 2 && args[0].equalsIgnoreCase("give")) {
            for (Player player : Bukkit.getOnlinePlayers()) options.add(player.getName());
        } else if (args.length == 3 && args[0].equalsIgnoreCase("give")) {
            options.add("1");
            options.add("2");
            options.add("4");
        }
        String prefix = args[args.length - 1].toLowerCase();
        options.removeIf(option -> !option.toLowerCase().startsWith(prefix));
        return options;
    }
}
