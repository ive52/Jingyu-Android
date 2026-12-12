package io.github.ive52.jingyu;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

public final class PhoneChatActivity extends Activity {
    private enum Page { CHAT, SETTINGS, PEOPLE }
    private static final String[] PROVIDERS = {"DeepSeek", "OpenAI", "自定义 HTTPS 服务"};
    private static final String[] ENDPOINTS = {PhoneBrain.DEEPSEEK, PhoneBrain.OPENAI, ""};
    private static final String[] EMOJI = {
            "😊", "😂", "🥹", "🤔", "😴", "😮", "😎", "😭",
            "❤️", "💙", "🫂", "👍", "🙌", "✨", "🌙", "☀️",
            "🐳", "🐋", "🐬", "🫧", "🌊", "🐟", "🌸", "🍵"
    };

    private static final class Quote {
        final long turn;
        final boolean mine;
        final String text;

        Quote(long turn, boolean mine, String text) {
            this.turn = turn;
            this.mine = mine;
            this.text = text;
        }
    }

    private static final class Draft {
        String text = "";
        Quote quote;
        PhoneMedia.Item media;
    }

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final LinkedHashMap<Long, Draft> drafts = new LinkedHashMap<>();
    private PhoneHistory history;
    private SharedPreferences prefs;
    private PhoneHistory.Profile person;
    private Page page;
    private FrameLayout root;
    private EditText composer, settingsHost, settingsKey, settingsModel;
    private LinearLayout quoteSlot, mediaSlot;
    private View letterNotice;
    private PhoneArchive archive;
    private long imagePickerProfile, speechProfile, loadingImageProfile;
    private int mediaRevision;
    private String focusedMessage;
    private View emojiPanel;
    private PopupWindow popup;
    private BackdropGlass headerGlass, composerGlass;
    private boolean busy, dark, speechReady;
    private int timelineLimit = 100;
    private long timelineThrough;
    private int viewed, fg, bg, panel, accent, muted, outgoing;
    private long appearanceVersion;
    private String notice = "";
    private TextToSpeech speech;
    private String pendingSpeech;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("connection", MODE_PRIVATE);
        history = new PhoneHistory(getApplicationContext());
        person = history.profile(prefs.getLong("phone_profile", 1));
        archive = new PhoneArchive(this, (window, turn, mine) -> {
            focusedMessage = messageTag(turn, mine);
            timelineThrough = turn;
            timelineLimit = 100;
            chat(person.window);
        });
        archive.restore(state);
        if (state != null && state.getLong("profile") == person.id) {
            Draft restored = draft();
            restored.text = state.getString("draft", "");
            imagePickerProfile = state.getLong("imagePickerProfile");
            speechProfile = state.getLong("speechProfile");
            byte[] image = state.getByteArray("draftImage");
            if(image==null && state.getBoolean("draftImageFile",false)) {
                java.io.File file=draftImageFile(person.id);
                try{if(file.isFile()&&file.length()<=4*1024*1024)image=java.nio.file.Files.readAllBytes(file.toPath());}catch(java.io.IOException ignored){}
            }
            if (image != null) restored.media = new PhoneMedia.Item(state.getString("draftImageLabel", "图片"), image);
            long turn = state.getLong("quoteTurn");
            if (turn != 0) restored.quote = new Quote(turn, state.getBoolean("quoteMine"), state.getString("quoteText", ""));
        }
        if (person.sealed.isEmpty()) settings();
        else chat(person.window);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        rememberDraft();
        Draft draft = draft();
        state.putLong("profile", person.id);
        state.putString("draft", draft.text);
        archive.save(state);
        state.putLong("imagePickerProfile", imagePickerProfile);
        state.putLong("speechProfile", speechProfile);
        if (draft.media != null) {
            try(java.io.FileOutputStream out=new java.io.FileOutputStream(draftImageFile(person.id))) {
                out.write(draft.media.jpeg);state.putBoolean("draftImageFile",true);
            }catch(java.io.IOException e){toast("图片草稿暂时无法保存，请返回后重新选择。");}
            state.putString("draftImageLabel", draft.media.label);
        }
        if (draft.quote != null) {
            state.putLong("quoteTurn", draft.quote.turn);
            state.putBoolean("quoteMine", draft.quote.mine);
            state.putString("quoteText", draft.quote.text);
        }
        super.onSaveInstanceState(state);
    }

    private java.io.File draftImageFile(long profile) {return new java.io.File(getFilesDir(),"phone-draft-"+profile+".jpg");}

    private String scope() { return "phone:" + person.id; }

    private void updateAppearance() {
        dark = prefs.getBoolean("dark_system_bars", false);
        fg = dark ? 0xffeef8fd : 0xff132b39;
        bg = dark ? 0xff101d25 : 0xffedf5f8;
        panel = dark ? 0xff182b36 : 0xfffbfdfe;
        accent = WhaleCompanion.accent(this, scope(), dark ? 0xff8fdef4 : 0xff116480);
        muted = dark ? 0xffabc3d0 : 0xff4e6774;
        outgoing = dark ? 0xff244957 : 0xffd7f0f7;
        appearanceVersion = WhaleCompanion.appearanceVersion(this, scope());
        getWindow().setStatusBarColor(bg);
        getWindow().setNavigationBarColor(bg);
        View decor = getWindow().getDecorView();
        int lightBars = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        int flags = decor.getSystemUiVisibility();
        decor.setSystemUiVisibility(dark ? flags & ~lightBars : flags | lightBars);
    }

    @Override protected void onResume() {
        super.onResume();
        refreshAppearance();
        if (letterNotice != null) letterNotice.setVisibility(
                WhaleCompanion.unreadLetter(this, "phone:" + person.id) ? View.VISIBLE : View.GONE);
    }

    private void refreshAppearance() {
        if (page == null || isFinishing() || isDestroyed()) return;
        if (dark == prefs.getBoolean("dark_system_bars", false)
                && appearanceVersion == WhaleCompanion.appearanceVersion(this, scope())) return;
        if (page == Page.CHAT) chat(viewed);
        else if (page == Page.SETTINGS && settingsHost != null) {
            String host = settingsHost.getText().toString();
            String key = settingsKey.getText().toString();
            String model = settingsModel.getText().toString();
            settings(host, key, model, settingsHost.getVisibility() == View.VISIBLE ? 2 : provider(host));
        } else profiles();
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) refreshAppearance();
    }

    int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    TextView label(String value, int size, int color) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        return t;
    }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        return drawable;
    }

    private GradientDrawable glassShape(int radius) {
        int[] colors = dark ? new int[]{0xed294b5a, 0xf116303d} : new int[]{0xfaffffff, 0xe4e0f2f8};
        GradientDrawable drawable = new GradientDrawable(GradientDrawable.Orientation.TL_BR, colors);
        drawable.setCornerRadius(dp(radius));
        drawable.setStroke(dp(1), dark ? 0x775e8392 : 0xe8ffffff);
        return drawable;
    }

    private RippleDrawable ripple(Drawable fill, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(dark ? 0x558fdef4 : 0x38116480),
                fill, shape(Color.WHITE, radius));
    }

    Button button(String text, boolean primary, Runnable action) {
        Button control = new Button(this);
        control.setText(text);
        control.setTextSize(15);
        control.setTypeface(Typeface.DEFAULT, primary ? Typeface.BOLD : Typeface.NORMAL);
        control.setAllCaps(false);
        control.setTextColor(primary ? (dark ? 0xff142c36 : Color.WHITE) : accent);
        control.setStateListAnimator(null);
        control.setBackgroundTintList(null);
        control.setBackground(ripple(primary ? shape(dark ? 0xff8fdef4 : 0xff116480, 24) : glassShape(24), 24));
        control.setMinWidth(0);
        control.setMinimumWidth(0);
        control.setMinHeight(dp(44));
        control.setMinimumHeight(0);
        control.setPadding(dp(12), dp(6), dp(12), dp(6));
        control.setOnClickListener(v -> action.run());
        return control;
    }

    private TextView menuRow(String title, String detail, Runnable action) {
        TextView row = label(detail.isEmpty() ? title : title + "\n" + detail, 15, fg);
        row.setMinHeight(dp(48));
        row.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(8), dp(14), dp(8));
        row.setBackground(ripple(null, 14));
        row.setFocusable(true);
        row.setOnClickListener(v -> action.run());
        return row;
    }

    private Draft draft() {
        Draft draft = drafts.get(person.id);
        if (draft == null) {
            draft = new Draft();
            drafts.put(person.id, draft);
        }
        return draft;
    }

    private void rememberDraft() {
        if (composer != null) draft().text = composer.getText().toString();
    }

    private void reset(Page next) {
        rememberDraft();
        if (popup != null) popup.dismiss();
        page = next;
        composer = null;
        settingsHost = null;
        settingsKey = null;
        settingsModel = null;
        quoteSlot = null;
        mediaSlot = null;
        letterNotice = null;
        emojiPanel = null;
        headerGlass = null;
        composerGlass = null;
        updateAppearance();
        root = new FrameLayout(this);
        Drawable pattern = WhaleCompanion.backdrop(this, scope());
        if (pattern != null) {
            pattern = pattern.mutate();
            pattern.setAlpha(WhaleCompanion.hasWall(this,scope()) ? 205 : (dark ? 60 : 40));
            root.setBackground(new LayerDrawable(new Drawable[]{new ColorDrawable(bg), pattern}));
        } else root.setBackgroundColor(bg);
        root.setFocusableInTouchMode(true);
        setContentView(root);
        root.requestFocus();
    }

    private LinearLayout header(String title, String detail) {
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(6), dp(6), dp(8), dp(6));
        ImageButton back = new ImageButton(this);
        back.setImageResource(R.drawable.jingyu_back);
        back.setColorFilter(fg);
        back.setBackground(ripple(null, 18));
        back.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        back.setContentDescription("返回");
        back.setOnClickListener(v -> navigateBack());
        bar.addView(back, new LinearLayout.LayoutParams(dp(44), dp(48)));

        ImageView whale = new ImageView(this);
        whale.setImageResource(R.drawable.app_icon);
        whale.setContentDescription("小鲸鱼头像");
        bar.addView(whale, new LinearLayout.LayoutParams(dp(42), dp(42)));
        LinearLayout names = column();
        names.setGravity(Gravity.CENTER_VERTICAL);
        names.setPadding(dp(8), 0, dp(4), 0);
        TextView heading = label(title, 18, fg);
        heading.setTypeface(null, Typeface.BOLD);
        TextView subtitle = label(detail, 12, muted);
        subtitle.setSingleLine();
        subtitle.setEllipsize(TextUtils.TruncateAt.END);
        names.addView(heading);
        names.addView(subtitle);
        bar.addView(names, new LinearLayout.LayoutParams(0, dp(48), 1));

        Button menu = button("⋯", false, () -> {});
        menu.setTextSize(21);
        menu.setContentDescription("独立聊天菜单");
        menu.setOnClickListener(v -> showMenu(v));
        bar.addView(menu, new LinearLayout.LayoutParams(dp(48), dp(44)));
        return bar;
    }

    private void installStage(ScrollView scroll, LinearLayout bar, LinearLayout bottom, View controls) {
        scroll.setClipToPadding(false);
        root.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        FrameLayout.LayoutParams top = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        top.setMargins(dp(9), dp(7), dp(9), 0);
        root.addView(bar, top);
        headerGlass = applyGlass(bar, scroll, 26);
        bar.setElevation(dp(9));
        if (bottom != null) {
            FrameLayout.LayoutParams foot = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
            foot.setMargins(dp(9), 0, dp(9), dp(7));
            root.addView(bottom, foot);
            composerGlass = applyGlass(controls, scroll, 27);
            bottom.setElevation(dp(11));
        }

        View.OnLayoutChangeListener resize = (v, l, t, r, b, ol, ot, or, ob) -> {
            int topPadding = bar.getHeight() + dp(12);
            int bottomPadding = bottom == null ? dp(10) : bottom.getHeight() + dp(12);
            if (scroll.getPaddingTop() != topPadding || scroll.getPaddingBottom() != bottomPadding) {
                scroll.setPadding(0, topPadding, 0, bottomPadding);
            }
            refreshGlass();
        };
        bar.addOnLayoutChangeListener(resize);
        if (bottom != null) bottom.addOnLayoutChangeListener(resize);
        scroll.setOnScrollChangeListener((v, x, y, ox, oy) -> refreshGlass());
        scroll.getChildAt(0).addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> refreshGlass());
    }

    private BackdropGlass applyGlass(View view, ScrollView scroll, int corner) {
        BackdropGlass glass = new BackdropGlass(view, root, scroll, dark, corner);
        glass.setTransparency(prefs.getInt("glass_transparency", 50));
        int left = view.getPaddingLeft(), top = view.getPaddingTop();
        int right = view.getPaddingRight(), bottom = view.getPaddingBottom();
        view.setBackground(glass);
        view.setPadding(left, top, right, bottom);
        return glass;
    }

    private void refreshGlass() {
        if (headerGlass != null) headerGlass.backdropChanged();
        if (composerGlass != null) composerGlass.backdropChanged();
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (headerGlass != null) headerGlass.point(event);
        if (composerGlass != null) composerGlass.point(event);
        return super.dispatchTouchEvent(event);
    }

    private void showMenu(View anchor) {
        ArrayList<String> titles = new ArrayList<>();
        ArrayList<Runnable> actions = new ArrayList<>();
        titles.add("陪伴手帐");
        actions.add(this::openCompanion);
        titles.add("本机身份");
        actions.add(this::profiles);
        if (page != Page.SETTINGS && !busy) {
            titles.add("大脑设置");
            actions.add(this::settings);
        }
        if (page != Page.CHAT && !person.sealed.isEmpty()) {
            titles.add("继续聊天");
            actions.add(() -> chat(person.window));
        }
        titles.add("搜索聊天");
        actions.add(() -> archive.search(person.id));
        titles.add("日记");
        actions.add(() -> archive.journal(person.id));
        titles.add("记忆");
        actions.add(() -> archive.memories(person.id));
        titles.add("关于与更新");
        actions.add(this::about);
        titles.add("导出备份");
        actions.add(() -> archive.export(person.id));
        titles.add(dark ? "切换到浅色" : "切换到深色");
        actions.add(() -> {
            prefs.edit().putBoolean("dark_system_bars", !dark).apply();
            refreshAppearance();
        });
        openPopup(anchor, titles.toArray(new String[0]), actions.toArray(new Runnable[0]));
    }

    private void openPopup(View anchor, String[] titles, Runnable[] actions) {
        if (popup != null) popup.dismiss();
        LinearLayout content = column();
        content.setPadding(dp(6), dp(6), dp(6), dp(6));
        content.setBackground(glassShape(22));
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(content);
        PopupWindow menu = new PopupWindow(scroll, dp(218), -2, true);
        menu.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        menu.setOutsideTouchable(true);
        menu.setElevation(dp(12));
        for (int i = 0; i < titles.length; i++) {
            final Runnable action = actions[i];
            content.addView(menuRow(titles[i], "", () -> {
                menu.dismiss();
                action.run();
            }));
        }
        content.measure(View.MeasureSpec.makeMeasureSpec(dp(218), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.UNSPECIFIED);
        menu.setHeight(Math.min(content.getMeasuredHeight(), menu.getMaxAvailableHeight(anchor, dp(6))));
        menu.setOnDismissListener(() -> { if (popup == menu) popup = null; });
        popup = menu;
        menu.showAsDropDown(anchor, 0, dp(6), Gravity.END);
    }

    private void openCompanion() {
        rememberDraft();
        WhaleCompanion.open(this, "phone:" + person.id);
    }

    private void about() {
        new WhaleDialog.Builder(this).setTitle("鲸语 · 独立版 1.0.0")
                .setMessage("聊天记录保存在本机。发送消息时，相关上下文会交给你配置的模型服务。\n\n点击下方按钮，可用浏览器查看 GitHub 发布页。")
                .setNegativeButton("关闭", null)
                .setPositiveButton("查看版本", (d, which) -> {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(
                                "https://github.com/ive52/Jingyu-Android/releases/latest")));
                    } catch (android.content.ActivityNotFoundException e) {
                        toast("请用浏览器访问 GitHub 上的 ive52/Jingyu-Android。");
                    }
                }).show();
    }

    private void select(long id) {
        timelineThrough=0;timelineLimit=100;
        if (busy && id != person.id) {
            toast("小鲸鱼正在回复，稍后可以切换身份。");
            return;
        }
        if (id != person.id) notice = "";
        rememberDraft();
        composer = null;
        if (speech != null) speech.stop();
        pendingSpeech = null;
        prefs.edit().putLong("phone_profile", id).apply();
        person = history.profile(id);
        if (person.sealed.isEmpty()) settings();
        else chat(person.window);
    }

    private void profiles() {
        reset(Page.PEOPLE);
        ScrollView scroll = new ScrollView(this);
        LinearLayout card = contentCard(scroll);
        addSection(card, "本机身份");
        for (java.util.Map.Entry<String, Long> entry : history.profiles().entrySet()) {
            long id = entry.getValue();
            String state = id == person.id ? "当前身份" : "";
            card.addView(menuRow(entry.getKey(), state, () -> select(id)));
        }
        addControl(card, button("新建本机身份", true, this::createProfile));
        installStage(scroll, header("鲸语", "独立聊天"), null, null);
    }

    private void createProfile() {
        if (busy) {
            toast("小鲸鱼正在回复，稍后可以新建身份。");
            return;
        }
        LinearLayout content = dialogContent("新建本机身份");
        EditText name = field("本机称呼", false);
        addControl(content, name);
        TextView status = label("", 14, muted);
        content.addView(status);
        Dialog dialog = dialog(content);
        addControl(content, button("创建", true, () -> {
            String value = name.getText().toString().trim();
            if (value.isEmpty()) {
                status.setText("请输入本机称呼。");
                return;
            }
            try {
                long id = history.createProfile(value);
                dialog.dismiss();
                select(id);
            } catch (android.database.sqlite.SQLiteConstraintException e) {
                status.setText("这个身份已存在。");
            }
        }));
        addControl(content, button("取消", false, dialog::dismiss));
        dialog.show();
        sizeDialog(dialog);
    }

    private void windows() {
        int latest = person.window;
        String[] titles = new String[latest];
        for (int i = 0; i < latest; i++) {
            titles[i] = "第 " + (latest - i) + " 窗" + (i == 0 ? " · 当前" : " · 原文");
        }
        choose("聊天窗口", titles, false, index -> chat(latest - index));
    }

    private ScrollView newScroll() {
        ScrollView scroll = new ScrollView(this) {
            @Override protected void onSizeChanged(int w,int h,int oldw,int oldh) {
                int range=getChildCount()==0?0:Math.max(0,getChildAt(0).getHeight()+getPaddingTop()+getPaddingBottom()-oldh);
                boolean atEnd=oldh>0 && getScrollY()>=range-dp(24);
                super.onSizeChanged(w,h,oldw,oldh);
                if(atEnd)post(()->fullScroll(View.FOCUS_DOWN));
            }
        };
        scroll.setVerticalScrollBarEnabled(false);
        return scroll;
    }

    private LinearLayout contentCard(ScrollView scroll) {
        LinearLayout wrapper = column();
        wrapper.setPadding(dp(14), dp(5), dp(14), dp(14));
        scroll.addView(wrapper, new ScrollView.LayoutParams(-1, -2));
        LinearLayout card = column();
        card.setPadding(dp(16), dp(12), dp(16), dp(16));
        card.setBackground(glassShape(24));
        wrapper.addView(card);
        return card;
    }

    void addSection(LinearLayout card, String text) {
        TextView heading = label(text, 20, fg);
        heading.setTypeface(null, Typeface.BOLD);
        heading.setPadding(0, dp(4), 0, dp(8));
        card.addView(heading);
    }

    private void addControl(LinearLayout card, View view) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(8);
        card.addView(view, p);
    }

    private void addFieldLabel(LinearLayout card, String value) {
        TextView heading = label(value, 14, fg);
        heading.setTypeface(null, Typeface.BOLD);
        heading.setPadding(0, dp(16), 0, 0);
        card.addView(heading);
    }

    EditText field(String hint, boolean password) {
        EditText input = new EditText(this);
        input.setSingleLine();
        input.setTextSize(16);
        input.setTextColor(fg);
        input.setHintTextColor(muted);
        input.setHint(hint);
        input.setPadding(dp(14), dp(9), dp(14), dp(9));
        input.setMinHeight(dp(46));
        input.setBackgroundTintList(null);
        input.setBackground(shape(bg, 17));
        if (password) {
            input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
            input.setSaveEnabled(false);
        }
        return input;
    }

    LinearLayout dialogContent(String title) {
        LinearLayout content = column();
        content.setPadding(dp(16), dp(12), dp(16), dp(12));
        content.setBackground(glassShape(26));
        content.setFocusableInTouchMode(true);
        addSection(content, title);
        return content;
    }

    Dialog dialog(LinearLayout content) {
        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(content);
        dialog.setCanceledOnTouchOutside(true);
        content.requestFocus();
        return dialog;
    }

    void sizeDialog(Dialog dialog) {
        Window window = dialog.getWindow();
        if (window == null) return;
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setLayout(Math.min(dp(420), getResources().getDisplayMetrics().widthPixels - dp(32)), -2);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
    }

    private void choose(String title, String[] entries, boolean searchable, Consumer<Integer> picked) {
        LinearLayout content = dialogContent(title);
        EditText search = searchable ? field("搜索模型", false) : null;
        if (search != null) addControl(content, search);
        ScrollView scroll = newScroll();
        LinearLayout rows = column();
        scroll.addView(rows);
        content.addView(scroll, new LinearLayout.LayoutParams(-1,
                Math.min(dp(48 * Math.min(6, entries.length)), getResources().getDisplayMetrics().heightPixels / 3)));
        Dialog dialog = dialog(content);
        Runnable render = () -> {
            rows.removeAllViews();
            String needle = search == null ? "" : search.getText().toString().trim().toLowerCase(Locale.ROOT);
            for (int i = 0; i < entries.length; i++) {
                if (!entries[i].toLowerCase(Locale.ROOT).contains(needle)) continue;
                final int index = i;
                rows.addView(menuRow(entries[i], "", () -> {
                    dialog.dismiss();
                    picked.accept(index);
                }));
            }
            if (rows.getChildCount() == 0) rows.addView(label("没有匹配的模型", 14, muted));
            scroll.scrollTo(0, 0);
        };
        if (search != null) search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { render.run(); }
            @Override public void afterTextChanged(Editable value) {}
        });
        render.run();
        addControl(content, button("关闭", false, dialog::dismiss));
        dialog.show();
        sizeDialog(dialog);
    }

    private String formKey(PhoneHistory.Profile profile, String base, EditText key) throws Exception {
        String value = key.getText().toString().trim();
        if (!value.isEmpty()) return value;
        if (!base.equals(profile.base) || profile.sealed.isEmpty()) {
            throw new IllegalArgumentException("请输入这个服务的 API Key。");
        }
        return PhoneBrain.unseal(profile.sealed);
    }

    private static int provider(String endpoint) {
        if (PhoneBrain.DEEPSEEK.equals(endpoint)) return 0;
        if (PhoneBrain.OPENAI.equals(endpoint)) return 1;
        return 2;
    }

    private void settings() {
        String host = person.base.isEmpty() ? PhoneBrain.DEEPSEEK : person.base;
        settings(host, "", person.model, provider(host));
    }

    private void settings(String hostDraft, String secretDraft, String modelDraft, int providerDraft) {
        reset(Page.SETTINGS);
        PhoneHistory.Profile profile = person;
        ScrollView scroll = newScroll();
        LinearLayout form = contentCard(scroll);
        addSection(form, "连接我的大脑");
        form.addView(label("手机将当前身份的消息和对话上下文直接发送给所选模型服务。使用费用由该服务按你的账户计收。", 14, muted));

        int[] selected = {providerDraft};
        EditText host = field("HTTPS API 根地址", false);
        host.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        host.setText(hostDraft);
        host.setVisibility(selected[0] == 2 ? View.VISIBLE : View.GONE);
        EditText key = field(profile.sealed.isEmpty() || !profile.base.equals(hostDraft)
                ? "输入 API Key" : "已保存，留空沿用", true);
        key.setText(secretDraft);
        EditText model = field("输入模型 ID", false);
        model.setText(modelDraft);
        settingsHost = host;
        settingsKey = key;
        settingsModel = model;
        TextView status = label("", 14, muted);
        Button service = button(PROVIDERS[selected[0]], false, () -> {});
        service.setOnClickListener(v -> choose("选择模型服务", PROVIDERS, false, i -> {
            if (i != selected[0]) {
                host.setText(ENDPOINTS[i]);
                key.setText("");
                model.setText("");
                status.setText("");
            }
            selected[0] = i;
            host.setVisibility(i == 2 ? View.VISIBLE : View.GONE);
            service.setText(PROVIDERS[i]);
            key.setHint(profile.sealed.isEmpty() || !profile.base.equals(host.getText().toString())
                    ? "输入 API Key" : "已保存，留空沿用");
        }));
        addFieldLabel(form, "模型服务");
        addControl(form, service);
        addControl(form, host);
        addFieldLabel(form, "API Key");
        addControl(form, key);
        addFieldLabel(form, "模型");
        addControl(form, model);
        Button discover = button("获取可用模型", false, () -> {});
        discover.setOnClickListener(v -> discoverModels(profile, host, key, model, status, discover));
        addControl(form, discover);
        addControl(form, status);
        addFieldLabel(form, "模型上下文容量（tokens）");
        EditText capacity=field("例如 16384",false);
        capacity.setInputType(InputType.TYPE_CLASS_NUMBER);
        SharedPreferences memory=WhaleCompanion.data(this,"phone:"+profile.id);
        capacity.setText(Integer.toString(memory.getInt("contextCapacity",ContextPolicy.DEFAULT_CAPACITY)));
        addControl(form,capacity);
        form.addView(label("按模型实际容量填写。接近预算时在后台整理记忆，聊天记录连续保留；估算会为回复预留空间。",13,muted));
        Button save = button("保存并聊天", true, () -> {
            try {
                String base = PhoneBrain.endpoint(host.getText().toString());
                String modelId = model.getText().toString().trim();
                if (modelId.isEmpty()) {
                    status.setText("请选择模型，或手动填写模型 ID。");
                    return;
                }
                int capacityValue=Integer.parseInt(capacity.getText().toString());
                if(capacityValue<4096||capacityValue>2000000)throw new IllegalArgumentException("上下文容量应在 4096 到 2000000 之间。");
                history.configure(profile.id, base, modelId, PhoneBrain.seal(formKey(profile, base, key)));
                memory.edit().putInt("contextCapacity",capacityValue).apply();
                key.setText("");
                select(profile.id);
            } catch (Exception e) {
                status.setText(error(e));
            }
        });
        save.setEnabled(!busy);
        save.setAlpha(busy ? .55f : 1f);
        addControl(form, save);
        addControl(form, button("陪伴手帐", false, this::openCompanion));
        installStage(scroll, header("大脑设置", "本机身份 · " + profile.name), null, null);
    }

    private void discoverModels(PhoneHistory.Profile profile, EditText host, EditText key, EditText model,
                                TextView status, Button discover) {
        try {
            String base = PhoneBrain.endpoint(host.getText().toString());
            String secret = formKey(profile, base, key);
            String enteredKey = key.getText().toString();
            discover.setEnabled(false);
            discover.setAlpha(.55f);
            status.setText("正在获取模型…");
            worker.execute(() -> {
                String[] ids = null;
                String failure = "";
                try { ids = PhoneBrain.models(base, secret); }
                catch (Exception e) { failure = error(e); }
                final String[] options = ids;
                final String message = failure;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || !discover.isAttachedToWindow() || person.id != profile.id) return;
                    discover.setEnabled(true);
                    discover.setAlpha(1f);
                    status.setText("");
                    if (!base.equals(host.getText().toString().trim().replaceAll("/+$", ""))
                            || !enteredKey.equals(key.getText().toString())) return;
                    if (options == null) status.setText(message + " 可手动填写模型 ID。");
                    else choose("可用模型", options, options.length > 6, i -> model.setText(options[i]));
                });
            });
        } catch (Exception e) {
            status.setText(error(e));
        }
    }

    private void chat(int window) {
        person = history.profile(person.id);
        boolean active = true;
        reset(Page.CHAT);
        viewed = person.window;

        ScrollView scroll = newScroll();
        LinearLayout messages = column();
        messages.setPadding(dp(12), dp(7), dp(12), dp(7));
        scroll.addView(messages, new ScrollView.LayoutParams(-1, -2));
        if(timelineThrough!=0)messages.addView(button("回到最新消息",false,()->{timelineThrough=0;timelineLimit=100;chat(person.window);}));
        try(Cursor first=history.timeline(person.id,timelineLimit,timelineThrough)) {
            if(first.moveToFirst() && history.hasEarlier(person.id,first.getLong(2))) {
                long anchor=first.getLong(2);
                messages.addView(button("查看更早的消息",false,()->{
                    timelineLimit+=100;focusedMessage=messageTag(anchor,true);chat(person.window);
                }));
            }
        }

        try (Cursor rows = history.timeline(person.id, timelineLimit, timelineThrough)) {
            while (rows.moveToNext()) {
                long turnId = rows.getLong(2);
                Quote source = rows.isNull(5) ? null
                        : new Quote(rows.getLong(3), "user".equals(rows.getString(4)), rows.getString(5));
                bubble(messages, new Quote(turnId, true, rows.getString(0)), source, !rows.isNull(1));
                if (!rows.isNull(1)) bubble(messages, new Quote(turnId, false, rows.getString(1)), null, true);
            }
        }
        if (messages.getChildCount() == 0) {
            TextView empty = label("给小鲸鱼发一条消息，开始聊天。", 14, muted);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, dp(30), 0, 0);
            messages.addView(empty);
        }

        if (active) {
            String scope = "phone:" + person.id;
            letterNotice = button("小鲸鱼来信", false, () -> WhaleCompanion.openLetters(this, scope));
            letterNotice.setVisibility(WhaleCompanion.unreadLetter(this, scope) ? View.VISIBLE : View.GONE);
            messages.addView(letterNotice, 0);
        }

        LinearLayout bottom = column();
        LinearLayout controls = column();
        controls.setPadding(dp(8), dp(8), dp(8), dp(8));
        controls.setClipChildren(false);
        controls.setClipToPadding(false);
        if (!active) controls.addView(button("返回当前窗口", false, () -> chat(person.window)));
        else {
            long pending = history.pending(person.id);
            if (pending != 0) showPending(controls, pending);
            else buildComposer(bottom, controls);
        }
        bottom.addView(controls);
        installStage(scroll, header("小鲸鱼", person.name + " · 独立聊天"), bottom, controls);
        View target = focusedMessage == null ? null : messages.findViewWithTag(focusedMessage);
        focusedMessage = null;
        if (active || target != null) scroll.getViewTreeObserver().addOnGlobalLayoutListener(new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
            @Override public void onGlobalLayout() {
                if (scroll.getPaddingTop() == 0) return;
                scroll.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                scroll.post(() -> {
                    if (target == null) scroll.fullScroll(View.FOCUS_DOWN);
                    else scroll.scrollTo(0, target.getTop() - scroll.getPaddingTop());
                });
            }
        });
    }

    private void showPending(LinearLayout controls, long turn) {
        String text = busy ? "小鲸鱼正在思考…" : notice.isEmpty() ? "这条消息尚未收到回复。" : notice;
        TextView status = label(text, 14, muted);
        status.setPadding(dp(12), dp(8), dp(12), dp(8));
        controls.addView(status);
        if (!busy) controls.addView(button("重试这条消息", false, () -> send(turn)));
    }

    private void buildComposer(LinearLayout bottom, LinearLayout controls) {
        quoteSlot = column();
        quoteSlot.setPadding(dp(2), 0, dp(2), dp(4));
        bottom.addView(quoteSlot);
        updateQuote();
        mediaSlot = column();
        bottom.addView(mediaSlot);
        updateMedia();
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClipChildren(false);
        composer = field("写一条消息…", false);
        composer.setSingleLine(false);
        composer.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        composer.setGravity(Gravity.TOP | Gravity.START);
        composer.setMaxLines(4);
        composer.setTextSize(15);
        composer.setText(draft().text);
        composer.setSelection(composer.length());
        composer.setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) setEmojiVisible(false);
            return false;
        });
        Button add = button("+", false, this::openMediaMenu);
        add.setContentDescription("添加图片、表情或语音输入");
        add.setTextSize(24);
        add.setPadding(0, 0, 0, 0);
        LinearLayout.LayoutParams addSize = new LinearLayout.LayoutParams(dp(44), dp(46));
        addSize.rightMargin = dp(4);
        row.addView(add, addSize);
        row.addView(composer, new LinearLayout.LayoutParams(0, -2, 1));

        Button emoji = button("☺︎", false, this::toggleEmoji);
        emoji.setTextSize(22);
        emoji.setPadding(0, 0, 0, 0);
        emoji.setContentDescription("表情");
        Button send = button("发送", true, this::sendDraft);
        send.setPadding(dp(4), dp(4), dp(4), dp(4));
        LinearLayout.LayoutParams emojiSize = new LinearLayout.LayoutParams(dp(44), dp(46));
        emojiSize.leftMargin = dp(3);
        row.addView(emoji, emojiSize);
        LinearLayout.LayoutParams sendSize = new LinearLayout.LayoutParams(dp(60), dp(46));
        sendSize.leftMargin = dp(4);
        row.addView(send, sendSize);
        controls.addView(row);
        emojiPanel = emojiGrid();
        controls.addView(emojiPanel);
    }

    private boolean currentComposer(long profile) {
        return !isFinishing() && !isDestroyed() && page == Page.CHAT && composer != null
                && person.id == profile && viewed == person.window;
    }

    private void openMediaMenu() {
        long profile = person.id;
        choose("添加到当前消息", new String[]{"选择图片", "本机表情", "语音输入"}, false, choice -> {
                    if (!currentComposer(profile)) return;
                    try {
                        if (choice == 0) {
                            imagePickerProfile = profile;
                            PhoneMedia.pickImage(this);
                        } else if (choice == 1) {
                            PhoneMedia.chooseSticker(this, profile, item -> {
                                if (!currentComposer(profile)) return;
                                mediaRevision++;
                                loadingImageProfile = 0;
                                setDraftMedia(profile, item);
                            });
                        } else if (PhoneSpeech.start(this)) {
                            speechProfile = profile;
                        }
                    } catch (RuntimeException error) {
                        imagePickerProfile = 0;
                        toast(error(error));
                    }
                });
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (archive.onActivityResult(request, result, data, person.id)) return;
        if (request == PhoneSpeech.REQUEST) {
            long profile = speechProfile;
            speechProfile = 0;
            String text = PhoneSpeech.result(result, data);
            if (!text.isEmpty() && currentComposer(profile)) insertEmoji(text);
            return;
        }
        if (request != PhoneMedia.PICK_IMAGE) return;
        long profile = imagePickerProfile;
        imagePickerProfile = 0;
        if (result != RESULT_OK || data == null || data.getData() == null || !currentComposer(profile)) return;
        android.net.Uri uri = data.getData();
        int revision = ++mediaRevision;
        loadingImageProfile = profile;
        worker.execute(() -> {
            try {
                PhoneMedia.Item item = PhoneMedia.readImage(this, uri);
                runOnUiThread(() -> finishImage(profile, revision, item, null));
            } catch (Exception error) {
                runOnUiThread(() -> finishImage(profile, revision, null, error));
            }
        });
    }

    private void finishImage(long profile, int revision, PhoneMedia.Item item, Exception failure) {
        if (revision != mediaRevision) return;
        loadingImageProfile = 0;
        if (!currentComposer(profile)) return;
        if (failure == null) setDraftMedia(profile, item);
        else toast(error(failure));
    }

    private void setDraftMedia(long profile, PhoneMedia.Item item) {
        if (!currentComposer(profile)) return;
        draft().media = item;
        updateMedia();
    }

    private void updateMedia() {
        if (mediaSlot == null) return;
        PhoneMedia.Item item = draft().media;
        mediaSlot.removeAllViews();
        if (item == null) return;
        LinearLayout card = new LinearLayout(this);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.addView(PhoneMedia.preview(this, item, true), new LinearLayout.LayoutParams(dp(64), dp(54)));
        TextView title = label(item.label + " · 待发送", 13, fg);
        title.setPadding(dp(6), 0, dp(6), 0);
        card.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        card.addView(button("移除", false, () -> { draft().media = null; draftImageFile(person.id).delete(); updateMedia(); }));
        mediaSlot.addView(card);
    }

    private View emojiGrid() {
        LinearLayout grid = column();
        grid.setPadding(dp(2), dp(5), dp(2), dp(3));
        grid.setVisibility(View.GONE);
        for (int start = 0; start < EMOJI.length; start += 8) {
            LinearLayout row = new LinearLayout(this);
            for (int index = start; index < start + 8; index++) {
                String value = EMOJI[index];
                TextView item = label(value, 23, fg);
                item.setGravity(Gravity.CENTER);
                item.setFocusable(true);
                item.setBackground(ripple(null, 12));
                item.setOnClickListener(v -> insertEmoji(value));
                row.addView(item, new LinearLayout.LayoutParams(0, dp(42), 1));
            }
            grid.addView(row);
        }
        return grid;
    }

    private void toggleEmoji() {
        if (composer == null || emojiPanel == null) return;
        boolean open = emojiPanel.getVisibility() != View.VISIBLE;
        if (open) keyboard().hideSoftInputFromWindow(composer.getWindowToken(), 0);
        setEmojiVisible(open);
    }

    private void setEmojiVisible(boolean visible) {
        if (emojiPanel != null) emojiPanel.setVisibility(visible ? View.VISIBLE : View.GONE);
    }

    private void insertEmoji(String value) {
        if (composer == null) return;
        Editable text = composer.getText();
        int start = composer.getSelectionStart();
        int end = composer.getSelectionEnd();
        if (start < 0 || end < 0) {
            text.append(value);
            composer.setSelection(text.length());
        } else {
            text.replace(Math.min(start, end), Math.max(start, end), value);
            composer.setSelection(Math.min(start, end) + value.length());
        }
    }

    void previewImage(String label,ImageView image) {
        LinearLayout content=dialogContent(label);
        content.addView(image,new LinearLayout.LayoutParams(-1, Math.min(dp(325),getResources().getDisplayMetrics().heightPixels/2)));
        Dialog preview=dialog(content);content.addView(button("关闭",false,preview::dismiss));
        preview.show();sizeDialog(preview);
    }

    private static String messageTag(long turn, boolean mine) { return turn + (mine ? ":user" : ":assistant"); }

    private void bubble(LinearLayout messages, Quote message, Quote source, boolean delivered) {
        LinearLayout stack = column();
        stack.setTag(messageTag(message.turn, message.mine));
        stack.setGravity(message.mine ? Gravity.END : Gravity.START);
        TextView body = label(message.text, 16, fg);
        body.setPadding(dp(12), dp(9), dp(12), dp(9));
        body.setMaxWidth((int) (getResources().getDisplayMetrics().widthPixels * .80f));
        body.setBackground(shape(message.mine ? outgoing : panel, 18));
        body.setTextIsSelectable(true);
        body.setOnLongClickListener(v -> {
            messageActions(body, message, delivered);
            return true;
        });
        PhoneMedia.Item image = message.mine ? history.media(person.id, message.turn) : null;
        SharedPreferences local=WhaleCompanion.data(this,scope());
        String sticker=message.mine && image!=null ? PhoneMedia.stickerId(image) :
            message.mine?"":local.getString("sticker:"+message.turn,"");
        if(!message.mine && local.getBoolean("voice:"+message.turn,false)){
            Button voice=button("▷  语音",false,()->speak(message.text));
            voice.setContentDescription("朗读小鲸鱼的回复");
            voice.setOnLongClickListener(v->{messageActions(voice,message,delivered);return true;});
            stack.addView(voice);
            Button show=button("转文字",false,()->{});
            body.setVisibility(View.GONE);
            show.setOnClickListener(v->{boolean open=body.getVisibility()==View.GONE;body.setVisibility(open?View.VISIBLE:View.GONE);show.setText(open?"收起文字":"转文字");});
            stack.addView(show);
        }
        if (!message.text.isEmpty() || image == null) stack.addView(body,new LinearLayout.LayoutParams(-2,-2));
        if (image != null || !sticker.isEmpty()) {
            ImageView preview=sticker.isEmpty()?PhoneMedia.preview(this,image):PhoneMedia.stickerView(this,sticker,false);
            preview.setBackground(shape(message.mine?outgoing:panel,12));
            preview.setOnClickListener(v->previewImage(preview.getContentDescription().toString(),sticker.isEmpty()?PhoneMedia.preview(this,image):PhoneMedia.stickerView(this,sticker,true)));
            preview.setOnLongClickListener(v->{messageActions(preview,message,delivered);return true;});
            stack.addView(preview,new LinearLayout.LayoutParams(dp(172),dp(138)));
        }
        if (source != null) {
            LinearLayout.LayoutParams ref = new LinearLayout.LayoutParams(-2, -2);
            ref.topMargin = dp(4);
            stack.addView(quoteCard(source, false), ref);
        }
        LinearLayout.LayoutParams position = new LinearLayout.LayoutParams(-1, -2);
        position.bottomMargin = dp(10);
        messages.addView(stack, position);
    }

    private View quoteCard(Quote quote, boolean editable) {
        LinearLayout card = new LinearLayout(this);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(10), dp(3), dp(5), dp(3));
        card.setBackground(shape(dark ? 0xff263943 : 0xffdce8ec, 11));
        PhoneMedia.Item image = quote.mine ? history.media(person.id, quote.turn) : null;
        if (image != null) {
            ImageView thumbnail = PhoneMedia.preview(this, image, true);
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(dp(42), dp(38));
            size.rightMargin = dp(5);
            card.addView(thumbnail, size);
        }
        String quotedText = quote.text.isEmpty() && image != null ? image.label : quote.text;
        TextView excerpt = label((quote.mine ? person.name : "小鲸鱼") + "：" + quotedText, 13, fg);
        excerpt.setMaxLines(2);
        excerpt.setMaxWidth(dp(editable ? 245 : 192));
        excerpt.setEllipsize(TextUtils.TruncateAt.END);
        card.addView(excerpt, new LinearLayout.LayoutParams(-2, -2));
        if (editable) {
            TextView cancel = label("×", 22, muted);
            cancel.setGravity(Gravity.CENTER);
            cancel.setFocusable(true);
            cancel.setContentDescription("取消引用");
            cancel.setBackground(ripple(null, 16));
            cancel.setOnClickListener(v -> {
                draft().quote = null;
                updateQuote();
            });
            card.addView(cancel, new LinearLayout.LayoutParams(dp(44), dp(40)));
        }
        return card;
    }

    private void updateQuote() {
        Quote quote = draft().quote;
        if (quoteSlot == null) return;
        quoteSlot.removeAllViews();
        quoteSlot.setVisibility(quote == null ? View.GONE : View.VISIBLE);
        if (quote != null) quoteSlot.addView(quoteCard(quote, true), new LinearLayout.LayoutParams(-2, -2));
    }

    private void messageActions(View anchor, Quote message, boolean delivered) {
        ArrayList<String> labels = new ArrayList<>();
        ArrayList<Runnable> actions = new ArrayList<>();
        if (delivered && history.pending(person.id) == 0) {
            labels.add("引用");
            actions.add(() -> {
                draft().quote = message;
                if (viewed != person.window) chat(person.window);
                else updateQuote();
                if (composer != null) {
                    setEmojiVisible(false);
                    composer.requestFocus();
                    composer.post(() -> {
                        if (composer != null) keyboard().showSoftInput(composer, InputMethodManager.SHOW_IMPLICIT);
                    });
                }
            });
        }
        labels.add("复制");
        actions.add(() -> {
            ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            clipboard.setPrimaryClip(ClipData.newPlainText("消息", message.text));
        });
        labels.add("朗读");
        actions.add(() -> speak(message.text));
        if (speech != null && speech.isSpeaking()) {
            labels.add("停止朗读");
            actions.add(() -> speech.stop());
        }
        openPopup(anchor, labels.toArray(new String[0]), actions.toArray(new Runnable[0]));
    }

    private InputMethodManager keyboard() {
        return (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
    }

    private void speak(String value) {
        pendingSpeech = MessagePresentation.spoken(value);
        if (speech != null) {
            if (speechReady) speakPending();
            return;
        }
        speech = new TextToSpeech(this, result -> runOnUiThread(() -> {
            if (isFinishing() || isDestroyed() || speech == null) return;
            if (result != TextToSpeech.SUCCESS) {
                discardSpeech();
                toast("手机朗读引擎暂不可用。");
                return;
            }
            if (speech.setLanguage(Locale.SIMPLIFIED_CHINESE) < 0) {
                discardSpeech();
                toast("请在手机的文字转语音设置中启用中文语音。");
                return;
            }
            speechReady = true;
            speakPending();
        }));
    }

    private void discardSpeech() {
        pendingSpeech = null;
        speechReady = false;
        if (speech != null) {
            speech.stop();
            speech.shutdown();
            speech = null;
        }
    }

    private void speakPending() {
        String value = pendingSpeech;
        pendingSpeech = null;
        if (value == null || value.trim().isEmpty()) return;
        int limit = TextToSpeech.getMaxSpeechInputLength();
        for (int start = 0; start < value.length();) {
            int end = Math.min(start + limit, value.length());
            if (end < value.length() && Character.isHighSurrogate(value.charAt(end - 1))) end--;
            int queue = start == 0 ? TextToSpeech.QUEUE_FLUSH : TextToSpeech.QUEUE_ADD;
            if (speech.speak(value.substring(start, end), queue, null, "phone-read-" + start) == TextToSpeech.ERROR) {
                toast("这条消息暂时无法朗读。");
                return;
            }
            start = end;
        }
    }

    private static String error(Exception e) {
        if (e instanceof IllegalArgumentException || e instanceof java.io.IOException) {
            String detail = e.getMessage();
            if (detail != null && !detail.isEmpty()) return detail;
        }
        return "操作失败，请检查大脑配置后重试。";
    }

    private void toast(String message) {
        WhaleDialog.notice(this, message);
    }

    private void sendDraft() {
        if (busy || composer == null) return;
        String question = composer.getText().toString();
        Draft draft = draft();
        if (loadingImageProfile == person.id) { toast("图片正在准备，请稍等。"); return; }
        if (question.trim().isEmpty() && draft.media == null) return;
        Quote quote = draft.quote;
        try {
            long turn = history.ask(person, question, quote == null ? 0 : quote.turn, quote != null && quote.mine, draft.media);
            draft.quote = null;
            draft.media = null;
            draftImageFile(person.id).delete();
            composer.setText("");
            keyboard().hideSoftInputFromWindow(composer.getWindowToken(), 0);
            send(turn);
        } catch (RuntimeException e) {
            toast(error(e));
        }
    }

    private void send(long turn) {
        if (busy) return;
        final long who = person.id;
        busy = true;
        timelineThrough = 0;
        timelineLimit = 100;
        notice = "";
        chat(person.window);
        worker.execute(() -> {
            String failure = "";
            try { history.reply(who, turn); }
            catch (Exception e) { failure = error(e); }
            final String result = failure;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                busy = false;
                if (person.id != who) return;
                notice = result;
                boolean current = page == Page.CHAT && viewed == person.window;
                person = history.profile(who);
                if (current) chat(person.window);
                else if (page == Page.SETTINGS) settings();
            });
        });
    }

    private void navigateBack() {
        if (emojiPanel != null && emojiPanel.getVisibility() == View.VISIBLE) {
            setEmojiVisible(false);
            return;
        }
        if (page == Page.SETTINGS && !person.sealed.isEmpty()) chat(person.window);
        else if (page == Page.SETTINGS) profiles();
        else if (page == Page.CHAT && viewed != person.window) chat(person.window);
        else if (page == Page.CHAT) profiles();
        else finish();
    }

    @Override public void onBackPressed() { navigateBack(); }



    @Override protected void onStop() {
        pendingSpeech = null;
        if (speech != null) speech.stop();
        super.onStop();
    }

    @Override protected void onDestroy() {
        if (popup != null) popup.dismiss();
        discardSpeech();
        archive.close();
        worker.execute(history::close);
        worker.shutdown();
        super.onDestroy();
    }
}
