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

// Slim 4x1 widget: the next dose (or group of doses due together) with one Done all button.
public class BruceWidgetCompactProvider extends AppWidgetProvider {
    static final String ACTION_DONE_ALL = "__PKG__.WIDGET_DONE_ALL";

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        for (int id : ids) draw(c, m, id);
    }

    @Override
    public void onReceive(Context c, Intent i) {
        if (i != null && ACTION_DONE_ALL.equals(i.getAction())) {
            for (int id : groupIds(c, true)) BruceWidgetProvider.handleDone(c, id);
            BruceWidgetProvider.refresh(c);
            return;
        }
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
        if (first == null) {
            v.setTextViewText(R.id.c_title, "All done for now");
            v.setViewVisibility(R.id.c_sub, View.GONE);
            v.setViewVisibility(R.id.c_btn, View.GONE);
        } else {
            int own = first.optInt("own", first.optInt("id", -1));
            StringBuilder names = new StringBuilder();
            int count = 0;
            for (int k = 0; k < items.length(); k++) {
                JSONObject o = items.optJSONObject(k);
                if (o == null || o.optInt("own", o.optInt("id", -1)) != own) continue;
                if (names.length() > 0) names.append(", ");
                names.append(o.optString("sn", o.optString("n", "")));
                count++;
            }
            long due = first.optLong("due", 0), av = first.optLong("av", 0);
            boolean early = av > now, od = due > 0 && now >= due && !early;
            String sub;
            if (due > 0) {
                String t = DateFormat.getTimeFormat(c).format(new Date(early ? av : due));
                sub = early ? (BruceWidgetProvider.isTomorrow(av, now) ? "From tomorrow " : "From ") + t
                            : (od ? "Overdue, was due " : "Give by ") + t;
            } else {
                sub = first.optString("s", "");
            }
            if (count > 1 || !first.optString("g", "").isEmpty()) sub = sub + (sub.isEmpty() ? "" : " · ") + names;
            v.setTextViewText(R.id.c_title, first.optString("g", first.optString("n", "")));
            v.setTextViewText(R.id.c_sub, sub);
            v.setViewVisibility(R.id.c_sub, sub.isEmpty() ? View.GONE : View.VISIBLE);
            v.setTextColor(R.id.c_sub, od ? Color.parseColor("#FF8F84") : Color.parseColor("#C4C4C9"));
            v.setViewVisibility(R.id.c_btn, early ? View.GONE : View.VISIBLE);
            v.setTextViewText(R.id.c_btn, count > 1 ? "Done all" : "Done");
            Intent d = new Intent(c, BruceWidgetCompactProvider.class).setAction(ACTION_DONE_ALL);
            v.setOnClickPendingIntent(R.id.c_btn, PendingIntent.getBroadcast(c, 300, d,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        }
        BruceWidgetProvider.scheduleTick(c, items, now);
        m.updateAppWidget(widgetId, v);
    }
}
