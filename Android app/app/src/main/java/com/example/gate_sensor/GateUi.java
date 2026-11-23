package com.example.gate_sensor;

import android.content.Context;
import android.text.format.DateUtils;

import androidx.core.content.ContextCompat;

import java.text.DateFormat;
import java.util.Date;

public final class GateUi {
    private GateUi() {
    }

    public static int stateColor(Context context, String state) {
        if ("OPEN".equals(state)) {
            return ContextCompat.getColor(context, R.color.gate_open);
        }
        if ("CLOSED".equals(state)) {
            return ContextCompat.getColor(context, R.color.gate_closed);
        }
        return ContextCompat.getColor(context, R.color.gate_unknown);
    }

    public static String stateLabel(Context context, String state) {
        if ("OPEN".equals(state)) {
            return context.getString(R.string.state_open);
        }
        if ("CLOSED".equals(state)) {
            return context.getString(R.string.state_closed);
        }
        return context.getString(R.string.state_unknown);
    }

    public static String stateSubtitle(Context context, String state) {
        if ("OPEN".equals(state)) {
            return context.getString(R.string.subtitle_open);
        }
        if ("CLOSED".equals(state)) {
            return context.getString(R.string.subtitle_closed);
        }
        return context.getString(R.string.subtitle_unknown);
    }

    public static String relativeTime(long ts) {
        if (ts <= 0) {
            return "";
        }
        return DateUtils.getRelativeTimeSpanString(
                ts * 1000L,
                System.currentTimeMillis(),
                DateUtils.MINUTE_IN_MILLIS).toString();
    }

    public static String absoluteTime(long ts) {
        if (ts <= 0) {
            return "";
        }
        return DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                .format(new Date(ts * 1000L));
    }
}
