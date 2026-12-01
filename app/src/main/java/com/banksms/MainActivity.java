package com.banksms;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.pm.PackageManager;
import android.content.Intent;
import java.io.OutputStream;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.security.MessageDigest;
import android.content.SharedPreferences;
import java.nio.charset.StandardCharsets;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.provider.Telephony;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.Spinner;
import android.widget.ProgressBar;
import android.widget.ArrayAdapter;
import org.json.JSONArray;
import org.json.JSONObject;
import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

public class MainActivity extends Activity {
    private static final int INK = Color.rgb(22, 43, 49);
    private static final int TEAL = Color.rgb(12, 95, 83);
    private static final int MUTED = Color.rgb(105, 124, 125);
    private static final int BG = Color.rgb(244, 247, 244);
    private JSONArray banks;
    private LinearLayout page;
    private int activeTab = 0;
    private final ArrayList<Message> messages = new ArrayList<>();

    static class Message { String sender, body, category, note; long id, date; boolean internal; SmsParser.Parsed parsed; }
    static class Summary { long in, out; Long balance; int unknown; ArrayList<Message> items = new ArrayList<>(); }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(TEAL);
        getWindow().setNavigationBarColor(Color.WHITE);
        try { banks = new JSONArray(getPreferences(0).getString("banks", "[]")); }
        catch (Exception e) { banks = new JSONArray(); }
        refresh();
    }
    private int dp(float value) { return (int) (value * getResources().getDisplayMetrics().density + .5f); }
    private GradientDrawable background(int color, int radius) {
        GradientDrawable shape = new GradientDrawable(); shape.setColor(color); shape.setCornerRadius(dp(radius)); return shape;
    }
    private TextView label(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this); view.setText(value); view.setTextSize(size); view.setTextColor(color);
        view.setGravity(Gravity.RIGHT); if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD); return view;
    }
    private LinearLayout column() { LinearLayout v = new LinearLayout(this); v.setOrientation(LinearLayout.VERTICAL); v.setLayoutDirection(View.LAYOUT_DIRECTION_RTL); return v; }
    private void pad(View view, int left, int top, int right, int bottom) { view.setPadding(dp(left), dp(top), dp(right), dp(bottom)); }
    private void addSpace(LinearLayout parent, int height) { View v = new View(this); parent.addView(v, new LinearLayout.LayoutParams(1, dp(height))); }
    private LinearLayout card(int color) { LinearLayout v = column(); v.setBackground(background(color, 20)); pad(v, 18, 18, 18, 18); return v; }
    private Button button(String value, boolean primary, Runnable action) {
        Button b = new Button(this); b.setText(value); b.setAllCaps(false); b.setTextSize(15); b.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        b.setTextColor(primary ? Color.WHITE : TEAL); b.setBackground(background(primary ? TEAL : Color.rgb(227, 241, 234), 15));
        b.setMinHeight(dp(52)); b.setOnClickListener(v -> action.run()); return b;
    }
    private String money(Long amount) {
        if (amount == null) return "نامشخص";
        if (getPreferences(0).getBoolean("hide_amounts", false)) return "••••••";
        boolean toman = getPreferences(0).getBoolean("show_toman", false);
        NumberFormat format = NumberFormat.getNumberInstance(new Locale("fa")); format.setMaximumFractionDigits(toman ? 1 : 0);
        return format.format(toman ? amount / 10.0 : amount.doubleValue()) + (toman ? " تومان" : " ریال");
    }
    private void save() { getPreferences(0).edit().putString("banks", banks.toString()).apply(); }
    private Set<String> senders(JSONObject bank) {
        Set<String> values = new HashSet<>(); JSONArray list = bank.optJSONArray("senders");
        if (list != null) for (int i = 0; i < list.length(); i++) values.add(list.optString(i));
        String old = bank.optString("sender", ""); if (!old.isEmpty()) values.add(old);
        return values;
    }
    private void loadMessages() {
        messages.clear();
        if (checkSelfPermission(Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) return;
        try (Cursor cursor = getContentResolver().query(Telephony.Sms.Inbox.CONTENT_URI, new String[]{"address", "body", "date", "_id"}, null, null, "date DESC")) {
            if (cursor == null) return;
            while (cursor.moveToNext()) {
                String sender = cursor.getString(0), body = cursor.getString(1);
                if (sender == null || body == null) continue;
                Message m = new Message(); m.sender = sender; m.body = body; m.date = cursor.getLong(2); m.id = cursor.getLong(3); m.parsed = SmsParser.parse(body); applyCorrection(m); messages.add(m);
            }
        } catch (SecurityException e) { Toast.makeText(this, "دسترسی به پیامک‌ها برقرار نیست", Toast.LENGTH_LONG).show(); }
    }
    private Summary summarize(JSONObject bank) {
        Summary s = new Summary(); Set<String> selected = senders(bank);
        for (Message m : messages) {
            if (!selected.contains(m.sender)) continue;
            s.items.add(m); SmsParser.Parsed p = m.parsed;
            if (s.balance == null && p.balance != null) s.balance = p.balance;
            if (m.internal) continue;
            if (p.direction == 1) s.in += p.amount;
            else if (p.direction == -1) s.out += p.amount;
            else s.unknown++;
        }
        JSONArray accounts = bank.optJSONArray("accounts");
        if (accounts != null && accounts.length() > 0) {
            long sum = 0; int found = 0;
            for (int i = 0; i < accounts.length(); i++) { Long value = accountBalance(s.items, accounts, i); if (value != null) { sum += value; found++; } }
            s.balance = found == 0 ? null : sum;
        }
        return s;
    }
    private String normalizeIdentifier(String value) {
        String fa = "۰۱۲۳۴۵۶۷۸۹", ar = "٠١٢٣٤٥٦٧٨٩";
        for (int i = 0; i < 10; i++) { value = value.replace(fa.charAt(i), (char) ('0' + i)); value = value.replace(ar.charAt(i), (char) ('0' + i)); }
        return value.replace(" ", "").replace("-", "");
    }
    private int matchedAccount(Message message, JSONArray accounts) {
        String body = normalizeIdentifier(message.body); int match = -1;
        for (int i = 0; i < accounts.length(); i++) { JSONObject account = accounts.optJSONObject(i); if (account == null) continue;
            String marker = normalizeIdentifier(account.optString("marker", ""));
            if (!marker.isEmpty() && body.contains(marker)) { if (match != -1) return -1; match = i; }
        }
        return match;
    }
    private Long accountBalance(ArrayList<Message> items, JSONArray accounts, int index) {
        for (Message message : items) if (matchedAccount(message, accounts) == index && message.parsed.balance != null) return message.parsed.balance;
        return null;
    }
    private void refresh() { loadMessages(); dashboard(); }
    private void root() {
        LinearLayout shell = column(); shell.setBackgroundColor(BG);
        ScrollView scroll = new ScrollView(this); scroll.setFillViewport(true);
        page = column(); pad(page, 20, 24, 20, 32); scroll.addView(page);
        shell.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout nav = new LinearLayout(this); nav.setLayoutDirection(View.LAYOUT_DIRECTION_RTL); nav.setBackgroundColor(Color.WHITE);
        String[] names = {"خانه", "تراکنش‌ها", "گزارش‌ها", "حساب‌ها"};
        for (int i = 0; i < names.length; i++) { final int tab = i; TextView item = label(names[i], 13, i == activeTab ? TEAL : MUTED, i == activeTab); item.setGravity(Gravity.CENTER); pad(item, 2, 16, 2, 16); item.setOnClickListener(v -> navigate(tab)); nav.addView(item, new LinearLayout.LayoutParams(0, -2, 1)); }
        shell.addView(nav); setContentView(shell);
    }
    private void navigate(int tab) { activeTab = tab; if (tab == 0) dashboard(); else if (tab == 1) transactions("", false); else if (tab == 2) monthlyReport(); else accounts(); }
    private void dashboard() {
        activeTab = 0; root(); page.addView(label("حساب‌نما", 28, INK, true)); addSpace(page, 4);
        page.addView(label("نمای کلی دارایی و گردش حساب‌ها", 14, MUTED, false)); addSpace(page, 10);
        page.addView(button("تنظیمات", false, () -> settings())); addSpace(page, 14);
        if (checkSelfPermission(Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) {
            LinearLayout permission = card(Color.WHITE); permission.addView(label("پیامک‌های بانکی را یک‌جا ببینید", 18, INK, true)); addSpace(permission, 8);
            permission.addView(label("برای انتخاب فرستنده‌ها و محاسبه گزارش، دسترسی خواندن پیامک لازم است.", 14, MUTED, false)); addSpace(permission, 16);
            permission.addView(button("اجازه دسترسی به پیامک", true, () -> requestPermissions(new String[]{Manifest.permission.READ_SMS}, 1))); page.addView(permission); return;
        }
        long total = 0, income = 0, expense = 0; int balances = 0;
        for (int i = 0; i < banks.length(); i++) { JSONObject b = banks.optJSONObject(i); if (b == null) continue; Summary s = summarize(b); income += s.in; expense += s.out; if (s.balance != null) { total += s.balance; balances++; } }
        long[] currentMonth = totals(monthBounds(0)); income = currentMonth[0]; expense = currentMonth[1];
        LinearLayout hero = card(TEAL); hero.addView(label("جمع آخرین موجودی‌های شناسایی‌شده", 13, Color.rgb(193, 224, 212), false)); addSpace(hero, 8);
        hero.addView(label(balances == 0 ? "نامشخص" : money(total), 24, Color.WHITE, true)); addSpace(hero, 18);
        hero.addView(label("واریز این ماه  " + money(income), 15, Color.WHITE, true)); addSpace(hero, 8); hero.addView(label("برداشت این ماه  " + money(expense), 15, Color.WHITE, true)); page.addView(hero);
        addSpace(page, 12); page.addView(button(getPreferences(0).getBoolean("hide_amounts", false) ? "نمایش مبلغ‌ها" : "مخفی کردن مبلغ‌ها", false, () -> { getPreferences(0).edit().putBoolean("hide_amounts", !getPreferences(0).getBoolean("hide_amounts", false)).apply(); dashboard(); }));
        addSpace(page, 12); page.addView(button("مشاهده پیامک‌های نیازمند بررسی", false, () -> transactions("", true))); addSpace(page, 22);
        page.addView(label("بانک‌های من", 19, INK, true)); addSpace(page, 12);
        if (banks.length() == 0) { LinearLayout empty = card(Color.WHITE); empty.addView(label("هنوز بانکی اضافه نشده است", 16, INK, true)); addSpace(empty, 7); empty.addView(label("بانک و فرستنده‌های پیامکی آن را انتخاب کنید.", 14, MUTED, false)); page.addView(empty); addSpace(page, 12); }
        for (int i = 0; i < banks.length(); i++) { JSONObject bank = banks.optJSONObject(i); if (bank == null) continue; final int index = i; Summary s = summarize(bank); LinearLayout item = card(Color.WHITE);
            item.addView(label(bank.optString("name"), 18, INK, true)); addSpace(item, 8); item.addView(label("آخرین موجودی  " + money(s.balance), 16, TEAL, true)); addSpace(item, 8);
            item.addView(label("واریز  " + money(s.in) + "     برداشت  " + money(s.out), 13, MUTED, false)); addSpace(item, 8);
            item.addView(label(s.items.size() + " پیامک  ·  " + s.unknown + " بررسی‌نشده", 12, MUTED, false)); item.setOnClickListener(v -> bankDetails(index)); page.addView(item); addSpace(page, 12);
        }
        page.addView(button("گزارش ماهانه و بودجه", false, () -> monthlyReport())); addSpace(page, 10); page.addView(button("خروجی CSV تراکنش‌ها", false, () -> exportCsv())); addSpace(page, 10); page.addView(button("+  افزودن بانک", true, () -> editBank(-1))); addSpace(page, 10); page.addView(button("به‌روزرسانی پیامک‌ها", false, () -> refresh()));
    }
    private void settings() {
        root(); page.addView(label("تنظیمات", 24, INK, true)); addSpace(page, 15);
        boolean toman = getPreferences(0).getBoolean("show_toman", false);
        page.addView(button("واحد نمایش: " + (toman ? "تومان" : "ریال"), false, () -> { getPreferences(0).edit().putBoolean("show_toman", !toman).apply(); settings(); }));
        addSpace(page, 10); page.addView(button("خروجی CSV", false, () -> exportCsv()));
        addSpace(page, 10); page.addView(button("ذخیره نسخه پشتیبان", false, () -> backupFile(true)));
        addSpace(page, 10); page.addView(button("بازیابی نسخه پشتیبان", false, () -> backupFile(false)));
        addSpace(page, 12); page.addView(label("پیامک‌ها و تنظیمات روی گوشی پردازش می‌شوند.", 14, MUTED, false));
    }
    private void accounts() {
        activeTab = 3; root(); page.addView(label("بانک‌ها و حساب‌ها", 24, INK, true)); addSpace(page, 14);
        if (banks.length() == 0) page.addView(label("بانکی اضافه نشده است.", 15, MUTED, false));
        for (int i = 0; i < banks.length(); i++) { JSONObject bank = banks.optJSONObject(i); if (bank == null) continue; final int index = i; Summary summary = summarize(bank);
            LinearLayout item = card(Color.WHITE); item.addView(label(bank.optString("name"), 17, INK, true)); addSpace(item, 8); item.addView(label("آخرین موجودی  " + money(summary.balance), 15, TEAL, true)); item.setOnClickListener(v -> bankDetails(index)); page.addView(item); addSpace(page, 10);
        }
        page.addView(button("+ افزودن بانک", true, () -> editBank(-1))); addSpace(page, 10); page.addView(button("به‌روزرسانی پیامک‌ها", false, () -> refresh()));
    }
    private void transactions(String query, boolean unknownOnly) {
        activeTab = 1; root(); page.addView(label("تراکنش‌ها", 24, INK, true)); addSpace(page, 14);
        EditText search = new EditText(this); search.setSingleLine(true); search.setHint("جست‌وجو در پیامک، دسته یا یادداشت"); search.setText(query); page.addView(search);
        page.addView(button("جست‌وجو", false, () -> transactions(search.getText().toString().trim(), unknownOnly))); addSpace(page, 8);
        page.addView(button("انتقال‌های احتمالی بین حساب‌ها", false, () -> transferSuggestions())); addSpace(page, 8);
        page.addView(button(unknownOnly ? "نمایش همه تراکنش‌ها" : "فقط نیازمند بررسی", false, () -> transactions(query, !unknownOnly))); addSpace(page, 14);
        int shown = 0; String lastDay = "";
        android.icu.text.DateFormat day = new android.icu.text.SimpleDateFormat("yyyy/MM/dd", new android.icu.util.ULocale("fa_IR@calendar=persian"));
        for (Message message : messages) { int bankIndex = -1; JSONObject bank = null;
            for (int i = 0; i < banks.length(); i++) { JSONObject candidate = banks.optJSONObject(i); if (candidate != null && senders(candidate).contains(message.sender)) { bankIndex = i; bank = candidate; break; } }
            if (bank == null || (unknownOnly && message.parsed.direction != 0) || (!query.isEmpty() && !(message.body.contains(query) || message.category.contains(query) || message.note.contains(query) || bank.optString("name").contains(query)))) continue;
            String dayText = day.format(new java.util.Date(message.date)); if (!dayText.equals(lastDay)) { page.addView(label(dayText, 13, MUTED, true)); addSpace(page, 8); lastDay = dayText; }
            final int index = bankIndex; LinearLayout item = card(Color.WHITE); String kind = message.internal ? "انتقال داخلی" : message.parsed.direction == 1 ? "واریز" : message.parsed.direction == -1 ? "برداشت" : "نیازمند بررسی";
            item.addView(label(kind + (message.parsed.amount == null ? "" : "  ·  " + money(message.parsed.amount)), 16, TEAL, true)); addSpace(item, 7);
            item.addView(label(bank.optString("name") + "  ·  " + message.category, 13, MUTED, false)); item.setOnClickListener(v -> editMessage(index, message)); page.addView(item); addSpace(page, 8); shown++;
        }
        if (shown == 0) page.addView(label("تراکنشی با این شرایط پیدا نشد.", 15, MUTED, false));
    }
    private int messageBankIndex(Message message) {
        for (int i = 0; i < banks.length(); i++) { JSONObject bank = banks.optJSONObject(i); if (bank != null && senders(bank).contains(message.sender)) return i; }
        return -1;
    }
    private void transferSuggestions() {
        activeTab = 1; root(); page.addView(label("انتقال‌های احتمالی", 23, INK, true)); addSpace(page, 10);
        page.addView(label("پیامک‌ها را بررسی کنید. تأیید شما هر دو تراکنش را از مجموع واریز و برداشت حذف می‌کند.", 14, MUTED, false)); addSpace(page, 14);
        int count = 0;
        for (Message debit : messages) {
            int source = messageBankIndex(debit); if (source < 0 || debit.internal || debit.parsed.direction != -1 || debit.parsed.amount == null) continue;
            for (Message credit : messages) {
                if (credit.date < debit.date - 86400000L) break;
                if (credit.date > debit.date + 86400000L) continue;
                int destination = messageBankIndex(credit);
                if (destination < 0 || destination == source || credit.internal || credit.parsed.direction != 1 || credit.parsed.amount == null || !debit.parsed.amount.equals(credit.parsed.amount) || Math.abs(debit.date - credit.date) > 86400000L) continue;
                LinearLayout item = card(Color.WHITE); item.addView(label(money(debit.parsed.amount), 17, TEAL, true)); addSpace(item, 6);
                item.addView(label(banks.optJSONObject(source).optString("name") + " ← " + banks.optJSONObject(destination).optString("name"), 14, INK, true)); addSpace(item, 6);
                item.addView(label(debit.body + "\n\n" + credit.body, 13, MUTED, false)); addSpace(item, 10);
                item.addView(button("تأیید انتقال داخلی", false, () -> new AlertDialog.Builder(this).setMessage("این دو تراکنش انتقال بین حساب‌های خودتان هستند؟").setNegativeButton("انصراف", null).setPositiveButton("تأیید", (dialog, which) -> {
                    try { SharedPreferences.Editor edit = getPreferences(0).edit(); saveInternal(edit, debit); saveInternal(edit, credit); if (!edit.commit()) throw new java.io.IOException(); applyCorrection(debit); applyCorrection(credit); transferSuggestions(); } catch (Exception e) { Toast.makeText(this, "ثبت انتقال انجام نشد", Toast.LENGTH_LONG).show(); }
                }).show())); page.addView(item); addSpace(page, 10); count++;
                if (count >= 100) break;
            }
            if (count >= 100) break;
        }
        if (count == 0) page.addView(label("انتقال احتمالی پیدا نشد.", 15, MUTED, false));
    }
    private void saveInternal(SharedPreferences.Editor edit, Message message) throws Exception {
        JSONObject correction = new JSONObject(); correction.put("amount", message.parsed.amount); correction.put("direction", message.parsed.direction); correction.put("internal", true); correction.put("category", message.category); correction.put("note", message.note);
        edit.putString("correction_" + fingerprint(message), correction.toString()).remove("message_" + message.id);
    }
    private void bankDetails(int index) { bankDetails(index, ""); }
    private void bankDetails(int index, String query) {
        JSONObject bank = banks.optJSONObject(index); if (bank == null) return; Summary summary = summarize(bank); root();
        page.addView(button("‹  بازگشت", false, () -> dashboard())); addSpace(page, 18); page.addView(label(bank.optString("name"), 25, INK, true)); addSpace(page, 12);
        LinearLayout hero = card(TEAL); hero.addView(label("آخرین موجودی شناسایی‌شده", 13, Color.WHITE, false)); addSpace(hero, 8); hero.addView(label(money(summary.balance), 23, Color.WHITE, true)); page.addView(hero); addSpace(page, 12);
        JSONArray accounts = bank.optJSONArray("accounts");
        if (accounts != null && accounts.length() > 0) { addSpace(page, 12); page.addView(label("حساب‌های این بانک", 17, INK, true)); addSpace(page, 8);
            for (int i = 0; i < accounts.length(); i++) { JSONObject account = accounts.optJSONObject(i); if (account != null) { page.addView(label(account.optString("name") + "  ·  " + money(accountBalance(summary.items, accounts, i)), 14, INK, false)); addSpace(page, 6); } }
            page.addView(label("جمع فقط شامل حساب‌هایی است که موجودی آن‌ها شناسایی شده است.", 12, MUTED, false)); addSpace(page, 10);
        }
        page.addView(button("مدیریت حساب‌های بانک", false, () -> manageAccounts(index))); addSpace(page, 10);
        page.addView(button("ویرایش بانک و فرستنده‌ها", false, () -> editBank(index))); addSpace(page, 10);
        page.addView(button("حذف بانک", false, () -> new AlertDialog.Builder(this).setMessage("این بانک از فهرست حذف شود؟").setPositiveButton("حذف", (d, w) -> { banks.remove(index); save(); dashboard(); }).setNegativeButton("انصراف", null).show()));
        addSpace(page, 20);
        EditText search = new EditText(this); search.setSingleLine(true); search.setHint("جست‌وجو در پیامک، دسته یا یادداشت"); search.setText(query); page.addView(search);
        page.addView(button("جست‌وجو", false, () -> bankDetails(index, search.getText().toString().trim()))); addSpace(page, 12);
        page.addView(label("پیامک‌های بانک", 18, INK, true)); addSpace(page, 10);
        if (summary.items.isEmpty()) page.addView(label("پیامکی از فرستنده‌های انتخاب‌شده پیدا نشد.", 14, MUTED, false));
        SimpleDateFormat date = new SimpleDateFormat("yyyy/MM/dd  HH:mm", new Locale("fa"));
        for (Message m : summary.items) { if (!query.isEmpty() && !(m.body.contains(query) || m.sender.contains(query) || m.category.contains(query) || m.note.contains(query))) continue; LinearLayout item = card(Color.WHITE); String kind = m.internal ? "انتقال داخلی" : m.parsed.direction == 1 ? "واریز" : m.parsed.direction == -1 ? "برداشت" : "نیازمند بررسی";
            item.addView(label(kind + (m.parsed.amount == null ? "" : "  ·  " + money(m.parsed.amount)), 15, m.parsed.direction == 0 ? MUTED : TEAL, true)); addSpace(item, 7);
            item.addView(label(m.sender + "  ·  " + date.format(m.date) + "  ·  " + m.category, 12, MUTED, false)); addSpace(item, 8); item.addView(label(m.body, 13, INK, false)); if (!m.note.isEmpty()) { addSpace(item, 6); item.addView(label(m.note, 13, MUTED, false)); } item.setOnClickListener(v -> editMessage(index, m)); page.addView(item); addSpace(page, 9);
        }
    }
    private long[] monthBounds(int offset) {
        android.icu.util.Calendar calendar = android.icu.util.Calendar.getInstance(new android.icu.util.ULocale("fa_IR@calendar=persian"));
        calendar.set(android.icu.util.Calendar.DAY_OF_MONTH, 1);
        calendar.set(android.icu.util.Calendar.HOUR_OF_DAY, 0); calendar.set(android.icu.util.Calendar.MINUTE, 0);
        calendar.set(android.icu.util.Calendar.SECOND, 0); calendar.set(android.icu.util.Calendar.MILLISECOND, 0);
        calendar.add(android.icu.util.Calendar.MONTH, offset); long start = calendar.getTimeInMillis();
        calendar.add(android.icu.util.Calendar.MONTH, 1); return new long[]{start, calendar.getTimeInMillis()};
    }
    private long[] totals(long[] bounds) {
        long[] sums = new long[2];
        for (int i = 0; i < banks.length(); i++) {
            JSONObject bank = banks.optJSONObject(i); if (bank == null) continue;
            for (Message m : summarize(bank).items) {
                if (m.date < bounds[0] || m.date >= bounds[1] || m.internal || m.parsed.amount == null) continue;
                if (m.parsed.direction == 1) sums[0] += m.parsed.amount;
                if (m.parsed.direction == -1) sums[1] += m.parsed.amount;
            }
        }
        return sums;
    }
    private void monthlyReport() {
        activeTab = 2; root(); page.addView(button("‹  بازگشت", false, () -> dashboard())); addSpace(page, 18);
        page.addView(label("گزارش ماه شمسی", 24, INK, true)); addSpace(page, 16);
        long[] current = totals(monthBounds(0)), previous = totals(monthBounds(-1));
        LinearLayout info = card(Color.WHITE);
        info.addView(label("این ماه", 18, INK, true)); addSpace(info, 8);
        info.addView(label("واریز  " + money(current[0]) + "\nبرداشت  " + money(current[1]), 15, TEAL, true)); addSpace(info, 12);
        info.addView(label("ماه قبل\nواریز  " + money(previous[0]) + "\nبرداشت  " + money(previous[1]), 14, MUTED, false)); page.addView(info); addSpace(page, 12);
        long budget = getPreferences(0).getLong("monthly_budget", 0);
        page.addView(label(budget == 0 ? "بودجه ماهانه تعیین نشده است" : "بودجه ماهانه  " + money(budget) + "\n" + (current[1] >= budget ? "سقف بودجه تمام شده" : "باقی‌مانده  " + money(budget - current[1])), 15, INK, true));
        if (budget > 0) { addSpace(page, 10); ProgressBar progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal); progress.setMax(100); progress.setProgress((int) Math.min(100, Math.round(100.0 * current[1] / budget))); page.addView(progress); }
        addSpace(page, 18); page.addView(label("هزینه این ماه به تفکیک بانک", 17, INK, true)); addSpace(page, 8);
        long[] bounds = monthBounds(0);
        java.util.Map<String, Long> categories = new java.util.TreeMap<>();
        for (int i = 0; i < banks.length(); i++) { JSONObject bank = banks.optJSONObject(i); if (bank == null) continue; long bankExpense = 0;
            for (Message message : summarize(bank).items) { if (message.date < bounds[0] || message.date >= bounds[1] || message.internal || message.parsed.direction != -1 || message.parsed.amount == null) continue;
                bankExpense += message.parsed.amount; Long before = categories.get(message.category); categories.put(message.category, (before == null ? 0 : before) + message.parsed.amount);
            }
            page.addView(label(bank.optString("name") + "  ·  " + money(bankExpense), 14, INK, false)); addSpace(page, 6);
        }
        addSpace(page, 10); page.addView(label("دسته‌های هزینه", 17, INK, true)); addSpace(page, 8);
        if (categories.isEmpty()) page.addView(label("هزینه‌ای برای این ماه ثبت نشده است.", 14, MUTED, false));
        for (java.util.Map.Entry<String, Long> category : categories.entrySet()) { page.addView(label(category.getKey() + "  ·  " + money(category.getValue()), 14, INK, false)); addSpace(page, 6); }
        addSpace(page, 12); page.addView(button("تنظیم بودجه ماهانه", false, () -> {
            EditText field = new EditText(this); field.setInputType(android.text.InputType.TYPE_CLASS_NUMBER); field.setHint("سقف بودجه به ریال، صفر برای حذف"); if (budget != 0) field.setText(String.valueOf(budget));
            AlertDialog dialog = new AlertDialog.Builder(this).setTitle("بودجه ماهانه").setView(field).setNegativeButton("انصراف", null).setPositiveButton("ذخیره", null).create();
            dialog.setOnShowListener(v -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(w -> { try { long value = Long.parseLong(field.getText().toString()); if (value < 0) throw new NumberFormatException(); getPreferences(0).edit().putLong("monthly_budget", value).apply(); dialog.dismiss(); monthlyReport(); } catch (NumberFormatException e) { field.setError("مبلغ معتبر وارد کنید"); } })); dialog.show();
        }));
    }
    private void exportCsv() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("text/csv").putExtra(Intent.EXTRA_TITLE, "hesabnama.csv"); startActivityForResult(intent, 44);
    }
    private String csv(String text) { return "\"" + text.replace("\"", "\"\"") + "\""; }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        if (request == 45) { writeBackup(data.getData()); return; }
        if (request == 46) { readBackup(data.getData()); return; }
        if (request != 44) return;
        try (OutputStream out = getContentResolver().openOutputStream(data.getData())) {
            if (out == null) throw new java.io.IOException();
            StringBuilder rows = new StringBuilder("\ufeffبانک,تاریخ,فرستنده,نوع,مبلغ ریال,دسته,یادداشت,متن پیامک\r\n");
            SimpleDateFormat date = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US);
            for (int i = 0; i < banks.length(); i++) { JSONObject bank = banks.optJSONObject(i); if (bank == null) continue;
                for (Message m : summarize(bank).items) { String kind = m.internal ? "انتقال داخلی" : m.parsed.direction == 1 ? "واریز" : m.parsed.direction == -1 ? "برداشت" : "نامشخص";
                    rows.append(csv(bank.optString("name"))).append(',').append(csv(date.format(m.date))).append(',').append(csv(m.sender)).append(',').append(csv(kind)).append(',').append(m.parsed.amount == null ? "" : m.parsed.amount).append(',').append(csv(m.category)).append(',').append(csv(m.note)).append(',').append(csv(m.body)).append("\r\n");
                }
            }
            out.write(rows.toString().getBytes(StandardCharsets.UTF_8)); Toast.makeText(this, "خروجی ذخیره شد", Toast.LENGTH_LONG).show();
        } catch (Exception e) { Toast.makeText(this, "ذخیره خروجی انجام نشد", Toast.LENGTH_LONG).show(); }
    }
    private String fingerprint(Message m) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        digest.update(m.sender.getBytes(StandardCharsets.UTF_8)); digest.update((byte) 0);
        digest.update(Long.toString(m.date).getBytes(StandardCharsets.UTF_8)); digest.update((byte) 0);
        byte[] bytes = digest.digest(m.body.getBytes(StandardCharsets.UTF_8));
        StringBuilder text = new StringBuilder(); for (byte value : bytes) text.append(String.format(Locale.US, "%02x", value & 255)); return text.toString();
    }
    private void backupFile(boolean save) {
        Intent intent = new Intent(save ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(save ? "application/octet-stream" : "*/*");
        if (save) intent.putExtra(Intent.EXTRA_TITLE, "hesabnama-backup.hnb"); startActivityForResult(intent, save ? 45 : 46);
    }
    private void requestBackupPassword(boolean confirm, java.util.function.Consumer<char[]> callback) {
        LinearLayout form = column(); pad(form, 20, 10, 20, 10);
        EditText first = new EditText(this); first.setHint("رمز فایل پشتیبان"); first.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD); form.addView(first);
        EditText second = new EditText(this); if (confirm) { second.setHint("تکرار رمز"); second.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD); form.addView(second); }
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(confirm ? "رمزگذاری پشتیبان" : "بازکردن پشتیبان").setView(form).setNegativeButton("انصراف", null).setPositiveButton("ادامه", null).create();
        dialog.setOnShowListener(v -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(w -> {
            String value = first.getText().toString();
            if (value.isEmpty() || (confirm && value.length() < 8)) { first.setError(confirm ? "حداقل ۸ کاراکتر وارد کنید" : "رمز را وارد کنید"); return; }
            if (confirm && !value.equals(second.getText().toString())) { second.setError("رمزها یکسان نیستند"); return; }
            char[] password = value.toCharArray(); first.setText(""); second.setText(""); dialog.dismiss(); callback.accept(password);
        })); dialog.show();
    }
    private void writeBackup(android.net.Uri uri) {
        requestBackupPassword(true, password -> writeEncryptedBackup(uri, password));
    }
    private void writeEncryptedBackup(android.net.Uri uri, char[] password) {
        try {
            JSONObject backup = new JSONObject(); backup.put("version", 1); backup.put("banks", banks);
            backup.put("monthly_budget", getPreferences(0).getLong("monthly_budget", 0));
            backup.put("show_toman", getPreferences(0).getBoolean("show_toman", false));
            JSONObject corrections = new JSONObject();
            SharedPreferences prefs = getPreferences(0);
            for (java.util.Map.Entry<String, ?> entry : prefs.getAll().entrySet()) if (entry.getKey().startsWith("correction_")) corrections.put(entry.getKey().substring(11), new JSONObject((String) entry.getValue()));
            for (Message message : messages) { String saved = prefs.getString("message_" + message.id, ""); if (!saved.isEmpty() && !corrections.has(fingerprint(message))) corrections.put(fingerprint(message), new JSONObject(saved)); }
            backup.put("corrections", corrections);
            try (OutputStream out = getContentResolver().openOutputStream(uri)) { if (out == null) throw new java.io.IOException(); out.write(BackupCrypto.encrypt(backup.toString().getBytes(StandardCharsets.UTF_8), password)); }
            Toast.makeText(this, "نسخه پشتیبان رمزگذاری و ذخیره شد", Toast.LENGTH_LONG).show();
        } catch (Exception e) { Toast.makeText(this, "ذخیره نسخه پشتیبان انجام نشد", Toast.LENGTH_LONG).show(); }
        finally { java.util.Arrays.fill(password, '\0'); }
    }
    private void readBackup(android.net.Uri uri) {
        try (InputStream input = getContentResolver().openInputStream(uri); ByteArrayOutputStream buffer = new ByteArrayOutputStream()) {
            if (input == null) throw new java.io.IOException(); byte[] chunk = new byte[8192]; int count;
            while ((count = input.read(chunk)) != -1) { if (buffer.size() + count > 10 * 1024 * 1024) throw new java.io.IOException(); buffer.write(chunk, 0, count); }
            byte[] data = buffer.toByteArray();
            if (BackupCrypto.isEncrypted(data)) {
                requestBackupPassword(false, password -> { try { restoreBackup(BackupCrypto.decrypt(data, password)); } catch (Exception e) { Toast.makeText(this, "رمز اشتباه است یا فایل آسیب دیده است", Toast.LENGTH_LONG).show(); } finally { java.util.Arrays.fill(password, '\0'); } });
            } else restoreBackup(data);
        } catch (Exception e) { Toast.makeText(this, "فایل پشتیبان معتبر نیست", Toast.LENGTH_LONG).show(); }
    }
    private void restoreBackup(byte[] data) {
        try {
            JSONObject backup = new JSONObject(new String(data, StandardCharsets.UTF_8));
            if (backup.getInt("version") != 1) throw new IllegalArgumentException();
            JSONArray restoredBanks = backup.getJSONArray("banks"); JSONObject corrections = backup.getJSONObject("corrections");
            java.util.Iterator<String> correctionKeys = corrections.keys();
            while (correctionKeys.hasNext()) { String key = correctionKeys.next(); if (!key.matches("[0-9a-f]{64}")) throw new IllegalArgumentException(); JSONObject correction = corrections.getJSONObject(key); int direction = correction.optInt("direction", 0); if (direction < -1 || direction > 1 || (correction.has("amount") && correction.getLong("amount") < 0)) throw new IllegalArgumentException(); }
            for (int i = 0; i < restoredBanks.length(); i++) { JSONObject bank = restoredBanks.getJSONObject(i); if (bank.optString("name").trim().isEmpty() || senders(bank).isEmpty()) throw new IllegalArgumentException(); }
            new AlertDialog.Builder(this).setTitle("بازیابی نسخه پشتیبان").setMessage("بانک‌ها و اصلاحات فعلی با اطلاعات فایل جایگزین می‌شوند. ادامه می‌دهید؟").setNegativeButton("انصراف", null).setPositiveButton("بازیابی", (dialog, which) -> {
                try {
                    SharedPreferences prefs = getPreferences(0); SharedPreferences.Editor edit = prefs.edit();
                    for (String key : prefs.getAll().keySet()) if (key.startsWith("message_") || key.startsWith("correction_")) edit.remove(key);
                    java.util.Iterator<String> keys = corrections.keys(); while (keys.hasNext()) { String key = keys.next(); edit.putString("correction_" + key, corrections.getJSONObject(key).toString()); }
                    int matched = 0;
                    for (Message message : messages) if (corrections.has(fingerprint(message))) matched++;
                    edit.putString("banks", restoredBanks.toString()); edit.putLong("monthly_budget", Math.max(0, backup.optLong("monthly_budget", 0))); edit.putBoolean("show_toman", backup.optBoolean("show_toman", false));
                    if (!edit.commit()) throw new java.io.IOException(); banks = restoredBanks; refresh();
                    Toast.makeText(this, "بازیابی شد؛ " + matched + " اصلاح با پیامک‌ها تطبیق یافت", Toast.LENGTH_LONG).show();
                } catch (Exception e) { Toast.makeText(this, "بازیابی انجام نشد", Toast.LENGTH_LONG).show(); }
            }).show();
        } catch (Exception e) { Toast.makeText(this, "فایل پشتیبان معتبر نیست", Toast.LENGTH_LONG).show(); }
    }
    private void applyCorrection(Message m) {
        String data = "";
        try { data = getPreferences(0).getString("correction_" + fingerprint(m), ""); } catch (Exception ignored) { }
        if (data.isEmpty()) data = getPreferences(0).getString("message_" + m.id, "");
        m.category = "دسته‌بندی نشده"; m.note = "";
        if (data.isEmpty()) return;
        try {
            JSONObject saved = new JSONObject(data);
            m.category = saved.optString("category", m.category); m.note = saved.optString("note", "");
            m.internal = saved.optBoolean("internal", false);
            m.parsed.amount = saved.has("amount") ? saved.getLong("amount") : null; m.parsed.direction = saved.optInt("direction", 0);
        } catch (Exception ignored) { }
    }
    private void editMessage(int index, Message m) {
        LinearLayout form = column(); pad(form, 20, 10, 20, 10);
        EditText amount = new EditText(this); amount.setHint("مبلغ به ریال"); amount.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        if (m.parsed.amount != null) amount.setText(String.valueOf(m.parsed.amount)); form.addView(amount);
        String[] kinds = {"نامشخص", "واریز", "برداشت", "انتقال داخلی"}; Spinner kind = new Spinner(this);
        kind.setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item, kinds));
        kind.setSelection(m.internal ? 3 : m.parsed.direction == 1 ? 1 : m.parsed.direction == -1 ? 2 : 0); form.addView(kind);
        String[] categories = {"دسته‌بندی نشده", "خوراک", "خرید", "حمل‌ونقل", "قبوض", "حقوق", "پس‌انداز", "سایر"}; Spinner category = new Spinner(this);
        category.setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item, categories));
        for (int i = 0; i < categories.length; i++) if (categories[i].equals(m.category)) category.setSelection(i);
        form.addView(category); EditText note = new EditText(this); note.setHint("یادداشت"); note.setText(m.note); form.addView(note);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("اصلاح تراکنش").setView(form).setNegativeButton("انصراف", null).setPositiveButton("ذخیره", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String value = amount.getText().toString().trim(); int selected = kind.getSelectedItemPosition();
            if (value.isEmpty() && selected != 0) { amount.setError("مبلغ را وارد کنید"); return; }
            try {
                JSONObject corrected = new JSONObject();
                if (!value.isEmpty()) { long n = Long.parseLong(value); corrected.put("amount", n); }
                corrected.put("direction", selected == 1 ? 1 : selected == 2 ? -1 : 0);
                corrected.put("internal", selected == 3); corrected.put("category", category.getSelectedItem().toString()); corrected.put("note", note.getText().toString());
                getPreferences(0).edit().putString("correction_" + fingerprint(m), corrected.toString()).remove("message_" + m.id).apply(); applyCorrection(m); dialog.dismiss(); bankDetails(index);
            } catch (Exception e) { amount.setError("مبلغ معتبر وارد کنید"); }
        })); dialog.show();
    }
    private void manageAccounts(int index) {
        JSONObject bank = banks.optJSONObject(index); if (bank == null) return;
        JSONArray accounts = bank.optJSONArray("accounts"); if (accounts == null) accounts = new JSONArray(); final JSONArray list = accounts;
        root(); page.addView(button("‹ بازگشت", false, () -> bankDetails(index))); addSpace(page, 16); page.addView(label("حساب‌های " + bank.optString("name"), 22, INK, true)); addSpace(page, 8);
        page.addView(label("برای هر حساب بخشی از شماره آن را که در پیامک آمده وارد کنید. شناسه‌ها باید متفاوت باشند.", 14, MUTED, false)); addSpace(page, 14);
        for (int i = 0; i < list.length(); i++) { JSONObject account = list.optJSONObject(i); if (account == null) continue; final int position = i;
            LinearLayout item = card(Color.WHITE); item.addView(label(account.optString("name") + "  ·  " + account.optString("marker"), 16, INK, true)); addSpace(item, 8);
            item.addView(button("حذف حساب", false, () -> new AlertDialog.Builder(this).setMessage("این حساب از فهرست حذف شود؟").setNegativeButton("انصراف", null).setPositiveButton("حذف", (d, w) -> { list.remove(position); try { bank.put("accounts", list); save(); manageAccounts(index); } catch (Exception ignored) { } }).show())); page.addView(item); addSpace(page, 10);
        }
        page.addView(button("+ افزودن حساب", true, () -> {
            LinearLayout form = column(); pad(form, 20, 10, 20, 10); EditText name = new EditText(this); name.setHint("نام حساب"); form.addView(name);
            EditText marker = new EditText(this); marker.setHint("شناسه موجود در پیامک، مثلاً چهار رقم حساب"); form.addView(marker);
            AlertDialog dialog = new AlertDialog.Builder(this).setTitle("افزودن حساب").setView(form).setNegativeButton("انصراف", null).setPositiveButton("ذخیره", null).create();
            dialog.setOnShowListener(v -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(w -> {
                String n = name.getText().toString().trim(), m = marker.getText().toString().trim(), normalized = normalizeIdentifier(m);
                if (n.isEmpty() || normalized.length() < 4) { marker.setError("نام و شناسه حداقل چهار کاراکتری لازم است"); return; }
                for (int i = 0; i < list.length(); i++) { JSONObject existing = list.optJSONObject(i); if (existing == null) continue; String other = normalizeIdentifier(existing.optString("marker")); if (other.contains(normalized) || normalized.contains(other)) { marker.setError("شناسه با حساب دیگری هم‌پوشانی دارد"); return; } }
                try { JSONObject account = new JSONObject(); account.put("name", n); account.put("marker", m); list.put(account); bank.put("accounts", list); save(); dialog.dismiss(); manageAccounts(index); } catch (Exception ignored) { }
            })); dialog.show();
        }));
    }
    private void editBank(int index) {
        JSONObject old = index < 0 ? null : banks.optJSONObject(index); Set<String> selected = old == null ? new HashSet<>() : senders(old);
        TreeSet<String> all = new TreeSet<>(selected); for (Message m : messages) all.add(m.sender); String[] choices = all.toArray(new String[0]);
        root(); page.addView(button("‹  بازگشت", false, () -> dashboard())); addSpace(page, 18); page.addView(label(old == null ? "افزودن بانک" : "ویرایش بانک", 24, INK, true)); addSpace(page, 8);
        page.addView(label("نام بانک و همه فرستنده‌های مرتبط را انتخاب کنید.", 14, MUTED, false)); addSpace(page, 18);
        EditText name = new EditText(this); name.setSingleLine(true); name.setHint("نام بانک، برای مثال ملت"); name.setTextColor(INK); name.setTextSize(16); pad(name, 16, 12, 16, 12); name.setBackground(background(Color.WHITE, 14)); if (old != null) name.setText(old.optString("name")); page.addView(name); addSpace(page, 12);
        TextView chosen = label("", 14, TEAL, true); Runnable update = () -> chosen.setText("فرستنده‌های انتخاب‌شده: " + selected.size() + (selected.isEmpty() ? "" : "\n" + android.text.TextUtils.join("، ", selected))); update.run();
        page.addView(button("انتخاب فرستنده‌های پیامکی", false, () -> { boolean[] checked = new boolean[choices.length]; for (int i = 0; i < choices.length; i++) checked[i] = selected.contains(choices[i]);
            new AlertDialog.Builder(this).setTitle("انتخاب یک یا چند فرستنده").setMultiChoiceItems(choices, checked, (dialog, which, isChecked) -> { if (isChecked) selected.add(choices[which]); else selected.remove(choices[which]); }).setPositiveButton("تأیید", (d, w) -> update.run()).show(); })); addSpace(page, 10); page.addView(chosen); addSpace(page, 20);
        page.addView(button("ذخیره بانک", true, () -> { String title = name.getText().toString().trim(); if (title.isEmpty() || selected.isEmpty()) { Toast.makeText(this, "نام بانک و حداقل یک فرستنده را انتخاب کنید", Toast.LENGTH_LONG).show(); return; }
            for (int i = 0; i < banks.length(); i++) { if (i == index) continue; JSONObject other = banks.optJSONObject(i); if (other == null) continue; for (String sender : senders(other)) if (selected.contains(sender)) { Toast.makeText(this, "فرستنده «" + sender + "» به بانک دیگری اختصاص دارد", Toast.LENGTH_LONG).show(); return; } }
            try { JSONObject bank = new JSONObject(); bank.put("name", title); bank.put("senders", new JSONArray(selected)); if (old != null && old.has("accounts")) bank.put("accounts", old.getJSONArray("accounts")); if (index < 0) banks.put(bank); else banks.put(index, bank); save(); dashboard(); } catch (Exception e) { Toast.makeText(this, "ذخیره انجام نشد", Toast.LENGTH_SHORT).show(); }
        }));
    }
    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) { super.onRequestPermissionsResult(request, permissions, results); refresh(); }
}
