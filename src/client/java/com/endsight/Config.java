package com.endsight;

import com.endsight.ui.Module;
import com.endsight.ui.ModuleRegistry;
import com.endsight.ui.Keybinds;
import com.endsight.ui.Palette;
import com.endsight.ui.Setting;
import com.endsight.ui.Theme;
import com.endsight.ui.Starlight;
import com.endsight.hud.HudFocus;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

public final class Config {

    private Config() {
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("endsight.properties");
    }

    /**
     * Raised when saved values have to change once. Every setting is written on save, so a
     * default changed later never reaches anyone who already has the old one saved - the
     * file holds it whether they chose it or not, and nothing tells the two apart.
     */
    private static final int VERSION = 3;

    /**
     * Changes made once to a config written by an older build.
     *
     * 2: Rarity Outlines' default moved from Corners to Underline in 1.8.0, and Fear wanted
     * every player moved, not only new installs. Corners chosen after this stays, because
     * the file is saved as version 2 from then on.
     */
    private static void migrate(Properties p) {
        int version;
        try {
            version = Integer.parseInt(p.getProperty("configVersion", "1"));
        } catch (NumberFormatException e) {
            version = 1;
        }
        if (version < 2 && "Corners".equals(p.getProperty("module.visual.rarity.set.Style")))
            p.setProperty("module.visual.rarity.set.Style", "Underline");
        // The camera's key was Free Look's (once Perspective Mode's) until the Camera switch
        // became the thing a key toggles. A key set there meant "the camera", so it moves.
        if (version < 3 && p.getProperty("bind.module.visual.camera") == null) {
            String key = p.getProperty("bind.module.visual.perspective");
            if (key != null && !String.valueOf(Keybinds.NONE).equals(key)) {
                p.setProperty("bind.module.visual.camera", key);
                p.remove("bind.module.visual.perspective");
            }
        }
    }

    // ── load ──────────────────────────────────────────────────────────────────

    public static void load(ModuleRegistry registry) {
        Path path = file();
        if (!Files.exists(path)) return;

        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(path)) {
            p.load(in);
        } catch (IOException | IllegalArgumentException e) {
            // A corrupt config must not stop the mod loading. Defaults are always a
            // working state, so falling back to them loses preferences and nothing else.
            System.err.println("[Endsight] could not read config, using defaults: " + e);
            return;
        }
        migrate(p);

        registry.loadBrowserState(p);
        Starlight.motion = !"false".equals(p.getProperty("interface.motion"));
        Starlight.sound = !"false".equals(p.getProperty("interface.sound"));
        Starlight.home = !"false".equals(p.getProperty("interface.home"));
        HudFocus.enabled = !"false".equals(p.getProperty("focus.enabled"));
        HudFocus.expanded = Boolean.parseBoolean(p.getProperty("focus.expanded"));
        HudFocus.pins.clear();
        for (String id : p.getProperty("focus.pins", "").split(",")) if (!id.isBlank()) HudFocus.pins.add(id);
        try { HudFocus.opacity = Math.clamp(Integer.parseInt(p.getProperty("focus.opacity", "82")), 0, 100); }
        catch (NumberFormatException ignored) { HudFocus.opacity = 82; }
        Theme.menuStyle(p.getProperty("menuStyle", "Pages"));
        try { Theme.panelOpacity(Float.parseFloat(p.getProperty("menuOpacity", Float.toString(Theme.DEFAULT_OPACITY)))); }
        catch (NumberFormatException keepDefault) { }
        com.endsight.hud.ChatHudDrag.enabled(!"false".equals(p.getProperty("chatHudDrag")));
        String palette = p.getProperty("palette");
        if (palette != null) {
            for (Palette candidate : Theme.palettes()) {
                if (candidate.name().equals(palette)) {
                    Theme.set(candidate);
                    break;
                }
            }
        }

        for (String id : com.endsight.hud.HudLayout.ids()) {
            String ss = p.getProperty("hud." + id + ".scale");
            if (ss != null) {
                try {
                    com.endsight.hud.HudLayout.setScale(id, Float.parseFloat(ss));
                } catch (NumberFormatException ignored) {
                }
            }
            String sx = p.getProperty("hud." + id + ".x");
            String sy = p.getProperty("hud." + id + ".y");
            if (sx == null || sy == null) continue;
            try {
                com.endsight.hud.HudLayout.restore(id, Float.parseFloat(sx), Float.parseFloat(sy));
            } catch (NumberFormatException ignored) {
                // Hand-edited or from an older build: the default position stands.
            }
        }

        com.endsight.qol.CommandBinds.load(p);

        for (String name : p.stringPropertyNames()) {
            if (!name.startsWith("bind.")) continue;
            try {
                Keybinds.set(name.substring(5), Integer.parseInt(p.getProperty(name)));
            } catch (NumberFormatException ignored) {
                // Hand-edited: the action stays unbound rather than bound to nonsense.
            }
        }

