package com.fgsy472.tomatotimer;

import android.Manifest;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Tomato Timer（番茄钟）主界面。
 *
 * <p>零第三方依赖：只使用 Android SDK 自带 API（无 AndroidX）。
 * 功能：专注 / 短休 / 长休自动流转（每完成 4 个专注进入长休）、
 * 开始 / 暂停 / 继续、跳过、重置、自定义时长、任务名称、
 * 今日与总计统计（SharedPreferences 持久化）、
 * 阶段结束时震动 + 提示音 + 通知。</p>
 */
public class MainActivity extends Activity {

    /** 计时阶段。 */
    private enum Phase { WORK, SHORT_BREAK, LONG_BREAK }

    private static final String PREFS = "tomato_timer";
    private static final String KEY_WORK_MIN = "work_min";
    private static final String KEY_SHORT_MIN = "short_min";
    private static final String KEY_LONG_MIN = "long_min";
    private static final String KEY_TASK = "task";
    private static final String KEY_TOTAL_COMPLETED = "total_completed";
    private static final String KEY_TOTAL_SKIPPED = "total_skipped";
    private static final String KEY_TOTAL_FOCUS_SEC = "total_focus_sec";
    private static final String KEY_TODAY_DATE = "today_date";
    private static final String KEY_TODAY_COMPLETED = "today_completed";
    private static final String KEY_TODAY_FOCUS_SEC = "today_focus_sec";

    private static final int LONG_BREAK_EVERY = 4;
    private static final String CHANNEL_ID = "tomato_timer";
    private static final int NOTIFICATION_ID = 1001;
    private static final int REQUEST_NOTIFICATIONS = 2001;

    private SharedPreferences prefs;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private TextView phaseView;
    private TextView timeView;
    private TextView cycleView;
    private TextView statsView;
    private ProgressBar progressBar;
    private Button startPauseButton;
    private EditText taskInput;
    private EditText workInput;
    private EditText shortInput;
    private EditText longInput;

    private Phase phase = Phase.WORK;
    private boolean running = false;
    /** 当前阶段总时长（毫秒）。 */
    private long phaseTotalMs;
    /** 暂停/未开始时剩余时长（毫秒）。 */
    private long remainingMs;
    /** 运行中阶段结束的单调时钟时刻（elapsedRealtime）。 */
    private long endAtElapsedMs;
    /** 本轮已完成的专注个数（用于长休判断与圆点显示）。 */
    private int completedInCycle = 0;

    private final Runnable tickRunnable = new Runnable() {
        @Override
        public void run() {
            if (!running) {
                return;
            }
            long left = endAtElapsedMs - SystemClock.elapsedRealtime();
            if (left <= 0) {
                onPhaseFinished(true);
                return;
            }
            remainingMs = left;
            updateDisplay();
            handler.postDelayed(this, 200);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);

        phaseView = findViewById(R.id.phase_text);
        timeView = findViewById(R.id.time_text);
        cycleView = findViewById(R.id.cycle_text);
        statsView = findViewById(R.id.stats_text);
        progressBar = findViewById(R.id.progress_bar);
        startPauseButton = findViewById(R.id.btn_start_pause);
        taskInput = findViewById(R.id.task_input);
        workInput = findViewById(R.id.work_input);
        shortInput = findViewById(R.id.short_input);
        longInput = findViewById(R.id.long_input);

        taskInput.setText(prefs.getString(KEY_TASK, ""));
        workInput.setText(String.valueOf(prefs.getInt(KEY_WORK_MIN, 25)));
        shortInput.setText(String.valueOf(prefs.getInt(KEY_SHORT_MIN, 5)));
        longInput.setText(String.valueOf(prefs.getInt(KEY_LONG_MIN, 15)));

        startPauseButton.setOnClickListener(v -> toggleStartPause());
        findViewById(R.id.btn_skip).setOnClickListener(v -> skipPhase());
        findViewById(R.id.btn_reset).setOnClickListener(v -> resetAll());
        findViewById(R.id.btn_apply).setOnClickListener(v -> applySettings());

        createNotificationChannel();
        requestNotificationPermissionIfNeeded();
        resetPhase(Phase.WORK);
        updateStatsView();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(tickRunnable);
        super.onDestroy();
    }

    // ------------------------------------------------------------------
    // 计时控制
    // ------------------------------------------------------------------

    private void toggleStartPause() {
        if (running) {
            pauseTimer();
        } else {
            startTimer();
        }
    }

    private void startTimer() {
        saveTask();
        running = true;
        endAtElapsedMs = SystemClock.elapsedRealtime() + remainingMs;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        startPauseButton.setText(R.string.pause);
        handler.removeCallbacks(tickRunnable);
        handler.post(tickRunnable);
        updateDisplay();
    }

    private void pauseTimer() {
        running = false;
        remainingMs = Math.max(0, endAtElapsedMs - SystemClock.elapsedRealtime());
        handler.removeCallbacks(tickRunnable);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        startPauseButton.setText(R.string.resume);
        updateDisplay();
    }

