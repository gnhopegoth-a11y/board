package net.unstableroll.board;

import io.papermc.paper.scoreboard.numbers.NumberFormat;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Statistic;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class UnstableBoard extends JavaPlugin implements Listener {

    private static final int MAX_LINES = 15;
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();

    private final Map<UUID, Scoreboard> boards = new HashMap<>();
    private final Set<UUID> hidden = new HashSet<>();

    private File dataFile;
    private YamlConfiguration data;
    private long rotationStartMillis;
    private Method papiSetPlaceholders;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        dataFile = new File(getDataFolder(), "data.yml");
        data = YamlConfiguration.loadConfiguration(dataFile);
        rotationStartMillis = System.currentTimeMillis();
        hookPlaceholderApi();

        getServer().getPluginManager().registerEvents(this, this);
        Bukkit.getScheduler().runTaskTimer(this, this::updateAll, 20L, 20L);
    }

    @Override
    public void onDisable() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            removeBoard(player);
        }
        saveData();
    }

    private void hookPlaceholderApi() {
        if (!Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            return;
        }
        try {
            Class<?> papi = Class.forName("me.clip.placeholderapi.PlaceholderAPI");
            papiSetPlaceholders = papi.getMethod("setPlaceholders", Player.class, String.class);
            getLogger().info("PlaceholderAPI found, extra placeholders enabled.");
        } catch (ReflectiveOperationException e) {
            getLogger().warning("PlaceholderAPI is installed but could not be hooked: " + e.getMessage());
        }
    }

    // ---------- events ----------

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        update(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        boards.remove(event.getPlayer().getUniqueId());
    }

    // ---------- commands ----------

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (command.getName().equalsIgnoreCase("board")) {
            return toggleBoard(sender);
        }
        return handleAdmin(sender, args);
    }

    private boolean toggleBoard(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Only players can use /board.");
            return true;
        }
        if (hidden.remove(player.getUniqueId())) {
            update(player);
            player.sendMessage(LEGACY.deserialize("&aScoreboard shown."));
        } else {
            hidden.add(player.getUniqueId());
            removeBoard(player);
            player.sendMessage(LEGACY.deserialize("&cScoreboard hidden."));
        }
        return true;
    }

    private boolean handleAdmin(CommandSender sender, String[] args) {
        if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
            reloadConfig();
            for (Player player : Bukkit.getOnlinePlayers()) {
                removeBoard(player);
            }
            updateAll();
            sender.sendMessage("UnstableBoard reloaded.");
            return true;
        }
        if (args.length >= 4 && args[0].equalsIgnoreCase("set")) {
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                sender.sendMessage("Player not found (they must be online).");
                return true;
            }
            String field = args[2].toLowerCase(Locale.ROOT);
            String value = String.join(" ", java.util.Arrays.copyOfRange(args, 3, args.length));
            if (!setField(target, field, value)) {
                sender.sendMessage("Field must be coins, gems, arena or rank. Coins and gems need a whole number.");
                return true;
            }
            update(target);
            sender.sendMessage("Set " + field + " of " + target.getName() + " to " + value + ".");
            return true;
        }
        sender.sendMessage("Usage: /unstableboard reload | /unstableboard set <player> <coins|gems|arena|rank> <value>");
        return true;
    }

    private boolean setField(Player player, String field, String value) {
        String path = player.getUniqueId() + "." + field;
        switch (field) {
            case "coins", "gems" -> {
                try {
                    data.set(path, Long.parseLong(value));
                } catch (NumberFormatException e) {
                    return false;
                }
            }
            case "arena", "rank" -> data.set(path, value);
            default -> {
                return false;
            }
        }
        saveData();
        return true;
    }

    private void saveData() {
        try {
            data.save(dataFile);
        } catch (IOException e) {
            getLogger().severe("Could not save data.yml: " + e.getMessage());
        }
    }

    // ---------- board rendering ----------

    private void updateAll() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!hidden.contains(player.getUniqueId())) {
                update(player);
            }
        }
    }

    private void update(Player player) {
        FileConfiguration config = getConfig();
        List<String> lines = new ArrayList<>(config.getStringList("lines"));
        if (lines.size() > MAX_LINES) {
            lines = lines.subList(0, MAX_LINES);
        }

        Scoreboard board = boards.get(player.getUniqueId());
        if (board == null) {
            board = createBoard(lines.size());
            boards.put(player.getUniqueId(), board);
            player.setScoreboard(board);
        }

        Objective objective = board.getObjective("unstableboard");
        if (objective == null) {
            return;
        }
        objective.displayName(render(player, config.getString("title", "&d&lUNSTABLE ROLL")));
        for (int i = 0; i < lines.size(); i++) {
            Team team = board.getTeam("line" + i);
            if (team != null) {
                team.prefix(render(player, lines.get(i)));
            }
        }
    }

    private Scoreboard createBoard(int lineCount) {
        Scoreboard board = Bukkit.getScoreboardManager().getNewScoreboard();
        Objective objective = board.registerNewObjective("unstableboard", "dummy", Component.empty());
        objective.setDisplaySlot(DisplaySlot.SIDEBAR);
        objective.numberFormat(NumberFormat.blank());

        for (int i = 0; i < lineCount; i++) {
            String entry = "\u00a7" + Integer.toHexString(i) + "\u00a7r";
            Team team = board.registerNewTeam("line" + i);
            team.addEntry(entry);
            objective.getScore(entry).setScore(lineCount - i);
        }
        return board;
    }

    private void removeBoard(Player player) {
        if (boards.remove(player.getUniqueId()) != null) {
            player.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
        }
    }

    private Component render(Player player, String template) {
        String text = template
                .replace("%player%", player.getName())
                .replace("%rank%", stringValue(player, "rank"))
                .replace("%coins%", String.format("%,d", longValue(player, "coins")))
                .replace("%gems%", String.format("%,d", longValue(player, "gems")))
                .replace("%arena%", stringValue(player, "arena"))
                .replace("%ping%", String.valueOf(player.getPing()))
                .replace("%kills%", String.valueOf(player.getStatistic(Statistic.PLAYER_KILLS)))
                .replace("%deaths%", String.valueOf(player.getStatistic(Statistic.DEATHS)))
                .replace("%rotation%", rotationText());

        if (papiSetPlaceholders != null && text.indexOf('%') >= 0) {
            try {
                text = (String) papiSetPlaceholders.invoke(null, player, text);
            } catch (ReflectiveOperationException e) {
                getLogger().warning("PlaceholderAPI failed on a line: " + e.getMessage());
            }
        }
        return LEGACY.deserialize(text);
    }

    private String stringValue(Player player, String field) {
        return data.getString(player.getUniqueId() + "." + field,
                getConfig().getString("defaults." + field, ""));
    }

    private long longValue(Player player, String field) {
        return data.getLong(player.getUniqueId() + "." + field,
                getConfig().getLong("defaults." + field, 0L));
    }

    private String rotationText() {
        long periodMillis = Math.max(1, getConfig().getLong("rotation-minutes", 20)) * 60_000L;
        long elapsed = (System.currentTimeMillis() - rotationStartMillis) % periodMillis;
        long remainingSeconds = (periodMillis - elapsed) / 1000L;
        return String.format("%d:%02d", remainingSeconds / 60, remainingSeconds % 60);
    }
}
