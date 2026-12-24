package __PKG__;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.net.Uri;
import android.text.format.DateFormat;
import android.view.View;
import android.widget.RemoteViews;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

// Slim 4x1 strip: the next dose time with one tick button per medicine due then.
public class BruceWidgetCompactProvider extends AppWidgetProvider {

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        for (int id : ids) draw(c, m, id);
    }

    @Override
    public void onReceive(Context c, Intent i) {
        super.onReceive(c, i);
    }

    static JSONArray items(Context c) {
        SharedPreferences p = c.getSharedPreferences(BruceWidgetProvider.PREFS, Context.MODE_PRIVATE);
        try {
            return new JSONArray(p.getString("items", "[]"));
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    // The first listed dose and the others sharing its reminder; onlyReady skips doses not yet due.
    static List<Integer> groupIds(Context c, boolean onlyReady) {
        List<Integer> out = new ArrayList<>();
        JSONArray items = items(c);
        JSONObject first = items.optJSONObject(0);
        if (first == null) return out;
        int own = first.optInt("own", first.optInt("id", -1));
        long now = System.currentTimeMillis();
        for (int k = 0; k < items.length(); k++) {
            JSONObject o = items.optJSONObject(k);
            if (o == null || o.optInt("own", o.optInt("id", -1)) != own) continue;
            if (onlyReady && o.optLong("av", 0) > now) continue;
            out.add(o.optInt("id", -1));
        }
        return out;
    }

    static void drawAll(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        int[] ids = m.getAppWidgetIds(new ComponentName(c, BruceWidgetCompactProvider.class));
        for (int id : ids) draw(c, m, id);
    }

    static final int[] BTN = {R.id.c_b1, R.id.c_b2};

    static void draw(Context c, AppWidgetManager m, int widgetId) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.bruce_widget_compact);
        Intent open = c.getPackageManager().getLaunchIntentForPackage(c.getPackageName());
        if (open != null) {
            v.setOnClickPendingIntent(R.id.c_root, PendingIntent.getActivity(c, 1, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        }
        JSONArray items = items(c);
        JSONObject first = items.optJSONObject(0);
        long now = System.currentTimeMillis();
        for (int b : BTN) v.setViewVisibility(b, View.GONE);
        if (first == null) {
            v.setTextViewText(R.id.c_sub, "Bruce");
            v.setTextViewText(R.id.c_title, "All done for now");
            v.setTextColor(R.id.c_sub, Color.parseColor("#C4C4C9"));
        } else {
            long due = first.optLong("due", 0), av = first.optLong("av", 0);
            boolean early = av > now, od = due > 0 && now >= due && !early;
            if (due > 0 && early) {
                v.setViewVisibility(R.id.c_sub, View.GONE);
                v.setTextViewText(R.id.c_title, "Next");
            } else if (due > 0) {
                String t = DateFormat.getTimeFormat(c).format(new Date(due));
                v.setViewVisibility(R.id.c_sub, View.VISIBLE);
                v.setTextViewText(R.id.c_sub, od ? "Overdue, was due" : "Give by");
                v.setTextViewText(R.id.c_title, t);
            } else {
                v.setTextViewText(R.id.c_sub, first.optString("s", ""));
                v.setTextViewText(R.id.c_title, first.optString("n", ""));
            }
            v.setTextColor(R.id.c_sub, od ? Color.parseColor("#FF8F84") : Color.parseColor("#C4C4C9"));
            v.setTextColor(R.id.c_title, od ? Color.parseColor("#FF8F84") : Color.parseColor("#FFFFFF"));
            {
                int own = first.optInt("own", first.optInt("id", -1)), shown = 0;
                for (int k = 0; k < items.length() && shown < BTN.length; k++) {
                    JSONObject o = items.optJSONObject(k);
                    if (o == null || o.optInt("own", o.optInt("id", -1)) != own) continue;
                    int id = o.optInt("id", -1);
                    String label = o.optString("bl", o.optString("sn", o.optString("n", "Done")));
                    v.setViewVisibility(BTN[shown], View.VISIBLE);
                    if (early) {
                        // Greyed until the dose can be given, showing when: "CBD · 4 PM"
                        BruceWidgetProvider.styleButton(v, BTN[shown], true, label + " \u00b7 " + BruceWidgetProvider.shortTime(c, av, now));
                        if (open != null) v.setOnClickPendingIntent(BTN[shown], PendingIntent.getActivity(c, 1, open,
                            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
                        shown++;
                        continue;
                    }
                    BruceWidgetProvider.styleButton(v, BTN[shown], false, "\u2713 " + label);
                    Intent d = new Intent(c, BruceWidgetProvider.class);
                    d.setAction(BruceWidgetProvider.ACTION_DONE);
                    d.setData(Uri.parse("bruce://stripdone/" + id));
                    d.putExtra("id", id);
                    v.setOnClickPendingIntent(BTN[shown], PendingIntent.getBroadcast(c, 300 + shown, d,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
                    shown++;
                }
            }
        }
        BruceWidgetProvider.scheduleTick(c, items, now);
        m.updateAppWidget(widgetId, v);
    }
}
