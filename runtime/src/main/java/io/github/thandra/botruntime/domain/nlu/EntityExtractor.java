package io.github.thandra.botruntime.domain.nlu;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Regex-based entity extraction for the entity types the customer-service bot needs. */
public final class EntityExtractor {

    public static final String ORDER_ID = "ORDER_ID";
    public static final String EIRCODE = "EIRCODE";
    public static final String PHONE = "PHONE";
    public static final String EMAIL = "EMAIL";
    public static final String TIME_WINDOW = "TIME_WINDOW";

    private static final Map<String, Pattern> PATTERNS = new LinkedHashMap<>();

    static {
        PATTERNS.put(ORDER_ID, Pattern.compile("\\b(?:ORD[-\\s]?)?(\\d{6})\\b", Pattern.CASE_INSENSITIVE));
        // Irish Eircode: routing key (letter + 2 digits, or D6W) + 4-character unique identifier
        PATTERNS.put(EIRCODE, Pattern.compile(
                "\\b((?:[AC-FHKNPRTV-Y]\\d{2}|D6W)\\s?[0-9AC-FHKNPRTV-Y]{4})\\b", Pattern.CASE_INSENSITIVE));
        // Irish mobile (08x) or +353 numbers, spaces/dashes allowed
        PATTERNS.put(PHONE, Pattern.compile("(?<!\\d)((?:\\+353\\s?|0)8[3-9][\\s-]?\\d{3}[\\s-]?\\d{4})(?!\\d)"));
        PATTERNS.put(EMAIL, Pattern.compile("\\b([\\w.+-]+@[\\w-]+\\.[\\w.-]+)\\b"));
        PATTERNS.put(TIME_WINDOW, Pattern.compile(
                "\\b((?:today|tomorrow)?\\s?(?:morning|afternoon|evening)|today|tomorrow|(?:at\\s)?\\d{1,2}(?::\\d{2})?\\s?(?:am|pm))\\b",
                Pattern.CASE_INSENSITIVE));
    }

    public List<Entity> extract(String text) {
        List<Entity> out = new ArrayList<>();
        List<int[]> taken = new ArrayList<>();
        for (Map.Entry<String, Pattern> e : PATTERNS.entrySet()) {
            Matcher m = e.getValue().matcher(text);
            while (m.find()) {
                int s = m.start(1), en = m.end(1);
                if (overlaps(taken, s, en)) {
                    continue; // e.g. digits inside a phone number are not an order id
                }
                taken.add(new int[] {s, en});
                out.add(new Entity(e.getKey(), normalise(e.getKey(), m.group(1)), s, en));
            }
        }
        return out;
    }

    private static boolean overlaps(List<int[]> taken, int s, int e) {
        return taken.stream().anyMatch(t -> s < t[1] && e > t[0]);
    }

    static String normalise(String type, String raw) {
        return switch (type) {
            case ORDER_ID -> "ORD-" + raw.replaceAll("\\D", "");
            case EIRCODE -> {
                String c = raw.replaceAll("\\s", "").toUpperCase();
                yield c.substring(0, 3) + " " + c.substring(3);
            }
            case PHONE -> raw.replaceAll("[\\s-]", "");
            case EMAIL -> raw.toLowerCase();
            default -> raw.trim().toLowerCase();
        };
    }
}
