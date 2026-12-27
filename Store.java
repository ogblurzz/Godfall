package smp.godfall;

import org.bukkit.configuration.file.YamlConfiguration;
import java.sql.*;
import java.util.*;

/** One YAML document per player, plus one "global" document, kept in SQLite. */
final class Store {
    private final Connection db;
    private final Map<String, YamlConfiguration> cache = new HashMap<>();

    Store(String file) throws Exception {
        Class.forName("org.sqlite.JDBC");
        db = DriverManager.getConnection("jdbc:sqlite:" + file);
        try (Statement s = db.createStatement()) {
            s.execute("CREATE TABLE IF NOT EXISTS docs (id TEXT PRIMARY KEY, body TEXT NOT NULL)");
        }
    }

    YamlConfiguration get(Object id) {
        return cache.computeIfAbsent(id.toString(), key -> {
            YamlConfiguration y = new YamlConfiguration();
            try (PreparedStatement s = db.prepareStatement("SELECT body FROM docs WHERE id=?")) {
                s.setString(1, key);
                try (ResultSet r = s.executeQuery()) { if (r.next()) y.loadFromString(r.getString(1)); }
            } catch (Exception e) {
                // Never carry on with blank data, or a later save would wipe the real record.
                throw new IllegalStateException("Could not load " + key, e);
            }
            return y;
        });
    }

    YamlConfiguration global() { return get("global"); }

    void save(Object id) {
        try (PreparedStatement s = db.prepareStatement("REPLACE INTO docs (id, body) VALUES (?, ?)")) {
            s.setString(1, id.toString());
            s.setString(2, get(id).saveToString());
            s.executeUpdate();
        } catch (SQLException e) { throw new IllegalStateException("Could not save " + id, e); }
    }

    void close() {
        new ArrayList<>(cache.keySet()).forEach(this::save);
        try { db.close(); } catch (SQLException ignored) { }
    }
}