    private void stopTimer() {
        running = false;
        handler.removeCallbacks(tickRunnable);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        startPauseButton.setText(R.string.start);
    }

    /** 跳过当前阶段：专注被跳过不计完成数，也不触发长休。 */
    private void skipPhase() {
        boolean wasRunning = running;
        stopTimer();
        if (phase == Phase.WORK) {
            recordSkippedFocus();
            resetPhase(Phase.SHORT_BREAK);
        } else {
            resetPhase(Phase.WORK);
        }
        if (wasRunning) {
            startTimer();
        }
        updateStatsView();
    }

    private void resetAll() {
        stopTimer();
        completedInCycle = 0;
        resetPhase(Phase.WORK);
        updateStatsView();
    }

    /** 阶段自然结束。 */
    private void onPhaseFinished(boolean completed) {
        stopTimer();
        String finishedLabel = phaseLabel(phase);
        if (phase == Phase.WORK) {
            recordCompletedFocus();
            completedInCycle++;
            Phase next = (completedInCycle % LONG_BREAK_EVERY == 0)
                    ? Phase.LONG_BREAK : Phase.SHORT_BREAK;
            notifyPhaseEnd(finishedLabel + "完成，休息一下吧 🍅");
            resetPhase(next);
        } else {
            notifyPhaseEnd(finishedLabel + "结束，开始专注吧 💪");
            resetPhase(Phase.WORK);
        }
        updateStatsView();
        // 自动进入下一阶段，用户可随时暂停。
        startTimer();
    }

    private void resetPhase(Phase newPhase) {
        phase = newPhase;
        phaseTotalMs = phaseDurationMs(newPhase);
        remainingMs = phaseTotalMs;
        updateDisplay();
    }

    private long phaseDurationMs(Phase p) {
        int minutes;
        switch (p) {
            case SHORT_BREAK:
                minutes = prefs.getInt(KEY_SHORT_MIN, 5);
                break;
            case LONG_BREAK:
                minutes = prefs.getInt(KEY_LONG_MIN, 15);
                break;
            case WORK:
            default:
                minutes = prefs.getInt(KEY_WORK_MIN, 25);
                break;
        }
        return Math.max(1, minutes) * 60_000L;
    }

    private String phaseLabel(Phase p) {
        switch (p) {
            case SHORT_BREAK:
                return getString(R.string.phase_short_break);
            case LONG_BREAK:
                return getString(R.string.phase_long_break);
            case WORK:
            default:
                return getString(R.string.phase_work);
        }
    }

    // ------------------------------------------------------------------
    // 设置与统计
    // ------------------------------------------------------------------

    private void applySettings() {
        Integer work = parsePositiveInt(workInput);
        Integer shortBreak = parsePositiveInt(shortInput);
        Integer longBreak = parsePositiveInt(longInput);
        if (work == null || shortBreak == null || longBreak == null) {
            Toast.makeText(this, R.string.settings_invalid, Toast.LENGTH_SHORT).show();
            return;
        }
        prefs.edit()
                .putInt(KEY_WORK_MIN, work)
                .putInt(KEY_SHORT_MIN, shortBreak)
                .putInt(KEY_LONG_MIN, longBreak)
                .apply();
        saveTask();
        stopTimer();
        completedInCycle = 0;
        resetPhase(Phase.WORK);
        Toast.makeText(this, R.string.settings_applied, Toast.LENGTH_SHORT).show();
    }

