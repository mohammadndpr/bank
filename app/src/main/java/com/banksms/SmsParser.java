package com.banksms;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Extracts amounts in rials when the message gives an unambiguous hint. */
public final class SmsParser {
    private static final String NUMBER = "([0-9][0-9,٬]*)";
    private static final String BALANCE = "(?:مانده(?:\\s*حساب)?|موجودی(?:\\s*حساب)?|موجودي|balance|bal)";
    private static final Pattern BALANCE_PATTERN = Pattern.compile(BALANCE + "\\s*[:：=]?\\s*" + NUMBER, Pattern.CASE_INSENSITIVE);
    private static final Pattern SIGN_PATTERN = Pattern.compile("(?<![0-9/])([+\\-])\\s*" + NUMBER + "(?![0-9/])");
    private static final Pattern CREDIT = Pattern.compile("(?:واریز|بستانکار|افزایش موجودی|deposit|credit)\\s*[:：=]?\\s*" + NUMBER, Pattern.CASE_INSENSITIVE);
    private static final Pattern DEBIT = Pattern.compile("(?:برداشت|خرید|بدهکار|کسر|withdrawal|debit)\\s*[:：=]?\\s*" + NUMBER, Pattern.CASE_INSENSITIVE);
    private static final Pattern SUFFIX_SIGN = Pattern.compile("(?<![0-9/])" + NUMBER + "\\s*([+\\-])(?![0-9/])");

    public static final class Parsed {
        public Long balance;
        public Long amount;
        public int direction;
    }

    private static String normalize(String value) {
        String fa = "۰۱۲۳۴۵۶۷۸۹", ar = "٠١٢٣٤٥٦٧٨٩";
        for (int i = 0; i < 10; i++) {
            value = value.replace(fa.charAt(i), (char) ('0' + i));
            value = value.replace(ar.charAt(i), (char) ('0' + i));
        }
        return value.replace('ي', 'ی').replace('ك', 'ک').replace('−', '-').replace('－', '-').replace('＋', '+');
    }

    private static Long number(String value, boolean toman) {
        try {
            long n = Long.parseLong(value.replace(",", "").replace("٬", ""));
            return toman ? Math.multiplyExact(n, 10) : n;
        } catch (ArithmeticException | NumberFormatException e) { return null; }
    }

    public static Parsed parse(String raw) {
        Parsed result = new Parsed();
        if (raw == null) return result;
        String text = normalize(raw);
        boolean toman = text.contains("تومان") || text.toLowerCase().contains("toman");
        Matcher balance = BALANCE_PATTERN.matcher(text);
        String withoutBalance = text;
        if (balance.find()) {
            result.balance = number(balance.group(1), toman);
            withoutBalance = text.substring(0, balance.start()) + " " + text.substring(balance.end());
        }
        Matcher signed = SIGN_PATTERN.matcher(withoutBalance);
        if (signed.find()) {
            result.amount = number(signed.group(2), toman);
            result.direction = signed.group(1).equals("+") ? 1 : -1;
        } else {
            Matcher trailing = SUFFIX_SIGN.matcher(withoutBalance);
            Matcher credit = CREDIT.matcher(withoutBalance);
            Matcher debit = DEBIT.matcher(withoutBalance);
            if (trailing.find()) {
                result.amount = number(trailing.group(1), toman);
                result.direction = trailing.group(2).equals("+") ? 1 : -1;
            } else if (credit.find()) {
                result.amount = number(credit.group(1), toman);
                result.direction = 1;
            } else if (debit.find()) {
                result.amount = number(debit.group(1), toman);
                result.direction = -1;
            }
        }
        if (result.amount == null) result.direction = 0;
        return result;
    }
}
