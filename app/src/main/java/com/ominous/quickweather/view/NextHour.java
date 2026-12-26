package com.ominous.quickweather.view;

import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import java.util.Scanner;

public final class NextHour {
    private static final double GUST_ALERT_KMH = 60;

    public static void show(TextView view, double lat, double lon) {
        String url = String.format(Locale.US, "https://api.open-meteo.com/v1/forecast?latitude=%f&longitude=%f"
                + "&minutely_15=precipitation,wind_gusts_10m&forecast_minutely_15=4&wind_speed_unit=kmh", lat, lon);
        view.setText("");
        view.setTag(url);
        new Thread(() -> {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                c.setConnectTimeout(8000);
                c.setReadTimeout(8000);
                String body;
                try (InputStream in = c.getInputStream(); Scanner s = new Scanner(in, "UTF-8")) {
                    body = s.useDelimiter("\\A").next();
                }
                JSONObject data = new JSONObject(body).getJSONObject("minutely_15");
                StringBuilder rain = new StringBuilder("Pluie (1 h) : ");
                double total = 0, gust = 0;
                for (int i = 0; i < 4; i++) {
                    double mm = data.getJSONArray("precipitation").getDouble(i);
                    total += mm;
                    gust = Math.max(gust, data.getJSONArray("wind_gusts_10m").getDouble(i));
                    rain.append(mm == 0 ? "▁" : mm < 0.5 ? "▃" : mm < 2 ? "▅" : "█");
                }
                if (total == 0) rain = new StringBuilder("Pas de pluie dans l’heure");
                String text = rain + "\nRafales : " + Math.round(gust) + " km/h"
                        + (gust >= GUST_ALERT_KMH ? "  ⚠ vent fort" : "");
                new Handler(Looper.getMainLooper()).post(() -> {
                    if (url.equals(view.getTag())) view.setText(text);
                });
            } catch (Exception ignored) {
                // no network: the line stays empty
            }
        }).start();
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
