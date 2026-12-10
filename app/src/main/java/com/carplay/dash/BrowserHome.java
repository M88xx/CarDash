package com.carplay.dash;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** رئيسية المتصفح: شبكة المفضلة (إضافة وتعديل وحذف)، وتُحفظ في الإعدادات. */
final class BrowserHome {

    interface Opener {
        void open(String url);
    }

    private static final String KEY = "bookmarks";

    private final Activity activity;
    private final SharedPreferences prefs;
    private final List<String[]> items = new ArrayList<String[]>(); // {الاسم، العنوان}
    private final BaseAdapter adapter;

    BrowserHome(Activity a, SharedPreferences p, GridView grid, final Opener opener) {
        activity = a;
        prefs = p;
        load();
        adapter = new BaseAdapter() {
            @Override public int getCount() { return items.size() + 1; } // + خانة "إضافة"
            @Override public Object getItem(int i) { return null; }
            @Override public long getItemId(int i) { return i; }

            @Override
            public View getView(int i, View reuse, ViewGroup parent) {
                TextView t = (TextView) reuse;
                if (t == null) {
                    t = new TextView(activity);
                    t.setLayoutParams(new AbsListView.LayoutParams(
                            AbsListView.LayoutParams.MATCH_PARENT, dp(72)));
                    t.setGravity(Gravity.CENTER);
                    t.setTextColor(ThemeManager.textColor(activity));
                    t.setTypeface(Fonts.medium(activity));
                    t.setTextSize(16);
                    t.setMaxLines(2);
                    t.setPadding(dp(8), dp(4), dp(8), dp(4));
                }
                t.setBackgroundDrawable(ThemeManager.rounded(
                        ThemeManager.surfaceColor(activity), 8, 0, false, activity));
                t.setTextColor(ThemeManager.textColor(activity));
                t.setTypeface(Fonts.bold(activity));
                t.setText(i < items.size() ? items.get(i)[0] : "+ إضافة");
                return t;
            }
        };
        grid.setAdapter(adapter);
        grid.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int i, long id) {
                if (i < items.size()) opener.open(items.get(i)[1]);
                else edit(-1, "", "");
            }
        });
        grid.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(AdapterView<?> parent, View view, int i, long id) {
                if (i >= items.size()) return false;
                edit(i, items.get(i)[0], items.get(i)[1]);
                return true;
            }
        });
    }

    /** index = -1 لإضافة جديدة. */
    void edit(final int index, String name, String url) {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), dp(8));
        final EditText nameView = field(box, "الاسم", name);
        final EditText urlField = field(box, "العنوان، مثل example.com", url);

        AlertDialog.Builder b = new AlertDialog.Builder(activity)
                .setTitle(index < 0 ? "إضافة للمفضلة" : "تعديل المفضلة")
                .setView(box)
                .setPositiveButton("حفظ", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        String u = urlField.getText().toString().trim();
                        if (u.length() == 0) return;
                        if (!u.startsWith("http://") && !u.startsWith("https://")) u = "https://" + u;
                        String n = nameView.getText().toString().trim();
                        String[] item = {n.length() == 0 ? u : n, u};
                        if (index < 0) items.add(item);
                        else items.set(index, item);
                        save();
                    }
                })
                .setNegativeButton("إلغاء", null);
        if (index >= 0) {
            b.setNeutralButton("حذف", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int which) {
                    items.remove(index);
                    save();
                }
            });
        }
        AlertDialog dialog = b.show();
        ThemeManager.applyDialog(dialog);
        Fonts.apply(dialog.getWindow().getDecorView());
    }

    void refresh() {
        adapter.notifyDataSetChanged();
    }

    private EditText field(LinearLayout box, String hint, String value) {
        EditText e = new EditText(activity);
        e.setHint(hint);
        e.setText(value);
        e.setSingleLine(true);
        box.addView(e);
        return e;
    }

    private int dp(int v) {
        return (int) (v * activity.getResources().getDisplayMetrics().density + 0.5f);
    }

    private void load() {
        String json = prefs.getString(KEY, null);
        if (json == null) {
            items.add(new String[]{"Google", "https://www.google.com"});
            items.add(new String[]{"YouTube", "https://m.youtube.com"});
            return;
        }
        try {
            JSONArray a = new JSONArray(json);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                items.add(new String[]{o.getString("n"), o.getString("u")});
            }
        } catch (JSONException ignored) {
            // بيانات تالفة: نبدأ بقائمة فارغة
        }
    }

    private void save() {
        JSONArray a = new JSONArray();
        try {
            for (String[] item : items) {
                a.put(new JSONObject().put("n", item[0]).put("u", item[1]));
            }
        } catch (JSONException ignored) {
            return;
        }
        prefs.edit().putString(KEY, a.toString()).apply();
        adapter.notifyDataSetChanged();
    }
}
