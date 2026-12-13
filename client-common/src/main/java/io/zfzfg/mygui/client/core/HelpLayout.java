package io.zfzfg.mygui.client.core;

/**
 * Layout of the F1 help popup: a title above the shortcut rows, each row a
 * key column (2/5 of the width) and its description. One column needs
 * 18px of title space plus 12px per row, capped to the screen height minus
 * an 8px margin, so at scaled heights below 230px (192px and 180px, for
 * example 1366x768 at GUI scale 4 and smaller) the last rows fell off the
 * bottom of the capped popup. Those heights spread the rows over as many
 * columns as the capped height requires (two at 180 and 192), each column
 * up to the classic 320px wide. A screen where one column fits keeps the
 * classic one-column layout exactly.
 */
public final class HelpLayout {
    /** Height of one shortcut row. */
    public static final int ROW = 12;
    /** Offset of the first row below the popup top (title block). */
    public static final int ROWS_TOP = 17;
    /** Margin kept to every screen edge, as in the classic popup size. */
    public static final int MARGIN = 8;
    /** Width of one column where the screen has room for it (the classic popup width). */
    public static final int COLUMN_W = 320;

    /** Bottom padding below the last row: rows start at {@link #ROWS_TOP} and end 1px above the popup bottom. */
    private static final int OVERHEAD = ROWS_TOP + 1;

    /** Popup rectangle plus its column grid: {@code columns} of {@code columnW} px, keys {@code keyW} px wide. */
    public record Layout(int x, int y, int w, int h, int columns, int rowsPerColumn, int columnW, int keyW) {}

    private HelpLayout() {}

    /** Layout for a scaled screen of {@code screenW} x {@code screenH} holding {@code rows} shortcut rows. */
    public static Layout layout(int screenW, int screenH, int rows) {
        int availW = Math.max(1, screenW - MARGIN);
        int availH = Math.max(1, screenH - MARGIN);
        int columns = 1;
        if (OVERHEAD + rows * ROW > availH) {
            int visibleRows = Math.max(1, (availH - OVERHEAD) / ROW);
            columns = (rows + visibleRows - 1) / visibleRows;
        }
        int rowsPerColumn = (rows + columns - 1) / columns;
        int h = Math.min(availH, OVERHEAD + rowsPerColumn * ROW);
        int w = Math.min(availW, columns * COLUMN_W);
        w -= w % columns;
        if (w < columns) w = columns;
        int columnW = w / columns;
        return new Layout((screenW - w) / 2, (screenH - h) / 2, w, h, columns, rowsPerColumn, columnW, columnW * 2 / 5);
    }
}