    private Integer parsePositiveInt(EditText input) {
        try {
            int value = Integer.parseInt(input.getText().toString().trim());
            return (value >= 1 && value <= 600) ? value : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private void saveTask() {
        prefs.edit().putString(KEY_TASK, taskInput.getText().toString().trim()).apply();
    }

    private String todayString() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
    }

    /** 若日期已跨天，重置今日计数。 */
    private void rolloverTodayIfNeeded(SharedPreferences.Editor editor) {
        String today = todayString();
        if (!today.equals(prefs.getString(KEY_TODAY_DATE, ""))) {
            editor.putString(KEY_TODAY_DATE, today);
            editor.putInt(KEY_TODAY_COMPLETED, 0);
            editor.putLong(KEY_TODAY_FOCUS_SEC, 0);
        }
    }

    private void recordCompletedFocus() {
        SharedPreferences.Editor editor = prefs.edit();
        rolloverTodayIfNeeded(editor);
        long focusSec = phaseTotalMs / 1000;
        editor.putInt(KEY_TOTAL_COMPLETED, prefs.getInt(KEY_TOTAL_COMPLETED, 0) + 1);
        editor.putLong(KEY_TOTAL_FOCUS_SEC, prefs.getLong(KEY_TOTAL_FOCUS_SEC, 0) + focusSec);
        // 注意：rollover 可能刚把今日计数清零，这里基于清零后的值累加。
        boolean sameDay = todayString().equals(prefs.getString(KEY_TODAY_DATE, ""));
        int todayCompleted = sameDay ? prefs.getInt(KEY_TODAY_COMPLETED, 0) : 0;
        long todayFocus = sameDay ? prefs.getLong(KEY_TODAY_FOCUS_SEC, 0) : 0;
        editor.putInt(KEY_TODAY_COMPLETED, todayCompleted + 1);
        editor.putLong(KEY_TODAY_FOCUS_SEC, todayFocus + focusSec);
        editor.apply();
    }

    private void recordSkippedFocus() {
        prefs.edit()
                .putInt(KEY_TOTAL_SKIPPED, prefs.getInt(KEY_TOTAL_SKIPPED, 0) + 1)
                .apply();
    }

    private void updateStatsView() {
        boolean sameDay = todayString().equals(prefs.getString(KEY_TODAY_DATE, ""));
        int todayCompleted = sameDay ? prefs.getInt(KEY_TODAY_COMPLETED, 0) : 0;
        long todayFocusMin = (sameDay ? prefs.getLong(KEY_TODAY_FOCUS_SEC, 0) : 0) / 60;
        int totalCompleted = prefs.getInt(KEY_TOTAL_COMPLETED, 0);
        long totalFocusMin = prefs.getLong(KEY_TOTAL_FOCUS_SEC, 0) / 60;
        int totalSkipped = prefs.getInt(KEY_TOTAL_SKIPPED, 0);
        statsView.setText(getString(R.string.stats_format,
                todayCompleted, todayFocusMin, totalCompleted, totalFocusMin, totalSkipped));
    }

    // ------------------------------------------------------------------
    // 界面刷新
    // ------------------------------------------------------------------

    private void updateDisplay() {
        phaseView.setText(phaseLabel(phase));
        long totalSeconds = (remainingMs + 999) / 1000;
        long minutes = totalSeconds / 60;
        long seconds = totalSeconds % 60;
        timeView.setText(String.format(Locale.US, "%02d:%02d", minutes, seconds));

        int progress = phaseTotalMs <= 0 ? 0
                : (int) ((phaseTotalMs - remainingMs) * 1000 / phaseTotalMs);
        progressBar.setMax(1000);
        progressBar.setProgress(Math.max(0, Math.min(1000, progress)));

        StringBuilder dots = new StringBuilder();
        int filled = completedInCycle % LONG_BREAK_EVERY;
        if (completedInCycle > 0 && filled == 0 && phase != Phase.WORK) {
            filled = LONG_BREAK_EVERY;
        }
        for (int i = 0; i < LONG_BREAK_EVERY; i++) {
            dots.append(i < filled ? "🍅" : "⚪");
        }
        cycleView.setText(dots.toString());
    }

    // ------------------------------------------------------------------
    // 提醒：震动 + 提示音 + 通知
    // ------------------------------------------------------------------

    private void notifyPhaseEnd(String message) {
        vibrate();
        playSound();
        showNotification(message);
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    private void vibrate() {
        Vibrator vibrator = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
        if (vibrator == null || !vibrator.hasVibrator()) {
            return;
        }
        long[] pattern = {0, 300, 150, 300};
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1));
        } else {
            //noinspection deprecation
            vibrator.vibrate(pattern, -1);
        }
    }

    private void playSound() {
        try {
            Uri uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
            if (uri == null) {
                uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
            }
            Ringtone ringtone = RingtoneManager.getRingtone(this, uri);
            if (ringtone != null) {
                ringtone.play();
            }
        } catch (Exception ignored) {
            // 提示音失败不影响计时。
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager manager =
                    (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager != null && manager.getNotificationChannel(CHANNEL_ID) == null) {
                NotificationChannel channel = new NotificationChannel(
                        CHANNEL_ID,
                        getString(R.string.notification_channel_name),
                        NotificationManager.IMPORTANCE_HIGH);
                channel.setDescription(getString(R.string.notification_channel_desc));
                manager.createNotificationChannel(channel);
            }
        }
    }

    private void requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                    new String[]{Manifest.permission.POST_NOTIFICATIONS},
                    REQUEST_NOTIFICATIONS);
        }
    }

    private void showNotification(String message) {
        NotificationManager manager =
                (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) {
            return;
        }
        Intent intent = new Intent(this, MainActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pendingIntent = PendingIntent.getActivity(
                this, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder = new Notification.Builder(this, CHANNEL_ID);
        } else {
            //noinspection deprecation
            builder = new Notification.Builder(this);
        }
        Notification notification = builder
                .setSmallIcon(R.drawable.ic_stat_tomato)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(message)
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)
                .build();
        try {
            manager.notify(NOTIFICATION_ID, notification);
        } catch (SecurityException ignored) {
            // 未授予通知权限时静默跳过，震动/提示音仍有效。
        }
    }
}
