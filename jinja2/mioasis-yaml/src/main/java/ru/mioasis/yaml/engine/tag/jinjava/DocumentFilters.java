package ru.mioasis.yaml.engine.tag.jinjava;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import com.hubspot.jinjava.Jinjava;
import com.hubspot.jinjava.interpret.JinjavaInterpreter;
import com.hubspot.jinjava.lib.filter.Filter;

/** Domain formatting only. Control flow and standard filters belong to Jinjava. */
public final class DocumentFilters {
    private DocumentFilters() {}

    public static void register(Jinjava engine) {
        engine.getGlobalContext().registerFilter(new Money());
        engine.getGlobalContext().registerFilter(new Date());
        engine.getGlobalContext().registerFilter(new NumberFormat());
    }

    private static String arg(String[] args, int index, String fallback) {
        return args.length > index && args[index] != null && !args[index].isBlank()
            ? args[index].replaceAll("^['\"]|['\"]$", "") : fallback;
    }

    private static BigDecimal decimal(Object value) {
        if (value == null) throw new IllegalArgumentException("FORMAT_NUMBER_NULL");
        try { return new BigDecimal(value.toString()); }
        catch (NumberFormatException ex) { throw new IllegalArgumentException("FORMAT_NUMBER_INVALID: " + value, ex); }
    }

    private static int scale(String[] args, int fallback) {
        int scale = Integer.parseInt(arg(args, 0, String.valueOf(fallback)));
        if (scale < 0 || scale > 12) throw new IllegalArgumentException("FORMAT_SCALE_INVALID");
        return scale;
    }

    private static final class Money implements Filter {
        public String getName() { return "format_money"; }
        public Object filter(Object value, JinjavaInterpreter interpreter, String... args) {
            int scale = scale(args, 2);
            return decimal(value).setScale(scale, RoundingMode.HALF_UP).toPlainString();
        }
    }

    private static final class NumberFormat implements Filter {
        public String getName() { return "format_number"; }
        public Object filter(Object value, JinjavaInterpreter interpreter, String... args) {
            int scale = scale(args, 2);
            return decimal(value).setScale(scale, RoundingMode.HALF_UP).toPlainString();
        }
    }

    private static final class Date implements Filter {
        public String getName() { return "format_date"; }
        public Object filter(Object value, JinjavaInterpreter interpreter, String... args) {
            if (value == null) throw new IllegalArgumentException("FORMAT_DATE_NULL");
            String pattern = arg(args, 0, "dd.MM.yyyy");
            DateTimeFormatter formatter = DateTimeFormatter.ofPattern(pattern, Locale.ROOT);
            try {
                if (value instanceof LocalDate date) return date.format(formatter);
                if (value instanceof LocalDateTime date) return date.format(formatter);
                if (value instanceof OffsetDateTime date) return date.format(formatter);
                String text = value.toString();
                if (text.matches("\\d{4}-\\d{2}-\\d{2}")) return LocalDate.parse(text).format(formatter);
                return OffsetDateTime.parse(text).format(formatter);
            } catch (RuntimeException e) {
                throw new IllegalArgumentException("FORMAT_DATE_INVALID: " + value, e);
            }
        }
    }
}
