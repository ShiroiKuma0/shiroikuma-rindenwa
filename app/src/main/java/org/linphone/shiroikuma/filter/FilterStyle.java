package org.linphone.shiroikuma.filter;

import android.content.Context;
import android.util.DisplayMetrics;
import android.util.TypedValue;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.StringRes;

import org.linphone.R;
import org.linphone.shiroikuma.SkRoles;
import org.linphone.shiroikuma.SkTheme;

/**
 * shiroikuma-rindenwa fork (白い熊, 2026-12-24; ported from 白い熊 読書 and 応用管理): the colours and
 * measures of the filter look. The colours are roles of {@link SkRoles} (area FILTERS), the measures
 * are kept in the default preferences in hundredths of their unit; all of them are rows of the
 * section “Filters” of the UI page, and travel in the export's appearance category. Never rename a
 * key.
 */
public final class FilterStyle {
    private FilterStyle() {
    }

    public static final String CHIP_TEXT_COLOR = "filter_chip_text";
    public static final String COUNT_FOUND = "filter_count_found";
    public static final String COUNT_TOTAL = "filter_count_total";
    public static final String CLEAR_ALL = "filter_clear_all";
    public static final String BASE = "filter_base";
    public static final String BADGE_GROUND = "filter_badge_ground";
    public static final String BADGE_TEXT = "filter_badge_text";
    public static final String PANEL_FRAME = "filter_panel_frame";
    public static final String PANEL_GROUND = "filter_panel_ground";
    public static final String HELP = "filter_help";
    public static final String DROP_MARK = "filter_drop_mark";
    public static final String GREEN = "filter_green";
    public static final String RED = "filter_red";
    public static final String ORANGE = "filter_orange";
    public static final String BLUE = "filter_blue";
    public static final String LIGHT_BLUE = "filter_light_blue";

    @ColorInt
    public static int color(@NonNull Context context, @NonNull String key) {
        return SkRoles.INSTANCE.color(context, key);
    }

    // ---- measures ----

    public static final class Measure {
        /** The preference key; the value is stored in hundredths of {@link #unit}. */
        @NonNull
        public final String key;
        @StringRes
        public final int labelRes;
        public final float def;
        public final float min;
        public final float max;
        public final float step;
        /** "dp", "sp" or "%". */
        @NonNull
        public final String unit;

        Measure(@NonNull String key, @StringRes int labelRes, float def, float min, float max, float step,
                @NonNull String unit) {
            this.key = key;
            this.labelRes = labelRes;
            this.def = def;
            this.min = min;
            this.max = max;
            this.step = step;
            this.unit = unit;
        }

        /** The default as it is stored. */
        public int stored() {
            return Math.round(def * 100);
        }
    }

    public static final Measure FRAME_OFF = new Measure("sk_fl_m_frame_off", R.string.sk_fl_m_frame_off, 1.25f, 0.5f, 4f, 0.25f, "dp");
    public static final Measure FRAME_ON = new Measure("sk_fl_m_frame_on", R.string.sk_fl_m_frame_on, 3f, 1f, 6f, 0.25f, "dp");
    public static final Measure GLOW = new Measure("sk_fl_m_glow", R.string.sk_fl_m_glow, 5f, 0f, 12f, 0.5f, "dp");
    public static final Measure GLOW_STRENGTH = new Measure("sk_fl_m_glow_strength", R.string.sk_fl_m_glow_strength, 70f, 0f, 100f, 5f, "%");
    public static final Measure CHIP_HEIGHT = new Measure("sk_fl_m_chip_height", R.string.sk_fl_m_chip_height, 30f, 22f, 44f, 1f, "dp");
    public static final Measure CHIP_TEXT = new Measure("sk_fl_m_chip_text", R.string.sk_fl_m_chip_text, 13f, 9f, 20f, 0.5f, "sp");
    public static final Measure BAR_HEIGHT = new Measure("sk_fl_m_bar_height", R.string.sk_fl_m_bar_height, 5f, 2f, 14f, 0.5f, "dp");
    public static final Measure BAR_CHOSEN = new Measure("sk_fl_m_bar_chosen", R.string.sk_fl_m_bar_chosen, 9f, 3f, 20f, 0.5f, "dp");
    public static final Measure BAR_DIM = new Measure("sk_fl_m_bar_dim", R.string.sk_fl_m_bar_dim, 38f, 0f, 100f, 1f, "%");
    public static final Measure BAR_MIN = new Measure("sk_fl_m_bar_min", R.string.sk_fl_m_bar_min, 14f, 4f, 48f, 1f, "dp");
    public static final Measure ROUND_BUTTON = new Measure("sk_fl_m_round_button", R.string.sk_fl_m_round_button, 34f, 26f, 52f, 1f, "dp");
    public static final Measure BADGE = new Measure("sk_fl_m_badge", R.string.sk_fl_m_badge, 16f, 10f, 26f, 1f, "dp");
    public static final Measure PANEL_FRAME_W = new Measure("sk_fl_m_panel_frame", R.string.sk_fl_m_panel_frame, 1.25f, 0.5f, 4f, 0.25f, "dp");
    public static final Measure PANEL_RADIUS = new Measure("sk_fl_m_panel_radius", R.string.sk_fl_m_panel_radius, 14f, 0f, 32f, 1f, "dp");

    public static final Measure[] MEASURES = {
            FRAME_OFF, FRAME_ON, GLOW, GLOW_STRENGTH, CHIP_HEIGHT, CHIP_TEXT,
            BAR_HEIGHT, BAR_CHOSEN, BAR_DIM, BAR_MIN, ROUND_BUTTON, BADGE, PANEL_FRAME_W, PANEL_RADIUS,
    };

    public static float get(@NonNull Context context, @NonNull Measure m) {
        return SkTheme.INSTANCE.prefs(context).getInt(m.key, m.stored()) / 100f;
    }

    public static void set(@NonNull Context context, @NonNull Measure m, float value) {
        SkTheme.INSTANCE.prefs(context).edit().putInt(m.key, Math.round(value * 100)).apply();
    }

    /** A measure in pixels ("dp" measures) — or in scaled pixels for "sp". */
    public static float px(@NonNull Context context, @NonNull Measure m) {
        DisplayMetrics dm = context.getResources().getDisplayMetrics();
        float v = get(context, m);
        if ("sp".equals(m.unit)) {
            return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, dm);
        }
        return v * dm.density;
    }

    /** {@code px} of a plain dp value — for spacing that is not a role. */
    public static int dp(@NonNull Context context, float dp) {
        return Math.round(dp * context.getResources().getDisplayMetrics().density);
    }

    /** The glow colour of an ink: the ink at the glow strength. */
    @ColorInt
    public static int glowOf(@NonNull Context context, @ColorInt int ink) {
        float strength = get(context, GLOW_STRENGTH) / 100f;
        int a = Math.round(android.graphics.Color.alpha(ink) * strength);
        return (ink & 0x00FFFFFF) | (a << 24);
    }

    /** An ink dimmed to the share bar's dim percentage. */
    @ColorInt
    public static int dimmed(@NonNull Context context, @ColorInt int ink) {
        float f = get(context, BAR_DIM) / 100f;
        int a = Math.round(android.graphics.Color.alpha(ink) * f);
        return (ink & 0x00FFFFFF) | (a << 24);
    }
}
