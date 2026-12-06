package com.vpntime.app;

import android.Manifest;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.vpntime.app.data.Session;
import com.vpntime.app.data.SessionStore;
import com.vpntime.app.data.Stats;
import com.vpntime.app.monitor.MonitorController;
import com.vpntime.app.ui.BarChartView;
import com.vpntime.app.ui.StatCard;
import com.vpntime.app.ui.UiKit;
import com.vpntime.app.util.Formats;
import com.vpntime.app.util.Prefs;
import com.vpntime.app.util.VpnStatus;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {

    private static final int REQ_NOTIFICATION = 100;
    private static final int MAX_ROWS = 40;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();

    private SessionStore store;
    private Stats stats;
    private Session openSession;
    private List<Session> recent = new ArrayList<>();
    private long statsAt;
    private long lastRefreshAt;
    private int generation;
    private boolean vpnActive;
    private boolean pulsing;
    private boolean addDialogShowing;
    private boolean onboardingShowing;

    private View statusDot;
    private TextView statusText;
    private TextView statusBadge;
    private TextView liveTimer;
    private TextView liveCaption;
    private TextView miniToday;
    private TextView miniSession;
    private TextView historySummary;
    private TextView chartTotal;
    private LinearLayout statsContainer;
    private LinearLayout historyContainer;
    private BarChartView barChart;
    private StatCard cardToday;
    private StatCard cardWeek;
    private StatCard cardMonth;
    private StatCard cardTotal;
    private ObjectAnimator pulse;

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (isFinishing() || isDestroyed()) return;
            long now = System.currentTimeMillis();
            boolean monitoring = Prefs.isMonitoringEnabled(MainActivity.this);
            boolean active = VpnStatus.isVpnActive(MainActivity.this);
            boolean changed = active != vpnActive;
            vpnActive = active;

            if (monitoring && (changed || (active && openSession == null
                    && now - lastRefreshAt > 3000L))) {
                refreshAll();
            } else if (monitoring && now - lastRefreshAt > 15_000L) {
                refreshAll();
            }
            updateLive(now);
            ui.postDelayed(this, 1000L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        getWindow().setStatusBarColor(getColor(R.color.bg));
        getWindow().setNavigationBarColor(getColor(R.color.bg));

        store = SessionStore.get(this);
        bindViews();
        buildStats();

        findViewById(R.id.btn_add).setOnClickListener(v -> showAddDialog(null));
        findViewById(R.id.btn_check).setOnClickListener(v -> manualCheck());
        findViewById(R.id.btn_settings).setOnClickListener(v -> showSettings());
        findViewById(R.id.btn_export).setOnClickListener(v -> exportCsv());

        if (Prefs.isMonitoringEnabled(this)) {
            MonitorController.start(this);
        } else {
            // If monitoring was paused while a session was open, close it so it can't run forever.
            io.execute(() -> {
                try {
                    store.closeOpen(System.currentTimeMillis());
                } catch (Exception ignored) {
                }
                ui.post(this::refreshAll);
            });
        }
        if (!Prefs.isFirstRun(this)) {
            requestNotificationPermission();
        }

        boolean launchedForAdd = getIntent() != null
                && getIntent().getBooleanExtra(MonitorController.EXTRA_OPEN_ADD, false);
        handleIntent();
        refreshAll();
        ui.post(ticker);

        if (Prefs.isFirstRun(this) && !launchedForAdd) {
            ui.postDelayed(this::showOnboarding, 700L);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (Prefs.isMonitoringEnabled(this)) {
            MonitorController.ensureRunning(this);
        }
        refreshAll();
        ui.removeCallbacks(ticker);
        ui.post(ticker);
    }

    @Override
    protected void onPause() {
        ui.removeCallbacks(ticker);
        stopPulse();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        if (pulse != null) pulse.cancel();
        io.shutdownNow();
        super.onDestroy();
    }

    private void bindViews() {
        statusDot = findViewById(R.id.status_dot);
        statusText = (TextView) findViewById(R.id.status_text);
        statusBadge = (TextView) findViewById(R.id.status_badge);
        liveTimer = (TextView) findViewById(R.id.live_timer);
        liveCaption = (TextView) findViewById(R.id.live_caption);
        miniToday = (TextView) findViewById(R.id.mini_today);
        miniSession = (TextView) findViewById(R.id.mini_session);
        historySummary = (TextView) findViewById(R.id.history_summary);
        chartTotal = (TextView) findViewById(R.id.chart_total);
        statsContainer = (LinearLayout) findViewById(R.id.stats_container);
        historyContainer = (LinearLayout) findViewById(R.id.history_container);
        barChart = (BarChartView) findViewById(R.id.bar_chart);
    }

    private void buildStats() {
        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        cardToday = new StatCard(this, "今日", getColor(R.color.accent));
        cardWeek = new StatCard(this, "本周", getColor(R.color.accent_teal));
        LinearLayout.LayoutParams p1 = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        p1.setMargins(0, 0, UiKit.dp(this, 5), 0);
        row1.addView(cardToday, p1);
        LinearLayout.LayoutParams p2 = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        p2.setMargins(UiKit.dp(this, 5), 0, 0, 0);
        row1.addView(cardWeek, p2);
        statsContainer.addView(row1);

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams row2Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        row2Lp.topMargin = UiKit.dp(this, 10);
        row2.setLayoutParams(row2Lp);

        cardMonth = new StatCard(this, "本月", getColor(R.color.accent_blue));
        cardTotal = new StatCard(this, "累计", getColor(R.color.accent_amber));
        LinearLayout.LayoutParams p3 = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        p3.setMargins(0, 0, UiKit.dp(this, 5), 0);
        row2.addView(cardMonth, p3);
        LinearLayout.LayoutParams p4 = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        p4.setMargins(UiKit.dp(this, 5), 0, 0, 0);
        row2.addView(cardTotal, p4);
        statsContainer.addView(row2);
    }

    private void refreshAll() {
        final int gen = ++generation;
        io.execute(() -> {
            try {
                List<Session> all = store.getAll();
                Session open = store.getOpen();
                long now = System.currentTimeMillis();
                Stats snapshot = Stats.compute(all, now);
                ArrayList<Session> sorted = new ArrayList<>(all);
                Collections.sort(sorted, new Comparator<Session>() {
                    @Override
                    public int compare(Session a, Session b) {
                        return Long.compare(b.startMs, a.startMs);
                    }
                });
                if (sorted.size() > 60) {
                    sorted = new ArrayList<>(sorted.subList(0, 60));
                }
                final ArrayList<Session> recents = sorted;
                final boolean active = VpnStatus.isVpnActive(MainActivity.this);
                ui.post(() -> {
                    if (gen != generation || isFinishing() || isDestroyed()) return;
                    stats = snapshot;
                    openSession = open;
                    vpnActive = active;
                    statsAt = now;
                    lastRefreshAt = System.currentTimeMillis();
                    recent = recents;
                    renderStats();
                    renderHistory();
                    updateLive(System.currentTimeMillis());
                });
            } catch (Exception e) {
                ui.post(() -> {
                    if (!isFinishing()) toast("读取记录失败：" + e.getMessage());
                });
            }
        });
    }

    private void renderStats() {
        if (stats == null) return;
        cardToday.setValues(Formats.compactShort(stats.todayMs), stats.todayCount + " 次记录");
        cardWeek.setValues(Formats.compactShort(stats.weekMs), stats.weekCount + " 次记录");
        cardMonth.setValues(Formats.compactShort(stats.monthMs), stats.monthCount + " 次记录");
        cardTotal.setValues(Formats.compactShort(stats.totalMs), stats.totalCount + " 次记录");
        barChart.setData(stats.days, stats.labels);
        long sum = 0;
        for (long d : stats.days) sum += d;
        chartTotal.setText("共 " + Formats.compact(sum));
        if (stats.totalCount == 0) {
            historySummary.setText("暂无记录");
        } else {
            historySummary.setText("共 " + stats.totalCount + " 次记录 · 累计 "
                    + Formats.compact(stats.totalMs));
        }
    }

    private void renderHistory() {
        historyContainer.removeAllViews();
        long now = System.currentTimeMillis();

        if (recent.isEmpty()) {
            LinearLayout empty = new LinearLayout(this);
            empty.setOrientation(LinearLayout.VERTICAL);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(UiKit.dp(this, 24), UiKit.dp(this, 28),
                    UiKit.dp(this, 24), UiKit.dp(this, 28));
            empty.setBackground(UiKit.box(this, getColor(R.color.surface), 20,
                    getColor(R.color.stroke)));

            TextView title = UiKit.text(this, "还没有会话记录", 14,
                    getColor(R.color.text_soft), true);
            TextView sub = UiKit.text(this, "连接 VPN 或点击上方“手动补录”开始", 11,
                    getColor(R.color.text_muted), false);
            sub.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            subLp.topMargin = UiKit.dp(this, 7);
            empty.addView(title);
            empty.addView(sub, subLp);
            historyContainer.addView(empty);
            return;
        }

        String lastHeader = null;
        int shown = 0;
        for (Session s : recent) {
            String rel = Formats.relativeDay(s.startMs, now);
            String header = ("今天".equals(rel) || "昨天".equals(rel))
                    ? rel + " · " + Formats.dateCN(s.startMs) : Formats.dateCN(s.startMs);
            if (!header.equals(lastHeader)) {
                TextView h = UiKit.text(this, header, 11, getColor(R.color.text_muted), false);
                LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                hLp.topMargin = lastHeader == null ? UiKit.dp(this, 2) : UiKit.dp(this, 16);
                hLp.bottomMargin = UiKit.dp(this, 8);
                historyContainer.addView(h, hLp);
                lastHeader = header;
            }
            historyContainer.addView(makeHistoryRow(s, now));
            if (++shown >= MAX_ROWS) break;
        }

        if (stats != null && stats.totalCount > shown) {
            TextView footer = UiKit.text(this, "仅显示最近 " + shown + " 条，导出可查看全部",
                    10, getColor(R.color.text_dim), false);
            footer.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            flp.topMargin = UiKit.dp(this, 8);
            historyContainer.addView(footer, flp);
        }
    }

    private View makeHistoryRow(Session s, long now) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(UiKit.dp(this, 15), UiKit.dp(this, 13),
                UiKit.dp(this, 15), UiKit.dp(this, 13));
        row.setBackgroundResource(R.drawable.bg_card_ripple);
        row.setClickable(true);
        row.setFocusable(true);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.bottomMargin = UiKit.dp(this, 8);
        row.setLayoutParams(rowLp);

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);

        LinearLayout meta = new LinearLayout(this);
        meta.setOrientation(LinearLayout.HORIZONTAL);
        meta.setGravity(Gravity.CENTER_VERTICAL);

        TextView badge = new TextView(this);
        badge.setText(s.isManual() ? "手动" : "自动");
        badge.setTextSize(9.5f);
        badge.setTextColor(s.isManual() ? getColor(R.color.accent_blue) : getColor(R.color.accent));
        badge.setBackgroundResource(s.isManual()
                ? R.drawable.bg_badge_manual : R.drawable.bg_badge_auto);
        badge.setPadding(UiKit.dp(this, 6), UiKit.dp(this, 2),
                UiKit.dp(this, 6), UiKit.dp(this, 2));
        badge.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        meta.addView(badge);

        String range = Formats.clock(s.startMs) + " – "
                + (s.isOpen() ? "现在" : Formats.clock(s.endMs));
        TextView time = UiKit.text(this, range, 12, getColor(R.color.text_soft), false);
        LinearLayout.LayoutParams timeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        timeLp.setMargins(UiKit.dp(this, 8), 0, 0, 0);
        meta.addView(time, timeLp);

        left.addView(meta);

        if (!TextUtils.isEmpty(s.note)) {
            TextView note = UiKit.text(this, s.note, 11, getColor(R.color.text_muted), false);
            note.setMaxLines(1);
            note.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams noteLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            noteLp.topMargin = UiKit.dp(this, 4);
            left.addView(note, noteLp);
        }

        TextView duration = UiKit.text(this, Formats.compact(s.duration(now)),
                13, s.isOpen() ? getColor(R.color.accent) : getColor(R.color.text), true);
        duration.setGravity(Gravity.END);
        LinearLayout.LayoutParams durLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        durLp.setMargins(UiKit.dp(this, 10), 0, 0, 0);

        LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        row.addView(left, leftLp);
        row.addView(duration, durLp);

        row.setOnClickListener(v -> showSessionDetail(s));
        row.setOnLongClickListener(v -> {
            confirmDelete(s);
            return true;
        });
        return row;
    }

    private void updateLive(long now) {
        boolean monitoring = Prefs.isMonitoringEnabled(this);

        if (!monitoring) {
            statusDot.setBackgroundResource(R.drawable.dot_gray);
            statusText.setText("监控已暂停");
            statusText.setTextColor(getColor(R.color.text_muted));
            setStatusBadge("已暂停", getColor(R.color.accent_blue), R.drawable.bg_badge_manual);
            liveTimer.setText("00:00:00");
            liveTimer.setTextColor(getColor(R.color.text_muted));
            liveCaption.setText("在设置中重新开启自动记录");
            miniSession.setText("—");
            stopPulse();
        } else if (vpnActive) {
            statusDot.setBackgroundResource(R.drawable.dot_green);
            statusText.setText("VPN 已连接");
            statusText.setTextColor(getColor(R.color.accent));
            setStatusBadge("自动记录", getColor(R.color.accent), R.drawable.bg_badge_auto);
            long elapsed = openSession == null ? 0 : Math.max(0, now - openSession.startMs);
            liveTimer.setText(Formats.hhmmss(elapsed));
            liveTimer.setTextColor(getColor(R.color.text));
            liveCaption.setText(openSession == null
                    ? "已检测到 VPN · 正在建立记录…" : "本次已连接 · 后台记录中");
            miniSession.setText(openSession == null ? "—" : Formats.compact(elapsed));
            startPulse();
        } else {
            statusDot.setBackgroundResource(R.drawable.dot_gray);
            statusText.setText("VPN 未连接");
            statusText.setTextColor(getColor(R.color.text_muted));
            setStatusBadge("自动记录", getColor(R.color.accent), R.drawable.bg_badge_auto);
            liveTimer.setText("00:00:00");
            liveTimer.setTextColor(getColor(R.color.text_soft));
            liveCaption.setText("打开 VPN 后会自动开始计时");
            miniSession.setText("—");
            stopPulse();
        }

        miniToday.setText(Formats.compact(displayToday(now)));
    }

    private void setStatusBadge(String text, int textColor, int backgroundRes) {
        statusBadge.setText(text);
        statusBadge.setTextColor(textColor);
        statusBadge.setBackgroundResource(backgroundRes);
        statusBadge.setPadding(UiKit.dp(this, 8), UiKit.dp(this, 4),
                UiKit.dp(this, 8), UiKit.dp(this, 4));
    }

    private long displayToday(long now) {
        long value = stats == null ? 0 : stats.todayMs;
        if (openSession != null && statsAt > 0) {
            long from = Math.max(Math.max(statsAt, openSession.startMs), Formats.dayStart(now, 0));
            if (now > from) value += now - from;
        }
        return value;
    }

    private void startPulse() {
        if (pulsing) return;
        pulsing = true;
        if (pulse == null) {
            pulse = ObjectAnimator.ofFloat(statusDot, "alpha", 1f, 0.3f);
            pulse.setDuration(900L);
            pulse.setRepeatMode(ValueAnimator.REVERSE);
            pulse.setRepeatCount(ValueAnimator.INFINITE);
        }
        pulse.start();
    }

    private void stopPulse() {
        if (!pulsing) return;
        pulsing = false;
        if (pulse != null) pulse.cancel();
        statusDot.setAlpha(1f);
    }

    private void manualCheck() {
        if (!Prefs.isMonitoringEnabled(this)) {
            toast("自动记录已暂停，请先在设置中开启");
            return;
        }
        MonitorController.checkNow(this);
        toast("正在检测 VPN 状态");
        ui.postDelayed(this::refreshAll, 1200L);
    }

    private void showSessionDetail(Session s) {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(UiKit.dp(this, 20), UiKit.dp(this, 4),
                UiKit.dp(this, 20), UiKit.dp(this, 4));

        long now = System.currentTimeMillis();
        TextView duration = UiKit.text(this, Formats.durationDetail(s.duration(now)),
                30, getColor(R.color.text), false);
        duration.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        content.addView(duration);

        TextView date = UiKit.text(this, Formats.dateFull(s.startMs), 11,
                getColor(R.color.text_muted), false);
        LinearLayout.LayoutParams dateLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dateLp.topMargin = UiKit.dp(this, 3);
        content.addView(date, dateLp);

        content.addView(infoRow("开始", Formats.iso(s.startMs)));
        content.addView(infoRow("结束", s.isOpen() ? "现在（进行中）" : Formats.iso(s.endMs)));
        content.addView(infoRow("来源", s.isManual() ? "手动补录" : "自动检测"));
        if (!TextUtils.isEmpty(s.note)) {
            content.addView(infoRow("备注", s.note));
        }

        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle("会话详情")
                .setView(content)
                .setPositiveButton("关闭", null)
                .setNeutralButton("删除", (d, w) -> confirmDelete(s));
        if (s.isManual()) {
            b.setNegativeButton("编辑", (d, w) -> showAddDialog(s));
        }
        AlertDialog dialog = b.create();
        dialog.setOnShowListener(d -> dialog.getButton(DialogInterface.BUTTON_NEUTRAL)
                .setTextColor(getColor(R.color.danger)));
        dialog.show();
    }

    private LinearLayout infoRow(String label, String value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.TOP);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = UiKit.dp(this, 12);
        row.setLayoutParams(lp);

        TextView l = UiKit.text(this, label, 11, getColor(R.color.text_muted), false);
        l.setWidth(UiKit.dp(this, 46));
        TextView v = UiKit.text(this, value, 13, getColor(R.color.text_soft), false);
        v.setLineSpacing(UiKit.dp(this, 2), 1f);
        row.addView(l);
        row.addView(v, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    private void showAddDialog(Session edit) {
        if (addDialogShowing) return;
        addDialogShowing = true;

        final Calendar start = Calendar.getInstance();
        final Calendar end = Calendar.getInstance();
        if (edit != null) {
            start.setTimeInMillis(edit.startMs);
            end.setTimeInMillis(edit.endMs);
        } else {
            end.setTimeInMillis(System.currentTimeMillis());
            end.set(Calendar.SECOND, 0);
            end.set(Calendar.MILLISECOND, 0);
            start.setTimeInMillis(end.getTimeInMillis() - 60L * 60 * 1000);
        }

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(UiKit.dp(this, 20), UiKit.dp(this, 4),
                UiKit.dp(this, 20), UiKit.dp(this, 4));

        TextView intro = UiKit.text(this, edit == null
                        ? "补录一段已经发生的 VPN 连接。自动记录与补录重叠时，统计会自动去重。"
                        : "修改这条手动补录的时间或备注。",
                11, getColor(R.color.text_muted), false);
        intro.setLineSpacing(UiKit.dp(this, 3), 1f);
        content.addView(intro);

        final TextView[] startLabels = new TextView[2];
        final TextView[] endLabels = new TextView[2];

        content.addView(pickerRow("开始", start, startLabels, () -> refreshPickerLabels(start, startLabels)));
        content.addView(pickerRow("结束", end, endLabels, () -> refreshPickerLabels(end, endLabels)));

        LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams chipsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chipsLp.topMargin = UiKit.dp(this, 16);
        chips.setLayoutParams(chipsLp);

        String[] chipLabels = {"30 分钟", "1 小时", "2 小时"};
        long[] chipMinutes = {30, 60, 120};
        for (int i = 0; i < chipLabels.length; i++) {
            final long minutes = chipMinutes[i];
            TextView chip = UiKit.text(this, chipLabels[i], 11,
                    getColor(R.color.text_soft), true);
            chip.setGravity(Gravity.CENTER);
            chip.setBackgroundResource(R.drawable.bg_chip);
            chip.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 7),
                    UiKit.dp(this, 12), UiKit.dp(this, 7));
            chip.setClickable(true);
            chip.setFocusable(true);
            chip.setOnClickListener(v -> {
                if (edit == null) {
                    end.setTimeInMillis(System.currentTimeMillis());
                    start.setTimeInMillis(end.getTimeInMillis() - minutes * 60_000L);
                    refreshPickerLabels(start, startLabels);
                    refreshPickerLabels(end, endLabels);
                } else {
                    end.setTimeInMillis(start.getTimeInMillis() + minutes * 60_000L);
                    refreshPickerLabels(end, endLabels);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.setMargins(UiKit.dp(this, 8), 0, 0, 0);
            chips.addView(chip, lp);
        }
        content.addView(chips);

        EditText note = new EditText(this);
        note.setHint("备注（可选，例如：机场节点、出差）");
        note.setTextColor(getColor(R.color.text));
        note.setHintTextColor(getColor(R.color.text_dim));
        note.setTextSize(13);
        note.setBackgroundResource(R.drawable.bg_input);
        note.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 10),
                UiKit.dp(this, 12), UiKit.dp(this, 10));
        note.setGravity(Gravity.TOP);
        note.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        note.setMinLines(2);
        note.setMaxLines(4);
        if (edit != null) note.setText(edit.note);
        LinearLayout.LayoutParams noteLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        noteLp.topMargin = UiKit.dp(this, 16);
        content.addView(note, noteLp);

        TextView footer = UiKit.text(this, "结束时间必须晚于开始时间，单条最长 7 天。", 10,
                getColor(R.color.text_dim), false);
        LinearLayout.LayoutParams footerLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        footerLp.topMargin = UiKit.dp(this, 10);
        content.addView(footer, footerLp);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(edit == null ? "手动补录" : "编辑记录")
                .setView(scroll)
                .setPositiveButton("保存", null)
                .setNegativeButton("取消", null)
                .create();
        dialog.setOnDismissListener(d -> {
            addDialogShowing = false;
        });
        dialog.setOnShowListener(d -> dialog.getButton(DialogInterface.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    long sMs = start.getTimeInMillis();
                    long eMs = end.getTimeInMillis();
                    if (eMs <= sMs) {
                        toast("结束时间必须晚于开始时间");
                        return;
                    }
                    if (eMs - sMs > 7L * 24 * 60 * 60 * 1000) {
                        toast("单条记录不能超过 7 天");
                        return;
                    }
                    if (eMs > System.currentTimeMillis() + 60_000L) {
                        toast("结束时间不能晚于现在");
                        return;
                    }
                    String noteText = note.getText().toString().trim();
                    io.execute(() -> {
                        try {
                            if (edit == null) {
                                store.addManual(sMs, eMs, noteText);
                            } else {
                                store.updateManual(edit.id, sMs, eMs, noteText);
                            }
                            ui.post(() -> {
                                if (isFinishing()) return;
                                dialog.dismiss();
                                toast(edit == null ? "已补录 " + Formats.durationDetail(eMs - sMs)
                                        : "记录已更新");
                                refreshAll();
                            });
                        } catch (Exception ex) {
                            ui.post(() -> toast("保存失败：" + ex.getMessage()));
                        }
                    });
                }));
        dialog.show();
    }

    /** Builds a date + time row. The labels array is filled with [dateView, timeView]. */
    private LinearLayout pickerRow(String label, Calendar cal, TextView[] labels, Runnable onChange) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = UiKit.dp(this, 14);
        row.setLayoutParams(lp);

        TextView l = UiKit.text(this, label, 12, getColor(R.color.text_muted), false);
        l.setWidth(UiKit.dp(this, 42));
        row.addView(l);

        TextView date = pickerButton();
        TextView time = pickerButton();
        labels[0] = date;
        labels[1] = time;

        date.setOnClickListener(v -> new DatePickerDialog(this,
                (view, year, month, day) -> {
                    cal.set(Calendar.YEAR, year);
                    cal.set(Calendar.MONTH, month);
                    cal.set(Calendar.DAY_OF_MONTH, day);
                    onChange.run();
                }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH),
                cal.get(Calendar.DAY_OF_MONTH)).show());

        time.setOnClickListener(v -> new TimePickerDialog(this,
                (view, hour, minute) -> {
                    cal.set(Calendar.HOUR_OF_DAY, hour);
                    cal.set(Calendar.MINUTE, minute);
                    cal.set(Calendar.SECOND, 0);
                    onChange.run();
                }, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), true).show());

        LinearLayout.LayoutParams dateLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        dateLp.setMargins(UiKit.dp(this, 4), 0, UiKit.dp(this, 6), 0);
        row.addView(date, dateLp);

        LinearLayout.LayoutParams timeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        row.addView(time, timeLp);

        refreshPickerLabels(cal, labels);
        return row;
    }

    private TextView pickerButton() {
        TextView t = new TextView(this);
        t.setTextSize(13);
        t.setTextColor(getColor(R.color.text));
        t.setGravity(Gravity.CENTER);
        t.setBackgroundResource(R.drawable.bg_input);
        t.setPadding(UiKit.dp(this, 10), UiKit.dp(this, 8),
                UiKit.dp(this, 10), UiKit.dp(this, 8));
        t.setClickable(true);
        t.setFocusable(true);
        return t;
    }

    private void refreshPickerLabels(Calendar cal, TextView[] labels) {
        labels[0].setText(Formats.dateCN(cal.getTimeInMillis()));
        labels[1].setText(new SimpleDateFormat("HH:mm", Locale.getDefault())
                .format(cal.getTime()));
    }

    private void showSettings() {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(UiKit.dp(this, 20), UiKit.dp(this, 4),
                UiKit.dp(this, 20), UiKit.dp(this, 4));

        Switch sw = new Switch(this);
        sw.setText("自动记录 VPN 时长");
        sw.setTextColor(getColor(R.color.text));
        sw.setTextSize(14);
        sw.setChecked(Prefs.isMonitoringEnabled(this));
        sw.setPadding(0, UiKit.dp(this, 6), 0, UiKit.dp(this, 2));
        sw.setOnCheckedChangeListener((buttonView, checked) -> {
            Prefs.setMonitoringEnabled(this, checked);
            if (checked) {
                MonitorController.start(this);
                toast("自动记录已开启");
            } else {
                MonitorController.stop(this);
                // Also close directly: the service may not be running (e.g. killed by the ROM).
                io.execute(() -> {
                    try {
                        store.closeOpen(System.currentTimeMillis());
                    } catch (Exception ignored) {
                    }
                    ui.postDelayed(this::refreshAll, 300L);
                });
                toast("已暂停，当前会话已结束");
            }
            if (checked) {
                ui.postDelayed(this::refreshAll, 500L);
            }
            updateLive(System.currentTimeMillis());
        });
        content.addView(sw);

        TextView desc = UiKit.text(this, "VPN 打开时自动计时，关闭时结束。需要保持后台运行。",
                11, getColor(R.color.text_muted), false);
        desc.setLineSpacing(UiKit.dp(this, 2), 1f);
        content.addView(desc);

        addDivider(content);

        boolean notifGranted = Build.VERSION.SDK_INT < 33
                || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED;
        content.addView(settingsRow("通知权限",
                notifGranted ? "已允许，后台记录状态可见" : "未允许，可能看不到记录状态",
                () -> {
                    if (!notifGranted) {
                        requestNotificationPermission();
                    } else {
                        openNotificationSettings();
                    }
                }, false));

        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        boolean ignoring = pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
        content.addView(settingsRow("电池优化",
                ignoring ? "已加入白名单，后台更稳定" : "未设置，部分手机会清理后台",
                this::requestBatteryOptimization, false));

        content.addView(settingsRow("导出记录",
                "把全部记录分享为 CSV 文本", this::exportCsv, false));

        content.addView(settingsRow("清空全部记录",
                "删除后不可恢复", this::confirmClearAll, true));

        TextView about = UiKit.text(this,
                "VPN 时光 v1.0\n"
                        + "只检测系统 VPN 通道，不读取 VPN 内容；应用不申请联网权限，所有数据仅保存在本机。\n\n"
                        + "注意：如果 VPN 使用“分应用代理”并排除了本应用，系统可能不会把 VPN 网络暴露给本应用，此时自动检测会失效，可用手动补录。",
                10, getColor(R.color.text_dim), false);
        about.setLineSpacing(UiKit.dp(this, 2), 1f);
        LinearLayout.LayoutParams aboutLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        aboutLp.topMargin = UiKit.dp(this, 16);
        content.addView(about, aboutLp);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("设置")
                .setView(scroll)
                .setPositiveButton("完成", null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(DialogInterface.BUTTON_POSITIVE)
                .setTextColor(getColor(R.color.accent)));
        dialog.show();
    }

    private View settingsRow(String title, String subtitle, Runnable action, boolean danger) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, UiKit.dp(this, 13), 0, UiKit.dp(this, 13));
        row.setClickable(true);
        row.setFocusable(true);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = UiKit.text(this, title, 14,
                danger ? getColor(R.color.danger) : getColor(R.color.text), true);
        TextView s = UiKit.text(this, subtitle, 10,
                getColor(R.color.text_muted), false);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = UiKit.dp(this, 3);
        texts.addView(t);
        texts.addView(s, sLp);
        row.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView arrow = UiKit.text(this, "›", 20, getColor(R.color.text_dim), false);
        row.addView(arrow);

        row.setOnClickListener(v -> action.run());
        return row;
    }

    private void addDivider(LinearLayout parent) {
        View v = new View(this);
        v.setBackgroundColor(getColor(R.color.stroke));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 1));
        lp.topMargin = UiKit.dp(this, 8);
        lp.bottomMargin = UiKit.dp(this, 2);
        parent.addView(v, lp);
    }

    private void confirmDelete(Session s) {
        new AlertDialog.Builder(this)
                .setTitle("删除这条记录？")
                .setMessage(s.isOpen()
                        ? "这是当前正在记录的会话。删除后，监控服务会在下一次检测时重新开始一条记录。"
                        : Formats.dateCN(s.startMs) + " · " + Formats.clock(s.startMs) + " – "
                        + Formats.clock(s.endMs) + "\n" + Formats.durationDetail(s.duration(System.currentTimeMillis())))
                .setPositiveButton("删除", (d, w) -> io.execute(() -> {
                    try {
                        store.delete(s.id);
                        ui.post(() -> {
                            toast("记录已删除");
                            refreshAll();
                        });
                    } catch (Exception e) {
                        ui.post(() -> toast("删除失败：" + e.getMessage()));
                    }
                }))
                .setNegativeButton("取消", null)
                .show();
    }

    private void confirmClearAll() {
        new AlertDialog.Builder(this)
                .setTitle("清空全部记录？")
                .setMessage("所有自动和手动记录都会被删除，且无法恢复。")
                .setPositiveButton("清空", (d, w) -> io.execute(() -> {
                    try {
                        store.deleteAll();
                        ui.post(() -> {
                            toast("已清空全部记录");
                            refreshAll();
                        });
                    } catch (Exception e) {
                        ui.post(() -> toast("清空失败：" + e.getMessage()));
                    }
                }))
                .setNegativeButton("取消", null)
                .show();
    }

    private void exportCsv() {
        io.execute(() -> {
            String csv;
            try {
                csv = store.exportCsv();
            } catch (Exception e) {
                ui.post(() -> toast("导出失败：" + e.getMessage()));
                return;
            }
            ui.post(() -> {
                if (isFinishing()) return;
                if (TextUtils.isEmpty(csv)) {
                    toast("还没有可导出的记录");
                    return;
                }
                Intent send = new Intent(Intent.ACTION_SEND);
                send.setType("text/plain");
                send.putExtra(Intent.EXTRA_SUBJECT, "VPN 时光记录导出");
                send.putExtra(Intent.EXTRA_TEXT, csv);
                try {
                    startActivity(Intent.createChooser(send, "导出记录"));
                } catch (Exception e) {
                    toast("没有可用的分享应用");
                }
            });
        });
    }

    private void showOnboarding() {
        if (onboardingShowing || isFinishing()) return;
        onboardingShowing = true;
        Prefs.setFirstRunDone(this);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(UiKit.dp(this, 20), UiKit.dp(this, 4),
                UiKit.dp(this, 20), UiKit.dp(this, 4));

        TextView title = UiKit.text(this, "让记录自动发生", 20,
                getColor(R.color.text), true);
        content.addView(title);

        TextView body = UiKit.text(this,
                "VPN 时光通过系统网络状态自动识别 VPN 开关，不需要手动计时。\n\n"
                        + "• 允许通知：随时看到正在记录的状态\n"
                        + "• 忽略电池优化：减少后台被系统清理\n\n"
                        + "数据只保存在本机，不上传、不联网。",
                13, getColor(R.color.text_soft), false);
        body.setLineSpacing(UiKit.dp(this, 4), 1f);
        LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bodyLp.topMargin = UiKit.dp(this, 12);
        content.addView(body, bodyLp);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(content)
                .setPositiveButton("去设置", (d, w) -> {
                    requestNotificationPermission();
                    requestBatteryOptimization();
                })
                .setNegativeButton("稍后", null)
                .create();
        dialog.setOnDismissListener(d -> onboardingShowing = false);
        dialog.show();
    }

    private void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFICATION);
        }
    }

    private void openNotificationSettings() {
        try {
            Intent i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
            i.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
            startActivity(i);
        } catch (Exception e) {
            try {
                Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName()));
                startActivity(i);
            } catch (Exception ignored) {
            }
        }
    }

    private void requestBatteryOptimization() {
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm != null && pm.isIgnoringBatteryOptimizations(getPackageName())) {
            toast("已在电池优化白名单中");
            return;
        }
        try {
            Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Exception ignored) {
                toast("无法打开电池优化设置，请手动在系统设置中允许");
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_NOTIFICATION) {
            boolean granted = grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            toast(granted ? "通知已开启" : "通知未开启，仍可在系统设置中开启");
            if (granted && Prefs.isMonitoringEnabled(this)) {
                MonitorController.start(this);
            }
        }
    }

    private void handleIntent() {
        Intent intent = getIntent();
        if (intent == null) return;
        if (intent.getBooleanExtra(MonitorController.EXTRA_OPEN_ADD, false)) {
            intent.removeExtra(MonitorController.EXTRA_OPEN_ADD);
            ui.postDelayed(() -> {
                if (!isFinishing() && !addDialogShowing) showAddDialog(null);
            }, 450L);
        }
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }
}
