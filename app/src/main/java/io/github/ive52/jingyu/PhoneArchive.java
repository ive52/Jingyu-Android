package io.github.ive52.jingyu;

import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.Base64;
import android.util.JsonWriter;
import android.view.View;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

final class PhoneArchive {
    interface OpenTurn {
        void open(int window, long turn, boolean mine);
    }

    private static final int CREATE_BACKUP = 7304;
    private static final int RESULT_LIMIT = 100;
    private static final String PENDING_PROFILE = "phone.archive.exportProfile";

    private static final class Entry {
        final String heading, text, preview;
        final int window;
        final long turn;
        final boolean mine;

        Entry(String heading, String text, String preview, int window, long turn, boolean mine) {
            this.heading = heading;
            this.text = text;
            this.preview = preview;
            this.window = window;
            this.turn = turn;
            this.mine = mine;
        }

        @Override public String toString() { return heading + "\n" + preview; }
    }

    private final PhoneChatActivity activity;
    private final OpenTurn openTurn;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private long pendingProfile;
    private boolean writing;

    PhoneArchive(PhoneChatActivity activity, OpenTurn openTurn) {
        this.activity = activity;
        this.openTurn = openTurn;
    }

    void restore(Bundle state) {
        if (state != null) pendingProfile = state.getLong(PENDING_PROFILE);
    }

    void save(Bundle state) {
        state.putLong(PENDING_PROFILE, pendingProfile);
    }

    void close() {
        main.removeCallbacksAndMessages(null);
        worker.shutdown();
    }

    Dialog search(long profile) {
        LinearLayout body = activity.dialogContent("搜索聊天");
        EditText query = activity.field("搜索当前身份的全部聊天记录",false);
        query.setSingleLine(true);
        query.setMaxLines(1);
        query.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        query.setHint("搜索当前身份的全部聊天记录");
        query.setContentDescription("聊天关键词");
        int fallback = dark() ? 0xff8fdef4 : 0xff116480;
        int accent = WhaleCompanion.accent(activity, "phone:" + profile, fallback);

        body.addView(query);

        TextView status = activity.label("",14,dark()?0xffc0d5df:0xff455f6d);
        status.setPadding(0, dp(10), 0, dp(6));
        status.setText("输入关键词，搜索本机聊天记录。");
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        body.addView(status);
        ListView list = new ListView(body.getContext());
        body.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        ArrayAdapter<Entry> items = adapter(list);
        list.setAdapter(items);
        Dialog dialog = activity.dialog(body);
        body.addView(activity.button("关闭",false,dialog::dismiss));
        list.setOnItemClickListener((parent, view, position, id) -> {
            Entry match = items.getItem(position);
            if (match == null) return;
            dialog.dismiss();
            openTurn.open(match.window, match.turn, match.mine);
        });

        TextWatcher filter = new TextWatcher() {
            private Runnable scheduled;
            private int generation;

            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable value) {
                if (scheduled != null) main.removeCallbacks(scheduled);
                int request = ++generation;
                String term = value.toString().trim();
                items.clear();
                if (term.isEmpty()) {
                    status.setText("输入关键词，搜索本机聊天记录。");
                    return;
                }
                status.setText("正在搜索…");
                scheduled = () -> {
                    if (!dialog.isShowing() || worker.isShutdown()) return;
                    worker.execute(() -> {
                        ArrayList<Entry> matches;
                        try {
                            matches = queryTurns(profile, term);
                        } catch (RuntimeException error) {
                            matches = null;
                        }
                        ArrayList<Entry> result = matches;
                        main.post(() -> {
                            if (request != generation || !dialog.isShowing() || !active()) return;
                            if (result == null) {
                                status.setText("无法读取聊天记录。请关闭后重试。");
                                return;
                            }
                            if (result.size() > RESULT_LIMIT) {
                                items.addAll(result.subList(0, RESULT_LIMIT));
                                status.setText("只显示最近 " + RESULT_LIMIT + " 条，请缩小关键词范围。");
                            } else {
                                items.addAll(result);
                                status.setText(result.isEmpty() ? "没有找到匹配的聊天记录。" : result.size() + " 条结果");
                            }
                        });
                    });
                };
                main.postDelayed(scheduled, 220);
            }
        };
        query.addTextChangedListener(filter);
        dialog.setOnDismissListener(ignored -> query.removeTextChangedListener(filter));
        dialog.setOnShowListener(ignored -> {
            query.requestFocus();
            if (dialog.getWindow() != null) {
                dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                        | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            }
        });
        dialog.show();
        activity.sizeDialog(dialog);
        dialog.getWindow().setLayout(Math.min(dp(420),activity.getResources().getDisplayMetrics().widthPixels-dp(32)),
                Math.min(dp(440),activity.getResources().getDisplayMetrics().heightPixels*2/3));
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        query.postDelayed(()->{if(dialog.isShowing()){
            query.requestFocus();
            ((android.view.inputmethod.InputMethodManager)activity.getSystemService(Activity.INPUT_METHOD_SERVICE)).showSoftInput(query,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
        }},150);
        return dialog;
    }

