package com.ominous.quickweather.view;

import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.widget.TextView;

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

    public static void show(TextView view, double lat, double lon) {
        String url = String.format(Locale.US, "https://api.open-meteo.com/v1/forecast?latitude=%f&longitude=%f"
                + "&minutely_15=precipitation,wind_gusts_10m&forecast_minutely_15=4&wind_speed_unit=kmh", lat, lon);
        view.setText("");
        view.setTag(url);
        new Thread(() -> {
            String meteo = "";
            try {
                JSONObject data = new JSONObject(get(url)).getJSONObject("minutely_15");
                StringBuilder rain = new StringBuilder("Pluie (1 h) : ");
                double total = 0, gust = 0;
                for (int i = 0; i < 4; i++) {
                    double mm = data.getJSONArray("precipitation").getDouble(i);
                    total += mm;
                    gust = Math.max(gust, data.getJSONArray("wind_gusts_10m").getDouble(i));
                    rain.append(mm == 0 ? "▁" : mm < 0.5 ? "▃" : mm < 2 ? "▅" : "█");
                }
                meteo = (total == 0 ? "Pas de pluie dans l’heure" : rain.toString())
                        + "\nRafales : " + Math.round(gust) + " km/h"
                        + (gust >= GUST_ALERT_KMH ? "  ⚠ vent fort" : "");
                post(view, url, meteo);
            } catch (Exception ignored) {
                // no network: the line stays empty
            }
            try {
                String vigilance = vigilance(lat, lon);
                if (vigilance != null) post(view, url, meteo + "\n" + vigilance);
            } catch (Exception e) {
                post(view, url, meteo + "\nVigilance indisponible");
            }
        }).start();
    }

    private static void post(TextView view, String tag, String text) {
        new Handler(Looper.getMainLooper()).post(() -> {
            if (tag.equals(view.getTag())) view.setText(text);
        });
    }

    private static String get(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(8000);
        try (InputStream in = c.getInputStream(); Scanner s = new Scanner(in, "UTF-8")) {
            return s.useDelimiter("\\A").next();
        }
    }

    // null outside France
    private static String vigilance(double lat, double lon) throws Exception {
        JSONArray towns = new JSONArray(get(String.format(Locale.US,
                "https://geo.api.gouv.fr/communes?lat=%f&lon=%f&fields=codeDepartement", lat, lon)));
        if (towns.length() == 0) return null;
        String dept = towns.getJSONObject(0).getString("codeDepartement");
        String where = "domain_id=\"" + dept + "\" and echeance=\"J\"";
        JSONArray rows = new JSONObject(get("https://public.opendatasoft.com/api/explore/v2.1/catalog/datasets/"
                + "weatherref-france-vigilance-meteo-departement/records?limit=100&where="
                + URLEncoder.encode(where, "UTF-8"))).getJSONArray("results");
        SimpleDateFormat utc = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
        utc.setTimeZone(TimeZone.getTimeZone("UTC"));
        String now = utc.format(new Date());
        int max = 0;
        String what = "";
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.getJSONObject(i);
            if (row.getString("end_time").compareTo(now) < 0) continue;
            int color = row.getInt("color_id");
            if (color > max) {
                max = color;
                what = row.getString("phenomenon");
            } else if (color == max && !what.contains(row.getString("phenomenon"))) {
                what += ", " + row.getString("phenomenon");
            }
        }
        if (max == 0) return "Vigilance indisponible";
        if (max == 1) return "🟢 Vigilance verte (" + dept + ")";
        String level = max == 2 ? "🟡 Vigilance jaune" : max == 3 ? "🟠 Vigilance orange" : "🔴 Vigilance rouge";
        return level + " (" + dept + ") : " + what;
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
