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
import java.text.Normalizer;
import java.text.SimpleDateFormat;
import java.util.Locale;
import java.util.Scanner;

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

    // null outside France. Source: Meteo-France warnings as relayed by MeteoAlarm
    private static Alert vigilance(double lat, double lon) throws Exception {
        JSONArray towns = new JSONArray(get(String.format(Locale.US,
                "https://geo.api.gouv.fr/communes?lat=%f&lon=%f&fields=departement", lat, lon)));
        if (towns.length() == 0) return null;
        JSONObject department = towns.getJSONObject(0).getJSONObject("departement");
        String code = department.getString("code");
        String name = plain(department.getString("nom"));
        JSONArray warnings = new JSONObject(get("https://feeds.meteoalarm.org/api/v1/warnings/feeds-france"))
                .getJSONArray("warnings");
        long now = System.currentTimeMillis();
        int max = 1;
        String what = "";
        for (int i = 0; i < warnings.length(); i++) {
            JSONArray infos = warnings.getJSONObject(i).getJSONObject("alert").optJSONArray("info");
            if (infos == null || infos.length() == 0) continue;
            JSONObject info = infos.getJSONObject(0);
            for (int j = 1; j < infos.length(); j++) {
                if (infos.getJSONObject(j).optString("language").startsWith("fr")) info = infos.getJSONObject(j);
            }
            // in force now or starting within 24 hours
            String onset = info.optString("onset", info.optString("effective"));
            if (time(info.getString("expires")) < now
                    || (!onset.isEmpty() && time(onset) > now + 86400000L)
                    || !covers(info.optJSONArray("area"), name)) continue;
            int level = number(parameter(info, "awareness_level"));
            int type = number(parameter(info, "awareness_type"));
            String[] types = {"", "vent", "neige-verglas", "orages", "brouillard", "canicule", "grand froid",
                    "vagues-submersion", "feux de forêt", "avalanches", "pluie", "", "inondation", "pluie-inondation"};
            String label = type > 0 && type < types.length ? types[type] : info.optString("event");
            if (level > max) {
                max = level;
                what = label;
            } else if (level == max && level > 1 && !what.contains(label)) {
                what += ", " + label;
            }
        }
        if (max == 1) return new Alert(0, "Aucune vigilance signalée (" + code + ", MeteoAlarm)");
        String level = max == 2 ? "Vigilance jaune" : max == 3 ? "Vigilance orange" : "Vigilance rouge";
        return new Alert(Math.min(max, 4), level + " (" + code + ") : " + what);
    }

    private static boolean covers(JSONArray areas, String name) {
        for (int i = 0; areas != null && i < areas.length(); i++) {
            if (plain(areas.optJSONObject(i).optString("areaDesc")).equals(name)) return true;
        }
        return false;
    }

    // lower case, without accents, hyphens or apostrophes
    private static String plain(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
    }

    private static String parameter(JSONObject info, String key) {
        JSONArray list = info.optJSONArray("parameter");
        for (int i = 0; list != null && i < list.length(); i++) {
            JSONObject p = list.optJSONObject(i);
            if (key.equals(p.optString("valueName"))) return p.optString("value");
        }
        return "";
    }

    // "2; yellow; Moderate" -> 2
    private static int number(String value) {
        String first = value.split(";")[0].trim();
        return first.matches("\\d+") ? Integer.parseInt(first) : 0;
    }

    private static long time(String iso) throws Exception {
        String s = iso.replaceAll("\\.\\d+", "").replaceAll("Z$", "+0000")
                .replaceAll("([+-]\\d\\d):(\\d\\d)$", "$1$2");
        return new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).parse(s).getTime();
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
