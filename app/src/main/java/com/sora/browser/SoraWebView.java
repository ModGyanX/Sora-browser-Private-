package com.sora.browser;

import android.content.Context;
import android.util.AttributeSet;
import android.view.ActionMode;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.webkit.WebView;

import org.json.JSONTokener;

/** WebView that keeps media playing in background when Background Play is on.
 *  v7: text selection menu me Sora actions (Ask AI / Translate / Clip to Notes). */
public class SoraWebView extends WebView {
    public static volatile boolean backgroundPlay = true;

    public interface SelectionListener { void onSelection(String action, String text); }
    public SelectionListener selectionListener;
    public interface ScrollListener { void onWebScroll(int scrollY, int dy); }
    public ScrollListener scrollListener;
    private int lastScrollY;
    @Override protected void onScrollChanged(int l, int t, int oldl, int oldt) {
        super.onScrollChanged(l, t, oldl, oldt);
        int dy = t - lastScrollY; lastScrollY = t;
        if (scrollListener != null && dy != 0) scrollListener.onWebScroll(t, dy);
    }

    private static final int ID_ASK = 0x5A01, ID_TRANSLATE = 0x5A02, ID_CLIP = 0x5A03;

    public SoraWebView(Context c) { super(c); }
    public SoraWebView(Context c, AttributeSet a) { super(c, a); }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        if (backgroundPlay) super.onWindowVisibilityChanged(View.VISIBLE);
        else super.onWindowVisibilityChanged(visibility);
    }

    @Override public ActionMode startActionMode(ActionMode.Callback callback) {
        return super.startActionMode(wrap(callback));
    }
    @Override public ActionMode startActionMode(ActionMode.Callback callback, int type) {
        return super.startActionMode(wrap(callback), type);
    }

    private ActionMode.Callback wrap(ActionMode.Callback cb) {
        if (cb == null || selectionListener == null) return cb;
        return new ActionMode.Callback() {
            public boolean onCreateActionMode(ActionMode mode, Menu menu) {
                boolean r = cb.onCreateActionMode(mode, menu);
                try {
                    menu.add(0, ID_ASK, 1, "Ask Sora AI");
                    menu.add(0, ID_TRANSLATE, 2, "Translate");
                    menu.add(0, ID_CLIP, 3, "Clip to Notes");
                } catch (Exception ignored) {}
                return r;
            }
            public boolean onPrepareActionMode(ActionMode mode, Menu menu) {
                return cb.onPrepareActionMode(mode, menu);
            }
            public boolean onActionItemClicked(ActionMode mode, MenuItem item) {
                int id = item.getItemId();
                if (id == ID_ASK || id == ID_TRANSLATE || id == ID_CLIP) {
                    String action = id == ID_ASK ? "ask" : id == ID_TRANSLATE ? "translate" : "clip";
                    mode.finish();
                    evaluateJavascript(
                        "(function(){var s=window.getSelection();return s?s.toString():'';})()",
                        value -> {
                            String text = "";
                            try {
                                Object o = new JSONTokener(value).nextValue();
                                if (o instanceof String) text = (String) o;
                            } catch (Exception ignored) {}
                            if (selectionListener != null && !text.trim().isEmpty())
                                selectionListener.onSelection(action, text.trim());
                        });
                    return true;
                }
                return cb.onActionItemClicked(mode, item);
            }
            public void onDestroyActionMode(ActionMode mode) { cb.onDestroyActionMode(mode); }
        };
    }
}
