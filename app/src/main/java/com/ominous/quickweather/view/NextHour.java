package com.ominous.quickweather.view;

import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;

import com.ominous.quickweather.R;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Scanner;
import java.util.TimeZone;

public final class NextHour {
    private static final double GUST_ALERT_KMH = 60;

    public static void show(TextView gustView, RainBars bars, TextView banner, double lat, double lon) {
        String url = String.format(Locale.US, "https://api.open-meteo.com/v1/forecast?latitude=%f&longitude=%f"
                + "&minutely_15=precipitation,wind_gusts_10m&forecast_minutely_15=5&wind_speed_unit=kmh", lat, lon);
        gustView.setTag(url);
        gustView.setText("");
        gustView.setCompoundDrawablesRelative(null, null, null, null);
        bars.setVisibility(View.GONE);
        banner.setVisibility(View.GONE);
        new Thread(() -> {
            try {
                JSONObject data = new JSONObject(get(url)).getJSONObject("minutely_15");
                double[] mm = new double[4];
                double total = 0, gust = 0;
                // the first slot covers the quarter hour already elapsed
                for (int i = 0; i < 4; i++) {
                    mm[i] = data.getJSONArray("precipitation").getDouble(i + 1);
                    total += mm[i];
                    gust = Math.max(gust, data.getJSONArray("wind_gusts_10m").getDouble(i + 1));
                }
                boolean rain = total > 0;
                double g = gust;
                post(gustView, url, () -> {
                    if (rain) {
                        bars.setValues(mm);
                        bars.setVisibility(View.VISIBLE);
                    }
                    showGust(gustView, g, rain);
                });
            } catch (Exception ignored) {
                // no network: the line stays empty
            }
            try {
                Alert alert = vigilance(lat, lon);
                if (alert != null) post(gustView, url, () -> showBanner(banner, alert));
            } catch (Exception e) {
                String why = e.getClass().getSimpleName() + " " + e.getMessage();
                if (why.length() > 90) why = why.substring(0, 90);
                String text = "Vigilance indisponible : " + why;
                post(gustView, url, () -> showBanner(banner, new Alert(0, text)));
            }
        }).start();
    }

    private static void showGust(TextView view, double gust, boolean rain) {
        boolean strong = gust >= GUST_ALERT_KMH;
        int color = strong ? Color.rgb(239, 124, 0)
                : view.getContext().getResources().getColor(R.color.text_primary_emphasis);
        view.setTextColor(color);
        view.setText((rain ? "" : "Pas de pluie dans l’heure\n")
                + "Rafales : " + Math.round(gust) + " km/h");
        Drawable icon = view.getContext().getResources().getDrawable(R.drawable.wind).mutate();
        icon.setTint(color);
        int size = Math.round(view.getTextSize() * 1.4f);
        icon.setBounds(0, 0, size, size);
        view.setCompoundDrawablesRelative(icon, null, null, null);
    }

    private static void showBanner(TextView view, Alert alert) {
        if (alert.level == 1) return;
        int background = alert.level == 2 ? Color.rgb(255, 214, 0)
                : alert.level == 3 ? Color.rgb(255, 140, 0)
                : alert.level == 4 ? Color.rgb(211, 47, 47) : Color.TRANSPARENT;
        view.setBackgroundColor(background);
        view.setTextColor(alert.level == 0
                ? view.getContext().getResources().getColor(R.color.text_primary_emphasis)
                : alert.level == 4 ? Color.WHITE : Color.BLACK);
        view.setText(alert.text);
        view.setVisibility(View.VISIBLE);
    }

    private static void post(View view, String tag, Runnable action) {
        new Handler(Looper.getMainLooper()).post(() -> {
            if (tag.equals(view.getTag())) action.run();
        });
    }

    private static final class Alert {
        final int level;
        final String text;

        Alert(int level, String text) {
            this.level = level;
            this.text = text;
        }
    }

    // one retry: a single slow or refused request should not hide the alerts
    private static String get(String url) throws Exception {
        try {
            return fetch(url);
        } catch (java.io.IOException e) {
            Thread.sleep(1500);
            return fetch(url);
        }
    }

    private static String fetch(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(8000);
        int code = c.getResponseCode();
        if (code != 200) throw new java.io.IOException("HTTP " + code + " " + c.getURL().getHost());
        try (InputStream in = c.getInputStream(); Scanner s = new Scanner(in, "UTF-8")) {
            return s.useDelimiter("\\A").next();
        }
    }

    // null outside France
    private static Alert vigilance(double lat, double lon) throws Exception {
        JSONArray towns = new JSONArray(get(String.format(Locale.US,
                "https://geo.api.gouv.fr/communes?lat=%f&lon=%f&fields=codeDepartement", lat, lon)));
        if (towns.length() == 0) return null;
        String dept = towns.getJSONObject(0).getString("codeDepartement");
        String where = "domain_id=\"" + dept + "\"";
        JSONArray rows = new JSONObject(get("https://public.opendatasoft.com/api/explore/v2.1/catalog/datasets/"
                + "weatherref-france-vigilance-meteo-departement/records?limit=100&where="
                + URLEncoder.encode(where, "UTF-8"))).getJSONArray("results");
        SimpleDateFormat utc = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
        utc.setTimeZone(TimeZone.getTimeZone("UTC"));
        String now = utc.format(new Date());
        // today's bulletin first; once it has expired (e.g. just after midnight), fall back to J1
        int max = 0;
        String what = "";
        for (String echeance : new String[]{"J", "J1"}) {
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.getJSONObject(i);
                if (!echeance.equals(row.optString("echeance"))
                        || row.getString("end_time").compareTo(now) < 0) continue;
                int color = row.getInt("color_id");
                if (color > max) {
                    max = color;
                    what = row.getString("phenomenon");
                } else if (color == max && !what.contains(row.getString("phenomenon"))) {
                    what += ", " + row.getString("phenomenon");
                }
            }
            if (max > 0) break;
        }
        if (max == 0) return new Alert(0, "Vigilance indisponible (" + dept + ") : "
                + (rows.length() == 0 ? "aucune donnée" : "données périmées"));
        if (max == 1) return new Alert(1, "");
        String level = max == 2 ? "Vigilance jaune" : max == 3 ? "Vigilance orange" : "Vigilance rouge";
        return new Alert(max, level + " (" + dept + ") : " + what);
    }

    public static int iconColor(String name) {
        if (name.equals("sun")) return Color.rgb(245, 166, 35);
        if (name.startsWith("moon")) return Color.rgb(149, 137, 217);
        if (name.contains("lightning")) return Color.rgb(142, 90, 200);
        if (name.contains("rain") || name.contains("drizzle")) return Color.rgb(52, 132, 222);
        if (name.contains("snow") || name.contains("hail")) return Color.rgb(80, 180, 220);
        return Color.rgb(125, 145, 165);
    }
}
