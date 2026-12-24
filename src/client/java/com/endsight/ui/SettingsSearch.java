package com.endsight.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Search the words a person sees, including values that are otherwise hidden in a closed module. */
final class SettingsSearch {
    private SettingsSearch() { }
    private static final java.util.regex.Pattern SPACES = java.util.regex.Pattern.compile("\\s+");

    static String normalize(String query) {
        if (query == null || query.isEmpty()) return "";
        String normalized = spelling(query.strip());
        // Ordinary searches contain no whitespace runs. They are normalized during
        // layout and hit testing for every setting, so avoid a matcher on that path.
        for (int i = 0; i < normalized.length(); i++) {
            char c = normalized.charAt(i);
            if (c == '\t' || c == '\n' || c == '\u000B' || c == '\f' || c == '\r'
                    || c == ' ' && i > 0 && normalized.charAt(i - 1) == ' ')
                return SPACES.matcher(normalized).replaceAll(" ");
        }
        return normalized;
    }

    private static String spelling(String text) {
        return text.toLowerCase(Locale.ROOT).replace("colour","color").replace("armour","armor");
    }

    static boolean matches(String query, String text) {
        String normalized = normalize(query);
        if (normalized.isEmpty()) return true;
        String haystack = text == null ? "" : spelling(text);
        for (String word : normalized.split(" ")) {
            int at = haystack.indexOf(word);
            // Lock targets slot protection. Words like "block" otherwise crowd out the useful match.
            while (at > 0 && Character.isLetterOrDigit(haystack.charAt(at-1))) at = haystack.indexOf(word, at+1);
            if (at < 0) return false;
        }
        return true;
    }

    static String text(Setting setting) {
        String extra = switch (setting) {
            case Setting.Text text -> text.get().get();
            case Setting.Choice choice -> String.join(" ", choice.options());
            case Setting.Action action -> action.button();
            case Setting.KeyAction action -> action.button();
            case Setting.Command command -> command.command();
            case Setting.Binds binds -> binds.binds().get().stream().map(bind -> bind.name() + " " + bind.where() + " " + bind.group())
                    .collect(java.util.stream.Collectors.joining(" "));
            default -> "";
        };
        return setting.label() + " " + setting.description() + " " + extra;
    }

    static boolean matches(Setting setting, String query) {
        return matches(query, text(setting));
    }

    /**
     * Whether the module browser's search looks at this setting. Not keybind rows or headings:
     * nearly every page ends in a "Keybinds" heading and an "X key" row, so typing "key" for
     * Key Alerts listed thirty-two pages, each "Matches: Keybinds, X key". They are the same on
     * every page and say nothing about what it does. A page's own search still finds them.
     */
    static boolean browsable(Setting setting) {
        return !(setting instanceof Setting.KeyAction) && !(setting instanceof Setting.Section);
    }

    static List<String> matchingLabels(Module module, String query) {
        if (normalize(query).isEmpty() || module.settings() == null) return List.of();
        List<String> labels = new ArrayList<>();
        for (Setting setting : module.settings()) {
            if (browsable(setting) && matches(setting, query)) labels.add(setting instanceof Setting.Command command
                    ? command.command() : setting.label());
        }
        return List.copyOf(labels);
    }
}
