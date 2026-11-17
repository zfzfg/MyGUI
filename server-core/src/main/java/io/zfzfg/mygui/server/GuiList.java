package io.zfzfg.mygui.server;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Pages the GUI list the same way {@code /mygui list} always has: 10 rows, clamped to the last page.
 * A single all-digit argument is a page number. Any other argument filters id or title, and a following
 * integer is the page inside that filter.
 */
public final class GuiList {
    public static final int PAGE_SIZE = 10;

    public record Row(String id, String title) {}

    /** {@code filter} is null when the page is the full list. {@code invalid} means the arguments are not a list query. */
    public record Page(List<Row> rows, int page, int pages, int total, String filter, boolean invalid) {}

    private GuiList() {}

    /** {@code args} are the tokens after {@code list}. */
    public static Page page(List<Row> all, List<String> args) {
        if (args == null) args = List.of();
        if (args.size() > 2) return invalid();
        String filter = null;
        int requested = 1;
        if (args.size() == 1) {
            Integer page = pageNumber(args.get(0));
            if (page == null) {
                if (allDigits(args.get(0))) return invalid();
                filter = args.get(0);
            } else {
                requested = page;
            }
        } else if (args.size() == 2) {
            Integer page = pageNumber(args.get(1));
            if (page == null) return invalid();
            filter = args.get(0);
            requested = page;
        }
        String needle = filter == null ? null : filter.toLowerCase(Locale.ROOT);
        List<Row> matched = new ArrayList<>();
        if (all != null) {
            for (Row row : all) {
                if (row == null || row.id() == null) continue;
                if (needle == null || contains(row.id(), needle) || contains(row.title(), needle)) matched.add(row);
            }
        }
        int total = matched.size();
        if (total == 0) return new Page(List.of(), 1, 0, 0, filter, false);
        int pages = (total + PAGE_SIZE - 1) / PAGE_SIZE;
        int page = Math.max(1, Math.min(pages, requested));
        int from = (page - 1) * PAGE_SIZE;
        return new Page(List.copyOf(matched.subList(from, Math.min(total, page * PAGE_SIZE))), page, pages, total, filter, false);
    }

    private static Page invalid() {
        return new Page(List.of(), 1, 0, 0, null, true);
    }

    /** A page token is only digits and fits in an int. A longer all-digit token is not a filter. */
    private static Integer pageNumber(String token) {
        if (!allDigits(token)) return null;
        try {
            return Integer.parseInt(token);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static boolean allDigits(String token) {
        if (token == null || token.isEmpty()) return false;
        for (int i = 0; i < token.length(); i++) if (!Character.isDigit(token.charAt(i))) return false;
        return true;
    }

    private static boolean contains(String text, String needle) {
        return text != null && text.toLowerCase(Locale.ROOT).contains(needle);
    }
}
