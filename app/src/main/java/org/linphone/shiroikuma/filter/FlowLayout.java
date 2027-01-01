package org.linphone.shiroikuma.filter;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;

/**
 * shiroikuma-rindenwa fork: the wrapping row of the fold-under's “All” size — children left to right,
 * onto a new line when the next one does not fit.
 */
public final class FlowLayout extends ViewGroup {
    private int mSpacing;

    public FlowLayout(@NonNull Context context) {
        super(context);
    }

    private int mLineSpacing;

    /** The gap between two lines; none in the filter head, whose chips bring their own. */
    public void setLineSpacing(int px) {
        mLineSpacing = px;
        requestLayout();
    }

    public void setChildSpacing(int px) {
        mSpacing = px;
        requestLayout();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int maxW = MeasureSpec.getSize(widthMeasureSpec) - getPaddingLeft() - getPaddingRight();
        boolean bounded = MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED;
        int x = 0, lineH = 0, h = 0, widest = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View c = getChildAt(i);
            if (c.getVisibility() == GONE) continue;
            measureChild(c, widthMeasureSpec, heightMeasureSpec);
            int cw = c.getMeasuredWidth(), ch = c.getMeasuredHeight();
            if (bounded && x > 0 && x + cw > maxW) {
                h += lineH + mLineSpacing;
                x = 0;
                lineH = 0;
            }
            x += cw + mSpacing;
            widest = Math.max(widest, x - mSpacing);
            lineH = Math.max(lineH, ch);
        }
        h += lineH;
        int w = bounded ? MeasureSpec.getSize(widthMeasureSpec) : widest + getPaddingLeft() + getPaddingRight();
        setMeasuredDimension(w, resolveSize(h + getPaddingTop() + getPaddingBottom(), heightMeasureSpec));
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int maxW = r - l - getPaddingRight();
        int x = getPaddingLeft(), y = getPaddingTop(), lineH = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View c = getChildAt(i);
            if (c.getVisibility() == GONE) continue;
            int cw = c.getMeasuredWidth(), ch = c.getMeasuredHeight();
            if (x > getPaddingLeft() && x + cw > maxW) {
                y += lineH + mLineSpacing;
                x = getPaddingLeft();
                lineH = 0;
            }
            c.layout(x, y, x + cw, y + ch);
            x += cw + mSpacing;
            lineH = Math.max(lineH, ch);
        }
    }
}
