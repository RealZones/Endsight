package com.endsight.storage;

import java.util.ArrayList;
import java.util.List;

/** One layout for rendering, mouse input, R/U and recent-item navigation. Coordinates are grid-local. */
final class RecipeGrid {
    static final int CELL = 20, HEADER = 13;
    record Cell(String key, int x, int y, boolean tier, String caption, int span) {}
    record Label(String text, int y) {}

    static final class Page {
        final List<Cell> cells = new ArrayList<>();
        final List<Label> labels = new ArrayList<>();
        int trayY = -1, trayH;

        Cell hit(double x, double y) {
            for (Cell cell : cells) {
                int left = cell.x - (cell.span - CELL) / 2;
                if (x >= left && x < left + cell.span && y >= cell.y
                        && y < cell.y + CELL + (cell.caption.isEmpty() ? 0 : 10)) return cell;
            }
            return null;
        }
    }

    final List<Page> pages = new ArrayList<>();
    final List<String> names;
    final String expanded;
    final int cols, height;
    final RecipeIndex index;

    private static String rowKind(RecipeIndex index, String category, String key) {
        String section = index.section(key);
        if (category == null && (section.equals("Rods") || section.equals("Drills"))) return "";
        return section;
    }

    private static boolean separateRow(String section) {
        return switch (section) {
            case "Rods", "Drills", "Armor", "Dragon armor" -> true;
            default -> false;
        };
    }

    RecipeGrid(RecipeIndex index, List<String> names, String category, String expanded, int cols, int height) {
        this.index = index;
        this.names = names;
        this.expanded = expanded;
        this.cols = cols;
        this.height = height;
        Page p = new Page();
        pages.add(p);
        int y = 0;
        String last = "";
        for (int start = 0; start < names.size();) {
            String title = index.heading(category, names.get(start));
            int count = 0;
            List<String> tierKeys = List.of();
            // Keep sets on a four-slot boundary on wider grids.
            // All already has an activity heading. Keep its overview dense, reserving
            // the extra rod and drill labels for their own category and the open row.
            String section = rowKind(index, category, names.get(start));
            boolean captions = section.equals("Rods") || section.equals("Drills");
            int width = switch (section) {
                case "Armor", "Dragon armor" -> cols / 4 * 4;
                case "Rods" -> Math.max(2, cols / 3);
                case "Drills" -> Math.min(4, cols);
                default -> cols;
            };
            while (start + count < names.size() && count < width) {
                String n = names.get(start + count);
                if (!title.equals(index.heading(category, n))) break;
                String next = rowKind(index, category, n);
                if (!section.equals(next) && (separateRow(section) || separateRow(next))) break;
                if (n.equals(expanded)) tierKeys = index.tiers(n);
                count++;
            }
            int rowH = CELL + (captions ? 11 : 0);
            // Spread visually identical rods and drills out just enough to name them.
            int tierH = tierKeys.isEmpty() || tierKeys.getFirst().startsWith("[Lvl ") ? CELL : CELL + 10;
            int trayH = tierKeys.isEmpty() ? 0 : HEADER + Math.ceilDiv(tierKeys.size(), cols) * tierH + 4;
            if (trayH + rowH > height && !tierKeys.isEmpty()) {
                tierH = CELL;
                rowH = CELL;
                trayH = HEADER + Math.ceilDiv(tierKeys.size(), cols) * CELL + 4;
            }
            int space = rowH + trayH;
            if (y > 0 && y + space + (last.equals(title) ? 0 : HEADER) > height) {
                p = new Page();
                pages.add(p);
                y = 0;
                last = "";
            }
            if (!last.equals(title) && y + HEADER + space <= height) {
                p.labels.add(new Label(title, y));
                y += HEADER;
            }
            last = title;
            for (int col = 0; col < count; col++) {
                String key = names.get(start + col);
                int span = rowH == CELL ? CELL : cols * CELL / width;
                String caption = "";
                if (rowH != CELL) {
                    int spaceAt = key.indexOf(' ');
                    caption = spaceAt < 0 ? key : key.substring(0, spaceAt);
                    if (section.equals("Drills") && span < 48 && key.contains("-"))
                        caption = key.substring(key.lastIndexOf(' ') + 1, key.lastIndexOf('-'));
                }
                p.cells.add(new Cell(key, col * span + (span - CELL) / 2, y, false, caption, span));
            }
            start += count;
            y += rowH;
            if (tierKeys.isEmpty()) continue;
            p.trayY = y;
            p.trayH = trayH;
            for (int i = 0; i < tierKeys.size(); i++) {
                int row = i / cols;
                int inRow = Math.min(cols, tierKeys.size() - row * cols);
                int span = Math.min(tierH == CELL ? CELL + 3 : 52, cols * CELL / inRow);
                int left = (cols * CELL - inRow * span) / 2;
                String key = tierKeys.get(i);
                String caption = tierH == CELL ? "" : index.tierLabel(key);
                if (key.endsWith(" Drill") && span < 40) {
                    caption = switch (caption) {
                        case "Wormhole" -> "WH";
                        case "Ethereal" -> "Eth";
                        default -> caption;
                    };
                }
                p.cells.add(new Cell(key, left + i % cols * span + (span - CELL) / 2, y + HEADER + row * tierH + 1,
                        true, caption, span));
            }
            y += trayH;
        }
    }

    int pageOf(String key) {
        for (int i = 0; i < pages.size(); i++)
            for (Cell cell : pages.get(i).cells) if (cell.key.equals(key)) return i;
        return 0;
    }
}
