package ru.mioasis.yaml.engine.utils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Обёртки данных, фиксирующие обращения к отсутствующим ключам и индексам.
 *
 * <p>Идея из LayoutProcessor: данные оборачиваются в {@link TrackingMap} /
 * {@link TrackingList}, Jinjava при обращении к несуществующему полю вызывает
 * {@code get}, путь запоминается, а после рендеринга отбрасываются пути,
 * защищённые {@code |default} или {@code is defined}.
 */
public final class DataTracker {

    private DataTracker() {
    }

    /** Рекурсивно оборачивает значение, записывая отсутствующие поля в {@code missing}. */
    public static Object wrap(Object value, String path, Set<String> missing) {
        if (value instanceof Map<?, ?> map) {
            TrackingMap result = new TrackingMap(path, missing);
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                result.put(String.valueOf(entry.getKey()),
                    wrap(entry.getValue(), path + "." + entry.getKey(), missing));
            }
            return result;
        }
        if (value instanceof List<?> list) {
            TrackingList result = new TrackingList(path, missing);
            for (int i = 0; i < list.size(); i++) {
                result.add(wrap(list.get(i), path + "[" + i + "]", missing));
            }
            return result;
        }
        return value;
    }

    /** Оборачивает все корневые значения карты данных. */
    public static Map<String, Object> wrapAll(Map<String, Object> data, Set<String> missing) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (data == null) return result;
        for (Map.Entry<String, Object> entry : data.entrySet()) {
            result.put(entry.getKey(), wrap(entry.getValue(), entry.getKey(), missing));
        }
        return result;
    }

    /**
     * Отбрасывает пути, защищённые в шаблоне через {@code |default}, {@code is defined}
     * и возвращает оставшиеся (отсортированные) пути.
     */
    public static Set<String> unresolved(Collection<String> missing, String source) {
        Set<String> result = new TreeSet<>();
        if (missing == null) return result;
        for (String path : missing) {
            if (isGuarded(source, path)) continue;
            result.add(path);
        }
        return result;
    }

    private static boolean isGuarded(String source, String name) {
        if (source == null || name == null) return true;
        String regex = "(?<![A-Za-z0-9_.])" + Pattern.quote(name)
            + "(?![A-Za-z0-9_])\\s*(?:\\|[^{}]*?\\bdefault\\b|\\bis\\s+(?:not\\s+)?defined\\b)";
        return Pattern.compile(regex).matcher(source).find();
    }

    /** Карта, запоминающая обращения к отсутствующим ключам. */
    private static final class TrackingMap extends LinkedHashMap<String, Object> {

        private static final long serialVersionUID = 1L;

        private final String path;
        private final transient Set<String> missing;

        TrackingMap(String path, Set<String> missing) {
            this.path = path;
            this.missing = missing;
        }

        @Override
        public Object get(Object key) {
            if (!super.containsKey(key)) {
                missing.add(path + "." + key);
                return null;
            }
            return super.get(key);
        }
    }

    /** Список, запоминающий обращения к отсутствующим индексам. */
    private static final class TrackingList extends ArrayList<Object> {

        private static final long serialVersionUID = 1L;

        private final String path;
        private final transient Set<String> missing;

        TrackingList(String path, Set<String> missing) {
            this.path = path;
            this.missing = missing;
        }

        @Override
        public Object get(int index) {
            if (index < 0 || index >= size()) {
                missing.add(path + "[" + index + "]");
                return null;
            }
            return super.get(index);
        }
    }

    /** Фабрика пустого набора путей — для читаемости вызовов. */
    public static Set<String> newMissingSet() {
        return new LinkedHashSet<>();
    }
}
