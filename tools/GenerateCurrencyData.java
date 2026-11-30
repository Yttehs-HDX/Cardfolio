import java.util.Currency;
import java.util.Set;
import java.util.TreeSet;

public final class GenerateCurrencyData {
    public static void main(String[] args) {
        Set<String> codes = new TreeSet<>();
        for (Currency currency : Currency.getAvailableCurrencies()) {
            if (currency.getDefaultFractionDigits() >= 0) {
                codes.add(currency.getCurrencyCode());
            }
        }
        StringBuilder output = new StringBuilder();
        output.append("package com.shettydev.cardfolio.finance\n\n");
        output.append("internal val SUPPORTED_CURRENCY_CODES: Set<String> = setOf(\n");
        for (String code : codes) {
            output.append("    \"").append(code).append("\",\n");
        }
        output.append(")\n");
        System.out.print(output);
    }
}