    private ArrayList<Entry> queryTurns(long profile, String term) {
        String sql = "SELECT win,id,question,answer,instr(lower(question),lower(?)),"
                + "instr(lower(answer),lower(?)) FROM turn WHERE person=?"
                + " AND (instr(lower(question),lower(?))>0 OR instr(lower(answer),lower(?))>0)"
                + " ORDER BY id DESC LIMIT " + (RESULT_LIMIT + 1);
        ArrayList<Entry> matches = new ArrayList<>();
        try (PhoneHistory database = new PhoneHistory(activity.getApplicationContext());
             Cursor rows = database.getReadableDatabase().rawQuery(sql,
                     new String[]{term, term, Long.toString(profile), term, term})) {
            while (rows.moveToNext() && matches.size() <= RESULT_LIMIT) {
                if (rows.getInt(5) > 0) matches.add(hit(rows, term, false));
                if (rows.getInt(4) > 0 && matches.size() <= RESULT_LIMIT) matches.add(hit(rows, term, true));
            }
        }
        return matches;
    }

    private Entry hit(Cursor rows, String term, boolean mine) {
        int window = rows.getInt(0);
        String text = rows.getString(mine ? 2 : 3);
        int codePoints = text.codePointCount(0, text.length());
        int start = Math.max(0, rows.getInt(mine ? 4 : 5) - 21);
        int span = Math.max(100, term.codePointCount(0, term.length()) + 24);
        int limit = Math.min(codePoints, start + span);
        String preview = (start > 0 ? "…" : "") + text.substring(text.offsetByCodePoints(0, start),
                text.offsetByCodePoints(0, limit)) + (limit < codePoints ? "…" : "");
        String heading = mine ? "我" : "小鲸鱼";
        return new Entry(heading, text, preview, window, rows.getLong(1), mine);
    }

    Dialog journal(long profile) { return collection(profile, "journal", "日记", "还没有日记，写下今天值得记住的一刻吧。"); }

    Dialog memories(long profile) { return collection(profile, "memories", "记忆", "还没有记忆，可以先记下称呼、偏好或约定。"); }

