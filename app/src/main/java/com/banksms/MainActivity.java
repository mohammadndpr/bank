package com.banksms;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.provider.Telephony;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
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
    private final ArrayList<Message> messages = new ArrayList<>();

    static class Message { String sender, body; long date; SmsParser.Parsed parsed; }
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
    private String money(Long amount) { return amount == null ? "نامشخص" : NumberFormat.getIntegerInstance(new Locale("fa")).format(amount) + " ریال"; }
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
        try (Cursor cursor = getContentResolver().query(Telephony.Sms.Inbox.CONTENT_URI, new String[]{"address", "body", "date"}, null, null, "date DESC")) {
            if (cursor == null) return;
            while (cursor.moveToNext()) {
                String sender = cursor.getString(0), body = cursor.getString(1);
                if (sender == null || body == null) continue;
                Message m = new Message(); m.sender = sender; m.body = body; m.date = cursor.getLong(2); m.parsed = SmsParser.parse(body); messages.add(m);
            }
        } catch (SecurityException e) { Toast.makeText(this, "دسترسی به پیامک‌ها برقرار نیست", Toast.LENGTH_LONG).show(); }
    }
    private Summary summarize(JSONObject bank) {
        Summary s = new Summary(); Set<String> selected = senders(bank);
        for (Message m : messages) {
            if (!selected.contains(m.sender)) continue;
            s.items.add(m); SmsParser.Parsed p = m.parsed;
            if (s.balance == null && p.balance != null) s.balance = p.balance;
            if (p.direction == 1) s.in += p.amount;
            else if (p.direction == -1) s.out += p.amount;
            else s.unknown++;
        }
        return s;
    }
    private void refresh() { loadMessages(); dashboard(); }
    private void root() {
        ScrollView scroll = new ScrollView(this); scroll.setFillViewport(true); scroll.setBackgroundColor(BG);
        page = column(); pad(page, 20, 24, 20, 32); scroll.addView(page); setContentView(scroll);
    }
    private void dashboard() {
        root(); page.addView(label("حساب‌نما", 28, INK, true)); addSpace(page, 4);
        page.addView(label("نمای کلی دارایی و گردش حساب‌ها", 14, MUTED, false)); addSpace(page, 22);
        if (checkSelfPermission(Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) {
            LinearLayout permission = card(Color.WHITE); permission.addView(label("پیامک‌های بانکی را یک‌جا ببینید", 18, INK, true)); addSpace(permission, 8);
            permission.addView(label("برای انتخاب فرستنده‌ها و محاسبه گزارش، دسترسی خواندن پیامک لازم است.", 14, MUTED, false)); addSpace(permission, 16);
            permission.addView(button("اجازه دسترسی به پیامک", true, () -> requestPermissions(new String[]{Manifest.permission.READ_SMS}, 1))); page.addView(permission); return;
        }
        long total = 0, income = 0, expense = 0; int balances = 0;
        for (int i = 0; i < banks.length(); i++) { JSONObject b = banks.optJSONObject(i); if (b == null) continue; Summary s = summarize(b); income += s.in; expense += s.out; if (s.balance != null) { total += s.balance; balances++; } }
        LinearLayout hero = card(TEAL); hero.addView(label("جمع آخرین موجودی‌های شناسایی‌شده", 13, Color.rgb(193, 224, 212), false)); addSpace(hero, 8);
        hero.addView(label(balances == 0 ? "نامشخص" : money(total), 24, Color.WHITE, true)); addSpace(hero, 18);
        hero.addView(label("واریز  " + money(income), 15, Color.WHITE, true)); addSpace(hero, 8); hero.addView(label("برداشت  " + money(expense), 15, Color.WHITE, true)); page.addView(hero);
        addSpace(page, 12); page.addView(label("جمع گردش از پیامک‌های موجود محاسبه می‌شود.", 12, MUTED, false)); addSpace(page, 22);
        page.addView(label("بانک‌های من", 19, INK, true)); addSpace(page, 12);
        if (banks.length() == 0) { LinearLayout empty = card(Color.WHITE); empty.addView(label("هنوز بانکی اضافه نشده است", 16, INK, true)); addSpace(empty, 7); empty.addView(label("بانک و فرستنده‌های پیامکی آن را انتخاب کنید.", 14, MUTED, false)); page.addView(empty); addSpace(page, 12); }
        for (int i = 0; i < banks.length(); i++) { JSONObject bank = banks.optJSONObject(i); if (bank == null) continue; final int index = i; Summary s = summarize(bank); LinearLayout item = card(Color.WHITE);
            item.addView(label(bank.optString("name"), 18, INK, true)); addSpace(item, 8); item.addView(label("آخرین موجودی  " + money(s.balance), 16, TEAL, true)); addSpace(item, 8);
            item.addView(label("واریز  " + money(s.in) + "     برداشت  " + money(s.out), 13, MUTED, false)); addSpace(item, 8);
            item.addView(label(s.items.size() + " پیامک  ·  " + s.unknown + " بررسی‌نشده", 12, MUTED, false)); item.setOnClickListener(v -> bankDetails(index)); page.addView(item); addSpace(page, 12);
        }
        page.addView(button("+  افزودن بانک", true, () -> editBank(-1))); addSpace(page, 10); page.addView(button("به‌روزرسانی پیامک‌ها", false, () -> refresh()));
    }
    private void bankDetails(int index) {
        JSONObject bank = banks.optJSONObject(index); if (bank == null) return; Summary summary = summarize(bank); root();
        page.addView(button("‹  بازگشت", false, () -> dashboard())); addSpace(page, 18); page.addView(label(bank.optString("name"), 25, INK, true)); addSpace(page, 12);
        LinearLayout hero = card(TEAL); hero.addView(label("آخرین موجودی شناسایی‌شده", 13, Color.WHITE, false)); addSpace(hero, 8); hero.addView(label(money(summary.balance), 23, Color.WHITE, true)); page.addView(hero); addSpace(page, 12);
        page.addView(button("ویرایش بانک و فرستنده‌ها", false, () -> editBank(index))); addSpace(page, 10);
        page.addView(button("حذف بانک", false, () -> new AlertDialog.Builder(this).setMessage("این بانک از فهرست حذف شود؟").setPositiveButton("حذف", (d, w) -> { banks.remove(index); save(); dashboard(); }).setNegativeButton("انصراف", null).show()));
        addSpace(page, 20); page.addView(label("پیامک‌های بانک", 18, INK, true)); addSpace(page, 10);
        if (summary.items.isEmpty()) page.addView(label("پیامکی از فرستنده‌های انتخاب‌شده پیدا نشد.", 14, MUTED, false));
        SimpleDateFormat date = new SimpleDateFormat("yyyy/MM/dd  HH:mm", new Locale("fa"));
        for (Message m : summary.items) { LinearLayout item = card(Color.WHITE); String kind = m.parsed.direction == 1 ? "واریز" : m.parsed.direction == -1 ? "برداشت" : "نیازمند بررسی";
            item.addView(label(kind + (m.parsed.amount == null ? "" : "  ·  " + money(m.parsed.amount)), 15, m.parsed.direction == 0 ? MUTED : TEAL, true)); addSpace(item, 7);
            item.addView(label(m.sender + "  ·  " + date.format(m.date), 12, MUTED, false)); addSpace(item, 8); item.addView(label(m.body, 13, INK, false)); page.addView(item); addSpace(page, 9);
        }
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
            try { JSONObject bank = new JSONObject(); bank.put("name", title); bank.put("senders", new JSONArray(selected)); if (index < 0) banks.put(bank); else banks.put(index, bank); save(); dashboard(); } catch (Exception e) { Toast.makeText(this, "ذخیره انجام نشد", Toast.LENGTH_SHORT).show(); }
        }));
    }
    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) { super.onRequestPermissionsResult(request, permissions, results); refresh(); }
}
