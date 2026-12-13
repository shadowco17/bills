package com.shadow.billtrack;

import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;
import android.widget.RemoteViewsService;

import java.util.ArrayList;
import java.util.List;

/** Supplies the rows for the bills widget's scrollable list. */
public class BillsWidgetService extends RemoteViewsService {
    @Override
    public RemoteViewsFactory onGetViewFactory(Intent intent) { return new Factory(getApplicationContext()); }

    static final class Factory implements RemoteViewsFactory {
        private final Context c;
        private List<BillsWidget.Row> rows = new ArrayList<>();
        Factory(Context c) { this.c = c; }

        @Override public void onCreate() { }
        @Override public void onDataSetChanged() { rows = BillsWidget.rows(c); }
        @Override public void onDestroy() { rows.clear(); }
        @Override public int getCount() { return rows.size(); }
        @Override public RemoteViews getLoadingView() { return null; }
        @Override public int getViewTypeCount() { return 1; }
        @Override public long getItemId(int position) { return position; }
        @Override public boolean hasStableIds() { return false; }

        @Override
        public RemoteViews getViewAt(int position) {
            RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_bill_row);
            if (position >= rows.size()) return v;
            BillsWidget.Row r = rows.get(position);
            v.setTextViewText(R.id.name, r.name);
            v.setTextViewText(R.id.when, r.when);
            v.setTextColor(R.id.when, r.whenColor);
            v.setTextViewText(R.id.amt, r.amt);
            v.setOnClickFillInIntent(R.id.row, new Intent());
            return v;
        }
    }
}
