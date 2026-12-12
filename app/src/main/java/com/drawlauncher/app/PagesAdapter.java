package com.drawlauncher.app;

import android.util.SparseArray;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

/** Mga pahina ng home screen para sa ViewPager2. */
final class PagesAdapter extends RecyclerView.Adapter<PagesAdapter.PageHolder> {

    interface Binder {
        void bindPage(CellLayout page, int position);
    }

    private final Binder binder;
    private final SparseArray<CellLayout> bound = new SparseArray<>();
    private int count = 1;

    PagesAdapter(Binder binder) {
        this.binder = binder;
    }

    void setCount(int n) {
        count = Math.max(1, n);
        notifyDataSetChanged();
    }

    void addPage() {
        count++;
        notifyItemInserted(count - 1);
    }

    CellLayout pageAt(int position) {
        return bound.get(position);
    }

    @Override
    public int getItemCount() {
        return count;
    }

    @NonNull
    @Override
    public PageHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        CellLayout cl = new CellLayout(parent.getContext());
        cl.setLayoutParams(new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        int pad = Math.round(6 * parent.getResources().getDisplayMetrics().density);
        cl.setPadding(pad, 0, pad, 0);
        cl.setLongClickable(true);
        return new PageHolder(cl);
    }

    @Override
    public void onBindViewHolder(@NonNull PageHolder holder, int position) {
        CellLayout cl = (CellLayout) holder.itemView;
        forget(cl);
        bound.put(position, cl);
        binder.bindPage(cl, position);
    }

    @Override
    public void onViewRecycled(@NonNull PageHolder holder) {
        forget((CellLayout) holder.itemView);
    }

    private void forget(CellLayout cl) {
        for (int i = bound.size() - 1; i >= 0; i--) {
            if (bound.valueAt(i) == cl) bound.removeAt(i);
        }
    }

    static final class PageHolder extends RecyclerView.ViewHolder {
        PageHolder(@NonNull CellLayout v) {
            super(v);
        }
    }
}
