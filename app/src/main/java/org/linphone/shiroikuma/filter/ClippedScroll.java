package org.linphone.shiroikuma.filter;

import android.content.Context;
import android.graphics.Rect;
import android.widget.HorizontalScrollView;
import androidx.annotation.NonNull;

/**
 * shiroikuma-rindenwa fork — a line that scrolls sideways and is **clipped at its own edge**: a chip
 * never runs over the buttons beside it (black-yellow-theme skill, “Filters”; 白い熊, 2026-12-31).
 */
public final class ClippedScroll extends HorizontalScrollView {
    public ClippedScroll(@NonNull Context context) {
        super(context);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        setClipBounds(new Rect(0, 0, w, h));
    }
}
