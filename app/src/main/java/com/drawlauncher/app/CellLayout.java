package com.drawlauncher.app;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

/**
 * One Home screen page: a fixed grid of cells (columns x rows). Children either carry
 * {@link LayoutParams} (cell position + span, used for icons and widgets) or are laid out
 * one cell each in order.
 */
public class CellLayout extends ViewGroup {

    public static class LayoutParams extends ViewGroup.LayoutParams {
        int x, y, w, h;

        public LayoutParams(int x, int y, int w, int h) {
            super(MATCH_PARENT, MATCH_PARENT);
            this.x = x;
            this.y = y;
            this.w = Math.max(1, w);
            this.h = Math.max(1, h);
        }
    }

    private int cols = 5;
    private int rows = 5;
    float lastX, lastY;

    public CellLayout(Context context) {
        super(context);
        setClipChildren(false);
        setClipToPadding(false);
    }

    void setGrid(int cols, int rows) {
        if (this.cols != cols || this.rows != rows) {
            this.cols = Math.max(1, cols);
            this.rows = Math.max(1, rows);
            requestLayout();
        }
    }

    private int cellW(int width) {
        return (width - getPaddingLeft() - getPaddingRight()) / cols;
    }

    private int cellH(int height) {
        return (height - getPaddingTop() - getPaddingBottom()) / rows;
    }

    private LayoutParams paramsFor(View c, int index) {
        ViewGroup.LayoutParams p = c.getLayoutParams();
        if (p instanceof LayoutParams) return (LayoutParams) p;
        return new LayoutParams(index % cols, index / cols, 1, 1);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = MeasureSpec.getSize(widthMeasureSpec);
        int h = MeasureSpec.getSize(heightMeasureSpec);
        int cw = Math.max(0, cellW(w));
        int ch = Math.max(0, cellH(h));
        for (int i = 0; i < getChildCount(); i++) {
            View c = getChildAt(i);
            LayoutParams lp = paramsFor(c, i);
            c.measure(MeasureSpec.makeMeasureSpec(cw * lp.w, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(ch * lp.h, MeasureSpec.EXACTLY));
        }
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int cw = cellW(r - l);
        int ch = cellH(b - t);
        for (int i = 0; i < getChildCount(); i++) {
            View c = getChildAt(i);
            LayoutParams lp = paramsFor(c, i);
            int x = getPaddingLeft() + lp.x * cw;
            int y = getPaddingTop() + lp.y * ch;
            c.layout(x, y, x + cw * lp.w, y + ch * lp.h);
        }
    }

    /** The cell index at this point, or -1. */
    int cellAt(float x, float y) {
        int cw = cellW(getWidth());
        int ch = cellH(getHeight());
        if (cw <= 0 || ch <= 0) return -1;
        int col = (int) Math.floor((x - getPaddingLeft()) / cw);
        int row = (int) Math.floor((y - getPaddingTop()) / ch);
        if (col < 0 || row < 0 || col >= cols || row >= rows) return -1;
        return row * cols + col;
    }

    /** The child view at this point, or null. */
    View childAt(float x, float y) {
        for (int i = getChildCount() - 1; i >= 0; i--) {
            View c = getChildAt(i);
            if (c.getVisibility() == VISIBLE && x >= c.getLeft() && x < c.getRight()
                    && y >= c.getTop() && y < c.getBottom()) {
                return c;
            }
        }
        return null;
    }

    /** Whether the point is close to the middle of the cell's icon (to make a folder). */
    boolean isNearIcon(int cell, float x, float y, int iconTop, int iconSize) {
        int cw = cellW(getWidth());
        int ch = cellH(getHeight());
        int col = cell % cols;
        int row = cell / cols;
        float cx = getPaddingLeft() + col * cw + cw / 2f;
        float cy = getPaddingTop() + row * ch + iconTop + iconSize / 2f;
        float dx = x - cx;
        float dy = y - cy;
        return Math.sqrt(dx * dx + dy * dy) < iconSize * 0.5f;
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
            lastX = ev.getX();
            lastY = ev.getY();
        }
        return super.dispatchTouchEvent(ev);
    }
}
