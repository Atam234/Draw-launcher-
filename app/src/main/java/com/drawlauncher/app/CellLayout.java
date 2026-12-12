package com.drawlauncher.app;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

/** Isang pahina ng home screen: nakapirming grid ng mga cell (columns x rows). */
public class CellLayout extends ViewGroup {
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

    int getCols() { return cols; }

    private int cellW(int width) {
        return (width - getPaddingLeft() - getPaddingRight()) / cols;
    }

    private int cellH(int height) {
        return (height - getPaddingTop() - getPaddingBottom()) / rows;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = MeasureSpec.getSize(widthMeasureSpec);
        int h = MeasureSpec.getSize(heightMeasureSpec);
        int cw = cellW(w);
        int ch = cellH(h);
        int ws = MeasureSpec.makeMeasureSpec(Math.max(0, cw), MeasureSpec.EXACTLY);
        int hs = MeasureSpec.makeMeasureSpec(Math.max(0, ch), MeasureSpec.EXACTLY);
        for (int i = 0; i < getChildCount(); i++) {
            getChildAt(i).measure(ws, hs);
        }
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int cw = cellW(r - l);
        int ch = cellH(b - t);
        for (int i = 0; i < getChildCount(); i++) {
            View c = getChildAt(i);
            int col = i % cols;
            int row = i / cols;
            int x = getPaddingLeft() + col * cw;
            int y = getPaddingTop() + row * ch;
            c.layout(x, y, x + cw, y + ch);
        }
    }

    /** Ang cell index sa puntong ito, o -1. */
    int cellAt(float x, float y) {
        int cw = cellW(getWidth());
        int ch = cellH(getHeight());
        if (cw <= 0 || ch <= 0) return -1;
        int col = (int) ((x - getPaddingLeft()) / cw);
        int row = (int) ((y - getPaddingTop()) / ch);
        if (col < 0 || row < 0 || col >= cols || row >= rows) return -1;
        return row * cols + col;
    }

    /** Kung malapit ang punto sa gitna ng icon ng cell (para gumawa ng folder). */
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
