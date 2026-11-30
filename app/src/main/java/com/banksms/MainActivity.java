package com.banksms;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.os.Bundle;
import android.provider.Telephony;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.text.NumberFormat;
import java.util.*;
import java.util.regex.*;

public class MainActivity extends Activity {
    private LinearLayout page;
    private JSONArray banks;
    private final int green = Color.rgb(18, 60, 58);
    @Override public void onCreate(Bundle state) { super.onCreate(state); load(); show(); }
    private void load() { try { banks = new JSONArray(getPreferences(0).getString("banks", "[]")); } catch (Exception e) { banks = new JSONArray(); } }
    private void save() { getPreferences(0).edit().putString("banks", banks.toString()).apply(); }
    private TextView text(String value, int size) { TextView t = new TextView(this); t.setText(value); t.setTextSize(size); t.setTextColor(green); t.setPadding(12, 12, 12, 12); return t; }
    private Button button(String title, Runnable action) { Button b = new Button(this); b.setText(title); b.setOnClickListener(v -> action.run()); return b; }
    private void show() {
        ScrollView scroll = new ScrollView(this); page = new LinearLayout(this); page.setOrientation(1); page.setPadding(24, 35, 24, 24); page.setLayoutDirection(View.LAYOUT_DIRECTION_RTL); page.setBackgroundColor(Color.rgb(244, 249, 246)); scroll.addView(page); setContentView(scroll);
        page.addView(text("حساب‌نما", 30)); page.addView(text("خلاصه پیامک‌های بانکی", 16));
        page.addView(button("افزودن بانک و فرستنده", () -> addBank()));
        if (checkSelfPermission(Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) { page.addView(button("اجازه خواندن پیامک‌ها", () -> requestPermissions(new String[]{Manifest.permission.READ_SMS}, 1))); return; }
        page.addView(button("به‌روزرسانی گزارش", () -> show()));
        long total = 0; int known = 0;
        for (int i = 0; i < banks.length(); i++) { JSONObject bank = banks.optJSONObject(i); if (bank == null) continue; Result result = scan(bank.optString("sender")); if (result.balance != null) { total += result.balance; known++; } final int index = i;
            page.addView(text(bank.optString("name") + "  ·  " + bank.optString("sender") + "\nموجودی آخرین پیام: " + format(result.balance) + "\nواریز شناسایی‌شده: " + format(result.income) + "\nبرداشت شناسایی‌شده: " + format(result.spent) + "\nپیام‌های بررسی‌نشده: " + result.unknown, 17));
            page.addView(button("حذف " + bank.optString("name"), () -> new AlertDialog.Builder(this).setMessage("این بانک حذف شود؟").setPositiveButton("حذف", (d,w) -> { banks.remove(index); save(); show(); }).setNegativeButton("انصراف", null).show()));
        }
        page.addView(text("جمع موجودی‌های شناسایی‌شده: " + (known == 0 ? "نامشخص" : format(total)), 20));
        page.addView(text("مبالغ به ریال هستند. فقط پیام‌های دارای عبارت واریز، برداشت یا مانده و مبلغ قابل تشخیص محاسبه می‌شوند. نتیجه را با پیامک بانکی تطبیق دهید.", 14));
    }
    private String format(Long amount) { return amount == null ? "نامشخص" : NumberFormat.getIntegerInstance(new Locale("fa")).format(amount) + " ریال"; }
    private void addBank() { LinearLayout form = new LinearLayout(this); form.setOrientation(1); form.setPadding(24, 8, 24, 8); EditText name = new EditText(this); name.setHint("نام بانک"); EditText sender = new EditText(this); sender.setHint("شماره یا نام دقیق فرستنده پیامک"); form.addView(name); form.addView(sender); if (checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED) form.addView(button("انتخاب از فرستندگان پیامک", () -> selectSender(sender))); new AlertDialog.Builder(this).setTitle("افزودن بانک").setView(form).setPositiveButton("ذخیره", (d,w) -> { String n = name.getText().toString().trim(), s = sender.getText().toString().trim(); if (n.isEmpty() || s.isEmpty()) { Toast.makeText(this,"نام و فرستنده را وارد کنید",0).show(); return; } try { JSONObject b = new JSONObject(); b.put("name", n); b.put("sender", s); banks.put(b); save(); show(); } catch (Exception ignored) {} }).setNegativeButton("انصراف", null).show(); }
    private void selectSender(EditText target) {
        TreeSet<String> senders = new TreeSet<>();
        try (Cursor cursor = getContentResolver().query(Telephony.Sms.Inbox.CONTENT_URI, new String[]{"address"}, null, null, null)) {
            if (cursor != null) while (cursor.moveToNext()) { String address = cursor.getString(0); if (address != null && !address.trim().isEmpty()) senders.add(address); }
        }
        String[] choices = senders.toArray(new String[0]);
        new AlertDialog.Builder(this).setTitle("انتخاب فرستنده").setItems(choices, (dialog, index) -> target.setText(choices[index])).setNegativeButton("انصراف", null).show();
    }
    static class Result { long income, spent; Long balance; int unknown; }
    private String normalize(String s) { String persian = "۰۱۲۳۴۵۶۷۸۹", arabic = "٠١٢٣٤٥٦٧٨٩"; for (int i = 0; i < 10; i++) { s = s.replace(persian.charAt(i), (char)('0'+i)); s = s.replace(arabic.charAt(i), (char)('0'+i)); } return s.replace('ي','ی').replace('ك','ک'); }
    private Long amount(String body, String labels) { Matcher m = Pattern.compile("(?:" + labels + ")\\s*[:：]?\\s*([0-9][0-9,٬]*)", Pattern.CASE_INSENSITIVE).matcher(body); if (!m.find()) return null; try { return Long.parseLong(m.group(1).replace(",", "").replace("٬", "")); } catch (NumberFormatException e) { return null; } }
    private Result scan(String sender) { Result r = new Result(); Cursor c = getContentResolver().query(Telephony.Sms.Inbox.CONTENT_URI, new String[]{"address","body"}, null, null, "date DESC"); if (c == null) return r; try { while (c.moveToNext()) { if (!sender.equalsIgnoreCase(c.getString(0))) continue; String raw = c.getString(1); if (raw == null) continue; String body = normalize(raw); Long balance = amount(body, "مانده|موجودی|balance"); if (r.balance == null && balance != null) r.balance = balance; Long in = amount(body, "واریز|بستانکار|deposit"); Long out = amount(body, "برداشت|خرید|بدهکار|withdrawal"); if (body.contains("تومان")) { if (in != null) in *= 10; if (out != null) out *= 10; if (balance != null && r.balance.equals(balance)) r.balance *= 10; } if (in != null) r.income += in; else if (out != null) r.spent += out; else r.unknown++; } } finally { c.close(); } return r; }
    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) { super.onRequestPermissionsResult(request, permissions, results); show(); }
}
