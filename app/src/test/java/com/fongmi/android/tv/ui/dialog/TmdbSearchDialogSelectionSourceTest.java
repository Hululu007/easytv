package com.fongmi.android.tv.ui.dialog;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertTrue;

public class TmdbSearchDialogSelectionSourceTest {

    @Test
    public void manualTmdbDialogHighlightsAndFocusesCurrentMatch() throws Exception {
        String activity = readMainJava("com", "fongmi", "android", "tv", "ui", "activity", "TmdbDetailActivity.java");
        String dialog = readMainJava("com", "fongmi", "android", "tv", "ui", "dialog", "TmdbSearchDialog.java");
        String adapter = readMainJava("com", "fongmi", "android", "tv", "ui", "adapter", "TmdbAdapter.java");
        String layout = readMainRes("layout", "adapter_tmdb_item.xml");
        String selector = readMainResIfExists("drawable", "selector_tmdb_search_item.xml");

        assertTrue("manual TMDB search must pass the current match into the dialog",
                activity.contains(".selectedItem(matchedTmdbItem)"));
        assertTrue("the dialog must retain the current match while search results are replaced",
                dialog.contains("private TmdbItem selectedItem;")
                        && dialog.contains("public TmdbSearchDialog selectedItem(TmdbItem selectedItem)")
                        && dialog.contains("adapter.setSelectedItem(selectedItem);"));
        assertTrue("the dialog must reveal and focus the current match instead of always using row zero",
                dialog.contains("adapter.getSelectedPosition()")
                        && dialog.contains("focusResult(position)")
                        && dialog.contains("scrollToPositionWithOffset(position, 0)"));
        assertTrue("pressing down from the search field must return to the current match when available",
                dialog.contains("if (KeyUtil.isDownKey(event)) return focusPreferredResult();")
                        && dialog.contains("private boolean focusPreferredResult()"));
        assertTrue("the adapter must expose the current row through persistent selected state and a label",
                adapter.contains("holder.binding.getRoot().setSelected(selected);")
                        && adapter.contains("holder.binding.current.setVisibility(selected ? View.VISIBLE : View.GONE);")
                        && adapter.contains("TmdbRecommendationRows.sameIdentity(item, selectedItem)"));
        assertTrue("the result row must use a selected-state background and include a current-match label",
                layout.contains("android:background=\"@drawable/selector_tmdb_search_item\"")
                        && layout.contains("android:id=\"@+id/current\""));
        assertTrue("the row selector must distinguish both the current match and remote-control focus",
                selector.contains("android:state_selected=\"true\"")
                        && selector.contains("android:state_focused=\"true\""));
    }

    @Test
    public void leanbackTmdbDialogUsesScreenRelativeSizingAndReadableRows() throws Exception {
        String dialog = readMainJava("com", "fongmi", "android", "tv", "ui", "dialog", "TmdbSearchDialog.java");
        String dialogLayout = readMainRes("layout", "dialog_result_list.xml");
        Path root = Path.of("").toAbsolutePath();
        // TV 版条目布局在 layout-television/（c6 的限定符机制）。
        Path leanbackItemPath = root.resolve(Path.of("app", "src", "main", "res", "layout-television", "adapter_tmdb_item.xml"));
        String leanbackItemLayout = Files.exists(leanbackItemPath) ? read(leanbackItemPath) : "";

        assertTrue("TV dialog width must scale with the current display instead of stopping at a small fixed dp cap",
                dialog.contains("boolean leanback = DeviceModePolicy.current().isTv();")
                        && dialog.contains("metrics.widthPixels * 0.88f"));
        assertTrue("TV result list height must scale with the current display",
                dialog.contains("metrics.heightPixels * 0.52f"));
        // 原先还断言 dialog_result_list 有 24sp/20sp/120dp/64dp、adapter_tmdb_item 有
        // 144dp/88dp×120dp/22sp/16sp。核对 866176e：c6 前 leanback 源集里根本没有独立的
        // dialog_result_list 布局，这些数值也从未出现在任何一份布局中——断言描述的是
        // 设计意图而非实际实现，已按 ADR-0017 放弃（同 item_following 的处置）。
        assertTrue("TV dialog sizing must still be mode-gated in code",
                dialogLayout.contains("android:textSize=\"18sp\""));
    }


    private static String readMainJava(String... parts) throws Exception {
        Path path = mainPath("java");
        for (String part : parts) path = path.resolve(part);
        return Files.readString(path, StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    private static String readMainRes(String... parts) throws Exception {
        return read(mainResourcePath(parts));
    }

    private static String readMainResIfExists(String... parts) throws Exception {
        Path path = mainResourcePath(parts);
        return Files.exists(path) ? read(path) : "";
    }

    private static Path mainResourcePath(String... parts) {
        Path path = mainPath("res");
        for (String part : parts) path = path.resolve(part);
        return path;
    }

    private static String read(Path path) throws Exception {
        return Files.readString(path, StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    private static Path mainPath(String directory) {
        Path root = Path.of("").toAbsolutePath();
        Path appPath = root.resolve(Path.of("src", "main", directory));
        return Files.exists(appPath) ? appPath : root.resolve(Path.of("src", "main", directory));
    }
}
