package com.gathin.tvhome;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The arithmetic of moving a tile on the home screen (edit mode). No Android here, so it is tested on the
 * computer (LogicTest). The dock is one row of up to `maxDock` apps; the grid below it is `columns` wide and
 * read left to right, top to bottom.
 */
final class Order {
    static final int LEFT = 0, RIGHT = 1, UP = 2, DOWN = 3;

    private Order() {
    }

    /**
     * Where one press sends the tile at index `at` of the dock (docked) or of the grid: {1 for the dock or 0 for
     * the grid, index there}, or null when there is nowhere to go. Left and Right run along the whole grid, so
     * the end of one row leads to the start of the next; Down into a short last row lands on its end.
     */
    static int[] step(int dir, boolean docked, int at, int dock, int grid, int columns) {
        if (docked) {
            if (dir == LEFT) return at > 0 ? new int[]{1, at - 1} : null;
            if (dir == RIGHT) return at < dock - 1 ? new int[]{1, at + 1} : null;
            if (dir == DOWN) return new int[]{0, Math.min(at, grid)};
            return null;
        }
        if (dir == LEFT) return at > 0 ? new int[]{0, at - 1} : null;
        if (dir == RIGHT) return at < grid - 1 ? new int[]{0, at + 1} : null;
        if (dir == UP) return at >= columns ? new int[]{0, at - columns} : new int[]{1, Math.min(at % columns, dock)};
        if (dir == DOWN) return at / columns < (grid - 1) / columns ? new int[]{0, Math.min(at + columns, grid - 1)} : null;
        return null;
    }

    /**
     * Puts `pkg` at `index` of the dock (toDock) or of the grid, given what is on screen now (shownDock,
     * shownGrid), and rewrites the two saved lists to match. Saved entries that are not on screen (hidden or not
     * installed at the moment) keep their place after the neighbour they followed. False, with nothing changed,
     * when the dock is full or the tile may not go there.
     */
    static boolean place(List<String> pinned, List<String> order, List<String> shownDock, List<String> shownGrid,
                         String pkg, boolean toDock, int index, int maxDock) {
        List<String> dockL = new ArrayList<>(shownDock), gridL = new ArrayList<>(shownGrid);
        boolean wasDocked = dockL.contains(pkg);
        if (!wasDocked && !gridL.contains(pkg)) return false;
        if (toDock && !wasDocked && (dockL.size() >= maxDock || pkg.startsWith("tvhome.folder"))) return false;
        dockL.remove(pkg);
        gridL.remove(pkg);
        List<String> target = toDock ? dockL : gridL;
        target.add(Math.max(0, Math.min(index, target.size())), pkg);
        Set<String> shown = new HashSet<>(dockL);
        shown.addAll(gridL);
        List<String> p = keep(pinned, dockL, shown), o = keep(order, gridL, shown);
        pinned.clear();
        pinned.addAll(p);
        order.clear();
        order.addAll(o);
        return true;
    }

    /** `now`, plus the entries of `old` that are not on screen, each after the neighbour it used to follow. */
    static List<String> keep(List<String> old, List<String> now, Set<String> shown) {
        List<String> out = new ArrayList<>(now);
        for (int i = 0; i < old.size(); i++) {
            String a = old.get(i);
            if (a.isEmpty() || shown.contains(a) || out.contains(a)) continue;
            int at = 0;
            for (int j = i - 1; j >= 0; j--) {
                int k = out.indexOf(old.get(j));
                if (k >= 0) {
                    at = k + 1;
                    break;
                }
            }
            out.add(at, a);
        }
        return out;
    }
}
