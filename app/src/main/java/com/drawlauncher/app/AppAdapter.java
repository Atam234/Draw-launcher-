package com.drawlauncher.app;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

final class AppAdapter extends BaseAdapter {
    private final LayoutInflater inflater;
    private List<AppItem> items = new ArrayList<>();

    AppAdapter(LayoutInflater inflater) {
        this.inflater = inflater;
    }

    void setItems(List<AppItem> list) {
        items = list;
        notifyDataSetChanged();
    }

    List<AppItem> getItems() {
        return items;
    }

    @Override public int getCount() { return items.size(); }
    @Override public AppItem getItem(int position) { return items.get(position); }
    @Override public long getItemId(int position) { return items.get(position).key().hashCode(); }
    @Override public boolean hasStableIds() { return true; }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        View v = convertView;
        Holder h;
        if (v == null) {
            v = inflater.inflate(R.layout.item_app, parent, false);
            h = new Holder();
            h.icon = v.findViewById(R.id.icon);
            h.label = v.findViewById(R.id.label);
            v.setTag(h);
        } else {
            h = (Holder) v.getTag();
        }
        AppItem item = items.get(position);
        h.icon.setImageBitmap(item.icon);
        h.label.setText(item.label);
        v.setContentDescription(item.label);
        return v;
    }

    private static final class Holder {
        ImageView icon;
        TextView label;
    }
}