        for (Module m : registry.all()) {
            // Group cards only present old modules' controls; those stable ids own the saved values.
            if (m.group()) continue;
            String base = "module." + m.id();

            String on = p.getProperty(base + ".enabled");
            if (on != null && m.setEnabled() != null) {
                m.setEnabled().accept(Boolean.parseBoolean(on));
            }

            for (Setting s : m.settings()) {
                String key = base + ".set." + s.label();
                String raw = p.getProperty(key);
                if (raw == null && m.id().equals("slayer.revenantTiles")
                        && s.label().equals("Nearest tracer")) {
                    // The old boss-only toggle now also controls the constant tile tracer.
                    raw = p.getProperty(base + ".set.Spawn tracer");
                }
                if (raw == null && m.id().equals("slayer.boss")
                        && (s.label().equals("Highlight beams") || s.label().equals("Beams popup"))) {
                    // Both were one "Beams alert" switch; whoever had it off keeps both off.
                    raw = p.getProperty(base + ".set.Beams alert");
                }
                if (raw == null) continue;
                apply(s, raw);
            }
        }
    }

    /**
     * One saved string back into one setting.
     *
     * Every branch is guarded: a config edited by hand, or left over from a build where
     * a slider had a different range, must not throw on startup. A value that no longer
     * makes sense is dropped and the default stands.
     */
    private static void apply(Setting s, String raw) {
        try {
            if (s instanceof Setting.Toggle t) {
                t.set().accept(Boolean.parseBoolean(raw));
            } else if (s instanceof Setting.Slider sl) {
                sl.set().accept(sl.clamp(Double.parseDouble(raw)));
            } else if (s instanceof Setting.Choice c) {
                // Only accept an option that still exists - a renamed or removed choice
                // would otherwise leave the setting holding a value nothing matches.
                if (c.options().contains(raw)) c.set().accept(raw);
            } else if (s instanceof Setting.Color c) {
                int v = Setting.Color.parse(raw);
                if (v != -1) c.set().accept(v);
            } else if (s instanceof Setting.Text t) {
                if (raw.length() <= t.maxLength() && t.valid().test(raw)) t.set().accept(raw);
            }
            // Section and Action hold nothing, so there is nothing to restore.
        } catch (RuntimeException e) {
            System.err.println("[Endsight] dropping unreadable setting " + s.label() + ": " + e);
        }
    }

    // ── save ──────────────────────────────────────────────────────────────────

    public static void save(ModuleRegistry registry) {
        Properties p = new Properties();
        p.setProperty("configVersion", String.valueOf(VERSION));
        registry.saveBrowserState(p);
        p.setProperty("interface.motion", String.valueOf(Starlight.motion));
        p.setProperty("interface.sound", String.valueOf(Starlight.sound));
        p.setProperty("interface.home", String.valueOf(Starlight.home));
        p.setProperty("focus.enabled", String.valueOf(HudFocus.enabled));
        p.setProperty("focus.expanded", String.valueOf(HudFocus.expanded));
        p.setProperty("focus.opacity", String.valueOf(HudFocus.opacity));
        p.setProperty("focus.pins", String.join(",", HudFocus.pins));
        p.setProperty("bind." + HudFocus.DETAILS, String.valueOf(Keybinds.get(HudFocus.DETAILS)));
        p.setProperty("palette", Theme.palette().name());
        p.setProperty("menuOpacity", Float.toString(Theme.panelOpacity()));
        p.setProperty("menuStyle", Theme.menuStyle());
        p.setProperty("chatHudDrag", Boolean.toString(com.endsight.hud.ChatHudDrag.enabled()));

        com.endsight.hud.HudLayout.scales().forEach((id, s) -> p.setProperty("hud." + id + ".scale", String.valueOf(s)));
        for (String id : com.endsight.hud.HudLayout.ids()) {
            float[] f = com.endsight.hud.HudLayout.saved(id);
            if (f == null) continue;            // never moved, so nothing to pin down
            p.setProperty("hud." + id + ".x", String.valueOf(f[0]));
            p.setProperty("hud." + id + ".y", String.valueOf(f[1]));
        }

        Keybinds.all().forEach((id, key) -> p.setProperty("bind." + id, String.valueOf(key)));
        // Preserve an intentional unbind: SlotLock supplies L only on first launch.
        p.setProperty("bind.qol.slotLock.lock", String.valueOf(Keybinds.get("qol.slotLock.lock")));
        com.endsight.qol.CommandBinds.save(p);

        for (Module m : registry.all()) {
            if (m.group()) continue;
            String base = "module." + m.id();
            p.setProperty(base + ".enabled", String.valueOf(m.isEnabled()));

            for (Setting s : m.settings()) {
                String key = base + ".set." + s.label();
                if (s instanceof Setting.Toggle t) {
                    p.setProperty(key, String.valueOf(t.get().getAsBoolean()));
                } else if (s instanceof Setting.Slider sl) {
                    p.setProperty(key, String.valueOf(sl.get().getAsDouble()));
                } else if (s instanceof Setting.Choice c) {
                    p.setProperty(key, c.get().get());
                } else if (s instanceof Setting.Color c) {
                    p.setProperty(key, Setting.Color.hex(c.get().getAsInt()));
                } else if (s instanceof Setting.Text t) {
                    p.setProperty(key, t.get().get());
                }
            }
        }

        try {
            Path path = file();
            Files.createDirectories(path.getParent());
            try (OutputStream out = Files.newOutputStream(path)) {
                p.store(out, "Endsight - written on exit and when the menu closes");
            }
        } catch (IOException e) {
            System.err.println("[Endsight] could not write config: " + e);
        }
    }
}