    private Dialog collection(long profile, String key, String title, String empty) {
        boolean journal = key.equals("journal");
        LinearLayout body = activity.dialogContent(title);
        TextView status = activity.label("正在读取…", 15, dark() ? 0xffc0d9e3 : 0xff42616d);
        status.setLineSpacing(dp(4), 1f);
        status.setPadding(dp(6), dp(12), dp(6), dp(20));
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        body.addView(status);
        ListView list = new ListView(activity);
        body.addView(list, new LinearLayout.LayoutParams(-1, listHeight()));
        list.setVisibility(View.GONE);
        ArrayAdapter<Entry> items = adapter(list);
        list.setAdapter(items);
        Dialog dialog = activity.dialog(body);
        list.setOnItemClickListener((parent, view, position, id) -> {
            Entry item = items.getItem(position);
            if (item != null) new WhaleDialog.Builder(activity).setTitle(item.heading)
                    .setMessage(item.text).setPositiveButton("返回", null).show();
        });
        LinearLayout buttons = new LinearLayout(activity);
        buttons.setPadding(0, dp(8), 0, dp(2));
        buttons.addView(activity.button("关闭",false,dialog::dismiss),new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout.LayoutParams primary = new LinearLayout.LayoutParams(0,-2,1.45f);
        primary.setMarginStart(dp(10));
        buttons.addView(activity.button(journal ? "写日记" : "添加记忆",true,()->{
            dialog.dismiss();
            activity.startActivity(new Intent(activity,WhaleCompanion.class)
                    .putExtra("scope","phone:"+profile).putExtra("tab",key));
        }),primary);
        body.addView(buttons);
        dialog.show();
        activity.sizeDialog(dialog);
        worker.execute(() -> {
            ArrayList<Entry> entries = new ArrayList<>();
            try {
                JSONArray data = WhaleCompanion.list(data(profile), key);
                DateFormat date = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT);
                for (int i = data.length() - 1; i >= 0; i--) {
                    JSONObject item = data.getJSONObject(i);
                    String text = item.getString("text");
                    long at = item.optLong("at");
                    String heading = at > 0 ? date.format(new Date(at)) : title;
                    entries.add(new Entry(heading, text, text, 0, 0, false));
                }
                main.post(() -> {
                    if (!dialog.isShowing() || !active()) return;
                    if (entries.isEmpty()) {
                        status.setText(empty);
                        return;
                    }
                    items.addAll(entries);
                    status.setVisibility(View.GONE);
                    list.setVisibility(View.VISIBLE);
                });
            } catch (Exception error) {
                main.post(() -> {
                    if (dialog.isShowing() && active()) status.setText("无法读取" + title + "。请关闭后重试。");
                });
            }
        });
        return dialog;
    }

    void export(long profile) {
        if (pendingProfile != 0 || writing) {
            toast("正在导出备份。");
            return;
        }
        new WhaleDialog.Builder(activity).setTitle("导出本机备份")
                .setMessage("把当前身份的聊天、日记和记忆保存为 JSON。备份包含聊天原文，请选择可信的保存位置。")
                .setNegativeButton("取消", null).setPositiveButton("选择位置", (dialog, which) -> {
                    String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date());
                    Intent create = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                            .addCategory(Intent.CATEGORY_OPENABLE).setType("application/json")
                            .putExtra(Intent.EXTRA_LOCAL_ONLY, true)
                            .putExtra(Intent.EXTRA_TITLE, "jingyu-phone-" + stamp + ".json");
                    pendingProfile = profile;
                    try {
                        activity.startActivityForResult(create, CREATE_BACKUP);
                    } catch (ActivityNotFoundException | SecurityException error) {
                        pendingProfile = 0;
                        toast("无法打开系统保存界面。");
                    }
                }).show();
    }

    boolean onActivityResult(int request, int result, Intent data, long currentProfile) {
        if (request != CREATE_BACKUP) return false;
        long profile = pendingProfile;
        pendingProfile = 0;
        Uri destination = data == null ? null : data.getData();
        if (result != Activity.RESULT_OK || destination == null || profile == 0) return true;
        if (profile != currentProfile) {
            toast("本机身份已切换，请重新导出。");
            return true;
        }
        writing = true;
        toast("正在保存备份…");
        worker.execute(() -> {
            boolean saved;
            try {
                writeBackup(profile, destination);
                saved = true;
            } catch (Exception error) {
                saved = false;
            }
            String message = saved ? "已保存本机备份。" : "备份未能完整保存。请选择其他位置重试。";
            main.post(() -> {
                writing = false;
                toast(message);
            });
        });
        return true;
    }

    private void writeBackup(long profile, Uri destination) throws Exception {
        SharedPreferences companion = data(profile);
        JSONArray journal = WhaleCompanion.list(companion, "journal");
        JSONArray memories = WhaleCompanion.list(companion, "memories");
        String sql = "SELECT p.name,p.win,p.summary,t.id,t.win,t.question,t.answer,t.reply_id,t.reply_role,"
                + "m.label,m.jpeg FROM profile p LEFT JOIN turn t ON t.person=p.id"
                + " LEFT JOIN turn_media m ON m.turn_id=t.id WHERE p.id=? ORDER BY t.id";
        try (PhoneHistory database = new PhoneHistory(activity.getApplicationContext());
             Cursor rows = database.getReadableDatabase().rawQuery(sql, new String[]{Long.toString(profile)})) {
            if (!rows.moveToFirst()) throw new IOException("找不到本机身份");
            OutputStream stream = activity.getContentResolver().openOutputStream(destination, "wt");
            if (stream == null) throw new IOException("无法打开备份文件");
            try (JsonWriter json = new JsonWriter(new OutputStreamWriter(stream, StandardCharsets.UTF_8))) {
                json.setIndent("  ");
                json.beginObject();
                json.name("format").value("jingyu-phone");
                json.name("version").value(1);
                json.name("exportedAt").value(System.currentTimeMillis());
                json.name("profile").beginObject();
                json.name("name").value(rows.getString(0));
                json.name("window").value(rows.getInt(1));
                json.name("summary").value(rows.getString(2));
                json.endObject();
                json.name("turns").beginArray();
                do {
                    if (rows.isNull(3)) break;
                    json.beginObject();
                    json.name("id").value(rows.getLong(3));
                    json.name("window").value(rows.getInt(4));
                    json.name("question").value(rows.getString(5));
                    json.name("answer").value(rows.getString(6));
                    if (!rows.isNull(7)) {
                        json.name("replyId").value(rows.getLong(7));
                        json.name("replyRole").value(rows.getString(8));
                    }
                    if (!rows.isNull(10)) {
                        json.name("photo").beginObject();
                        json.name("label").value(rows.getString(9));
                        json.name("mimeType").value("image/jpeg");
                        json.name("base64").value(Base64.encodeToString(rows.getBlob(10), Base64.NO_WRAP));
                        json.endObject();
                    }
                    json.endObject();
                } while (rows.moveToNext());
                json.endArray();
                writeEntries(json, "journal", journal);
                writeEntries(json, "memories", memories);
                json.endObject();
            }
        }
    }

    private void writeEntries(JsonWriter json, String key, JSONArray entries) throws Exception {
        json.name(key).beginArray();
        for (int i = 0; i < entries.length(); i++) {
            JSONObject entry = entries.getJSONObject(i);
            json.beginObject();
            json.name("text").value(entry.getString("text"));
            if (entry.has("at")) json.name("at").value(entry.getLong("at"));
            json.endObject();
        }
        json.endArray();
    }

    private SharedPreferences data(long profile) {
        return WhaleCompanion.data(activity.getApplicationContext(), "phone:" + profile);
    }

    private boolean dark() {
        return activity.getSharedPreferences("connection", Activity.MODE_PRIVATE).getBoolean("dark_system_bars", false);
    }

    private ArrayAdapter<Entry> adapter(ListView list) {
        list.setDivider(new android.graphics.drawable.ColorDrawable(dark()?0x335e8392:0x33659bb0));
        list.setDividerHeight(dp(1));
        list.setSelector(WhaleDialog.surface(activity,0x2687cdda,14,0));
        return new ArrayAdapter<Entry>(list.getContext(), 0) {
            @Override public View getView(int position, View convertView, android.view.ViewGroup parent) {
                TextView row = convertView instanceof TextView ? (TextView)convertView : new TextView(activity);
                row.setText(getItem(position).toString());
                row.setPadding(dp(8),dp(12),dp(8),dp(12));
                row.setLineSpacing(dp(3),1);
                row.setTextSize(16);
                row.setTextColor(dark()?0xffeef8fd:0xff132b39);
                row.setMinHeight(dp(62));
                row.setMaxLines(3);
                row.setEllipsize(TextUtils.TruncateAt.END);
                return row;
            }
        };
    }

    private int dp(int size) {
        return Math.round(size * activity.getResources().getDisplayMetrics().density);
    }

    private int listHeight() {
        return Math.min(dp(310), activity.getResources().getDisplayMetrics().heightPixels / 3);
    }

    private boolean active() { return !activity.isFinishing() && !activity.isDestroyed(); }

    private void toast(String message) {
        if (active()) WhaleDialog.notice(activity, message);
    }
}